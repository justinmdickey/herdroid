package dev.dickey.herdroid.ui.machines

import androidx.compose.runtime.saveable.Saver
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.data.AuthMode
import dev.dickey.herdroid.data.JumpSpec
import dev.dickey.herdroid.data.MachineInput
import dev.dickey.herdroid.ssh.ImportedKey

/** Everything the three steps of "Add machine" collect. Pure: the rules live here so the JVM tests can pin them. */
data class WizardForm(
    val name: String = "",
    /** Host, or host:port as typed; a typed port moves into [port]. */
    val host: String = "",
    val user: String = "",
    val port: String = "",
    val jump: String = "",
    val auth: AuthMode = AuthMode.Key,
    val password: String = "",
    val rememberPassword: Boolean = false,
    val keyText: String = "",
    val server: BackendKind = BackendKind.Auto,
) {
    /** The host with any "user@" and ":port" taken out, and the port to use. Null when the host is not usable. */
    fun target(): Pair<String, Int>? {
        val (h, typed) = MachineInput.parseHost(host) ?: return null
        val p = port.trim()
        if (p.isEmpty()) return h to typed
        val n = p.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        return h to n
    }

    fun jumpSpec(): JumpSpec? = jump.trim().takeIf { it.isNotEmpty() }?.let { JumpSpec.parse(it, user.trim()) }

    /** A plain-words problem with step 1, or null when it can go on. [hasSavedSecret] = editing a machine that already has the password or key stored. */
    fun connectProblem(hasSavedSecret: Boolean = false): String? = when {
        name.isBlank() -> "Give it a name"
        MachineInput.hostError(host) != null -> MachineInput.hostError(host)
        target() == null -> if (port.isNotBlank()) "Port must be 1 to 65535" else "Enter the host"
        user.isBlank() -> "Enter the user"
        jump.isNotBlank() && jumpSpec() == null -> "The jump host should look like user@host or host:port"
        auth == AuthMode.Password && password.isEmpty() && !hasSavedSecret -> "Enter the password"
        auth == AuthMode.ImportedKey && keyText.isBlank() && !hasSavedSecret -> "Paste the private key"
        auth == AuthMode.ImportedKey && keyText.isNotBlank() && ImportedKey.parse(keyText) is ImportedKey.NotAKey -> "That does not look like a private key"
        auth == AuthMode.ImportedKey && keyText.isNotBlank() && ImportedKey.parse(keyText) is ImportedKey.Encrypted -> "This key is protected by a passphrase, which Herdroid cannot use yet. Remove the passphrase or use the device key."
        else -> null
    }

    companion object {
        /** Survives rotation and process death without ever writing the password or the pasted key down. */
        val Saver: Saver<WizardForm, List<String>> = Saver(
            save = { listOf(it.name, it.host, it.user, it.port, it.jump, it.auth.name, it.rememberPassword.toString(), it.server.name) },
            restore = { WizardForm(it[0], it[1], it[2], it[3], it[4], AuthMode.valueOf(it[5]), rememberPassword = it[6].toBoolean(), server = BackendKind.valueOf(it[7])) },
        )
    }
}

/** The words that go with the three kinds of sign-in. Kept here so tests can pin what the user is told. */
object WizardText {
    const val WINDOWS_ADMIN = "On Windows, if the user is an administrator, add the line to C:\\ProgramData\\ssh\\administrators_authorized_keys instead of the user's own .ssh folder."
    const val DEVICE_KEY = "Add this phone's key to the machine once. Run the command below on the machine (in a terminal there, or over a session you already have)."
    const val IMPORTED_KEY = "Paste a private key that the machine already accepts (the text that starts with -----BEGIN). It is kept in the Keystore on this phone."

    /** The one line to add to ~/.ssh/authorized_keys. */
    fun authorizedLine(publicKey: String): String = publicKey.trim()
}

/** The dot beside the address. */
enum class StepName(val title: String) { Connect("Connect"), Trust("Trust"), Servers("Servers") }
