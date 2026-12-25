package dev.rootiest.status

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri
import dev.rootiest.status.data.usableLink

// Opens a message's page (Hermes's approval page) in a Custom Tab of the phone's default browser, whichever that is: the person's passkey works in Chrome and in Firefox.
// The tab is a task of its own, so swiping the app away does not close it with an approval half done. Nothing opens for a link the app does not
// allow (usableLink), whoever hands it over.
fun openPage(context: Context, link: String) {
    val page = usableLink(link) ?: return
    val tab = CustomTabsIntent.Builder().build()
    tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        tab.launchUrl(context, page.toUri())
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No browser on this phone can open the page", Toast.LENGTH_LONG).show()
    }
}
