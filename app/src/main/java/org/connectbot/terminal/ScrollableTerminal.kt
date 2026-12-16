@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package org.connectbot.terminal

import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

    internal fun attach(c: ScrollController) { controller = c }
}

@Composable
fun rememberTerminalScrollHandle(): TerminalScrollHandle = remember { TerminalScrollHandle() }

/** [Terminal] with the scroll position exposed through [scroll]. Takes only what Herdroid uses; everything else keeps termlib's defaults. */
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
    onHyperlinkClick: (String) -> Unit = {},
) {
    TerminalWithAccessibility(
        terminalEmulator = terminalEmulator,
        modifier = modifier,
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
        onHyperlinkClick = onHyperlinkClick,
        onScrollControllerAvailable = scroll::attach,
    )
}
