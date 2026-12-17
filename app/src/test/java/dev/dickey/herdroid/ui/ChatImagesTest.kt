package dev.dickey.herdroid.ui

import android.graphics.Bitmap
import android.graphics.Color as AColor
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.dickey.herdroid.backend.chat.ImageRef
import dev.dickey.herdroid.backend.chat.ImageRefs
import dev.dickey.herdroid.backend.chat.UserMsg
import dev.dickey.herdroid.ui.Shots.shot
import dev.dickey.herdroid.ui.agent.chat.ChatImageHost
import dev.dickey.herdroid.ui.agent.chat.ChatImageLoader
import dev.dickey.herdroid.ui.agent.chat.ImageDecode
import dev.dickey.herdroid.ui.agent.chat.ImageThumb
import dev.dickey.herdroid.ui.agent.chat.LocalChatImages
import dev.dickey.herdroid.ui.agent.chat.THUMB_PX
import dev.dickey.herdroid.ui.agent.chat.UserBubble
import dev.dickey.herdroid.ui.agent.chat.ViewerBody
import dev.dickey.herdroid.ui.agent.chat.ViewerMath
import dev.dickey.herdroid.ui.agent.chat.imageExt
import java.io.ByteArrayOutputStream
import java.io.File
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class ChatImagesTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val tmp = TemporaryFolder()

    private fun picture(w: Int, h: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
        val c = android.graphics.Canvas(b)
        c.drawColor(AColor.rgb(30, 90, 160))
        val p = android.graphics.Paint().apply { color = AColor.rgb(240, 180, 40) }
        c.drawCircle(w * 0.7f, h * 0.35f, h * 0.18f, p)
        p.color = AColor.rgb(60, 160, 90); c.drawRect(0f, h * 0.7f, w.toFloat(), h.toFloat(), p)
    }

    private fun png(b: Bitmap): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    @Test fun `decoding a huge picture is downsampled, never full size`() {
        val big = png(picture(6000, 4000))
        val out = ImageDecode.bounded(big, 720)!!
        assertTrue("${out.width}x${out.height}", out.width < 1440 && out.height < 1440)
        assertTrue(out.width * out.height * 4 < 8_000_000)
        assertNull(ImageDecode.bounded(ByteArray(40) { 7 }, 720))
        assertEquals(1, ImageDecode.sampleSize(500, 400, 720))
        assertEquals(8, ImageDecode.sampleSize(6000, 4000, 720))
    }

    @Test fun `the fetch command prints a small file, nothing for a missing or oversized one, and survives a hostile name`() {
        val home = tmp.newFolder("home")
        val dir = File(home, ".cache/herdroid/attachments").apply { mkdirs() }
        val f = File(dir, "a b'; echo pwned.png").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        fun sh(cmd: String): ByteArray {
            val pb = ProcessBuilder("sh", "-c", cmd).directory(home); pb.environment()["HOME"] = home.path
            val p = pb.start(); val o = p.inputStream.readBytes(); p.waitFor(); return o
        }
        assertEquals(listOf<Byte>(1, 2, 3, 4), sh(ImageDecode.fetchCommand("~/.cache/herdroid/attachments/" + f.name)).toList())
        assertEquals(listOf<Byte>(1, 2, 3, 4), sh(ImageDecode.fetchCommand(f.path)).toList())
        assertEquals(0, sh(ImageDecode.fetchCommand("/nonexistent/x.png")).size)
        File(dir, "huge.png").outputStream().use { o -> o.channel.truncate(0); o.channel.position(ImageRefs.MAX_FILE_BYTES + 10L); o.write(0) }
        assertEquals(0, sh(ImageDecode.fetchCommand(File(dir, "huge.png").path)).size)
    }

    @Test fun `a file image is fetched once over the exec and then cached, a failure is remembered`() = runBlocking {
        val bytes = png(picture(64, 48)); var calls = 0
        val loader = ChatImageLoader { calls++; bytes }
        val ref = ImageRef.File("/home/user/project/a.png")
        assertNotNull(loader.bitmap(ref, 720)); assertNotNull(loader.bitmap(ref, 720)); assertNotNull(loader.bytes(ref))
        assertEquals(1, calls)
        var n = 0
        val bad = ChatImageLoader { n++; null }
        assertNull(bad.bitmap(ImageRef.File("/home/user/x.png"), 720)); assertNull(bad.bitmap(ImageRef.File("/home/user/x.png"), 720))
        assertEquals(1, n)
    }

    @Test fun `viewer maths clamps zoom and pan and decides dismissal`() {
        assertEquals(6f, ViewerMath.zoom(5f, 3f)); assertEquals(1f, ViewerMath.zoom(1.2f, 0.1f))
        assertEquals(100f, ViewerMath.clampPan(900f, 2f, 200f)); assertEquals(-100f, ViewerMath.clampPan(-900f, 2f, 200f))
        assertEquals(2.5f, ViewerMath.doubleTap(1f)); assertEquals(1f, ViewerMath.doubleTap(2.5f))
        assertTrue(ViewerMath.dismisses(300f, 1f)); assertTrue(!ViewerMath.dismisses(300f, 2f)); assertTrue(!ViewerMath.dismisses(50f, 1f))
        assertEquals("jpg", imageExt(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())).first)
    }

    private fun host(vararg refs: ImageRef, onOpen: (ImageRef) -> Unit = {}): ChatImageHost {
        val l = ChatImageLoader()
        refs.forEach { l.prime(it, THUMB_PX, picture(960, 640)) }
        return ChatImageHost(l, onOpen)
    }

    @Test fun `a bubble shows its image, a tap opens it, and a missing one says image unavailable`() {
        val ok = ImageRef.Inline("image/png", "AAAA"); val gone = ImageRef.File("/home/user/gone.png")
        var opened: ImageRef? = null
        val h = ChatImageHost(ChatImageLoader().also { it.prime(ok, THUMB_PX, picture(960, 640)) }, onOpen = { opened = it })
        rule.setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { CompositionLocalProvider(LocalChatImages provides h) {
            androidx.compose.foundation.layout.Column { ImageThumb(ok); ImageThumb(gone) }
        } } }
        rule.onNodeWithTag("chat-image").performClick()
        assertEquals(ok, opened)
        rule.waitUntil(5_000) { rule.onAllNodesWithTagCount("chat-image-unavailable") == 1 }
    }

    private fun ComposeRule.onAllNodesWithTagCount(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().size
    private fun ComposeRule.onAllNodesWithTag(tag: String) = this.onAllNodes(androidx.compose.ui.test.hasTestTag(tag))

    @Test fun imageBubbleShot() {
        val ref = ImageRef.Inline("image/png", "BBBB")
        val h = host(ref)
        rule.shot("chat-image", loads = true) { CompositionLocalProvider(LocalChatImages provides h) {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(12.dp)) {
                UserBubble(UserMsg("u", "What is wrong with this chart?", images = listOf(ref)))
            }
        } }
    }

    @Test fun viewerShot() {
        rule.shot("chat-image-viewer", loads = true) { ViewerBody(picture(1200, 800), {}, {}, {}) }
    }
}
