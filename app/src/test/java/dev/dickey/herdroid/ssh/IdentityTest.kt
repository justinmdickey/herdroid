package dev.dickey.herdroid.ssh

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import dev.dickey.herdroid.conn.PlainCipher
import dev.dickey.herdroid.data.MemoryKv
import kotlinx.coroutines.async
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
        assertTrue("the private key is stored sealed", kv.get("identity")!!.substringAfter("\n").startsWith("enc:"))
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

    @Test fun `concurrent first use makes one key pair, not two that do not match`() = kotlinx.coroutines.runBlocking {
        val sc = this
        repeat(5) {
            val id = Identity(MemoryKv(), PlainCipher)
            val got = (1..6).map { n -> sc.async(kotlinx.coroutines.Dispatchers.Default) { if (n % 2 == 0) id.publicKey() to null else null to id.privateKey() } }
                .map { it.await() }
            val pubs = got.mapNotNull { it.first }.toSet()
            assertEquals("one public key", 1, pubs.size)
            val privs = got.mapNotNull { it.second }.map { String(it) }.toSet()
            assertEquals("one private key", 1, privs.size)
            val loaded = KeyPair.load(JSch(), privs.single().toByteArray(), null)
            assertEquals(pubs.single().split(" ")[1], java.util.Base64.getEncoder().encodeToString(loaded.publicKeyBlob))
        }
    }

    @Test fun `ssh target never prints its secrets`() {
        val t = SshTarget("h", 22, "u", privateKey = "KEYBYTES".toByteArray(), password = "hunter2")
        assertTrue(!t.toString().contains("hunter2") && !t.toString().contains("KEYBYTES"))
    }

    @Test fun `a pinned host key becomes a JSch HostKey of the same type, bad text gives none`() {
        JschTransport.configureOnce()
        val kp = KeyPair.genKeyPair(JSch(), KeyPair.ED25519)
        val line = "ssh-ed25519 " + java.util.Base64.getEncoder().encodeToString(kp.publicKeyBlob)
        assertEquals("ssh-ed25519", pinnedKey(line, "h")!!.type)
        assertEquals(null, pinnedKey(null, "h")); assertEquals(null, pinnedKey("junk", "h")); assertEquals(null, pinnedKey("ssh-rsa " + line.substringAfter(' '), "h"))
    }

    @Test fun `jsch error text becomes a short status`() {
        assertEquals("Connection lost", friendlyLinkMessage("Session.connect: java.net.SocketException: Connection reset"))
        assertEquals("Connection refused", friendlyLinkMessage("java.net.ConnectException: Connection refused"))
        assertEquals("Timed out", friendlyLinkMessage("connect timed out"))
        assertEquals("SSH failed", friendlyLinkMessage(null))
        assertEquals("weird thing", friendlyLinkMessage("X: weird thing"))
    }
}
