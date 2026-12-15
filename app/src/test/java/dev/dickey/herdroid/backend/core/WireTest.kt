package dev.dickey.herdroid.backend.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WireTest {
    @Test fun `a request is one json line`() {
        val line = Wire.request(7, "terminal.list", kotlinx.serialization.json.JsonObject(emptyMap()))
        assertTrue('\n' !in line)
        assertTrue(line.contains("\"jsonrpc\":\"2.0\"") && line.contains("\"id\":7") && line.contains("\"method\":\"terminal.list\""))
    }

    @Test fun `parses a result`() {
        val r = Wire.parse("""{"jsonrpc":"2.0","id":3,"result":{"terminals":[]}}""") as Incoming.Response
        assertEquals(3L, r.id); assertNotNull(r.result)
    }

    @Test fun `parses an error with its kind and hint`() {
        val r = Wire.parse("""{"jsonrpc":"2.0","id":4,"error":{"code":-32000,"message":"no terminal t9","data":{"kind":"not_found","hint":"list them"}}}""") as Incoming.Response
        assertEquals("not_found", r.error!!.kind); assertEquals("list them", r.error!!.hint); assertEquals(-32000, r.error!!.code)
    }

    @Test fun `an error without data still has a kind`() {
        val r = Wire.parse("""{"id":1,"error":{"code":-32601,"message":"nope"}}""") as Incoming.Response
        assertEquals("error", r.error!!.kind)
    }

    @Test fun `parses events heartbeats and missed as notifications`() {
        for (m in listOf("event", "heartbeat", "missed")) {
            val n = Wire.parse("""{"jsonrpc":"2.0","method":"$m","params":{"seq":42}}""") as Incoming.Note
            assertEquals(m, n.notification.method)
        }
    }

    @Test fun `garbage and unknown shapes are ignored`() {
        assertEquals(Incoming.Ignored, Wire.parse("not json"))
        assertEquals(Incoming.Ignored, Wire.parse("[1,2]"))
        assertEquals(Incoming.Ignored, Wire.parse("""{"jsonrpc":"2.0"}"""))
    }

    @Test fun `unknown fields in a terminal are ignored`() {
        val t = CoreJson.decodeFromString(TerminalDto.serializer(), """{"address":"t1","future_field":{"a":1},"state":"live"}""")
        assertEquals("t1", t.address)
    }
}
