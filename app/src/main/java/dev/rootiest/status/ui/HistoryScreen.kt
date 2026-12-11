package dev.rootiest.status.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.rootiest.status.R
import dev.rootiest.status.data.HistoryApi
import dev.rootiest.status.data.HistoryChart
import dev.rootiest.status.data.HistoryLayout
import dev.rootiest.status.data.HistoryRange
import dev.rootiest.status.data.HistorySource
import dev.rootiest.status.data.HistoryStore
import dev.rootiest.status.data.LayoutError
import dev.rootiest.status.data.LineStyle
import dev.rootiest.status.data.SeriesAnswer
import dev.rootiest.status.data.TimeFormat
import dev.rootiest.status.data.UptimeAs
import dev.rootiest.status.data.ViewRange
import dev.rootiest.status.data.address
import dev.rootiest.status.data.charted
import dev.rootiest.status.data.defaultKeys
import dev.rootiest.status.data.historyCharts
import dev.rootiest.status.data.parseLayoutFile
import dev.rootiest.status.data.serverKeys
import dev.rootiest.status.data.serviceKeys
import dev.rootiest.status.data.toJson
import dev.rootiest.status.data.withAddress
import dev.rootiest.status.ui.theme.palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

// The history screen: uptime, response times and the servers' figures over a range, from rootiest-hub's history API (HistoryApi),
// drawn with Vico in the app's palette, with the web history page's controls: preset and custom ranges, a range of its own for any
// chart, pinch to zoom in (finer data is fetched), names and hidden labels and lines, line styles, uptime as strips, the lowest-to-
// highest band, a layout kept between visits, layout files either side loads, and links to the same view on the web page.

// What the screen shows. sources is null until /api/sources has answered. answers holds the page's answer under "" and a chart with a
// range of its own under its id. zoomed holds the spans that came from zooming in, which zooming out goes back from.
data class HistoryUiState(
    val sources: List<HistorySource>? = null,
    val layout: HistoryLayout = HistoryLayout(),
    val answers: Map<String, SeriesAnswer> = emptyMap(),
    val loading: Boolean = false,
    val error: String? = null,
    val zoomed: Set<String> = emptySet(),
    val message: String? = null,
) {
    // the answer a chart draws from: its own when it has a range of its own, else the page's
    fun answerOf(chartId: String): SeriesAnswer? = if (chartId in layout.charts) answers[chartId] else answers[PAGE]
}

const val PAGE = "" // the page's own span, in answers and zoomed

// What a tap asks of the screen's owner.
sealed interface HistoryAction {
    data class Range(val chartId: String, val range: ViewRange?) : HistoryAction // chartId PAGE: the page's; null: the chart follows the page
    data class Zoom(val chartId: String, val from: Long, val to: Long) : HistoryAction
    data class Unzoom(val chartId: String) : HistoryAction
    data class Keys(val keys: List<String>) : HistoryAction
    data class ToggleLine(val key: String) : HistoryAction
    data class HideLabel(val key: String) : HistoryAction
    data class ShowLabels(val keys: Collection<String>) : HistoryAction
    data class Rename(val key: String, val name: String) : HistoryAction // "" goes back to the source's own name
    data class Style(val style: LineStyle) : HistoryAction
    data class Uptime(val uptime: UptimeAs) : HistoryAction
    data class Band(val on: Boolean) : HistoryAction
    data object SaveFile : HistoryAction
    data object LoadFile : HistoryAction
    data object Share : HistoryAction
    data object Reset : HistoryAction
    data object Retry : HistoryAction
    data object DismissMessage : HistoryAction
}

// About a bucket for every few pixels of a phone's chart.
private const val POINTS = 300

// Under ten minutes there is nothing finer to show, as on the web page.
internal const val MIN_ZOOM_SECONDS = 600L

private val layoutSaver = Saver<HistoryLayout, String>(save = { it.toJson() }, restore = { runCatching { parseLayoutFile(it) }.getOrNull() })

// applyAction is what a layout action does to the layout; zooming is left to the caller, which keeps where it zoomed from.
internal fun HistoryLayout.apply(a: HistoryAction): HistoryLayout = when (a) {
    is HistoryAction.Range -> if (a.chartId == PAGE) copy(range = a.range ?: ViewRange())
    else copy(charts = if (a.range == null) charts - a.chartId else charts + (a.chartId to a.range))
    is HistoryAction.Keys -> copy(keys = a.keys)
    is HistoryAction.ToggleLine -> copy(hiddenLines = if (a.key in hiddenLines) hiddenLines - a.key else hiddenLines + a.key)
    is HistoryAction.HideLabel -> copy(hiddenLabels = hiddenLabels + a.key)
    is HistoryAction.ShowLabels -> copy(hiddenLabels = hiddenLabels - a.keys.toSet())
    is HistoryAction.Rename -> a.name.trim().take(80).let { n -> copy(names = if (n.isEmpty()) names - a.key else names + (a.key to n)) }
    is HistoryAction.Style -> copy(style = a.style)
    is HistoryAction.Uptime -> copy(uptime = a.uptime)
    is HistoryAction.Band -> copy(band = a.on)
    else -> this
}

// The span a range covers now: a custom one as it is, a preset back from now, "all" from where the oldest source shown begins.
internal fun spanOf(r: ViewRange, now: Long, allFrom: Long?): Pair<Long, Long> = when {
    r.custom -> r.from to r.to
    r.preset == HistoryRange.All -> (allFrom ?: (now - 86_400)) to now
    else -> (now - (r.preset ?: HistoryRange.Day).seconds) to now
}

// The opened screen: loads the sources, then each span's series whenever the sources or the ranges change; keeps the layout (HistoryStore)
// so it opens as it was left. link is a status.rootiest.dev/history address it was opened for, whose view it shows.
@Composable
fun HistoryRoute(
    api: HistoryApi,
    store: HistoryStore?,
    title: String,
    serviceId: String,
    servers: Boolean,
    link: String = "",
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val place = if (link.isNotEmpty()) "all" else HistoryStore.placeOf(serviceId, servers)
    var sources by remember { mutableStateOf<List<HistorySource>?>(null) }
    var layout by rememberSaveable(stateSaver = layoutSaver) {
        mutableStateOf((store?.load(place) ?: HistoryLayout()).let { if (link.isNotEmpty()) it.withAddress(link) else it })
    }
    var answers by remember { mutableStateOf(mapOf<String, SeriesAnswer>()) }
    var zoomedFrom by remember { mutableStateOf(mapOf<String, ViewRange>()) } // where each zoom started, to go back to
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    val allFrom = remember { mutableMapOf<Set<String>, Long>() } // where "all" begins, by the sources it covers

    fun firstKeys(s: List<HistorySource>) = when {
        serviceId.isNotEmpty() -> serviceKeys(s, serviceId)
        servers -> serverKeys(s)
        else -> defaultKeys(s)
    }.ifEmpty { defaultKeys(s) }

    LaunchedEffect(attempt) {
        if (sources != null) return@LaunchedEffect
        loading = true
        runCatching { api.sources() }
            .onSuccess { s ->
                sources = s
                val offered = s.map { it.key }.toSet()
                val kept = layout.keys.filter { it in offered }
                layout = layout.copy(keys = kept.ifEmpty { firstKeys(s) })
            }
            .onFailure { error = it.message ?: "the sources could not be loaded"; loading = false }
    }
    // kept as it changes, once the sources are known (before that the keys may still be the defaults' placeholder)
    LaunchedEffect(layout, sources) { if (sources != null) store?.save(place, layout) }
    LaunchedEffect(sources, layout.keys, layout.range, layout.charts, attempt) {
        val s = sources ?: return@LaunchedEffect
        val byKey = s.associateBy { it.key }
        val charts = historyCharts(layout.keys, byKey)
        if (charts.isEmpty()) { answers = emptyMap(); loading = false; return@LaunchedEffect }
        loading = true
        error = null
        runCatching {
            val now = Instant.now().epochSecond
            // the page's span covers the charts without a range of their own; each of those has its own
            val spans = buildMap {
                val pageKeys = charts.filter { it.id !in layout.charts }.flatMap { c -> c.members.map { it.source.key } }.distinct()
                if (pageKeys.isNotEmpty()) put(PAGE, layout.range to pageKeys)
                charts.filter { it.id in layout.charts }.forEach { c -> put(c.id, layout.charts.getValue(c.id) to c.members.map { it.source.key }.distinct()) }
            }
            coroutineScope {
                spans.map { (id, rk) ->
                    async {
                        val (r, keys) = rk
                        val all = if (r.preset == HistoryRange.All) allFrom.getOrPut(keys.toSet()) {
                            // where the oldest of them begins, to two days or so
                            api.series(keys, now - 10 * 365 * 86_400L, now, 2000).series.mapNotNull { it.t.firstOrNull() }.minOrNull() ?: (now - 86_400)
                        } else null
                        val (from, to) = spanOf(r, now, all)
                        id to api.series(keys, from, to, POINTS)
                    }
                }.awaitAll().toMap()
            }
        }
            .onSuccess { answers = it }
            .onFailure { error = it.message ?: "the history could not be loaded" }
        loading = false
    }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = runCatching {
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)!!.use { it.write(layout.toJson().toByteArray()) } }
                "Saved the layout."
            }.getOrElse { "The layout could not be saved: ${it.message}" }
        }
    }
    val loadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = runCatching {
                val text = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } }
                val l = parseLayoutFile(text)
                val offered = sources.orEmpty().map { it.key }.toSet()
                val unknown = l.keys.count { it !in offered }
                val kept = l.keys.filter { it in offered }
                layout = l.copy(keys = kept.ifEmpty { firstKeys(sources.orEmpty()) })
                zoomedFrom = emptyMap()
                "Loaded the layout" + when (unknown) {
                    0 -> "."
                    1 -> "; 1 of its sources is not offered to you here and was left out."
                    else -> "; $unknown of its sources are not offered to you here and were left out."
                }
            }.getOrElse { e -> "That file could not be loaded: " + (if (e is LayoutError) e.message else "it is not a status history layout") }
        }
    }

    HistoryScreen(
        HistoryUiState(sources, layout, answers, loading, error, zoomedFrom.keys, message),
        title = title,
        onAction = { a ->
            when (a) {
                is HistoryAction.Zoom -> {
                    if (a.to - a.from < MIN_ZOOM_SECONDS) return@HistoryScreen
                    val own = a.chartId != PAGE && a.chartId in layout.charts
                    val id = if (own) a.chartId else PAGE
                    if (id !in zoomedFrom) zoomedFrom = zoomedFrom + (id to layout.rangeOf(if (own) a.chartId else null))
                    layout = layout.apply(HistoryAction.Range(id, ViewRange("custom", a.from, a.to)))
                }
                is HistoryAction.Unzoom -> {
                    val back = zoomedFrom[a.chartId] ?: if (a.chartId == PAGE) ViewRange() else return@HistoryScreen
                    zoomedFrom = zoomedFrom - a.chartId
                    layout = layout.apply(HistoryAction.Range(a.chartId, back))
                }
                is HistoryAction.Range -> {
                    zoomedFrom = zoomedFrom - a.chartId
                    layout = layout.apply(a)
                }
                HistoryAction.SaveFile -> saveLauncher.launch("status-history-" + LocalDate.now() + ".json")
                HistoryAction.LoadFile -> loadLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                HistoryAction.Share -> context.startActivity(
                    Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, layout.address()), "Share this view"),
                )
                HistoryAction.Reset -> {
                    layout = HistoryLayout(keys = firstKeys(sources.orEmpty()))
                    zoomedFrom = emptyMap()
                    message = "The layout is back to its defaults."
                }
                HistoryAction.Retry -> attempt++
                HistoryAction.DismissMessage -> message = null
                else -> layout = layout.apply(a)
            }
        },
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(state: HistoryUiState, title: String, onAction: (HistoryAction) -> Unit, onBack: () -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    var choosingDates by rememberSaveable { mutableStateOf(false) }
    val layout = state.layout
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("History")
                        if (title.isNotEmpty()) Text(title, style = MaterialTheme.typography.bodySmall, color = palette.Subtext0)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back") }
                },
                actions = {
                    if (state.sources != null) {
                        IconButton(onClick = { picking = true }) {
                            Icon(painterResource(R.drawable.ic_tabler_list_check), contentDescription = "Choose what to chart")
                        }
                        LayoutMenu(layout, onAction)
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HistoryRange.entries.forEach { r ->
                    FilterChip(selected = layout.range.range == r.label, onClick = { onAction(HistoryAction.Range(PAGE, ViewRange(r.label))) }, label = { Text(r.label) })
                }
                FilterChip(selected = layout.range.custom, onClick = { choosingDates = true }, label = { Text("Dates…") })
            }
            val format = LocalTimeFormat.current
            state.answers[PAGE]?.let { a ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        spanText(a.from, a.to, format),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.Subtext0,
                        modifier = Modifier.weight(1f),
                    )
                    if (PAGE in state.zoomed) {
                        TextButton(onClick = { onAction(HistoryAction.Unzoom(PAGE)) }) { Text("Zoom out") }
                    }
                }
            }
            val byKey = state.sources.orEmpty().associateBy { it.key }
            val charts = historyCharts(layout.keys, byKey)
            val colors = lineColors(layout.keys)
            LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp), modifier = Modifier.fillMaxSize()) {
                state.message?.let { m ->
                    item(key = "message") {
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(m, style = MaterialTheme.typography.bodySmall, color = palette.Text, modifier = Modifier.weight(1f))
                            TextButton(onClick = { onAction(HistoryAction.DismissMessage) }) { Text("OK") }
                        }
                    }
                }
                state.error?.let { e ->
                    item(key = "error") {
                        Column(Modifier.padding(top = 8.dp)) {
                            ErrorBanner("The history could not be loaded: $e")
                            TextButton(onClick = { onAction(HistoryAction.Retry) }) { Text("Try again") }
                        }
                    }
                }
                when {
                    state.sources == null && state.error == null || state.loading && state.answers.isEmpty() -> item(key = "loading") {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    }
                    charts.isEmpty() && state.sources != null -> item(key = "empty") {
                        Text(
                            if (state.sources.isEmpty()) "There is nothing to chart." else "Choose what to chart with the list button above.",
                            color = palette.Subtext0,
                            modifier = Modifier.padding(top = 16.dp),
                        )
                    }
                    else -> items(charts, key = { it.id }) { chart ->
                        val answer = state.answerOf(chart.id)
                        Box(Modifier.padding(top = 12.dp)) {
                            ChartCard(chart, answer, layout, colors, own = chart.id in layout.charts, zoomed = chart.id in state.zoomed, onAction = onAction)
                        }
                    }
                }
                if (charts.isNotEmpty()) item(key = "hint") {
                    Text(
                        "Pinch a chart to zoom in, tap it to read its values. Tap a name to hide its line, hold it to rename it or hide its label.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.Overlay0,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        }
    }
    if (picking && state.sources != null) {
        ModalBottomSheet(onDismissRequest = { picking = false }) {
            SourcePicker(state.sources, layout.keys) { onAction(HistoryAction.Keys(it)) }
        }
    }
    if (choosingDates) {
        DatesDialog(layout.range, onDismiss = { choosingDates = false }) { r ->
            choosingDates = false
            onAction(HistoryAction.Range(PAGE, r))
        }
    }
}

// The span shown, as the web page's From and To.
internal fun spanText(from: Long, to: Long, format: TimeFormat): String {
    val zone = if (format.utc) ZoneOffset.UTC else ZoneId.systemDefault()
    val f = DateTimeFormatter.ofPattern("d MMM yyyy, " + if (format.hour24) "HH:mm" else "h:mm a", Locale.getDefault()).withZone(zone)
    return f.format(Instant.ofEpochSecond(from)) + " – " + f.format(Instant.ofEpochSecond(to))
}

// Custom dates: from the start of the first day to the end of the last (or now, for today), in the app's time zone.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatesDialog(current: ViewRange, onDismiss: () -> Unit, onPick: (ViewRange) -> Unit) {
    val format = LocalTimeFormat.current
    val zone = if (format.utc) ZoneOffset.UTC else ZoneId.systemDefault()
    // the picker works in UTC midnights; the chosen days are then read in the app's zone
    fun toPicker(sec: Long) = Instant.ofEpochSecond(sec).atZone(zone).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val picker = rememberDateRangePickerState(
        initialSelectedStartDateMillis = if (current.custom) toPicker(current.from) else null,
        initialSelectedEndDateMillis = if (current.custom) toPicker(current.to - 1) else null,
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = picker.selectedStartDateMillis != null,
                onClick = {
                    val start = Instant.ofEpochMilli(picker.selectedStartDateMillis!!).atZone(ZoneOffset.UTC).toLocalDate()
                    val end = Instant.ofEpochMilli(picker.selectedEndDateMillis ?: picker.selectedStartDateMillis!!).atZone(ZoneOffset.UTC).toLocalDate()
                    val from = start.atStartOfDay(zone).toEpochSecond()
                    val to = minOf(end.plusDays(1).atStartOfDay(zone).toEpochSecond(), Instant.now().epochSecond)
                    if (to > from) onPick(ViewRange("custom", from, to)) else onDismiss()
                },
            ) { Text("Show") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DateRangePicker(state = picker, title = { Text("Dates to chart", modifier = Modifier.padding(start = 24.dp, top = 16.dp)) }, modifier = Modifier.weight(1f))
    }
}

// The layout menu: how lines are drawn, uptime as lines or strips, the band, and the layout itself (a link, a file, the defaults).
@Composable
private fun LayoutMenu(layout: HistoryLayout, onAction: (HistoryAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "Style and layout") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MenuHeading("Lines")
            LineStyle.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.id.replaceFirstChar { it.uppercase() }) },
                    leadingIcon = { RadioButton(selected = layout.style == s, onClick = null) },
                    onClick = { onAction(HistoryAction.Style(s)) },
                )
            }
            MenuHeading("Uptime as")
            UptimeAs.entries.forEach { u ->
                DropdownMenuItem(
                    text = { Text(if (u == UptimeAs.Line) "Lines" else "A strip each") },
                    leadingIcon = { RadioButton(selected = layout.uptime == u, onClick = null) },
                    onClick = { onAction(HistoryAction.Uptime(u)) },
                )
            }
            DropdownMenuItem(
                text = { Text("Lowest to highest") },
                leadingIcon = { Checkbox(checked = layout.band, onCheckedChange = null) },
                onClick = { onAction(HistoryAction.Band(!layout.band)) },
            )
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Share link") }, onClick = { open = false; onAction(HistoryAction.Share) })
            DropdownMenuItem(text = { Text("Save layout…") }, onClick = { open = false; onAction(HistoryAction.SaveFile) })
            DropdownMenuItem(text = { Text("Load layout…") }, onClick = { open = false; onAction(HistoryAction.LoadFile) })
            DropdownMenuItem(text = { Text("Reset layout") }, onClick = { open = false; onAction(HistoryAction.Reset) })
        }
    }
}

@Composable
private fun MenuHeading(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = palette.Subtext0,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 2.dp),
    )
}

// The sources sheet: every source the viewer may chart, grouped as on the web page, each with a box to show it and what it charts.
@Composable
private fun SourcePicker(sources: List<HistorySource>, keys: List<String>, onKeys: (List<String>) -> Unit) {
    val titles = linkedMapOf("services" to "Services", "servers" to "Servers", "checks" to "Checks", "containers" to "Containers", "other" to "Other")
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
        item(key = "head") {
            Text("${keys.size} of ${sources.size} shown", style = MaterialTheme.typography.bodySmall, color = palette.Subtext0)
        }
        titles.forEach { (section, title) ->
            val inSection = sources.filter { it.section == section }
            if (inSection.isEmpty()) return@forEach
            item(key = "section:$section") {
                Text(title, style = MaterialTheme.typography.titleSmall, color = palette.Subtext0, modifier = Modifier.padding(top = 16.dp))
            }
            inSection.groupBy { it.group }.toSortedMap().forEach { (group, list) ->
                if (group.isNotEmpty()) item(key = "group:$section/$group") {
                    Text(group, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
                }
                items(list, key = { "src:" + it.key }) { s ->
                    val on = s.key in keys
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { onKeys(if (on) keys - s.key else keys + s.key) },
                    ) {
                        Checkbox(checked = on, onCheckedChange = null, modifier = Modifier.padding(end = 8.dp, top = 6.dp, bottom = 6.dp))
                        Text(s.label + s.charted())
                    }
                }
            }
        }
    }
}

// The chart ids in a layout's order, for tests.
internal fun chartIds(state: HistoryUiState): List<String> = historyCharts(state.layout.keys, state.sources.orEmpty().associateBy { it.key }).map(HistoryChart::id)
