package dev.rootiest.status.data

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// The fixtures history-sources.json and history-series.json are what status.rootiest.dev's history API answered signed out
// (2026-12-11): the public services, and a day of two of them at an hour a bucket, with a key that does not exist.
class HistoryTest {
    private fun resource(name: String) = javaClass.getResource("/$name")!!.readText()

    private val api = HistoryApi()
    private val sources = api.parseSources(resource("history-sources.json")).sources

    @Test
    fun readsTheHubsAnswers() {
        assertEquals(14, sources.size)
        assertTrue(sources.all { it.kind == "check" && it.section == "services" && it.unit == "%" })
        val a = api.parseSeries(resource("history-series.json"))
        assertEquals(3600, a.step)
        val gitea = a.of("eff|gitea")!!
        assertEquals(24, gitea.t.size)
        assertEquals(gitea.t.size, gitea.up.size)
        assertEquals(gitea.t.size, gitea.worst.size)
        assertTrue(gitea.t.zipWithNext().all { (x, y) -> y - x == 3600L })
        assertEquals(0, a.of("eff|nothing")!!.t.size) // a key that does not exist answers empty, every list there
    }

    // Standby-only buckets have no uptime, and no good check no response time: null, not 0.
    @Test
    fun readsNullsAndMeasurements() {
        val a = api.parseSeries(
            """{"from":0,"to":600,"step":300,"series":[
              {"key":"svc|a|r1","kind":"check","t":[0,300],"n":[5,5],"up":[null,0.5],"ms":[null,102.5],"msMax":[null,140],"worst":["standby","down"]},
              {"key":"vitals|r1|load","kind":"metric","t":[0],"n":[5],"mean":[0.5],"low":[0.1],"high":[1.2]}]}""",
        )
        val c = a.of("svc|a|r1")!!
        assertNull(c.up[0])
        assertNull(c.ms[0])
        assertEquals(listOf(null, 50.0), c.values(HistoryField.Uptime))
        assertEquals(listOf(0.5), a.of("vitals|r1|load")!!.values(HistoryField.Mean))
    }

    private fun src(key: String, section: String, group: String, label: String, unit: String, kind: String = "check") =
        HistorySource(key, kind, section, group, label, unit)

    private val staff = listOf(
        src("eff|gitea", "services", "Code", "Gitea", "%"),
        src("svc|gitea|heracles", "services", "Code", "Gitea on Heracles", "ms"),
        src("svc|gitea|atlas", "services", "Code", "Gitea on Atlas", "ms"),
        src("eff|vault", "services", "Accounts", "Vault", "%"),
        src("host|atlas", "servers", "Atlas", "Health", "%"),
        src("host|heracles", "servers", "Heracles", "Health", "%"),
        src("vitals|atlas|load", "servers", "Atlas", "Load", "", "metric"),
        src("vitals|heracles|load", "servers", "Heracles", "Load", "", "metric"),
        src("vitals|atlas|temp", "servers", "Atlas", "CPU temperature", "°C", "metric"),
        src("net|atlas|rtt_ms", "servers", "Atlas", "Round trip", "ms", "metric"),
        src("net|atlas|down_mbps", "servers", "Atlas", "Download", "Mbit/s", "metric"),
        src("bkp|gitea", "checks", "Code", "Gitea: backup", "%"),
        src("mailtest|stalwart|delivered", "checks", "Messaging", "Mail: Mail test delivery", "ms", "metric"),
    )
    private val byKey = staff.associateBy { it.key }

    @Test
    fun picksWhatAScreenStartsWith() {
        assertEquals(listOf("eff|gitea", "svc|gitea|heracles", "svc|gitea|atlas"), serviceKeys(staff, "gitea"))
        assertEquals(listOf("host|atlas", "vitals|atlas|load", "net|atlas|rtt_ms", "net|atlas|down_mbps"), serverKeys(staff, "Atlas"))
        assertEquals(
            listOf("host|atlas", "host|heracles", "vitals|atlas|load", "vitals|heracles|load", "net|atlas|rtt_ms", "net|atlas|down_mbps"),
            serverKeys(staff),
        )
        assertEquals(listOf("eff|gitea", "eff|vault"), defaultKeys(staff))
        assertEquals(sources.take(8).map { it.key }, defaultKeys(sources))
    }

    @Test
    fun sortsSourcesIntoCharts() {
        val charts = historyCharts(staff.map { it.key }, byKey)
        // measured figures in ms are charted by what they time, apart from the checks' response time: the web page's ids and titles
        assertEquals(listOf("uptime", "ms", "u:", "u:°C", "u:ms:net", "u:Mbit/s", "u:ms:mail"), charts.map { it.id })
        assertEquals(listOf("Uptime", "Response time", "Load", "CPU temperature", "Round trip", "Download", "Mail delivery"), charts.map { it.title })
        val uptime = charts[0]
        assertEquals(7, uptime.members.size) // every check: the services and their servers, the servers' health, the backup
        assertTrue(uptime.uptime)
        assertEquals(HistoryField.ResponseTime, charts[1].members.first().field)
        assertEquals("Load", charts[2].title)
        assertEquals("Atlas: Load", charts[2].members.first().source.displayName())
        assertEquals("Gitea on Heracles", charts[1].members.first().source.displayName())
        // more than two things in one unit: the unit names the chart
        val many = (1..3).map { src("vitals|s$it|x$it", "servers", "S$it", "Thing $it", "%", "metric") }
        assertEquals("Percent", historyCharts(many.map { it.key }, many.associateBy { it.key }).single().title)
        assertTrue(historyCharts(listOf("nope"), byKey).isEmpty())
    }

    @Test
    fun saysWhatASourceCharts() {
        assertEquals("", byKey.getValue("eff|gitea").charted())
        assertEquals(" (uptime, ms)", byKey.getValue("svc|gitea|atlas").charted())
        assertEquals(" (ms)", byKey.getValue("net|atlas|rtt_ms").charted())
        assertEquals(" (°C)", byKey.getValue("vitals|atlas|temp").charted())
        assertEquals("", byKey.getValue("vitals|atlas|load").charted())
    }

    @Test
    fun bandsFollowTheirLines() {
        val s = HistorySeries(
            "net|atlas|rtt_ms", "metric", t = listOf(0L, 300, 600, 3600), n = listOf(1, 1, 1, 1),
            mean = listOf(2.0, 3.0, 4.0, 5.0), low = listOf(1.0, 2.0, 3.0, 4.0), high = listOf(3.0, 4.0, 5.0, 6.0),
        )
        // the line breaks at the hour-long gap; a stretch of one point has no band
        assertEquals(2, s.runs(HistoryField.Mean, 0, 300).size)
        assertEquals(listOf(listOf(BandPoint(0.0, 1.0, 3.0), BandPoint(1.0, 2.0, 4.0), BandPoint(2.0, 3.0, 5.0))), s.bandRuns(HistoryField.Mean, 0, 300))
        val c = HistorySeries("svc|x|y", "check", t = listOf(0L, 300), n = listOf(1, 1), up = listOf(1.0, 1.0), ms = listOf(80.0, 90.0), msMax = listOf(200, 210), worst = listOf("up", "up"))
        assertEquals(listOf(listOf(BandPoint(0.0, 80.0, 200.0), BandPoint(1.0, 90.0, 210.0))), c.bandRuns(HistoryField.ResponseTime, 0, 300))
        assertTrue(c.bandRuns(HistoryField.Uptime, 0, 300).isEmpty())
    }

    @Test
    fun breaksLinesOnlyWhereSomethingIsMissing() {
        val step = 300L
        // every 5 minutes, then a bucket with nothing to show, then a gap of an hour: three runs
        val s = HistorySeries(
            "k", "metric",
            t = listOf(0, 300, 600, 900, 1200, 4800, 5100),
            mean = listOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0),
        )
        val runs = s.runs(HistoryField.Mean, from = 0, step = step)
        assertEquals(listOf(listOf(0.0, 1.0, 2.0, 3.0, 4.0), listOf(16.0, 17.0)), runs.map { r -> r.map { it.x } })
        val withNull = HistorySeries("k", "check", t = listOf(0, 300, 600, 900), up = listOf(1.0, null, 0.5, 1.0))
        assertEquals(listOf(listOf(100.0), listOf(50.0, 100.0)), withNull.runs(HistoryField.Uptime, 0, step).map { r -> r.map { it.y } })
        // older rows kept hourly in a 15-minute chart: points an hour apart are the usual spacing, not a gap
        val coarse = HistorySeries("k", "metric", t = (0L until 10).map { it * 3600 }, mean = (0 until 10).map { it.toDouble() })
        assertEquals(1, coarse.runs(HistoryField.Mean, 0, 900).size)
        assertTrue(HistorySeries("k", "metric").runs(HistoryField.Mean, 0, step).isEmpty())
    }

    @Test
    fun formatsAsTheWebPage() {
        assertEquals("100.00%", formatValue(100.0, "%"))
        assertEquals("99.95%", formatValue(99.95, "%"))
        assertEquals("99.123%", formatValue(99.1234, "%"))
        assertEquals("812 Mbit/s", formatValue(812.4, "Mbit/s"))
        assertEquals("14.3 ms", formatValue(14.25, "ms")) // half up, as the web page's toFixed
        assertEquals("0.53", formatValue(0.53, ""))
        assertEquals("–", formatValue(null, "ms"))
    }

    // An OkHttp client that answers every request itself and remembers them.
    private class FakeHub(val answer: (Request) -> String, val code: Int = 200) : Interceptor {
        val seen = mutableListOf<Request>()
        override fun intercept(chain: Interceptor.Chain): Response {
            synchronized(seen) { seen += chain.request() }
            return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .body(answer(chain.request()).toResponseBody("application/json".toMediaType())).build()
        }
    }

    private fun api(hub: FakeHub, creds: Credentials? = Credentials("tok", "proof")) =
        HistoryApi({ creds }, "https://status.test", OkHttpClient.Builder().addInterceptor(hub).build())

    @Test
    fun sendsTheSignInAndAsksInBatches() = runBlocking {
        val hub = FakeHub({ r ->
            val keys = r.url.queryParameterValues("key")
            """{"from":0,"to":3600,"step":300,"series":[${keys.joinToString(",") { """{"key":"$it","kind":"check"}""" }}]}"""
        })
        val keys = (1..45).map { "eff|s$it" }
        val a = api(hub).series(keys, 0, 3600, 300)
        assertEquals(keys, a.series.map { it.key })
        assertEquals(3, hub.seen.size) // 20, 20 and 5
        hub.seen.forEach {
            assertEquals("Bearer tok", it.header("Authorization"))
            assertEquals("proof", it.header("X-Rootiest-Proof"))
            assertEquals("300", it.url.queryParameter("points"))
            assertTrue(it.url.queryParameterValues("key").size <= HistoryApi.MAX_KEYS)
        }
        val signedOut = FakeHub({ resource("history-sources.json") })
        assertEquals(14, api(signedOut, creds = null).sources().size)
        assertNull(signedOut.seen.single().header("Authorization"))
    }

    @Test
    fun aRefusalCarriesTheHubsReason() = runBlocking {
        try {
            api(FakeHub({ "points must be from 1 to 2000\n" }, code = 400)).series(listOf("eff|a"), 0, 10, 5000)
            fail("a 400 should throw")
        } catch (e: java.io.IOException) {
            assertEquals("points must be from 1 to 2000", e.message)
        }
    }
}
