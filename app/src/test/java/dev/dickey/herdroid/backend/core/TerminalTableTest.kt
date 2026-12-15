package dev.dickey.herdroid.backend.core

import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.testing.Fixtures
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalTableTest {
    private fun snapshot(seq: Long, vararg t: JsonObject) =
        CoreJson.decodeFromJsonElement(SnapshotDto.serializer(), buildJsonObject { put("seq", seq); put("terminals", JsonArray(t.toList())) })

    private fun ev(seq: Long, type: String, terminal: String?, data: JsonObject) = buildJsonObject {
        put("seq", seq); put("type", type); terminal?.let { put("terminal", it) }; put("data", data)
    }

    private fun table(seq: Long = 10, vararg t: JsonObject) = TerminalTable().also { it.reset(snapshot(seq, *t)) }

    @Test fun `maps a blocked permission terminal to an agent`() {
        val a = table(10, Fixtures.blocked()).agents("m1").single()
        assertEquals(AgentState.Blocked, a.state); assertEquals(BlockedKind.Permission, a.kind)
        assertEquals("Run rm -rf build/", a.message); assertEquals("Migrate billing", a.task); assertEquals("claude-code", a.app)
    }

    @Test fun `a terminal that never reported has no status and is named by its program`() {
        val a = table(10, Fixtures.plainShell()).agents("m1").single()
        assertEquals(AgentState.None, a.state); assertEquals("zsh", a.name)
    }

    @Test fun `a blocked child record counts when the root is silent`() {
        val t = CoreJson.decodeFromString(TerminalDto.serializer(), """{"address":"t1","reported":true,"records":{"trust":{"state":"blocked","kind":"question","msg":"Trust this folder?"}}}""")
        val a = TerminalTable.toAgent("m", t)
        assertEquals(AgentState.Blocked, a.state); assertEquals(BlockedKind.Question, a.kind)
    }

    @Test fun `created adds, removed drops`() {
        val t = table(10)
        assertTrue(t.apply(ev(11, "created", "t1", Fixtures.working())))
        assertEquals(1, t.terminals.size)
        assertTrue(t.apply(ev(12, "removed", "t1", JsonObject(emptyMap()))))
        assertEquals(0, t.terminals.size)
    }

    @Test fun `a status event replaces status and the timestamp`() {
        val t = table(10, Fixtures.working("t1"))
        t.apply(ev(11, "status", "t1", Fixtures.statusData("blocked", "auth", "Sign in", ms = 9_000)))
        val a = t.agents("m").single()
        assertEquals(AgentState.Blocked, a.state); assertEquals(BlockedKind.Auth, a.kind); assertEquals(9_000L, a.sinceMs)
    }

    @Test fun `a status event with null status clears it`() {
        val t = table(10, Fixtures.working("t1"))
        t.apply(ev(11, "status", "t1", CoreJson.parseToJsonElement("""{"status":null,"records":{},"reported":true,"status_ms":null}""") as JsonObject))
        assertNull(t.terminals.single().status)
        assertEquals(AgentState.Idle, t.agents("m").single().state) // it reported once, so idle rather than "no status"
    }

    @Test fun `turn title finished and foreground events`() {
        val t = table(10, Fixtures.working("t1"))
        t.apply(ev(11, "turn", "t1", buildJsonObject { put("turn", 3); put("state", "done") }))
        t.apply(ev(12, "title", "t1", buildJsonObject { put("title", "new title") }))
        assertEquals(3L, t.terminals.single().turn); assertEquals("new title", t.terminals.single().title)
        t.apply(ev(13, "finished", "t1", buildJsonObject { put("reason", "exited") }))
        assertFalse(t.agents("m").single().live)
    }

    @Test fun `events at or below the snapshot seq are dropped`() {
        val t = table(10, Fixtures.working("t1"))
        assertFalse(t.apply(ev(10, "removed", "t1", JsonObject(emptyMap()))))
        assertFalse(t.apply(ev(7, "removed", "t1", JsonObject(emptyMap()))))
        assertEquals(1, t.terminals.size)
        assertTrue(t.apply(ev(11, "removed", "t1", JsonObject(emptyMap()))))
    }

    @Test fun `an unknown event type is accepted and ignored`() {
        val t = table(10, Fixtures.working("t1"))
        assertTrue(t.apply(ev(11, "something_new", "t1", JsonObject(emptyMap()))))
        assertEquals(11L, t.seq); assertEquals(1, t.terminals.size)
    }
}

class TerminalTableResilienceTest {
    private fun table() = TerminalTable().also { it.reset(SnapshotDto(10, listOf(CoreJson.decodeFromJsonElement(TerminalDto.serializer(), Fixtures.working("t1"))))) }
    private fun p(s: String) = CoreJson.parseToJsonElement(s) as JsonObject

    @Test fun `an event it cannot decode does not throw and asks for a resync`() {
        val t = table()
        val applied = t.apply(p("""{"seq":11,"type":"status","terminal":"t1","data":{"status":{"state":{"x":1}}}}"""))
        assertFalse(applied); assertTrue(t.needsResync)
        assertEquals(1, t.terminals.size)
    }

    @Test fun `a skipped seq asks for a resync, consecutive seqs do not`() {
        val t = table()
        t.apply(p("""{"seq":11,"type":"title","terminal":"t1","data":{"title":"a"}}"""))
        assertFalse(t.needsResync)
        t.apply(p("""{"seq":13,"type":"title","terminal":"t1","data":{"title":"b"}}"""))
        assertTrue(t.needsResync)
        t.replaceTerminals(emptyList()); assertFalse(t.needsResync)
    }

    @Test fun `a snapshot skips the one terminal it cannot read`() {
        val snap = decodeSnapshot(p("""{"seq":4,"terminals":[{"address":"t1"},{"address":{"bad":true}},{"address":"t3"}]}"""))
        assertEquals(listOf("t1", "t3"), snap.terminals.map { it.address }); assertEquals(4L, snap.seq)
    }
}
