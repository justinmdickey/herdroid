package dev.dickey.herdroid.ssh

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import java.io.ByteArrayOutputStream

/** A private key pasted by the user: checked before it is saved, so a wrong paste is caught in the form and not at the first sign-in. */
sealed interface ImportedKey {
    /** [publicKey] is the authorized_keys line that belongs to it. */
    data class Ok(val publicKey: String, val type: String, val normalised: String) : ImportedKey
    /** Protected by a passphrase, which Herdroid does not ask for yet. */
    data object Encrypted : ImportedKey
    data object NotAKey : ImportedKey

    companion object {
        private val block = Regex("-----BEGIN ([A-Z0-9 ]+)-----(.*?)-----END \\1-----", RegexOption.DOT_MATCHES_ALL)

        /**
         * Puts a pasted key back into the shape the parser wants. Phone keyboards and chat apps often turn the line breaks into
         * spaces (or drop them), which would make a good key look broken: the body is re-cut into 64-character lines.
         */
        fun normalise(text: String): String? {
            val m = block.find(text.trim()) ?: return null
            val body = m.groupValues[2]
            if (body.contains("Proc-Type") || body.contains("DEK-Info")) return text.trim() + "\n" // legacy encrypted PEM keeps its headers as they are
            val b64 = body.filterNot { it.isWhitespace() }
            if (b64.isEmpty() || !b64.all { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }) return null
            val name = m.groupValues[1]
            return "-----BEGIN $name-----\n" + b64.chunked(64).joinToString("\n") + "\n-----END $name-----\n"
        }

        fun parse(text: String): ImportedKey {
            val t = normalise(text) ?: return NotAKey
            if (t.contains("Proc-Type") && t.contains("ENCRYPTED")) return Encrypted
            JschTransport.configureOnce()
            return try {
                val kp = KeyPair.load(JSch(), t.toByteArray(Charsets.UTF_8), null)
                try {
                    if (kp.isEncrypted) Encrypted else Ok(
                        ByteArrayOutputStream().also { kp.writePublicKey(it, "imported") }.toString(Charsets.UTF_8).trim(),
                        kp.keyType.let { typeName(it) }, t,
                    )
                } finally { kp.dispose() }
            } catch (e: Exception) {
                NotAKey
            }
        }

        private fun typeName(t: Int) = when (t) {
            KeyPair.RSA -> "RSA"; KeyPair.ECDSA -> "ECDSA"; KeyPair.ED25519 -> "Ed25519"; KeyPair.ED448 -> "Ed448"; KeyPair.DSA -> "DSA"; else -> "key"
        }
    }
}
