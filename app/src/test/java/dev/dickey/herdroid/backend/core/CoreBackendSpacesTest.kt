package dev.dickey.herdroid.backend.core

import dev.dickey.herdroid.backend.SpaceTarget
import dev.dickey.herdroid.backend.StartSpec
import dev.dickey.herdroid.backend.StartWhat
import dev.dickey.herdroid.testing.FakeCoreServer
import dev.dickey.herdroid.testing.Fixtures
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CoreBackendSpacesTest {
    private class Rig(val scope: TestScope) {
        val server = FakeCoreServer(scope.backgroundScope)
        val backend = CoreBackend("m1", server.opener, CoreTiming(startGraceMs = 0))
        val result = scope.backgroundScope.async { runCatching { backend.run() }.exceptionOrNull() }
        fun start() { scope.runCurrent() }
    }

    private fun j(s: String): JsonElement = Json.parseToJsonElement(s)
    private val existing = """{"keep":"me","spaces":[{"id":"sp1","name":"work","folder":"/w","color":"teal","tabs":[{"id":"tb1","name":"","root":{"id":"r","type":"row","children":[{"id":"p1","type":"block","content":{"terminal":"t1"}}]}}]}]}"""

    private fun spaces(doc: JsonElement?) = doc!!.jsonObject["spaces"]!!.jsonArray.map { it.jsonObject }
    private fun run(r: Rig, spec: StartSpec): String { val d = r.scope.async { r.backend.startAgent(spec) }; r.scope.runCurrent(); return d.getCompleted() }

    @Test fun `the layout is read at connect and again on a doc event`() = runTest {
        val r = Rig(this); r.server.doc = j(existing); r.server.docVersion = 4; r.server.add(Fixtures.working("t1")); r.start()
        assertEquals(listOf("sp1"), r.backend.layout.value!!.spaces.map { it.id }); assertEquals(4, r.backend.layout.value!!.version)
        assertEquals(listOf("t1"), r.backend.layout.value!!.spaces[0].terminals)
        r.server.doc = j("""{"spaces":[]}"""); r.server.docVersion = 5
        r.server.event("doc", null, buildJsonObject { put("name", "herdr-app"); put("version", 5) })
        advanceTimeBy(1_000); runCurrent()
        assertTrue(r.backend.layout.value!!.spaces.isEmpty())
    }

    @Test fun `a core that cannot serve documents leaves the layout unknown and the agents working`() = runTest {
        val r = Rig(this); r.server.docError = "needs_update"; r.server.add(Fixtures.working("t1")); r.start()
        assertNull(r.backend.layout.value)
        assertEquals(1, r.backend.agents.value.size)
    }

    @Test fun `starting in a new space labels the terminal, keeps it and writes the document`() = runTest {
        val r = Rig(this); r.server.doc = j(existing); r.server.docVersion = 2; r.start()
        val addr = run(r, StartSpec(StartWhat.Shell, cwd = "/home/me/mobile", space = SpaceTarget(null, "mobile")))
        val call = r.server.calls.last { it.first == "terminal.run" }.second
        val labels = call["labels"]!!.jsonObject
        val sid = labels["herdr.space"]!!.jsonPrimitive.content; val tid = labels["herdr.tab"]!!.jsonPrimitive.content
        assertTrue(Regex("sp[0-9a-f]{32}").matches(sid)); assertTrue(Regex("tb[0-9a-f]{32}").matches(tid))
        assertTrue(call["keep"]!!.jsonPrimitive.boolean)
        val doc = r.server.doc!!
        assertEquals(1, r.server.docWrites); assertEquals("me", doc.jsonObject["keep"]!!.jsonPrimitive.content)
        val s = spaces(doc)
        assertEquals(listOf("sp1", sid), s.map { it["id"]!!.jsonPrimitive.content })
        assertEquals("mobile", s[1]["name"]!!.jsonPrimitive.content); assertEquals("/home/me/mobile", s[1]["folder"]!!.jsonPrimitive.content)
        assertEquals(listOf(addr), SpacesDoc.parse(doc).spaces[1].terminals)
        assertEquals(tid, s[1]["tabs"]!!.jsonArray[0].jsonObject["id"]!!.jsonPrimitive.content)
        // what was there is untouched, unknown fields included
        assertEquals(j(existing).jsonObject["spaces"]!!.jsonArray[0], s[0]); assertEquals("me", doc.jsonObject["keep"]!!.jsonPrimitive.content)
        assertEquals(sid, r.backend.layout.value!!.spaces[1].id)
    }

    @Test fun `starting in an existing space adds a tab to it and a plain start writes nothing`() = runTest {
        val r = Rig(this); r.server.doc = j(existing); r.server.docVersion = 2; r.start()
        val addr = run(r, StartSpec(StartWhat.Shell, cwd = "/w", space = SpaceTarget("sp1")))
        assertEquals("sp1", r.server.calls.last { it.first == "terminal.run" }.second["labels"]!!.jsonObject["herdr.space"]!!.jsonPrimitive.content)
        val tabs = SpacesDoc.parse(r.server.doc).spaces.single().tabs
        assertEquals(2, tabs.size); assertEquals(listOf(addr), tabs[1].terminals); assertEquals("work", SpacesDoc.parse(r.server.doc).spaces[0].name)
        val writes = r.server.docWrites
        run(r, StartSpec(StartWhat.Shell, cwd = "/w"))
        assertEquals(writes, r.server.docWrites)
        assertNull(r.server.calls.last { it.first == "terminal.run" }.second["keep"])
        assertNull(r.server.calls.last { it.first == "terminal.run" }.second["labels"]!!.jsonObject["herdr.space"])
    }

    @Test fun `a write that meets another client's write reads again and keeps both`() = runTest {
        val r = Rig(this); r.server.doc = j(existing); r.server.docVersion = 2; r.start()
        r.server.concurrentDoc = j("""{"keep":"me","spaces":[{"id":"spOther","name":"theirs","folder":"/t","tabs":[]}]}""")
        val addr = run(r, StartSpec(StartWhat.Shell, cwd = "/m", space = SpaceTarget(null, "mine")))
        val ids = spaces(r.server.doc).map { it["id"]!!.jsonPrimitive.content }
        assertEquals(2, ids.size); assertEquals("spOther", ids[0])
        assertEquals(listOf(addr), SpacesDoc.parse(r.server.doc).spaces[1].terminals)
        assertEquals(1, r.server.docWrites) // the refused one was not counted: one write landed
        assertEquals(2, r.server.calls.count { it.first == "doc.set" })
    }

    @Test fun `a layout in a shape it does not know is never overwritten, and the session still starts`() = runTest {
        val r = Rig(this); r.server.doc = j("""["not","ours"]"""); r.server.docVersion = 9; r.start()
        val addr = run(r, StartSpec(StartWhat.Shell, cwd = "/m", space = SpaceTarget(null, "mine")))
        assertTrue(addr.startsWith("t")); assertEquals(0, r.server.docWrites); assertEquals(j("""["not","ours"]"""), r.server.doc)
        // the terminal is still placed by its labels
        assertTrue(r.server.calls.last { it.first == "terminal.run" }.second["labels"]!!.jsonObject.containsKey("herdr.space"))
    }

    @Test fun `moving an agent edits the document first and then relabels it`() = runTest {
        val r = Rig(this)
        r.server.doc = j("""{"spaces":[{"id":"a","name":"A","folder":"/a","tabs":[{"id":"ta","name":"","root":{"id":"ra","type":"row","children":[{"id":"p1","type":"block","content":{"terminal":"t1"}}]}},{"id":"ta2","name":"","root":{"id":"ra2","type":"row","children":[{"id":"p2","type":"block","content":{"terminal":"t2"}}]}}]},{"id":"b","name":"B","folder":"/b","tabs":[{"id":"tb","name":"","root":{"id":"rb","type":"row","children":[{"id":"p3","type":"block","content":{"terminal":"t3"}}]}}]}]}""")
        r.server.docVersion = 1
        listOf("t1", "t2", "t3").forEach { r.server.add(Fixtures.working(it)) }
        r.start()
        val d = async { r.backend.moveToSpace("t1", emptyList(), "b") }; runCurrent(); d.getCompleted()
        val l = SpacesDoc.parse(r.server.doc)
        assertEquals(listOf("t2"), l.spaces[0].terminals); assertEquals(listOf("t3", "t1"), l.spaces[1].terminals)
        val newTab = l.spaces[1].tabs[1].id
        val labels = r.server.terminals["t1"]!!["labels"]!!.jsonObject
        assertEquals("b", labels["herdr.space"]!!.jsonPrimitive.content); assertEquals(newTab, labels["herdr.tab"]!!.jsonPrimitive.content)
        val order = r.server.calls.map { it.first }.filter { it == "doc.set" || it == "terminal.label" }
        assertEquals(listOf("doc.set", "terminal.label"), order)
        // a space that is gone is refused and nothing is written
        val writes = r.server.docWrites
        val failed = async { runCatching { r.backend.moveToSpace("t2", emptyList(), "gone") }.exceptionOrNull() }; runCurrent()
        assertTrue(failed.getCompleted() is DocRefused); assertEquals(writes, r.server.docWrites)
    }
}
