package dev.dickey.herdroid.ssh

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import dev.dickey.herdroid.data.KeyValueStore
import dev.dickey.herdroid.data.SecretCipher
import java.io.ByteArrayOutputStream

/** The phone's one SSH identity: an Ed25519 key made on first use. The private half is stored sealed by the Keystore cipher. */
class Identity(private val kv: KeyValueStore, private val cipher: SecretCipher) {
    /** The public key as an authorized_keys line, creating the key pair first if there is none. */
    suspend fun publicKey(): String {
        kv.get(PUB)?.let { return it }
        return generate().second
    }

    /** The private key bytes for signing in, or null when it cannot be read (restored from a backup, Keystore reset). */
    suspend fun privateKey(): ByteArray? {
        val sealed = kv.get(PRIV) ?: return generate().first.toByteArray()
        return cipher.decrypt(sealed)?.toByteArray(Charsets.UTF_8)
    }

    /** A new key pair replaces the old one; every machine then needs the new public key. */
    suspend fun regenerate(): String = generate().second

    private suspend fun generate(): Pair<String, String> {
        JschTransport.configureOnce()
        val kp = KeyPair.genKeyPair(JSch(), KeyPair.ED25519)
        val priv = ByteArrayOutputStream().also { kp.writeOpenSSHv1PrivateKey(it, null) }.toString(Charsets.UTF_8)
        val pub = ByteArrayOutputStream().also { kp.writePublicKey(it, COMMENT) }.toString(Charsets.UTF_8).trim()
        kp.dispose()
        kv.put(PRIV, cipher.encrypt(priv))
        kv.put(PUB, pub)
        return priv to pub
    }

    companion object {
        const val COMMENT = "herdroid"
        private const val PRIV = "identity_private"
        private const val PUB = "identity_public"

        /** The one line the user pastes on the host. */
        fun authorizeCommand(publicKey: String): String =
            "mkdir -p ~/.ssh && echo '$publicKey' >> ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys"
    }
}
