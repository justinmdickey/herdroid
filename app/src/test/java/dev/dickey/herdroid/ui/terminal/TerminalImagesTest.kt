package dev.dickey.herdroid.ui.terminal

import org.connectbot.terminal.InlineImages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class TerminalImagesTest {
    private val stream = String(javaClass.getResourceAsStream("/streams/kitty-image.bin")!!.readBytes(), Charsets.UTF_8)

    @Test fun `images are accepted with phone-sized limits, or refused when switched off`() {
        val on = TerminalImages.policy(true) as InlineImages.On
        assertTrue(on.limits.decodedBytes <= 32 * 1024 * 1024)
        assertTrue(on.limits.maxImages <= 1024 && on.limits.maxPixels <= 16 * 1024 * 1024)
        assertEquals(InlineImages.Off, TerminalImages.policy(false))
    }

    @Test fun `the fixture stream is what Claude Code sends`() {
        // Kitty graphics APCs: ESC _ G <control> ; <base64 PNG> ESC \
        val apcs = Regex("\u001b_G([^;]*);([^\u001b]*)\u001b\\\\").findAll(stream).toList()
        assertEquals(2, apcs.size)
        assertTrue(apcs[0].groupValues[1].contains("a=T") && apcs[0].groupValues[1].contains("f=100"))
        assertTrue(apcs[1].groupValues[1].contains("U=1") && apcs[1].groupValues[1].contains("i=7"))
        for (a in apcs) assertEquals("PNG", String(Base64.getDecoder().decode(a.groupValues[2]), 1, 3, Charsets.ISO_8859_1))
        // The placeholder image is drawn as U+10EEEE cells, one row per line, in the colour that carries the image id.
        val cells = stream.codePoints().filter { it == 0x10EEEE }.count()
        assertEquals(8L * 4L, cells)
        assertTrue(stream.contains("\u001b[38;5;7m"))
    }

    @Test fun `image bytes never look like a screen or mouse mode switch`() {
        val m = ScreenModes().also { it.feed(stream.toByteArray(Charsets.UTF_8)) }
        assertTrue(!m.alternate && !m.mouse)
    }
}
