package dev.dickey.herdroid.ssh

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import dev.dickey.herdroid.conn.PlainCipher
import dev.dickey.herdroid.data.MemoryKv
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IdentityTest {
    @Test fun `makes an ed25519 key, stores the private half sealed, and reloads the same key`() = runTest {
        val kv = MemoryKv()
        val id = Identity(kv, PlainCipher)
        val pub = id.publicKey()
        assertTrue(pub, pub.startsWith("ssh-ed25519 ") && pub.endsWith(" herdroid"))
        val priv = id.privateKey()!!
        assertTrue(String(priv).contains("PRIVATE KEY"))
        assertTrue("the private key is stored sealed", kv.get("identity_private")!!.startsWith("enc:"))
        assertEquals(pub, Identity(kv, PlainCipher).publicKey())
        // JSch can load what we saved, and it is the same key
        val loaded = KeyPair.load(JSch(), priv, null)
        assertEquals(KeyPair.ED25519, loaded.keyType)
        assertEquals(pub.split(" ")[1], java.util.Base64.getEncoder().encodeToString(loaded.publicKeyBlob))
    }

    @Test fun `a new key replaces the old one`() = runTest {
        val id = Identity(MemoryKv(), PlainCipher)
        val a = id.publicKey()
        assertNotEquals(a, id.regenerate())
        assertEquals(id.publicKey(), id.publicKey())
    }

    @Test fun `the authorize command appends the key and fixes permissions`() {
        val c = Identity.authorizeCommand("ssh-ed25519 AAAA herdroid")
        assertTrue(c.contains(">> ~/.ssh/authorized_keys") && c.contains("chmod 600") && c.contains("'ssh-ed25519 AAAA herdroid'"))
    }
}
