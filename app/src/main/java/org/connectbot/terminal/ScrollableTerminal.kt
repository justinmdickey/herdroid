@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package org.connectbot.terminal

import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.TextUnit

/**
 * A window onto termlib's scroll position. termlib 0.4.0 keeps its scroll controller `internal` and the public `Terminal()` passes
 * it nothing, so the app cannot ask "am I scrolled up?" or say "go back to live". This file sits in termlib's own package and calls
 * the one internal entry point that does hand the controller out (`TerminalWithAccessibility`), at compile time, with no reflection.
 * It is pinned to termlib 0.4.0: when the library is bumped this file either still compiles or fails loudly, never at run time.
 */
@Stable
class TerminalScrollHandle {
    private var controller by mutableStateOf<ScrollController?>(null)

    /** True while the view shows earlier output instead of the live screen. Reading it in composition recomposes when it changes. */
    val scrolledUp: Boolean get() = (controller?.scrollbackPosition ?: 0) > 0

    /** Snap back to the live screen. */
    fun jumpToBottom() { controller?.scrollToBottom() }

    /** How many lines up the view is. */
    internal val back: Int get() = controller?.scrollbackPosition ?: 0

    /** The lines of history the view knows of; -1 while there is no view. */
    internal val history: Int get() = controller?.maxScrollback ?: -1

    /** Counts the views this was attached to: a new one (another text size) starts at the newest line. */
    internal var views by mutableIntStateOf(0); private set

    internal fun scrollTo(back: Int) { controller?.let { if (back != it.scrollbackPosition) it.scrollBy(back - it.scrollbackPosition) } }

    internal fun attach(c: ScrollController) { if (controller == null) views++; controller = c }
    internal fun detach() { controller = null }
}

@Composable
fun rememberTerminalScrollHandle(): TerminalScrollHandle = remember { TerminalScrollHandle() }

/**
 * [Terminal] with the scroll position exposed through [scroll] and the cell under a tap through [cells]. [onTap] gets the row and column
 * of a tap that termlib took for nothing else (no scroll, no selection, none to clear). [marks] are drawn over the text. Takes only what Herdroid uses; everything else keeps termlib's defaults.
 */
@Composable
fun ScrollableTerminal(
    terminalEmulator: TerminalEmulator,
    scroll: TerminalScrollHandle,
    modifier: Modifier = Modifier,
    typeface: Typeface = Typeface.MONOSPACE,
    initialFontSize: TextUnit,
    minFontSize: TextUnit,
    maxFontSize: TextUnit,
    backgroundColor: Color,
    foregroundColor: Color,
    selectionBackgroundColor: Color = Color.Unspecified,
    keyboardEnabled: Boolean = false,
    showSoftKeyboard: Boolean = true,
    modifierManager: ModifierManager? = null,
    onSelectionControllerAvailable: ((SelectionController) -> Unit)? = null,
    cells: TerminalCells = remember { TerminalCells() },
    onTap: (row: Int, col: Int) -> Unit = { _, _ -> },
    onLink: (String) -> Unit = {},
    marks: () -> TerminalMarks? = { null },
) {
    val sizePx = with(LocalDensity.current) { initialFontSize.toPx() }
    remember(terminalEmulator, typeface, sizePx, cells) { cells.attach(terminalEmulator, typeface, sizePx) }
    DisposableEffect(scroll) { onDispose { scroll.detach() } }
    val tapped = { cells.at(cells.down.x, cells.down.y, scroll.back)?.let { (row, col) -> onTap(row, col) }; Unit }
    TerminalWithAccessibility(
        terminalEmulator = terminalEmulator,
        // termlib does not say where a tap was: note every finger that comes down, without taking it.
        modifier = modifier.terminalMarks(cells, scroll, marks).pointerInput(cells) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.changedToDownIgnoreConsumed() }?.let { cells.down = it.position }
            }
        },
        typeface = typeface,
        initialFontSize = initialFontSize,
        minFontSize = minFontSize,
        maxFontSize = maxFontSize,
        backgroundColor = backgroundColor,
        foregroundColor = foregroundColor,
        selectionBackgroundColor = selectionBackgroundColor,
        keyboardEnabled = keyboardEnabled,
        showSoftKeyboard = showSoftKeyboard,
        modifierManager = modifierManager,
        onSelectionControllerAvailable = onSelectionControllerAvailable,
        onTerminalTap = tapped,
        // A screen reader opens a link without a finger on it.
        onHyperlinkClick = { url -> if (cells.linkUnderFinger(scroll) == url) tapped() else onLink(url) },
        onScrollControllerAvailable = scroll::attach,
    )
}
