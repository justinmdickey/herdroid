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
    /** The answers to offer as buttons: all of them without [pair], else the ones Approve and Deny do not stand for. */
    val choices: List<Choice> = emptyList(),
    /** Read from the prompt that is on the screen. False: it may be another one, or nothing is known. */
    val certain: Boolean = true,
    /** The end of the screen this was made from. */
    val screen: String = "",
    /** [PromptDialog.key] of the prompt on that screen; null when none was found. */
    val screenKey: String? = null,
) {
    fun preview(max: Int): Preview = CommandPreview.preview(steps, full, max, trimmed, mark, marked)

    /** The sheet has more than a card with [shown] on it. */
    fun more(shown: Preview): Boolean = shown.cut.isNotEmpty() || reason.endsWith("…") || CommandPreview.shortPath(place) != place

    /** There is more to say than the title. */
    val detailed: Boolean get() = steps.isNotEmpty() || choices.isNotEmpty() || reason.isNotEmpty() || !certain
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
     * counts only when the prompt on the screen shows it. A call that cannot be compared is used alone and marked not [Approval.certain].
     */
    fun of(agent: Agent, screen: String, calls: List<PendingCall>): Approval {
        val d = PromptDialog.read(screen)
        val tail = PromptDialog.plain(screen).lines().map { it.trimEnd() }.dropLastWhile { it.isBlank() }.takeLast(SCREEN_LINES).joinToString("\n")
        val asking = calls.filterNot { it.name == "Task" || it.name == "Agent" }   // a helper's work is no prompt; its own prompts show on the screen
        val match = d?.let { x -> asking.map { it to CallMatch.score(it, x) }.filter { it.second > 0 }.maxByOrNull { it.second }?.first }
        val silent = d == null || (!d.framed && generic(d.question))   // the prompt does not show what it is about
        // The server's own message may name it ("Run: npm test"): then a call must agree with that.
        val said = squash(agent.message).takeUnless { generic(agent.message) }
        val call = match ?: asking.singleOrNull()?.takeIf { c -> silent && (said == null || (ToolSummary.commandOf(c.args)?.let { squash(it) in said } == true)) }
        val base = when {
            call != null -> fromCall(call, d)
            d != null && !silent -> fromScreen(d)
            else -> fromMessage(agent, d, tail)
        }
        return answers(base, d).copy(screen = tail, screenKey = d?.key, certain = if (call != null) match != null || said != null else base.certain)
    }

    /** What is known before the screen was read: the program's own message. */
    fun of(agent: Agent): Approval = fromMessage(agent, null, "").copy(certain = true)

    private fun answers(a: Approval, d: PromptDialog?): Approval {
        val m = d?.menu ?: return a
        if (d.multi) return a.copy(pair = false)
        val yes = m.yes; val no = m.no
        val pair = yes != null && no != null && PLAIN_YES.matches(d.choices[yes].text)
        return a.copy(pair = pair, choices = d.choices.filterIndexed { i, _ -> !pair || (i != yes && i != no) })
    }

    private val PLAIN_YES = Regex("(?i)^(yes|allow|approve|accept|proceed|ok|okay)([,.]? *(allow|run|proceed|approve|it|this|once|time|command|edit|just)\\b)*[.]?$")

    // ---- from the tool call

    private fun fromCall(c: PendingCall, d: PromptDialog?): Approval {
        val v = CallView.of(c, d)
        val raw = d?.let { x -> PromptReason.find(x.body) { l -> v.owns(l) } }.orEmpty()
        return finish(v.title, v.place, v.full, v.steps, v.script, raw)
    }

    private fun finish(title: String, place: String, full: String, steps: List<Step>, script: CommandPreview.Script?, raw: String): Approval {
        val short = if (raw.isEmpty()) "" else PromptReason.short(raw)
        val written = script?.written.orEmpty()
        val named = PromptReason.mark(raw, full, written)
        val risky = if (script == null) emptyList() else RiskyLines.find(full, written)
        return Approval(title, short, if (short == raw) "" else raw, place, full, steps, script?.trimmed == true, named ?: risky.firstOrNull(), (risky.map { it.index } + listOfNotNull(named?.index)).toSet())
    }

    // ---- from the screen alone

    private val SHELL_LINE = Regex("^\\$ (.+)$")

    private fun fromScreen(d: PromptDialog): Approval {
        val raw = PromptReason.find(d.body, null)
        val rest = withoutReason(d.body, raw)
        val h = d.header.lowercase()
        val shell = rest.indexOfFirst { SHELL_LINE.matches(it.trim()) }
        if (h.startsWith("bash") || h.startsWith("powershell") || (h.isEmpty() && shell >= 0)) {
            val blocks = blocks(if (h.isEmpty()) rest.drop(shell) else rest)
            val command = blocks.firstOrNull().orEmpty().joinToString("\n").let { if (h.isEmpty()) it.trim().removePrefix("$ ") else it }
            // Under the command stands the agent's description, when it is a block of its own.
            val about = blocks.getOrNull(1)?.takeIf { it.size <= 2 }?.joinToString(" ") { it.trim() }
            val rows = blocks.drop(if (about != null) 2 else 1).flatten()
            val full = (listOf(command) + rows).filter { it.isNotBlank() }.joinToString("\n")
            val s = CommandPreview.read(full)
            return finish(about ?: CallView.runTitle(s), "", full, s.steps, s, raw)
        }
        val trust = h.startsWith("accessing") || ("trust" in d.question.lowercase() && Regex("(?i)folder|workspace|project|director").containsMatchIn(d.question))
        val path = rest.firstOrNull { Regex("^(/|~/|[A-Za-z]:\\\\|\\.{0,2}/?[\\w.-]+/).*\\S$").matches(it.trim()) || (h.contains("file") && it.isNotBlank()) }?.trim().orEmpty()
        if (trust) return Approval("Trust this folder?", place = path, full = rest.joinToString("\n"), steps = steps(rest.filter { it.trim() != path }))
        if (h.contains("file") || h.contains("notebook")) {
            val verb = when { h.startsWith("create") || h.startsWith("write") -> "Write"; h.startsWith("overwrite") -> "Overwrite"; h.startsWith("read") -> "Read"; else -> "Edit" }
            val lines = rest.filter { it.trim() != path }
            return finish((verb + " " + path.substringAfterLast('/')).trim(), path, lines.joinToString("\n"), steps(lines), null, raw)
        }
        if (h == "fetch") rest.firstOrNull { "://" in it }?.trim()?.let { return finish("Fetch " + CallView.host(it), it, rest.joinToString("\n"), steps(rest.filter { l -> l.trim() != it }), null, raw) }
        if (h == "tool use") rest.firstOrNull { it.isNotBlank() }?.trim()?.let { first ->
            return finish("Use " + first.substringBefore('(').trim(), "", rest.joinToString("\n"), steps(rest), null, raw)
        }
        val title = if (generic(d.question)) rest.firstOrNull { it.isNotBlank() }?.trim() ?: UNKNOWN else d.question
        return finish(title, "", rest.joinToString("\n"), if (d.framed) steps(rest.filter { it.trim() != title }) else emptyList(), null, raw)
    }

    private fun withoutReason(body: List<String>, raw: String): List<String> {
        if (raw.isEmpty()) return body
        val r = squash(raw)
        val at = body.indexOfFirst { it.isNotBlank() && r.startsWith(squash(it)) }
        return if (at < 0) body else body.take(at) + body.drop(at).dropWhile { it.isNotBlank() }
    }

    private fun blocks(lines: List<String>): List<List<String>> {
        val out = ArrayList<ArrayList<String>>(); var open = false
        for (l in lines) { if (l.isBlank()) open = false else { if (!open) out += ArrayList<String>(); out.last() += l; open = true } }
        return out
    }

    // ---- from the message alone

    private fun fromMessage(agent: Agent, d: PromptDialog?, tail: String): Approval {
        if (!generic(agent.message)) return Approval(agent.message.trim(), certain = true)
        // "Permission required" with the request on the next line (OpenCode).
        val lines = tail.lines().filter { it.isNotBlank() }.takeLast(12)
        if (d == null) lines.indexOfLast { generic(it) }.takeIf { it >= 0 && it + 1 < lines.size }?.let { return Approval(lines[it + 1].trim(), certain = false) }
        val tool = USE.find(agent.message)?.groupValues?.get(1)?.trimEnd('.')
        return Approval(if (tool != null) "Use $tool" else UNKNOWN, certain = false)
    }

    internal fun steps(lines: List<String>): List<Step> = lines.mapIndexedNotNull { i, l ->
        if (l.isBlank()) null else Step(l.trimEnd(), i..i, when { DIFF_ADD.containsMatchIn(l) -> LineKind.Add; DIFF_DEL.containsMatchIn(l) -> LineKind.Remove; else -> LineKind.Plain })
    }

    private val DIFF_ADD = Regex("^\\s*\\d*\\s*\\+")
    private val DIFF_DEL = Regex("^\\s*\\d*\\s*-(?!-)")
}

/** A tool call in words and lines. */
internal class CallView(val title: String, val place: String, val full: String, val steps: List<Step>, val script: CommandPreview.Script? = null, private val about: String = "") {
    private val all = squash(full + about + place + title)

    /** [line] of the dialog shows part of this request, not something about it. */
    fun owns(line: String): Boolean = squash(line).let { it.isEmpty() || it in all }

    companion object {
        private val SHELL = setOf("bash", "shell", "exec_command", "local_shell", "run_command", "container.exec", "powershell")

        fun isShell(name: String) = name.lowercase() in SHELL

        fun host(url: String) = url.substringAfter("://").substringBefore('/').substringBefore('?').removePrefix("www.")

        fun runTitle(s: CommandPreview.Script): String {
            val run = s.steps.firstOrNull { it.kind != LineKind.Note }
            val t = run?.text ?: return s.steps.firstOrNull()?.text?.substringBefore(" · ")?.replaceFirstChar { it.uppercase() }?.let { if (it.startsWith("Writes ")) "Write " + it.drop(7).substringAfterLast('/') else it } ?: "Run a command"
            return "Run " + if (t.length <= 60) t else t.take(60).trimEnd() + "…"
        }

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
            val about = a.text("description").orEmpty().lineSequence().first().trim()
            if (isShell(c.name)) {
                val full = ToolSummary.commandOf(a) ?: args(a)
                val s = CommandPreview.read(full)
                return CallView(about.ifEmpty { runTitle(s) }, "", full, s.steps, s, about)
            }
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
                val new = (a.a("edits")?.firstOrNull()?.asObj()?.str("new_string") ?: a.str("new_string") ?: a.str("content") ?: a.str("new_source")).orEmpty()
                if (new.lines().map(::squash).any { it.length > 5 && it in body }) 2 else 1
            }
            "webfetch" -> a.str("url")?.let { u -> if (squash(u) in body) 2 else if (h == "fetch" && squash(CallView.host(u)) in all && "://" !in body) 1 else 0 } ?: 0
            "websearch" -> a.str("query")?.let { if (squash(it) in all) 2 else 0 } ?: 0
            "exitplanmode" -> if (h.startsWith("ready to code") || "plan" in d.question.lowercase() || "plan" in body.lowercase() && "proceed" in d.question.lowercase() && h.isEmpty()) 2 else 0
            "askuserquestion" -> if (a.a("questions").orEmpty().any { q -> q.asObj()?.str("question")?.let { squash(it) in all } == true }) 2 else 0
            else -> {
                val m = CallView.mcp(c.name)
                if (h.isNotEmpty() && h != "tool use") return 0
                if (m != null) { if (squash(m.second) in body && squash(m.first) in body) 2 else 0 } else if (squash(c.name) in body) 1 else 0
            }
        }
    }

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
