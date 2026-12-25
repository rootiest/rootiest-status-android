package dev.rootiest.status.data

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessagesTest {
    private val now = Instant.parse("2026-11-09T12:00:00Z")

    private fun message(ref: String, at: String = "2026-11-09T11:00:00Z", notify: Boolean = false) =
        Event(At = at, Kind = "message", Subject = "Warning", Detail = "text $ref", Ref = ref, Severity = "warn", Notify = notify)

    private fun view(vararg events: Event) = StatusView(Now = now.toString(), Level = "ok", Headline = "All good", Events = events.toList())

    private val serviceEvent = Event(At = "2026-11-09T11:00:00Z", Kind = "service", Subject = "Gitea", From = "up", To = "down")

    @Test fun onlyMessagesAreMessages() {
        assertEquals(listOf("a"), view(serviceEvent, message("a"), message("")).messages().map { it.Ref })
    }

    @Test fun theListShowsTheNewestFewOfTheLastWeek() {
        val old = message("old", at = "2026-11-01T11:00:00Z")
        val many = (1..7).map { message("m$it") }.toTypedArray()
        assertEquals(listOf("m1", "m2", "m3", "m4", "m5"), view(*many, old).recentMessages().map { it.Ref })
        assertEquals(emptyList<Event>(), view(old).recentMessages())
    }

    @Test fun nothingIsNotifiedOnTheFirstRun() {
        assertEquals(emptyList<Event>(), view(message("a", notify = true)).newNotices(null, now))
    }

    @Test fun onlyAMessagePostedToBeNotifiedIsNotified() {
        val notices = view(message("quiet"), message("loud", notify = true)).newNotices(emptySet(), now)
        assertEquals(listOf("loud"), notices.map { it.Ref })
    }

    @Test fun aMessageIsNotifiedOnce() {
        val v = view(message("a", notify = true))
        assertEquals(emptyList<Event>(), v.newNotices(v.messageRefs(), now))
    }

    @Test fun aMessageNoLongerSentIsGone() {
        assertEquals(setOf("withdrawn"), view(message("kept")).goneMessages(setOf("kept", "withdrawn")))
    }

    @Test fun nothingIsGoneOnTheFirstRun() {
        assertEquals(emptySet<String>(), view(message("a")).goneMessages(null))
    }

    @Test fun oldNewsIsNotNotified() {
        val old = message("a", at = "2026-11-07T11:00:00Z", notify = true)
        assertEquals(emptyList<Event>(), view(old).newNotices(emptySet(), now))
    }

    @Test fun aMessageIsHeadedWithItsTitleOrItsSeverity() {
        assertEquals("Approve a deploy", message("a").copy(Title = "Approve a deploy").heading)
        assertEquals("Warning", message("a").heading)
    }

    @Test fun deployMessagesAreToldByTheirId() {
        assertTrue(message("deploy-ask-0123456789abcdef0123456789abcdef-app").isDeploy)
        assertTrue(message("deploy-end-0123456789abcdef0123456789abcdef-app").isDeploy)
        assertFalse(message("redeploy-1234").isDeploy)
        assertFalse(message("0123456789abcdef").isDeploy)
    }

    @Test fun theApprovalPageIsAUsableLink() {
        for (link in listOf("https://hermes.rootiest.dev/r/0a1b2c", "https://hermes.rootiest.dev", "https://hermes.rootiest.dev:443/r/0a1b2c?x=1")) {
            assertEquals(link, usableLink(link))
            assertEquals(link, message("a").copy(Link = link).page)
        }
    }

    @Test fun anythingElseIsTreatedAsNoLink() {
        val refused = listOf(
            "http://hermes.rootiest.dev/r/1", // not https
            "HTTPS://evil.example/r/1",
            "https://status.rootiest.dev/r/1", // the hub takes these; the app opens Hermes alone
            "https://rootiest.dev/r/1",
            "https://hermes.rootiest.dev.evil.example/r/1",
            "https://xhermes.rootiest.dev/r/1",
            "https://hermes.rootiest.dev./r/1",
            "https://hermes.rootiest.dev:8443/r/1",
            "https://hermes.rootiest.dev@evil.example/r/1", // the name before an @ is a user name
            "https://hermes.rootiest.dev:443@evil.example/r/1",
            "https://user@hermes.rootiest.dev/r/1",
            "https://@hermes.rootiest.dev/r/1",
            "https://evil.example\\@hermes.rootiest.dev/r/1", // a browser reads the backslash as a slash
            "https://evil.example/https://hermes.rootiest.dev/r/1",
            "https://evil.example#@hermes.rootiest.dev/r/1",
            " https://hermes.rootiest.dev/r/1",
            "https://hermes.rootiest.dev/r/1\nhttps://evil.example",
            "//hermes.rootiest.dev/r/1",
            "hermes.rootiest.dev/r/1",
            "https:hermes.rootiest.dev/r/1",
            "javascript:alert(1)",
            "intent://hermes.rootiest.dev/#Intent;scheme=https;end",
            "",
        )
        for (link in refused) assertNull(link, usableLink(link))
        assertNull(usableLink(null))
        assertNull(message("a").page)
    }
}
