package dev.rootiest.status.data

import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RetryTest {
    private val clock = TestTimeSource()
    private val began = clock.markNow()
    private val tries = mutableListOf<Duration>() // when each one started

    // Fails the first [failures] times, each try taking [each]; waiting only moves the test's clock.
    private fun run(failures: Int, each: Duration = Duration.ZERO, error: () -> Exception = { IOException("no network") }): String = runBlocking {
        persistently(clock = clock, pause = { clock += it }) {
            tries += began.elapsedNow()
            clock += each
            if (tries.size <= failures) throw error()
            "fetched"
        }
    }

    @Test fun oneThatWorksIsNotRepeated() {
        assertEquals("fetched", run(failures = 0))
        assertEquals(1, tries.size)
    }

    @Test fun aFailedOneIsTriedAgainUntilItWorks() {
        assertEquals("fetched", run(failures = 3))
        assertEquals(listOf(0, 1, 4, 10).map { it.seconds }, tries)
    }

    @Test fun itGivesUpWithinTwentySecondsWithTheLastFailure() {
        assertThrows(IOException::class.java) { run(failures = 99) }
        assertEquals(listOf(0, 1, 4, 10, 18).map { it.seconds }, tries)
    }

    @Test fun slowFailuresMeanFewerTriesButNeverOnlyOne() {
        assertThrows(IOException::class.java) { run(failures = 99, each = 9.seconds) }
        assertEquals(listOf(0, 10).map { it.seconds }, tries)
        tries.clear()
        assertThrows(IOException::class.java) { run(failures = 99, each = 40.seconds) }
        assertEquals(2, tries.size)
    }

    @Test fun beingCancelledIsNotAFailureToRepeat() {
        assertThrows(CancellationException::class.java) { run(failures = 99, error = { CancellationException("stopped") }) }
        assertEquals(1, tries.size)
    }
}
