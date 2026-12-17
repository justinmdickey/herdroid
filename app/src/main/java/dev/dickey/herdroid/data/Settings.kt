package dev.dickey.herdroid.data

import dev.dickey.herdroid.ui.theme.AccentColor
import dev.dickey.herdroid.ui.theme.AccentState
import dev.dickey.herdroid.ui.theme.TerminalLook
import dev.dickey.herdroid.ui.theme.ThemeMode
import dev.dickey.herdroid.ui.theme.ThemeState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock

const val TERM_FONT_MIN = 8
const val TERM_FONT_MAX = 24
const val TERM_FONT_DEFAULT = 12

/** App settings, saved at once. Theme and accent are applied live through [ThemeState] and [AccentState]. */
class Settings(private val kv: KeyValueStore) {
    val showAll: Flow<Boolean> = kv.flow(SHOW_ALL).map { it == "1" }

    /** Live terminal text size in sp (pinching in the terminal changes it for that visit only). */
    val terminalFontSp: Flow<Int> = kv.flow(TERM_FONT).map { it?.toIntOrNull()?.coerceIn(TERM_FONT_MIN, TERM_FONT_MAX) ?: TERM_FONT_DEFAULT }

    /** Which font the live terminal uses (an id from FontCatalog). */
    val terminalFont: Flow<String> = kv.flow(TERM_FONT_ID).map { it ?: dev.dickey.herdroid.ui.terminal.font.FontCatalog.DEFAULT_ID }

    suspend fun setTerminalFont(id: String) = kv.put(TERM_FONT_ID, id)

    suspend fun setTerminalFontSp(sp: Int) = kv.put(TERM_FONT, sp.coerceIn(TERM_FONT_MIN, TERM_FONT_MAX).toString())

    /** "Open terminals as": taking control (the default) or view only. Servers that cannot watch without owning the size always take control. */
    val terminalViewOnly: Flow<Boolean> = kv.flow(TERM_VIEW_ONLY).map { it == "1" }

    suspend fun setTerminalViewOnly(on: Boolean) = kv.put(TERM_VIEW_ONLY, if (on) "1" else null)

    /** How the live terminal is coloured. A saved value that is not one of ours reads as the app theme. */
    val terminalLook: Flow<TerminalLook> = kv.flow(TERM_LOOK).map { TerminalLook.byId(it) }

    suspend fun setTerminalLook(look: TerminalLook) = kv.put(TERM_LOOK, look.id)

    /** Show pictures programs draw in the terminal (Kitty graphics, iTerm2). On unless switched off. */
    val terminalImages: Flow<Boolean> = kv.flow(TERM_IMAGES).map { it != "0" }

    /** Show an agent's conversation as chat on the agent screen, where its transcript can be read. On unless switched off. */
    val chatView: Flow<Boolean> = kv.flow(CHAT_VIEW).map { it != "0" }

    /** The Chat/Screen choice made for one kind of agent program: null until the person has chosen. */
    fun chatChoice(program: String): Flow<Boolean?> = kv.flow(CHAT_CHOICE + program).map { it?.let { v -> v == "1" } }

    suspend fun setChatChoice(program: String, chat: Boolean) = kv.put(CHAT_CHOICE + program, if (chat) "1" else "0")

    suspend fun setChatView(on: Boolean) = kv.put(CHAT_VIEW, if (on) null else "0")

    suspend fun setTerminalImages(on: Boolean) = kv.put(TERM_IMAGES, if (on) null else "0")

    /** The agent screen's quick keys. Never saved, or saved unreadably: today's defaults. */
    val quickScreen: Flow<List<QuickKey>> = kv.flow(QUICK_SCREEN).map { QuickKeys.decode(it, QuickKeys.DEFAULT_SCREEN) }.distinctUntilChanged()

    suspend fun setQuickScreen(list: List<QuickKey>) = kv.put(QUICK_SCREEN, QuickKeys.encode(list))

    /** The live terminal's extra keys, with the same rules. */
    val quickTerminal: Flow<List<QuickKey>> = kv.flow(QUICK_TERMINAL).map { QuickKeys.decode(it, QuickKeys.DEFAULT_TERMINAL) }.distinctUntilChanged()

    suspend fun setQuickTerminal(list: List<QuickKey>) = kv.put(QUICK_TERMINAL, QuickKeys.encode(list))

    private val quickLock = kotlinx.coroutines.sync.Mutex()

    /**
     * [change] on the list the settings hold, under a lock: two fast taps each see the last result, never the list the screen showed.
     * [fallback] is what an unsaved list reads as (the default of today).
     */
    private suspend fun editQuick(slot: String, fallback: List<QuickKey>, change: (List<QuickKey>) -> List<QuickKey>) = quickLock.withLock {
        kv.put(slot, QuickKeys.encode(change(QuickKeys.decode(kv.get(slot), fallback))))
    }

    suspend fun editQuickScreen(change: (List<QuickKey>) -> List<QuickKey>) = editQuick(QUICK_SCREEN, QuickKeys.DEFAULT_SCREEN, change)

    suspend fun editQuickTerminal(change: (List<QuickKey>) -> List<QuickKey>) = editQuick(QUICK_TERMINAL, QuickKeys.DEFAULT_TERMINAL, change)

    /** Reset: the saved value goes away, the default shows. */
    suspend fun clearQuickScreen() = kv.put(QUICK_SCREEN, null)

    suspend fun clearQuickTerminal() = kv.put(QUICK_TERMINAL, null)

    /** The one-time note that taking control resizes the session on the desktop too. */
    val resizeNoticeSeen: Flow<Boolean> = kv.flow(RESIZE_NOTICE).map { it == "1" }

    suspend fun setResizeNoticeSeen() = kv.put(RESIZE_NOTICE, "1")

    /** How the Agents list is ordered. Priority unless Grouped was chosen. */
    val sortMode: Flow<dev.dickey.herdroid.backend.SortMode> = kv.flow(SORT_MODE).map { when (it) { "grouped" -> dev.dickey.herdroid.backend.SortMode.Grouped; "folder" -> dev.dickey.herdroid.backend.SortMode.Folder; else -> dev.dickey.herdroid.backend.SortMode.Priority } }

    suspend fun setSortMode(m: dev.dickey.herdroid.backend.SortMode) = kv.put(SORT_MODE, when (m) { dev.dickey.herdroid.backend.SortMode.Grouped -> "grouped"; dev.dickey.herdroid.backend.SortMode.Folder -> "folder"; else -> null })

    suspend fun setShowAll(on: Boolean) = kv.put(SHOW_ALL, if (on) "1" else null)

    /** Alerts for agents that need you, and the background service that makes them possible. On unless switched off. */
    val alerts: Flow<Boolean> = kv.flow(ALERTS).map { it != "0" }

    suspend fun setAlerts(on: Boolean) = kv.put(ALERTS, if (on) null else "0")

    /** The machines whose agents make no alerts (ids). Kept apart from the machine itself: changing that would reconnect it. */
    val alertsOffMachines: Flow<Set<String>> = kv.flow(ALERTS_OFF_MACHINES).map { it.orEmpty().split('\n').filter { id -> id.isNotBlank() }.toSet() }.distinctUntilChanged()

    suspend fun setMachineAlerts(machineId: String, on: Boolean) {
        val off = alertsOffMachines.first()
        kv.put(ALERTS_OFF_MACHINES, (if (on) off - machineId else off + machineId).joinToString("\n").ifEmpty { null })
    }

    /** Also alert when an agent is done. Off unless switched on. */
    val alertsDone: Flow<Boolean> = kv.flow(ALERTS_DONE).map { it == "1" }

    suspend fun setAlertsDone(on: Boolean) = kv.put(ALERTS_DONE, if (on) "1" else null)

    /** Show the agent's name, machine and question on the lock screen. On unless switched off; off = notifications say only "An agent needs you" until unlock. */
    val alertsDetails: Flow<Boolean> = kv.flow(ALERTS_DETAILS).map { it != "0" }

    suspend fun setAlertsDetails(on: Boolean) = kv.put(ALERTS_DETAILS, if (on) null else "0")

    /** True once the notification permission has been asked for, so the app asks once on its own and then only on the user's tap. */
    suspend fun notificationsAsked(): Boolean = kv.get(NOTIF_ASKED) == "1"

    suspend fun setNotificationsAsked() = kv.put(NOTIF_ASKED, "1")

    /** Parents whose helpers the user folded (keys from [dev.dickey.herdroid.backend.AgentRef.encode]). Everything else is open. One set for every list. */
    val foldedHelpers: Flow<Set<String>> = kv.flow(FOLDED_HELPERS).map { it.orEmpty().lines().filter { l -> l.isNotBlank() }.toSet() }.distinctUntilChanged()

    suspend fun toggleHelperFold(key: String) = editFolds { if (key in it) it - key else it + key }

    /**
     * Forgets the folds of terminals that are gone, for as long as the caller collects: the machine was removed, or its own list says the
     * terminal is not running ([dev.dickey.herdroid.notify.Mutes.gone]). A machine out of reach forgets nothing, and a later agent that
     * gets the same address starts open. [machines] must not start with a made-up empty list.
     */
    suspend fun tidyHelperFolds(machines: Flow<Set<String>>, status: Flow<Map<String, dev.dickey.herdroid.conn.MachineStatus>>) =
        kotlinx.coroutines.flow.combine(foldedHelpers, machines, status) { keys, ids, st ->
            keys.filter { k -> dev.dickey.herdroid.backend.AgentRef.decode(k)?.let { dev.dickey.herdroid.notify.Mutes.gone(it, ids, st) } ?: true }
        }.collect { gone -> if (gone.isNotEmpty()) editFolds { it - gone.toSet() } }

    private val foldLock = kotlinx.coroutines.sync.Mutex()

    private suspend fun editFolds(change: (Set<String>) -> Set<String>) = foldLock.withLock {
        val now = kv.get(FOLDED_HELPERS).orEmpty().lines().filter { it.isNotBlank() }.toSet()
        kv.put(FOLDED_HELPERS, change(now).joinToString("\n").ifEmpty { null })
    }

    /** Called once at startup, before the first frame, so the saved theme and accent are already live. */
    suspend fun restore() {
        ThemeState.set(ThemeMode.byName(kv.get(THEME)))
        AccentState.set(AccentColor.byName(kv.get(ACCENT)))
    }

    suspend fun saveTheme(mode: ThemeMode) {
        kv.put(THEME, mode.label)
        ThemeState.set(mode)
    }

    suspend fun saveAccent(argb: Int) {
        kv.put(ACCENT, AccentColor.nameOf(argb))
        AccentState.set(argb)
    }

    /** The machine the launcher preselects: the one a session was last started on. */
    suspend fun lastLaunchMachine(): String? = kv.get(LAUNCH_MACHINE)

    /** What the launcher remembers for one machine: the command last started (blank = shell) and its recent folders, newest first. */
    suspend fun launchMemory(machineId: String): LaunchMemory =
        LaunchMemory(
            kv.get(LAUNCH_WHAT + machineId).orEmpty(), kv.get(LAUNCH_DIRS + machineId).orEmpty().split('\n').filter { it.isNotBlank() },
            AgentUse.decode(kv.get(LAUNCH_USES + machineId)), kv.get(LAUNCH_PINS + machineId).orEmpty().split('\n').filter { it.isNotBlank() },
        )

    /** Pins or unpins a folder for one machine: pinned folders lead the list in the New session sheet. */
    suspend fun setPinned(machineId: String, dir: String, pinned: Boolean) {
        val d = dir.trim().trimEnd('/').ifEmpty { return }
        val now = launchMemory(machineId).pins.filter { it != d }
        kv.put(LAUNCH_PINS + machineId, (if (pinned) now + d else now).joinToString("\n").ifEmpty { null })
    }

    suspend fun rememberLaunch(machineId: String, what: String, dir: String) {
        kv.put(LAUNCH_MACHINE, machineId)
        kv.put(LAUNCH_WHAT + machineId, what.ifBlank { null })
        val dirs = Recents.push(launchMemory(machineId).dirs, dir)
        kv.put(LAUNCH_DIRS + machineId, dirs.joinToString("\n").ifEmpty { null })
        if (what.isNotBlank()) kv.put(LAUNCH_USES + machineId, AgentUse.encode(AgentUse.bump(AgentUse.decode(kv.get(LAUNCH_USES + machineId)), what)).ifEmpty { null })
    }

    /** The view the user last had of one session (key = the encoded machine + terminal id); null for a session never opened. */
    suspend fun sessionView(ref: String): SessionView? = SessionView.of(kv.get(VIEW + ref))

    suspend fun setSessionView(ref: String, view: SessionView) { kv.put(VIEW + ref, view.key) }

    private companion object {
        const val VIEW = "view:"
        const val CHAT_VIEW = "chat_view"
        const val CHAT_CHOICE = "chat_choice:"
        const val LAUNCH_MACHINE = "launch_machine"
        const val LAUNCH_WHAT = "launch_what:"
        const val LAUNCH_DIRS = "launch_dirs:"
        const val LAUNCH_USES = "launch_uses:"
        const val LAUNCH_PINS = "launch_pins:"
        const val THEME = "theme"
        const val ACCENT = "accent"
        const val SHOW_ALL = "show_all"
        const val ALERTS = "alerts"
        const val ALERTS_OFF_MACHINES = "alerts_off_machines"
        const val ALERTS_DONE = "alerts_done"
        const val ALERTS_DETAILS = "alerts_details"
        const val NOTIF_ASKED = "notif_asked"
        const val TERM_FONT = "terminal_font_sp"
        const val TERM_FONT_ID = "terminal_font_id"
        const val SORT_MODE = "sort_mode"
        const val TERM_VIEW_ONLY = "terminal_view_only"
        const val TERM_IMAGES = "terminal_images"
        const val TERM_LOOK = "terminal_look"
        const val RESIZE_NOTICE = "resize_notice_seen"
        const val QUICK_SCREEN = "quick_screen_keys"
        const val QUICK_TERMINAL = "quick_terminal_keys"
        const val FOLDED_HELPERS = "folded_helpers"
    }
}

/** What the New session sheet remembers about one machine. */
data class LaunchMemory(val what: String = "", val dirs: List<String> = emptyList(), val uses: Map<String, Int> = emptyMap(), val pins: List<String> = emptyList())
