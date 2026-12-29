package dev.rootiest.status.ui

import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.view.drawToBitmap
import androidx.glance.appwidget.AppWidgetId
import androidx.glance.appwidget.compose
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.rootiest.status.NoNetworkImages
import dev.rootiest.status.StatusUiState
import dev.rootiest.status.data.Appearance
import dev.rootiest.status.data.BackupLine
import dev.rootiest.status.data.CheckView
import dev.rootiest.status.data.ClockHours
import dev.rootiest.status.data.Event
import dev.rootiest.status.data.GroupView
import dev.rootiest.status.data.HostView
import dev.rootiest.status.data.Span
import dev.rootiest.status.data.GmailTestLine
import dev.rootiest.status.data.HistoryLayout
import dev.rootiest.status.data.LineStyle
import dev.rootiest.status.data.UptimeAs
import dev.rootiest.status.data.HistorySeries
import dev.rootiest.status.data.HistorySource
import dev.rootiest.status.data.SeriesAnswer
import dev.rootiest.status.data.MailReportsLine
import dev.rootiest.status.data.MailTestLine
import dev.rootiest.status.data.MiniChart
import dev.rootiest.status.data.Spark
import dev.rootiest.status.data.SparkPath
import dev.rootiest.status.data.NotifyAfter
import dev.rootiest.status.data.RefreshInterval
import dev.rootiest.status.data.ServiceListMode
import dev.rootiest.status.data.ServiceView
import dev.rootiest.status.data.StatusApi
import dev.rootiest.status.data.StatusCache
import dev.rootiest.status.data.TimeFormat
import dev.rootiest.status.data.WidgetScope
import dev.rootiest.status.ui.theme.RootiestTheme
import dev.rootiest.status.widget.StatusWidget
import dev.rootiest.status.widget.WidgetStore
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Screenshots of the screens and the widget, compared with the golden images in src/test/screenshots. They catch what
// the behaviour tests cannot see: colours, spacing, corners. ./gradlew recordRoborazziDebug saves new goldens after a
// deliberate change; tests/run-tests.sh verifies against them.
// Drawn as Android 16 (SDK 36): on SDK 37, Robolectric before 4.19 now and then captures an empty window (docs/README.md, "Screenshot tests").
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h740dp-xhdpi")
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val images = NoNetworkImages()

    private val public = StatusApi().parse(javaClass.getResource("/status-sample.json")!!.readText())

    // as staff see it, with something wrong, so the red, peach and yellow states are in the picture too
    private val staff = public.copy(
        Level = "bad",
        Headline = "1 service down",
        Hosts = listOf(
            // a current hub: the figures marked for bold, and the staff lines (IP, then boot time) one each
            HostView(
                "Atlas", "healthy", Note = "VA", Vitals = "memory 38% free · disk 79% used", Location = "VA", Place = "Ashburn, Virginia (Eastern US)",
                VitalsRich = listOf(Span("memory "), Span("38% free", Strong = true), Span(" · disk "), Span("79% used", Strong = true)),
                NetRich = listOf(Span("internet "), Span("1.5 ms", Strong = true), Span(" · "), Span("↓791 ↑340 Mbit/s", Strong = true)),
                NetDetailRich = listOf(
                    listOf(Span("IP "), Span("203.0.113.7", Strong = true), Span(" since "), Span("9 Dec 14:58 UTC", Strong = true)),
                    listOf(Span("booted "), Span("18 Nov 08:04 UTC", Strong = true)),
                ),
            ),
            // an older hub: plain lines
            HostView("Heracles", "degraded", Note = "NY · disk 91%", Location = "NY", Place = "Buffalo, New York (Eastern US)"),
        ),
        Groups = public.Groups.map { g ->
            g.copy(
                Services = g.Services.map {
                    when (it.Name) {
                        "Gists" -> it.copy(State = "down", Shown = "down", Uptime = "97.1%")
                        "Wakapi" -> it.copy(State = "unhealthy", Health = "unhealthy", Shown = "unhealthy")
                        "Short links" -> it.copy(Health = "starting", Shown = "starting")
                        else -> it
                    }
                },
            )
        },
    )

    // the clock in UTC with 24 hours, so times read the same on every machine
    private val times = TimeFormat(utc = true, hours = ClockHours.H24)

    // the widget's "Updated" time follows the phone's zone: fix it, and put it back for the other tests in this JVM
    private val zone = TimeZone.getDefault()

    @Before
    fun fixedZone() = TimeZone.setDefault(TimeZone.getTimeZone("UTC"))

    @After
    fun restoreZone() = TimeZone.setDefault(zone)

    private fun shoot(name: String, dark: Boolean = true, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalTimeFormat provides times) { RootiestTheme(dark = dark, content = content) }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    @Composable
    private fun list(state: StatusUiState) =
        StatusScreen(state, ServiceListMode.All, onRefresh = {}, onOpenService = { _, _ -> }, onSignIn = {}, onSignOut = {}, onOpenSettings = {})

    @Test fun listPublicDark() = shoot("list-public-dark") { list(StatusUiState(view = public)) }

    @Test fun listPublicLight() = shoot("list-public-light", dark = false) { list(StatusUiState(view = public)) }

    @Test fun listStaffDark() = shoot("list-staff-dark") { list(StatusUiState(view = staff, signedInAs = "Chris", viewFor = "Chris")) }

    @Test fun listStaffLight() = shoot("list-staff-light", dark = false) { list(StatusUiState(view = staff, signedInAs = "Chris", viewFor = "Chris")) }

    // well before the test runs, so the time reads as a date and the picture does not change from one day to the next
    @Test fun listMessages() = shoot("list-messages") {
        list(
            StatusUiState(
                view = public.copy(
                    Groups = public.Groups.take(1), // short enough that the older message at the end is in the picture
                    Events = listOf(
                        Event(At = public.Now, Kind = "message", Subject = "Critical", Detail = "Photos is down, we are on it", Ref = "a1", Severity = "critical", Audience = listOf("public")),
                        Event(At = public.Now, Kind = "message", Subject = "Info", Detail = "Maintenance tonight at 22:00, expect a few minutes of downtime on the shared services", Ref = "a2", Severity = "info"),
                    ),
                ),
            ),
        )
    }

    // a deploy waiting for an approval, over one that ended: only the first has a page to open
    @Test fun listDeploy() = shoot("list-deploy") {
        list(
            StatusUiState(
                view = public.copy(
                    Groups = public.Groups.take(1),
                    Events = listOf(
                        Event(
                            At = public.Now, Kind = "message", Subject = "Warning", Detail = "hermes 1.42.0 for atlas, heracles and hestia. It can be approved until 02:04 UTC.",
                            Ref = "deploy-ask-2-app", Severity = "warn", Audience = listOf("admins"), Notify = true,
                            Title = "Hermes 1.42.0 is waiting for your approval", Link = "https://hermes.rootiest.dev/r/0a1b2c",
                        ),
                        Event(
                            At = public.Now, Kind = "message", Subject = "Notice", Detail = "All 3 hosts run it", Ref = "deploy-end-1-app", Severity = "notice",
                            Audience = listOf("admins"), Notify = true, Title = "Deployed Hermes 1.41.0",
                        ),
                    ),
                ),
                signedInAs = "Chris", viewFor = "Chris",
            ),
        )
    }

    // Mail with Webmail inside its card, as staff see them: each sub-check's state in its color (IMAP down, with why), the mail test
    // that failed in yellow, the Gmail test, and the mail reports with a warning; times as dates, so the picture does not change from one
    // day to the next. Notifications holds Signal push and the MQTT brokers, one of them down, which the card's dot and line say.
    private val spark = Spark(
        Has = true,
        Paths = listOf(SparkPath("l0", "M2.0 30.0L4.9 34.9L7.8 32.9L10.7 32.3L13.6 37.3L16.5 38.4L19.4 33.4L22.3 32.5L25.1 35.3L28.0 32.0L30.9 26.0L33.8 26.5L36.7 28.5L39.6 24.1L42.5 21.1L45.4 25.3L48.3 27.8L51.2 24.8L54.1 26.1L57.0 32.6L59.9 33.8L62.8 31.2L65.7 34.3L68.6 38.9L71.4 36.1L74.3 32.3L77.2 34.8L80.1 35.3L83.0 29.2L85.9 26.1L88.8 28.7L91.7 27.2L94.6 21.8L97.5 22.7L100.4 27.2L103.3 25.9L106.2 23.8L109.1 28.8L112.0 33.5L114.9 31.6L117.7 31.5L120.6 37.0L123.5 38.2L126.4 33.6L129.3 33.5L132.2 36.6L135.1 33.2L138.0 27.3"), SparkPath("l1", "M2.0 32.2L4.9 26.7L7.8 24.4L10.7 27.0L13.6 24.6L16.5 18.4L19.4 18.4L22.3 21.3L25.1 18.3L28.0 15.2L30.9 19.6L33.8 23.4L36.7 21.1L39.6 21.7L42.5 28.1L45.4 30.0L48.3 26.8L51.2 28.4L54.1 32.7L57.0 30.1L59.9 25.1L62.8 26.5L65.7 27.5L68.6 21.8L71.4 18.0L74.3 20.8L77.2 20.7L80.1 15.9L83.0 16.5L85.9 21.9L88.8 22.0L91.7 19.7L94.6 24.2L97.5 29.5L100.4 27.8L103.3 26.4L106.2 31.0L109.1 32.5L112.0 27.4L114.9 25.7L117.7 28.5L120.6 25.8L123.5 19.5L126.4 19.6L129.3 22.0L132.2 18.4L135.1 15.0L138.0 19.1")),
        Title = "Average response time, last 24 hours: Atlas 118 ms, Heracles 142 ms",
    )
    private val mailGroup = GroupView(
        "Messaging",
        listOf(
            ServiceView(
                ID = "stalwart", Name = "Mail", Host = "mail.rootiest.dev", State = "up", Health = "unhealthy", Shown = "unhealthy", Uptime = "100.000% over 60 days",
                UptimeRich = listOf(Span("100.000%", Strong = true), Span(" over 60 days")), // a current hub: the figure in bold
                Bar = public.Groups[0].Services[0].Bar, Icon = "rootiest-mail", Spark = spark,
                Runs = listOf(
                    MiniChart("Mail test", "7 d", "4 s", Spark(true, listOf(SparkPath("lrun", "M2.0 14.0L6.3 17.9L10.6 18.6L14.9 17.3L19.2 17.2L23.5 19.0L27.8 19.4L32.1 16.3L36.4 12.1L40.7 10.3L45.0 11.1L49.3 11.2L53.6 9.2L57.9 7.7L62.1 9.6L66.4 13.8L70.7 16.4L75.0 16.3L79.3 16.0L83.6 18.0L87.9 20.5L92.2 19.9L96.5 16.3L100.8 13.1L105.1 12.7L109.4 13.0L113.7 11.2L118.0 8.1")), "Mail test delivery time, last 7 days: 28 runs, latest 4 s, slowest 9 s")),
                    MiniChart("To Gmail", "7 d", "6 s", Spark(true, listOf(SparkPath("lrun", "M2.0 18.9L6.3 19.4L10.6 17.0L14.9 15.1L19.2 15.4L23.5 15.6L27.8 12.9L32.1 8.7L36.4 6.8L40.7 8.3L45.0 10.2L49.3 9.9L53.6 9.1L57.9 11.0L62.1 15.2L66.4 18.3L70.7 17.9L75.0 16.2L79.3 16.4L83.6 17.7L87.9 17.0L92.2 13.1L96.5 9.2L100.8 8.5L105.1 9.8L109.4 9.7L113.7 7.9L118.0 7.5")), "Delivery time to Gmail, last 7 days: 28 runs, latest 6 s, slowest 12 s")),
                    MiniChart("From Gmail", "7 d", "no runs", Spark(Title = "Delivery time from Gmail: no successful run in the last 7 days")),
                ),
                Backup = BackupLine(
                    "Last backup 1 h ago", "ok", "2026-11-28T12:27:20Z", "Prometheus → Backblaze, 15.3 MiB",
                    DetailRich = listOf(Span("Prometheus → Backblaze, "), Span("15.3 MiB", Strong = true)),
                ),
                MailTest = MailTestLine(
                    "Last mail test 4 h ago", "warn", "2026-11-28T09:06:54Z", "failed: not delivered within 3 min",
                    DetailRich = listOf(Span("failed", Strong = true), Span(": not delivered within 3 min")),
                ),
                MailReports = MailReportsLine("Mail reports 3 h ago", "warn", "2026-11-28T10:00:00Z", "DMARC 14 pass · TLS 4 ok", listOf("rootiest.org: 2 failed TLS sessions (certificate-expired 2)")),
                GmailTest = GmailTestLine("Last Gmail test 2 h ago", "ok", "2026-11-28T11:00:00Z", "to Gmail in 6 s · from Gmail in 9 s"),
                Checks = listOf(CheckView("SMTP", "up"), CheckView("IMAP", "down", "TLS: certificate expired on 2026-11-27")),
            ),
            ServiceView(
                ID = "bulwark", PartOf = "stalwart", Name = "Webmail", Host = "webmail.rootiest.dev", State = "up", Health = "healthy", Shown = "healthy", Uptime = "99.860% over 60 days",
                UptimeRich = listOf(Span("99.860%", Strong = true), Span(" over 60 days")),
                Bar = public.Groups[0].Services[0].Bar, Icon = "rootiest-mail",
                Spark = spark.copy(Paths = listOf(SparkPath("l0", "M2.0 43.6L4.9 43.1L7.8 39.1L10.7 40.9L13.6 43.3L16.5 38.5L19.4 33.9L22.3 35.8L25.1 35.7L28.0 29.8L30.9 28.2L33.8 32.3L36.7 31.9L39.6 28.4L42.5 31.6L45.4 37.3L48.3 36.5L51.2 35.2L54.1 40.5L57.0 44.1L59.9 40.6L62.8 39.4L65.7 43.3L68.6 42.1L71.4 36.0L74.3 35.2L77.2 37.4L80.1 33.4L83.0 28.3L85.9 30.4L88.8 33.0L91.7 29.5L94.6 28.6L97.5 34.4L100.4 36.9L103.3 34.4L106.2 36.7L109.1 42.8L112.0 42.4L114.9 39.0L117.7 41.5L120.6 44.2L123.5 39.5L126.4 35.3L129.3 37.4L132.2 36.9L135.1 30.6L138.0 29.0")), Title = "Average response time, last 24 hours: Atlas 96 ms"),
                Backup = BackupLine("Last backup 1 h ago", "ok", "2026-11-28T12:27:20Z", "Prometheus → Backblaze, 3.7 MiB"),
                Checks = listOf(CheckView("Login", "up"), CheckView("RootiestID", "up")),
            ),
            ServiceView(ID = "ntfy", Name = "Notifications", Host = "ntfy.rootiest.dev", State = "up", Shown = "healthy", Uptime = "99.99% over 60 days", Bar = public.Groups[0].Services[0].Bar, Icon = "rootiest-notify"),
            ServiceView(ID = "molly", PartOf = "ntfy", Name = "Signal push", Host = "molly.rootiest.dev", State = "up", Shown = "up", Uptime = "100.00% over 60 days", Bar = public.Groups[0].Services[0].Bar, Icon = "rootiest-signal"),
            ServiceView(
                ID = "mqtt", PartOf = "ntfy", Name = "MQTT broker", Host = "mosquitto", Direct = true, State = "down", Shown = "down", Uptime = "98.20% over 60 days",
                Bar = public.Groups[0].Services[0].Bar, Icon = "rootiest-mqtt", Note = "serves IoT traffic",
                Checks = listOf(CheckView("Pub/sub", "down", "no answer within 10 s")),
            ),
        ),
    )
    private val mailView = public.copy(Level = "warn", Headline = "1 service unhealthy", Groups = listOf(mailGroup))

    @Test fun listMail() = shoot("list-mail") { list(StatusUiState(view = mailView, signedInAs = "Chris", viewFor = "Chris")) }

    @Test fun serviceMail() = shoot("service-mail") {
        ServiceScreen(StatusUiState(view = mailView), "Messaging", "Mail", muted = false, onMute = {}, onRefresh = {}, onBack = {})
    }

    // a card whose parts have charts of their own: Bluetooth's devices, visible (green) and connected (mauve), under its response time
    private fun beat(d: String, ms: Int) = Spark(true, listOf(SparkPath("lhb", d)), "Average response time, last 24 hours: Hestia $ms ms")
    private val smartHome = GroupView(
        "Smart home",
        listOf(
            ServiceView(ID = "home", Name = "MA Home Assistant", Host = "ma-hass.rootiest.dev", State = "up", Shown = "up", Uptime = "99.95% over 60 days", Bar = public.Groups[0].Services[0].Bar, Icon = "rootiest-hass"),
            ServiceView(
                ID = "ma-zigbee", PartOf = "home", Name = "MA Zigbee", Host = "zigbee2mqtt", Direct = true, State = "up", Shown = "up", Uptime = "99.98% over 60 days",
                Bar = public.Groups[0].Services[0].Bar, Icon = "rootiest-zigbee", Detail = "12 devices",
                Spark = beat("M2.0 41.6L4.9 41.6L7.8 41.6L10.7 41.6L13.6 41.6L16.5 41.6L19.4 41.6L22.3 41.6L25.1 41.6L28.0 41.6L30.9 41.6L33.8 41.6L36.7 41.6L39.6 41.6L42.5 41.6L45.4 41.6L48.3 41.6L51.2 41.6L54.1 41.6L57.0 41.6L59.9 41.6L62.8 41.6L65.7 41.6L68.6 41.6L71.4 41.6L74.3 41.6L77.2 41.6L80.1 41.6L83.0 41.6L85.9 41.6L88.8 41.6L91.7 41.6L94.6 41.6L97.5 41.6L100.4 41.6L103.3 41.6L106.2 41.6L109.1 41.6L112.0 41.6L114.9 41.6L117.7 41.6L120.6 41.6L123.5 41.6L126.4 41.6L129.3 41.6L132.2 41.6L135.1 41.6L138.0 41.6", 1),
            ),
            ServiceView(
                ID = "ma-bluetooth", PartOf = "home", Name = "MA Bluetooth", Host = "hci0", Direct = true, State = "up", Shown = "up", Uptime = "100.00% over 60 days",
                Bar = public.Groups[0].Services[0].Bar, Icon = "rootiest-bluetooth", Detail = "0 of 36 devices connected",
                Spark = beat("M2.0 33.0L4.9 34.7L7.8 31.3L10.7 33.0L13.6 34.7L16.5 31.2L19.4 33.1L22.3 34.7L25.1 31.2L28.0 33.1L30.9 34.7L33.8 31.2L36.7 33.1L39.6 34.7L42.5 31.2L45.4 33.2L48.3 34.6L51.2 31.2L54.1 33.2L57.0 34.6L59.9 31.2L62.8 33.2L65.7 34.6L68.6 31.2L71.4 33.3L74.3 34.6L77.2 31.1L80.1 33.3L83.0 34.6L85.9 31.1L88.8 33.3L91.7 34.5L94.6 31.1L97.5 33.4L100.4 34.5L103.3 31.1L106.2 33.4L109.1 34.5L112.0 31.1L114.9 33.4L117.7 34.5L120.6 31.1L123.5 33.5L126.4 34.4L129.3 31.1L132.2 33.5L135.1 34.4L138.0 31.1", 26),
                Runs = listOf(
                    MiniChart("Devices", "24 h", "0 of 36", Spark(true, listOf(SparkPath("lvis", "M2.0 7.0L4.5 8.6L6.9 7.5L9.4 7.1L11.9 9.2L14.3 9.9L16.8 8.4L19.3 8.8L21.7 10.8L24.2 10.4L26.7 8.8L29.1 9.8L31.6 11.2L34.1 9.7L36.6 8.6L39.0 10.0L41.5 10.3L44.0 8.3L46.4 7.7L48.9 9.2L51.4 8.5L53.8 6.3L56.3 6.6L58.8 7.8L61.2 6.2L63.7 4.6L66.2 5.6L68.6 6.2L71.1 4.2L73.6 3.5L76.0 5.1L78.5 4.9L81.0 3.0L83.4 3.5L85.9 5.2L88.4 4.4L90.9 3.1L93.3 4.6L95.8 5.9L98.3 4.7L100.7 4.3L103.2 6.4L105.7 7.1L108.1 5.7L110.6 6.3L113.1 8.5L115.5 8.3L118.0 7.1"), SparkPath("l1", "M2.0 22.0L4.5 22.0L6.9 22.0L9.4 22.0L11.9 22.0L14.3 22.0L16.8 22.0L19.3 22.0L21.7 22.0L24.2 22.0L26.7 22.0L29.1 22.0L31.6 22.0L34.1 22.0L36.6 22.0L39.0 22.0L41.5 22.0L44.0 22.0L46.4 22.0L48.9 22.0L51.4 22.0L53.8 22.0L56.3 22.0L58.8 22.0L61.2 22.0L63.7 22.0L66.2 22.0L68.6 22.0L71.1 22.0L73.6 22.0L76.0 20.9L78.5 20.9L81.0 20.9L83.4 20.9L85.9 22.0L88.4 22.0L90.9 22.0L93.3 22.0L95.8 22.0L98.3 22.0L100.7 22.0L103.2 22.0L105.7 22.0L108.1 22.0L110.6 22.0L113.1 22.0L115.5 22.0L118.0 22.0")), "Devices, last 24 hours: 0 of 36 connected now; 34 visible on average, 43 at most")),
                ),
            ),
        ),
    )

    @Test fun serviceHomeAssistant() = shoot("service-home-assistant") {
        ServiceScreen(StatusUiState(view = public.copy(Groups = listOf(smartHome))), "Smart home", "MA Home Assistant", muted = false, onMute = {}, onRefresh = {}, onBack = {})
    }

    @Test fun serviceDetail() = shoot("service-notes") {
        ServiceScreen(StatusUiState(view = public), "Personal", "Notes", muted = false, onMute = {}, onRefresh = {}, onBack = {})
    }

    @Test fun settings() = settings("settings")

    private fun settings(name: String) = shoot(name) {
        SettingsScreen(
            Appearance.System, onAppearance = {}, serviceList = ServiceListMode.All, onServiceList = {},
            timeFormat = times, onTimeFormat = {}, mutedCount = 0, notifyAfter = NotifyAfter.Five, onNotifyAfter = {},
            onOpenWatchList = {}, refreshInterval = RefreshInterval.Every15, onRefreshInterval = {}, onOpenLicenses = {}, onBack = {},
        )
    }

    // with notifications allowed: a row for each channel
    @Test fun settingsNotifications() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        dev.rootiest.status.Notifier.createChannels(app)
        settings("settings-notifications")
    }

    private val supportApi = dev.rootiest.status.data.SupportApi({ null })

    @Test fun supportTickets() = shoot("support-tickets") {
        val tickets = supportApi.parseList(javaClass.getResource("/support-tickets.json")!!.readText()).Tickets
        SupportScreen(dev.rootiest.status.SupportUiState(signedIn = true, tickets = tickets), onSignIn = {}, onRefresh = {}, onOpen = {}, onNew = {}, onBack = {})
    }

    @Test fun supportThread() = shoot("support-thread") {
        val thread = supportApi.parseThread(javaClass.getResource("/support-thread.json")!!.readText())
        TicketScreen(dev.rootiest.status.SupportUiState(signedIn = true, thread = thread), 1, onRefresh = {}, onLink = {}, onReply = {}, onClose = {}, onBack = {})
    }

    @Test fun supportNewTicket() = shoot("support-new-ticket") {
        val form = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString<dev.rootiest.status.data.TicketForm>(javaClass.getResource("/support-form.json")!!.readText())
        NewTicketScreen(
            dev.rootiest.status.SupportUiState(signedIn = true, form = form),
            dev.rootiest.status.data.reportProblemTicket("1.7.0 (10700)", "16 (API 36)", "Google Pixel 9 Pro"),
            onSignIn = {}, onSend = {}, onBack = {},
        )
    }

    @Test fun supportSignedOut() = shoot("support-signed-out") {
        SupportScreen(dev.rootiest.status.SupportUiState(signedIn = false), onSignIn = {}, onRefresh = {}, onOpen = {}, onNew = {}, onBack = {})
    }

    @Test fun supportGuestTickets() = shoot("support-guest-tickets") {
        val tickets = supportApi.parseList(javaClass.getResource("/support-tickets.json")!!.readText()).Tickets
        SupportScreen(
            dev.rootiest.status.SupportUiState(signedIn = true, name = "Pat", email = "pat@example.com", guest = true, tickets = tickets),
            onSignIn = {}, onRefresh = {}, onOpen = {}, onNew = {}, onBack = {},
        )
    }

    @Test fun supportGuestForm() = shoot("support-guest-form") {
        val form = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString<dev.rootiest.status.data.TicketForm>(javaClass.getResource("/support-guest-form.json")!!.readText())
        GuestSupportScreen(dev.rootiest.status.SupportUiState(guestForm = form), onSend = {}, onSignInLink = {}, onAgain = {}, onBack = {})
    }

    @Test fun supportGuestSent() = shoot("support-guest-sent") {
        GuestSupportScreen(dev.rootiest.status.SupportUiState(guestSent = "pat@example.com"), onSend = {}, onSignInLink = {}, onAgain = {}, onBack = {})
    }

    // The widget, drawn by Glance into the RemoteViews a launcher would show, from a cached snapshot (no network).
    private fun widget(name: String, scope: WidgetScope, size: DpSize) {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        StatusCache(context).save(staff)
        val id = 42
        WidgetStore(context).setScope(id, scope)
        val views = runBlocking { StatusWidget().compose(context, AppWidgetId(id), size = size) }
        val host = FrameLayout(context)
        val density = context.resources.displayMetrics.density
        val view = views.apply(context, host)
        host.addView(view, FrameLayout.LayoutParams((size.width.value * density).toInt(), (size.height.value * density).toInt()))
        host.measure(0, 0)
        host.layout(0, 0, host.measuredWidth, host.measuredHeight)
        // drawn to a bitmap: the view has no activity to capture it from
        host.drawToBitmap().captureRoboImage("src/test/screenshots/$name.png")
    }

    // ---- the history screen, from made-up series so the picture never changes: a day at 5 minutes a bucket, from a fixed moment ----

    private val historyFrom = 1_796_860_800L // 2026-12-10 00:00 UTC
    private val historyStep = 300L
    private val historyT = (0 until 288).map { historyFrom + it * historyStep }

    private fun wave(i: Int, base: Double, swing: Double, period: Int) = base + swing * kotlin.math.sin(i * 2 * Math.PI / period)

    private val historySources = listOf(
        HistorySource("eff|gitea", "check", "services", "Code", "Gitea", "%"),
        HistorySource("svc|gitea|heracles", "check", "services", "Code", "Gitea on Heracles", "ms"),
        HistorySource("svc|gitea|atlas", "check", "services", "Code", "Gitea on Atlas", "ms"),
        HistorySource("host|atlas", "check", "servers", "Atlas", "Health", "%"),
        HistorySource("host|heracles", "check", "servers", "Heracles", "Health", "%"),
        HistorySource("vitals|atlas|load", "metric", "servers", "Atlas", "Load", ""),
        HistorySource("vitals|heracles|load", "metric", "servers", "Heracles", "Load", ""),
        HistorySource("vitals|atlas|disk_used_pct", "metric", "servers", "Atlas", "Disk used", "%"),
        HistorySource("net|atlas|rtt_ms", "metric", "servers", "Atlas", "Round trip", "ms"),
    )

    private fun check(key: String, dip: IntRange = IntRange.EMPTY, ms: Double = 0.0, standbyFrom: Int = 288) = HistorySeries(
        key, "check", t = historyT, n = historyT.map { 5L },
        up = historyT.indices.map { i -> if (i >= standbyFrom) null else if (i in dip) 0.6 else 1.0 },
        ms = historyT.indices.map { i -> if (ms == 0.0 || i >= standbyFrom) null else wave(i, ms, ms / 4, 48) },
        msMax = historyT.indices.map { i -> if (ms == 0.0 || i >= standbyFrom) null else (ms * 2).toLong() },
        worst = historyT.indices.map { i -> if (i in dip) "down" else "up" },
    )

    private fun metric(key: String, base: Double, swing: Double, period: Int, gap: IntRange = IntRange.EMPTY): HistorySeries {
        val idx = historyT.indices.filter { it !in gap }
        return HistorySeries(
            key, "metric", t = idx.map { historyT[it] }, n = idx.map { 5L },
            mean = idx.map { wave(it, base, swing, period) }, low = idx.map { wave(it, base, swing, period) - swing / 2 },
            high = idx.map { wave(it, base, swing, period) + swing / 2 },
        )
    }

    private val historyAnswer = SeriesAnswer(
        historyFrom, historyFrom + 86_400, historyStep,
        listOf(
            check("eff|gitea", dip = 150..156),
            check("svc|gitea|heracles", dip = 150..156, ms = 180.0),
            check("svc|gitea|atlas", ms = 240.0, standbyFrom = 200), // a copy that went to standby
            check("host|atlas"),
            check("host|heracles", dip = 60..63),
            metric("vitals|atlas|load", 1.2, 0.8, 96),
            metric("vitals|heracles|load", 2.4, 1.1, 72),
            metric("vitals|atlas|disk_used_pct", 79.0, 0.4, 288),
            metric("net|atlas|rtt_ms", 1.6, 0.3, 36, gap = 100..140), // the heartbeat was away for a while
        ),
    )

    @Composable
    private fun history(keys: List<String>, layout: HistoryLayout = HistoryLayout()) = HistoryScreen(
        HistoryUiState(historySources, layout.copy(keys = keys), mapOf(PAGE to historyAnswer)),
        title = "",
        onAction = {}, onBack = {},
    )

    @Test fun historyServiceDark() = shoot("history-service-dark") {
        history(listOf("eff|gitea", "svc|gitea|heracles", "svc|gitea|atlas"))
    }

    @Test fun historyServersLight() = shoot("history-servers-light", dark = false) {
        history(listOf("host|atlas", "host|heracles", "vitals|atlas|load", "vitals|heracles|load", "net|atlas|rtt_ms"), HistoryLayout(hiddenLines = setOf("host|heracles")))
    }

    // the web page's other ways of drawing: steps, uptime as strips, a renamed source and a hidden label, without the band
    @Test fun historyStripsDark() = shoot("history-strips-dark") {
        history(
            listOf("eff|gitea", "svc|gitea|heracles", "svc|gitea|atlas", "vitals|atlas|load", "vitals|heracles|load"),
            HistoryLayout(style = LineStyle.Stepped, uptime = UptimeAs.Strips, band = false, names = mapOf("vitals|atlas|load" to "Atlas CPU"),
                hiddenLabels = setOf("svc|gitea|atlas")),
        )
    }

    private val large = DpSize(250.dp, 180.dp)

    @Test fun widgetAll() = widget("widget-all", WidgetScope.All, large)

    @Test fun widgetServers() = widget("widget-servers", WidgetScope.Servers, large)

    @Test fun widgetGroup() = widget("widget-group-code", WidgetScope.Group("Code"), large)

    @Test fun widgetSmall() = widget("widget-small", WidgetScope.All, DpSize(180.dp, 60.dp))
}
