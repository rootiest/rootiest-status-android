package dev.rootiest.status.widget

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.rootiest.status.Notifier
import dev.rootiest.status.StatusTileService
import dev.rootiest.status.StatusUpdates
import dev.rootiest.status.Watch
import dev.rootiest.status.data.AuthStore
import dev.rootiest.status.data.Credentials
import dev.rootiest.status.data.SettingsStore
import dev.rootiest.status.data.StatusApi
import dev.rootiest.status.data.StatusCache
import dev.rootiest.status.data.StatusView
import dev.rootiest.status.data.began
import dev.rootiest.status.data.changesSince
import dev.rootiest.status.data.damp
import dev.rootiest.status.data.goneMessages
import dev.rootiest.status.data.messageRefs
import dev.rootiest.status.data.newNotices
import dev.rootiest.status.data.nextDue
import dev.rootiest.status.data.persistently
import dev.rootiest.status.data.stateMap
import dev.rootiest.status.data.unmuted
import dev.rootiest.status.data.SupportApi
import dev.rootiest.status.pushAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

// The background job: fetch the status, notify what changed since the last fetch (outages once they have lasted the
// Settings delay, see damp), redraw the widgets, and renew the push address.
// It runs every 15 minutes (or the interval set in Settings, or never: push only) and at once when a push arrives.
// WorkManager makes it with the first two arguments; a test gives it a client of its own.
class RefreshWorker @JvmOverloads constructor(context: Context, params: WorkerParameters, private val client: OkHttpClient = OkHttpClient()) :
    CoroutineWorker(context, params) {
    // one run at a time: two runs comparing against the same saved states would notify a change twice
    override suspend fun doWork(): Result = running.withLock {
        val cache = StatusCache(applicationContext)
        val auth = AuthStore(applicationContext)
        // Read again for each try after a push, which can go on long enough for the person to sign in or out meanwhile, and kept with the try, so an answer is
        // never credited to a sign-in made after it was asked for.
        var signIn: Credentials? = null
        val api = StatusApi({ auth.credentials().also { signIn = it } }, client = client)
        // a failed fetch skips this run; the next one compares against the last states seen, and a waiting outage is
        // checked again in a minute rather than at the next interval
        var due: Instant? = cache.loadPending().takeIf { it.isNotEmpty() }?.let { Instant.now().plusSeconds(60) }
        fetch(api)?.let { view ->
            StatusUpdates.publish(view, auth.answered(signIn, view)) // on the open list as the notifications go out
            val settings = SettingsStore(applicationContext)
            val hold = Duration.ofMinutes(settings.notifyAfter.minutes)
            val states = view.stateMap()
            val damped = damp(view.changesSince(cache.loadStates()), states, cache.loadPending(), view::began, Instant.now(), hold)
            Notifier.notify(applicationContext, damped.notify.unmuted(settings.muted))
            val seen = cache.loadSeenMessages()
            Notifier.messages(applicationContext, view.newNotices(seen, Instant.now()))
            Notifier.dismissMessages(applicationContext, view.goneMessages(seen))
            cache.saveSeenMessages(view.messageRefs())
            cache.saveStates(states)
            cache.savePending(damped.pending)
            cache.save(view)
            Watch.send(applicationContext, view)
            due = damped.pending.nextDue(hold)
        }
        // whether or not the fetch worked: that a sign-in ran out needs no answer
        if (auth.ended() && !auth.endTold && Notifier.signInEnded(applicationContext)) auth.endTold = true
        StatusWidget().updateAll(applicationContext)
        StatusTileService.update(applicationContext)
        // renewed on every run, so the host serving the page learns it soon after a failover (each host keeps its own list)
        pushAddress(applicationContext)?.let { address ->
            runCatching { api.registerPush(address) }.onFailure { Log.w("StatusPush", "${it.message} for $address") }
            // and to the support desk, when signed in there: it forgets an address not renewed for 30 days
            val support = AuthStore.forSupport(applicationContext)
            if (support.credentials() != null) {
                runCatching { SupportApi(support::credentials).registerPush(address) }.onFailure { Log.w("SupportPush", "register: ${it.message}") }
            }
        }
        // last: when this run is the recheck, replacing it cancels it
        due?.let { recheckAt(applicationContext, it) }
        Result.success()
    }

    // The status, or null when it could not be fetched. After a push it is tried for a while, since nothing would say again what the push was about (a deploy
    // waiting for an approval, say) before the next periodic run, or ever with push only. Here rather than with Result.retry(), which would keep every
    // later push waiting behind this run (runNow chains them).
    private suspend fun fetch(api: StatusApi): StatusView? = try {
        if (inputData.getBoolean(PUSHED, false)) persistently { api.fetch() } else api.fetch()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("StatusRefresh", "not fetched: ${e.message}")
        null
    }

    companion object {
        private const val NAME = "status-widget-refresh"
        private const val NOW = "status-refresh-now"
        private const val RECHECK = "status-recheck"
        private const val PUSHED = "pushed" // input: a push started this run
        private val running = Mutex()

        // A run as soon as there is a network: after a push, or a new push address. Expedited where WorkManager can do that without a
        // foreground notification (Android 12+), so an idle app is not left waiting. [pushed]: it was a push, so the run does not give up on one failed fetch.
        fun runNow(context: Context, pushed: Boolean = false) {
            val request = nowRequest(pushed)
            WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }

        internal fun nowRequest(pushed: Boolean): OneTimeWorkRequest =
            OneTimeWorkRequestBuilder<RefreshWorker>()
                .setInputData(workDataOf(PUSHED to pushed))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .apply { if (Build.VERSION.SDK_INT >= 31) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) }
                .build()

        // A run when the next waiting outage is due, so it is notified on time whatever the interval (push only too). One left
        // over after the outage recovered is only an extra fetch, so it is never cancelled (which would also cancel a run from inside).
        private fun recheckAt(context: Context, due: Instant) {
            val delay = Duration.between(Instant.now(), due).coerceAtLeast(Duration.ZERO) + Duration.ofSeconds(5)
            val request = OneTimeWorkRequestBuilder<RefreshWorker>()
                .setInitialDelay(delay)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(RECHECK, ExistingWorkPolicy.REPLACE, request)
        }

        // Called on every app start, when a widget is added and when the interval setting changes. UPDATE changes the period
        // of a scheduled job without restarting its clock; push only cancels it (pushes still run the job through runNow).
        fun schedule(context: Context) {
            val minutes = SettingsStore(context).refreshInterval.minutes
            val work = WorkManager.getInstance(context)
            if (minutes == null) {
                work.cancelUniqueWork(NAME)
                return
            }
            // 15 minutes is the shortest period WorkManager allows.
            val request = PeriodicWorkRequestBuilder<RefreshWorker>(minutes, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            work.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
