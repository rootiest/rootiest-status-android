package dev.rootiest.status.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModel
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.LineCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarkerController
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarkerVisibilityListener
import com.patrykandpatrick.vico.compose.cartesian.marker.DefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.rememberDefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import dev.rootiest.status.R
import dev.rootiest.status.data.HistoryApi
import dev.rootiest.status.data.HistoryChart
import dev.rootiest.status.data.HistoryRange
import dev.rootiest.status.data.HistorySource
import dev.rootiest.status.data.SeriesAnswer
import dev.rootiest.status.data.TimeFormat
import dev.rootiest.status.data.defaultKeys
import dev.rootiest.status.data.displayName
import dev.rootiest.status.data.formatValue
import dev.rootiest.status.data.historyCharts
import dev.rootiest.status.data.runs
import dev.rootiest.status.data.serverKeys
import dev.rootiest.status.data.serviceKeys
import dev.rootiest.status.data.values
import dev.rootiest.status.ui.theme.palette
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

// The history screen: uptime, response times and the servers' figures over a range, from rootiest-hub's history API (HistoryApi),
// drawn with Vico in the app's palette. It opens for one service (its uptime and per-server response times), for the servers (their
// health, load, memory, disk and network), or for the first services; the sources sheet picks others.

// What the screen shows. sources is null until /api/sources has answered.
data class HistoryUiState(
    val sources: List<HistorySource>? = null,
    val keys: List<String> = emptyList(),
    val range: HistoryRange = HistoryRange.Day,
    val answer: SeriesAnswer? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val hidden: Set<String> = emptySet(), // sources whose line is hidden (tap its legend entry)
)

// About a bucket for every few pixels of a phone's chart.
private const val POINTS = 300

// The opened screen: loads the sources, then the series whenever the sources or the range change. The range, the sources and the
// hidden lines survive a rotation.
@Composable
fun HistoryRoute(api: HistoryApi, title: String, serviceId: String, server: String, servers: Boolean, onBack: () -> Unit) {
    var sources by remember { mutableStateOf<List<HistorySource>?>(null) }
    var keys by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var range by rememberSaveable { mutableStateOf(HistoryRange.Day) }
    var hidden by rememberSaveable { mutableStateOf(listOf<String>()) }
    var answer by remember { mutableStateOf<SeriesAnswer?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }

    LaunchedEffect(attempt) {
        if (sources != null) return@LaunchedEffect
        loading = true
        runCatching { api.sources() }
            .onSuccess { s ->
                sources = s
                if (keys == null) keys = when {
                    serviceId.isNotEmpty() -> serviceKeys(s, serviceId)
                    servers || server.isNotEmpty() -> serverKeys(s, server)
                    else -> defaultKeys(s)
                }.ifEmpty { defaultKeys(s) }
            }
            .onFailure { error = it.message ?: "the sources could not be loaded"; loading = false }
    }
    LaunchedEffect(sources, keys, range, attempt) {
        val k = keys?.filter { key -> sources?.any { it.key == key } == true } ?: return@LaunchedEffect
        if (k.isEmpty()) { answer = null; loading = false; return@LaunchedEffect }
        loading = true
        error = null
        runCatching {
            val now = Instant.now().epochSecond
            val from = if (range == HistoryRange.All) {
                // where the oldest of them begins, to two days or so
                val probe = api.series(k, now - 10 * 365 * 86_400L, now, 2000)
                probe.series.mapNotNull { it.t.firstOrNull() }.minOrNull() ?: (now - 86_400)
            } else now - range.seconds
            api.series(k, from, now, POINTS)
        }
            .onSuccess { answer = it }
            .onFailure { error = it.message ?: "the history could not be loaded" }
        loading = false
    }

    HistoryScreen(
        HistoryUiState(sources, keys.orEmpty(), range, answer, loading, error, hidden.toSet()),
        title = title,
        onRange = { range = it },
        onKeys = { keys = it },
        onToggleLine = { key -> hidden = if (key in hidden) hidden - key else hidden + key },
        onRetry = { attempt++ },
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    state: HistoryUiState,
    title: String,
    onRange: (HistoryRange) -> Unit,
    onKeys: (List<String>) -> Unit,
    onToggleLine: (String) -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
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
                    FilterChip(selected = r == state.range, onClick = { onRange(r) }, label = { Text(r.label) })
                }
            }
            val byKey = state.sources.orEmpty().associateBy { it.key }
            val charts = historyCharts(state.keys, byKey)
            val colors = lineColors(state.keys)
            LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp), modifier = Modifier.fillMaxSize()) {
                state.error?.let { e ->
                    item(key = "error") {
                        Column(Modifier.padding(top = 8.dp)) {
                            ErrorBanner("The history could not be loaded: $e")
                            TextButton(onClick = onRetry) { Text("Try again") }
                        }
                    }
                }
                when {
                    state.sources == null && state.error == null || state.loading && state.answer == null -> item(key = "loading") {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    }
                    charts.isEmpty() && state.sources != null -> item(key = "empty") {
                        Text(
                            if (state.sources.isEmpty()) "There is nothing to chart." else "Choose what to chart with the list button above.",
                            color = palette.Subtext0,
                            modifier = Modifier.padding(top = 16.dp),
                        )
                    }
                    state.answer != null -> items(charts, key = { it.id }) { chart ->
                        Box(Modifier.padding(top = 12.dp)) { ChartCard(chart, state.answer, colors, state.hidden, onToggleLine) }
                    }
                }
            }
        }
    }
    if (picking && state.sources != null) {
        ModalBottomSheet(onDismissRequest = { picking = false }) {
            SourcePicker(state.sources, state.keys, onKeys)
        }
    }
}

// One colour per source across every chart, in the order chosen: the palette's line colours, as the web page's.
@Composable
private fun lineColors(keys: List<String>): Map<String, Color> {
    val p = palette
    val cycle = listOf(p.Blue, p.Mauve, p.Teal, p.Peach, p.Pink, p.Green, p.Sapphire, p.Yellow, p.Red)
    return keys.withIndex().associate { (i, k) -> k to cycle[i % cycle.size] }
}

// The axis's and the marker's time: the time of day for a span of two days or less, else the date; in UTC when the app is set so.
private fun timeLabel(t: Long, span: Long, format: TimeFormat, full: Boolean): String {
    val zone = if (format.utc) ZoneOffset.UTC else ZoneId.systemDefault()
    val clock = if (format.hour24) "HH:mm" else "h:mm a"
    val pattern = when {
        full -> "d MMM $clock"
        span <= 2 * 86_400 -> clock
        else -> "d MMM"
    }
    return DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).withZone(zone).format(Instant.ofEpochSecond(t))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChartCard(chart: HistoryChart, answer: SeriesAnswer, colors: Map<String, Color>, hidden: Set<String>, onToggleLine: (String) -> Unit) {
    val format = LocalTimeFormat.current
    var readout by remember(chart.id, answer) { mutableStateOf<Long?>(null) } // the bucket the marker is on, as a time
    Card(colors = CardDefaults.cardColors(containerColor = palette.Mantle), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(
                chart.title + if (chart.unit.isNotEmpty() && chart.unit != "%" && chart.title != chart.unit) " (${chart.unit})" else "",
                style = MaterialTheme.typography.titleSmall,
                color = palette.Subtext0,
            )
            // a line a run of each shown source; a source with nothing in this span has none
            val lines = chart.members.filter { it.source.key !in hidden }.flatMap { m ->
                val s = answer.of(m.source.key) ?: return@flatMap emptyList()
                s.runs(m.field, answer.from, answer.step).map { run -> m.source.key to run }
            }
            if (lines.isEmpty()) {
                Text("Nothing recorded in this time.", color = palette.Subtext0, modifier = Modifier.padding(vertical = 24.dp))
            } else {
                // a new span or step is a new chart: Vico keeps the axis range it was first given
                key(answer.from, answer.to, answer.step) {
                    HistoryChartView(chart, answer, lines, colors, format) { readout = it }
                }
            }
            // the values under the marker, else a hint
            val t = readout
            Text(
                if (t == null) "Tap a chart to read its values." else timeLabel(t, answer.to - answer.from, format, full = true) + "  " +
                    chart.members.filter { it.source.key !in hidden }.joinToString("  ·  ") { m ->
                        val s = answer.of(m.source.key)
                        val i = s?.t?.indexOf(t) ?: -1
                        m.source.displayName() + " " + formatValue(if (i >= 0) s!!.values(m.field)[i] else null, chart.unit)
                    },
                style = MaterialTheme.typography.bodySmall,
                color = if (t == null) palette.Subtext0 else palette.Text,
                modifier = Modifier.padding(top = 6.dp),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 6.dp)) {
                chart.members.forEach { m ->
                    val off = m.source.key in hidden
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onToggleLine(m.source.key) }
                            .padding(vertical = 4.dp)
                            .semantics { contentDescription = (if (off) "Show " else "Hide ") + m.source.displayName() },
                    ) {
                        val c = colors[m.source.key] ?: palette.Subtext0
                        Box(Modifier.size(10.dp).clip(CircleShape).background(if (off) palette.Surface0 else c))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            m.source.displayName(),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (off) palette.Overlay0 else palette.Text,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

// The chart itself: a line a run, in its source's colour; x in buckets from the answer's start, labelled with the time. Uptime is kept
// near the top of its scale, as on the web page. It reports the bucket the marker is on (null when it goes away).
@Composable
private fun HistoryChartView(
    chart: HistoryChart,
    answer: SeriesAnswer,
    lines: List<Pair<String, List<dev.rootiest.status.data.HistoryPoint>>>,
    colors: Map<String, Color>,
    format: TimeFormat,
    onReadout: (Long?) -> Unit,
) {
    val p = palette
    val span = answer.to - answer.from
    val buckets = (span / answer.step).toInt().coerceAtLeast(1)
    val model = remember(lines) {
        CartesianChartModel(
            LineCartesianLayerModel.build {
                lines.forEach { (_, run) -> series(run.map { it.x }, run.map { it.y }) }
            },
        )
    }
    val minY = lines.minOf { (_, run) -> run.minOf { it.y } }
    val lineStyles = lines.map { (key, _) ->
        LineCartesianLayer.rememberLine(
            fill = remember(key, colors[key]) { LineCartesianLayer.LineFill.single(Fill(colors[key] ?: p.Subtext0)) },
            stroke = LineCartesianLayer.LineStroke.Continuous(thickness = 1.6.dp),
        )
    }
    val layer = rememberLineCartesianLayer(
        lineProvider = LineCartesianLayer.LineProvider.series(lineStyles),
        rangeProvider = if (chart.uptime) {
            remember(minY) { CartesianLayerRangeProvider.fixed(minX = 0.0, maxX = buckets.toDouble(), minY = minOf(minY, 99.0), maxY = 100.0) }
        } else {
            remember(buckets) { CartesianLayerRangeProvider.fixed(minX = 0.0, maxX = buckets.toDouble()) }
        },
    )
    val label = rememberTextComponent(style = TextStyle(color = p.Subtext0, fontSize = 10.sp))
    val guide = rememberLineComponent(fill = Fill(p.Surface0), thickness = 1.dp)
    val yFormat = remember(chart.unit) { CartesianValueFormatter { _, v, _ -> axisValue(v, chart.unit) } }
    val xFormat = remember(answer, format) {
        CartesianValueFormatter { _, v, _ -> timeLabel(answer.from + (v * answer.step).toLong(), span, format, full = false) }
    }
    val markerLabel = rememberTextComponent(
        style = TextStyle(color = p.Text, fontSize = 11.sp),
        background = remember(p) { com.patrykandpatrick.vico.compose.common.component.ShapeComponent(Fill(p.Surface0), RoundedCornerShape(4.dp)) },
        padding = com.patrykandpatrick.vico.compose.common.Insets(6.dp, 2.dp),
    )
    val marker = rememberDefaultCartesianMarker(
        label = markerLabel,
        valueFormatter = remember(answer, format) {
            DefaultCartesianMarker.ValueFormatter { _, targets ->
                targets.firstOrNull()?.let { timeLabel(answer.from + (it.x * answer.step).toLong(), span, format, full = true) } ?: ""
            }
        },
        guideline = rememberLineComponent(fill = Fill(p.Overlay0), thickness = 1.dp),
    )
    val listener = remember(answer) {
        object : CartesianMarkerVisibilityListener {
            override fun onShown(marker: CartesianMarker, targets: List<CartesianMarker.Target>) = update(targets)
            override fun onUpdated(marker: CartesianMarker, targets: List<CartesianMarker.Target>) = update(targets)
            override fun onHidden(marker: CartesianMarker) = onReadout(null)
            private fun update(targets: List<CartesianMarker.Target>) {
                onReadout(targets.firstOrNull()?.let { answer.from + (it.x * answer.step).toLong() })
            }
        }
    }
    CartesianChartHost(
        chart = rememberCartesianChart(
            layer,
            startAxis = VerticalAxis.rememberStart(
                label = label,
                valueFormatter = yFormat,
                guideline = guide,
                line = null,
                tick = null,
                itemPlacer = remember { VerticalAxis.ItemPlacer.count(count = { 5 }) }, // the top label too, even over a span of one percent
            ),
            bottomAxis = HorizontalAxis.rememberBottom(
                label = label,
                valueFormatter = xFormat,
                guideline = null,
                tick = null,
                line = rememberLineComponent(fill = Fill(p.Surface0), thickness = 1.dp),
                // four labels, each mid-way along a quarter: none at the edges, where a 12-hour time ("1:55 AM") has no room
                itemPlacer = remember(buckets) {
                    val quarter = (buckets / 4).coerceAtLeast(1)
                    HorizontalAxis.ItemPlacer.aligned(spacing = { quarter }, offset = { quarter / 2 }, addExtremeLabelPadding = false)
                },
            ),
            marker = marker,
            markerVisibilityListener = listener,
            markerController = CartesianMarkerController.rememberToggleOnTap(), // a tap shows the values and leaves them; another hides them
        ),
        model = model,
        scrollState = rememberVicoScrollState(scrollEnabled = false),
        zoomState = rememberVicoZoomState(zoomEnabled = false, initialZoom = Zoom.Content),
        modifier = Modifier.fillMaxWidth().height(if (chart.uptime) 160.dp else 180.dp),
    )
}

// An axis label: as formatValue without its unit (the chart's title gives it) and without trailing zeros ("90", "3.5", "99.75%").
internal fun axisValue(v: Double, unit: String): String {
    val s = formatValue(v, unit).removeSuffix(" $unit").removeSuffix("%")
    val trimmed = if ('.' in s) s.trimEnd('0').trimEnd('.') else s
    return if (unit == "%") "$trimmed%" else trimmed
}

// The sources sheet: every source the viewer may chart, grouped as on the web page, each with a box to show it.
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
                        Text(s.label + if (s.unit.isNotEmpty() && s.unit != "%") " (${s.unit})" else "")
                    }
                }
            }
        }
    }
}
