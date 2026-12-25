package dev.rootiest.status.data

import java.time.Duration
import java.time.Instant
import kotlinx.serialization.json.Json

// How the phone app hands each snapshot to the watch app: one Wearable Data Layer item at PATH holding the snapshot as JSON
// under KEY. The phone replaces it after each good fetch; the watch saves it in its own StatusCache and redraws its tile.
// A Data Layer item holds at most 100 KB and a signed-in snapshot is larger (mostly each service's 90-day uptime bar), so only
// what the watch shows is sent: no bars, no response-time or test charts, no server notes, vitals or network lines, and of the events only the recent messages (without their titles and links) and the services' changes.
object WatchSnapshot {
    const val PATH = "/status"
    const val KEY = "view"
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(view: StatusView): String = json.encodeToString(view.forWatch())

    fun decode(text: String): StatusView? = runCatching { json.decodeFromString<StatusView>(text) }.getOrNull()
}

// Only what the watch shows: what the phone sends, and what the watch keeps of its own fetch.
fun StatusView.forWatch(): StatusView {
    val messages = recentMessages().toSet()
    return copy(
        // the watch heads a message with its severity and opens no links, so it is sent neither
        Events = Events?.filter { it in messages || it.Kind == "service" }?.map { it.copy(Title = "", Link = "") },
        Hosts = Hosts?.map { it.copy(Note = "", Vitals = "", Net = "", NetDetail = "", VitalsRich = emptyList(), NetRich = emptyList(), NetDetailRich = emptyList()) },
        Groups = Groups.map { g -> g.copy(Services = g.Services.map { it.copy(Bar = emptyList(), Spark = Spark(), Runs = emptyList(), UptimeRich = emptyList()) }) },
    )
}

// How the phone hands its status-page sign-in to the watch app, so the watch's own fetch (while the phone is away) gets the
// signed-in view too: one Data Layer item at PATH with the token under TOKEN and its proof under PROOF. The phone replaces it
// after each good fetch and deletes it on signing out; the watch keeps the pair in its own AuthStore.forStatus. The hub only
// checks that the proof matches the token, not which device sends them, so the watch needs no sign-in of its own; the copy
// runs out with the phone's, and the hub's signout-all ends both.
object WatchSignIn {
    const val PATH = "/sign-in"
    const val TOKEN = "token"
    const val PROOF = "proof"
}

// What the watch's tile shows: the Everything widget's level and headline, its first few rows of what is wrong, and the recent
// messages: the newest in full when all is well, how many there are while something is wrong.
data class WatchSummary(val level: String, val headline: String, val rows: List<String>, val more: Int, val latest: String? = null, val messages: Int = 0) {
    // the lines under the headline: the rows and how many more the list has, or the message or where the rest is when all is well
    fun detail(): String {
        if (rows.isEmpty()) return latest ?: "Tap for every service"
        val more = "and $more more".takeIf { more > 0 }
        val messages = when (messages) {
            0 -> null
            1 -> "1 message"
            else -> "$messages messages"
        }
        return (rows + listOfNotNull(more, messages)).joinToString("\n")
    }
}

fun StatusView.watchSummary(maxRows: Int = 3): WatchSummary {
    val content = widgetContent(WidgetScope.All)
    val messages = recentMessages()
    // the count of messages takes one of the tile's few lines
    val shown = content.rows.take(if (messages.isEmpty()) maxRows else maxRows - 1).map { it.text }
    return WatchSummary(
        content.level,
        content.headline,
        shown,
        (content.rows.size - shown.size).coerceAtLeast(0),
        messages.firstOrNull()?.let { "${it.Subject}: ${it.Detail}" },
        messages.size,
    )
}

// How old the watch's copy is ("Updated 5 min ago"), from the time in the snapshot. Null when that does not parse.
fun StatusView.updatedAgo(now: Instant): String? =
    runCatching { Instant.parse(Now) }.getOrNull()?.let { "Updated " + TimeFormat(style = TimeStyle.Relative).format(it, now) }

// What a watch-face complication shows: "OK" or how many are down beside the level's icon, and the services up out of all of them
// for a ranged (gauge) slot.
data class WatchComplication(val level: String, val text: String, val up: Int, val total: Int)

fun StatusView.watchComplication(): WatchComplication {
    val problems = problems().size
    val services = Groups.flatMap { it.Services }
    return WatchComplication(
        level = Level,
        text = if (problems == 0) "OK" else "$problems down",
        up = services.count { !it.isProblem },
        total = services.size,
    )
}

// How old the phone's snapshot may get before the watch fetches the status itself (out of Bluetooth range, the phone off,
// or no Google Play services). Twice the phone's 15-minute job, so a phone in range keeps the watch from fetching at all.
val WATCH_STALE_AFTER: Duration = Duration.ofMinutes(30)

// Whether the watch should fetch the status itself: no snapshot from the phone, one whose time does not parse, or one
// made more than staleAfter before now. A time ahead of now (the watch's clock was set back) counts as stale too, or the watch
// would never fetch until the phone came back.
fun phoneSnapshotStale(phone: StatusView?, now: Instant, staleAfter: Duration = WATCH_STALE_AFTER): Boolean {
    val made = phone?.madeAt() ?: return true
    val age = Duration.between(made, now)
    return age.isNegative || age > staleAfter
}

// Where the snapshot the watch shows came from.
enum class WatchSource { Phone, Watch }

data class WatchShown(val view: StatusView, val source: WatchSource) {
    // the list's line saying the watch fetched it itself, and that it is the public view (no Servers section) when the phone
    // has not handed the watch its sign-in (WatchSignIn)
    val sourceNote: String?
        get() = when (source) {
            WatchSource.Phone -> null
            WatchSource.Watch -> if (view.Hosts == null) "From the watch: public view, no servers" else "From the watch"
        }
}

// Which snapshot the watch shows: the phone's while it is fresh (it may hold the Servers section), otherwise whichever of the
// two the hub made last. A phone snapshot newer than the watch's own fetch wins again as soon as it arrives.
fun watchShown(phone: StatusView?, fetched: StatusView?, now: Instant, staleAfter: Duration = WATCH_STALE_AFTER): WatchShown? {
    if (fetched == null) return phone?.let { WatchShown(it, WatchSource.Phone) }
    if (phone == null) return WatchShown(fetched, WatchSource.Watch)
    if (!phoneSnapshotStale(phone, now, staleAfter)) return WatchShown(phone, WatchSource.Phone)
    val phoneAt = phone.madeAt()
    val fetchedAt = fetched.madeAt() ?: return WatchShown(phone, WatchSource.Phone)
    return if (phoneAt == null || fetchedAt > phoneAt) WatchShown(fetched, WatchSource.Watch) else WatchShown(phone, WatchSource.Phone)
}

private fun StatusView.madeAt(): Instant? = runCatching { Instant.parse(Now) }.getOrNull()
