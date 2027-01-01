package dev.rootiest.status.data

import java.time.Instant
import kotlinx.serialization.Serializable

// The JSON from rootiest-hub's GET /api/status (internal/status/view.go, type View). Field names match Go's
// exported names. Only what the app shows is declared; the parser ignores the rest.

@Serializable
data class StatusView(
    val Now: String,
    val Level: String, // ok, warn, bad
    val Headline: String,
    val Failover: Boolean = false,
    val Hosts: List<HostView>? = null, // null unless the viewer may see the Servers section
    val Groups: List<GroupView> = emptyList(),
    val Events: List<Event>? = null,
    // Who the hub answered, as far as it says: staff, and someone who may see the Servers section. Null from a hub that does not say
    val Admin: Boolean? = null,
    val ShowServers: Boolean? = null,
)

@Serializable
data class HostView(
    val Name: String,
    val State: String,
    val Note: String = "", // its location first, then the rest: "MO · hosts Gitea and Mattermost"
    val Vitals: String = "",
    val Net: String = "", // its link to the internet now ("internet 6.2 ms · ↓822 ↑380 Mbit/s"); "" when unknown or from older hubs
    val NetDetail: String = "", // staff only: its public IP and boot time, or when and from which IP a quiet server last reported
    val Planned: Boolean = false,
    val Location: String = "", // where it is, as a code ("MO"); "" from older hubs
    val Place: String = "", // the location in full ("St. Louis, Missouri (Central US)", or the state's name); "" from older hubs
    val Icon: String = "", // its rootiest-icons icon by name ("rootiest-server-atlas"); "" from older hubs, shown as the plain logo
    // Vitals and Net with their figures marked Strong, and NetDetail as its lines (the IP, then the boot time), each marked the same way;
    // empty from older hubs, which send only the plain lines
    val VitalsRich: List<Span> = emptyList(),
    val NetRich: List<Span> = emptyList(),
    val NetDetailRich: List<List<Span>> = emptyList(),
) {
    // Note without the location at its start, for the line that shows the location as a tap target.
    val noteRest: String
        get() = if (Location.isNotEmpty() && Note.startsWith(Location)) Note.removePrefix(Location).removePrefix(" · ") else Note
}

@Serializable
data class GroupView(
    val Name: String,
    val Services: List<ServiceView> = emptyList(),
)

@Serializable
data class ServiceView(
    val ID: String = "", // the catalog id; "" from older hubs
    val Name: String,
    val Host: String = "",
    val Direct: Boolean = false, // probed by TCP connect, not through the edge: Host is a name, not a link
    val State: String, // up, down, standby, unhealthy (answers, but a health check fails)
    val Uptime: String = "",
    val UptimeRich: List<Span> = emptyList(), // Uptime with its percentage marked Strong ("99.750%"); empty from older hubs
    val Bar: List<BarCell> = emptyList(),
    val Detail: String = "",
    val DetailRich: List<Span> = emptyList(), // Detail with its count marked Strong and toned ("1 of 7" devices offline); empty for most services and from older hubs
    val Planned: Boolean = false,
    val Backup: BackupLine? = null, // only for services that publish a backup report
    val MailTest: MailTestLine? = null, // only for a service with an end-to-end mail test (Mail), and only for staff
    val Checks: List<CheckView> = emptyList(), // its sub-checks ("SMTP submission", "IMAP"); a down one makes Shown unhealthy; staff only
    val Health: String = "", // its containers' health checks: healthy, unhealthy, starting, or "" (none known)
    val Shown: String = "", // what the page's pill and dot say: State, or healthy/starting for one that answers; "" from older hubs
    val Icon: String = "", // its rootiest-icons icon by name ("rootiest-gitea"); "" from older hubs, shown as the plain logo
    val Note: String = "", // the catalog's note ("serves IoT traffic")
    // The ID of the service whose card shows this one inside it (Webmail in Mail's), sent only when the viewer sees that service too. The
    // service still has its own place in its group; the list draws it only inside that card.
    val PartOf: String = "",
    val GmailTest: GmailTestLine? = null, // only for a service with a Gmail delivery test (Mail), and only for staff
    val MailReports: MailReportsLine? = null, // only for a service that summarises DMARC and TLS reports (Mail), and only for staff
    val Spark: Spark = Spark(), // its response time over the last 24 hours; drawn for staff only
    val Runs: List<MiniChart> = emptyList(), // its periodic tests' charts over the last week (Mail's), and its devices' over the last day (Bluetooth); staff only
) {
    // the uptime line, its percentage marked for bold when the hub marked it
    val uptimeLine: List<Span>
        get() = UptimeRich.ifEmpty { listOf(Span(Uptime)) }

    // the detail line, its count marked when the hub marked it
    val detailLine: List<Span>
        get() = DetailRich.ifEmpty { listOf(Span(Detail)) }

    // What to show for the service: the hub's Shown, or its State from a hub too old to send one.
    val shownState: String get() = Shown.ifEmpty { State }

    // The sub-checks that are down, each with why: what the watch shows of them.
    val failingChecks: List<CheckView> get() = Checks.filter { it.State == "down" }
}

// One sub-check under a service, as rootiest-hub's CheckView encodes it. State is "" before its first check; Reason is sent only
// while it is down ("TLS: certificate expired on ...").
@Serializable
data class CheckView(
    val Name: String,
    val State: String = "",
    val Reason: String = "",
) {
    // The state as the page writes it: "unknown" before the first check.
    val shownState: String get() = State.ifEmpty { "unknown" }

    // "IMAP up", or "IMAP down: TLS: certificate expired on ..." while it is down.
    val text: String get() = "$Name $shownState" + if (Reason.isNotEmpty()) ": $Reason" else ""
}

// The line about a service's last backup, as the page shows it under the service ("Last backup 3 h ago (...)", or with "· copy ..." for
// restic services that keep a weekly second copy). At (ISO 8601), Detail ("Atlas → Hestia, 2.2 MiB") and CopyAt (optional, ISO 8601) are
// its parts, sent by newer hubs so the times can follow Settings.
@Serializable
data class BackupLine(
    val Text: String,
    val Level: String = "unknown", // ok, warn (older than the hub allows), unknown (no report)
    val At: String = "",
    val Detail: String = "",
    val CopyAt: String = "",
    val TextRich: List<Span> = emptyList(), // Text and Detail with their figures marked Strong; empty from older hubs
    val DetailRich: List<Span> = emptyList(),
) {
    // The line with the time written by Settings > Times; the hub's own text when it sent no parts.
    fun text(times: TimeFormat, now: Instant): String = when {
        At.isBlank() || Detail.isBlank() -> Text
        CopyAt.isBlank() -> "Last backup ${times.format(At, now)} ($Detail)"
        else -> "Last backup ${times.format(At, now)} · copy ${times.format(CopyAt, now)} ($Detail)"
    }

    // The same line with its figures marked for bold: the time(s), and the detail's own figures.
    fun rich(times: TimeFormat, now: Instant): List<Span> {
        if (At.isBlank() || Detail.isBlank()) return TextRich.ifEmpty { listOf(Span(Text)) }
        val detail = DetailRich.ifEmpty { listOf(Span(Detail)) }
        if (CopyAt.isBlank()) return reportLine("Last backup ", times.format(At, now), detail)
        return listOf(
            Span("Last backup "),
            Span(times.format(At, now), Strong = true),
            Span(" · copy "),
            Span(times.format(CopyAt, now), Strong = true),
            Span(" ("),
        ) + detail + Span(")")
    }
}

// The line about a service's last end-to-end mail test, the same shape as BackupLine (rootiest-hub's MailTestView): "Last mail test 4 h
// ago (failed: not delivered within 3 min)". At and Detail are empty while the test is off or has not run; Text then says so.
@Serializable
data class MailTestLine(
    val Text: String,
    val Level: String = "unknown", // ok, warn (failed, or older than the hub allows), unknown (off or not run yet)
    val At: String = "",
    val Detail: String = "",
    val TextRich: List<Span> = emptyList(), // Text and Detail with their figures marked Strong; empty from older hubs
    val DetailRich: List<Span> = emptyList(),
) {
    // The line with the time written by Settings > Times; the hub's own text when it sent no parts.
    fun text(times: TimeFormat, now: Instant): String =
        if (At.isBlank() || Detail.isBlank()) Text else "Last mail test ${times.format(At, now)} ($Detail)"

    // The same line with its figures marked for bold: the time, and the detail's own figures.
    fun rich(times: TimeFormat, now: Instant): List<Span> =
        if (At.isBlank() || Detail.isBlank()) TextRich.ifEmpty { listOf(Span(Text)) } else reportLine("Last mail test ", times.format(At, now), DetailRich.ifEmpty { listOf(Span(Detail)) })
}

// The line about a service's last Gmail test (rootiest-hub's GmailTestView), a message each way between the mail server and Gmail: "Last
// Gmail test 2 h ago (to Gmail in 6 s · from Gmail in 9 s)". The hub also sends each leg's parts; the app shows the line.
@Serializable
data class GmailTestLine(
    val Text: String,
    val Level: String = "unknown", // ok, warn (a leg failed, landed in Spam, failed SPF/DKIM/DMARC, or the run is overdue), unknown
    val At: String = "",
    val Detail: String = "",
    val TextRich: List<Span> = emptyList(), // Text and Detail with their figures marked Strong; empty from older hubs
    val DetailRich: List<Span> = emptyList(),
) {
    fun text(times: TimeFormat, now: Instant): String =
        if (At.isBlank() || Detail.isBlank()) Text else "Last Gmail test ${times.format(At, now)} ($Detail)"

    // The same line with its figures marked for bold: the time, and the detail's own figures.
    fun rich(times: TimeFormat, now: Instant): List<Span> =
        if (At.isBlank() || Detail.isBlank()) TextRich.ifEmpty { listOf(Span(Text)) } else reportLine("Last Gmail test ", times.format(At, now), DetailRich.ifEmpty { listOf(Span(Detail)) })
}

// The summary of the DMARC and TLS reports other mail servers sent about the domains (rootiest-hub's MailReportsView): "Mail reports 3 h ago
// (DMARC 14 pass · TLS 4 ok)", and while it is yellow, why, one warning each.
@Serializable
data class MailReportsLine(
    val Text: String,
    val Level: String = "unknown", // ok, warn (a warning, or the run failed or is overdue), unknown (off or not run yet)
    val At: String = "",
    val Detail: String = "",
    val Warnings: List<String> = emptyList(),
    val TextRich: List<Span> = emptyList(), // Text and Detail with their figures marked Strong; empty from older hubs
    val DetailRich: List<Span> = emptyList(),
) {
    fun text(times: TimeFormat, now: Instant): String =
        if (At.isBlank() || Detail.isBlank()) Text else "Mail reports ${times.format(At, now)} ($Detail)"

    // The same line with its figures marked for bold: the time, and the detail's own figures.
    fun rich(times: TimeFormat, now: Instant): List<Span> =
        if (At.isBlank() || Detail.isBlank()) TextRich.ifEmpty { listOf(Span(Text)) } else reportLine("Mail reports ", times.format(At, now), DetailRich.ifEmpty { listOf(Span(Detail)) })
}

// A service's response-time chart as rootiest-hub draws it: one SVG path per line in a 140 by 44 box, covering the last 24 hours. Paths
// are per edge server (Class l0, l1, ...), or one line for a service checked directly (l0) or by its server's heartbeat (lhb). Title lists
// each line's mean: "Average response time, last 24 hours: Atlas 123 ms, Heracles 140 ms". Has is false (and Paths null) for anyone but
// staff, or with no data.
@Serializable
data class Spark(
    val Has: Boolean = false,
    val Paths: List<SparkPath>? = null,
    val Title: String = "",
) {
    // Each line's name and mean, read from Title, in the order of Paths.
    val means: List<Pair<String, Int>>
        get() = Title.substringAfter(": ", "").split(", ").mapNotNull { part ->
            val m = MEAN.matchEntire(part.trim()) ?: return@mapNotNull null
            m.groupValues[1] to m.groupValues[2].toInt()
        }

    // The figure the page writes beside the chart: the mean of the lines' means ("123 ms"), or null without any.
    val mean: String?
        get() = means.takeIf { it.isNotEmpty() }?.let { "${Math.round(it.sumOf { m -> m.second }.toDouble() / it.size)} ms" }

    companion object {
        const val WIDTH = 140f
        const val HEIGHT = 44f
        private val MEAN = Regex("""(.+) (\d+) ms""")
    }
}

// One chart of a service's periodic test (rootiest-hub's MiniChart, in a service's Runs): its Label ("Mail test", "To Gmail", "From
// Gmail"), the span it covers ("7 d"), its latest run's time ("4 s", or "no runs"), and its line, one point a run, in a 120 by 24 box
// (Class lrun). Spark.Title says how many runs, the latest and the slowest; Has is false with no run in that time.
// A service that counts devices (Bluetooth) has one too: "Devices" over "24 h", valued "0 of 36", with a line for the visible ones (Class
// lvis) and one for the connected ones (l1).
@Serializable
data class MiniChart(
    val Label: String,
    val Window: String = "",
    val Value: String = "",
    val Spark: Spark = Spark(),
) {
    companion object {
        const val WIDTH = 120f
        const val HEIGHT = 24f
    }
}

@Serializable
data class SparkPath(val Class: String = "", val D: String = "")

@Serializable
data class BarCell(
    val Day: String,
    val Class: String, // ok, warn, bad, none
    val Title: String,
)

@Serializable
data class Event(
    val At: String,
    val Kind: String, // edge, service, host, message
    val Subject: String, // the service's or server's name; "Edge" for an edge move; a message's severity, as it reads ("Warning")
    val From: String = "",
    val To: String = "",
    val Detail: String = "", // a message's text
    val Ref: String = "", // a message's id, the same on every host
    val Severity: String = "", // a message's: info, notice, warn, critical
    val Audience: List<String> = emptyList(), // who a message is for; sent only to staff
    val Notify: Boolean = false, // a message posted to be notified
    val Title: String = "", // a message's own title, shown in place of its severity; "" when it has none, and from older hubs
    val Link: String = "", // the page a message is about; "" likewise. The app opens only some (usableLink)
)

// A piece of a line from the hub (rootiest-hub's Span). Strong marks a figure ("57% free", "6.9 ms", "2.2 MiB"), which the app sets in
// bold so it stands out from its label, as the page does. Tone colours a figure that says how things are: ok, warn or bad, or "" for the
// line's own colour.
@Serializable
data class Span(val Text: String, val Strong: Boolean = false, val Tone: String = "")

// A report's line: what it is, when it ran (Strong), and what it found in brackets ("Last backup 3 h ago (Atlas → Hestia, 2.2 MiB)").
internal fun reportLine(what: String, time: String, detail: List<Span>): List<Span> =
    listOf(Span(what), Span(time, Strong = true), Span(" (")) + detail + Span(")")

// The line as plain text.
fun List<Span>.plain(): String = joinToString("") { it.Text }
