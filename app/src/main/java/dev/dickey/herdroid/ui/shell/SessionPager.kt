package dev.dickey.herdroid.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.conn.LinkState
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.agent.endedMessage
import dev.dickey.herdroid.ui.agent.sayOnList
import dev.dickey.herdroid.ui.agent.sessionEnded
import dev.dickey.herdroid.ui.components.stateColor
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.Background
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Track
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Which sessions the pager spans, and in what order. Pure, so it can be tested. */
object PagerOrder {
    private fun waiting(a: Agent) = a.state == AgentState.Blocked || a.state == AgentState.Error || a.unread

    /**
     * The live sessions in list order with the ones that need you first. [start] is always in it (a finished terminal opened from the list
     * pages alone, in front). Taken once when the pager opens: a session whose state changes later keeps its place, so pages never shuffle
     * under your thumb.
     */
    fun of(rows: List<AgentRow>, start: AgentRef): List<AgentRef> {
        val live = rows.filter { it.agent.live }
        val ordered = (live.filter { waiting(it.agent) } + live.filterNot { waiting(it.agent) }).map { it.ref }
        return if (start in ordered) ordered else listOf(start) + ordered
    }

    /** The page to land on after [current] disappeared from [before] leaving [after]: the one that took its place, else the last. */
    fun landing(before: List<AgentRef>, after: List<AgentRef>, current: AgentRef): Int {
        if (after.isEmpty()) return -1
        val i = before.indexOf(current).coerceAtLeast(0)
        return i.coerceAtMost(after.lastIndex)
    }
}

/** What a page is told about the hop it arrived by. */
class PageHop(
    /** The session the pager has settled on. */
    val current: AgentRef,
    /** The pager just moved to a new page (true for about a second) with the keyboard up: the page that arrives takes focus in its composer. */
    val focusComposer: Boolean,
    /** A page that leaves while the pager moves with the keyboard up must not close it. Read when the page leaves. */
    val keepKeyboard: () -> Boolean,
    /**
     * For a page whose content eats horizontal drags (the live terminal): a modifier that watches first, takes a quick sideways swipe for the
     * pager and leaves vertical scrolling, pinching and a long-press selection alone.
     */
    val swipe: Modifier = Modifier,
)

/**
 * The agent / terminal screen as a horizontal pager over the live sessions, waiting ones first. The hop chips under it are the page
 * indicator: they follow the drag, and a tap on one scrolls there. A soft tick marks every page that settles. Nothing here knows what a
 * page is: [page] draws one session. When the session on screen ends, the pager moves to the one beside it; when none is left it calls
 * [onEmpty].
 */
@Composable
fun SessionPager(
    start: AgentRef,
    rows: List<AgentRow>,
    onBack: (AgentRef) -> Unit,
    onEmpty: () -> Unit,
    page: @Composable (ref: AgentRef, hop: PageHop, goTo: (AgentRef) -> Boolean) -> Unit,
    showChips: Boolean = true,
) {
    val c = LocalContainer.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val status by c.connections.status.collectAsState()
    val order = remember(start) { PagerOrder.of(rows, start) }
    // Sessions seen running while the pager was open; one of those that is gone now has ended (an unseen finished one never "ends").
    val seenLive = remember(start) { mutableSetOf<AgentRef>() }
    val lastSeen = remember(start) { mutableMapOf<AgentRef, Agent>() }
    rows.forEach { if (it.agent.live) { seenLive += it.ref; lastSeen[it.ref] = it.agent } }
    var goneSet by remember(start) { mutableStateOf(emptySet<AgentRef>()) }
    val candidates = order.filter { r ->
        r !in goneSet && r in seenLive && run {
            val a = rows.firstOrNull { it.ref == r }?.agent
            c.connections.isHidden(r) || sessionEnded(a, true, status[r.machineId]?.let { it.state == LinkState.Connected && it.synced } == true, false)
        }
    }
    val pages = order.filter { it !in goneSet && it !in candidates }
    val state = rememberPagerState(initialPage = order.indexOf(start).coerceAtLeast(0), pageCount = { pages.size })
    val current = pages.getOrNull(state.currentPage)

    // A session ended: slide to its neighbour and say so (silent when you ended it yourself).
    var shownBefore by remember(start) { mutableStateOf(order) }
    LaunchedEffect(candidates.toSet()) {
        if (candidates.isEmpty()) return@LaunchedEffect
        // A row that is simply absent must stay absent for a moment (cancelled if it comes back); it is never remembered as gone.
        val absent = candidates.filter { r -> rows.none { it.ref == r } && !c.connections.isHidden(r) }
        if (absent.isNotEmpty()) delay(dev.dickey.herdroid.ui.agent.MISSING_GRACE_MS)
        val cur = shownBefore.getOrNull(state.currentPage.coerceAtMost(shownBefore.lastIndex))
        candidates.forEach { r ->
            if (r == cur && !c.connections.isHidden(r)) sayOnList(context, endedMessage(lastSeen[r]?.name ?: "Session", rows.firstOrNull { it.ref == r }?.agent?.exitCode ?: lastSeen[r]?.exitCode))
        }
        goneSet = goneSet + candidates.filter { it !in absent }   // missing never makes "gone" permanent: if it returns, its page returns
    }
    LaunchedEffect(pages) { shownBefore = pages; if (pages.isEmpty()) { delay(dev.dickey.herdroid.ui.agent.MISSING_GRACE_MS); onEmpty() } }
    if (pages.isEmpty()) return

    BackHandler { onBack(current ?: pages.first()) }

    // The keyboard: remembered when a swipe starts, so the page that arrives brings it back instead of closing it.
    val imeUp = WindowInsets.isImeVisible
    var keyboardWasUp by remember { mutableStateOf(false) }
    var switching by remember { mutableStateOf(false) }
    var hopped by remember { mutableStateOf(false) }
    val imeNow = androidx.compose.runtime.rememberUpdatedState(imeUp)
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collectLatest {
            if (it) { if (!switching) keyboardWasUp = imeNow.value; switching = true } else { delay(1_200); switching = false }
        }
    }
    LaunchedEffect(state) {
        var first = true
        snapshotFlow { state.settledPage }.collect {
            if (first) { first = false; return@collect }
            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            hopped = true; delay(900); hopped = false
        }
    }
    val hop = PageHop(pages.getOrNull(state.settledPage) ?: pages.first(), hopped && keyboardWasUp, { switching && keyboardWasUp }, Modifier.swipeOverChildren(state, scope))
    val goTo: (AgentRef) -> Boolean = { r -> val i = pages.indexOf(r); if (i >= 0) { scope.launch { state.animateScrollToPage(i) }; true } else false }

    Column(Modifier.fillMaxWidth().background(Background)) {
        HorizontalPager(state, Modifier.weight(1f), key = { pages.getOrNull(it)?.encode() ?: it }, beyondViewportPageCount = 0) { i ->
            pages.getOrNull(i)?.let { r -> page(r, hop, goTo) }
        }
        if (showChips && pages.size > 1 && !imeUp) PagerChips(pages.map { r -> rows.firstOrNull { it.ref == r } }, state.currentPage, state.currentPageOffsetFraction) { i -> scope.launch { state.animateScrollToPage(i) } }
    }
}

/**
 * A sideways swipe that starts on the terminal: the terminal's own gesture handling would take it, so this looks at the touch before
 * the children do. It claims the gesture only once it is clearly horizontal (and not a long-press selection), moves the pager with the
 * finger and settles on the nearest page, or the next one for a flick.
 */
private fun Modifier.swipeOverChildren(state: PagerState, scope: kotlinx.coroutines.CoroutineScope): Modifier = pointerInput(state) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val slop = viewConfiguration.touchSlop
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        var total = Offset.Zero
        var dragging = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val ch = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!ch.pressed) break
            if (event.changes.size > 1 && !dragging) break
            val d = ch.positionChange()
            tracker.addPosition(ch.uptimeMillis, ch.position)
            if (!dragging) {
                total += d
                if (ch.uptimeMillis - down.uptimeMillis > 450 && total.getDistance() < slop) break
                if (abs(total.y) > slop && abs(total.y) >= abs(total.x)) break
                if (abs(total.x) > slop && abs(total.x) > 2 * abs(total.y)) dragging = true
            }
            if (dragging) { ch.consume(); state.dispatchRawDelta(-d.x) }
        }
        if (dragging) {
            val v = tracker.calculateVelocity().x
            val page = state.currentPage
            val target = when {
                v < -900f -> page + 1
                v > 900f -> page - 1
                state.currentPageOffsetFraction > 0.5f -> page + 1
                state.currentPageOffsetFraction < -0.5f -> page - 1
                else -> page
            }.coerceIn(0, (state.pageCount - 1).coerceAtLeast(0))
            scope.launch { state.animateScrollToPage(target) }
        }
    }
}

/** The chips under the pager: one per session, the one you are on (or sliding to) lit in proportion to how far the page has come. */
@Composable
private fun PagerChips(rows: List<AgentRow?>, page: Int, offset: Float, onPick: (Int) -> Unit) {
    val list = rememberLazyListState()
    LaunchedEffect(page) { list.animateScrollToItem((page - 1).coerceAtLeast(0)) }
    val position = page + offset
    LazyRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), state = list, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)) {
        itemsIndexed(rows) { i, row ->
            val lit = (1f - abs(i - position)).coerceIn(0f, 1f)
            Box(
                Modifier.heightIn(min = 48.dp).clickable { onPick(i) }.semantics { role = Role.Tab; selected = lit > 0.5f; contentDescription = row?.agent?.let { Format.displayName(it) } ?: "Session" },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(Raised.copy(alpha = lit))
                        .border(1.dp, lerp(Track, Accent, lit), RoundedCornerShape(20.dp)).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(row?.let { stateColor(it.agent.state) } ?: Track))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        row?.agent?.let { Format.displayName(it) } ?: "", color = lerp(TextSecondary, TextPrimary, lit), fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp),
                    )
                }
            }
        }
    }
}
