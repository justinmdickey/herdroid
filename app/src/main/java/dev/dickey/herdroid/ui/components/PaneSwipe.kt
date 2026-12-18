package dev.dickey.herdroid.ui.components

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * A horizontal drag on a header steps to the neighbouring pane of the same tab: left (the finger moves left) is next (+1), right is
 * the one before (-1). A drag that stays under 48 dp does nothing, so a tap on the header is never a hop.
 */
@Composable
fun Modifier.paneSwipe(onSwipe: (Int) -> Unit): Modifier {
    val cb = rememberUpdatedState(onSwipe)
    val threshold = with(LocalDensity.current) { 48.dp.toPx() }
    return pointerInput(Unit) {
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = { if (total <= -threshold) cb.value(1) else if (total >= threshold) cb.value(-1) },
            onHorizontalDrag = { _, amount -> total += amount },
        )
    }
}