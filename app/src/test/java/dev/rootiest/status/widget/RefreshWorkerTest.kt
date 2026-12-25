package dev.rootiest.status.widget

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import dev.rootiest.status.data.AuthStore
import dev.rootiest.status.data.StatusCache
import dev.rootiest.status.signIn
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

// The background job itself, with a hub made up here: no network is used.
@RunWith(RobolectricTestRunner::class)
class RefreshWorkerTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val auth = AuthStore.forStatus(context)

    @Before
    fun setUp() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        StatusCache(context).saveSeenMessages(emptySet()) // not the first run, which notifies nothing
    }

    // Answers each request with the next of [answers], the last one from then on; null fails, as a phone without a working network does.
    private class Hub(private vararg val answers: String?) : Interceptor {
        var asked = 0
        val signIns = mutableListOf<String?>() // what each request was sent with
        var whenAsked: () -> Unit = {}
        override fun intercept(chain: Interceptor.Chain): Response {
            signIns += chain.request().header("Authorization")
            whenAsked()
            val body = answers[minOf(asked++, answers.lastIndex)] ?: throw IOException("no network")
            return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }
    }

    private fun view(staff: Boolean = false, events: String = "") =
        """{"Now":"${Instant.now()}","Level":"ok","Headline":"All systems operational","Groups":[],"Admin":$staff,"ShowServers":$staff,"Events":[$events]}"""

    private val ask = """{"At":"${Instant.now()}","Kind":"message","Subject":"Warning","Detail":"hermes 1.2.3 for 3 hosts","Ref":"deploy-ask-1-app",""" +
        """"Severity":"warn","Notify":true,"Title":"Approve a deploy","Link":"https://hermes.rootiest.dev/r/0a1b2c"}"""

    // One run of the job, as a push starts it or as its schedule does. Its input is what runNow would give it.
    private fun run(hub: Hub, pushed: Boolean = false) {
        val factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker =
                RefreshWorker(appContext, workerParameters, OkHttpClient.Builder().addInterceptor(hub).build())
        }
        val worker = TestListenableWorkerBuilder<RefreshWorker>(context)
            .setInputData(RefreshWorker.nowRequest(pushed).workSpec.input)
            .setWorkerFactory(factory)
            .build()
        assertEquals(ListenableWorker.Result.success(), runBlocking { worker.doWork() })
    }

    private fun titles() = shadowOf(manager).allNotifications.map { it.extras.getString(Notification.EXTRA_TITLE) }

    // It makes the job by its name with these two arguments alone: without that constructor no run would ever start.
    @Test
    fun workManagerCanMakeTheJob() {
        assertNotNull(TestListenableWorkerBuilder<RefreshWorker>(context).build())
    }

    @Test
    fun aPushOutlivesAFailedFetch() {
        val hub = Hub(null, view(events = ask))
        run(hub, pushed = true)
        assertEquals(2, hub.asked)
        assertEquals(listOf("Approve a deploy"), titles())
    }

    // The tries go on for some seconds, long enough for the person to sign out in the app meanwhile.
    @Test
    fun aTryAfterSigningOutIsNotMadeAsThem() {
        val sent = signIn(auth)
        val hub = Hub(null, view(events = ask))
        hub.whenAsked = { auth.signOut() }
        run(hub, pushed = true)
        assertEquals(listOf("Bearer ${sent.token}", null), hub.signIns)
        assertFalse(auth.ended())
    }

    @Test
    fun aTryAfterSigningInIsMadeAsThem() {
        val hub = Hub(null, view(staff = true, events = ask))
        hub.whenAsked = { if (hub.asked == 0) signIn(auth) }
        run(hub, pushed = true)
        assertEquals(listOf(null, "Bearer ${auth.credentials()!!.token}"), hub.signIns)
        assertEquals("Chris", auth.signedInAs())
    }

    @Test
    fun aScheduledRunFetchesOnce() {
        val hub = Hub(null, view(events = ask))
        run(hub)
        assertEquals(1, hub.asked)
        assertEquals(emptyList<String>(), titles())
        run(hub) // the next one
        assertEquals(listOf("Approve a deploy"), titles())
    }

    @Test
    fun aSettledDeployTakesItsNotificationAway() {
        run(Hub(view(events = ask)))
        assertEquals(listOf("Approve a deploy"), titles())
        run(Hub(view(events = ask))) // still waiting
        assertEquals(listOf("Approve a deploy"), titles())
        run(Hub(view()))
        assertEquals(emptyList<String>(), titles())
    }

    @Test
    fun aSignInTheHubNoLongerCountsIsToldOnce() {
        signIn(auth)
        run(Hub(view(staff = true)))
        assertEquals(emptyList<String>(), titles())
        run(Hub(view(staff = false)))
        assertEquals(listOf("Your sign-in has ended"), titles())

        manager.cancelAll()
        run(Hub(view(staff = false)))
        assertEquals(emptyList<String>(), titles())

        // and once more after the next sign-in ends
        signIn(auth)
        run(Hub(view(staff = true)))
        run(Hub(view(staff = false)))
        assertEquals(listOf("Your sign-in has ended"), titles())
    }

    @Test
    fun aSignInThatRanOutIsToldEvenWhenTheFetchFails() {
        signIn(auth, expires = Instant.now().epochSecond - 60)
        run(Hub(null))
        assertEquals(listOf("Your sign-in has ended"), titles())
    }

    @Test
    fun nobodyElseIsTold() {
        run(Hub(view())) // never signed in
        signIn(auth)
        auth.signOut()
        run(Hub(view()))
        assertEquals(emptyList<String>(), titles())
    }
}
