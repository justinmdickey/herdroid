package dev.dickey.herdroid.ssh

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import dev.dickey.herdroid.data.KeyValueStore
import dev.dickey.herdroid.data.SecretCipher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream

/** The phone's one SSH identity: an Ed25519 key made on first use. The private half is stored sealed by the Keystore cipher. */
class Identity(private val kv: KeyValueStore, private val cipher: SecretCipher) {
    private val lock = Mutex()

    /** The public key as an authorized_keys line, creating the key pair first if there is none. */
    suspend fun publicKey(): String = lock.withLock { read()?.first ?: generate().second }

    /** The private key bytes for signing in, or null when it cannot be read (restored from a backup, Keystore reset). */
    suspend fun privateKey(): ByteArray? = lock.withLock {
        if (kv.get(RECORD) == null) generate().first.toByteArray() else read()?.second?.let { cipher.decrypt(it) }?.toByteArray(Charsets.UTF_8)
    }

    /** A new key pair replaces the old one; every machine then needs the new public key. */
    suspend fun regenerate(): String = lock.withLock { generate().second }

    /** The record is "<public key>\n<sealed private key>" in one entry, so the two halves can never come from different pairs. */
    private suspend fun read(): Pair<String, String>? {
        val r = kv.get(RECORD) ?: return null
        val i = r.indexOf('\n')
        return if (i <= 0) null else r.substring(0, i) to r.substring(i + 1)
    }

    private suspend fun generate(): Pair<String, String> {
        JschTransport.configureOnce()
        val kp = KeyPair.genKeyPair(JSch(), KeyPair.ED25519)
        val priv = ByteArrayOutputStream().also { kp.writeOpenSSHv1PrivateKey(it, null) }.toString(Charsets.UTF_8)
        val pub = ByteArrayOutputStream().also { kp.writePublicKey(it, COMMENT) }.toString(Charsets.UTF_8).trim()
        kp.dispose()
        kv.put(RECORD, pub + "\n" + cipher.encrypt(priv))
        return priv to pub
    }

    companion object {
        const val COMMENT = "herdroid"
        private const val RECORD = "identity"

        /** The one line the user pastes on the host. */
        fun authorizeCommand(publicKey: String): String =
            "mkdir -p ~/.ssh && echo '$publicKey' >> ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys"
    }
}
