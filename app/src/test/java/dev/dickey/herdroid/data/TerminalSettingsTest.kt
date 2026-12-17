package dev.dickey.herdroid.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.dickey.herdroid.ui.theme.TerminalLook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** "Open terminals as": take control unless the person chose view only. And the one-time resize notice. */
class TerminalSettingsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `terminals open taking control until view only is chosen`() = runTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val s = Settings(DataStoreKv(PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "s.preferences_pb") }))
        assertFalse(s.terminalViewOnly.first())
        s.setTerminalViewOnly(true)
        assertTrue(s.terminalViewOnly.first())
        s.setTerminalViewOnly(false)
        assertFalse(s.terminalViewOnly.first())
        scope.cancel()
    }

    @Test fun `the resize notice is shown until it is dismissed once`() = runTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val s = Settings(DataStoreKv(PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "n.preferences_pb") }))
        assertFalse(s.resizeNoticeSeen.first())
        s.setResizeNoticeSeen()
        assertTrue(s.resizeNoticeSeen.first())
        scope.cancel()
    }

    @Test fun `the terminal look survives a restart and an unknown value reads as the app theme`() = runTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val kv = DataStoreKv(PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "look.preferences_pb") })
        fun store() = Settings(kv)
        assertEquals(TerminalLook.APP, store().terminalLook.first())
        store().setTerminalLook(TerminalLook.CatppuccinMocha)
        // A new Settings over the same storage: the app coming back.
        assertEquals(TerminalLook.CatppuccinMocha, store().terminalLook.first())
        // A value from a newer app, or a hand-edited file, reads as the app theme.
        kv.put("terminal_look", "solarized-dark")
        assertEquals(TerminalLook.APP, store().terminalLook.first())
        assertEquals(TerminalLook.SolarizedLight, TerminalLook.byId("solarized-light"))
        scope.cancel()
    }

    @Test fun `inline images are on until switched off`() = runTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val s = Settings(DataStoreKv(PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "i.preferences_pb") }))
        assertTrue(s.terminalImages.first())
        s.setTerminalImages(false)
        assertFalse(s.terminalImages.first())
        s.setTerminalImages(true)
        assertTrue(s.terminalImages.first())
        scope.cancel()
    }
}
