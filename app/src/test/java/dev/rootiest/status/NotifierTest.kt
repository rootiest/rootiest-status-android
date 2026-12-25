package dev.rootiest.status

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import dev.rootiest.status.data.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

// The notifications for messages: which channel, what a tap does, and what stays.
@RunWith(RobolectricTestRunner::class)
class NotifierTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val link = "https://hermes.rootiest.dev/r/0a1b2c"
    private val ask = Event(
        At = "2026-12-24T12:00:00Z", Kind = "message", Subject = "Warning", Detail = "hermes 1.2.3 for 3 hosts", Ref = "deploy-ask-1-app",
        Severity = "warn", Notify = true, Title = "Approve a deploy", Link = link,
    )

    @Before
    fun allowed() = shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    private fun shown(ref: String): Notification = shadowOf(manager).getNotification(Notifier.idForMessage(ref))

    private fun Notification.title() = extras.getString(Notification.EXTRA_TITLE)

    private fun Notification.goesWhenTapped() = flags and Notification.FLAG_AUTO_CANCEL != 0

    private fun Notification.opens(): Intent = shadowOf(contentIntent).savedIntent

    @Test
    fun aDeployHasItsOwnLoudChannelAndItsTitle() {
        Notifier.messages(context, listOf(ask))
        val n = shown(ask.Ref)
        assertEquals("deploys", n.channelId)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, manager.getNotificationChannel("deploys").importance)
        assertEquals("Approve a deploy", n.title())
        assertEquals("hermes 1.2.3 for 3 hosts", n.extras.getString(Notification.EXTRA_TEXT))
    }

    @Test
    fun anyOtherMessageStaysOnMessagesUnderItsSeverity() {
        Notifier.messages(context, listOf(ask.copy(Ref = "0123456789", Title = "", Link = "")))
        assertEquals("messages", shown("0123456789").channelId)
        assertEquals("Warning", shown("0123456789").title())
    }

    @Test
    fun tappingOneWithAPageOpensItAndLeavesTheNotification() {
        val other = ask.copy(Ref = "deploy-ask-2-app", Link = "$link-2")
        Notifier.messages(context, listOf(ask, other))
        assertEquals(link, shown(ask.Ref).opens().getStringExtra(MainActivity.EXTRA_LINK)) // each its own page
        assertEquals("$link-2", shown(other.Ref).opens().getStringExtra(MainActivity.EXTRA_LINK))
        assertEquals(MainActivity::class.java.name, shown(ask.Ref).opens().component?.className)
        assertTrue(shadowOf(shown(ask.Ref).contentIntent).isImmutable)
        assertFalse(shown(ask.Ref).goesWhenTapped())
    }

    @Test
    fun theSameMessageAgainOpensTheNewerPage() {
        Notifier.messages(context, listOf(ask))
        Notifier.messages(context, listOf(ask.copy(Link = "$link-new")))
        assertEquals("$link-new", shown(ask.Ref).opens().getStringExtra(MainActivity.EXTRA_LINK))
    }

    @Test
    fun oneWithoutAPageOrWithAnotherSitesOpensTheAppAndGoes() {
        val ended = ask.copy(Ref = "deploy-end-1-app", Link = "")
        val elsewhere = ask.copy(Ref = "deploy-ask-3-app", Link = "https://elsewhere.example/r/1")
        Notifier.messages(context, listOf(ended, elsewhere))
        for (ref in listOf(ended.Ref, elsewhere.Ref)) {
            assertNull(ref, shown(ref).opens().getStringExtra(MainActivity.EXTRA_LINK))
            assertTrue(ref, shown(ref).goesWhenTapped())
        }
    }

    @Test
    fun aWithdrawnMessageTakesItsNotificationWithIt() {
        Notifier.messages(context, listOf(ask))
        assertNotNull(shown(ask.Ref))
        Notifier.dismissMessages(context, setOf(ask.Ref))
        assertNull(shadowOf(manager).getNotification(Notifier.idForMessage(ask.Ref)))
    }

    @Test
    fun anEndedSignInIsSaidOnMessagesUntilTheNextOne() {
        assertTrue(Notifier.signInEnded(context))
        val n = shadowOf(manager).allNotifications.single()
        assertEquals("messages", n.channelId)
        assertEquals("Your sign-in has ended", n.title())
        assertEquals(MainActivity::class.java.name, n.opens().component?.className)
        Notifier.dismissSignInEnded(context)
        assertEquals(0, shadowOf(manager).size())
    }

    @Test
    fun withNotificationsOffItIsNotTakenAsSaid() {
        shadowOf(manager).setNotificationsEnabled(false)
        assertFalse(Notifier.signInEnded(context))
    }
}
