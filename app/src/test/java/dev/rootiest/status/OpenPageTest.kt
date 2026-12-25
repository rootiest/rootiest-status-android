package dev.rootiest.status

import android.app.Application
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast

// Opening a message's page: what MainActivity takes from the intent that starts it, and the Custom Tab.
@RunWith(RobolectricTestRunner::class)
class OpenPageTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val link = "https://hermes.rootiest.dev/r/0a1b2c"

    private fun tapped(link: String) = Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_LINK, link)

    @Test
    fun thePageIsTakenOnce() {
        val intent = tapped(link)
        assertEquals(link, MainActivity.takeLink(intent))
        assertFalse(intent.hasExtra(MainActivity.EXTRA_LINK))
        assertNull(MainActivity.takeLink(intent)) // the activity made again, after a rotation say
        assertNull(MainActivity.takeLink(Intent(context, MainActivity::class.java)))
    }

    // Any app can start MainActivity with this extra.
    @Test
    fun anotherSitesLinkIsNotTaken() {
        assertNull(MainActivity.takeLink(tapped("https://elsewhere.example/r/1")))
        assertNull(MainActivity.takeLink(tapped("https://hermes.rootiest.dev@elsewhere.example/r/1")))
    }

    // The recent apps list starts a finished task with its first intent again, extra included.
    @Test
    fun comingBackFromTheRecentAppsDoesNotOpenItAgain() {
        assertNull(MainActivity.takeLink(tapped(link).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
    }

    @Test
    fun itOpensInATabWithATaskOfItsOwnInNoParticularBrowser() {
        openPage(context, link)
        val tab = shadowOf(context).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, tab.action)
        assertEquals(link, tab.dataString)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, tab.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
        assertNull(tab.`package`)
        assertNull(tab.component)
        assertNotNull(tab.extras?.keySet()?.find { it == "android.support.customtabs.extra.SESSION" }) // a Custom Tab, not a plain browser window
    }

    @Test
    fun anotherSitesPageDoesNotOpen() {
        openPage(context, "https://elsewhere.example/r/1")
        assertNull(shadowOf(context).nextStartedActivity)
    }

    @Test
    fun withNoBrowserItSaysSo() {
        shadowOf(context).checkActivities(true) // as a phone does: nothing answers the intent, so starting it throws
        openPage(context, link)
        assertEquals("No browser on this phone can open the page", ShadowToast.getTextOfLatestToast())
    }
}
