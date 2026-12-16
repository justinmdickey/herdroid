package dev.dickey.herdroid.ui.terminal

import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalViewConfiguration

/**
 * Full-screen programs (Claude Code, OpenCode, Pi, vim, less) draw on the alternate screen, which has no scrollback of its own, so
 * dragging the view scrolls nothing. This follows the program's output to learn which mode it is in, so a vertical drag can be turned
 * into what that program understands: mouse-wheel events if it asked for the mouse, PageUp / PageDown otherwise. On the normal screen
 * the terminal view's own scrollback keeps working.
 */
class ScreenModes {
    @Volatile var alternate = false; private set
    @Volatile var mouse = false; private set
    @Volatile var sgr = false; private set
    private var tail = ""

    /** The last switch of each kind wins; a sequence split across two chunks is still found. */
    fun feed(bytes: ByteArray) {
        val s = tail + String(bytes, Charsets.ISO_8859_1)
        // Everything the program set, in order: ESC [ ? n ; n h|l
        for (m in SET.findAll(s)) {
            val on = m.groupValues[2] == "h"
            for (n in m.groupValues[1].split(';')) when (n) {
                "1049", "1047", "47" -> alternate = on
                "1000", "1002", "1003" -> mouse = on
                "1006" -> sgr = on
            }
        }
        tail = s.takeLast(12)
    }

    /** Back to a plain main screen (a new attach). */
    fun reset() { alternate = false; mouse = false; sgr = false; tail = "" }

    private companion object { val SET = Regex("\u001b\\[\\?([0-9;]+)([hl])") }
}

/** What a vertical drag becomes. */
object WheelScroll {
    /** [steps] > 0 = the finger moved down = show earlier output (wheel up / PageUp). Zero steps = nothing to send. */
    fun encode(modes: ScreenModes, steps: Int, col: Int = 1, row: Int = 1): ByteArray {
        if (steps == 0) return ByteArray(0)
        val up = steps > 0
        val n = kotlin.math.abs(steps)
        val one: String = when {
            modes.mouse && modes.sgr -> "\u001b[<${if (up) 64 else 65};$col;${row}M"
            modes.mouse -> "\u001b[M" + (32 + if (up) 64 else 65).toChar() + (32 + col.coerceIn(1, 223)).toChar() + (32 + row.coerceIn(1, 223)).toChar()
            else -> if (up) "\u001b[5~" else "\u001b[6~"
        }
        return one.repeat(n).toByteArray(Charsets.ISO_8859_1)
    }

    /** A wheel notch moves a program a few lines, a Page key a whole screen: page keys come ten times less often. */
    fun stepPx(modes: ScreenModes, linePx: Float): Float = if (modes.mouse) linePx * 1.5f else linePx * 8f
}

/**
 * While [active] (the program is on the alternate screen), a one-finger vertical drag is taken before the terminal sees it and handed on
 * as steps. A press held past the long-press time is left alone so selecting text still works. Taps and horizontal drags are untouched.
 */
internal fun Modifier.altScreenScroll(active: () -> Boolean, stepPx: () -> Float, onSteps: (Int) -> Unit): Modifier = composed {
    val isActive by rememberUpdatedState(active)
    val step by rememberUpdatedState(stepPx)
    val send by rememberUpdatedState(onSteps)
    val slop = LocalViewConfiguration.current.touchSlop
    val longPress = LocalViewConfiguration.current.longPressTimeoutMillis
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val first = awaitPointerEvent(PointerEventPass.Initial)
                val down = first.changes.firstOrNull { it.pressed } ?: continue
                if (first.changes.count { it.pressed } > 1 || !isActive()) continue
                var dy = 0f; var dx = 0f; var taking = false; var carry = 0f
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed || ev.changes.count { it.pressed } > 1) break
                    val d = c.positionChange()
                    if (!taking) {
                        dx += d.x; dy += d.y
                        if (c.uptimeMillis - down.uptimeMillis >= longPress) break
                        if (kotlin.math.abs(dy) > slop && kotlin.math.abs(dy) > 2 * kotlin.math.abs(dx)) { taking = true; carry = dy }
                        else if (kotlin.math.abs(dx) > slop) break
                        else continue
                    } else carry += d.y
                    c.consume()
                    val px = step().coerceAtLeast(8f)
                    val n = (carry / px).toInt()
                    if (n != 0) { carry -= n * px; send(n) }
                }
            }
        }
    }
}
