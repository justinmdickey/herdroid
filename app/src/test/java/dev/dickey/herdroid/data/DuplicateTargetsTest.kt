package dev.dickey.herdroid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateTargetsTest {
    private fun m(id: String, host: String, port: Int = 22, jump: String? = null, demo: Boolean = false) =
        Machine(id, "Box $id", host, port, "me", jump = jump, demo = demo)

    @Test fun `same host and port flags both, ignoring case and a trailing dot`() {
        val r = duplicateTargets(listOf(m("a", "Host.Example"), m("b", "host.example.")))
        assertEquals(listOf("Box b"), r["a"]); assertEquals(listOf("Box a"), r["b"])
    }

    @Test fun `a different port or host is not a duplicate`() {
        assertTrue(duplicateTargets(listOf(m("a", "h1"), m("b", "h1", 2222), m("c", "h2"))).isEmpty())
    }

    @Test fun `one machine jumping through the other flags both`() {
        val r = duplicateTargets(listOf(m("a", "dev"), m("b", "xps", jump = "me@dev")))
        assertEquals(setOf("a", "b"), r.keys)
        assertTrue(duplicateTargets(listOf(m("a", "dev"), m("b", "xps", jump = "me@dev:2200"))).isEmpty())
    }

    @Test fun `demo machines and a lone machine are never flagged`() {
        assertTrue(duplicateTargets(listOf(m("a", "h", demo = true), m("b", "h", demo = true))).isEmpty())
        assertTrue(duplicateTargets(listOf(m("a", "h"))).isEmpty())
    }

    @Test fun `three on one host each list the other two`() {
        val r = duplicateTargets(listOf(m("a", "h"), m("b", "h"), m("c", "h")))
        assertEquals(listOf("Box b", "Box c"), r["a"])
    }
}
