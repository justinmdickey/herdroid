package dev.dickey.herdroid.backend

import dev.dickey.herdroid.backend.tui.PromptShape
import java.security.MessageDigest

/**
 * Which prompt a screen shows, for an agent whose "waiting" was read off its screen: the server gives no id for it, so the words of the
 * prompt are its identity. The whole dialog counts (the command as well as the question: "Do you want to proceed?" is always the same),
 * from the rule above it, or [LINES_ABOVE] lines up, down to its key hints. What moves while a prompt waits does not count: the cursor, a
 * spinner line, the footer under the hints, frames and the width of gaps.
 */
object InferredPrompt {
    private const val LINES_ABOVE = 20
    private const val PREFIX = "screen|"

    private val RULE = Regex("^\\s*[─━═]{8,}.*$")
    private val HINT = Regex("(?i)^(press |use )?(enter|esc|tab|[↑↓←⇆])")
    private val SPINNER = Regex("^\\s*[\\u2800-\\u28FF\\u25D0-\\u25D3✢✳✶✻✽·*]\\s+\\S.*…")
    private val FRAME = charArrayOf('│', '┃', '|', '╭', '╮', '╰', '╯', '┌', '┐', '└', '┘', ' ', '\t')
    private val CURSOR = Regex("^[❯›▶▸>●○]\\s*")
    private val GAP = Regex("\\s+")

    private fun bare(line: String) = line.trim(*FRAME).replace(CURSOR, "").replace(GAP, " ")

    /** The identity of the prompt on [screen] that asks [question]. */
    fun fingerprint(screen: String, question: String): String {
        val lines = screen.replace("\r\n", "\n").lines().filter { it.isNotBlank() }
        val asked = lines.indexOfLast { it.trim() == question.trim() }.let { if (it < 0) lines.lastIndex else it }
        val rule = lines.subList(0, asked.coerceAtLeast(0)).indexOfLast { RULE.matches(it) }
        val from = if (rule >= 0) rule + 1 else (asked - LINES_ABOVE).coerceAtLeast(0)
        val hint = lines.indexOfLast { HINT.containsMatchIn(it.trim(*FRAME)) }
        val to = if (hint > asked) hint - 1 else lines.lastIndex
        val text = if (lines.isEmpty()) "" else lines.subList(from, to + 1).filterNot { SPINNER.containsMatchIn(it) }.map(::bare).filter { it.isNotEmpty() }.joinToString(" ")
        return MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    }

    /** [Agent.promptKey] for a fingerprint. [answered] = how often this agent was answered from the app, so the same words asked again are a new prompt. */
    fun key(fingerprint: String, answered: Int) = "$PREFIX$answered|$fingerprint"

    /**
     * Whether Approve and Deny are certain to do what they say on this [screen]: a y/n question, or a menu with a yes and a no that can be
     * walked, and not both at once.
     */
    fun answerable(screen: String): Boolean {
        val yesNo = PromptShape.classify(screen) is PromptShape.YesNo
        val m = PromptMenu.read(screen)
        val menu = m != null && m.yes != null && m.no != null && (m.cursor != null || m.yes == 0)
        return yesNo != menu
    }

    /** Whether [screen] still shows the very prompt [agent]'s status was read from, and it can be answered with a yes or a no. */
    fun same(agent: Agent, screen: String): Boolean {
        val now = ScreenInference.infer(agent.programKind, screen, agent.title) ?: return false
        return now.state == AgentState.Blocked && now.answerable && now.fingerprint.isNotEmpty() && agent.promptKey.endsWith("|" + now.fingerprint)
    }
}

/**
 * Approve ([yes]) or Deny for [agent], as its row showed it. A prompt the server reported goes to the server's own approve and deny. One
 * that was read off the screen is answered only if the screen, read again now, still shows that same prompt; else [PromptChanged].
 */
suspend fun HerdrBackend.answer(agent: Agent, yes: Boolean) {
    if (agent.inferred) answerPrompt(agent.id, yes, strict = true) { InferredPrompt.same(agent, it) }
    else if (yes) approve(agent.id) else deny(agent.id)
}
