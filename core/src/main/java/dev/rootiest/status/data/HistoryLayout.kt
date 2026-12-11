package dev.rootiest.status.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.Instant

// A history layout: what the history screen shows and how, as rootiest-hub's web history page keeps it (its history.js, "the layout").
// The same layout file moves between the two: the web page's "Save layout" file loads here, and a file saved here loads there. So do
// links: a status.rootiest.dev/history address opens here as the view it shows, and "Share link" makes one the web page opens.

// A span to chart: a preset ("24h", "7d", "30d", "90d", "1y", "all") or "custom", from and to in Unix seconds.
data class ViewRange(val range: String = "24h", val from: Long = 0, val to: Long = 0) {
    val preset: HistoryRange? get() = HistoryRange.entries.find { it.label == range }
    val custom: Boolean get() = range == "custom"

    companion object {
        // a range read from a file or a link, or null when it makes no sense: an unknown name, or a custom span that ends before it starts
        fun of(range: String?, from: Long?, to: Long?): ViewRange? = when {
            range == "custom" -> if (from != null && to != null && from in 1 until to) ViewRange("custom", from, to) else null
            HistoryRange.entries.any { it.label == range } -> ViewRange(range!!)
            else -> null
        }
    }
}

// How a chart joins its points: straight, a monotone curve (smooth) or steps.
enum class LineStyle(val id: String) { Straight("straight"), Smooth("smooth"), Stepped("stepped") }

// How uptime is drawn: lines on one chart, or a strip each, a cell a bucket coloured as the status page's daily bars.
enum class UptimeAs(val id: String) { Line("line"), Strips("strips") }

data class HistoryLayout(
    val range: ViewRange = ViewRange(),
    val keys: List<String> = emptyList(),
    val style: LineStyle = LineStyle.Straight,
    val uptime: UptimeAs = UptimeAs.Line,
    val band: Boolean = true, // each line's lowest to highest, shaded
    val names: Map<String, String> = emptyMap(), // the user's own names for sources, by key
    val hiddenLabels: Set<String> = emptySet(), // sources whose legend entry is hidden; their line is still drawn
    val hiddenLines: Set<String> = emptySet(), // sources whose line is hidden
    val charts: Map<String, ViewRange> = emptyMap(), // a chart's own range, by chart id (historyCharts), when it has one
) {
    // The range a chart shows: its own, else the page's.
    fun rangeOf(chartId: String?): ViewRange = chartId?.let { charts[it] } ?: range
}

class LayoutError(message: String) : Exception(message)

const val LAYOUT_TYPE = "rootiest-status-history-layout"
const val LAYOUT_VERSION = 1
private const val NAME_MAX = 80 // as the web page: a name is cut to 80 characters

private val layoutJson = Json { prettyPrint = true; prettyPrintIndent = "  " }

// The layout as a file: the web page's format, field for field, so either side loads it.
fun HistoryLayout.toJson(saved: Instant = Instant.now()): String {
    fun rangeFields(r: ViewRange): JsonObject = buildJsonObject {
        put("range", r.range)
        if (r.custom) { put("from", r.from); put("to", r.to) }
    }
    val obj = buildJsonObject {
        put("type", LAYOUT_TYPE)
        put("version", LAYOUT_VERSION)
        put("saved", saved.toString())
        rangeFields(range).forEach { (k, v) -> put(k, v) }
        put("keys", buildJsonArray { keys.forEach { add(JsonPrimitive(it)) } })
        put("style", style.id)
        put("uptime", uptime.id)
        put("band", band)
        put("names", buildJsonObject { names.forEach { (k, v) -> put(k, v) } })
        put("hiddenLabels", buildJsonArray { hiddenLabels.forEach { add(JsonPrimitive(it)) } })
        put("hiddenLines", buildJsonArray { hiddenLines.forEach { add(JsonPrimitive(it)) } })
        put("charts", buildJsonObject { charts.forEach { (id, r) -> put(id, rangeFields(r)) } })
    }
    return layoutJson.encodeToString(JsonObject.serializer(), obj) + "\n"
}

// parseLayoutFile reads a layout file, the web page's or the app's. It refuses anything that is not one, and one saved by a newer version
// of the format; within one it keeps what it understands and ignores the rest, as the web page does.
fun parseLayoutFile(text: String): HistoryLayout {
    val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject
        ?: throw LayoutError("it is not a status history layout")
    if (root.str("type") != LAYOUT_TYPE) throw LayoutError("it is not a status history layout")
    if ((root.num("version") ?: 0) > LAYOUT_VERSION) throw LayoutError("it was saved by a newer version")
    return layoutOf(root)
}

// layoutOf reads a layout from its JSON object: a file's, or the one the app keeps.
internal fun layoutOf(o: JsonObject): HistoryLayout {
    fun strings(e: JsonElement?): List<String> = (e as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }.orEmpty()
    val names = (o["names"] as? JsonObject)?.mapNotNull { (k, v) ->
        (v as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotEmpty() }?.let { k to it.content.take(NAME_MAX) }
    }?.toMap().orEmpty()
    val charts = (o["charts"] as? JsonObject)?.mapNotNull { (id, v) ->
        val c = v as? JsonObject ?: return@mapNotNull null
        ViewRange.of(c.str("range"), c.num("from"), c.num("to"))?.let { id to it }
    }?.toMap().orEmpty()
    return HistoryLayout(
        range = ViewRange.of(o.str("range"), o.num("from"), o.num("to")) ?: ViewRange(),
        keys = strings(o["keys"]),
        style = LineStyle.entries.find { it.id == o.str("style") } ?: LineStyle.Straight,
        uptime = if (o.str("uptime") == UptimeAs.Strips.id) UptimeAs.Strips else UptimeAs.Line,
        band = (o["band"] as? JsonPrimitive)?.booleanOrNull != false,
        names = names,
        hiddenLabels = strings(o["hiddenLabels"]).toSet(),
        hiddenLines = strings(o["hiddenLines"]).toSet(),
        charts = charts,
    )
}

private fun JsonObject.str(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

private fun JsonObject.num(name: String): Long? = (this[name] as? JsonPrimitive)?.let { it.longOrNull ?: it.content.toDoubleOrNull()?.toLong() }

// ---- links ----

const val HISTORY_PAGE = "https://status.rootiest.dev/history"

// isHistoryLink says whether an address is the web history page, which the app opens as its own history screen.
fun isHistoryLink(url: String): Boolean = url.toHttpUrlOrNull()?.let { it.host == "status.rootiest.dev" && it.encodedPath == "/history" } == true

// withAddress lays what a history link says (range, sources, style) over a layout, as the web page does with its address: the link's view,
// with the user's own names and hidden labels.
fun HistoryLayout.withAddress(url: String): HistoryLayout {
    val u = url.toHttpUrlOrNull() ?: return this
    if (u.querySize == 0) return this
    val from = u.queryParameter("from")?.toLongOrNull()
    val to = u.queryParameter("to")?.toLongOrNull()
    val range = u.queryParameter("range")?.let { ViewRange.of(it, null, null) }
        ?: ViewRange.of("custom", from, to)
        ?: ViewRange()
    val keys = u.queryParameterValues("k").filterNotNull()
    return copy(
        range = range,
        keys = keys.ifEmpty { this.keys },
        style = LineStyle.entries.find { it.id == u.queryParameter("style") } ?: LineStyle.Straight,
        uptime = if (u.queryParameter("uptime") == UptimeAs.Strips.id) UptimeAs.Strips else UptimeAs.Line,
        band = u.queryParameter("band") != "0",
    )
}

// address is the web page's link to this view, as its address bar shows it: what differs from the defaults, and the sources.
fun HistoryLayout.address(): String {
    val b: HttpUrl.Builder = HISTORY_PAGE.toHttpUrlOrNull()!!.newBuilder()
    when {
        range.custom -> { b.addQueryParameter("from", range.from.toString()); b.addQueryParameter("to", range.to.toString()) }
        range.range != "24h" -> b.addQueryParameter("range", range.range)
    }
    keys.forEach { b.addQueryParameter("k", it) }
    if (style != LineStyle.Straight) b.addQueryParameter("style", style.id)
    if (uptime != UptimeAs.Line) b.addQueryParameter("uptime", uptime.id)
    if (!band) b.addQueryParameter("band", "0")
    return b.build().toString()
}
