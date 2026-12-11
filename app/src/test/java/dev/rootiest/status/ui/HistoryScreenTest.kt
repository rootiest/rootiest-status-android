package dev.rootiest.status.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.rootiest.status.StatusUiState
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTouchInput
import dev.rootiest.status.data.HistoryLayout
import dev.rootiest.status.data.LineStyle
import dev.rootiest.status.data.UptimeAs
import dev.rootiest.status.data.ViewRange
import dev.rootiest.status.data.HistorySeries
import dev.rootiest.status.data.HistorySource
import dev.rootiest.status.data.HostView
import dev.rootiest.status.data.SeriesAnswer
import dev.rootiest.status.data.ServiceListMode
import dev.rootiest.status.data.StatusApi
import dev.rootiest.status.ui.theme.RootiestTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The history screen under Robolectric: HistoryScreen takes its whole state as an argument, so each test sets a HistoryUiState and
// checks what it shows and which callbacks a tap makes.
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h1600dp") // tall enough that every chart is on screen and can be tapped
class HistoryScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val sources = listOf(
        HistorySource("eff|gitea", "check", "services", "Code", "Gitea", "%"),
        HistorySource("eff|vault", "check", "services", "Accounts", "Vault", "%"),
        HistorySource("vitals|atlas|load", "metric", "servers", "Atlas", "Load", ""),
    )
    private val t = (0 until 12).map { 1_796_860_800L + it * 300 }
    private val answer = SeriesAnswer(
        t.first(), t.last() + 300, 300,
        listOf(
            HistorySeries("eff|gitea", "check", t = t, n = t.map { 5L }, up = t.map { 1.0 }, ms = t.map { null }, msMax = t.map { null }, worst = t.map { "up" }),
            HistorySeries("vitals|atlas|load", "metric", t = t, n = t.map { 5L }, mean = t.map { 0.5 }, low = t.map { 0.1 }, high = t.map { 0.9 }),
        ),
    )

    private val actions = mutableListOf<HistoryAction>()

    private fun show(state: HistoryUiState) = compose.setContent {
        RootiestTheme(dark = true) {
            HistoryScreen(state, title = "Gitea", onAction = { actions += it }, onBack = {})
        }
    }

    private fun state(keys: List<String>, layout: HistoryLayout = HistoryLayout(), answers: Map<String, SeriesAnswer> = mapOf(PAGE to answer), zoomed: Set<String> = emptySet()) =
        HistoryUiState(sources, layout.copy(keys = keys), answers, zoomed = zoomed)

    @Test
    fun drawsAChartPerKindWithItsLegend() {
        show(state(listOf("eff|gitea", "vitals|atlas|load")))
        compose.onNodeWithText("Uptime").assertIsDisplayed()
        compose.onNodeWithText("Load").assertIsDisplayed()
        compose.onNodeWithText("Atlas: Load").assertIsDisplayed() // a server's figure is named after the server
        compose.onAllNodesWithText("Gitea").assertCountEquals(2) // the subtitle (what it was opened for) and the legend
    }

    @Test
    fun aLegendEntryHidesItsLineAndAChipChangesTheRange() {
        show(state(listOf("eff|gitea", "vitals|atlas|load")))
        compose.onNodeWithContentDescription("Hide Atlas: Load").performClick()
        compose.onNodeWithText("7d").performClick()
        assertEquals(listOf(HistoryAction.ToggleLine("vitals|atlas|load"), HistoryAction.Range(PAGE, ViewRange("7d"))), actions)
    }

    @Test
    fun aHiddenLineSaysSoAndTheSheetAddsSources() {
        show(state(listOf("eff|gitea", "vitals|atlas|load"), HistoryLayout(hiddenLines = setOf("vitals|atlas|load"))))
        compose.onNodeWithContentDescription("Show Atlas: Load").assertIsDisplayed()
        compose.onNodeWithContentDescription("Choose what to chart").performClick()
        compose.onNodeWithText("2 of 3 shown").assertIsDisplayed()
        compose.onNodeWithText("Vault").performClick()
        assertEquals(listOf(HistoryAction.Keys(listOf("eff|gitea", "vitals|atlas|load", "eff|vault"))), actions)
    }

    @Test
    fun aLongPressOffersRenamingAndHidingTheLabel() {
        show(state(listOf("eff|gitea", "vitals|atlas|load"), HistoryLayout(names = mapOf("vitals|atlas|load" to "Atlas CPU"))))
        compose.onNodeWithContentDescription("Hide Atlas CPU").performTouchInput { longClick() }
        compose.onNodeWithText("Rename…").assertIsDisplayed() // its dialog is left out here: a text field in a dialog never lets Robolectric idle
        compose.onNodeWithText("Use its own name (Atlas: Load)").performClick()
        compose.onNodeWithContentDescription("Hide Atlas CPU").performTouchInput { longClick() }
        compose.onNodeWithText("Hide label").performClick()
        assertEquals(listOf(HistoryAction.Rename("vitals|atlas|load", ""), HistoryAction.HideLabel("vitals|atlas|load")), actions)
    }

    @Test
    fun aChartWithEveryLineHiddenSaysSo() {
        show(state(listOf("eff|gitea"), HistoryLayout(hiddenLines = setOf("eff|gitea"))))
        compose.onNodeWithText("Every line here is hidden: tap a name below to show it.").assertIsDisplayed()
        compose.onNodeWithText("Nothing recorded in this time.").assertDoesNotExist()
    }

    @Test
    fun namesAndHiddenLabelsShow() {
        show(state(listOf("eff|gitea", "vitals|atlas|load"), HistoryLayout(names = mapOf("eff|gitea" to "Git"), hiddenLabels = setOf("vitals|atlas|load"))))
        compose.onNodeWithText("Git").assertIsDisplayed()
        compose.onNodeWithText("Atlas: Load").assertDoesNotExist() // its label is hidden; its line is still drawn
        compose.onNodeWithContentDescription("Show 1 hidden labels").performClick()
        assertEquals(listOf(HistoryAction.ShowLabels(listOf("vitals|atlas|load"))), actions)
    }

    @Test
    fun aChartTakesARangeOfItsOwnAndZoomsOut() {
        val own = HistoryLayout(charts = mapOf("u:" to ViewRange("7d")))
        show(state(listOf("eff|gitea", "vitals|atlas|load"), own, mapOf(PAGE to answer, "u:" to answer), zoomed = setOf("uptime")))
        compose.onAllNodesWithText("7d").assertCountEquals(2) // the page's chip, and the load chart's own range
        compose.onAllNodesWithText("page range").assertCountEquals(1) // uptime follows the page
        compose.onNodeWithText("page range").performClick()
        compose.onAllNodesWithText("90d").onLast().performClick() // the chart's menu, not the page's chip
        compose.onNodeWithContentDescription("Zoom out of Uptime").performClick()
        assertEquals(listOf(HistoryAction.Range("uptime", ViewRange("90d")), HistoryAction.Unzoom("uptime")), actions)
    }

    @Test
    fun theMenuSetsTheStyleAndKeepsTheLayout() {
        show(state(listOf("eff|gitea")))
        compose.onNodeWithContentDescription("Style and layout").performClick()
        compose.onNodeWithText("Stepped").performClick()
        compose.onNodeWithText("A strip each").performClick()
        compose.onNodeWithText("Lowest to highest").performClick()
        compose.onNodeWithText("Save layout…").performClick()
        assertEquals(
            listOf(HistoryAction.Style(LineStyle.Stepped), HistoryAction.Uptime(UptimeAs.Strips), HistoryAction.Band(false), HistoryAction.SaveFile),
            actions,
        )
    }

    @Test
    fun uptimeAsStripsReadsABucket() {
        show(state(listOf("eff|gitea"), HistoryLayout(uptime = UptimeAs.Strips)))
        compose.onNodeWithText("Tap the chart to read its values.").assertIsDisplayed()
    }

    @Test
    fun aRefusalOffersToTryAgain() {
        show(HistoryUiState(sources, HistoryLayout(keys = listOf("eff|gitea")), error = "HTTP 503"))
        compose.onNodeWithText("The history could not be loaded: HTTP 503").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(listOf(HistoryAction.Retry), actions)
    }

    @Test
    fun nothingChosenSaysHowToChoose() {
        show(state(emptyList()))
        compose.onNodeWithText("Choose what to chart with the list button above.").assertIsDisplayed()
    }

    @Test
    fun actionsChangeTheLayout() {
        val l = HistoryLayout(keys = listOf("a", "b"))
        assertEquals(setOf("a"), l.apply(HistoryAction.ToggleLine("a")).hiddenLines)
        assertEquals(emptySet<String>(), l.apply(HistoryAction.ToggleLine("a")).apply(HistoryAction.ToggleLine("a")).hiddenLines)
        assertEquals(mapOf("a" to "Name"), l.apply(HistoryAction.Rename("a", "  Name ")).names)
        assertEquals(emptyMap<String, String>(), l.apply(HistoryAction.Rename("a", "Name")).apply(HistoryAction.Rename("a", "")).names)
        assertEquals(setOf("b"), l.apply(HistoryAction.HideLabel("a")).apply(HistoryAction.HideLabel("b")).apply(HistoryAction.ShowLabels(listOf("a"))).hiddenLabels)
        val own = l.apply(HistoryAction.Range("ms", ViewRange("7d")))
        assertEquals(mapOf("ms" to ViewRange("7d")), own.charts)
        assertEquals(ViewRange("7d"), own.rangeOf("ms"))
        assertEquals(ViewRange("24h"), own.rangeOf("uptime"))
        assertEquals(emptyMap<String, ViewRange>(), own.apply(HistoryAction.Range("ms", null)).charts)
        assertEquals(ViewRange("90d"), l.apply(HistoryAction.Range(PAGE, ViewRange("90d"))).range)
        // the span a range covers
        assertEquals(100L to 200L, spanOf(ViewRange("custom", 100, 200), 1000, null))
        assertEquals(1000L - 7 * 86_400 to 1000L, spanOf(ViewRange("7d"), 1000, null))
        assertEquals(50L to 1000L, spanOf(ViewRange("all"), 1000, 50))
    }

    @Test
    fun axisLabelsDropTheUnitAndTrailingZeros() {
        assertEquals(400.0, niceCeil(360.0), 0.0) // a scale's top: labels 0, 100, 200, 300, 400
        assertEquals(1.0, niceCeil(0.9), 0.0)
        assertEquals(60.0, niceCeil(42.0), 0.0)
        assertEquals("90", axisValue(90.0, "ms"))
        assertEquals("3.5", axisValue(3.5, ""))
        assertEquals("0", axisValue(0.0, "Mbit/s"))
        assertEquals("99.75%", axisValue(99.75, "%"))
        assertEquals("100%", axisValue(100.0, "%"))
    }

    // ---- where it opens from ----

    private val public = StatusApi().parse(javaClass.getResource("/status-sample.json")!!.readText())

    @Test
    fun theServiceScreenOpensItsHistory() {
        // the sample is from a hub before the catalog id was sent: give one service its id
        val first = public.Groups.first()
        val svc = first.Services.first().copy(ID = "the-id")
        val view = public.copy(Groups = listOf(first.copy(Services = listOf(svc) + first.Services.drop(1))) + public.Groups.drop(1))
        val group = first
        val opened = mutableListOf<String>()
        compose.setContent {
            RootiestTheme(dark = true) {
                ServiceScreen(StatusUiState(view = view), group.Name, svc.Name, muted = false, onMute = {}, onRefresh = {}, onBack = {},
                    onOpenHistory = { opened += it })
            }
        }
        compose.onNodeWithContentDescription("History of ${svc.Name}").performClick()
        assertEquals(listOf(svc.ID), opened)
    }

    @Test
    fun noHistoryButtonWithoutTheCatalogId() {
        val group = public.Groups.first()
        val old = public.copy(Groups = listOf(group.copy(Services = group.Services.map { it.copy(ID = "") })))
        val svc = group.Services.first()
        compose.setContent {
            RootiestTheme(dark = true) {
                ServiceScreen(StatusUiState(view = old), group.Name, svc.Name, muted = false, onMute = {}, onRefresh = {}, onBack = {}, onOpenHistory = {})
            }
        }
        compose.onNodeWithContentDescription("History of ${svc.Name}").assertDoesNotExist()
    }

    @Test
    fun theHistoryButtonIsOnlyInTheTopBar() {
        var opened = 0
        compose.setContent {
            RootiestTheme(dark = true) {
                StatusScreen(StatusUiState(view = public.copy(Hosts = listOf(HostView("Atlas", "healthy")))), ServiceListMode.All, onRefresh = {},
                    onOpenService = { _, _ -> }, onSignIn = {}, onSignOut = {}, onOpenSettings = {}, onOpenHistory = { opened++ })
            }
        }
        compose.onNodeWithText("Servers").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("History").assertCountEquals(1)
        compose.onNodeWithContentDescription("History of the servers").assertDoesNotExist()
        compose.onNodeWithContentDescription("History").performClick()
        assertEquals(1, opened)
    }
}
