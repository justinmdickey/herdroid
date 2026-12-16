package dev.dickey.herdroid.backend

import dev.dickey.herdroid.data.Machine

/**
 * Makes the backend for one connection attempt. This is the seam for the Herdr TUI backend: add a branch for
 * [BackendKind.Tui] that opens its own transport (direct-streamlocal to the socket, or an exec fallback) and returns a
 * [HerdrBackend]. Nothing above this interface knows which kind it got.
 */
fun interface BackendFactory {
    suspend fun create(machine: Machine): HerdrBackend

    /** Asks the machine which Herdr servers answer (for "change server"); null where that cannot be asked. Throws when the machine cannot be reached. */
    suspend fun scanServers(machine: Machine): dev.dickey.herdroid.conn.ServerScan? = null
}
