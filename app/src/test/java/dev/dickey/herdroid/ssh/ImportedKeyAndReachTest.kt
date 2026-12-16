package dev.dickey.herdroid.ssh

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import dev.dickey.herdroid.data.JumpSpec
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.ServerSocket

class ImportedKeyAndReachTest {
    private fun privateKey(type: Int, passphrase: String? = null): Pair<String, String> {
        JschTransport.configureOnce()
        val kp = KeyPair.genKeyPair(JSch(), type, if (type == KeyPair.RSA) 2048 else 0)
        val priv = ByteArrayOutputStream().also {
            if (type == KeyPair.ED25519) kp.writeOpenSSHv1PrivateKey(it, passphrase?.toByteArray()) else { kp.writePrivateKey(it, passphrase?.toByteArray()) }
        }.toString(Charsets.UTF_8)
        val pub = ByteArrayOutputStream().also { kp.writePublicKey(it, "imported") }.toString(Charsets.UTF_8).trim()
        return priv to pub
    }

    @Test fun `a pasted Ed25519 key gives its public line`() {
        val (priv, pub) = privateKey(KeyPair.ED25519)
        val r = ImportedKey.parse(priv) as ImportedKey.Ok
        assertEquals(pub, r.publicKey); assertEquals("Ed25519", r.type)
    }

    @Test fun `a pasted RSA key is accepted too`() {
        val (priv, _) = privateKey(KeyPair.RSA)
        assertEquals("RSA", (ImportedKey.parse(priv) as ImportedKey.Ok).type)
    }

    @Test fun `a passphrase-protected key is named as such, not rejected as garbage`() {
        val (priv, _) = privateKey(KeyPair.RSA, passphrase = "secret")
        assertEquals(ImportedKey.Encrypted, ImportedKey.parse(priv))
    }

    @Test fun `text that is not a private key is refused`() {
        assertEquals(ImportedKey.NotAKey, ImportedKey.parse("ssh-ed25519 AAAA public only"))
        assertEquals(ImportedKey.NotAKey, ImportedKey.parse(""))
        assertEquals(ImportedKey.NotAKey, ImportedKey.parse("-----BEGIN OPENSSH " + "PRIVATE KEY-----\nnot base64 !!\n-----END OPENSSH PRIVATE KEY-----"))
    }

    @Test fun `a listening port is reachable and a closed one says nothing listens`() = runTest {
        val open = ServerSocket(0)
        val port = open.localPort
        assertEquals(Reach.Reachable, Reachability.check("127.0.0.1", port))
        open.close()
        val r = Reachability.check("127.0.0.1", port) as Reach.Unreachable
        assertTrue(r.why, r.why.contains("listening"))
    }

    @Test fun `jump host text parses with a default user and port`() {
        assertEquals(JumpSpec("me", "gate.example", 22), JumpSpec.parse("gate.example", "me"))
        assertEquals(JumpSpec("ops", "gate.example", 2200), JumpSpec.parse("ops@gate.example:2200", "me"))
        assertEquals("ops@gate.example:2200", JumpSpec.parse("ssh://ops@gate.example:2200/", "me")!!.text())
        assertNull(JumpSpec.parse("", "me")); assertNull(JumpSpec.parse("a b", "me")); assertNull(JumpSpec.parse("gate:notaport", "me"))
        assertNull(JumpSpec.parse("gate.example", ""))
    }
}
