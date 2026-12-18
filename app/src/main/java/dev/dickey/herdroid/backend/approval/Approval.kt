package dev.dickey.herdroid.backend.approval

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.approval.PromptDialog.Companion.squash
import dev.dickey.herdroid.backend.chat.J.a
import dev.dickey.herdroid.backend.chat.J.asObj
import dev.dickey.herdroid.backend.chat.J.str
import dev.dickey.herdroid.backend.chat.ToolSummary
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What an agent asks for, ready to draw: what it wants ([title]), why it asks ([reason]), what exactly happens ([preview], [full]) and the
 * answers. Every screen and the alert show this one summary; [Approvals.of] makes it.
 */
data class Approval(
    val title: String,
    /** What the agent itself says it is for. Its words, not checked: never shown without the command. */
    val about: String = "",
    val reason: String = "",
    /** The reason in full, when [reason] is shorter. */
    val reasonFull: String = "",
    /** The file or address it is about, above the preview. */
    val place: String = "",
    val full: String = "",
    val steps: List<Step> = emptyList(),
    val trimmed: Boolean = false,
    /** The line to look at: the one the reason names, else the first risky one. */
    val mark: Mark? = null,
    /** Every line to mark in [full], by index. */
    val marked: Set<Int> = emptySet(),
    /** Plain Approve and Deny fit this prompt. */
    val pair: Boolean = true,
    /** The answers Approve and Deny stand for, where the prompt is a menu. */
    val yes: Choice? = null,
    val no: Choice? = null,
    /** The answers to offer as buttons: all of them without [pair], else the ones Approve and Deny do not stand for. */
    val choices: List<Choice> = emptyList(),
    /** The prompt on the screen was read whole and this is what it asks. False: it may be another one, or not all of it. */
    val certain: Boolean = true,
    /** The end of the screen this was made from. */
    val screen: String = "",
    /** [PromptDialog.key] of the prompt on that screen; null when none was found. */
    val screenKey: String? = null,
    /** The program's own message, where the prompt on the screen does not show all it is about. Anything printed there can set it. */
    val said: String = "",
    /** A plain-words summary of the commands ([CommandWords]), or empty when no rule can name what runs. */
    val summary: String = "",
    /** The riskiest thing the command does, in plain words ([RiskyLines]), or empty. */
    val risk: String = "",
    /** [full] is a shell command. */
    val script: Boolean = false,
) {
    fun preview(max: Int, fromMark: Boolean = false): Preview = CommandPreview.preview(steps, full, max, trimmed, mark, marked, fromMark)

    /** What the card says first: for a command the agent's own description or the plain summary, else the title. */
    val what: String get() = (if (script) about.ifBlank { summary } else "").ifBlank { title }

    /** Why it asks: a hook's or a rule's reason when there is one, else the riskiest thing the command does. Empty rather than a guess. */
    val why: String get() = reason.ifBlank { risk }

    /** The sheet has more than a card with [shown] on it. */
    fun more(shown: Preview): Boolean = shown.cut.isNotEmpty() || reason.endsWith("…") || CommandPreview.shortPath(place) != place ||
        title.length > LONG || about.length > LONG || choices.any { it.text.length > LONG }

    /** There is more to say than the title. */
    val detailed: Boolean get() = steps.isNotEmpty() || choices.isNotEmpty() || reason.isNotEmpty() || said.isNotEmpty()

    /** One tap away from the prompt (in an alert, in the list) Approve is offered only for what is certain. */
    val quick: Boolean get() = pair && certain

    /** A list, which shows [LIST_LINES] lines, leaves some out or has one marked as risky: look at the card before you approve. */
    val lookFirst: Boolean get() = marked.isNotEmpty() || preview(LIST_LINES).cut.isNotEmpty()

    companion object {
        /** How many lines of a command a list shows. */
        const val LIST_LINES = 2
        private const val LONG = 80
    }
}

object Approvals {
    const val UNKNOWN = "Needs your approval"
    private const val SCREEN_LINES = 60

    private val GENERIC = Regex(
        "(?i)^(claude( code)?|the agent|it|agent)? ?(needs|wants|is waiting for|waiting for|requests?) (your |you to )?(permission|approval|approve|input|attention|confirmation)( to use .*| to continue| to proceed)?[.!]?$|" +
            "^(permission|approval|confirmation)( (prompt|request|required|requested|needed))?[.!:]?$|^action required[.!]?$|^(do you want|would you like) to (proceed|continue|allow this)\\??$|^notification$|^blocked$|^needs approval$",
    )
    private val USE = Regex("(?i) to use (\\S+)")

    /** [message] says only that something is asked, not what. */
    fun generic(message: String): Boolean = message.isBlank() || GENERIC.matches(message.trim().trimStart('△', '⚠', '●', ' '))

    /**
     * The summary of [agent]'s open prompt, from its [screen] and the [calls] its transcript still waits on. The screen decides: a call
     * counts only when the prompt on the screen shows it. When the two differ both are shown, and whenever it is not sure that this is all
     * the prompt asks, it is not [Approval.certain].
     */
    fun of(agent: Agent, screen: String, calls: List<PendingCall>): Approval {
        val d = PromptDialog.read(screen)
        val tail = PromptDialog.plain(screen).lines().map { it.trimEnd() }.dropLastWhile { it.isBlank() }.takeLast(SCREEN_LINES).joinToString("\n")
        val asking = calls.filterNot { it.name == "Task" || it.name == "Agent" }   // a helper's work is no prompt; its own prompts show on the screen
        val scored = d?.let { x -> asking.map { it to CallMatch.score(it, x) }.filter { it.second > 0 } }.orEmpty()
        val best = scored.maxOfOrNull { it.second } ?: 0
        val match = scored.firstOrNull { it.second == best }?.first
        val shell = asking.filter { CallView.isShell(it.name) }
        val silent = d == null || (!d.framed && generic(d.question) && d.body.all { it.isBlank() })   // the prompt does not show what it is about
        val alone = if (match == null && silent) asking.singleOrNull() else null
        val base = when {
            match != null -> fromCall(match, d)
            alone != null -> fromCall(alone, d)
            d != null && !silent -> fromScreen(agent, d, if (isShell(d)) shell.mapNotNull { ToolSummary.commandOf(it.args) } else emptyList())
            else -> fromMessage(agent, tail)
        }
        val a = answers(base, d)
        // A question with its own answers (no command, no Approve) says itself what each answer does: a rule above it is enough.
        val question = d != null && d.ruled && !a.pair && !isShell(d) && match?.let { CallView.isShell(it.name) } != true
        val certain = when {
            d == null || silent -> false
            match != null -> (d.framed || question) && best > 1 && scored.filter { it.second == best }.distinct().size == 1   // a name alone, or two that fit, is a guess
            isShell(d) && shell.isNotEmpty() -> false
            d.framed -> !a.pair || d.body.any { it.isNotBlank() }
            else -> question
        }
        // Without a frame the request itself may be further up or not there at all: what the program said about it helps, as its words.
        val said = if (d != null && !d.framed && !certain && match == null && alone == null) said(agent, a) else ""
        return a.copy(screen = tail, screenKey = d?.key, certain = certain, said = said)
    }

    /** What is known before the screen was read: the program's own message. Anything that prints there can set it. */
    fun of(agent: Agent): Approval = fromMessage(agent, "")

    /** [agent]'s own message on one line; empty when it says nothing, or nothing that [a] does not show already. */
    private fun said(agent: Agent, a: Approval): String {
        val m = PromptDialog.visible(agent.message).replace(Regex("\\s+"), " ").trim()
        fun flat(s: String) = squash(s).lowercase()
        return if (generic(m) || flat(m) in flat(a.title + a.steps.joinToString("") { it.text })) "" else m
    }

    private fun answers(a: Approval, d: PromptDialog?): Approval {
        val m = d?.menu ?: return a
        if (d.multi) return a.copy(pair = false)
        val yes = m.yes; val no = m.no
        val pair = yes != null && no != null && PLAIN_YES.matches(d.choices[yes].text)
        return a.copy(pair = pair, yes = if (pair) d.choices[yes!!] else null, no = if (pair) d.choices[no!!] else null, choices = d.choices.filterIndexed { i, _ -> !pair || (i != yes && i != no) })
    }

    private val PLAIN_YES = Regex("(?i)^(yes|allow|approve|accept|proceed|ok|okay)([,.]? *(allow|run|proceed|approve|it|this|once|time|command|edit|just)\\b)*[.]?$")

    // ---- from the tool call

    private fun fromCall(c: PendingCall, d: PromptDialog?): Approval {
        val v = CallView.of(c, d)
        val raw = d?.let { x -> PromptReason.find(x.body) { l -> v.owns(l) } }.orEmpty()
        return if (v.script) command(v.full, v.about, raw) else finish(v.title, v.place, v.full, v.steps, raw)
    }

    private fun finish(title: String, place: String, full: String, steps: List<Step>, raw: String, risky: List<Mark> = emptyList()): Approval {
        val short = if (raw.isEmpty()) "" else PromptReason.short(raw)
        val named = PromptReason.mark(raw, full, emptyMap())
        return Approval(title, "", short, if (short == raw) "" else raw, place, full, steps, mark = named ?: risky.firstOrNull(), marked = (risky.map { it.index } + listOfNotNull(named?.index)).toSet(), risk = risky.firstOrNull()?.words.orEmpty())
    }

    /** A shell command: the headline is what runs, [about] only stands under it. */
    private fun command(full: String, about: String, raw: String): Approval {
        val written = CommandPreview.read(full).written
        val risky = RiskyLines.find(full, written)
        val named = PromptReason.mark(raw, full, written)
        // What runs comes before text that is put in a file.
        val mark = named?.takeIf { it.index !in written } ?: risky.firstOrNull { it.index !in written } ?: named ?: risky.firstOrNull()
        val marked = (risky.map { it.index } + listOfNotNull(named?.index)).toSet()
        val s = if (marked.isEmpty()) CommandPreview.read(full) else CommandPreview.readAround(full, marked)
        val short = if (raw.isEmpty()) "" else PromptReason.short(raw)
        return Approval(CommandPreview.title(s, full, mark), about, short, if (short == raw) "" else raw, "", full, s.steps, s.trimmed, mark, marked,
            summary = CommandWords.summarize(s).orEmpty(), risk = risky.firstOrNull()?.words.orEmpty(), script = true)
    }

    // ---- from the screen alone

    private val SHELL_LINE = Regex("^\\$ (.+)$")

    private fun isShell(d: PromptDialog): Boolean = d.header.lowercase().let { h -> h.startsWith("bash") || h.startsWith("powershell") || (h.isEmpty() && d.framed && d.body.any { SHELL_LINE.matches(it.trim()) }) }

    /** [waiting]: the commands the transcript waits on, none of which is the one on the screen. They are shown as well. */
    private fun fromScreen(agent: Agent, d: PromptDialog, waiting: List<String>): Approval {
        val raw = PromptReason.find(d.body, null)
        // Nothing is taken out of what the prompt shows: a line that only looks like a reason may be part of the command.
        val rest = d.body
        val h = d.header.lowercase()
        if (isShell(d)) {
            val at = if (h.isEmpty()) rest.indexOfFirst { SHELL_LINE.matches(it.trim()) } else 0
            val before = rest.take(at).filter { it.isNotBlank() && squash(it) !in squash(raw) }
            val shown = before + rest.drop(at).mapIndexed { i, l -> if (i == 0 && h.isEmpty()) l.trim().removePrefix("$ ") else l }
            return command((shown + waiting.flatMap { listOf("", ALSO) + it.lines() }).joinToString("\n").trim('\n'), "", raw)
        }
        val trust = h.startsWith("accessing") || ("trust" in d.question.lowercase() && Regex("(?i)folder|workspace|project|director").containsMatchIn(d.question))
        val path = rest.firstOrNull { Regex("^(/|~/|[A-Za-z]:\\\\|\\.{0,2}/?[\\w.-]+/).*\\S$").matches(it.trim()) || (h.contains("file") && it.isNotBlank()) }?.trim().orEmpty()
        if (trust) return Approval("Trust this folder?", place = path, full = rest.joinToString("\n"), steps = steps(rest.filter { it.trim() != path }))
        if (h.contains("file") || h.contains("notebook")) {
            val verb = when { h.startsWith("create") || h.startsWith("write") -> "Write"; h.startsWith("overwrite") -> "Overwrite"; h.startsWith("read") -> "Read"; else -> "Edit" }
            val lines = rest.filter { it.trim() != path }
            return finish((verb + " " + path.substringAfterLast('/')).trim(), path, lines.joinToString("\n"), steps(lines), raw)
        }
        if (h == "fetch") rest.firstOrNull { "://" in it }?.trim()?.let { return finish("Fetch " + CallView.host(it), it, rest.joinToString("\n"), steps(rest.filter { l -> l.trim() != it }), raw) }
        if (h == "tool use") rest.firstOrNull { it.isNotBlank() }?.trim()?.let { first ->
            return finish("Use " + first.substringBefore('(').trim(), "", rest.joinToString("\n"), steps(rest), raw, RiskyLines.find(rest.joinToString("\n")))
        }
        val message = PromptDialog.visible(agent.message).trim()
        val title = if (!generic(d.question)) d.question else if (!generic(message)) message else if (d.framed) rest.firstOrNull { it.isNotBlank() }?.trim() ?: UNKNOWN else UNKNOWN
        val all = steps(rest)
        // Without a frame the lines further up may be old talk: the nearest ones are shown, the others are counted.
        return finish(title, "", rest.joinToString("\n"), if (d.framed) all else all.takeLast(3), raw, RiskyLines.find(rest.joinToString("\n")))
    }

    // ---- from the message alone

    private fun fromMessage(agent: Agent, tail: String): Approval {
        val message = PromptDialog.visible(agent.message).trim()
        if (!generic(message)) return Approval(message, certain = false)
        // "Permission required" with the request on the next line (OpenCode).
        val lines = tail.lines().filter { it.isNotBlank() }.takeLast(12)
        lines.indexOfLast { generic(it) }.takeIf { it >= 0 && it + 1 < lines.size }?.let { return Approval(lines[it + 1].trim(), certain = false) }
        val tool = USE.find(message)?.groupValues?.get(1)?.trimEnd('.')
        return Approval(if (tool != null) "Use $tool" else UNKNOWN, certain = false)
    }

    private const val ALSO = "# Also waiting, from the conversation:"

    internal fun steps(lines: List<String>): List<Step> = lines.mapIndexedNotNull { i, l ->
        if (l.isBlank()) null else Step(l.trimEnd(), i..i, when { DIFF_ADD.containsMatchIn(l) -> LineKind.Add; DIFF_DEL.containsMatchIn(l) -> LineKind.Remove; else -> LineKind.Plain })
    }

    private val DIFF_ADD = Regex("^\\s*\\d*\\s*\\+")
    private val DIFF_DEL = Regex("^\\s*\\d*\\s*-(?!-)")
}

/** A tool call in words and lines. */
internal class CallView(val title: String, val place: String, val full: String, val steps: List<Step>, /** [full] is a shell command. */ val script: Boolean = false, val about: String = "") {
    private val all = squash(full + about + place + title)

    /** [line] of the dialog shows part of this request, not something about it. */
    fun owns(line: String): Boolean = squash(line).let { it.isEmpty() || it in all }

    companion object {
        private val SHELL = setOf("bash", "shell", "exec_command", "local_shell", "run_command", "container.exec", "powershell")

        fun isShell(name: String) = name.lowercase() in SHELL

        fun host(url: String) = url.substringAfter("://").substringBefore('/').substringBefore('?').removePrefix("www.")

        private fun JsonObject.text(vararg k: String) = k.firstNotNullOfOrNull { str(it)?.takeIf { v -> v.isNotBlank() } }

        private fun diff(old: String, new: String): List<Pair<String, LineKind>> {
            val a = old.lines(); val b = new.lines()
            var s = 0; while (s < a.size && s < b.size && a[s] == b[s]) s++
            var e = 0; while (e < a.size - s && e < b.size - s && a[a.lastIndex - e] == b[b.lastIndex - e]) e++
            return a.subList(s, a.size - e).map { "- $it" to LineKind.Remove } + b.subList(s, b.size - e).map { "+ $it" to LineKind.Add }
        }

        private fun lines(l: List<Pair<String, LineKind>>) = l.mapIndexedNotNull { i, (t, k) -> if (t.drop(2).isBlank() && k != LineKind.Plain || t.isBlank()) null else Step(t, i..i, k) }

        private fun args(a: JsonObject, vararg skip: String) = a.entries.filter { it.key !in skip }.joinToString("\n") { (k, v) -> k + ": " + ((v as? JsonPrimitive)?.content ?: v.toString()) }

        private fun plainSteps(full: String) = full.lines().mapIndexedNotNull { i, l -> if (l.isBlank()) null else Step(l.trimEnd(), i..i) }

        fun of(c: PendingCall, d: PromptDialog?): CallView {
            val a = c.args
            if (isShell(c.name)) return CallView("", "", ToolSummary.commandOf(a) ?: args(a), emptyList(), true, a.text("description").orEmpty().trim())
            val path = a.text("file_path", "path", "notebook_path", "filename").orEmpty()
            val file = path.trimEnd('/').substringAfterLast('/')
            val place = path
            return when (c.name.lowercase()) {
                "edit", "edit_file", "multiedit", "notebookedit" -> {
                    val edits = a.a("edits")?.mapNotNull { it.asObj() } ?: listOf(a)
                    val l = edits.flatMap { e -> diff(e.str("old_string") ?: "", e.str("new_string") ?: e.str("new_source") ?: "") }
                    val every = edits.any { (it["replace_all"] as? JsonPrimitive)?.content == "true" }
                    CallView("Edit $file" + if (every) ", every match" else "", place, l.joinToString("\n") { it.first }, lines(l), about = path)
                }
                "write", "write_file" -> {
                    val l = a.text("content").orEmpty().trimEnd().lines().map { "+ $it" to LineKind.Add }
                    val verb = if (d?.header.orEmpty().startsWith("overwrite", true)) "Overwrite" else "Write"
                    CallView("$verb $file", place, l.joinToString("\n") { it.first }, lines(l), about = path)
                }
                "read", "read_file", "view" -> CallView("Read $file", place, path, emptyList(), about = path)
                "webfetch" -> {
                    val url = a.text("url").orEmpty(); val ask = a.text("prompt").orEmpty()
                    CallView("Fetch " + host(url), url, ask, plainSteps(ask), about = url)
                }
                "websearch" -> a.text("query").orEmpty().let { CallView("Search the web", "", it, plainSteps(it)) }
                "exitplanmode" -> {
                    val plan = a.text("plan") ?: d?.body.orEmpty().joinToString("\n")
                    CallView("Start this plan?", "", plan, plainSteps(plan))
                }
                "askuserquestion" -> {
                    val shown = d?.let { squash(it.body.joinToString("") + it.question) }.orEmpty()
                    val qs = a.a("questions").orEmpty().mapNotNull { it.asObj()?.str("question") }
                    CallView(qs.firstOrNull { squash(it) in shown } ?: qs.firstOrNull() ?: "Has a question", "", "", emptyList())
                }
                else -> {
                    val mcp = mcp(c.name)
                    val full = args(a)
                    CallView(if (mcp != null) "Use ${mcp.second.replace('_', ' ')} on ${mcp.first}" else "Use ${c.name}", "", full, plainSteps(full), about = c.name + mcp?.let { it.first + "-" + it.second + "(MCP)" }.orEmpty())
                }
            }
        }

        /** "mcp__linear__create_issue" -> linear, create_issue. */
        fun mcp(name: String): Pair<String, String>? = name.takeIf { it.startsWith("mcp__") }?.removePrefix("mcp__")?.let { n -> n.substringBefore("__") to n.substringAfter("__", "") }?.takeIf { it.second.isNotEmpty() }
    }
}

/** Whether the prompt on the screen is about a call from the transcript. Strict: a command that only starts the same is another one. */
internal object CallMatch {
    /** 0 = no; more = better. */
    fun score(c: PendingCall, d: PromptDialog): Int {
        val h = d.header.lowercase()
        val a = c.args
        val body = squash(d.body.joinToString(""))
        val all = body + squash(d.question)
        if (CallView.isShell(c.name)) {
            if (h.isNotEmpty() && !h.startsWith("bash") && !h.startsWith("powershell")) return 0
            return if (command(squash(ToolSummary.commandOf(a) ?: return 0), squash(a.str("description").orEmpty()), d)) 3 else 0
        }
        val path = (a.str("file_path") ?: a.str("notebook_path"))?.substringAfterLast('/')
        return when (val n = c.name.lowercase()) {
            "edit", "multiedit", "write", "notebookedit", "read", "edit_file", "write_file", "read_file" -> {
                val fits = h.isEmpty() || (h.contains("read") == n.startsWith("read") && (h.contains("file") || h.contains("notebook")))
                if (path.isNullOrEmpty() || !fits || squash(path) !in all) return 0
                val edits = a.a("edits")?.mapNotNull { it.asObj() } ?: listOf(a)
                val new = edits.joinToString("\n") { e -> listOfNotNull(e.str("new_string"), e.str("old_string"), e.str("content"), e.str("new_source")).joinToString("\n") }
                if (new.lines().map(::squash).any { it.length > 5 && it in body }) 2 else 1
            }
            "webfetch" -> a.str("url")?.let { u -> if (squash(u) in body) 2 else if (h == "fetch" && squash(CallView.host(u)) in all && "://" !in body) 1 else 0 } ?: 0
            "websearch" -> a.str("query")?.let { if (squash(it) in all) 2 else 0 } ?: 0
            "exitplanmode" -> if (h.startsWith("ready to code") || "plan" in d.question.lowercase() || "plan" in body.lowercase() && "proceed" in d.question.lowercase() && h.isEmpty()) 2 else 0
            "askuserquestion" -> if (a.a("questions").orEmpty().any { q -> q.asObj()?.str("question")?.let { squash(it) in all } == true }) 2 else 0
            else -> {
                val m = CallView.mcp(c.name)
                if (h.isNotEmpty() && h != "tool use") return 0
                if (m != null) { if (squash(m.second) in body && squash(m.first) in body) (if (a.values.all { v -> whole(squash((v as? JsonPrimitive)?.content ?: v.toString()), body) }) 3 else 1) else 0 } else if (squash(c.name) in body) 1 else 0
            }
        }
    }

    /** [value] stands in [body] by itself: "A-1" is not in "A-12". */
    private fun whole(value: String, body: String) = Regex("(?<!\\w)" + Regex.escape(value) + "(?!\\w)").containsMatchIn(body)

    private fun command(want: String, about: String, d: PromptDialog): Boolean {
        if (want.isEmpty()) return false
        val body = d.body.map(::squash)
        val rows = body.filter { it.isNotEmpty() }
        // Whole: the lines are exactly the command, and what follows is its description, the reason or a gap, not more of the command.
        for (s in body.indices) {
            if (body[s].isEmpty()) continue
            var acc = ""
            for (i in s until body.size) {
                acc += body[i]
                if (about.isNotEmpty() && acc == want + about) return true
                if (acc == want) {
                    val next = body.getOrNull(i + 1).orEmpty()
                    return next.isEmpty() || (about.isNotEmpty() && about.startsWith(next)) || PromptReason.starts(d.body[i + 1])
                }
                if (!want.startsWith(acc)) break
            }
            if (d.framed) break   // a framed prompt starts with its command
        }
        // "Bash(npm test)", as the conversation shows it above a prompt.
        if (!d.framed && rows.any { it.trimStart('●', '⏺') == "Bash($want)" }) return true
        // A long command the dialog or the screen cuts: every line up to the reason is part of it, and there are enough of them.
        if (d.framed && d.body.none { it.trim().startsWith("…") || it.trim().startsWith("...") }) return false
        val part = rows.takeWhile { !it.startsWith("Hook") && !it.startsWith("Permissionrule") }.filterNot { (about.isNotEmpty() && it in about) || it.startsWith("…") || it.startsWith("...") }
        return part.size >= 3 && part.all { it in want } && part.sumOf { it.length } >= 40
    }
}
