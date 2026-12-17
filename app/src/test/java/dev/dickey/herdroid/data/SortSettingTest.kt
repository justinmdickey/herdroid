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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SortSettingTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `the sort mode defaults to priority and survives a restart`() = runTest {
        val file = File(tmp.root, "s.preferences_pb")
        val a = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val s = Settings(DataStoreKv(PreferenceDataStoreFactory.create(scope = a) { file }))
        assertEquals(SortMode.Priority, s.sortMode.first())
        s.setSortMode(SortMode.Grouped)
        a.closeStore()
        val b = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        assertEquals(SortMode.Grouped, Settings(DataStoreKv(PreferenceDataStoreFactory.create(scope = b) { file })).sortMode.first())
        b.cancel()
    }

    @Test fun `grouped by folder is remembered too`() = runTest {
        val a = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val s = Settings(DataStoreKv(PreferenceDataStoreFactory.create(scope = a) { File(tmp.root, "f.preferences_pb") }))
        s.setSortMode(SortMode.Folder)
        assertEquals(SortMode.Folder, s.sortMode.first())
        s.setSortMode(SortMode.Priority)
        assertEquals(SortMode.Priority, s.sortMode.first())
        a.cancel()
    }
}
