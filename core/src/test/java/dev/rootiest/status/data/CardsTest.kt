package dev.rootiest.status.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardsTest {
    private fun svc(id: String, name: String, state: String = "up", partOf: String = "") = ServiceView(ID = id, Name = name, State = state, PartOf = partOf)

    private val mail = svc("stalwart", "Mail")
    private val webmail = svc("bulwark", "Webmail", partOf = "stalwart")
    private val chat = svc("mattermost", "Chat")
    private val ntfy = svc("ntfy", "Notifications")
    private val signal = svc("molly", "Signal push", partOf = "ntfy")
    private val mqtt = svc("mqtt", "MQTT broker", partOf = "ntfy")
    private val group = GroupView("Messaging", listOf(mail, webmail, chat, ntfy, signal, mqtt))

    @Test
    fun partsJoinTheirCardInOrder() {
        val cards = group.cards()
        assertEquals(listOf("Mail", "Chat", "Notifications"), cards.map { it.service.Name })
        assertEquals(listOf(webmail), cards[0].parts)
        assertEquals(emptyList<ServiceView>(), cards[1].parts)
        assertEquals(listOf(signal, mqtt), cards[2].parts)
    }

    @Test
    fun aPartWithoutItsCardStandsAlone() {
        val g = GroupView("Messaging", listOf(webmail, chat))
        assertEquals(listOf("Webmail", "Chat"), g.cards().map { it.service.Name })
    }

    @Test
    fun servicesFromOlderHubsAreCardsOfTheirOwn() {
        val g = GroupView("Code", listOf(ServiceView(Name = "Gitea", State = "up"), ServiceView(Name = "Gists", State = "up")))
        assertEquals(listOf("Gitea", "Gists"), g.cards().map { it.service.Name })
        assertTrue(g.cards().all { it.parts.isEmpty() })
    }

    @Test
    fun theCardSaysItsWorstPart() {
        val c = ServiceCard(ntfy, listOf(signal.copy(State = "unhealthy", Shown = "unhealthy"), mqtt.copy(State = "down", Shown = "down")))
        assertEquals("MQTT broker", c.worsePart?.Name)
        assertEquals("down", c.shownState)
        assertEquals("MQTT broker down", c.stateText)
        assertTrue(c.isProblem)
    }

    @Test
    fun aPartNoWorseLeavesTheCardItsOwn() {
        val c = ServiceCard(mail.copy(State = "down", Shown = "down"), listOf(webmail.copy(State = "down", Shown = "down")))
        assertNull(c.worsePart)
        assertEquals("down", c.stateText)
        val healthy = ServiceCard(mail.copy(Shown = "healthy"), listOf(webmail.copy(Shown = "healthy")))
        assertEquals("healthy", healthy.stateText)
        assertFalse(healthy.isProblem)
    }

    @Test
    fun aDownPartMovesAndKeepsItsWholeCard() {
        val g = group.copy(Services = group.Services.map { if (it.Name == "MQTT broker") it.copy(State = "down") else it })
        val view = StatusView(Now = "", Level = "bad", Headline = "", Groups = listOf(g))
        val only = view.arranged(ServiceListMode.ProblemsOnly).Groups.single()
        assertEquals(listOf("Notifications", "Signal push", "MQTT broker"), only.Services.map { it.Name })
        val first = view.arranged(ServiceListMode.ProblemsFirst).Groups.single()
        assertEquals(listOf("Notifications", "Signal push", "MQTT broker", "Mail", "Webmail", "Chat"), first.Services.map { it.Name })
    }

    @Test
    fun cardLookups() {
        val view = StatusView(Now = "", Level = "ok", Headline = "", Groups = listOf(group))
        assertEquals(ntfy, view.cardServiceOf(mqtt))
        assertNull(view.cardServiceOf(chat))
        assertEquals("Notifications", group.cardOf("Signal push")?.service?.Name)
        assertEquals("Mail", group.cardOf("Mail")?.service?.Name)
    }

    @Test
    fun sparkMeansComeFromItsTitle() {
        val s = Spark(Has = true, Title = "Average response time, last 24 hours: Atlas 120 ms, Heracles 141 ms")
        assertEquals(listOf("Atlas" to 120, "Heracles" to 141), s.means)
        assertEquals("131 ms", s.mean)
        assertNull(Spark(Title = "No successful responses in the last 24 hours").mean)
    }

    @Test
    fun parsesTheNewFields() {
        val json = """{"ID":"stalwart","Name":"Mail","State":"up","Note":"","PartOf":"","Spark":{"Has":false,"Paths":null,"Title":""},
            "GmailTest":{"Text":"Last Gmail test 2 h ago (to Gmail in 6 s · from Gmail in 9 s)","Level":"ok","At":"2026-12-07T20:00:00Z",
            "Detail":"to Gmail in 6 s · from Gmail in 9 s","State":"up","Out":{"Delivered":true,"DeliveredMS":6000},"In":{"Delivered":true}},
            "MailReports":{"Text":"Mail reports 3 h ago (DMARC 14 pass)","Level":"warn","Warnings":["rootiest.org: 2 failed TLS sessions"],
            "Day":{"Messages":3,"Reports":3,"Domains":[]}},
            "Runs":[{"Label":"Mail test","Window":"7 d","Value":"4 s","Spark":{"Has":true,"Paths":[{"Class":"lrun","D":"M2.0 20.0L118.0 4.0"}],
            "Title":"Mail test delivery time, last 7 days: 2 runs, latest 4 s, slowest 4 s"}},
            {"Label":"From Gmail","Window":"7 d","Value":"no runs","Spark":{"Has":false,"Paths":null,"Title":"Delivery time from Gmail: no successful run in the last 7 days"}}]}"""
        val s = Json { ignoreUnknownKeys = true }.decodeFromString<ServiceView>(json)
        assertEquals("stalwart", s.ID)
        assertEquals("to Gmail in 6 s · from Gmail in 9 s", s.GmailTest?.Detail)
        assertEquals(listOf("rootiest.org: 2 failed TLS sessions"), s.MailReports?.Warnings)
        assertFalse(s.Spark.Has)
        assertEquals(listOf("Mail test" to "4 s", "From Gmail" to "no runs"), s.Runs.map { it.Label to it.Value })
        assertEquals("lrun", s.Runs[0].Spark.Paths?.single()?.Class)
        assertFalse(s.Runs[1].Spark.Has)
    }
}
