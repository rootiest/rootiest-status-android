package dev.rootiest.status

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import androidx.work.testing.WorkManagerTestInitHelper
import dev.rootiest.status.data.AuthStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

// The activity itself, started as a notification, a browser or another app starts it.
@RunWith(RobolectricTestRunner::class)
class MainActivityTest {
    @get:Rule val offline = Offline()

    private val context: Application = RuntimeEnvironment.getApplication()
    private val link = "https://hermes.rootiest.dev/r/0a1b2c"
    private var activity: ActivityController<MainActivity>? = null

    @Before
    fun setUp() = WorkManagerTestInitHelper.initializeTestWorkManager(context)

    @After
    fun tearDown() {
        activity?.close()
    }

    private fun tapped(link: String) = Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_LINK, link)

    private fun started(intent: Intent) = Robolectric.buildActivity(MainActivity::class.java, intent).setup().also { activity = it }

    // The pages opened since the last call.
    private fun opened(): List<String?> =
        generateSequence { shadowOf(context).nextStartedActivity }.filter { it.action == Intent.ACTION_VIEW }.map { it.dataString }.toList()

    @Test
    fun aTapOpensThePageAndTurningThePhoneDoesNotOpenItAgain() {
        val activity = started(tapped(link))
        assertEquals(listOf(link), opened())
        activity.recreate()
        assertEquals(emptyList<String>(), opened())
    }

    @Test
    fun aTapWhileTheAppIsOpenOpensThePageOnce() {
        val activity = started(Intent(context, MainActivity::class.java))
        assertEquals(emptyList<String>(), opened())
        activity.newIntent(tapped(link))
        assertEquals(listOf(link), opened())
        activity.recreate()
        assertEquals(emptyList<String>(), opened())
    }

    @Test
    fun anotherAppCannotMakeItOpenAnythingElse() {
        val activity = started(tapped("https://elsewhere.example/r/1"))
        activity.newIntent(tapped("https://hermes.rootiest.dev@elsewhere.example/r/1"))
        activity.newIntent(Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_LINK, 1)) // not even text
        assertEquals(emptyList<String>(), opened())
    }

    @Test
    fun signingInAgainTakesDownTheNotificationThatItHadEnded() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notifications = shadowOf(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
        Notifier.signInEnded(context)
        val activity = started(Intent(context, MainActivity::class.java))
        assertEquals(1, notifications.size()) // opening the app is not enough
        val auth = AuthStore.forStatus(context)
        activity.newIntent(Intent(Intent.ACTION_VIEW, "dev.rootiest.status:/signed-in?token=${tokenFor(auth.start())}".toUri()))
        assertEquals("Chris", auth.signedInAs())
        assertEquals(0, notifications.size())
    }
}
