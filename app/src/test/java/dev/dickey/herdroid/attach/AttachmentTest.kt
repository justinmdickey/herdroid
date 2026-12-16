package dev.dickey.herdroid.attach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentTest {
    @Test fun `remote names are timestamped, shell safe and keep the extension`() {
        assertEquals("19700101-000000-My-photo-1.jpg", Attachment.remoteName("My photo (1).JPG", 0))
        assertEquals("19700101-000000-passwd", Attachment.remoteName("../../etc/passwd", 0))
        assertEquals("19700101-000000-file.png", Attachment.remoteName(null, 0, "image/png"))
        assertTrue(Attachment.remoteName("a".repeat(200) + ".txt", 0).length < 70)
    }

    @Test fun `a path is added to the draft on its own`() {
        assertEquals("/p", Attachment.insertPath("", "/p"))
        assertEquals("look at /p", Attachment.insertPath("look at", "/p"))
        assertEquals("look at /p", Attachment.insertPath("look at ", "/p"))
        assertEquals("a\n/p", Attachment.insertPath("a\n", "/p"))
    }

    @Test fun `progress is a percentage, null while the size is unknown`() {
        assertEquals(50, uploadPercent(5, 10)); assertEquals(null, uploadPercent(5, -1)); assertEquals(100, uploadPercent(20, 10))
    }

    @Test fun `failures read in plain words`() {
        assertTrue(Attachment.describe(RuntimeException("Permission denied")).contains("no permission"))
        assertTrue(Attachment.describe(dev.dickey.herdroid.backend.LinkLost("x")).contains("Connection lost"))
    }
}
