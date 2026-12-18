package dev.dickey.herdroid.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The placeholder ink of a vector icon: always tinted at the call site, so it never shows as black. */
val IconInk = Color(0xFF000000)

/** Line icons on a 24 grid: 2 px stroke, round caps and joins, no fill (the three-dot menu is solid). */
object HerdroidIcons {
    private fun build(path: String, filled: Boolean, strokeWidth: Float): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = addPathNodes(path),
                fill = if (filled) SolidColor(IconInk) else null,
                stroke = if (filled) null else SolidColor(IconInk),
                strokeLineWidth = strokeWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()

    private fun line(path: String, strokeWidth: Float = 2f) = build(path, filled = false, strokeWidth = strokeWidth)
    private fun solid(path: String) = build(path, filled = true, strokeWidth = 0f)

    /** A tray: the Agents tab. */
    val Agents = line("M3 13l3-8h12l3 8v6a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1zM3 13h5l1 3h6l1-3h5")
    /** Four corners pointing out: open the reply in a full-height editor. */
    val Expand = line("M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5")
    /** Two stacked servers: the Machines tab. */
    /** A folder: one space. */
    val Folder = line("M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z")
    /** Two stacked tiles: the Spaces tab. */
    val File = line("M6 3h8l5 5v13H6zM14 3v5h5")
    val Link = line("M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1")
    val Spaces = line("M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z")
    /** An arrow out of a box: move to another space. */
    val Move = line("M5 12h14M13 6l6 6-6 6")
    val Machines = line("M4 4h16v6H4zM4 14h16v6H4zM8 7h.01M8 17h.01", strokeWidth = 2f)
    val Settings = line(
        "M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6z" +
            "M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21" +
            "a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1" +
            "a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1" +
            "a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5" +
            " 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21" +
            "a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z",
    )
    val Back = line("M15 5l-7 7 7 7")
    val ChevronRight = line("M9 5l7 7-7 7")
    val ChevronDown = line("M6 9l6 6 6-6")
    val ChevronUp = line("M6 15l6-6 6 6")
    val Close = line("M6 6l12 12M18 6L6 18")
    /** A bin with a lid: delete. */
    val Trash = line("M4 7h16M9 7V5a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v2M6 7l1 13h10l1-13M10 11v6M14 11v6")
    val Plus = line("M12 5v14M5 12h14")
    val Check = line("M5 12.5l4.5 4.5L19 7.5", strokeWidth = 2.4f)
    val Refresh = line("M21 12a9 9 0 1 1-3-6.7L21 8M21 3v5h-5")
    val Send = line("M22 2L11 13M22 2l-7 20-4-9-9-4z")
    val ArrowUp = line("M12 19V5M5 12l7-7 7 7")
    val ArrowDown = line("M12 5v14M19 12l-7 7-7-7")
    val ArrowLeft = line("M19 12H5M12 19l-7-7 7-7")
    val ArrowRight = line("M5 12h14M12 5l7 7-7 7")
    val Copy = line("M9 9h11v11H9zM5 15H4V4h11v1")
    val Share = line("M4 12v8h16v-8M12 3v13M7 8l5-5 5 5")
    /** A prompt in a window: the live terminal entry. */
    val Terminal = line("M4 5h16v14H4zM7 10l3 2-3 2M12 15h4")
    val Chat = line("M21 12a8 8 0 0 1-11.6 7.1L4 20l1.1-4.4A8 8 0 1 1 21 12z")
    val Text = line("M4 6h16M4 12h16M4 18h10")
    /** A filled square: stop the agent's turn. */
    val Stop = solid("M7 7h10v10H7z")
    /** A keyboard: type straight into the terminal. */
    val Keyboard = line("M3 6h18v12H3zM7 10h.01M11 10h.01M15 10h.01M7 14h10", strokeWidth = 2f)
    /** A microphone: dictate into the composer. */
    val Mic = line("M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3zM6 11a6 6 0 0 0 12 0M12 17v4")
    /** A paperclip: attach a photo or file. */
    val Attach = line("M21.44 11.05l-9.19 9.19a6 6 0 0 1-8.49-8.49l9.19-9.19a4 4 0 0 1 5.66 5.66l-9.2 9.19a2 2 0 0 1-2.83-2.83l8.49-8.48")
    /** An eye: watching without controlling. */
    val Eye = line("M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12zM12 9.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5z")
    /** Four keycaps: the quick-keys row. */
    val Keys = line("M4 5h7v6H4zM13 5h7v6h-7zM4 13h7v6H4zM13 13h7v6h-7z", strokeWidth = 2f)
    /** A plus over a minus: what changed in the files. */
    val Changes = line("M12 4v10M7 9h10M7 19h10")
    /** A trunk with a branch leaving it: the worktrees of a repository. */
    val Worktree = line("M6 4v16M6 14h6a4 4 0 0 0 4-4V4")
    val Search = line("M11 4a7 7 0 1 0 0 14 7 7 0 0 0 0-14zM20 20l-4-4")
    val Alert = line("M12 3L2 20h20zM12 10v4.5M12 17.5h.01")
    val Sort = line("M4 7h16M7 12h10M10 17h4")
    /** A pushpin: pin a session to the top. */
    val Pin = line("M9 4h6l-1 6 3 3H7l3-3zM12 13v7")
    /** A pencil: rename. */
    val Pencil = line("M4 20l1-4L16 5l3 3L8 19zM14 7l3 3")
    /** A bell, and one crossed out: alerts of one agent. */
    val Bell = line("M6 9a6 6 0 0 1 12 0c0 6 2 7 2 7H4s2-1 2-7M10 20a2 2 0 0 0 4 0")
    val BellOff = line("M6 9a6 6 0 0 1 12 0c0 6 2 7 2 7H4s2-1 2-7M10 20a2 2 0 0 0 4 0M3 3l18 18")
    /** A circle with a dot: mark unread. */
    val Unread = line("M12 4a8 8 0 1 0 0 16 8 8 0 0 0 0-16zM12 10.5a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3z")
    val More = solid(
        "M12 3.4a1.6 1.6 0 1 0 0 3.2 1.6 1.6 0 0 0 0-3.2zM12 10.4a1.6 1.6 0 1 0 0 3.2 1.6 1.6 0 0 0 0-3.2z" +
            "M12 17.4a1.6 1.6 0 1 0 0 3.2 1.6 1.6 0 0 0 0-3.2z",
    )
}
