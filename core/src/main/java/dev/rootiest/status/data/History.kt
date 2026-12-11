package dev.rootiest.status.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import kotlin.math.abs
import kotlin.math.max

// rootiest-hub's history API (its docs/README.md, "History API"): what the viewer may chart (GET /api/sources) and the charts' data
// (GET /api/series). Unlike /api/status its fields are camelCase. Both answer for the viewer, so the app sends its sign-in as for
// /api/status, and a key the viewer may not chart answers as one with no rows.

// One thing the viewer may chart. kind: "check" (uptime and response time) or "metric" (a measured figure); section: services,
// servers, checks, containers or other; group: the service's group or the server's name; unit: "%", "ms", "°C", "Mbit/s" or "".
@Serializable
data class HistorySource(
    val key: String,
    val kind: String,
    val section: String,
    val group: String = "",
    val label: String,
    val unit: String = "",
)

@Serializable
data class SourcesAnswer(val sources: List<HistorySource> = emptyList())

// One key's buckets, oldest first, as parallel lists. A check has n, up (the share that was up, null when every check was a stopped
// standby copy), ms and msMax (of the good checks, null with none) and worst; a measurement has n, mean, low and high.
@Serializable
data class HistorySeries(
    val key: String,
    val kind: String,
    val t: List<Long> = emptyList(),
    val n: List<Long> = emptyList(),
    val up: List<Double?> = emptyList(),
    val ms: List<Double?> = emptyList(),
    val msMax: List<Long?> = emptyList(),
    val worst: List<String> = emptyList(),
    val mean: List<Double> = emptyList(),
    val low: List<Double> = emptyList(),
    val high: List<Double> = emptyList(),
)

// The span asked for, widened to the step's edges, the step, and a series for each key.
@Serializable
data class SeriesAnswer(val from: Long, val to: Long, val step: Long, val series: List<HistorySeries> = emptyList()) {
    fun of(key: String): HistorySeries? = series.firstOrNull { it.key == key }
}

// The ranges the screen offers, as the web page's presets. All reaches back to where the sources shown begin.
enum class HistoryRange(val label: String, val seconds: Long) {
    Day("24h", 86_400),
    Week("7d", 7 * 86_400),
    Month("30d", 30 * 86_400),
    Quarter("90d", 90 * 86_400),
    Year("1y", 365 * 86_400),
    All("all", 0),
}

class HistoryApi(
    private val credentials: () -> Credentials? = { null },
    private val baseUrl: String = "https://status.rootiest.dev",
    private val client: OkHttpClient = OkHttpClient(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun sources(): List<HistorySource> = parseSources(get("$baseUrl/api/sources".toHttpUrl())).sources

    // The keys' buckets over [from, to) at about points buckets; the hub answers at most MAX_KEYS keys a request, so more are asked for in
    // batches, at once, and joined.
    suspend fun series(keys: List<String>, from: Long, to: Long, points: Int): SeriesAnswer = coroutineScope {
        require(keys.isNotEmpty()) { "no keys" }
        val answers = keys.chunked(MAX_KEYS).map { batch ->
            async {
                val url = "$baseUrl/api/series".toHttpUrl().newBuilder().apply {
                    batch.forEach { addQueryParameter("key", it) }
                    addQueryParameter("from", from.toString())
                    addQueryParameter("to", to.toString())
                    addQueryParameter("points", points.toString())
                }.build()
                parseSeries(get(url))
            }
        }.awaitAll()
        answers.first().copy(series = answers.flatMap { it.series })
    }

    private suspend fun get(url: okhttp3.HttpUrl): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).apply {
            credentials()?.let {
                header("Authorization", "Bearer ${it.token}")
                header("X-Rootiest-Proof", it.proof)
            }
        }.build()
        client.newCall(request).execute().use { response ->
            val body = response.body.string()
            if (!response.isSuccessful) throw IOException(body.trim().ifEmpty { "HTTP ${response.code}" })
            body
        }
    }

    fun parseSources(body: String): SourcesAnswer = json.decodeFromString(body)

    fun parseSeries(body: String): SeriesAnswer = json.decodeFromString(body)

    companion object {
        const val MAX_KEYS = 20 // /api/series's limit per request
    }
}

// ---- what to show ----

// A source's name in a legend: a service is its own name (or "Gitea on Heracles"); a server's figure is named after the server.
fun HistorySource.displayName(): String = if (section == "services" || group.isEmpty()) label else "$group: $label"

// What a source adds to the charts, after its name in the sources list, as the web page's picker says it: a per-server check goes into
// both the uptime and the response time charts, a measurement into the chart of its unit, a plain check into uptime only.
fun HistorySource.charted(): String = when {
    kind == "check" -> if (unit == "ms") " (uptime, ms)" else ""
    unit.isNotEmpty() && unit != "%" -> " ($unit)"
    else -> ""
}

// The sources a screen opened for one service starts with: its uptime and its response time on each server.
fun serviceKeys(sources: List<HistorySource>, serviceId: String): List<String> =
    sources.filter { it.key == "eff|$serviceId" || it.key.startsWith("svc|$serviceId|") }.map { it.key }

// The server figures worth a first look, in this order: health, load, memory, disk, then the network.
private val serverOrder = listOf("host", "load", "mem_avail_pct", "disk_used_pct", "rtt_ms", "loss_pct", "down_mbps", "up_mbps")

// The sources a screen opened for the servers starts with: those figures for each server (named, or every one), servers in turn.
fun serverKeys(sources: List<HistorySource>, server: String = ""): List<String> =
    sources.filter { it.section == "servers" && (server.isEmpty() || it.group == server) }
        .mapNotNull { s ->
            val what = if (s.key.startsWith("host|")) "host" else s.key.substringAfterLast('|')
            serverOrder.indexOf(what).takeIf { it >= 0 }?.let { s to it }
        }
        .sortedWith(compareBy({ it.second }, { it.first.group }))
        .map { it.first.key }

// The sources a screen opened with nothing in particular starts with: the first services' uptime, as the web page does.
fun defaultKeys(sources: List<HistorySource>): List<String> =
    sources.filter { it.section == "services" && !it.key.startsWith("svc|") }.take(8).map { it.key }

// What a chart line draws from a series.
enum class HistoryField { Uptime, ResponseTime, Mean }

data class ChartMember(val source: HistorySource, val field: HistoryField)

// One chart: its title, unit and members. Uptime is a percentage from 0 to 100, kept near the top of the scale.
data class HistoryChart(val id: String, val title: String, val unit: String, val members: List<ChartMember>) {
    val uptime: Boolean get() = id == "uptime"
}

private val unitTitle = mapOf("%" to "Percent", "ms" to "Milliseconds", "°C" to "Degrees", "Mbit/s" to "Mbit/s", "" to "Value")

// Measurements in ms get a chart per thing they time, so a few ms of network round trip and seconds of mail delivery are not drawn on one
// scale: the chart's id (as the web page's) and title by the key's kind.
private val msCharts = mapOf("net" to ("net" to "Round trip"), "mailtest" to ("mail" to "Mail delivery"), "gmailtest" to ("mail" to "Mail delivery"))

// historyCharts sorts the chosen sources into charts, as the web page does: uptime for every check, response time for the per-server
// checks, and a chart per unit for the measurements (those in ms by what they time), titled by what it shows ("Load") or its unit when
// it shows more than two things. The ids are the web page's, so a chart's own range in a layout file means the same chart on both.
fun historyCharts(keys: List<String>, byKey: Map<String, HistorySource>): List<HistoryChart> {
    val order = mutableListOf<String>()
    val members = mutableMapOf<String, MutableList<ChartMember>>()
    val units = mutableMapOf<String, String>()
    val titles = mutableMapOf<String, String>()
    fun add(id: String, unit: String, m: ChartMember, title: String? = null) {
        if (id !in members) { order += id; members[id] = mutableListOf(); units[id] = unit; title?.let { titles[id] = it } }
        members.getValue(id) += m
    }
    keys.mapNotNull { byKey[it] }.forEach { s ->
        if (s.kind == "check") {
            add("uptime", "%", ChartMember(s, HistoryField.Uptime))
            if (s.unit == "ms") add("ms", "ms", ChartMember(s, HistoryField.ResponseTime))
        } else {
            val ms = if (s.unit == "ms") msCharts[s.key.substringBefore('|')] else null
            if (ms != null) add("u:ms:" + ms.first, s.unit, ChartMember(s, HistoryField.Mean), ms.second)
            else add("u:" + s.unit, s.unit, ChartMember(s, HistoryField.Mean))
        }
    }
    return order.map { id ->
        val ms = members.getValue(id)
        val title = when (id) {
            "uptime" -> "Uptime"
            "ms" -> "Response time"
            in titles -> titles.getValue(id)
            else -> ms.map { it.source.label }.distinct().let { if (it.size <= 2) it.joinToString(" · ") else unitTitle[units[id]] ?: units[id].orEmpty() }
        }
        HistoryChart(id, title, units.getValue(id), ms)
    }
}

// A point of a chart line: x in buckets from the answer's start (small numbers keep the chart's arithmetic exact), y in the chart's unit.
data class HistoryPoint(val x: Double, val y: Double)

// The values a series gives for a field, one a bucket, null where there is nothing to show.
fun HistorySeries.values(field: HistoryField): List<Double?> = when (field) {
    HistoryField.Uptime -> up.map { it?.times(100) }
    HistoryField.ResponseTime -> ms
    HistoryField.Mean -> mean
}

// The band a field shades from its lowest to its highest: a measurement's low to high, a response time's mean to its slowest (as the web
// page's); uptime has none.
fun HistorySeries.band(field: HistoryField): Pair<List<Double?>, List<Double?>>? = when (field) {
    HistoryField.Uptime -> null
    HistoryField.ResponseTime -> ms to msMax.map { it?.toDouble() }
    HistoryField.Mean -> low to high
}

// runs cuts a series into the stretches a line joins: it breaks at a bucket with nothing to show, and where its points are much further
// apart than usual (older rows are kept at coarser steps, so only a gap well beyond the usual spacing means something was missing).
fun HistorySeries.runs(field: HistoryField, from: Long, step: Long): List<List<HistoryPoint>> {
    val vals = values(field)
    return runIndices(vals, step).map { run -> run.map { i -> HistoryPoint((t[i] - from).toDouble() / step, vals[i]!!) } }
}

// A point of a band: x as a line's, and its lowest and highest.
data class BandPoint(val x: Double, val lo: Double, val hi: Double)

// bandRuns cuts a field's band into the stretches its line has, keeping the buckets that have both edges.
fun HistorySeries.bandRuns(field: HistoryField, from: Long, step: Long): List<List<BandPoint>> {
    val (lo, hi) = band(field) ?: return emptyList()
    val vals = values(field)
    return runIndices(vals, step).map { run ->
        run.mapNotNull { i ->
            val l = lo.getOrNull(i) ?: return@mapNotNull null
            val h = hi.getOrNull(i) ?: return@mapNotNull null
            BandPoint((t[i] - from).toDouble() / step, l, h)
        }
    }.filter { it.size > 1 }
}

// runIndices is the cutting behind runs: the indices of each stretch.
private fun HistorySeries.runIndices(vals: List<Double?>, step: Long): List<List<Int>> {
    val gaps = t.zipWithNext { a, b -> b - a }.sorted()
    val usual = if (gaps.isEmpty()) Long.MAX_VALUE else gaps[gaps.size / 2]
    val tooFar = max(if (usual == Long.MAX_VALUE) Double.MAX_VALUE else 2.5 * usual, 3.0 * step)
    val out = mutableListOf<List<Int>>()
    var run = mutableListOf<Int>()
    var last: Long? = null
    t.forEachIndexed { i, ti ->
        val v = vals.getOrNull(i)
        val far = last != null && ti - last!! > tooFar
        if (v == null || far) {
            if (run.isNotEmpty()) out += run
            run = mutableListOf()
        }
        if (v != null) {
            run += i
            last = ti
        } else {
            last = null
        }
    }
    if (run.isNotEmpty()) out += run
    return out
}

// formatValue writes a figure as the web page does: uptime to three decimals ("99.95%", "100.00%"), other figures to two significant
// places or so, with their unit.
fun formatValue(v: Double?, unit: String): String {
    if (v == null) return "–"
    if (unit == "%") {
        if (abs(v) >= 99.9995) return "%.2f%%".format(java.util.Locale.ROOT, v)
        return "%.3f".format(java.util.Locale.ROOT, v).trimEnd('0').trimEnd('.') + "%"
    }
    val digits = when {
        abs(v) >= 100 -> 0
        abs(v) >= 10 -> 1
        else -> 2
    }
    val s = "%.${digits}f".format(java.util.Locale.ROOT, v)
    return if (unit.isEmpty()) s else "$s $unit"
}
