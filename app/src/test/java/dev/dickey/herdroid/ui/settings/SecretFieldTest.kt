package dev.dickey.herdroid.ui.settings

import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SecretFieldTest {
    @Test fun `a secret field asks for a password keyboard with no autocorrect and no capitals`() {
        val k = secretKeyboard()
        assertEquals(KeyboardType.Password, k.keyboardType)
        assertFalse(k.autoCorrectEnabled == true)
        assertEquals(KeyboardCapitalization.None, k.capitalization)
    }

    @Test fun `exact fields (model, language, pasted key) are typed as is`() {
        val k = exactKeyboard()
        assertFalse(k.autoCorrectEnabled == true); assertEquals(KeyboardCapitalization.None, k.capitalization)
        assertEquals(KeyboardType.Uri, exactKeyboard(KeyboardType.Uri).keyboardType)
    }
}
