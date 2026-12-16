package dev.dickey.herdroid.ui.terminal

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The paperclip opens a sheet with Photos, Files, Camera and, only when the clipboard holds an image, Paste image. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AttachSheetTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun `each row calls its own action`() {
        val hits = mutableListOf<String>()
        rule.setContent { AttachSheet(true, { hits += "photos" }, { hits += "files" }, { hits += "camera" }, { hits += "paste" }, { hits += "dismiss" }) }
        for (t in listOf("Photos", "Files", "Camera", "Paste image")) rule.onNodeWithText(t).performClick()
        assertEquals(listOf("photos", "files", "camera", "paste"), hits)
    }

    @Test fun `Paste image is offered only when there is an image to paste`() {
        rule.setContent { AttachSheet(false, {}, {}, {}, {}, {}) }
        rule.onNodeWithText("Photos").assertExists()
        assertTrue(runCatching { rule.onNodeWithText("Paste image").assertExists() }.isFailure)
    }

    @Test fun `no image on the clipboard means no paste`() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        assertEquals(null, clipboardImage(ctx))
    }
}
