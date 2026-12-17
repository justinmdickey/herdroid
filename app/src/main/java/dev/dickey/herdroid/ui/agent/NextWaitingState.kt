package dev.dickey.herdroid.ui.agent

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.NextWaiting
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.Success
import dev.dickey.herdroid.ui.theme.TextPrimary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the pill says: the next agent that needs you, or that none is left. [id] tells one offer from the next. */
sealed interface NextOffer {
    val id: Long
    data class Next(override val id: Long, val ref: AgentRef, val text: String) : NextOffer
    data class AllClear(override val id: Long) : NextOffer
}

/** The line on the pill for [row]: "Next: infra · has a question". */
fun nextText(row: AgentRow): String = "Next: " + Format.displayName(row.agent) + " · " + Format.stateLabel(row.agent).replaceFirstChar { it.lowercase() }

/**
 * After Approve or Deny on any agent: offers the next one that needs you for [SHOW_MS], or "All clear". One per app, so the
 * pill follows you from a pushed screen back to the list. [rows] reads the live list; [onAnswered] hears of every answer.
 */
@Stable
class NextWaitingState(private val scope: CoroutineScope, private val rows: () -> List<AgentRow>, private val showMs: Long = SHOW_MS, private val onAnswered: (AgentRef) -> Unit = {}) {
    var offer by mutableStateOf<NextOffer?>(null)
        private set
    private var job: Job? = null
    private var counter = 0L
    private var hapticFor = 0L

    fun after(from: AgentRef) {
        onAnswered(from)
        val n = NextWaiting.pick(rows(), from)
        val id = ++counter
        offer = if (n != null) NextOffer.Next(id, n.ref, nextText(n)) else NextOffer.AllClear(id)
        job?.cancel()
        job = scope.launch { delay(showMs); if (offer?.id == id) offer = null }
    }

    fun dismiss() { job?.cancel(); offer = null }

    /** True once per offer: whichever screen shows an "All clear" first plays the soft tick, not each screen in turn. */
    fun takeHaptic(o: NextOffer): Boolean = if (hapticFor == o.id) false else { hapticFor = o.id; true }

    companion object { const val SHOW_MS = 4_000L }
}

/**
 * The pill above the composer. Tap it, or swipe it sideways, to hop to the agent; "All clear" only plays a soft tick: it never
 * navigates (a pushed screen stays where it is). Send never raises the pill; only Approve and Deny do.
 */
@Composable
fun NextPill(state: NextWaitingState, onHop: (AgentRef) -> Unit, modifier: Modifier = Modifier) {
    val o = state.offer
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(o?.id) {
        if (o is NextOffer.AllClear) {
            if (state.takeHaptic(o)) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    // Keep the last content while sliding out.
    var shown by remember { mutableStateOf<NextOffer?>(null) }
    if (o != null) shown = o
    AnimatedVisibility(o != null, modifier, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
        val s = shown
        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
            when (s) {
                is NextOffer.Next -> Row(
                    Modifier.clip(RoundedCornerShape(24.dp)).background(Raised).heightIn(min = 48.dp)
                        .pointerInput(s.id) {
                            var dx = 0f
                            detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = { if (kotlin.math.abs(dx) > 60.dp.toPx()) { state.dismiss(); onHop(s.ref) } }) { _, d -> dx += d }
                        }
                        .clickable { state.dismiss(); onHop(s.ref) }
                        .semantics { role = Role.Button; contentDescription = s.text }
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(s.text, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text("→", color = AccentText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                is NextOffer.AllClear -> Row(
                    Modifier.clip(RoundedCornerShape(24.dp)).background(Raised).heightIn(min = 48.dp).padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { Text("All clear", color = Success, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                null -> Unit
            }
        }
    }
}
