package dev.dickey.herdroid.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.conn.PlainCipher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class StoresTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun kv(file: File, scope: CoroutineScope) = DataStoreKv(PreferenceDataStoreFactory.create(scope = scope) { file })

    @Test fun `a draft survives the process dying and the app starting again`() = runTest {
        val file = File(tmp.root, "d.preferences_pb")
        val ref = AgentRef("m1", "t7")
        val first = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        DraftStore(kv(file, first)).save(ref, "half a reply")
        first.cancel() // "process death": the store and its scope are gone, only the file is left
        val second = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val back = DraftStore(kv(file, second))
        assertEquals("half a reply", back.load(ref))
        assertEquals("", back.load(AgentRef("m1", "t8"))) // drafts are per agent
        back.clear(ref)
        assertEquals("", back.load(ref))
        second.cancel()
    }

    @Test fun `a blank draft is removed, not stored`() = runTest {
        val kv = MemoryKv(); val d = DraftStore(kv); val ref = AgentRef("m", "t")
        d.save(ref, "x"); d.save(ref, "   ")
        assertNull(kv.get("draft:m|t"))
    }

    @Test fun `machines round trip and the password is sealed`() = runTest {
        val kv = MemoryKv(); val s = MachineStore(kv, PlainCipher)
        val m = s.save(Machine("a", "Box", "host.example", 2222, "me", AuthMode.Password), password = "hunter2")
        assertEquals("enc:hunter2", m.sealedPassword)
        assertTrue(kv.get(MachineStore.KEY)!!.contains("enc:hunter2")); assertTrue(!kv.get(MachineStore.KEY)!!.contains("\"hunter2\""))
        val back = s.list().single()
        assertEquals("me@host.example:2222", back.target); assertEquals("hunter2", s.password(back)); assertEquals(BackendKind.Core, back.backend)
        // saving without a password keeps the sealed one; "" removes it
        s.save(back.copy(name = "Renamed")); assertEquals("hunter2", s.password(s.get("a")!!))
        s.save(s.get("a")!!, password = ""); assertNull(s.get("a")!!.sealedPassword)
    }

    @Test fun `trusting a host stores its key`() = runTest {
        val s = MachineStore(MemoryKv(), PlainCipher)
        s.save(Machine("a", "Box", "h", username = "u"))
        s.trust("a", "ssh-ed25519 AAAA")
        assertEquals("ssh-ed25519 AAAA", s.get("a")!!.hostKey)
    }

    @Test fun `host input parsing`() {
        assertEquals("h" to 22, MachineInput.parseHost("h"))
        assertEquals("h.example" to 2222, MachineInput.parseHost(" h.example:2222 "))
        assertEquals("::1" to 22, MachineInput.parseHost("::1"))
        assertEquals("::1" to 2200, MachineInput.parseHost("[::1]:2200"))
        assertNull(MachineInput.parseHost("")); assertNull(MachineInput.parseHost("a b")); assertNull(MachineInput.parseHost("u@h")); assertNull(MachineInput.parseHost("h:x")); assertNull(MachineInput.parseHost("h:70000"))
    }
}
