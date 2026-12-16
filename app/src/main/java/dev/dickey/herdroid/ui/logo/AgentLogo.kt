package dev.dickey.herdroid.ui.logo

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.BrandColors
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.Info
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.Track
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.Warning

/** Screenshot tests turn the spinning ring off: an endless animation never lets a Compose test go idle. */
val LocalLogoMotion = staticCompositionLocalOf { true }

/** What the ring and the dot around a logo say. Pure, so a JVM test can pin it. */
data class LogoBadge(
    /** 0..1 filled arc; null with [spinning] = a short arc going round; null without = no ring. */
    val sweep: Float?,
    val spinning: Boolean,
    /** The dot's meaning, or null for no dot. */
    val dot: Dot?,
) {
    enum class Dot(val description: String) { Blocked("Needs you"), Error("Failed"), Unread("Unread") }

    companion object {
        fun of(a: Agent): LogoBadge {
            val working = a.live && a.state == AgentState.Working
            val dot = when {
                !a.live -> null
                a.state == AgentState.Blocked -> Dot.Blocked
                a.state == AgentState.Error -> Dot.Error
                a.unread -> Dot.Unread
                else -> null
            }
            val sweep = if (working) a.progress?.let { it.coerceIn(0, 100) / 100f } else null
            return LogoBadge(sweep, spinning = working && sweep == null, dot = dot)
        }
    }
}

private val vectors = HashMap<String, ImageVector>()

/** The viewBox (x, y, width, height) of marks that are not drawn in a 24 x 24 box; every other mark is. Kept as published, so the path text stays the owner's. */
private val markBoxes: Map<AgentProgram, FloatArray> = mapOf(
    AgentProgram.Pi to floatArrayOf(0.0f, 0.0f, 800.0f, 800.0f),
    AgentProgram.Omp to floatArrayOf(0.0f, 0.0f, 96.0f, 96.0f),
    AgentProgram.Mastra to floatArrayOf(0.5f, 5.655f, 33.069f, 20.691f),
    AgentProgram.Crush to floatArrayOf(0f, 0f, 50.47f, 42.99f),
)

private fun markVector(path: String, evenOdd: Boolean = false, box: FloatArray? = null): ImageVector = vectors.getOrPut(path) {
    val b = box ?: floatArrayOf(0f, 0f, 24f, 24f)
    val side = maxOf(b[2], b[3])
    // A viewBox that is not square is centred in a square viewport; its origin moves to 0,0.
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = side, viewportHeight = side)
        .addGroup(translationX = (side - b[2]) / 2f - b[0], translationY = (side - b[3]) / 2f - b[1])
        .addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black), pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero)
        .clearGroup()
        .build()
}

private fun markPath(p: AgentProgram): String? = when (p) {
    AgentProgram.Claude -> MarkPaths.Claude
    AgentProgram.Gemini -> MarkPaths.Gemini
    AgentProgram.Cursor -> MarkPaths.Cursor
    AgentProgram.Ollama -> MarkPaths.Ollama
    AgentProgram.OpenCode -> MarkPaths.OpenCode
    AgentProgram.Cline -> MarkPaths.Cline
    AgentProgram.Qwen -> MarkPaths.Qwen
    AgentProgram.Kimi -> MarkPaths.Kimi
    AgentProgram.Windsurf -> MarkPaths.Windsurf
    AgentProgram.DeepSeek -> MarkPaths.DeepSeek
    AgentProgram.Vim -> MarkPaths.Vim
    AgentProgram.Helix -> MarkPaths.Helix
    AgentProgram.Python -> MarkPaths.Python
    AgentProgram.Node -> MarkPaths.Node
    AgentProgram.Tmux -> MarkPaths.Tmux
    AgentProgram.Pi -> MarkPaths.Pi
    AgentProgram.Copilot -> MarkPaths.Copilot
    AgentProgram.Kilo -> MarkPaths.Kilo
    AgentProgram.Goose -> MarkPaths.Goose
    AgentProgram.Amp -> MarkPaths.Amp
    AgentProgram.Droid -> MarkPaths.Droid
    AgentProgram.Kiro -> MarkPaths.Kiro
    AgentProgram.Antigravity -> MarkPaths.Antigravity
    AgentProgram.OpenHands -> MarkPaths.OpenHands
    AgentProgram.Continue -> MarkPaths.Continue
    AgentProgram.MistralVibe -> MarkPaths.MistralVibe
    AgentProgram.Auggie -> MarkPaths.Auggie
    AgentProgram.Hermes -> MarkPaths.Hermes
    AgentProgram.Grok -> MarkPaths.Grok
    AgentProgram.Aider -> MarkPaths.Aider
    AgentProgram.Codex -> MarkPaths.Codex
    AgentProgram.Omp -> MarkPaths.Omp
    AgentProgram.Crush -> MarkPaths.Crush
    AgentProgram.Qoder -> MarkPaths.Qoder
    AgentProgram.Mastra -> MarkPaths.Mastra
    AgentProgram.Muse -> MarkPaths.Muse
    AgentProgram.CommandCode -> MarkPaths.CommandCode
    AgentProgram.Devin -> MarkPaths.Devin
    AgentProgram.Neovim -> MarkPaths.Neovim
    else -> null
}

/** Marks whose holes (Kiro's eyes) are cut with the even-odd rule. */
private val evenOddMarks = setOf(
    AgentProgram.Aider, AgentProgram.Claude, AgentProgram.Codex, AgentProgram.CommandCode, AgentProgram.Copilot, AgentProgram.Crush, AgentProgram.Cursor, AgentProgram.Devin, AgentProgram.Goose, AgentProgram.Grok, AgentProgram.Hermes, AgentProgram.Kiro, AgentProgram.Muse, AgentProgram.OpenCode, AgentProgram.Pi,
)

/** The mark inside the tile: a published outline, a monogram, or the terminal glyph for a shell or an unknown program. */
@Composable
internal fun ProgramTile(p: AgentProgram?, tileSize: Dp) {
    val brand = p?.let { BrandColors.tile(it) }
    val fill = brand?.let { Color(it) } ?: Track
    val ink = when {
        brand == null -> TextPrimary
        BrandColors.luminance(brand) > 0.4 -> Color.Black
        else -> Color.White
    }
    Box(Modifier.size(tileSize).clip(RoundedCornerShape(tileSize * 0.26f)).background(fill), contentAlignment = Alignment.Center) {
        val path = p?.let { markPath(it) }
        when {
            path != null -> Icon(markVector(path, p in evenOddMarks, markBoxes[p]), null, tint = ink, modifier = Modifier.size(tileSize * 0.62f))
            p == null || p == AgentProgram.Shell -> Icon(HerdroidIcons.Terminal, null, tint = ink, modifier = Modifier.size(tileSize * 0.58f))
            else -> Text(p.monogram, color = ink, fontSize = (tileSize.value * 0.4f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

/**
 * The logo of the program an agent runs, in a rounded tile, with a ring around it while the agent works (filled to the program's
 * own progress when it reports one, else a short arc going round) and a dot in the corner when it needs you.
 * Unknown programs and shells get the terminal glyph. [stateDot] false = the dot only ever means unread (a list card says the state in words). [size] is the whole box including the ring.
 */
@Composable
fun AgentLogo(agent: Agent, modifier: Modifier = Modifier, size: Dp = 44.dp, stateDot: Boolean = true) {
    val p = agent.programKind
    val badge = LogoBadge.of(agent).let { b -> if (stateDot || b.dot == LogoBadge.Dot.Unread) b else b.copy(dot = null) }
    val desc = (p?.label ?: "Terminal") + (badge.dot?.let { ", " + it.description.lowercase() } ?: "")
    val ringW = size * 0.06f
    val gap = size * 0.07f
    val motion = LocalLogoMotion.current
    val spin = if (badge.spinning && motion) {
        val t = rememberInfiniteTransition(label = "logo-ring")
        val v by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart), label = "angle")
        v
    } else 0f
    val ring = Info
    val track = Track
    Box(modifier.size(size).semantics { contentDescription = desc }, contentAlignment = Alignment.Center) {
        if (badge.sweep != null || badge.spinning) Canvas(Modifier.fillMaxSize()) {
            val w = ringW.toPx()
            val inset = w / 2
            val tl = Offset(inset, inset)
            val sz = Size(this.size.width - w, this.size.height - w)
            drawArc(track, 0f, 360f, false, tl, sz, style = Stroke(w))
            if (badge.sweep != null) drawArc(ring, -90f, 360f * badge.sweep, false, tl, sz, style = Stroke(w, cap = StrokeCap.Round))
            else drawArc(ring, -90f + spin, 100f, false, tl, sz, style = Stroke(w, cap = StrokeCap.Round))
        }
        ProgramTile(p, size - (ringW + gap) * 2)
        badge.dot?.let { d ->
            val color = when (d) { LogoBadge.Dot.Blocked -> Warning; LogoBadge.Dot.Error -> Error; LogoBadge.Dot.Unread -> Accent }
            val dot = size * 0.27f
            Box(
                Modifier.align(Alignment.TopEnd).size(dot).clip(CircleShape).background(Surface).padding(size * 0.04f).clip(CircleShape).background(color)
                    .semantics { contentDescription = d.description },
            )
        }
    }
}

/** Tests: run [content] with the spinning ring off. */
@Composable
fun WithoutLogoMotion(content: @Composable () -> Unit) = CompositionLocalProvider(LocalLogoMotion provides false, content = content)
