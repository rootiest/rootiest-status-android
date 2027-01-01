package dev.rootiest.status.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusApiTest {
    private val api = StatusApi()

    // A copy of a signed-out answer from status.rootiest.dev; refresh it when the API changes.
    @Test
    fun parsesRealSnapshot() {
        val body = javaClass.getResource("/status-sample.json")!!.readText()
        val view = api.parse(body)
        assertTrue(view.Level in setOf("ok", "warn", "bad"))
        assertTrue(view.Groups.isNotEmpty())
        assertTrue(view.Groups.all { g -> g.Services.all { it.Bar.isNotEmpty() } })
        assertNull(view.Hosts) // signed out: no Servers section
    }

    @Test
    fun ignoresFieldsTheAppDoesNotDeclare() {
        val view = api.parse("""{"Now":"x","Level":"bad","Headline":"h","Novel":1,"Groups":[]}""")
        assertEquals("bad", view.Level)
    }

    @Test
    fun aMessagesTitleAndLinkAndWhoWasAnswered() {
        val view = api.parse(
            """{"Now":"x","Level":"ok","Headline":"h","Admin":true,"ShowServers":true,"Groups":[],"Events":[""" +
                """{"At":"x","Kind":"message","Subject":"Warning","Detail":"d","Ref":"deploy-ask-1-app","Notify":true,"Title":"Approve a deploy","Link":"https://hermes.rootiest.dev/r/1"},""" +
                """{"At":"x","Kind":"message","Subject":"Info","Detail":"d","Ref":"b"}]}""",
        )
        val (ask, plain) = view.Events!!
        assertEquals("Approve a deploy" to "https://hermes.rootiest.dev/r/1", ask.Title to ask.Link)
        assertEquals("" to "", plain.Title to plain.Link) // a message without them, or an older hub
        assertEquals(true to true, view.Admin to view.ShowServers)
        assertNull(api.parse("""{"Now":"x","Level":"ok","Headline":"h","Groups":[]}""").Admin)
    }

    @Test
    fun shownIsTheHealthOrTheStateFromAnOlderHub() {
        val view = api.parse(
            """{"Now":"x","Level":"ok","Headline":"h","Groups":[{"Name":"G","Services":[""" +
                """{"Name":"Notes","State":"up","Health":"healthy","Shown":"healthy"},""" +
                """{"Name":"Git","State":"up"}]}]}""",
        )
        val (notes, git) = view.Groups[0].Services
        assertEquals("healthy", notes.shownState)
        assertEquals("up", git.shownState) // no Shown: the State
    }

    @Test
    fun aServersLocationComesApartFromTheRestOfItsNote() {
        // as rootiest-hub's HostView encodes them since #144
        val view = api.parse(
            """{"Now":"x","Level":"ok","Headline":"h","Hosts":[""" +
                """{"Name":"Prometheus","State":"healthy","Note":"MO · hosts Gitea and Mattermost","Location":"MO","Place":"St. Louis, Missouri (Central US)"},""" +
                """{"Name":"Hestia","State":"healthy","Note":"MA","Location":"MA","Place":"Massachusetts"},""" +
                """{"Name":"r1","State":"healthy","Note":"serving traffic"}],"Groups":[]}""",
        )
        val (prometheus, hestia, r1) = view.Hosts!!
        assertEquals("St. Louis, Missouri (Central US)", prometheus.Place)
        assertEquals("hosts Gitea and Mattermost", prometheus.noteRest)
        assertEquals("", hestia.noteRest)
        assertEquals("serving traffic", r1.noteRest) // no location: the note as it is
    }

    @Test
    fun parsesAServersInternetLines() {
        // as rootiest-hub's HostView encodes them since #202; staff get NetDetail too
        val view = api.parse(
            """{"Now":"x","Level":"ok","Headline":"h","Hosts":[""" +
                """{"Name":"Talos","State":"healthy","Net":"internet 6.2 ms · ↓822 ↑380 Mbit/s","NetDetail":"public IP 203.0.113.7 since 9 Dec 13:29 UTC"},""" +
                """{"Name":"Atlas","State":"healthy"}],"Groups":[]}""",
        )
        val (talos, atlas) = view.Hosts!!
        assertEquals("internet 6.2 ms · ↓822 ↑380 Mbit/s", talos.Net)
        assertEquals("public IP 203.0.113.7 since 9 Dec 13:29 UTC", talos.NetDetail)
        assertEquals("", atlas.Net) // an older hub, or no report
    }

    @Test
    fun parsesTheBackupLine() {
        // as rootiest-hub's BackupView encodes it; the live answer has none while no report is published
        val view = api.parse(
            """{"Now":"x","Level":"ok","Headline":"h","Groups":[{"Name":"G","Services":[""" +
                """{"Name":"Notes","State":"up","Backup":{"Text":"Last backup 3 h ago (notes → b2, 12 MB)","Level":"ok"}},""" +
                """{"Name":"Git","State":"up"}]}]}""",
        )
        val (notes, git) = view.Groups[0].Services
        assertEquals(BackupLine("Last backup 3 h ago (notes → b2, 12 MB)", "ok"), notes.Backup)
        assertNull(git.Backup)
    }

    @Test
    fun backupTimeFollowsTheTimesSetting() {
        val now = java.time.Instant.parse("2026-11-02T16:05:00Z")
        val line = BackupLine("Last backup 3 h ago (Atlas → Hestia, 2.2 MiB)", "ok", "2026-11-02T13:05:00Z", "Atlas → Hestia, 2.2 MiB")
        val utc24 = TimeFormat(utc = true, hours = ClockHours.H24, date = DateStyle.Iso)
        assertEquals("Last backup 2026-11-02 13:05 UTC (Atlas → Hestia, 2.2 MiB)", line.text(utc24, now))
        assertEquals("Last backup 3 h ago (Atlas → Hestia, 2.2 MiB)", line.text(TimeFormat(style = TimeStyle.Relative), now))
        // an older hub sends the text alone
        assertEquals("Last backup 3 h ago (x)", BackupLine("Last backup 3 h ago (x)", "ok").text(utc24, now))
    }

    @Test
    fun backupCopyAgeIsShownWhenCopyAtIsSet() {
        val now = java.time.Instant.parse("2026-11-02T16:05:00Z")
        val utc24 = TimeFormat(utc = true, hours = ClockHours.H24, date = DateStyle.Iso)
        val relative = TimeFormat(style = TimeStyle.Relative, utc = true, hours = ClockHours.H24, date = DateStyle.Iso)

        // JSON without CopyAt defaults it to empty and renders without a copy clause
        val withoutCopy = api.parse(
            """{"Now":"x","Level":"ok","Headline":"h","Groups":[{"Name":"G","Services":[{"Name":"Notes","State":"up","Backup":{""" +
                """"Text":"Last backup 2 h ago (Heracles → Backblaze, 281.2 MiB)","Level":"ok",""" +
                """"At":"2026-11-02T14:05:00Z","Detail":"Heracles → Backblaze, 281.2 MiB"}}]}]}""",
        ).Groups[0].Services[0].Backup!!
        assertEquals("", withoutCopy.CopyAt)
        assertEquals("Last backup 2 h ago (Heracles → Backblaze, 281.2 MiB)", withoutCopy.text(relative, now))

        // fresh second copy: parsed from JSON, formatted with Settings > Times, and both times marked Strong
        val freshCopy = api.parse(
            """{"Now":"x","Level":"ok","Headline":"h","Groups":[{"Name":"G","Services":[{"Name":"Notes","State":"up","Backup":{""" +
                """"Text":"Backup 2h · copy 3d · 281.2 MiB","Level":"ok",""" +
                """"At":"2026-11-02T14:05:00Z","CopyAt":"2026-10-30T16:05:00Z","Detail":"Heracles → Backblaze, 281.2 MiB",""" +
                """"DetailRich":[{"Text":"Heracles → Backblaze, "},{"Text":"281.2 MiB","Strong":true}]}}]}]}""",
        ).Groups[0].Services[0].Backup!!
        assertEquals("2026-10-30T16:05:00Z", freshCopy.CopyAt)
        assertEquals("Last backup 2 h ago · copy 3 days ago (Heracles → Backblaze, 281.2 MiB)", freshCopy.text(relative, now))
        assertEquals("Last backup 2026-11-02 14:05 UTC · copy 2026-10-30 16:05 UTC (Heracles → Backblaze, 281.2 MiB)", freshCopy.text(utc24, now))
        assertEquals(
            listOf(
                Span("Last backup "),
                Span("2026-11-02 14:05 UTC", Strong = true),
                Span(" · copy "),
                Span("2026-10-30 16:05 UTC", Strong = true),
                Span(" ("),
                Span("Heracles → Backblaze, "),
                Span("281.2 MiB", Strong = true),
                Span(")"),
            ),
            freshCopy.rich(utc24, now),
        )
        assertEquals(freshCopy.text(utc24, now), freshCopy.rich(utc24, now).plain())

        // overdue second copy (> 9 days, Level = "warn"): relative falls back to clock after 7 days
        val overdueCopy = BackupLine(
            Text = "Backup 2h · copy 10d · 281.2 MiB",
            Level = "warn",
            At = "2026-11-02T14:05:00Z",
            Detail = "Heracles → Backblaze, 281.2 MiB",
            CopyAt = "2026-10-23T16:05:00Z",
        )
        assertEquals("Last backup 2 h ago · copy 2026-10-23 16:05 UTC (Heracles → Backblaze, 281.2 MiB)", overdueCopy.text(relative, now))
        assertEquals("Last backup 2026-11-02 14:05 UTC · copy 2026-10-23 16:05 UTC (Heracles → Backblaze, 281.2 MiB)", overdueCopy.text(utc24, now))
        assertEquals(overdueCopy.text(relative, now), overdueCopy.rich(relative, now).plain())
    }

    @Test
    fun keepsTheFiguresTheHubMarks() {
        // as rootiest-hub sends them: each server line, and a report line's text and detail, as spans with the figures Strong
        val view = api.parse(
            """{"Now":"x","Level":"ok","Headline":"h","Hosts":[{"Name":"Talos","State":"healthy","Vitals":"memory 57% free",""" +
                """"VitalsRich":[{"Text":"memory "},{"Text":"57% free","Strong":true}],""" +
                """"NetDetailRich":[[{"Text":"IP "},{"Text":"216.49.130.48","Strong":true}],[{"Text":"booted "},{"Text":"13 Nov 16:10 UTC","Strong":true}]]}],""" +
                """"Groups":[{"Name":"G","Services":[{"Name":"Notes","State":"up","Backup":{"Text":"Last backup 3 h ago (a → b, 2.2 MiB)","Level":"ok",""" +
                """"At":"2026-11-02T13:05:00Z","Detail":"a → b, 2.2 MiB","DetailRich":[{"Text":"a → b, "},{"Text":"2.2 MiB","Strong":true}]}}]}]}""",
        )
        val host = view.Hosts!![0]
        assertEquals(listOf(Span("memory "), Span("57% free", Strong = true)), host.VitalsRich)
        assertEquals(listOf("IP 216.49.130.48", "booted 13 Nov 16:10 UTC"), host.NetDetailRich.map { it.plain() })
        val now = java.time.Instant.parse("2026-11-02T16:05:00Z")
        val utc24 = TimeFormat(utc = true, hours = ClockHours.H24, date = DateStyle.Iso)
        val line = view.Groups[0].Services[0].Backup!!.rich(utc24, now)
        // the time the app writes is a figure too, and the line reads as text() does
        assertEquals(listOf(Span("Last backup "), Span("2026-11-02 13:05 UTC", Strong = true), Span(" ("), Span("a → b, "), Span("2.2 MiB", Strong = true), Span(")")), line)
        assertEquals(view.Groups[0].Services[0].Backup!!.text(utc24, now), line.plain())
        // an older hub: the plain text, one span
        assertEquals(listOf(Span("Last backup 3 h ago (x)")), BackupLine("Last backup 3 h ago (x)", "ok").rich(utc24, now))
    }

    @Test
    fun keepsTheToneOfADetailsCount() {
        // as rootiest-hub sends a count of smart home devices; any other detail, and an older hub's, is plain text
        val services = api.parse(
            """{"Now":"x","Level":"ok","Headline":"h","Groups":[{"Name":"G","Services":[""" +
                """{"Name":"CT Devices","State":"up","Detail":"1 of 7 devices offline (planned)",""" +
                """"DetailRich":[{"Text":"1 of 7","Strong":true,"Tone":"warn"},{"Text":" devices offline (planned)"}]},""" +
                """{"Name":"MA Zigbee","State":"up","Detail":"12 devices"}]}]}""",
        ).Groups[0].Services
        assertEquals(listOf(Span("1 of 7", Strong = true, Tone = "warn"), Span(" devices offline (planned)")), services[0].detailLine)
        assertEquals(services[0].Detail, services[0].detailLine.plain())
        assertEquals(listOf(Span("12 devices")), services[1].detailLine)
    }

    @Test
    fun parsesTheMailTestAndChecks() {
        // as rootiest-hub's MailTestView and CheckView encode them since #176; staff only, so the live signed-out answer has neither
        val view = api.parse(
            """{"Now":"x","Level":"ok","Headline":"h","Groups":[{"Name":"G","Services":[""" +
                """{"Name":"Mail","State":"up","Health":"unhealthy","Shown":"unhealthy",""" +
                """"MailTest":{"Text":"Last mail test 4 h ago (failed: not delivered within 3 min)","Level":"warn","At":"2026-11-28T09:06:54Z","Detail":"failed: not delivered within 3 min"},""" +
                """"Checks":[{"Name":"SMTP submission","State":"up"},{"Name":"IMAP","State":"down","Reason":"TLS: certificate expired"},{"Name":"Sieve","State":"","Novel":1}]},""" +
                """{"Name":"Webmail","State":"up","MailTest":{"Text":"Mail test off (no bot accounts set)","Level":"unknown"}},""" +
                """{"Name":"Git","State":"up"}]}]}""",
        )
        val (mail, webmail, git) = view.Groups[0].Services
        assertEquals(
            MailTestLine("Last mail test 4 h ago (failed: not delivered within 3 min)", "warn", "2026-11-28T09:06:54Z", "failed: not delivered within 3 min"),
            mail.MailTest,
        )
        assertEquals(
            listOf(CheckView("SMTP submission", "up"), CheckView("IMAP", "down", "TLS: certificate expired"), CheckView("Sieve")),
            mail.Checks,
        )
        assertEquals(listOf(CheckView("IMAP", "down", "TLS: certificate expired")), mail.failingChecks)
        assertEquals(MailTestLine("Mail test off (no bot accounts set)", "unknown"), webmail.MailTest) // At and Detail empty
        assertNull(git.MailTest) // absent: neither field
        assertEquals(emptyList<CheckView>(), git.Checks)
        assertEquals(emptyList<CheckView>(), git.failingChecks)
    }

    @Test
    fun mailTestTimeFollowsTheTimesSetting() {
        val now = java.time.Instant.parse("2026-11-28T13:06:54Z")
        val line = MailTestLine("Last mail test 4 h ago (delivered in 4 s)", "ok", "2026-11-28T09:06:54Z", "delivered in 4 s")
        val utc24 = TimeFormat(utc = true, hours = ClockHours.H24, date = DateStyle.Iso)
        assertEquals("Last mail test 2026-11-28 09:06 UTC (delivered in 4 s)", line.text(utc24, now))
        assertEquals("Last mail test 4 h ago (delivered in 4 s)", line.text(TimeFormat(style = TimeStyle.Relative), now))
        // off, or not run yet: no time to write, so the hub's text
        assertEquals("Last mail test unknown", MailTestLine("Last mail test unknown").text(utc24, now))
    }

    @Test
    fun checksReadAsThePageWritesThem() {
        assertEquals("SMTP submission up", CheckView("SMTP submission", "up").text)
        assertEquals("IMAP down: TLS: certificate expired", CheckView("IMAP", "down", "TLS: certificate expired").text)
        assertEquals("Login page unknown", CheckView("Login page").text) // before its first check
    }
}
