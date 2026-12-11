package dev.rootiest.status.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// HistoryStore keeps the history screen's layout in the app's private storage, so it is there when the screen opens again, as the web
// page keeps its own in the browser. One layout holds the range, the style, the names, the hidden labels and lines and the charts' own
// ranges; the sources are kept for each way in (a service's history, the servers', the general one), so each opens on what it showed last.
class HistoryStore(context: Context) {
    private val prefs = context.getSharedPreferences("history", Context.MODE_PRIVATE)

    // The layout for a way in, or null the first time: the shared layout with the sources last shown there (none yet: empty).
    fun load(place: String): HistoryLayout? {
        val text = prefs.getString(LAYOUT, null) ?: return null
        val obj = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val keys = prefs.getString(KEYS + place, null)?.let { k ->
            runCatching { (Json.parseToJsonElement(k) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } }.getOrNull()
        }
        return layoutOf(obj).copy(keys = keys.orEmpty())
    }

    fun save(place: String, layout: HistoryLayout) = prefs.edit {
        putString(LAYOUT, layout.copy(keys = emptyList()).toJson())
        putString(KEYS + place, JsonArray(layout.keys.map(::JsonPrimitive)).toString())
    }

    companion object {
        private const val LAYOUT = "layout"
        private const val KEYS = "keys:"

        // The ways in: a service's history, the servers', and the general one (from the home screen, a link or a layout file).
        fun placeOf(serviceId: String, servers: Boolean): String = when {
            serviceId.isNotEmpty() -> "service:$serviceId"
            servers -> "servers"
            else -> "all"
        }
    }
}
