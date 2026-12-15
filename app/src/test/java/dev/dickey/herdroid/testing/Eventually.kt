package dev.dickey.herdroid.testing

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

/** Polls [cond] until true or fails after [ms]. For tests with real threads and real dispatchers. */
suspend fun eventually(ms: Long = 3_000, what: String = "condition", cond: () -> Boolean) {
    try { withTimeout(ms) { while (!cond()) delay(5) } } catch (e: kotlinx.coroutines.TimeoutCancellationException) { throw AssertionError("timed out waiting for $what") }
}
