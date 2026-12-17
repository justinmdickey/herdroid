package dev.dickey.herdroid.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.conn.MachineStatus
import dev.dickey.herdroid.testing.closeStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class HelperFoldsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val a = AgentRef("m1", "t1")
    private val b = AgentRef("m1", "t2")
    private fun live(r: AgentRef, on: Boolean = true) = Agent(r.machineId, r.agentId, r.agentId, live = on)

    @Test fun `every parent is open until the user folds it, and a fold survives a new instance`() = runTest {
        val file = File(tmp.root, "s.preferences_pb")
        val s1 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val one = Settings(DataStoreKv(PreferenceDataStoreFactory.create(scope = s1) { file }))
        assertEquals(emptySet<String>(), one.foldedHelpers.first())
        one.toggleHelperFold(a.encode()); one.toggleHelperFold(b.encode()); one.toggleHelperFold(b.encode())
        s1.closeStore()
        val s2 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val two = Settings(DataStoreKv(PreferenceDataStoreFactory.create(scope = s2) { file }))
        assertEquals(setOf(a.encode()), two.foldedHelpers.first())
        two.toggleHelperFold(a.encode())
        assertEquals(emptySet<String>(), two.foldedHelpers.first())
        s2.cancel()
    }

    @Test fun `a state change on the agents does not unfold, a machine that is away forgets nothing, one that says gone does`() = runTest {
        val s = Settings(MemoryKv())
        s.toggleHelperFold(a.encode()); s.toggleHelperFold(b.encode())
        val machines = MutableStateFlow(setOf("m1")); val status = MutableStateFlow(emptyMap<String, MachineStatus>())
        backgroundScope.launch { s.tidyHelperFolds(machines, status) }; runCurrent()
        assertEquals("no status yet", setOf(a.encode(), b.encode()), s.foldedHelpers.first())
        status.value = mapOf("m1" to MachineStatus(synced = false)); runCurrent()
        assertEquals("reconnecting", 2, s.foldedHelpers.first().size)
        status.value = mapOf("m1" to MachineStatus(synced = true, agents = listOf(live(a), live(b)))); runCurrent()
        assertEquals("both there", 2, s.foldedHelpers.first().size)
        status.value = mapOf("m1" to MachineStatus(synced = true, agents = listOf(live(a).copy(state = dev.dickey.herdroid.backend.AgentState.Blocked), live(b)))); runCurrent()
        assertEquals("a state change", 2, s.foldedHelpers.first().size)
        status.value = mapOf("m1" to MachineStatus(synced = true, agents = listOf(live(a), live(b, on = false)))); runCurrent()
        assertEquals("b finished: its address may be used again by a new agent, which starts open", setOf(a.encode()), s.foldedHelpers.first())
        machines.value = emptySet(); runCurrent()
        assertTrue("machine removed", s.foldedHelpers.first().isEmpty())
    }
}
