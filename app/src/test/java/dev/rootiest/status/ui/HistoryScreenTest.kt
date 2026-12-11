package dev.rootiest.status.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.rootiest.status.StatusUiState
import dev.rootiest.status.data.HistoryRange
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

    private val toggled = mutableListOf<String>()
    private val ranges = mutableListOf<HistoryRange>()
    private val keySets = mutableListOf<List<String>>()
    private var retries = 0

    private fun show(state: HistoryUiState) = compose.setContent {
        RootiestTheme(dark = true) {
            HistoryScreen(state, title = "Gitea", onRange = { ranges += it }, onKeys = { keySets += it }, onToggleLine = { toggled += it },
                onRetry = { retries++ }, onBack = {})
        }
    }

    @Test
    fun drawsAChartPerKindWithItsLegend() {
        show(HistoryUiState(sources, listOf("eff|gitea", "vitals|atlas|load"), HistoryRange.Day, answer))
        compose.onNodeWithText("Uptime").assertIsDisplayed()
        compose.onNodeWithText("Load").assertIsDisplayed()
        compose.onNodeWithText("Atlas: Load").assertIsDisplayed() // a server's figure is named after the server
        compose.onAllNodesWithText("Gitea").assertCountEquals(2) // the subtitle (what it was opened for) and the legend
    }

    @Test
    fun aLegendEntryHidesItsLineAndAChipChangesTheRange() {
        show(HistoryUiState(sources, listOf("eff|gitea", "vitals|atlas|load"), HistoryRange.Day, answer))
        compose.onNodeWithContentDescription("Hide Atlas: Load").performClick()
        assertEquals(listOf("vitals|atlas|load"), toggled)
        compose.onNodeWithText("7d").performClick()
        assertEquals(listOf(HistoryRange.Week), ranges)
    }

    @Test
    fun aHiddenLineSaysSoAndTheSheetAddsSources() {
        show(HistoryUiState(sources, listOf("eff|gitea", "vitals|atlas|load"), HistoryRange.Day, answer, hidden = setOf("vitals|atlas|load")))
        compose.onNodeWithContentDescription("Show Atlas: Load").assertIsDisplayed()
        compose.onNodeWithContentDescription("Choose what to chart").performClick()
        compose.onNodeWithText("2 of 3 shown").assertIsDisplayed()
        compose.onNodeWithText("Vault").performClick()
        assertEquals(listOf(listOf("eff|gitea", "vitals|atlas|load", "eff|vault")), keySets)
    }

    @Test
    fun aRefusalOffersToTryAgain() {
        show(HistoryUiState(sources, listOf("eff|gitea"), error = "HTTP 503"))
        compose.onNodeWithText("The history could not be loaded: HTTP 503").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun nothingChosenSaysHowToChoose() {
        show(HistoryUiState(sources, emptyList(), answer = answer))
        compose.onNodeWithText("Choose what to chart with the list button above.").assertIsDisplayed()
    }

    @Test
    fun axisLabelsDropTheUnitAndTrailingZeros() {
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
    fun theServersSectionOpensTheirHistory() {
        var opened = 0
        compose.setContent {
            RootiestTheme(dark = true) {
                StatusScreen(StatusUiState(view = public.copy(Hosts = listOf(HostView("Atlas", "healthy")))), ServiceListMode.All, onRefresh = {},
                    onOpenService = { _, _ -> }, onSignIn = {}, onSignOut = {}, onOpenSettings = {}, onOpenServersHistory = { opened++ })
            }
        }
        compose.onNodeWithContentDescription("History of the servers").performClick()
        assertEquals(1, opened)
    }
}
