package dev.dickey.herdroid.backend.approval

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.chat.ClaudeParserV1
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Prompts with the real shapes of Claude Code's screens and transcripts, and made-up content. */
object ApprovalSamples {
    private const val RULE = "────────────────────────────────────────────────────────────"
    const val HOOK = "Hook PreToolUse:Bash requires confirmation for this command: Destructive git command (force push / reset --hard / clean -f / branch -D). User must confirm."

    fun agent(message: String = "permission prompt", kind: BlockedKind = BlockedKind.Permission) =
        Agent("m", "t1", "billing", "Fix the tax rounding", "claude-code", "~/work/billing", AgentState.Blocked, kind, message, 1_800_000_000_000L, program = "claude", promptKey = "1|$message")

    /** The transcript lines of a turn that ends in one waiting call. */
    fun transcript(tool: String, vararg input: Pair<String, Any>): List<String> {
        fun el(v: Any): kotlinx.serialization.json.JsonElement = when (v) {
            is Boolean -> JsonPrimitive(v)
            is List<*> -> JsonArray(v.map { el(it!!) })
            is Map<*, *> -> JsonObject(v.entries.associate { it.key as String to el(it.value!!) })
            else -> JsonPrimitive(v.toString())
        }
        val use = JsonObject(mapOf("type" to JsonPrimitive("tool_use"), "id" to JsonPrimitive("c2"), "name" to JsonPrimitive(tool), "input" to el(input.toMap())))
        return listOf(
            """{"type":"user","uuid":"u1","sessionId":"s","timestamp":"2026-01-05T09:00:00.000Z","message":{"role":"user","content":"Fix the rounding of tax."}}""",
            """{"type":"assistant","uuid":"a1","timestamp":"2026-01-05T09:00:01.000Z","message":{"id":"m1","role":"assistant","content":[{"type":"tool_use","id":"c1","name":"Read","input":{"file_path":"/home/user/work/billing/Tax.kt"}}]}}""",
            """{"type":"user","uuid":"u2","timestamp":"2026-01-05T09:00:02.000Z","message":{"role":"user","content":[{"type":"tool_result","tool_use_id":"c1","content":"fun roundTax()"}]}}""",
            """{"type":"assistant","uuid":"a2","timestamp":"2026-01-05T09:00:03.000Z","message":{"id":"m2","role":"assistant","content":[$use]}}""",
        )
    }

    fun calls(tool: String, vararg input: Pair<String, Any>) = PendingCalls.of(transcript(tool, *input), ClaudeParserV1)

    /** Claude Code's dialog: a rule, a header, what it is about, the question, the answers. */
    fun dialog(header: String, body: List<String>, question: String = "Do you want to proceed?", options: List<String> = listOf("Yes", "No"), before: String = "● Working on it\n\n") =
        before + RULE + "\n $header\n\n" + body.joinToString("\n") { if (it.isBlank()) "" else "   $it" } + "\n\n $question\n" +
            options.mapIndexed { i, o -> (if (i == 0) " ❯ " else "   ") + "${i + 1}. $o" }.joinToString("\n") + "\n\n Esc to cancel · Tab to amend\n"

    // ---- the case from the bug report: a long script, its description, a hook's reason, two answers

    const val SCRIPT_ABOUT = "Rebuild the sample branch with the new tax test"
    val SCRIPT = """
        S=/tmp/work/0380/scratchpad
        R=/home/user/work/billing
        cd "${'$'}R"
        cat > "${'$'}S/TaxTest.kt" <<'EOF'
        package billing

        class TaxTest {
            @Test fun roundsHalfUp() = assertEquals(11, roundTax(10.5))
            @Test fun keepsWholeCents() = assertEquals(10, roundTax(10.0))
        }
        EOF
        cat > "${'$'}S/notes.md" <<'EOF'
        # Notes
        The old branch is removed first.
        EOF
        git branch -D sample/tax
        git switch -c sample/tax
        cp "${'$'}S/TaxTest.kt" src/test/TaxTest.kt
        ./gradlew test --tests '*TaxTest'
        git status --short
    """.trimIndent()

    fun scriptCalls() = calls("Bash", "command" to SCRIPT, "description" to SCRIPT_ABOUT)
    /** The same, as drawn 60 columns wide. */
    val SCRIPT_SCREEN = dialog("Bash command", SCRIPT.lines() + SCRIPT_ABOUT + "" + HOOK.chunkedWords(56))

    // ---- the case from issue #85: a chain whose first line runs on, and a hook that lists every pattern it knows

    const val CHAIN_ABOUT = "Drop the merged tab-map worktree and its branch"
    const val CHAIN_HOOK = "Hook PreToolUse:Bash requires confirmation for this command: Destructive git command (force push / +refspec / remote delete / reset --hard / clean -f / branch -D). User must confirm. Prefer --force-with-lease over --force."
    const val CHAIN_FIRST = "git worktree remove --force ../herdroid-tabmap && git branch -q -D feat/tab-map && git log --oneline -2 feat/tab-map && git push origin :feat/tab-map && git remote prune origin"

    /** 35 lines: the long chain first, then the cleanup around it. */
    val CHAIN = (listOf(CHAIN_FIRST) + listOf(
            "git worktree list",
            "git log --oneline -5",
            "git status --short",
            "rm -rf .gradle/configuration-cache",
            "git branch -a --merged HEAD",
            "git worktree prune",
            "git log --oneline -2",
            "./gradlew test --tests '*TabMapTest'",
            "git diff --stat HEAD~2..HEAD",
            "ls ../herdroid-tabmap",
            "git tag --list 'feat/tab-map*'",
            "git stash list",
            "git branch -v",
            "git rev-parse --short HEAD",
            "grep -rn 'tab-map' README.md",
            "./gradlew :app:compileDebugKotlin",
            "git log --format=%H -1",
            "wc -l README.md",
            "git config --get remote.origin.url",
            "du -sh .gradle",
            "git reflog --date=short -5",
            "ls -la ../",
            "git show --stat HEAD",
            "find . -name '*.orig'",
            "git for-each-ref --format='%(refname)' refs/heads",
            "git check-ignore .gradle",
            "git ls-files --modified",
            "git clean -nd",
            "echo done",
            "pwd",
            "git remote -v",
            "git log --oneline -1 origin/main",
            "git ls-files --others --exclude-standard",
            "date -u +%Y-%m-%dT%H:%M:%SZ",
        )
    ).joinToString("\n")

    fun chainCalls() = calls("Bash", "command" to CHAIN, "description" to CHAIN_ABOUT)
    val CHAIN_SCREEN = dialog("Bash command", CHAIN.lines() + CHAIN_ABOUT + "" + CHAIN_HOOK.chunkedWords(56))
    fun chain() = Approvals.of(agent(), CHAIN_SCREEN, chainCalls())

    private fun String.chunkedWords(width: Int): List<String> = split(' ').fold(mutableListOf("")) { l, w ->
        if (l.last().isEmpty()) l[l.lastIndex] = w else if (l.last().length + 1 + w.length <= width) l[l.lastIndex] = l.last() + " " + w else l += w
        l
    }

    fun script() = Approvals.of(agent(), SCRIPT_SCREEN, scriptCalls())

    fun shortCommand() = Approvals.of(
        agent("Claude needs your permission to use Bash"),
        dialog("Bash command", listOf("./gradlew test --tests '*TaxTest'", "Run the tax tests"), options = listOf("Yes", "Yes, and don't ask again for ./gradlew test commands in /home/user/work/billing", "No")),
        calls("Bash", "command" to "./gradlew test --tests '*TaxTest'", "description" to "Run the tax tests"),
    )

    /** A program without a frame: only its question is on the screen, its own message says what it is about. */
    fun plainQuestion(message: String = "Run: make test", screen: String = "Continue? (y/n) ") = Approvals.of(agent(message), screen, emptyList())

    private const val OLD = "fun roundTax(cents: Double): Long =\n    cents.toLong()\n"
    private const val NEW = "fun roundTax(cents: Double): Long =\n    Math.round(cents)\n"
    fun edit() = Approvals.of(
        agent(),
        dialog(
            "Edit file", listOf("src/billing/Tax.kt", "╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌", "40  fun roundTax(cents: Double): Long =", "41 -    cents.toLong()", "41 +    Math.round(cents)", "╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌"),
            "Do you want to make this edit to Tax.kt?", listOf("Yes", "Yes, allow all edits during this session (shift+tab)", "No"),
        ),
        calls("Edit", "file_path" to "/home/user/work/billing/src/billing/Tax.kt", "old_string" to OLD, "new_string" to NEW, "replace_all" to false),
    )

    fun plan() = Approvals.of(
        agent(),
        dialog(
            "Ready to code?", listOf("Here is Claude's plan:", "", "1. Round instead of truncate in Tax.kt", "2. Add a test for half cents", "3. Run the billing tests"), "Claude has written up a plan and is ready to execute. Would you like to proceed?",
            listOf("Yes, and auto-accept edits", "Yes, and manually approve edits", "No, keep planning"),
        ),
        calls("ExitPlanMode", "plan" to "1. Round instead of truncate in Tax.kt\n2. Add a test for half cents\n3. Run the billing tests"),
    )

    const val QUESTION_SCREEN = "● Two ways to store this.\n\n$RULE\n ☐ Storage\n\nWhere should the tax rates live?\n\n❯ 1. In the database\n     Can change without a release\n  2. In a file\n     Simple, reviewed like code\n  3. Type something.\n$RULE\n  4. Chat about this\n\nEnter to select · ↑/↓ to navigate · Esc to cancel\n"
    fun question() = Approvals.of(
        agent("Claude needs your input", BlockedKind.Question), QUESTION_SCREEN,
        calls("AskUserQuestion", "questions" to listOf(mapOf("question" to "Where should the tax rates live?", "header" to "Storage", "options" to listOf(mapOf("label" to "In the database", "description" to "Can change without a release"))))),
    )
}
