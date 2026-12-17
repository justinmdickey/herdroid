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

    /**
     * The core restart's fallback: its command line over a login of its own (the same host key and sign-in checks as every
     * login), for a machine that has no live backend right now. The lines it printed, or null when the machine cannot be reached.
     */
    suspend fun restartShell(machine: Machine): List<String>? = null

    /**
     * Stands for where [machine] is reached and what it signs in with: the same text as long as address, user and key (or password) are the
     * same. Never holds a secret in the clear. May throw like [create] when a saved secret cannot be read.
     */
    suspend fun signInKey(machine: Machine): String =
        with(machine) { listOf(host, port, username, auth, sealedPassword, sealedKey, hostKey, jump, jumpHostKey).joinToString("|") }
}
