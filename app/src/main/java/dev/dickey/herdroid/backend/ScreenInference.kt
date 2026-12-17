package dev.dickey.herdroid.backend

import dev.dickey.herdroid.backend.detect.AgentManifests
import dev.dickey.herdroid.backend.detect.DetectionManifest
import dev.dickey.herdroid.backend.detect.ScreenRegions

/**
 * Status for agent CLIs that report none, read off their screen and their terminal title. A FALLBACK: where the server reports a
 * status it is used and this never runs. For the agents Herdr itself detects (22 of them) the rules are Herdr's own detection
 * manifests, evaluated by [DetectionManifest]; for the rest (Aider, goose, Crush, OpenHands, Vibe, Continue) the patterns below are
 * the program's own footer and prompt wording. For a manifest agent a screen with text and no working or blocked sign is idle (Herdr's own policy);
 * for the rest, and for a blank screen, nothing matching gives null: no status beats a wrong one.
 * Every harness has fixture screens in `src/test/resources/screens` and a row in docs/HARNESSES.md.
 */
object ScreenInference {
    /**
     * What the screen says: [state] and, for a prompt, the line that asked ([message]), which prompt it is ([fingerprint]; empty when only
     * the title says so) and whether a yes or a no is certain to answer it ([answerable]). [promptKey] is set once the prompt is confirmed.
     */
    data class Inferred(val state: AgentState, val message: String = "", val fingerprint: String = "", val answerable: Boolean = false, val promptKey: String = "")

    private fun blocked(screen: String, message: String) =
        if (screen.isBlank()) Inferred(AgentState.Blocked, message)
        else Inferred(AgentState.Blocked, message, InferredPrompt.fingerprint(screen, message), InferredPrompt.answerable(screen))

    private class Rules(val blocked: List<String>, val working: List<String>, val idle: List<String>)

    private fun r(blocked: List<String>, working: List<String>, idle: List<String>) = Rules(blocked, working, idle)

    private val rules: Map<AgentProgram, Rules> = mapOf(
        AgentProgram.Aider to r(
            listOf("\\(Y\\)es/\\(N\\)o", "\\(D\\)on't ask again", "\\[Yes\\]:"),
            listOf("(?m)^\\s*Waiting for \\S+", "Thinking\\.\\.\\."), listOf("(?m)^(architect|ask|code|help)?>\\s*$")),
        AgentProgram.Goose to r(
            listOf("Goose would like to call the above tool", "Allow tool"),
            listOf("Goose is working", "esc to interrupt"), listOf("\\( O\\)>")),
        // Wording below is read from each program's own source (file:line in docs/HARNESSES.md); a state with no verified wording has no pattern.
        AgentProgram.Crush to r(
            listOf("Permission Required", "Allow for Session"),
            listOf("Working[.!]", "Brrrr+\\.\\.\\.", "Prrrr+\\.\\.\\.", "Processing\\.\\.\\.", "Thinking\\.\\.\\.", "press again to cancel"),
            listOf("Ready[.!?]", "Ready for instructions")),
        AgentProgram.OpenHands to r(
            listOf("Confirm \\d+ action\\(?s?\\)?\\?"),
            listOf("Working \\(\\d+s"), emptyList()),
        AgentProgram.MistralVibe to r(
            listOf("Waiting for approval", "Allow for remainder of this session"),
            listOf("Send a message to steer"), emptyList()),
        AgentProgram.Continue to r(
            listOf("Allow this tool call\\?"),
            listOf("esc to interrupt"), listOf("Ask anything, (@ for context, )?/ for slash commands")),
    ).mapValues { (_, v) -> v }

    private val compiled: Map<AgentProgram, Triple<List<Regex>, List<Regex>, List<Regex>>> = rules.mapValues { (_, v) ->
        fun c(l: List<String>) = l.map { Regex(it, setOf(RegexOption.IGNORE_CASE)) }
        Triple(c(v.blocked), c(v.working), c(v.idle))
    }

    /** Programs whose rules are Herdr's detection manifests, with the manifest id of each. */
    private val manifestIds: Map<AgentProgram, String> = mapOf(
        AgentProgram.Claude to "claude", AgentProgram.Codex to "codex", AgentProgram.Gemini to "gemini", AgentProgram.OpenCode to "opencode",
        AgentProgram.Pi to "pi", AgentProgram.Cursor to "cursor", AgentProgram.Amp to "amp", AgentProgram.Qwen to "qwen",
        AgentProgram.Kimi to "kimi", AgentProgram.Hermes to "hermes", AgentProgram.Copilot to "copilot", AgentProgram.Droid to "droid",
        AgentProgram.Cline to "cline", AgentProgram.Kiro to "kiro", AgentProgram.Kilo to "kilo", AgentProgram.Grok to "grok",
        AgentProgram.Antigravity to "agy", AgentProgram.Devin to "devin", AgentProgram.Qoder to "qodercli", AgentProgram.Letta to "letta",
        AgentProgram.Maki to "maki", AgentProgram.Muse to "muse",
    )

    /** The programs this can read. */
    val supported: Set<AgentProgram> get() = rules.keys + manifestIds.filterValues { AgentManifests[it] != null }.keys

    /** Whether [program] is read with Herdr's manifest (as opposed to Herdroid's own patterns). */
    fun usesManifest(program: AgentProgram?): Boolean = program != null && manifestIds[program]?.let { AgentManifests[it] } != null

    /** How many lines from the bottom count: a prompt that scrolled away is not a prompt. */
    private const val TAIL_LINES = 30

    /** The screen the manifests see: its last [MANIFEST_LINES] lines. Rules narrow it further by region. */
    private const val MANIFEST_LINES = 40

    private fun tail(screen: String): String = screen.lines().filter { it.isNotBlank() }.takeLast(TAIL_LINES).joinToString("\n")

    /**
     * The state of [program] as its [screen] and terminal [title] show it, or null when nothing on them is recognised. A title alone
     * is enough for the agents that put their state in it (an empty [screen] is fine).
     */
    fun infer(program: AgentProgram?, screen: String, title: String = ""): Inferred? {
        program ?: return null
        manifestIds[program]?.let { id -> AgentManifests[id] }?.let { return inferWithManifest(it, screen, title) }
        val (blocked, working, idle) = compiled[program] ?: return null
        val t = tail(screen)
        if (t.isBlank()) return null
        blocked.firstNotNullOfOrNull { it.find(t) }?.let { m ->
            val line = t.lines().firstOrNull { m.value in it }?.trim().orEmpty()
            return blocked(screen, line)
        }
        if (working.any { it.containsMatchIn(t) }) return Inferred(AgentState.Working)
        if (idle.any { it.containsMatchIn(t) }) return Inferred(AgentState.Idle)
        return null
    }

    /**
     * Whether [title] alone proves [program] is working, whatever its screen shows: the rule that matched outranks every rule about the
     * screen. An idle title proves nothing (Claude keeps its idle star while it asks for permission).
     */
    fun titleProvesWorking(program: AgentProgram?, title: String): Boolean {
        val m = manifestIds[program ?: return false]?.let { AgentManifests[it] } ?: return false
        val hit = m.evaluate(ScreenRegions.Input("", title.trim())) ?: return false
        return hit.state == DetectionManifest.State.Working && !hit.skipped && hit.rule.region.trim() == "osc_title" &&
            m.rules.none { it.region.trim() != "osc_title" && it.priority >= hit.rule.priority }
    }

    private fun inferWithManifest(m: DetectionManifest, screen: String, title: String): Inferred? {
        // A terminal read gives every row of its window, the empty ones under the text too: cut those first, then keep the bottom.
        val lines = ScreenRegions.lines(screen.replace("\r\n", "\n")).dropLastWhile { it.isBlank() }.takeLast(MANIFEST_LINES)
        val hit = m.evaluate(ScreenRegions.Input(lines.joinToString("\n"), title.trim()))
        // Herdr's rule for a known agent: a screen with something on it and no working or blocked sign is idle (several manifests have no
        // idle rule at all). A title alone, or a blank screen, says nothing.
            ?: return if (lines.any { it.isNotBlank() }) Inferred(AgentState.Idle) else null
        if (hit.skipped) return null
        return when (hit.state) {
            DetectionManifest.State.Working -> Inferred(AgentState.Working)
            DetectionManifest.State.Idle -> Inferred(AgentState.Idle)
            DetectionManifest.State.Blocked -> blocked(screen, question(lines, m.literals(hit.rule), hit.rule.id))
            DetectionManifest.State.Unknown -> null
        }
    }

    /** What a blocked agent asks, in its own words: the last line on the screen that is a question, else one that holds the rule's wording. */
    private fun question(lines: List<String>, literals: List<String>, ruleId: String): String {
        val shown = lines.map { it.trim() }.filter { it.isNotEmpty() }.takeLast(TAIL_LINES)
        shown.lastOrNull { it.endsWith("?") && it.length <= 200 }?.let { return it }
        shown.lastOrNull { l -> literals.any { it.isNotEmpty() && l.lowercase().contains(it) } && l.length <= 200 }?.let { return it }
        return ruleId.replace('_', ' ')
    }

    /**
     * For a terminal that did not say what program it runs (a node or bun process, a wrapper): the harness whose footer is on the
     * screen, only for wording no other program here uses.
     */
    fun detect(screen: String): AgentProgram? {
        val t = tail(screen)
        return when {
            Regex("esc interrupt", RegexOption.IGNORE_CASE).containsMatchIn(t) || Regex("ctrl\\+p commands.*tab agents|Allow once", RegexOption.IGNORE_CASE).containsMatchIn(t) && Regex("opencode", RegexOption.IGNORE_CASE).containsMatchIn(t) -> AgentProgram.OpenCode
            Regex("Type your message or @path").containsMatchIn(t) -> AgentProgram.Gemini
            Regex("\\? for shortcuts").containsMatchIn(t) && Regex("esc to interrupt|bypass permissions|auto-accept", RegexOption.IGNORE_CASE).containsMatchIn(t) -> AgentProgram.Claude
            Regex("Goose is working|\\( O\\)>").containsMatchIn(t) -> AgentProgram.Goose
            else -> null
        }
    }
}

/** Rows of terminals that reported no status, with what [ScreenInference] read off their screens laid over them. */
object InferredStatus {
    /** A row worth reading the screen of: running, no status from the server. */
    fun wantsScreen(r: AgentRow) = r.agent.live && r.agent.state == AgentState.None

    /** A row whose screen can show a status at all: an agent CLI we have rules for, or a shell or runtime that may be wrapping one. */
    fun canRead(a: Agent): Boolean = a.programKind.let { wrapper(it) || it in ScreenInference.supported }

    /** The terminal does not say which agent it runs, if any; only its screen can. */
    fun wrapper(p: AgentProgram?) = p == null || p == AgentProgram.Node || p == AgentProgram.Python || p == AgentProgram.Shell

    /** The program to read [screen] as: what the terminal says it is, else what its footer gives away (for node/python/unknown wrappers). */
    fun programFor(a: Agent, screen: String): AgentProgram? {
        val p = a.programKind
        return if (wrapper(p)) ScreenInference.detect(screen) ?: p?.takeIf { it in ScreenInference.supported } else p
    }

    /** One reading: the program and its state, or null when the screen showed nothing. The terminal's title counts too (see [fromTitle]). */
    fun read(a: Agent, screen: String): Pair<AgentProgram, ScreenInference.Inferred>? {
        val p = programFor(a, screen) ?: return null
        val i = ScreenInference.infer(p, screen, titleOf(a)) ?: return null
        return p to i
    }

    /** The terminal title as the program set it, for a terminal with no status. */
    private fun titleOf(a: Agent) = if (a.state == AgentState.None) a.title else ""

    /**
     * A reading from the title alone, no screen needed: Claude's spinner and idle star, Codex's "Action Required", Hermes' hourglass.
     * Only for a program the terminal names itself; null for a title that says nothing about state.
     */
    fun fromTitle(a: Agent): Pair<AgentProgram, ScreenInference.Inferred>? {
        val p = a.programKind?.takeIf { ScreenInference.usesManifest(it) } ?: return null
        val t = titleOf(a).takeIf { it.isNotBlank() } ?: return null
        return ScreenInference.infer(p, "", t)?.let { p to it }
    }

    /**
     * The rows every screen, alert and widget sees: [readings] over the terminals that reported nothing. Before the first reading the title
     * counts, except for a prompt: that waits until the reader has confirmed it, or one prompt would alert twice.
     */
    fun overlay(rows: List<AgentRow>, readings: Map<AgentRef, Pair<AgentProgram, ScreenInference.Inferred>>): List<AgentRow> {
        return rows.map { r ->
            val x = readings[r.ref] ?: if (wantsScreen(r)) fromTitle(r.agent)?.takeIf { it.second.state != AgentState.Blocked } else null
            if (x == null || !wantsScreen(r)) r
            else r.copy(agent = r.agent.copy(
                state = x.second.state, message = x.second.message.ifEmpty { r.agent.message },
                kind = if (x.second.state != AgentState.Blocked) r.agent.kind else if (x.second.answerable) BlockedKind.Permission else BlockedKind.Other,
                app = r.agent.app.ifBlank { appName(x.first) }, promptKey = x.second.promptKey, inferred = true,
            ))
        }
    }

    /** A name for [p] that [AgentProgram.fromName] knows. */
    private fun appName(p: AgentProgram): String = p.label.lowercase().takeIf { AgentProgram.fromName(it) == p } ?: p.name.lowercase()
}
