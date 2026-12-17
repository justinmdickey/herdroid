package dev.dickey.herdroid.ui.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.data.TERM_FONT_DEFAULT
import dev.dickey.herdroid.data.TERM_FONT_MAX
import dev.dickey.herdroid.data.TERM_FONT_MIN
import dev.dickey.herdroid.ui.approval.approveShown
import dev.dickey.herdroid.ui.approval.choose
import dev.dickey.herdroid.ui.approval.denyShown
import dev.dickey.herdroid.ui.theme.TerminalPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import org.connectbot.terminal.ModifierManager
import org.connectbot.terminal.SelectionController
import org.connectbot.terminal.ScrollableTerminal
import org.connectbot.terminal.rememberTerminalScrollHandle
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.TerminalEmulatorFactory
import org.connectbot.terminal.VTermKey

private const val CTRL = 4 // libvterm's VTERM_MOD_CTRL

/** The full-screen live terminal of one agent: attaches at the view's cell size and keeps it in step. */
@Composable
fun TerminalRoute(ref: AgentRef, onBack: () -> Unit, onAgentScreen: (() -> Unit)? = null, onHop: (AgentRef, Boolean) -> Unit = { _, _ -> }, focusComposer: Boolean = false, onEnded: (String) -> Unit = {}, onNext: (AgentRef) -> Unit = {}, inPager: Boolean = false, keepKeyboard: () -> Boolean = { false }) {
    dev.dickey.herdroid.ui.agent.LeaveWhenSessionEnds(ref, onEnded)
    val c = LocalContainer.current
    val hopping = remember { booleanArrayOf(false) }
    var composerFocused by remember { mutableStateOf(false) }
    dev.dickey.herdroid.ui.components.HideKeyboardOnLeave { hopping[0] || keepKeyboard() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rows by c.connections.rows.collectAsState()
    val row = rows.firstOrNull { it.ref == ref }
    dev.dickey.herdroid.ui.agent.MarkSeenWhileShown(ref)
    val fontSp by c.settings.terminalFontSp.collectAsState(initial = TERM_FONT_DEFAULT)

    var ctrl by remember { mutableStateOf(false) }
    // Opens taking control unless Settings says "View only" (and only where the server can watch without owning the size).
    // Taking control resizes the session to this phone for everyone attached; the bar says so once. The switch re-attaches.
    val startViewOnly = remember { runBlocking { c.settings.terminalViewOnly.first() } }
    var control by rememberSaveable { mutableStateOf(!startViewOnly) }
    val noticeSeen by c.settings.resizeNoticeSeen.collectAsState(initial = true)
    val actions = remember(ref) { dev.dickey.herdroid.ui.agent.AgentActions({ c.connections.backend(ref.machineId) }, ref.agentId) }
    val canView = c.connections.backend(ref.machineId)?.canView(ref.agentId) == true
    val scrollHandle = rememberTerminalScrollHandle()
    // The reply is shared with the agent screen: one draft per agent, one send path (terminal.send / pane.send_input) and its guard.
    val reply = dev.dickey.herdroid.ui.agent.rememberReplyState(ref, actions, { row?.agent?.state == dev.dickey.herdroid.backend.AgentState.Blocked })
    var composing by rememberSaveable(ref) { mutableStateOf(false) }
    // The slash picker: only for programs that take slash commands, and only while "/word" is being typed.
    val slashProgram = row?.agent?.programKind
    val slashCwd = row?.agent?.cwd.orEmpty()
    val slashQuery = if (dev.dickey.herdroid.backend.SlashCommands.supports(slashProgram)) dev.dickey.herdroid.backend.SlashCommands.query(reply.draft) else null
    var slashTick by remember { mutableStateOf(0) }
    LaunchedEffect(slashQuery != null, ref, slashProgram, slashCwd) { if (slashQuery != null && c.slash.load(ref.machineId, slashProgram, slashCwd)) slashTick++ }
    val slashItems = remember(slashQuery, slashTick, slashProgram, slashCwd) { slashQuery?.let { dev.dickey.herdroid.backend.SlashCommands.filter(c.slash.now(ref.machineId, slashProgram, slashCwd), it) }.orEmpty() }
    val voice = dev.dickey.herdroid.voice.rememberVoiceInput(onSend = { reply.send(false) }) { t -> reply.onDraft(dev.dickey.herdroid.voice.insertDictation(reply.draft, t)) }
    val attach = rememberAttach(ref.machineId) { path -> reply.onDraft(dev.dickey.herdroid.attach.Attachment.insertPath(reply.draft, path)) }
    var keysShown by rememberSaveable { mutableStateOf(true) }
    var typeInTerminal by rememberSaveable { mutableStateOf(false) }
    val pasteMode = remember { BracketedPaste.Mode() }
    val screenModes = remember { ScreenModes() }
    val imagesOn by c.settings.terminalImages.collectAsState(initial = true)
    val density = androidx.compose.ui.platform.LocalDensity.current
    var selection by remember { mutableStateOf<SelectionController?>(null) }
    val holder = remember { arrayOfNulls<TerminalPump>(1) }
    val modifiers = remember {
        object : ModifierManager {
            override fun isCtrlActive() = ctrl
            override fun isAltActive() = false
            override fun isShiftActive() = false
            override fun clearTransients() { ctrl = false }
        }
    }
    val emulator: TerminalEmulator = remember {
        TerminalEmulatorFactory.create(
            initialRows = 24, initialCols = 80,
            defaultForeground = Color(TerminalPalette.FOREGROUND), defaultBackground = Color(TerminalPalette.BACKGROUND),
            onKeyboardInput = { holder[0]?.write(it) },
            onResize = { d -> holder[0]?.onSize(d.columns, d.rows) },
            onClipboardCopy = { copyToClipboard(context, it) },
            inlineImages = TerminalImages.policy(imagesOn),
        ).also { it.applyColorScheme(TerminalPalette.ANSI, TerminalPalette.FOREGROUND, TerminalPalette.BACKGROUND) }
    }
    // The switch in Settings applies to a terminal that is already open.
    LaunchedEffect(imagesOn) { emulator.setInlineImages(TerminalImages.policy(imagesOn)) }
    val fontId by c.settings.terminalFont.collectAsState(initial = dev.dickey.herdroid.ui.terminal.font.FontCatalog.DEFAULT_ID)
    val symbolsTypeface = remember(fontId) { c.fonts.typeface(context, dev.dickey.herdroid.ui.terminal.font.FontCatalog.byId(fontId), symbolsFamily(context)) }
    val pump = remember {
        TerminalPump(
            scope,
            open = { cols, rws ->
                val b = c.connections.backend(ref.machineId) ?: throw LinkLost("Not connected")
                b.attach(ref.agentId, cols, rws, control = control || !b.canView(ref.agentId))
            },
            sink = { pasteMode.feed(it); screenModes.feed(it); runCatching { emulator.writeInput(ReplayFix.patch(it)) } },
            stillAlive = { c.connections.rows.value.firstOrNull { it.ref == ref }?.agent?.live == true },
        ).also { holder[0] = it }
    }
    DisposableEffect(Unit) { onDispose { holder[0] = null; pump.close(); runCatching { emulator.close() } } }
    // If the view never reports a size (it normally does on first layout), attach at what the emulator has.
    LaunchedEffect(Unit) { delay(1_500); emulator.dimensions.let { pump.onSize(it.columns, it.rows) } }
    val state by pump.state.collectAsState()

    // Typing from the extra keys goes round termlib's own key handler, so snap back to live ourselves, as typing on the keyboard does.
    fun press(key: Int) { scrollHandle.jumpToBottom(); emulator.dispatchKey(if (ctrl) CTRL else 0, key); ctrl = false }
    fun typeChar(ch: Char) { scrollHandle.jumpToBottom(); emulator.dispatchCharacter(if (ctrl) CTRL else 0, ch.code); ctrl = false }

    fun paste() {
        val text = dev.dickey.herdroid.ui.agent.clipboardText(context) ?: return
        scrollHandle.jumpToBottom(); ctrl = false
        holder[0]?.write(BracketedPaste.encode(text, pasteMode.on))
    }
    var stage by remember(ref) { mutableStateOf<dev.dickey.herdroid.ui.agent.SessionStage?>(null) }
    row?.let { dev.dickey.herdroid.ui.agent.SessionActionDialogs(it, stage, { s -> stage = s }, onEnded = onBack) }
    if (composing) dev.dickey.herdroid.ui.agent.ComposeSheet(row?.agent?.let { Format.displayName(it) } ?: "Reply", reply, state == TermState.Live, onClose = { composing = false })

    val approvals by c.approvals.all.collectAsState()
    val asks = approvals[ref]
    val waiting = row?.agent?.state == dev.dickey.herdroid.backend.AgentState.Blocked
    LaunchedEffect(ref, waiting) { if (waiting) c.approvals.watch(ref) }
    // An answer that did not go out says so, with the reason.
    fun answer(send: suspend () -> dev.dickey.herdroid.ui.agent.ActionResult) {
        scope.launch { val r = send(); if (r.ok) c.next.after(ref) else { dev.dickey.herdroid.ui.agent.toastOnMain(context, r.notice ?: "Could not answer"); c.approvals.refresh(ref) } }
    }

    TerminalContent(
        TerminalUi(row?.agent?.let { Format.displayName(it) } ?: "Terminal", row?.machineName, state, ctrl, fontSp, canCopy = true, viewOnly = canView && !control, canSwitch = canView, agent = row?.agent, showResizeNotice = control && !noticeSeen, scrolledUp = scrollHandle.scrolledUp, hasDraft = reply.draft.isNotBlank(), approval = asks,
            composer = ComposerUi(
                draft = reply.draft, connected = state == TermState.Live, working = row?.agent?.state == dev.dickey.herdroid.backend.AgentState.Working,
                sending = reply.sending, notice = reply.notice ?: voice.error ?: attach.ui.error, needsForce = reply.needsForce, keysShown = keysShown, typeInTerminal = typeInTerminal,
                chips = if (inPager) emptyList() else hopChips(rows), current = ref, focusOnOpen = focusComposer, slash = slashItems,
            ),
        ),
        TerminalCallbacks(
            onBack = onBack,
            onKey = { k ->
                when (k) {
                    ExtraKey.Esc -> press(VTermKey.ESCAPE)
                    ExtraKey.Tab -> press(VTermKey.TAB)
                    ExtraKey.Ctrl -> ctrl = !ctrl
                    ExtraKey.Left -> press(VTermKey.LEFT)
                    ExtraKey.Down -> press(VTermKey.DOWN)
                    ExtraKey.Up -> press(VTermKey.UP)
                    ExtraKey.Right -> press(VTermKey.RIGHT)
                    ExtraKey.Paste -> paste()
                    ExtraKey.One -> typeChar('1')
                    ExtraKey.Two -> typeChar('2')
                    ExtraKey.Three -> typeChar('3')
                    ExtraKey.Enter -> press(VTermKey.ENTER)
                }
            },
            onCopy = {
                val sel = selection
                val text = runCatching { sel?.copySelection() }.getOrNull().orEmpty()
                if (text.isNotEmpty()) { copyToClipboard(context, text); sel?.clearSelection() } else sel?.startSelection()
            },
            onSmaller = { scope.launch { c.settings.setTerminalFontSp((fontSp - 1).coerceAtLeast(TERM_FONT_MIN)) } },
            onLarger = { scope.launch { c.settings.setTerminalFontSp((fontSp + 1).coerceAtMost(TERM_FONT_MAX)) } },
            onReconnect = { pump.reconnect() },
            onTakeControl = { control = true; pump.reconnect() },
            onViewOnly = { control = false; pump.reconnect() },
            onApprove = { answer { actions.approveShown(asks, row?.agent) } },
            onDeny = { answer { actions.denyShown(asks, row?.agent) } },
            onChoose = { o -> if (asks != null) answer { actions.choose(asks, o) } },
            onDismissNotice = { scope.launch { c.settings.setResizeNoticeSeen() } },
            onAgentScreen = onAgentScreen,
            onRename = if (row != null) ({ stage = dev.dickey.herdroid.ui.agent.SessionStage.Rename }) else null,
            onEnd = if (row != null) ({ stage = dev.dickey.herdroid.ui.agent.SessionStage.End }) else null,
            onJumpToBottom = { scrollHandle.jumpToBottom() },
            altScreen = { screenModes.alternate },
            scrollStepPx = { WheelScroll.stepPx(screenModes, with(density) { (fontSp * 1.4f).sp.toPx() }) },
            onScrollSteps = { n -> val d = emulator.dimensions; holder[0]?.write(WheelScroll.encode(screenModes, n, d.columns / 2 + 1, d.rows / 2 + 1)) },
            onCompose = { composing = true },
            composer = ComposerCallbacks(
                onDraft = reply::onDraft, onSend = { reply.send(false) }, onSendAnyway = { reply.send(true) }, onStop = reply::stop,
                onDismissNotice = { reply.dismissNotice(); voice.dismissError(); attach.dismissError() }, attachSlot = { AttachButton(attach.ui, state == TermState.Live, attach.onTap) }, micSlot = { dev.dickey.herdroid.voice.MicButton(voice.ui, state == TermState.Live, voice.onHoldStart, voice.onHoldEnd, voice.onTap) },
                onToggleKeys = { keysShown = !keysShown }, onToggleTyping = { typeInTerminal = !typeInTerminal }, onHop = { hopping[0] = true; onHop(it, composerFocused) }, onFocusChange = { composerFocused = it },
                onPickSlash = { reply.onDraft(dev.dickey.herdroid.backend.SlashCommands.insert(it)) },
            ),
        ),
        pill = { dev.dickey.herdroid.ui.agent.NextPill(c.next, onNext) },
    ) {
        // Pinching inside the view zooms for this visit; A- / A+ above is the saved setting.
        key(fontSp, fontId) {
            ScrollableTerminal(
                terminalEmulator = emulator,
                scroll = scrollHandle,
                modifier = Modifier,
                typeface = symbolsTypeface,
                initialFontSize = fontSp.sp,
                minFontSize = 6.sp,
                maxFontSize = 32.sp,
                backgroundColor = Color(TerminalPalette.BACKGROUND),
                foregroundColor = Color(TerminalPalette.FOREGROUND),
                selectionBackgroundColor = Color(TerminalPalette.SELECTION),
                keyboardEnabled = typeInTerminal && !(canView && !control),
                showSoftKeyboard = typeInTerminal && !(canView && !control),
                modifierManager = modifiers,
                onSelectionControllerAvailable = { selection = it },
                onHyperlinkClick = {},
            )
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("terminal", text))
}

/**
 * The system monospace font with Symbols Nerd Font Mono ahead of it, so Powerline and Nerd Font icons draw instead of empty boxes.
 * The symbols font only has private-use glyphs; every letter still comes from the system font. Falls back to plain monospace if the font cannot be built.
 */
internal fun symbolsFamily(context: Context): android.graphics.fonts.FontFamily? = runCatching {
    android.graphics.fonts.FontFamily.Builder(android.graphics.fonts.Font.Builder(context.resources, dev.dickey.herdroid.R.font.symbols_nerd_font_mono).build()).build()
}.getOrNull()

internal fun symbolsFallbackTypeface(context: Context): android.graphics.Typeface = runCatching {
    val font = android.graphics.fonts.Font.Builder(context.resources, dev.dickey.herdroid.R.font.symbols_nerd_font_mono).build()
    val family = android.graphics.fonts.FontFamily.Builder(font).build()
    android.graphics.Typeface.CustomFallbackBuilder(family).setSystemFallback("monospace").build()
}.getOrDefault(android.graphics.Typeface.MONOSPACE)
