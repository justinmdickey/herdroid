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
import dev.dickey.herdroid.notify.AlertActions
import dev.dickey.herdroid.notify.AlertEngine
import dev.dickey.herdroid.notify.AlertNotifier
import dev.dickey.herdroid.notify.WatchService
import dev.dickey.herdroid.ssh.Identity
import dev.dickey.herdroid.ssh.JschTransport
import dev.dickey.herdroid.ssh.SshTransport
import dev.dickey.herdroid.update.DataStoreUpdatePrefs
import dev.dickey.herdroid.update.GitHubUpdateSource
import dev.dickey.herdroid.update.PackageInstallerApkInstaller
import dev.dickey.herdroid.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File

/** Manual wiring, no framework. Everything the screens need hangs off this one object. */
class AppContainer(private val context: Context, val scope: CoroutineScope) {
    val kv: KeyValueStore by lazy { DataStoreKv(context) }
    private val cipher: SecretCipher by lazy { KeystoreCipher() }

    val settings by lazy { Settings(kv) }
    val voice by lazy { dev.dickey.herdroid.voice.VoiceStore(kv, cipher) }
    val machines by lazy { MachineStore(kv, cipher) }
    val drafts by lazy { DraftStore(kv) }
    val identity by lazy { Identity(kv, cipher) }
    val transport: SshTransport by lazy { JschTransport() }
    val stats by lazy { dev.dickey.herdroid.conn.ConnectionStats() }
    private val factory: BackendFactory by lazy { SshBackendFactory(transport, identity, machines, stats) }
    /** The app is on screen. MainActivity sets it. */
    val foreground = MutableStateFlow(false)

    /** The session on screen: it makes no alerts. The session pager and MainActivity keep it. */
    val openSession = dev.dickey.herdroid.notify.OpenSession()
    val connections by lazy { ConnectionManager(scope, machines, factory, jitter = 0.3, stats = stats, foreground = foreground, open = openSession.ref) }

    /** The git state of project folders (branch, changes), shared by the list, the group headers and the status strip. */
    val git by lazy { dev.dickey.herdroid.backend.GitStatusCache({ connections.backend(it) }) }

    /** CPU, memory and disk per machine, for the Machines cards; asked only while that screen is up. */
    val vitals by lazy { dev.dickey.herdroid.backend.VitalsCache({ connections.backend(it) }) }

    /** Slash commands and skills of each agent CLI: built-ins plus what the machine has. */
    val slash by lazy { dev.dickey.herdroid.backend.SlashCatalog({ connections.backend(it) }) }

    /** The chats of the sessions opened last, shown at once when one is opened again. */
    val lastChats = dev.dickey.herdroid.ui.agent.LastChats()

    /** What was searched for in each terminal. Only in memory. */
    val searchWords = dev.dickey.herdroid.ui.search.SearchWords()

    /** The "Next waiting" pill: after you answer an agent, the next one that needs you. */
    val next by lazy { dev.dickey.herdroid.ui.agent.NextWaitingState(scope, { connections.rows.value }, onAnswered = { connections.answered(it) }) }

    /** What each waiting agent asks for: one summary for the screens, the list and the alerts. */
    val approvals by lazy { dev.dickey.herdroid.backend.approval.ApprovalBook(scope, connections.rows, { connections.backend(it) }) }

    /** What an alert says and its buttons answer: before the prompt was read, only that it is not certain. */
    private fun asked(ref: dev.dickey.herdroid.backend.AgentRef): dev.dickey.herdroid.backend.approval.Approval? =
        approvals.all.value[ref] ?: connections.rows.value.firstOrNull { it.ref == ref && it.agent.kind == dev.dickey.herdroid.backend.BlockedKind.Permission }?.let { dev.dickey.herdroid.backend.approval.Approvals.of(it.agent) }

    private val alertDetails by lazy { settings.alertsDetails.stateIn(scope, SharingStarted.Eagerly, false) }   // private until the saved choice is read: never leak on a cold start
    val notifier by lazy { AlertNotifier(context, ::asked) { alertDetails.value } }

    val mutes by lazy { dev.dickey.herdroid.notify.MuteStore(kv) }

    /** Who makes no alerts: machines switched off in Settings, and muted agents. */
    val quiet: kotlinx.coroutines.flow.Flow<dev.dickey.herdroid.notify.Quiet> by lazy { combine(settings.alertsOffMachines, mutes.active) { off, m -> dev.dickey.herdroid.notify.Quiet(off, m) } }

    /** Demo machines never alert: their agents are fake. */
    private val realRows by lazy {
        combine(connections.rows, connections.machines) { rows, ms ->
            val demo = ms.filter { it.demo }.map { it.id }.toSet()
            rows.filter { it.agent.machineId !in demo }
        }
    }
    val alertEngine by lazy { AlertEngine(scope, combine(realRows, approvals.all, dev.dickey.herdroid.notify.ApprovalAlerts::nameAll), settings.alerts, settings.alertsDone, notifier, open = openSession.ref, quiet = quiet) }
    val alertActions by lazy { AlertActions({ ref -> connections.rows.value.firstOrNull { it.ref == ref } }, { alertEngine.tracker.token(it) }, { connections.backend(it) }, { connections.answered(it) }, ::asked) }

    val http: OkHttpClient by lazy { OkHttpClient.Builder().build() }
    val fonts: dev.dickey.herdroid.ui.terminal.font.FontStore by lazy { dev.dickey.herdroid.ui.terminal.font.FontStore(java.io.File(context.filesDir, "fonts"), http) }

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

    /** Asks for the foreground service again (a start refused from the background is otherwise never retried). Call when the app comes to the front. */
    fun resumeWatching() {
        scope.launch {
            if (WatchService.wanted(connections.machines.value, settings.alerts.first(), settings.alertsOffMachines.first())) WatchService.set(context, true)
        }
    }

    /** A network that comes back (Wi-Fi to mobile, a tunnel up) makes waiting machines retry at once instead of sleeping out their backoff. */
    private fun watchNetwork() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) { connections.nudge(); scope.launch { connections.probeConnected() } }
                override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {}
            })
        }
    }

    fun start() {
        scope.launch { settings.restore() }
        connections.start()
        watchNetwork()
        approvals.start()
        alertEngine.start()
        // An alert goes out at once; what it asks is read a moment later and then fills it in, without a second sound.
        scope.launch { dev.dickey.herdroid.notify.ApprovalAlerts.follow(approvals.all, { connections.rows.value }, { alertEngine.tracker.token(it) }, notifier::update) }
        // The home-screen widget follows the same rows as the alerts.
        dev.dickey.herdroid.widget.WidgetBus.restore(context)
        scope.launch { dev.dickey.herdroid.widget.WidgetBus.follow(context, realRows) }
        // A mute ends with its agent.
        scope.launch { mutes.tidy(machines.machines.map { ms -> ms.map { it.id }.toSet() }, connections.status) }
        // A folded parent is forgotten with its terminal.
        scope.launch { settings.tidyHelperFolds(machines.machines.map { ms -> ms.map { it.id }.toSet() }, connections.status) }
        // The foreground service runs while there is a real machine that alerts.
        scope.launch {
            combine(connections.machines, settings.alerts, settings.alertsOffMachines, WatchService::wanted).distinctUntilChanged().collect { WatchService.set(context, it) }
        }
    }
}
