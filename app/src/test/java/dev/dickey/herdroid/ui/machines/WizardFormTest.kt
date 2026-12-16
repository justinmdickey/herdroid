package dev.dickey.herdroid.ui.machines

import dev.dickey.herdroid.data.AuthMode
import dev.dickey.herdroid.data.JumpSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WizardFormTest {
    private val ok = WizardForm(name = "Box", host = "203.0.113.7", user = "me")

    @Test fun `a typed host-colon-port moves into the port`() {
        assertEquals("203.0.113.7" to 2222, ok.copy(host = "203.0.113.7:2222").target())
    }

    @Test fun `the port field wins over the default and is range checked`() {
        assertEquals("203.0.113.7" to 2200, ok.copy(port = "2200").target())
        assertNull(ok.copy(port = "70000").target())
        assertEquals("Port must be 1 to 65535", ok.copy(port = "0").connectProblem())
    }

    @Test fun `step one asks for what is missing in order`() {
        assertEquals("Give it a name", WizardForm().connectProblem())
        assertNotNull(ok.copy(user = "").connectProblem())
        assertNull(ok.connectProblem())
    }

    @Test fun `password auth needs a password unless one is already saved`() {
        val p = ok.copy(auth = AuthMode.Password)
        assertEquals("Enter the password", p.connectProblem())
        assertNull(p.connectProblem(hasSavedSecret = true))
        assertNull(p.copy(password = "x").connectProblem())
    }

    @Test fun `a jump host must parse and takes the machine's user by default`() {
        assertNotNull(ok.copy(jump = "a b").connectProblem())
        assertEquals(JumpSpec("me", "gate.example", 22), ok.copy(jump = "gate.example").jumpSpec())
        assertNull(ok.copy(jump = "").jumpSpec())
    }

    @Test fun `a pasted key is checked in the form`() {
        val k = ok.copy(auth = AuthMode.ImportedKey)
        assertEquals("Paste the private key", k.connectProblem())
        assertTrue(k.copy(keyText = "hello").connectProblem()!!.contains("private key"))
    }

    @Test fun `the saved form never carries the password or the key`() {
        val f = ok.copy(password = "hunter2", keyText = "-----BEGIN X-----", auth = AuthMode.Password)
        val saved = with(WizardForm.Saver) { androidx.compose.runtime.saveable.SaverScope { true }.save(f)!! }
        assertTrue(saved.none { it.contains("hunter2") || it.contains("BEGIN") })
        assertEquals(f.copy(password = "", keyText = ""), WizardForm.Saver.restore(saved))
    }

    @Test fun `the Windows administrator path is named`() {
        assertTrue(WizardText.WINDOWS_ADMIN.contains("administrators_authorized_keys"))
    }
}
