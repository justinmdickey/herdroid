package dev.dickey.herdroid.ssh

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/** Whether something answers on a TCP port: the dot next to the address while a machine is being added. It says nothing about SSH or credentials. */
sealed interface Reach {
    data object Reachable : Reach
    /** Nothing answered; [why] is a few plain words. */
    data class Unreachable(val why: String) : Reach
}

object Reachability {
    suspend fun check(host: String, port: Int, timeoutMs: Int = 3_000): Reach = withContext(Dispatchers.IO) {
        try {
            Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
            Reach.Reachable
        } catch (e: java.net.UnknownHostException) {
            Reach.Unreachable("No such host")
        } catch (e: java.net.SocketTimeoutException) {
            Reach.Unreachable("No answer")
        } catch (e: java.net.ConnectException) {
            Reach.Unreachable(if (e.message?.contains("refused", true) == true) "Nothing is listening on that port" else "Can't connect")
        } catch (e: Exception) {
            Reach.Unreachable(friendlyLinkMessage(e.message))
        }
    }
}
