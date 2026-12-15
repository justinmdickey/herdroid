package dev.dickey.herdroid

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.dickey.herdroid.backend.BackendFactory
import dev.dickey.herdroid.conn.ConnectionManager
import dev.dickey.herdroid.conn.SshBackendFactory
import dev.dickey.herdroid.data.DataStoreKv
import dev.dickey.herdroid.data.DraftStore
import dev.dickey.herdroid.data.KeyValueStore
import dev.dickey.herdroid.data.KeystoreCipher
import dev.dickey.herdroid.data.MachineStore
import dev.dickey.herdroid.data.SecretCipher
import dev.dickey.herdroid.data.Settings
import dev.dickey.herdroid.ssh.Identity
import dev.dickey.herdroid.ssh.JschTransport
import dev.dickey.herdroid.ssh.SshTransport
import dev.dickey.herdroid.update.DataStoreUpdatePrefs
import dev.dickey.herdroid.update.GitHubUpdateSource
import dev.dickey.herdroid.update.PackageInstallerApkInstaller
import dev.dickey.herdroid.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File

/** Manual wiring, no framework. Everything the screens need hangs off this one object. */
class AppContainer(private val context: Context, val scope: CoroutineScope) {
    val kv: KeyValueStore by lazy { DataStoreKv(context) }
    private val cipher: SecretCipher by lazy { KeystoreCipher() }

    val settings by lazy { Settings(kv) }
    val machines by lazy { MachineStore(kv, cipher) }
    val drafts by lazy { DraftStore(kv) }
    val identity by lazy { Identity(kv, cipher) }
    val transport: SshTransport by lazy { JschTransport() }
    private val factory: BackendFactory by lazy { SshBackendFactory(transport, identity, machines) }
    val connections by lazy { ConnectionManager(scope, machines, factory) }

    val http: OkHttpClient by lazy { OkHttpClient.Builder().build() }

    private val updatePrefs by lazy {
        DataStoreUpdatePrefs(PreferenceDataStoreFactory.create { File(context.filesDir, "datastore/update.preferences_pb") })
    }

    /** In-app updater. Disabled in debug builds: a release APK would install beside them, not over them. */
    val updates: UpdateManager by lazy {
        UpdateManager(
            source = if (BuildConfig.UPDATER_URL.isNotEmpty()) GitHubUpdateSource(http, baseUrl = BuildConfig.UPDATER_URL, requireHttps = false) else GitHubUpdateSource(http),
            prefs = updatePrefs,
            installer = PackageInstallerApkInstaller(context),
            currentVersion = BuildConfig.VERSION_NAME,
            cacheDir = context.cacheDir,
            scope = scope,
            enabled = !BuildConfig.DEBUG || BuildConfig.UPDATER_URL.isNotEmpty(),
        )
    }

    fun start() {
        scope.launch { settings.restore() }
        connections.start()
    }
}
