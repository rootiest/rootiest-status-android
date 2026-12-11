package dev.rootiest.status.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant

// Layout files and links shared with rootiest-hub's web history page. history-layout-web.json is a file the web page's "Save layout"
// wrote (2026-12-11): a renamed source, a hidden label, a hidden line, smooth lines and a chart with a range of its own.
class HistoryLayoutTest {
    private val webFile = javaClass.getResource("/history-layout-web.json")!!.readText()

    @Test
    fun readsTheWebPagesFile() {
        val l = parseLayoutFile(webFile)
        assertEquals(ViewRange("24h"), l.range)
        assertEquals(14, l.keys.size)
        assertEquals("net|atlas|down_mbps", l.keys.first())
        assertEquals(LineStyle.Smooth, l.style)
        assertEquals(UptimeAs.Line, l.uptime)
        assertTrue(l.band)
        assertEquals(mapOf("net|atlas|down_mbps" to "Gitea (main)"), l.names)
        assertEquals(setOf("net|atlas|up_mbps"), l.hiddenLabels)
        assertEquals(setOf("eff|gitea"), l.hiddenLines)
        assertEquals(mapOf("u:Mbit/s" to ViewRange("30d")), l.charts)
    }

    @Test
    fun writesTheSameFormatBack() {
        val l = parseLayoutFile(webFile).copy(range = ViewRange("custom", 1_796_860_800, 1_796_947_200), uptime = UptimeAs.Strips, band = false)
        val text = l.toJson(Instant.parse("2026-12-11T12:00:00Z"))
        // the fields the web page reads, by its names
        listOf(
            "\"type\": \"rootiest-status-history-layout\"", "\"version\": 1", "\"saved\": \"2026-12-11T12:00:00Z\"", "\"range\": \"custom\"",
            "\"from\": 1796860800", "\"to\": 1796947200", "\"style\": \"smooth\"", "\"uptime\": \"strips\"", "\"band\": false",
            "\"hiddenLabels\": [", "\"hiddenLines\": [", "\"u:Mbit/s\": {",
        ).forEach { assertTrue("$it in\n$text", text.contains(it)) }
        assertEquals(l, parseLayoutFile(text))
    }

    @Test
    fun keepsWhatItUnderstands() {
        val l = parseLayoutFile(
            """{"type":"rootiest-status-history-layout","version":1,"range":"custom","from":5,"to":2,"keys":["a",3,"b"],"style":"wavy",
               "uptime":"bars","band":"no","names":{"a":"","b":"${"x".repeat(100)}","c":7},"hiddenLabels":"a",
               "charts":{"ms":{"range":"7d"},"u:":{"range":"custom","from":9,"to":1},"u:%":{"range":"2w"}},"future":{"x":1}}""",
        )
        assertEquals(ViewRange("24h"), l.range) // a custom span that ends before it starts
        assertEquals(listOf("a", "b"), l.keys)
        assertEquals(LineStyle.Straight, l.style)
        assertEquals(UptimeAs.Line, l.uptime)
        assertTrue(l.band) // only false turns it off
        assertEquals(mapOf("b" to "x".repeat(80)), l.names) // empty names dropped, long ones cut as the web page does
        assertTrue(l.hiddenLabels.isEmpty())
        assertEquals(mapOf("ms" to ViewRange("7d")), l.charts)
    }

    @Test
    fun refusesWhatIsNotALayout() {
        listOf(
            "not json" to "it is not a status history layout",
            "[1,2]" to "it is not a status history layout",
            """{"type":"something-else","version":1}""" to "it is not a status history layout",
            """{"type":"rootiest-status-history-layout","version":2}""" to "it was saved by a newer version",
        ).forEach { (text, why) ->
            try {
                parseLayoutFile(text)
                fail("loaded $text")
            } catch (e: LayoutError) {
                assertEquals(why, e.message)
            }
        }
    }

    @Test
    fun linksAreTheWebPagesAddresses() {
        assertTrue(isHistoryLink("https://status.rootiest.dev/history?range=7d"))
        assertTrue(isHistoryLink("https://status.rootiest.dev/history"))
        assertFalse(isHistoryLink("https://status.rootiest.dev/"))
        assertFalse(isHistoryLink("https://evil.test/history"))

        val mine = HistoryLayout(keys = listOf("eff|vault"), names = mapOf("eff|gitea" to "Git"), hiddenLabels = setOf("eff|gitea"))
        val l = mine.withAddress("https://status.rootiest.dev/history?range=30d&k=eff%7Cgitea&k=svc%7Cgitea%7Catlas&style=stepped&uptime=strips&band=0")
        assertEquals(ViewRange("30d"), l.range)
        assertEquals(listOf("eff|gitea", "svc|gitea|atlas"), l.keys)
        assertEquals(LineStyle.Stepped, l.style)
        assertEquals(UptimeAs.Strips, l.uptime)
        assertFalse(l.band)
        assertEquals(mine.names, l.names) // the link's view, with the user's own names and hidden labels
        assertEquals(mine.hiddenLabels, l.hiddenLabels)
        // and back: what differs from the defaults, as the web page writes its address
        assertEquals(
            "https://status.rootiest.dev/history?range=30d&k=eff%7Cgitea&k=svc%7Cgitea%7Catlas&style=stepped&uptime=strips&band=0",
            l.address(),
        )
        assertEquals("https://status.rootiest.dev/history?from=10&to=20", HistoryLayout(range = ViewRange("custom", 10, 20)).address())
        assertEquals("https://status.rootiest.dev/history", HistoryLayout().address())
        // a custom span from the link; a bare address changes nothing
        assertEquals(ViewRange("custom", 10, 20), mine.withAddress("https://status.rootiest.dev/history?from=10&to=20").range)
        assertEquals(mine, mine.withAddress("https://status.rootiest.dev/history"))
    }
}
