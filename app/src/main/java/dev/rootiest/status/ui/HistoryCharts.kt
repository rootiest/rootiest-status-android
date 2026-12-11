package dev.rootiest.status.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.CartesianDrawingContext
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.axis.Axis
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModel
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.LineCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.decoration.Decoration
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
import dev.rootiest.status.data.BandPoint
import dev.rootiest.status.data.ChartMember
import dev.rootiest.status.data.HistoryChart
import dev.rootiest.status.data.HistoryLayout
import dev.rootiest.status.data.HistoryPoint
import dev.rootiest.status.data.HistoryRange
import dev.rootiest.status.data.HistorySeries
import dev.rootiest.status.data.LineStyle
import dev.rootiest.status.data.SeriesAnswer
import dev.rootiest.status.data.TimeFormat
import dev.rootiest.status.data.UptimeAs
import dev.rootiest.status.data.ViewRange
import dev.rootiest.status.data.band
import dev.rootiest.status.data.bandRuns
import dev.rootiest.status.data.displayName
import dev.rootiest.status.data.formatValue
import dev.rootiest.status.data.runs
import dev.rootiest.status.data.values
import dev.rootiest.status.ui.theme.palette
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

// The history screen's charts: a card a chart, with its own range, the chart (Vico lines, or uptime as a strip each), the values under
// the marker, and the legend, whose entries hide a line on a tap and offer renaming and hiding the label on a long press.

// One colour per source across every chart, in the order chosen: the palette's line colours, as the web page's.
@Composable
internal fun lineColors(keys: List<String>): Map<String, Color> {
    val p = palette
    val cycle = listOf(p.Blue, p.Mauve, p.Teal, p.Peach, p.Pink, p.Green, p.Sapphire, p.Yellow, p.Red)
    return keys.withIndex().associate { (i, k) -> k to cycle[i % cycle.size] }
}

// A source's name: the user's own, else its default.
internal fun HistoryLayout.nameOf(m: ChartMember): String = names[m.source.key] ?: m.source.displayName()

// The axis's and the marker's time: the time of day for a span of two days or less, else the date; in UTC when the app is set so.
internal fun timeLabel(t: Long, span: Long, format: TimeFormat, full: Boolean): String {
    val zone = if (format.utc) ZoneOffset.UTC else ZoneId.systemDefault()
    val clock = if (format.hour24) "HH:mm" else "h:mm a"
    val pattern = when {
        full -> "d MMM $clock"
        span <= 2 * 86_400 -> clock
        else -> "d MMM"
    }
    return DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).withZone(zone).format(Instant.ofEpochSecond(t))
}

// An axis label: as formatValue without its unit (the chart's title gives it) and without trailing zeros ("90", "3.5", "99.75%").
internal fun axisValue(v: Double, unit: String): String {
    val s = formatValue(v, unit).removeSuffix(" $unit").removeSuffix("%")
    val trimmed = if ('.' in s) s.trimEnd('0').trimEnd('.') else s
    return if (unit == "%") "$trimmed%" else trimmed
}

// The values of a bucket, for the readout under a chart: "Gitea 99.95%", with ↓ ↑ for a band when it is shown.
private fun readoutOf(m: ChartMember, s: HistorySeries?, t: Long, unit: String, band: Boolean, name: String): String {
    val i = s?.t?.indexOf(t) ?: -1
    val v = if (i >= 0) s!!.values(m.field)[i] else null
    val edges = if (band && i >= 0 && v != null) s!!.band(m.field)?.let { (lo, hi) ->
        val l = lo.getOrNull(i)
        val h = hi.getOrNull(i)
        listOfNotNull(l?.let { "↓ " + axisValue(it, unit) }, h?.let { "↑ " + axisValue(it, unit) }).joinToString(" ")
    } else null
    return "$name " + formatValue(v, unit) + if (edges.isNullOrEmpty()) "" else " $edges"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChartCard(
    chart: HistoryChart,
    answer: SeriesAnswer?,
    layout: HistoryLayout,
    colors: Map<String, Color>,
    own: Boolean,
    zoomed: Boolean,
    onAction: (HistoryAction) -> Unit,
) {
    val format = LocalTimeFormat.current
    var readout by remember(chart.id, answer) { mutableStateOf<Long?>(null) } // the bucket the marker is on, as a time
    val strips = chart.uptime && layout.uptime == UptimeAs.Strips
    Card(colors = CardDefaults.cardColors(containerColor = palette.Mantle), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    chart.title + if (chart.unit.isNotEmpty() && chart.unit != "%" && chart.title != chart.unit) " (${chart.unit})" else "",
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.Subtext0,
                    modifier = Modifier.weight(1f).padding(top = 8.dp),
                )
                if (zoomed) {
                    IconButton(onClick = { onAction(HistoryAction.Unzoom(chart.id)) }) {
                        Icon(painterResource(R.drawable.ic_zoom_out), contentDescription = "Zoom out of ${chart.title}", tint = palette.Subtext0)
                    }
                }
                ChartRangeMenu(chart, layout, own, onAction)
            }
            Column(Modifier.padding(end = 8.dp)) {
                val shown = chart.members.filter { it.source.key !in layout.hiddenLines }
                when {
                    answer == null -> Box(Modifier.fillMaxWidth().height(120.dp))
                    shown.isEmpty() -> Text("Every line here is hidden: tap a name below to show it.", color = palette.Subtext0, modifier = Modifier.padding(vertical = 24.dp))
                    strips -> Strips(shown, answer, layout) { readout = it }
                    else -> {
                        // a line a run of each shown source; a source with nothing in this span has none
                        val lines = shown.flatMap { m ->
                            val s = answer.of(m.source.key) ?: return@flatMap emptyList()
                            s.runs(m.field, answer.from, answer.step).map { run -> m.source.key to run }
                        }
                        if (lines.isEmpty()) {
                            Text("Nothing recorded in this time.", color = palette.Subtext0, modifier = Modifier.padding(vertical = 24.dp))
                        } else {
                            val bands = if (!layout.band) emptyList() else shown.flatMap { m ->
                                val s = answer.of(m.source.key) ?: return@flatMap emptyList()
                                s.bandRuns(m.field, answer.from, answer.step).map { run -> m.source.key to run }
                            }
                            // a new span or step is a new chart: Vico keeps the axis range it was first given
                            key(answer.from, answer.to, answer.step) {
                                HistoryChartView(
                                    chart, answer, lines, bands, colors, layout.style, format,
                                    onReadout = { readout = it },
                                    onZoom = { from, to -> onAction(HistoryAction.Zoom(chart.id, from, to)) },
                                )
                            }
                        }
                    }
                }
                // the values under the marker, else a hint
                val t = readout
                if (answer != null && shown.isNotEmpty()) Text(
                    if (t == null) "Tap the chart to read its values." else timeLabel(t, answer.to - answer.from, format, full = true) + "  " +
                        shown.joinToString("  ·  ") { m -> readoutOf(m, answer.of(m.source.key), t, chart.unit, layout.band, layout.nameOf(m)) },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (t == null) palette.Subtext0 else palette.Text,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Legend(chart, layout, colors, onAction)
            }
        }
    }
}

// A chart's range: the page's (the default), or one of its own.
@Composable
private fun ChartRangeMenu(chart: HistoryChart, layout: HistoryLayout, own: Boolean, onAction: (HistoryAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val r = layout.charts[chart.id]
    Box {
        TextButton(onClick = { open = true }) {
            Text(
                when {
                    !own || r == null -> "page range"
                    r.custom -> "own dates"
                    else -> r.range
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (own) palette.Text else palette.Subtext0,
            )
            Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null, tint = palette.Subtext0)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Page range") }, onClick = { open = false; onAction(HistoryAction.Range(chart.id, null)) })
            HistoryRange.entries.forEach { p ->
                DropdownMenuItem(text = { Text(p.label) }, onClick = { open = false; onAction(HistoryAction.Range(chart.id, ViewRange(p.label))) })
            }
        }
    }
}

// The legend: an entry a source, unless its label is hidden. A tap hides or shows its line; a long press offers renaming it and hiding
// its label. "n hidden" brings the hidden labels back.
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun Legend(chart: HistoryChart, layout: HistoryLayout, colors: Map<String, Color>, onAction: (HistoryAction) -> Unit) {
    var renaming by remember { mutableStateOf<ChartMember?>(null) }
    val hiddenHere = chart.members.map { it.source.key }.filter { it in layout.hiddenLabels }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.Center, modifier = Modifier.padding(top = 6.dp)) {
        chart.members.filter { it.source.key !in layout.hiddenLabels }.forEach { m ->
            val off = m.source.key in layout.hiddenLines
            val name = layout.nameOf(m)
            var menu by remember { mutableStateOf(false) }
            Box {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .combinedClickable(onClick = { onAction(HistoryAction.ToggleLine(m.source.key)) }, onLongClick = { menu = true })
                        .padding(vertical = 4.dp)
                        .semantics { contentDescription = (if (off) "Show " else "Hide ") + name },
                ) {
                    val c = colors[m.source.key] ?: palette.Subtext0
                    Box(Modifier.size(10.dp).clip(CircleShape).background(if (off) palette.Surface0 else c))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        name,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (off) palette.Overlay0 else palette.Text,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Rename…") }, onClick = { menu = false; renaming = m })
                    if (m.source.key in layout.names) {
                        DropdownMenuItem(
                            text = { Text("Use its own name (${m.source.displayName()})") },
                            onClick = { menu = false; onAction(HistoryAction.Rename(m.source.key, "")) },
                        )
                    }
                    DropdownMenuItem(text = { Text("Hide label") }, onClick = { menu = false; onAction(HistoryAction.HideLabel(m.source.key)) })
                    DropdownMenuItem(text = { Text(if (off) "Show line" else "Hide line") }, onClick = { menu = false; onAction(HistoryAction.ToggleLine(m.source.key)) })
                }
            }
        }
        if (hiddenHere.isNotEmpty()) {
            Text(
                "${hiddenHere.size} hidden",
                style = MaterialTheme.typography.bodySmall,
                color = palette.Blue,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .combinedClickable(onClick = { onAction(HistoryAction.ShowLabels(hiddenHere)) })
                    .padding(vertical = 4.dp)
                    .semantics { contentDescription = "Show ${hiddenHere.size} hidden labels" },
            )
        }
    }
    renaming?.let { m ->
        RenameDialog(layout.nameOf(m), m.source.displayName(), onDismiss = { renaming = null }) { n ->
            renaming = null
            onAction(HistoryAction.Rename(m.source.key, if (n == m.source.displayName()) "" else n))
        }
    }
}

@Composable
private fun RenameDialog(current: String, own: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename") },
        text = {
            Column {
                OutlinedTextField(value = text, onValueChange = { text = it.take(80) }, singleLine = true, label = { Text("Name") })
                Text("Its own name: $own. Leave it empty to use that.", style = MaterialTheme.typography.bodySmall, color = palette.Subtext0,
                    modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = { onRename(text) }) { Text("Rename") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// Uptime as a strip each, as the web page's: a cell a bucket, coloured as the status page's daily bars (green from 99.9%, amber from
// 95%, red below, the standby colour for a bucket of only standby checks). A tap reads the values of the bucket under it.
@Composable
private fun Strips(members: List<ChartMember>, answer: SeriesAnswer, layout: HistoryLayout, onReadout: (Long?) -> Unit) {
    val p = palette
    val buckets = ((answer.to - answer.from) / answer.step).toInt().coerceAtLeast(1)
    Column(Modifier.padding(top = 6.dp)) {
        members.forEach { m ->
            val s = answer.of(m.source.key)
            val cells = remember(s, answer) {
                val out = arrayOfNulls<Color>(buckets)
                s?.t?.forEachIndexed { i, t ->
                    val b = ((t - answer.from) / answer.step).toInt()
                    if (b !in 0 until buckets) return@forEachIndexed
                    val up = s.up.getOrNull(i)
                    out[b] = when {
                        up == null -> if ((s.n.getOrNull(i) ?: 0) > 0) p.Sapphire else null
                        up >= 0.999 -> p.Green
                        up >= 0.95 -> p.Yellow
                        else -> p.Red
                    }
                }
                out
            }
            Text(layout.nameOf(m), style = MaterialTheme.typography.labelSmall, color = p.Subtext0, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp))
            Canvas(
                Modifier.fillMaxWidth().height(14.dp).pointerInput(answer) {
                    detectTapGestures { o ->
                        val b = (o.x / size.width * buckets).toInt().coerceIn(0, buckets - 1)
                        onReadout(answer.from + b * answer.step)
                    }
                },
            ) {
                val w = size.width / buckets
                val gap = if (w > 4f) 1f else 0f // cells apart when there is room, else a run of one colour is one block
                var i = 0
                while (i < buckets) {
                    var j = i + 1
                    if (gap == 0f) while (j < buckets && cells[j] == cells[i]) j++
                    drawRect(cells[i] ?: p.Surface0, topLeft = Offset(i * w, 0f), size = Size((j - i) * w - gap, size.height))
                    i = j
                }
            }
        }
    }
}

// niceCeil rounds a scale's top up to 1, 2, 4, 6 or 8 times a power of ten, so its five labels (a quarter of it apart) are round figures.
internal fun niceCeil(v: Double): Double {
    if (v <= 0.0) return 1.0
    val p = Math.pow(10.0, kotlin.math.floor(kotlin.math.log10(v)))
    return listOf(1.0, 2.0, 4.0, 6.0, 8.0, 10.0).first { it * p >= v - 1e-9 } * p
}

// Steps: across at the earlier value, then up or down to the next.
private val steppedConnector = LineCartesianLayer.PointConnector { _, path, _, y1, x2, y2 ->
    path.lineTo(x2, y1)
    path.lineTo(x2, y2)
}

// The band of each shown source, under the lines: its lowest to its highest, shaded in the source's colour. Vico has no fill between two
// lines, so this draws it from the chart's own scales. It also notes the x span on screen, which a pinch to zoom in reads.
private class BandDecoration(
    private val bands: List<Pair<String, List<BandPoint>>>,
    private val colors: Map<String, Color>,
    private val seen: VisibleX,
) : Decoration {
    private val paint = Paint()
    private val path = Path()

    override fun drawUnderLayers(context: CartesianDrawingContext) {
        with(context) {
            val r = ranges
            val y = r.getYRange(Axis.Position.Vertical.Start)
            val bounds = layerBounds
            val dims = layerDimensions
            val left = bounds.left + dims.startPadding - scroll
            fun px(x: Double) = left + ((x - r.minX) / r.xStep).toFloat() * dims.xSpacing
            fun py(v: Double) = bounds.bottom - ((v - y.minY) / y.length).toFloat() * bounds.height
            // what is on screen, in x
            seen.from = r.minX + ((bounds.left - left) / dims.xSpacing) * r.xStep
            seen.to = r.minX + ((bounds.right - left) / dims.xSpacing) * r.xStep
            if (bands.isEmpty()) return
            canvas.save()
            canvas.clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom)
            bands.forEach { (key, run) ->
                path.reset()
                run.forEachIndexed { i, b -> if (i == 0) path.moveTo(px(b.x), py(b.hi)) else path.lineTo(px(b.x), py(b.hi)) }
                run.asReversed().forEach { b -> path.lineTo(px(b.x), py(b.lo)) }
                path.close()
                paint.color = (colors[key] ?: Color.Gray).copy(alpha = 0.16f)
                canvas.drawPath(path, paint)
            }
            canvas.restore()
        }
    }
}

// The x span a chart last drew on screen, in buckets from the answer's start.
private class VisibleX {
    var from = 0.0
    var to = 0.0
}

// The chart itself: a line a run, in its source's colour, joined as the layout's style says; its band under it; x in buckets from the
// answer's start, labelled with the time. Uptime is kept near the top of its scale, as on the web page. A tap shows the values of the
// bucket under it (reported to onReadout); a pinch zooms in, and once it settles the span on screen is fetched afresh (onZoom).
@OptIn(FlowPreview::class)
@Composable
private fun HistoryChartView(
    chart: HistoryChart,
    answer: SeriesAnswer,
    lines: List<Pair<String, List<HistoryPoint>>>,
    bands: List<Pair<String, List<BandPoint>>>,
    colors: Map<String, Color>,
    style: LineStyle,
    format: TimeFormat,
    onReadout: (Long?) -> Unit,
    onZoom: (from: Long, to: Long) -> Unit,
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
    // the scale takes in the bands too, as the web page's does, rounded up to a figure the axis labels read well
    val maxY = niceCeil(maxOf(lines.maxOf { (_, run) -> run.maxOf { it.y } }, bands.maxOfOrNull { (_, run) -> run.maxOf { it.hi } } ?: Double.MIN_VALUE))
    val floorY = minOf(0.0, minY, bands.minOfOrNull { (_, run) -> run.minOf { it.lo } } ?: 0.0)
    val connector = when (style) {
        LineStyle.Straight -> LineCartesianLayer.PointConnector.Sharp
        LineStyle.Smooth -> LineCartesianLayer.PointConnector.cubic()
        LineStyle.Stepped -> steppedConnector
    }
    val lineStyles = lines.map { (key, _) ->
        LineCartesianLayer.rememberLine(
            fill = remember(key, colors[key]) { LineCartesianLayer.LineFill.single(Fill(colors[key] ?: p.Subtext0)) },
            stroke = LineCartesianLayer.LineStroke.Continuous(thickness = 1.6.dp),
            pointConnector = connector,
        )
    }
    val layer = rememberLineCartesianLayer(
        lineProvider = LineCartesianLayer.LineProvider.series(lineStyles),
        rangeProvider = if (chart.uptime) {
            remember(minY) { CartesianLayerRangeProvider.fixed(minX = 0.0, maxX = buckets.toDouble(), minY = minOf(minY, 99.0), maxY = 100.0) }
        } else {
            remember(buckets, floorY, maxY) { CartesianLayerRangeProvider.fixed(minX = 0.0, maxX = buckets.toDouble(), minY = floorY, maxY = maxY) }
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
    val seen = remember(answer) { VisibleX() }
    val decoration = remember(bands, colors, seen) { BandDecoration(bands, colors, seen) }
    val zoomState = rememberVicoZoomState(zoomEnabled = true, initialZoom = Zoom.Content, minZoom = Zoom.Content, maxZoom = Zoom.max(Zoom.fixed(), Zoom.Content))
    val scrollState = rememberVicoScrollState(scrollEnabled = true)
    // once a pinch or a pan has settled on a narrower span, fetch that span at full detail
    val zoomTo by rememberUpdatedState(onZoom)
    LaunchedEffect(answer) {
        snapshotFlow { zoomState.value to scrollState.value }.drop(1).debounce(700).collect {
            val from = seen.from.coerceIn(0.0, buckets.toDouble())
            val to = seen.to.coerceIn(0.0, buckets.toDouble())
            if (to - from < buckets * 0.9) zoomTo(answer.from + (from * answer.step).toLong(), answer.from + (to * answer.step).toLong())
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
            decorations = listOf(decoration),
        ),
        model = model,
        scrollState = scrollState,
        zoomState = zoomState,
        modifier = Modifier.fillMaxWidth().height(if (chart.uptime) 160.dp else 180.dp),
    )
}
