package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Images in transcripts: the base64 blocks each parser knows, and the file paths a user attached or a tool read. Invented content only. */
class ImageRefTest {
    private val PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGP4z8DwHwAFAAH/q842iQAAAABJRU5ErkJggg=="

    private fun run(p: TranscriptParser, vararg lines: String): List<ChatItem> {
        val r = ChatReducer()
        lines.forEachIndexed { i, l -> (p.parse(l, i.toLong()).events).forEach(r::apply) }
        return r.snapshot()
    }

    @Test fun `claude user image block and tool result image are extracted`() {
        val user = """{"type":"user","uuid":"u1","message":{"role":"user","content":[{"type":"text","text":"what is this"},{"type":"image","source":{"type":"base64","media_type":"image/png","data":"$PNG"}}]}}"""
        val call = """{"type":"assistant","uuid":"a1","message":{"id":"m1","role":"assistant","content":[{"type":"tool_use","id":"t1","name":"Read","input":{"file_path":"/home/user/project/shot.png"}}]}}"""
        val out = """{"type":"user","uuid":"u2","message":{"role":"user","content":[{"type":"tool_result","tool_use_id":"t1","content":[{"type":"image","source":{"type":"base64","media_type":"image/png","data":"$PNG"}}]}]}}"""
        val items = run(ClaudeParserV1, user, call, out)
        val u = items[0] as UserMsg
        assertEquals(1, u.images.size); assertTrue(u.images[0] is ImageRef.Inline)
        val t = items[1] as ToolCall
        // the file the tool read and the bytes it returned are one picture each
        assertEquals(ImageRef.File("/home/user/project/shot.png"), t.images[0])
        assertTrue(t.images.any { it is ImageRef.Inline })
    }

    @Test fun `pi image blocks and codex data uris are extracted`() {
        val pi = """{"type":"message","id":"p1","message":{"role":"user","content":[{"type":"image","data":"$PNG","mimeType":"image/png"}]}}"""
        assertEquals(1, (run(PiParserV1, pi).single() as UserMsg).images.size)
        val cx = """{"type":"response_item","payload":{"type":"message","role":"user","content":[{"type":"input_image","image_url":"data:image/png;base64,$PNG"}]}}"""
        assertEquals(1, (run(CodexParserV1, cx).single() as UserMsg).images.size)
    }

    @Test fun `an oversized or broken block yields nothing and never throws`() {
        val big = "A".repeat(ImageRefs.MAX_INLINE_CHARS + 1)
        assertNull(ImageRefs.fromBlock(kotlinx.serialization.json.Json.parseToJsonElement("""{"type":"image","source":{"data":"$big","media_type":"image/png"}}""") as kotlinx.serialization.json.JsonObject))
        assertNull(ImageRefs.fromBlock(kotlinx.serialization.json.Json.parseToJsonElement("""{"type":"image"}""") as kotlinx.serialization.json.JsonObject))
    }

    @Test fun `a user message with an attached image path gets a file image, other paths do not`() {
        val r = ChatReducer()
        r.apply(ChatEvent.Say("u", Speaker.User, "look at ~/.cache/herdroid/attachments/20261216-101500-photo.jpg and /home/user/project/notes.txt and https://x.test/a.png"))
        val u = r.snapshot().single() as UserMsg
        assertEquals(listOf<ImageRef>(ImageRef.File("~/.cache/herdroid/attachments/20261216-101500-photo.jpg")), u.images)
    }
}
