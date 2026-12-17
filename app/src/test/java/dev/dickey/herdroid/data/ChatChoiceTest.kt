package dev.dickey.herdroid.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.dickey.herdroid.backend.SortMode
import dev.dickey.herdroid.testing.closeStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ChatChoiceTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `the chat or screen choice is remembered per program and survives a restart`() = runTest {
        val file = File(tmp.root, "c.preferences_pb")
        val a = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val s = Settings(DataStoreKv(PreferenceDataStoreFactory.create(scope = a) { file }))
        assertNull(s.chatChoice("Pi").first())
        s.setChatChoice("Pi", false); s.setChatChoice("Claude", true)
        a.closeStore()
        val b = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val t = Settings(DataStoreKv(PreferenceDataStoreFactory.create(scope = b) { file }))
        assertEquals(false, t.chatChoice("Pi").first()); assertEquals(true, t.chatChoice("Claude").first()); assertNull(t.chatChoice("Codex").first())
        b.cancel()
    }
}
