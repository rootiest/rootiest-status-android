package dev.rootiest.status

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.rootiest.status.data.Change
import dev.rootiest.status.data.Event
import dev.rootiest.status.data.TicketNotice
import dev.rootiest.status.data.heading
import dev.rootiest.status.data.isDeploy
import dev.rootiest.status.data.page

// One channel per kind of news, so Android's own settings can treat them apart: outages and deploys loud, recoveries quiet, by default.
enum class Channel(val id: String, val title: String, val description: String, val importance: Int) {
    Outages("outages", "Outages", "A service or server went down or degraded", NotificationManagerCompat.IMPORTANCE_HIGH),
    Recoveries("recoveries", "Recoveries", "A service or server came back", NotificationManagerCompat.IMPORTANCE_LOW),
    SupportReplies("support-replies", "Support replies", "Support replied to or closed one of your tickets", NotificationManagerCompat.IMPORTANCE_DEFAULT),
    Messages("messages", "Messages", "A message was posted on the status page", NotificationManagerCompat.IMPORTANCE_DEFAULT),
    Deploys("deploys", "Deploys", "A deploy is waiting for your approval, or has ended", NotificationManagerCompat.IMPORTANCE_HIGH),
}

object Notifier {
    private const val OLD_CHANNEL = "changes" // the single channel before 1.4.0
    private const val TEST_ID = 1
    private const val SIGN_IN_ENDED_ID = 2

    // Creates the channels (again is harmless), so they show in the phone's settings before the first change.
    fun createChannels(context: Context) {
        val manager = NotificationManagerCompat.from(context)
        manager.deleteNotificationChannel(OLD_CHANNEL)
        manager.createNotificationChannelsCompat(
            Channel.entries.map {
                NotificationChannelCompat.Builder(it.id, it.importance).setName(it.title).setDescription(it.description).build()
            },
        )
    }

    // The permission (Android 13+) and the app-wide switch in the phone's settings.
    fun canNotify(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    // False when the user turned this one channel off.
    fun channelOn(context: Context, channel: Channel): Boolean =
        NotificationManagerCompat.from(context).getNotificationChannelCompat(channel.id)?.importance != NotificationManagerCompat.IMPORTANCE_NONE

    // The phone's notification page for this app, or for one channel of it.
    fun settingsIntent(context: Context, channel: Channel? = null): Intent =
        Intent(if (channel == null) Settings.ACTION_APP_NOTIFICATION_SETTINGS else Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .apply { if (channel != null) putExtra(Settings.EXTRA_CHANNEL_ID, channel.id) }

    fun notify(context: Context, changes: List<Change>) {
        if (changes.isEmpty() || !canNotify(context)) return
        createChannels(context)
        for (change in changes) {
            val title = if (change.recovered) "${change.name} is back ${change.to}" else "${change.name} is ${change.to}"
            val channel = if (change.recovered) Channel.Recoveries else Channel.Outages
            post(context, idFor(change.name), channel, title, "was ${change.from}", muteName = change.name)
        }
    }

    // Messages posted to be notified (newNotices). The text can be several lines, so the notification expands to show it all. Tapping one with a page the app
    // may open (a deploy waiting for an approval) opens that page, and the notification stays, so the page is still a tap away until it is settled: it goes when the
    // message does (dismissMessages).
    fun messages(context: Context, messages: List<Event>) {
        if (messages.isEmpty() || !canNotify(context)) return
        createChannels(context)
        for (message in messages) {
            val id = idForMessage(message.Ref)
            val open = message.page?.let { page ->
                PendingIntent.getActivity(
                    context,
                    id, // one per message, so each opens its own page
                    Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_LINK, page).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            }
            post(context, id, if (message.isDeploy) Channel.Deploys else Channel.Messages, message.heading, message.Detail, open = open, expand = true, stays = open != null)
        }
    }

    // Takes down the notifications of messages that are gone (goneMessages); one already dismissed is no matter.
    fun dismissMessages(context: Context, refs: Set<String>) {
        val manager = NotificationManagerCompat.from(context)
        for (ref in refs) manager.cancel(idForMessage(ref))
    }

    // Says that the status page's sign-in ended (AuthStore.ended): nothing meant for this person arrives until they sign in again, a deploy to approve included.
    // Tapping it opens the app, whose account menu then offers Sign in. False when notifications are off and it was not posted.
    fun signInEnded(context: Context): Boolean {
        if (!canNotify(context)) return false
        createChannels(context)
        post(
            context, SIGN_IN_ENDED_ID, Channel.Messages, "Your sign-in has ended",
            "The app now gets only what is public. Sign in again to get the messages and alerts meant for you.", expand = true,
        )
        return true
    }

    // Signed in again, so it is no longer true.
    fun dismissSignInEnded(context: Context) = NotificationManagerCompat.from(context).cancel(SIGN_IN_ENDED_ID)

    fun idForMessage(ref: String) = "message:$ref".hashCode()

    // one id per name, so a recovery replaces the "down" notification (ids are per app, not per channel)
    fun idFor(name: String) = name.hashCode()

    // What an outage looks and sounds like, from the settings screen.
    fun test(context: Context) {
        if (!canNotify(context)) return
        createChannels(context)
        post(context, TEST_ID, Channel.Outages, "Test: Example is down", "was up. This is how an outage looks.")
    }

    // A ticket the support desk pushed about. One notification per ticket (a newer reply replaces it); tapping it opens the thread.
    fun ticket(context: Context, id: Long, notice: TicketNotice) {
        if (!canNotify(context)) return
        createChannels(context)
        val open = PendingIntent.getActivity(
            context,
            idForTicket(id), // one per ticket, so each opens its own
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TICKET, id).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        post(context, idForTicket(id), Channel.SupportReplies, notice.title, notice.text, open = open)
    }

    fun idForTicket(id: Long) = "ticket:$id".hashCode()

    // With a muteName, the notification has a Mute button for it (MuteReceiver). One that stays is not removed by tapping it.
    private fun post(
        context: Context,
        id: Int,
        channel: Channel,
        title: String,
        text: String,
        muteName: String? = null,
        open: PendingIntent? = null,
        expand: Boolean = false,
        stays: Boolean = false,
    ) {
        val open = open ?: PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, channel.id)
            .setSmallIcon(R.drawable.ic_stat_status)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(!stays)
            .apply {
                if (expand) setStyle(NotificationCompat.BigTextStyle().bigText(text))
                if (muteName != null) {
                    val mute = PendingIntent.getBroadcast(
                        context,
                        id, // one per name, so each notification's button mutes its own
                        Intent(context, MuteReceiver::class.java).putExtra(MuteReceiver.EXTRA_NAME, muteName),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                    addAction(R.drawable.ic_notifications_off, "Mute", mute)
                }
            }
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // permission revoked between the check and the post
        }
    }
}
