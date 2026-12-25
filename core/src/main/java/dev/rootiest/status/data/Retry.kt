package dev.rootiest.status.data

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

// Runs [call] until it works, for a fetch that nothing would repeat soon: a push says something just happened, and a phone it has woken often has no
// working network for the first seconds. It waits a little longer after each failure and throws the last one. No try starts later than [within] after the
// first, so failures that take long themselves (timeouts) mean fewer tries, except that there is always a second.
suspend fun <T> persistently(
    within: Duration = 20.seconds,
    waits: List<Duration> = listOf(1.seconds, 3.seconds, 6.seconds, 8.seconds),
    clock: TimeSource = TimeSource.Monotonic,
    pause: suspend (Duration) -> Unit = { delay(it) },
    call: suspend () -> T,
): T {
    val started = clock.markNow()
    waits.forEachIndexed { i, wait ->
        try {
            return call()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (i > 0 && started.elapsedNow() + wait > within) throw e
        }
        pause(wait)
    }
    return call()
}
