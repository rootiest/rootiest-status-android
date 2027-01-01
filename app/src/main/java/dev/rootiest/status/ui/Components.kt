package dev.rootiest.status.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.rootiest.status.R
import dev.rootiest.status.data.BackupLine
import dev.rootiest.status.data.BarCell
import dev.rootiest.status.data.CheckView
import dev.rootiest.status.data.GmailTestLine
import dev.rootiest.status.data.MailReportsLine
import dev.rootiest.status.data.MailTestLine
import dev.rootiest.status.data.Span
import dev.rootiest.status.data.MiniChart
import dev.rootiest.status.data.ServiceView
import dev.rootiest.status.data.Spark
import dev.rootiest.status.data.TimeFormat
import dev.rootiest.status.ui.theme.Mocha
import dev.rootiest.status.ui.theme.palette
import dev.rootiest.status.ui.theme.toneOf
import java.time.Instant

// Small pieces shared by the screens.

@Composable
internal fun ErrorBanner(text: String) {
    Text(
        text,
        color = palette.Base,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(palette.Red).padding(12.dp),
    )
}

@Composable
internal fun SectionTitle(text: String) {
    // Muted, as the status page's headings: an accent here would sit right above the green of services that are up.
    Text(text, style = MaterialTheme.typography.titleMedium, color = palette.Subtext0)
}

// A list section's title as a sticky header: opaque, so the rows scroll under it, and pushed off by the next one. trailing sits at its
// end (the Servers section's history button).
@Composable
internal fun SectionHeader(text: String, trailing: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(top = if (trailing == null) 16.dp else 4.dp, bottom = if (trailing == null) 8.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { SectionTitle(text) }
        trailing?.invoke()
    }
}

@Composable
internal fun Dot(color: Color) {
    Box(Modifier.size(10.dp).clip(CircleShape).background(color))
}

// Where the service icons come from: rootiest-icons, as icons.rootiest.fyi publishes it.
private const val ICONS = "https://icons.rootiest.fyi/"

// A service's icon with its state as a badge, as on the status page: the icon's dark/ raster in the dark theme or its light/
// one in the light theme (the 128 px one, sharp at 40 dp up to 3.2x screens), and the state's dot on its lower right, ringed in
// behind, the colour the icon sits on. Until the icon loads, or when it cannot (offline, an icon the site lacks), the plain logo
// stands in. Coil keeps the icons on disk, so they show offline once seen.
@Composable
internal fun ServiceIcon(icon: String, state: String, behind: Color, size: Dp = 36.dp) {
    val dark = palette == Mocha
    val name = icon.ifEmpty { "logo" }
    val url = "$ICONS${if (dark) "dark" else "light"}/raster/$name/$name-128px.webp"
    var loaded by remember(url) { mutableStateOf(false) }
    Box(Modifier.size(size)) {
        if (!loaded) {
            Icon(
                painterResource(R.drawable.ic_rootiest_logo),
                contentDescription = null,
                tint = if (dark) Color.White else Color.Black,
                modifier = Modifier.matchParentSize(),
            )
        }
        AsyncImage(model = url, contentDescription = null, onSuccess = { loaded = true }, modifier = Modifier.matchParentSize())
        val badge = size * 0.36f // the dot, as on the page: 0.9rem on a 2.5rem icon
        val ring = size * 0.06f
        Box(
            Modifier.align(Alignment.BottomEnd).offset(size * 0.12f, size * 0.12f)
                .size(badge + ring * 2).clip(CircleShape).background(behind).padding(ring)
                .clip(CircleShape).background(toneOf(state)),
        )
    }
}

// One cell per day, oldest first, like the strip on the web page.
@Composable
internal fun UptimeBar(cells: List<BarCell>, height: Dp = 18.dp) {
    Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        cells.forEach { cell ->
            Box(
                Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(2.dp))
                    .background(if (cell.Class == "none") palette.Surface0 else toneOf(cell.Class)),
            )
        }
    }
}

// A service's last backup, as the page shows it: yellow when older than the hub allows, grey when unknown.
@Composable
internal fun BackupText(backup: BackupLine) = ReportText(backup.rich(LocalTimeFormat.current, Instant.now()).annotated(), backup.Level)

// A service's last mail test, coloured as the backup line: yellow when it failed or is overdue, grey when off or not run yet.
@Composable
internal fun MailTestText(test: MailTestLine) = ReportText(test.rich(LocalTimeFormat.current, Instant.now()).annotated(), test.Level)

// A service's last Gmail test, colored as the mail test's line.
@Composable
internal fun GmailTestText(test: GmailTestLine) = ReportText(test.rich(LocalTimeFormat.current, Instant.now()).annotated(), test.Level)

// The summary of the mail reports, and while it is yellow each reason why under it.
@Composable
internal fun MailReportsText(reports: MailReportsLine) {
    ReportText(reports.rich(LocalTimeFormat.current, Instant.now()).annotated(), reports.Level)
    reports.Warnings.forEach { ReportText(AnnotatedString("· $it"), "warn") }
}

// Every line the page writes under a service, in its order: what it reports, its note, its sub-checks, then its backup and test lines.
@Composable
internal fun ServiceLines(service: ServiceView, note: Boolean = true) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (service.Detail.isNotEmpty()) Text(service.detailLine.annotated(), style = MaterialTheme.typography.bodySmall, color = muted)
    if (note && service.Note.isNotEmpty()) Text(service.Note, style = MaterialTheme.typography.bodySmall, color = muted)
    if (service.Checks.isNotEmpty()) ChecksText(service.Checks)
    service.Backup?.let { BackupText(it) }
    service.MailTest?.let { MailTestText(it) }
    service.MailReports?.let { MailReportsText(it) }
    service.GmailTest?.let { GmailTestText(it) }
}

// Whether ServiceLines writes anything for the service.
internal val ServiceView.hasLines: Boolean
    get() = Detail.isNotEmpty() || Note.isNotEmpty() || Checks.isNotEmpty() || Backup != null || MailTest != null || MailReports != null || GmailTest != null

// A report line under a service (backup, mail test) in its level's colour.
@Composable
private fun ReportText(text: AnnotatedString, level: String) {
    val color = when (level) {
        "ok" -> MaterialTheme.colorScheme.onSurfaceVariant
        "warn" -> palette.Yellow
        else -> palette.Overlay0
    }
    Text(text, style = MaterialTheme.typography.bodySmall, color = color)
}

// A line from the hub with its figures in bold, as the page sets them, and in their tone's colour when they have one.
@Composable
internal fun List<Span>.annotated(): AnnotatedString {
    val tones = map { if (it.Tone.isEmpty()) Color.Unspecified else toneOf(it.Tone) }
    return buildAnnotatedString {
        forEachIndexed { i, span ->
            withStyle(SpanStyle(color = tones[i], fontWeight = if (span.Strong) FontWeight.Bold else null)) { append(span.Text) }
        }
    }
}

// A service's sub-checks on one line, as the page shows them: "SMTP submission up · IMAP up", each state in its colour, and why a
// check is down after its state.
@Composable
internal fun ChecksText(checks: List<CheckView>) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val unknown = palette.Overlay0
    val tones = checks.map { if (it.State.isEmpty()) unknown else toneOf(it.State) }
    val line = buildAnnotatedString {
        checks.forEachIndexed { i, check ->
            if (i > 0) append(" · ")
            append("${check.Name} ")
            withStyle(SpanStyle(color = tones[i])) { append(check.shownState) }
            if (check.Reason.isNotEmpty()) append(": ${check.Reason}")
        }
    }
    Text(line, style = MaterialTheme.typography.bodySmall, color = muted)
}

// The Times setting, for every screen; App provides it.
internal val LocalTimeFormat = staticCompositionLocalOf { TimeFormat() }

// A response-time chart as the hub draws it, its lines in the page's colors: the span on its left and the mean of its lines on its
// right, as the page shows them beside its chart. Nothing without data (Has is false for anyone but staff).
@Composable
internal fun ResponseChart(spark: Spark, modifier: Modifier = Modifier, height: Dp = 44.dp) {
    if (!spark.Has) return
    ChartRow("24 h", spark.mean, modifier) { SparkCanvas(spark, Spark.WIDTH, Spark.HEIGHT, Modifier.weight(1f).height(height)) }
}

// The charts of a service's periodic tests over the last week, one point a run, and of the devices it counts over the last day, as the
// page draws them beside its card's footer: each one's name and span on the left, its latest figure on the right ("no runs" without a
// chart when no test succeeded in that time).
@Composable
internal fun RunCharts(runs: List<MiniChart>) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    runs.forEach { run ->
        ChartRow(null, run.Value) {
            Text(
                buildAnnotatedString {
                    append(run.Label)
                    withStyle(SpanStyle(color = muted)) { append(" ${run.Window}") }
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.width(112.dp),
            )
            if (run.Spark.Has) {
                SparkCanvas(run.Spark, MiniChart.WIDTH, MiniChart.HEIGHT, Modifier.weight(1f).height(24.dp))
            } else {
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

// A chart's row: an optional note on its left, the chart, and its figure on its right.
@Composable
private fun ChartRow(left: String?, right: String?, modifier: Modifier = Modifier, chart: @Composable RowScope.() -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (left != null) {
            Text(left, style = MaterialTheme.typography.bodySmall, color = muted)
            Spacer(Modifier.width(8.dp))
        }
        chart()
        if (right != null) {
            Spacer(Modifier.width(8.dp))
            Text(right, style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
}

// The hub's SVG paths, drawn in its w by h box stretched to the canvas. The stroke is drawn unscaled, so it keeps its width.
@Composable
private fun SparkCanvas(spark: Spark, w: Float, h: Float, modifier: Modifier) {
    val paths = remember(spark) { spark.Paths.orEmpty().map { PathParser().parsePathString(it.D).toPath() } }
    val colors = spark.Paths.orEmpty().map { lineColor(it.Class) }
    Canvas(modifier.semantics { contentDescription = spark.Title }) {
        val stroke = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val matrix = Matrix().apply { scale(size.width / w, size.height / h) }
        paths.forEachIndexed { i, path ->
            drawPath(Path().apply { addPath(path); transform(matrix) }, colors[i], style = stroke)
        }
    }
}

// Each line's color and name with its mean, under a chart: "● Atlas 123 ms  ● Heracles 140 ms".
@Composable
internal fun ResponseLegend(spark: Spark) {
    if (!spark.Has) return
    val classes = spark.Paths.orEmpty().map { it.Class }
    val line = buildAnnotatedString {
        spark.means.forEachIndexed { i, (name, ms) ->
            if (i > 0) append("   ")
            withStyle(SpanStyle(color = lineColor(classes.getOrElse(i) { "l$i" }))) { append("● ") }
            append("$name $ms ms")
        }
    }
    Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// A chart line's class to its color, as the page's stylesheet has them.
@Composable
private fun lineColor(cls: String): Color = when (cls) {
    "l1" -> palette.Mauve
    "l2" -> palette.Teal
    "lhb" -> palette.Pink
    "lrun" -> palette.Peach // a test's runs
    "lvis" -> palette.Green // the devices a service can see; the connected ones are l1
    else -> palette.Blue
}
