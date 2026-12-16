package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.core.Incoming
import dev.dickey.herdroid.backend.core.Wire
import dev.dickey.herdroid.backend.tui.TuiClient
import dev.dickey.herdroid.ssh.CoreCommand
import dev.dickey.herdroid.ssh.SshSession
import dev.dickey.herdroid.ssh.SshTuiLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * What the last step of "Add machine" finds: which Herdr servers answer on the machine and their versions. A null version
 * means that server did not answer. This asks the servers themselves (herdr-core's `hello`, the TUI's `ping`) and does not
 * guess from file names.
 */
data class ServerScan(val coreVersion: String?, val tuiVersion: String?) {
    val hasCore: Boolean get() = coreVersion != null
    val hasTui: Boolean get() = tuiVersion != null
    val none: Boolean get() = !hasCore && !hasTui

    /** The server kinds the user can pick between: "Auto" is always there; each found server; "both" when two are. */
    fun choices(): List<BackendKind> = buildList {
        add(BackendKind.Auto)
        if (hasCore && hasTui) add(BackendKind.Both)
        if (hasCore) add(BackendKind.Core)
        if (hasTui) add(BackendKind.Tui)
    }

    /** What Auto would use on this machine. */
    fun auto(): BackendKind? = when {
        hasCore && hasTui -> BackendKind.Both
        hasCore -> BackendKind.Core
        hasTui -> BackendKind.Tui
        else -> null
    }
}

object ServerScanner {
    suspend fun scan(session: SshSession, link: SshTuiLink = SshTuiLink(session), timeoutMs: Long = 8_000): ServerScan =
        ServerScan(coreVersion(session, timeoutMs), tuiVersion(link, timeoutMs))

    /** herdr-core starts on demand behind `connect`, so its `hello` works whether or not a core was already running. */
    private suspend fun coreVersion(session: SshSession, timeoutMs: Long): String? = coroutineScope {
        val ch = try { session.exec(CoreCommand.command) } catch (e: CancellationException) { throw e } catch (e: Exception) { return@coroutineScope null }
        val dog = launch { delay(timeoutMs); ch.close() }
        try {
            ch.writeLine(Wire.request(1, "hello", buildJsonObject { put("generation", 1) }))
            // The first line that answers our request; a missing binary ends the stream (or throws with its stderr) instead.
            var version: String? = null
            while (true) {
                val line = ch.readLine() ?: break
                val r = Wire.parse(line) as? Incoming.Response ?: continue
                if (r.error == null) version = ((r.result as? JsonObject)?.get("version") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: "unknown"
                break
            }
            version
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } finally {
            dog.cancel(); ch.close()
        }
    }

    private suspend fun tuiVersion(link: SshTuiLink, timeoutMs: Long): String? = try {
        (TuiClient(link, timeoutMs).call("ping")["version"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: "unknown"
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}
