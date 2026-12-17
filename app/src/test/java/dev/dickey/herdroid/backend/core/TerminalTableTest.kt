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

    @Test fun `a terminal started by another carries its parent, a top-level one has none`() {
        val child = CoreJson.decodeFromString(TerminalDto.serializer(), """{"address":"t2","reported":true,"parent":"t1"}""")
        assertEquals("t1", TerminalTable.toAgent("m", child).parentId)
        val top = CoreJson.decodeFromString(TerminalDto.serializer(), """{"address":"t1","reported":true}""")
        assertNull(TerminalTable.toAgent("m", top).parentId)
        val blank = CoreJson.decodeFromString(TerminalDto.serializer(), """{"address":"t3","parent":""}""")
        assertNull(TerminalTable.toAgent("m", blank).parentId)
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

    @Test fun `a finished event carries the exit code`() {
        val t = table(10, Fixtures.working("t1"))
        assertNull(t.agents("m").single().exitCode)
        t.apply(ev(11, "finished", "t1", buildJsonObject { put("reason", "exited"); put("exit_code", 3) }))
        assertEquals(3, t.agents("m").single().exitCode)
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

    private fun term(status: String, turn: Long, labels: String = "") = CoreJson.parseToJsonElement(
        """{"address":"t1","name":"a","title":"","cwd":"/w","state":"live","reported":true,"status_ms":1,"turn":$turn,
        "status":{"state":"$status","app":"claude-code"},"records":{},"labels":{$labels}}""",
    ) as JsonObject

    @Test fun `done with a seen label behind the turn is unread`() {
        val a = table(10, term("done", 3, "\"herdr.seen\":\"2\"")).agents("m").single()
        assertEquals(AgentState.Done, a.state); assertEquals(2L, a.seen); assertTrue(a.unread)
    }

    @Test fun `done that was seen on any client shows as idle`() {
        val a = table(10, term("done", 3, "\"herdr.seen\":\"3\"")).agents("m").single()
        assertEquals(AgentState.Idle, a.state); assertFalse(a.unread)
    }

    @Test fun `idle behind the turn is done (the label rule covers idle and done alike)`() {
        val a = table(10, term("idle", 4, "\"herdr.seen\":\"1\"")).agents("m").single()
        assertEquals(AgentState.Done, a.state)
    }

    @Test fun `no seen label keeps what the program said, a missing label is not zero`() {
        assertEquals(AgentState.Idle, table(10, term("idle", 4)).agents("m").single().state)
        val d = table(10, term("done", 4)).agents("m").single()
        assertEquals(AgentState.Done, d.state); assertNull(d.seen); assertTrue(d.unread)
    }

    @Test fun `blocked and working ignore the seen label`() {
        assertEquals(AgentState.Blocked, table(10, term("blocked", 9, "\"herdr.seen\":\"9\"")).agents("m").single().state)
        assertEquals(AgentState.Working, table(10, term("working", 9, "\"herdr.seen\":\"0\"")).agents("m").single().state)
    }

    @Test fun `a terminal that never reported keeps no seen state`() {
        val a = table(10, Fixtures.plainShell()).agents("m").single()
        assertFalse(a.seenSync); assertFalse(a.unread)
    }

    @Test fun `a labels event from the desktop clears the unread mark`() {
        val t = table(10, term("done", 3, "\"herdr.seen\":\"2\""))
        assertTrue(t.agents("m").single().unread)
        t.apply(ev(11, "labels", "t1", CoreJson.parseToJsonElement("""{"labels":{"herdr.seen":"3"}}""") as JsonObject))
        assertFalse(t.agents("m").single().unread)
        assertEquals(AgentState.Idle, t.agents("m").single().state)
    }

    @Test fun `a turn event makes it unread again`() {
        val t = table(10, term("idle", 3, "\"herdr.seen\":\"3\""))
        t.apply(ev(11, "turn", "t1", CoreJson.parseToJsonElement("""{"turn":4,"state":"done"}""") as JsonObject))
        assertEquals(AgentState.Done, t.agents("m").single().state)
    }

    @Test fun `a keep event changes only the kept flag`() {
        val t = table(10, term("working", 1))
        assertFalse(t.agents("m").single().keep); assertTrue(t.agents("m").single().keepSync)
        val before = t.agents("m").single()
        t.apply(ev(11, "keep", "t1", CoreJson.parseToJsonElement("""{"keep":true}""") as JsonObject))
        assertEquals(before.copy(keep = true), t.agents("m").single())
        t.apply(ev(12, "keep", "t1", CoreJson.parseToJsonElement("""{"keep":false}""") as JsonObject))
        assertEquals(before, t.agents("m").single())
    }

    @Test fun `pinned is any non-empty herdr pinned label`() {
        assertTrue(table(10, term("idle", 1, "\"herdr.pinned\":\"1\"")).agents("m").single().pinned)
        assertFalse(table(10, term("idle", 1, "\"herdr.pinned\":\"\"")).agents("m").single().pinned)
        assertFalse(table(10, term("idle", 1)).agents("m").single().pinned)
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

class RemoteTerminalsTest {
    private fun snapshot(seq: Long, vararg t: JsonObject) =
        CoreJson.decodeFromJsonElement(SnapshotDto.serializer(), buildJsonObject { put("seq", seq); put("terminals", JsonArray(t.toList())) })

    private fun ev(seq: Long, type: String, terminal: String?, data: JsonObject) = buildJsonObject {
        put("seq", seq); put("type", type); terminal?.let { put("terminal", it) }; put("data", data)
    }

    private fun table(seq: Long = 10, vararg t: JsonObject) = TerminalTable().also { it.reset(snapshot(seq, *t)) }

    @Test fun `terminals of machines this core added (machine slash id) are not shown as its own`() {
        val t = table(10, Fixtures.working("t1"), Fixtures.working("sandbox/t7", name = "hermes"))
        assertEquals(listOf("t1"), t.terminals.map { it.address })
        // The same stream, live: created, labels with a record, status/title/turn/finished/removed for the remote one.
        assertTrue(t.apply(ev(11, "created", "sandbox/t8", Fixtures.working("sandbox/t8"))))
        assertTrue(t.apply(ev(12, "labels", "sandbox/t8", buildJsonObject { put("labels", JsonObject(emptyMap())); put("record", Fixtures.working("sandbox/t8")) })))
        assertTrue(t.apply(ev(13, "status", "sandbox/t7", Fixtures.statusData("blocked", "auth", "Sign in", ms = 9_000))))
        assertTrue(t.apply(ev(14, "removed", "sandbox/t7", JsonObject(emptyMap()))))
        assertEquals(listOf("t1"), t.terminals.map { it.address })
        assertEquals(1, t.agents("xps").size)
        // A local terminal created on the core still arrives.
        assertTrue(t.apply(ev(15, "created", "t2", Fixtures.working("t2"))))
        assertEquals(listOf("t1", "t2"), t.terminals.map { it.address })
    }

    @Test fun `a resync list and a rename answer drop remote terminals too`() {
        val t = table(10)
        t.replaceTerminals(listOf(Fixtures.working("t1"), Fixtures.working("gpu/t3")).map { CoreJson.decodeFromJsonElement(TerminalDto.serializer(), it) })
        assertEquals(listOf("t1"), t.terminals.map { it.address })
        assertFalse(t.put(Fixtures.working("gpu/t3")).also { assertEquals(1, t.terminals.size) })
    }
}
