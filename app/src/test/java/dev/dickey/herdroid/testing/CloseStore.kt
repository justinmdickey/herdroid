package dev.dickey.herdroid.testing

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job

/**
 * Cancels the scope of a DataStore and waits until the store has let go of its file, so a new store can open it.
 * DataStore does that in its own completion handler. Handlers run in the order they were added and ours is added last, so when
 * it runs, the store's has too. `cancel()` alone, or `join()`, can return before that.
 */
suspend fun CoroutineScope.closeStore() {
    val closed = CompletableDeferred<Unit>()
    coroutineContext.job.invokeOnCompletion { closed.complete(Unit) }
    cancel()
    closed.await()
}
