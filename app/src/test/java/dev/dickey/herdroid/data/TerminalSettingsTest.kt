package dev.dickey.herdroid.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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
