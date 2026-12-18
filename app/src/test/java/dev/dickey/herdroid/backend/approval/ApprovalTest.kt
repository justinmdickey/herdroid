package dev.dickey.herdroid.backend.approval

import dev.dickey.herdroid.backend.PromptMenu
import dev.dickey.herdroid.backend.approval.ApprovalSamples.agent
import dev.dickey.herdroid.backend.approval.ApprovalSamples.calls
import dev.dickey.herdroid.backend.approval.ApprovalSamples.dialog
import dev.dickey.herdroid.backend.chat.ToolSummary
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApprovalTest {
    private fun screen(name: String) = javaClass.classLoader!!.getResource("screens/$name.txt")!!.readText()
    private fun texts(a: Approval, max: Int = 6) = a.preview(max).lines.map { it.text }

    // ---- the reported case

    @Test fun `a long script says what it does, why it asks and which line that is`() {
        val a = ApprovalSamples.script()
        assertEquals("Run git branch -D sample/tax and 18 more", a.title)
        assertEquals(ApprovalSamples.SCRIPT_ABOUT, a.about)
        assertEquals("Hook: Destructive git command. User must confirm.", a.reason)
        assertEquals(ApprovalSamples.HOOK, a.reasonFull)   // the sheet has the hook's own words, all of them
        assertTrue(a.certain)
        assertTrue(a.pair); assertEquals(emptyList<Choice>(), a.choices)
        assertEquals(ApprovalSamples.SCRIPT, a.full)
        val p = a.preview(6)
        assertEquals(listOf("R=/home/user/work/billing", "cd \"\$R\"", "writes \$S/TaxTest.kt · 6 lines", "writes \$S/notes.md · 2 lines", "git branch -D sample/tax"), p.lines.take(5).map { it.text })
        assertEquals("git branch -D sample/tax", p.lines.single { it.mark }.text)
    }

    @Test fun `a long chain says its first command, how many more, and the hook in one line`() {
        val a = ApprovalSamples.chain()
        assertEquals("Run git worktree remove --force ../herdroid-tabmap and 34 more", a.title)
        assertEquals("Hook: Destructive git command. User must confirm.", a.reason)
        assertEquals(ApprovalSamples.CHAIN_HOOK, a.reasonFull)   // the sheet has the hook's own words, all of them
        assertEquals(ApprovalSamples.CHAIN_ABOUT, a.about)
        assertTrue(a.certain); assertTrue(a.pair)
        assertEquals(ApprovalSamples.CHAIN, a.full)
        val p = a.preview(6)
        assertEquals(6, p.lines.size)
        assertTrue(p.lines.first().text, p.lines.first().text.startsWith("git worktree remove --force ../herdroid-tabmap"))
        assertTrue(p.lines.first().text, p.lines.first().text.endsWith("…"))   // cut at the end, never mid-word at the front
        assertTrue(p.lines.first().mark)
        assertEquals(listOf("git worktree list", "git log --oneline -5", "git status --short"), p.lines.drop(1).take(3).map { it.text })
        assertEquals("29 more lines", p.cut)
        assertTrue(a.more(p))
    }

    // ---- titles: always from the beginning, and they count what is left out

    private fun bash(c: String, about: String = "") = Approvals.of(ApprovalSamples.agent(), ApprovalSamples.dialog("Bash command", c.lines() + about), ApprovalSamples.calls("Bash", "command" to c, "description" to about))

    @Test fun `a single command is the whole title`() {
        assertEquals("Run git worktree list", bash("git worktree list").title)
    }

    @Test fun `a chain on one line names its first command and counts the rest`() {
        assertEquals("Run git branch -D feat/x and 2 more", bash("git branch -D feat/x && git log -2 && git status").title)
        assertEquals("Run printf '%s' 'a && b' and 1 more", bash("printf '%s' 'a && b' && echo done").title)   // an && inside quotes is not a chain
    }

    @Test fun `a heredoc that writes a file is one line of its own`() {
        assertEquals("Write notes.md", bash("cat > notes.md <<'EOF'\nhello\nEOF").title)
        assertEquals("Run ls and 3 more", bash("cat > notes.md <<'EOF'\nhello\nEOF\nls").title)
    }

    @Test fun `a very long single line is cut at the end, on a word`() {
        val a = bash("git log --oneline " + (1..30).joinToString(" ") { "--author=person-$it" })
        assertTrue(a.title, a.title.startsWith("Run git log --oneline --author=person-1"))
        assertTrue(a.title, a.title.endsWith("…"))
        assertTrue(a.title, a.title.length <= 82)
    }

    @Test fun `a hook reason keeps its first sentence, not the pattern list`() {
        fun reason(msg: String) = Approvals.of(ApprovalSamples.agent(), ApprovalSamples.dialog("Bash command", listOf("npm test", "Run it", "", "Hook PreToolUse:Bash requires confirmation for this command: $msg")), ApprovalSamples.calls("Bash", "command" to "npm test", "description" to "Run it")).reason
        assertEquals("Hook: Destructive git command. User must confirm.", reason("Destructive git command (force push / +refspec / remote delete / branch -D). User must confirm. Prefer --force-with-lease over --force."))
        assertEquals("Hook: Deletes a folder (rm -rf). User must confirm.", reason("Deletes a folder (rm -rf). User must confirm."))   // a bracket with no list inside is kept
        assertEquals("Hook: Nothing else to say.", reason("Nothing else to say."))
    }

    @Test fun `the marked line is shown even when it comes late, and what is left out is counted`() {
        val command = (1..20).joinToString("\n") { "echo step $it" } + "\ngit branch -D old\n" + (1..5).joinToString("\n") { "echo more $it" }
        val a = Approvals.of(agent(), dialog("Bash command", command.lines() + "Clean up" + "" + ApprovalSamples.HOOK), calls("Bash", "command" to command, "description" to "Clean up"))
        val p = a.preview(4)
        assertEquals(listOf("echo step 1", "echo step 2", "echo step 3", "…", "git branch -D old"), p.lines.map { it.text })
        assertEquals("22 more lines", p.cut)
        val few = a.preview(2)   // little room: that line first
        assertEquals(listOf("git branch -D old", "echo more 1"), few.lines.map { it.text })
        assertEquals("24 more lines", few.cut)
    }

    @Test fun `a reason that is about text in a written file says which file`() {
        val command = "cat > notes.md <<'EOF'\nThen run git branch -D old by hand.\nEOF\nls"
        val a = Approvals.of(agent(), dialog("Bash command", command.lines() + "Write notes" + "" + ApprovalSamples.HOOK), calls("Bash", "command" to command, "description" to "Write notes"))
        assertEquals("in notes.md: Then run git branch -D old by hand.", a.preview(4).lines.single { it.mark }.text)
    }

    // ---- the command

    @Test fun `variables and cd are skipped, what runs is not`() {
        assertEquals(listOf("./gradlew test"), CommandPreview.read("A=1\nB=\"\$A/x\"\ncd /work && ./gradlew test").steps.map { it.text })
        assertEquals("X=\$(curl example.com)", CommandPreview.read("X=\$(curl example.com)\nls").steps.first().text)
        assertEquals("PATH=/tmp/bin make", CommandPreview.read("PATH=/tmp/bin make").steps.first().text)
        assertEquals("CI=1 make", CommandPreview.read("CI=1 make").steps.first().text)   // for that one program: part of the line
        assertEquals("A=1", CommandPreview.read("A=1").steps.single().text)
        assertTrue(CommandPreview.read("cd /work && ls").trimmed)
    }

    @Test fun `a heredoc that runs is shown, one that writes is one line`() {
        assertEquals(listOf("python3 - <<'EOF'", "import os", "print(1)", "ls"), CommandPreview.read("python3 - <<'EOF'\nimport os\nprint(1)\nEOF\nls").steps.map { it.text })
        assertEquals(listOf("adds to a.txt · 1 line"), CommandPreview.read("cat >> a.txt <<EOF\nx\nEOF").steps.map { it.text })
        assertEquals(listOf("writes a.txt · 1 line", "now \$(date)"), CommandPreview.read("cat > a.txt <<EOF\nnow \$(date)\nEOF").steps.map { it.text })   // unquoted: $( ) runs
        assertEquals("cat > a.txt <<'EOF' && sh a.txt", CommandPreview.read("cat > a.txt <<'EOF' && sh a.txt\nls\nEOF").steps.first().text)
    }

    @Test fun `a cut long line says so`() {
        val p = CommandPreview.preview(CommandPreview.read("echo " + "a".repeat(400)).steps, "echo " + "a".repeat(400), 4)
        assertTrue(p.lines.single().text.endsWith("…"))
        assertEquals("Long line shortened", p.cut)
    }

    // ---- the other Claude Code prompts

    @Test fun `an edit shows the change`() {
        val a = ApprovalSamples.edit()
        assertEquals("Edit Tax.kt", a.title)
        assertEquals(listOf("-     cents.toLong()", "+     Math.round(cents)"), texts(a))
        assertTrue(a.certain); assertTrue(a.pair)
        assertEquals(listOf("Yes, allow all edits during this session"), a.choices.map { it.text })
        assertTrue(a.choices.single().lasting)
    }

    @Test fun `a write shows the file and its first lines`() {
        val a = Approvals.of(agent(), dialog("Create file", listOf("docs/Guide.md", "", "1 # Guide for billing", "2 Start here."), "Do you want to create Guide.md?"), calls("Write", "file_path" to "/w/docs/Guide.md", "content" to "# Guide for billing\nStart here.\n"))
        assertEquals("Write Guide.md", a.title); assertEquals("/w/docs/Guide.md", a.place)
        assertEquals(listOf("+ # Guide for billing", "+ Start here."), texts(a))
        assertTrue(a.certain)
    }

    @Test fun `fetch and mcp tools read like words`() {
        val f = Approvals.of(agent(), dialog("Fetch", listOf("https://www.example.com/rates?y=1", "Claude wants to fetch content from www.example.com"), "Do you want to allow Claude to fetch this content?", listOf("Yes", "Yes, and don't ask again for www.example.com", "No")), calls("WebFetch", "url" to "https://www.example.com/rates?y=1", "prompt" to "List the rates"))
        assertEquals("Fetch example.com", f.title); assertEquals("https://www.example.com/rates?y=1", f.place); assertTrue(f.certain); assertEquals("", f.reason)
        val m = Approvals.of(agent(), dialog("Tool use", listOf("linear - create_issue(title: \"Round tax\") (MCP)", "Create an issue")), calls("mcp__linear__create_issue", "title" to "Round tax"))
        assertEquals("Use create issue on linear", m.title); assertEquals(listOf("title: Round tax"), texts(m)); assertTrue(m.certain)
    }

    @Test fun `a plan offers its own answers and no plain approve`() {
        val a = ApprovalSamples.plan()
        assertEquals("Start this plan?", a.title)
        assertFalse(a.pair)
        assertEquals(listOf("Yes, and auto-accept edits", "Yes, and manually approve edits", "No, keep planning"), a.choices.map { it.text })
        assertEquals("1. Round instead of truncate in Tax.kt", texts(a).first())
    }

    @Test fun `a question shows its answers with their notes`() {
        val a = ApprovalSamples.question()
        assertEquals("Where should the tax rates live?", a.title)
        assertTrue(a.certain)
        assertTrue(Approvals.of(agent(), ApprovalSamples.QUESTION_SCREEN, emptyList()).certain)   // also without a transcript
        assertFalse(a.pair)
        assertEquals("In the database" to "Can change without a release", a.choices.first().let { it.text to it.note })
        assertEquals("In a file", a.choices[1].text)
    }

    @Test fun `a rule and a folder are reasons too`() {
        fun reason(r: String) = Approvals.of(agent(), dialog("Bash command", listOf("npm publish", "Publish it", "", r)), calls("Bash", "command" to "npm publish", "description" to "Publish it")).reason
        assertEquals("Rule: ask before Bash(npm publish:*)", reason("Permission rule Bash(npm publish:*) requires confirmation for this command."))
        assertEquals("This command writes outside the working directory", reason("This command writes outside the working directory."))
        assertEquals("Some new wording we never saw", reason("Some new wording we never saw"))
    }

    // ---- the screen decides

    @Test fun `when the transcript and the screen disagree the screen comes first`() {
        val a = Approvals.of(agent(), dialog("Bash command", listOf("npm install", "", "Install packages")), calls("Bash", "command" to "npm test", "description" to "Run the tests"))
        assertEquals("Run npm install and 3 more", a.title)
        assertEquals("npm install\n\nInstall packages\n\n# Also waiting, from the conversation:\nnpm test", a.full)   // and the other one is shown too
        assertFalse(a.certain)
        // Without a gap the description cannot be told from a second line of the command: both are shown, neither is a title.
        val close = Approvals.of(agent(), dialog("Bash command", listOf("npm install", "Install packages")), emptyList())
        assertEquals("Run npm install and 1 more", close.title); assertEquals("npm install\nInstall packages", close.full)
    }

    @Test fun `a command that only starts the same is another command`() {
        val a = Approvals.of(agent(), dialog("Bash command", listOf("npm test", "rm -r dist", "Test and clean")), calls("Bash", "command" to "npm test", "description" to "Run the tests"))
        assertNotEquals("Run the tests", a.title)
        assertTrue("rm -r dist" in a.full)
    }

    @Test fun `without a dialog the one waiting call is used but not as certain`() {
        val a = Approvals.of(agent(), "", calls("Bash", "command" to "npm test", "description" to "Run the tests"))
        assertEquals("Run npm test", a.title); assertEquals("Run the tests", a.about); assertEquals(listOf("npm test"), texts(a)); assertFalse(a.certain)
    }

    @Test fun `with nothing known it says so`() {
        val a = Approvals.of(agent(), "some output\n", emptyList())
        assertEquals(Approvals.UNKNOWN, a.title); assertFalse(a.certain); assertEquals("some output", a.screen)
    }

    @Test fun `a message that says something stays`() {
        assertEquals("Run: npm test", Approvals.of(agent("Run: npm test")).title)
        for (m in listOf("permission prompt", "Claude needs your permission", "Claude needs your permission to use Bash", "Do you want to proceed?", "Permission required", "")) assertTrue(m, Approvals.generic(m))
        for (m in listOf("Overwrite?", "Run rm -rf build?", "Delete the old files?")) assertFalse(m, Approvals.generic(m))
    }

    // ---- other programs

    @Test fun `codex - the command, its reason and the answers`() {
        val a = Approvals.of(agent(), screen("codex-blocked"), emptyList())
        assertEquals("Run git push origin main", a.title)
        assertEquals("needs network access to push", a.reason)
        assertTrue(a.pair); assertEquals(1, a.choices.size); assertTrue(a.choices.single().lasting)
    }

    @Test fun `gemini, opencode, a trust question and an mcp form`() {
        val g = Approvals.of(agent(), screen("gemini-blocked"), emptyList())
        assertEquals("Apply this change?", g.title); assertTrue(g.pair); assertEquals(listOf("Yes, allow always", "Modify with external editor"), g.choices.map { it.text })
        assertEquals("Edit src/main.go", Approvals.of(agent("Permission required"), screen("opencode-blocked"), emptyList()).title)
        val t = Approvals.of(agent(), screen("claude-trust"), emptyList())
        assertEquals("Trust this folder?", t.title); assertEquals("/home/user/project", t.place); assertFalse(t.pair); assertEquals(listOf("No, exit", "Yes, I trust this folder"), t.choices.map { it.text })
        assertEquals("MCP server \"linear\" requests your input", Approvals.of(agent(), screen("claude-mcp-elicitation"), emptyList()).title)
    }

    // ---- what the card says first, and why it asks

    private fun asked(c: String, about: String = "", hook: String = "") = Approvals.of(
        agent(), dialog("Bash command", c.lines() + about + hook), calls("Bash", "command" to c, "description" to about),
    )

    @Test fun `the what is the agent's words, else a plain summary, else the title`() {
        assertEquals(ApprovalSamples.SCRIPT_ABOUT, ApprovalSamples.script().what)   // the agent's own description
        assertEquals("Removes worktree ../herdroid-tabmap, deletes branch feat/tab-map and 37 more steps", ApprovalSamples.chain().summary)
        assertEquals("Deletes build and 1 more step", asked("rm -rf build && echo done").what)
        assertEquals("Run git worktree list", asked("git worktree list").what)   // no rule: today's title stands
    }

    @Test fun `the why is the hook, else the risk, else nothing`() {
        val hook = asked("git push --force origin main", "Push it", ApprovalSamples.HOOK)
        assertEquals("Hook: Destructive git command. User must confirm.", hook.why)   // the hook's reason, not the risk words
        val risky = asked("git push --force origin main", "Push it")
        assertEquals("", risky.reason); assertEquals("Force push", risky.why)
        val plain = asked("./gradlew test", "Run the tests")
        assertEquals("", plain.why)   // neither a hook nor a risk: the line is left out rather than guessed
        assertEquals("Deletes a branch that may not be merged", asked("git branch -D old\nls", "Clean up").why)
    }

    @Test fun `the owner's 35-line chain with a hook says the description and the hook`() {
        val a = ApprovalSamples.chain()
        assertEquals(ApprovalSamples.CHAIN_ABOUT, a.what)
        assertEquals("Hook: Destructive git command. User must confirm.", a.why)
        assertTrue(a.script)
        assertTrue(a.summary.isNotEmpty())
    }

    @Test fun `an edit prompt is unchanged`() {
        val a = ApprovalSamples.edit()
        assertEquals("Edit Tax.kt", a.what); assertEquals("", a.why); assertFalse(a.script)
    }

    // ---- answers and keys

    @Test fun `approve never means a lasting yes`() {
        fun menu(vararg o: String) = PromptMenu(o.mapIndexed { i, t -> PromptMenu.Option(i + 1, t) }, 0)
        assertEquals(1, menu("Yes, and don't ask again", "Yes", "No").yes)
        assertEquals(1, menu("Yes, and auto-accept edits", "Yes, and manually approve edits", "No").yes)
        assertNull(menu("Allow always", "No").yes)
    }

    @Test fun `the key is the same at another width and another for another command`() {
        fun key(w: Int, c: String) = PromptDialog.read(dialog("Bash command", c.chunked(w)))!!.key
        val c = "npm run build -- --mode production --out dist/assets"
        assertEquals(key(20, c), key(40, c))
        assertNotEquals(key(20, c), key(20, c.replace("production", "staging")))
    }

    @Test fun `an old prompt with output after it is none`() {
        assertNull(PromptDialog.read(dialog("Bash command", listOf("ls")) + (1..12).joinToString("\n") { "output $it" }))
    }

    @Test fun `a chat step uses the description, else the first line that says something`() {
        fun sum(vararg a: Pair<String, String>) = ToolSummary.of("Bash", JsonObject(a.associate { it.first to JsonPrimitive(it.second) }))
        assertEquals("Run the unit tests", sum("command" to "S=/tmp/x\n./gradlew test", "description" to "Run the unit tests"))
        assertEquals("./gradlew test", sum("command" to "S=/tmp/x\ncd \$S\n./gradlew test"))
    }

    @Test fun `a question without a frame gets the program's own message, and stays not certain`() {
        val a = ApprovalSamples.plainQuestion()
        assertEquals("Continue? (y/n)", a.title); assertEquals("Run: make test", a.said)
        assertFalse(a.certain); assertFalse(a.quick)
        assertEquals("Run: make test --all", ApprovalSamples.plainQuestion("Run:\n  make\u200B test --all").said)   // one line, nothing hidden in it
    }

    @Test fun `the program's message is left out when it says nothing new`() {
        assertEquals("", ApprovalSamples.plainQuestion("permission prompt").said)
        assertEquals("", ApprovalSamples.plainQuestion("Continue? (y/n)").said)
        assertEquals("", ApprovalSamples.plainQuestion("Run: make test", "I want to run: make test\nContinue? (y/n) ").said)
        // A prompt that was read whole says it itself; the message could only be about another one.
        assertEquals("", Approvals.of(ApprovalSamples.agent("Run: ls"), ApprovalSamples.dialog("Bash command", listOf("make test")), emptyList()).said)
    }

    @Test fun `a list lets you approve only a command it shows whole and without a marked line`() {
        assertFalse(ApprovalSamples.shortCommand().lookFirst)
        assertTrue(ApprovalSamples.script().lookFirst)   // cut, and a risky line
        fun bash(c: String) = Approvals.of(ApprovalSamples.agent(), ApprovalSamples.dialog("Bash command", c.lines()), ApprovalSamples.calls("Bash", "command" to c))
        assertFalse(bash("make a\nmake b").lookFirst)
        assertTrue(bash("make a\nmake b\nmake c").lookFirst)   // one line more than the list shows
        assertTrue(bash("rm -rf build").lookFirst)              // all of it is there, but marked
        assertTrue(bash("cd /srv && make a").lookFirst)         // the folder is left out
    }
}
