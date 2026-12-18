package dev.dickey.herdroid.backend.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SpacesDocTest {
    private fun j(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    /** Two spaces: "work" has two tabs (one split in two panes, one with a stack) and fields this app has never heard of. */
    private val doc = """
        {"spaces":[
          {"id":"sp1","name":"work","folder":"/w","color":"teal","pinned":true,"tabs":[
            {"id":"tb1","name":"main","icon":"star","root":{"id":"r1","type":"row","size":0.5,"children":[
              {"id":"p1","type":"block","size":1.50,"content":{"terminal":"t1"},"title":"agent"},
              {"id":"c1","type":"column","children":[{"id":"p2","type":"block","content":{"terminal":"t2"}},{"id":"p3","type":"block","content":{"terminal":"t3"}}]}]}},
            {"id":"tb2","name":"","root":{"id":"s1","type":"stack","active":"p4","children":[{"id":"p4","type":"block","content":{"terminal":"t4"}},{"id":"p5","type":"block","content":{"terminal":"t5"}}]}}]},
          {"id":"sp2","name":"","folder":"/docs","extra":{"a":[1,2,{"b":null}]},"tabs":[{"id":"tb3","name":"","root":{"id":"r3","type":"row","children":[{"id":"p6","type":"block","content":{"terminal":"t6"}}]}}]}
        ],"version2":{"future":1e3}}
    """.trimIndent()

    @Test fun `parses spaces tabs and their terminals in tree order`() {
        val l = SpacesDoc.parse(j(doc), version = 7)
        assertEquals(7, l.version)
        assertEquals(listOf("sp1", "sp2"), l.spaces.map { it.id })
        assertEquals("work", l.spaces[0].name); assertEquals("", l.spaces[1].name)
        assertEquals(listOf("tb1", "tb2"), l.spaces[0].tabs.map { it.id })
        assertEquals(listOf("t1", "t2", "t3"), l.spaces[0].tabs[0].terminals)
        assertEquals(listOf("t4", "t5"), l.spaces[0].tabs[1].terminals)
        assertEquals(listOf("t6"), l.spaces[1].terminals)
    }

    @Test fun `an unreadable document gives no spaces and no error`() {
        assertTrue(SpacesDoc.parse(null).spaces.isEmpty())
        assertTrue(SpacesDoc.parse(JsonNull).spaces.isEmpty())
        assertTrue(SpacesDoc.parse(JsonPrimitive("x")).spaces.isEmpty())
        assertTrue(SpacesDoc.parse(j("""{"spaces":"nope"}""")).spaces.isEmpty())
        assertEquals(listOf("ok"), SpacesDoc.parse(j("""{"spaces":[{"name":"no id"},7,{"id":"ok","tabs":[{"name":"no id"},3]}]}""")).spaces.map { it.id })
    }

    @Test fun `an edit that touches one space leaves every other field exactly as it was`() {
        val before = j(doc)
        val tab = SpacesDoc.newTab("tbN", "", listOf("t9")) { "pN" }
        val after = SpacesDoc.ensureSpace(before, "sp2", "", "/docs", tab)
        // unknown document field, unknown space fields and the untouched space are identical, in meaning and in order
        assertEquals(before["version2"], after["version2"])
        assertEquals(before["spaces"]!!.jsonArray[0], after["spaces"]!!.jsonArray[0])
        val sp2 = after["spaces"]!!.jsonArray[1].jsonObject
        assertEquals(before["spaces"]!!.jsonArray[1].jsonObject["extra"], sp2["extra"])
        assertEquals(listOf("id", "name", "folder", "extra", "tabs"), sp2.keys.toList())
        assertEquals(listOf("tb3", "tbN"), sp2["tabs"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content })
        // numbers keep their value (the encoder may print 1.50 as 1.5, which means the same)
        val size = after["spaces"]!!.jsonArray[0].jsonObject["tabs"]!!.jsonArray[0].jsonObject["root"]!!.jsonObject["children"]!!.jsonArray[0].jsonObject["size"]!!.jsonPrimitive
        assertEquals(1.5, size.content.toDouble(), 0.0)
        assertEquals(1000.0, after["version2"]!!.jsonObject["future"]!!.jsonPrimitive.content.toDouble(), 0.0)
    }

    @Test fun `ensureSpace adds a new space with its first tab and names an unnamed one only`() {
        val tab = SpacesDoc.newTab("tbN", "", listOf("t9")) { "pN" }
        val added = SpacesDoc.ensureSpace(j(doc), "spN", "mobile", "/m", tab)
        assertEquals(listOf("sp1", "sp2", "spN"), SpacesDoc.parse(added).spaces.map { it.id })
        assertEquals("mobile", SpacesDoc.parse(added).spaces[2].name)
        assertEquals(listOf("t9"), SpacesDoc.parse(added).spaces[2].terminals)
        // an existing named space keeps its name; an unnamed one takes it
        assertEquals("work", SpacesDoc.parse(SpacesDoc.ensureSpace(j(doc), "sp1", "other", "/x", tab)).spaces[0].name)
        assertEquals("docs", SpacesDoc.parse(SpacesDoc.ensureSpace(j(doc), "sp2", "docs", "/x", tab)).spaces[1].name)
    }

    @Test fun `a tab the desktop already adopted keeps its tree`() {
        val again = SpacesDoc.newTab("tb3", "", listOf("tZ")) { "pZ" }
        val out = SpacesDoc.ensureTab(j(doc), "sp2", again)!!
        assertEquals(listOf("t6"), SpacesDoc.parse(out).spaces[1].terminals)
        assertNull(SpacesDoc.ensureTab(j(doc), "nope", again))
    }

    @Test fun `removing panes prunes empty containers and tabs, and keeps the space`() {
        val r = SpacesDoc.removeTerminals(j(doc), setOf("t2", "t3"))
        assertEquals(listOf("t1"), SpacesDoc.parse(r.doc).spaces[0].tabs[0].terminals)
        // the emptied column is gone, the block next to it kept its own fields
        val root = r.doc["spaces"]!!.jsonArray[0].jsonObject["tabs"]!!.jsonArray[0].jsonObject["root"]!!.jsonObject
        assertEquals(1, root["children"]!!.jsonArray.size)
        assertEquals("agent", root["children"]!!.jsonArray[0].jsonObject["title"]!!.jsonPrimitive.content)
        assertEquals(setOf("t2", "t3"), r.panes.keys)

        val last = SpacesDoc.removeTerminals(j(doc), setOf("t6"))
        // the space has no tab left but it stays, empty, with its own fields
        assertEquals(listOf("sp1", "sp2"), SpacesDoc.parse(last.doc).spaces.map { it.id })
        assertEquals(emptyList<String>(), SpacesDoc.parse(last.doc).spaces[1].terminals)
        val emptySp = last.doc["spaces"]!!.jsonArray[1].jsonObject
        assertEquals(listOf("id", "name", "folder", "extra", "tabs"), emptySp.keys.toList())
        assertEquals(0, emptySp["tabs"]!!.jsonArray.size)
        assertEquals(j(doc)["spaces"]!!.jsonArray[1].jsonObject["extra"], emptySp["extra"])
        val tab = SpacesDoc.removeTerminals(j(doc), setOf("t4", "t5"))
        assertEquals(listOf("tb1"), SpacesDoc.parse(tab.doc).spaces[0].tabs.map { it.id })
        assertTrue(SpacesDoc.removeTerminals(j(doc), setOf("nobody")).panes.isEmpty())
    }

    @Test fun `deleteSpace takes one space out and leaves the others exactly as they were`() {
        val before = j(doc)
        val out = SpacesDoc.deleteSpace(before, "sp2")
        assertEquals(listOf("sp1"), SpacesDoc.parse(out).spaces.map { it.id })
        assertEquals(before["spaces"]!!.jsonArray[0], out["spaces"]!!.jsonArray[0])
        assertEquals(before.keys.toList(), out.keys.toList()); assertEquals(before["version2"], out["version2"])
        // a space that is not there leaves the document as it was
        assertEquals(out, SpacesDoc.deleteSpace(out, "sp2"))
    }

    @Test fun `a stack whose active pane left points at the first one that stays`() {
        val r = SpacesDoc.removeTerminals(j(doc), setOf("t4"))
        val stack = r.doc["spaces"]!!.jsonArray[0].jsonObject["tabs"]!!.jsonArray[1].jsonObject["root"]!!.jsonObject
        assertEquals("p5", stack["active"]!!.jsonPrimitive.content)
    }

    @Test fun `move takes the parent and its paned helpers into one new tab of the target`() {
        val out = SpacesDoc.move(j(doc), listOf("t2", "t3"), "sp2", "tbNew")
        val l = SpacesDoc.parse(out)
        assertEquals(listOf("t1"), l.spaces[0].tabs[0].terminals)
        assertEquals(listOf("tb3", "tbNew"), l.spaces[1].tabs.map { it.id })
        assertEquals(listOf("t2", "t3"), l.spaces[1].tabs[1].terminals)
        // the moved panes keep their ids and fields
        val moved = out["spaces"]!!.jsonArray[1].jsonObject["tabs"]!!.jsonArray[1].jsonObject["root"]!!.jsonObject["children"]!!.jsonArray
        assertEquals(listOf("p2", "p3"), moved.map { it.jsonObject["id"]!!.jsonPrimitive.content })
        // the other space's own fields are untouched
        assertEquals(j(doc)["spaces"]!!.jsonArray[1].jsonObject["extra"], out["spaces"]!!.jsonArray[1].jsonObject["extra"])
    }

    @Test fun `moving the last agent out empties its space and moving into a missing space changes nothing`() {
        val out = SpacesDoc.move(j(doc), listOf("t6"), "sp1", "tbNew")
        assertEquals(listOf("sp1", "sp2"), SpacesDoc.parse(out).spaces.map { it.id })
        assertEquals(emptyList<String>(), SpacesDoc.parse(out).spaces[1].terminals)
        assertEquals(emptyList<String>(), SpacesDoc.parse(out).spaces[1].tabs.map { it.id })
        assertEquals(listOf("t1", "t2", "t3"), SpacesDoc.parse(out).spaces[0].tabs.first { it.id == "tb1" }.terminals)
        assertRefused { SpacesDoc.move(j(doc), listOf("t1"), "gone", "tbNew") }
        assertRefused { SpacesDoc.move(j(doc), listOf("tUnknown"), "sp2", "tbNew") }
        // moving into the very space it empties lands in a new tab of that same space, which keeps its name and folder
        val self = SpacesDoc.move(j(doc), listOf("t6"), "sp2", "tbNew")
        assertEquals(listOf("sp1", "sp2"), SpacesDoc.parse(self).spaces.map { it.id })
        assertEquals(listOf("t6"), SpacesDoc.parse(self).spaces[1].terminals)
        assertEquals("/docs", SpacesDoc.parse(self).spaces[1].folder)
    }

    @Test fun `move into a new space keeps everything it does not name`() {
        val out = SpacesDoc.move(j(doc), listOf("t1"), "spNew", "tbNew", mapOf("t1" to "pUnused"), SpacesDoc.NewSpace("", "/w"))
        val l = SpacesDoc.parse(out)
        assertEquals(listOf("sp1", "sp2", "spNew"), l.spaces.map { it.id })
        assertEquals("", l.spaces[2].name); assertEquals("/w", l.spaces[2].folder); assertEquals(listOf("t1"), l.spaces[2].terminals)
        val before = j(doc)
        assertEquals(before.keys.toList(), out.keys.toList()); assertEquals(before["version2"], out["version2"])
        val sp1 = out["spaces"]!!.jsonArray[0].jsonObject
        assertEquals(listOf("id", "name", "folder", "color", "pinned", "tabs"), sp1.keys.toList())
        assertEquals(before["spaces"]!!.jsonArray[0].jsonObject["tabs"]!!.jsonArray[1], sp1["tabs"]!!.jsonArray[1])
        assertEquals(before["spaces"]!!.jsonArray[1], out["spaces"]!!.jsonArray[1])
        // a terminal that has a pane keeps it, with its own id and fields
        val pane = out["spaces"]!!.jsonArray[2].jsonObject["tabs"]!!.jsonArray[0].jsonObject["root"]!!.jsonObject["children"]!!.jsonArray.single()
        assertEquals(before["spaces"]!!.jsonArray[0].jsonObject["tabs"]!!.jsonArray[0].jsonObject["root"]!!.jsonObject["children"]!!.jsonArray[0], pane)
    }

    @Test fun `a loose terminal gets a pane, one without an id for it is skipped`() {
        val out = SpacesDoc.move(j(doc), listOf("t9", "t2", "t8"), "sp2", "tbNew", mapOf("t9" to "p9"))
        assertEquals(listOf("t9", "t2"), SpacesDoc.terminalsOf(out, "sp2", "tbNew"))
        assertEquals(listOf("t9"), SpacesDoc.parse(SpacesDoc.move(SpacesDoc.asEditable(null), listOf("t9"), "spN", "tbN", mapOf("t9" to "p9"), SpacesDoc.NewSpace("", "/x"))).spaces.single().terminals)
    }

    @Test fun `a tab that was already empty is left alone`() {
        val d = j("""{"spaces":[{"id":"a","tabs":[{"id":"ta","root":{"id":"ra","type":"row","children":[]}}]},{"id":"b","tabs":[{"id":"tb","root":{"id":"p","type":"block","content":{"terminal":"t1"}}}]},{"id":"c","tabs":[]}]}""")
        val out = SpacesDoc.move(d, listOf("t1"), "c", "tbNew")
        assertEquals(listOf("a", "b", "c"), SpacesDoc.parse(out).spaces.map { it.id })
        assertEquals(d["spaces"]!!.jsonArray[0], out["spaces"]!!.jsonArray[0])                // a, tab without panes, is untouched
        assertEquals(0, out["spaces"]!!.jsonArray[1].jsonObject["tabs"]!!.jsonArray.size)     // b was emptied, it stays empty
        assertEquals(d["spaces"]!!.jsonArray[0], out["spaces"]!!.jsonArray[0])
    }

    @Test fun `only an object with a spaces array is ours to write over`() {
        assertEquals(JsonArray(emptyList()), SpacesDoc.asEditable(null)["spaces"])
        assertEquals(JsonArray(emptyList()), SpacesDoc.asEditable(JsonNull)["spaces"])
        val bare = SpacesDoc.asEditable(j("""{"other":1}"""))
        assertEquals("1", bare["other"]!!.jsonPrimitive.content); assertEquals(JsonArray(emptyList()), bare["spaces"])
        assertRefused { SpacesDoc.asEditable(JsonArray(emptyList())) }
        assertRefused { SpacesDoc.asEditable(j("""{"spaces":{"a":1}}""")) }
    }

    @Test fun `new ids look like Herdr's own`() {
        val id = SpacesDoc.newId("sp")
        assertTrue(id, Regex("sp[0-9a-f]{32}").matches(id))
        assertTrue(SpacesDoc.newId("tb") != SpacesDoc.newId("tb"))
    }

    private fun assertRefused(f: () -> Unit) { try { f(); fail("expected DocRefused") } catch (e: DocRefused) { assertTrue(e.message.orEmpty().isNotBlank()) } }
}
