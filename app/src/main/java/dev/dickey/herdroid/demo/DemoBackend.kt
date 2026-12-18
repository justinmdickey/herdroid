package dev.dickey.herdroid.demo

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.CoreMachine
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.backend.ServerInfo
import dev.dickey.herdroid.backend.StartSpec
import dev.dickey.herdroid.backend.StartWhat
import dev.dickey.herdroid.backend.StartTemplate
import dev.dickey.herdroid.backend.TemplateRead
import dev.dickey.herdroid.backend.TemplateSave
import dev.dickey.herdroid.backend.HostProbe
import dev.dickey.herdroid.backend.SpaceLayout
import dev.dickey.herdroid.backend.SpaceTarget
import dev.dickey.herdroid.backend.core.SpacesDoc
import kotlinx.coroutines.awaitCancellation
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A fake server for the demo mode and previews: no network, a few agents that react to what you send. */
class DemoBackend(private val machineId: String, private val nowMs: () -> Long = System::currentTimeMillis) : HerdrBackend {
    override val kind = BackendKind.Core
    private val _agents = MutableStateFlow(seed())
    override val agents: StateFlow<List<Agent>> = _agents.asStateFlow()
    override val serverInfo: StateFlow<ServerInfo?> = MutableStateFlow(ServerInfo("demo", "demo"))
    override val latencyMs: StateFlow<Long?> = MutableStateFlow(12L)
    /** The demo core knows two more machines, so the add screen shows the suggestions in demo mode too. */
    override val knownMachines: StateFlow<List<CoreMachine>> = MutableStateFlow(
        listOf(CoreMachine("build-box", "dev@build-box"), CoreMachine("edge-1", "ops@edge-1", temporary = true)),
    )
    private val screens = HashMap<String, String>()
    /** What you sent, by agent id, with when it lands in the transcript: a moment later, as with a real agent. */
    private val said = HashMap<String, List<Pair<Long, String>>>()

    /** The demo machine's `herdr-app` document: the same shape and the same edits as a real core's, so the demo's spaces behave like real ones. */
    private var doc = seedDoc()
    private val _layout = MutableStateFlow<SpaceLayout?>(SpacesDoc.parse(doc))
    override val layout: StateFlow<SpaceLayout?> = _layout.asStateFlow()

    private fun seedDoc(): JsonObject {
        fun space(id: String, name: String, folder: String, vararg terminals: String) = JsonObject(mapOf(
            "id" to JsonPrimitive(id), "name" to JsonPrimitive(name), "folder" to JsonPrimitive(folder),
            "tabs" to JsonArray(terminals.map { t -> SpacesDoc.newTab("tab-$id-$t", "", listOf(t)) { "pane-$it" } }),
        ))
        // One tab holding several terminals (the tab map's subject); the last pane has no terminal, so the map can show a Gone tile.
        fun spaceTab(id: String, name: String, folder: String, tabId: String, terminals: List<String>) = JsonObject(mapOf(
            "id" to JsonPrimitive(id), "name" to JsonPrimitive(name), "folder" to JsonPrimitive(folder),
            "tabs" to JsonArray(listOf(SpacesDoc.newTab(tabId, "", terminals) { "pane-$it" })),
        ))
        val spaces = if (machineId.endsWith("a")) listOf(
            space("sp-billing", "billing-api", "~/work/billing", "t1"),
            // An empty one: a space stays after its last session leaves, so the demo shows one.
            JsonObject(mapOf("id" to JsonPrimitive("sp-idle"), "name" to JsonPrimitive("side-idea"), "folder" to JsonPrimitive("~/work/side"), "tabs" to JsonArray(emptyList()))),
            space("sp-app", "web-app", "~/work/app", "t3", "t4"),
            space("sp-docs", "docs-site", "~/work/docs", "t2"),
            spaceTab("sp-store", "storefront", "~/work/store", "tab-store-main", listOf("t8", "t9", "t10", "t11")),
        ) else listOf(space("sp-infra", "infra", "~/infra", "t1"))
        return JsonObject(mapOf("spaces" to JsonArray(spaces)))
    }

    private fun edit(f: (JsonObject) -> JsonObject) { doc = f(doc); _layout.value = SpacesDoc.parse(doc) }

    private fun seed(): List<Agent> = seedRaw().map { it.copy(seenSync = it.state != AgentState.None, keepSync = true, sessionId = if (it.programKind == dev.dickey.herdroid.backend.AgentProgram.Claude) DemoTranscript.session(it.id) else "") }

    private fun seedRaw(): List<Agent> {
        val now = nowMs()
        return if (machineId.endsWith("a")) listOf(
            Agent(machineId, "t1", "api-refactor", "Migrate the billing module", "claude-code", "~/work/billing", AgentState.Blocked, BlockedKind.Permission, "Run: rm -rf build/", now - 90_000),
            Agent(machineId, "t2", "docs", "Rewrite the install guide", "claude-code", "~/work/docs", AgentState.Working, sinceMs = now - 600_000),
            Agent(machineId, "t3", "tests", "Fix the flaky login test", "claude-code", "~/work/app", AgentState.Done, message = "All 212 tests pass", sinceMs = now - 240_000, turn = 2, seen = 1),
            // A parent with three helpers, one of them blocked: the parent sorts as blocked and names it.
            Agent(machineId, "t4", "release", "Cut the 2.1 release", "claude-code", "~/work/app", AgentState.Working, sinceMs = now - 900_000),
            Agent(machineId, "t5", "changelog", "Write the release notes", "claude-code", "~/work/app", AgentState.Working, sinceMs = now - 800_000, parentId = "t4"),
            Agent(machineId, "t6", "publish", "Push the tag", "claude-code", "~/work/app", AgentState.Blocked, BlockedKind.Permission, "Run: git push origin v2.1", now - 60_000, parentId = "t4"),
            Agent(machineId, "t7", "smoke-test", "Check the staging build", "claude-code", "~/work/app", AgentState.Idle, sinceMs = now - 700_000, parentId = "t4"),
            // A tab of three panes in its own space (the tab map), one of them waiting on an answer.
            Agent(machineId, "t8", "pricing", "Move prices into the new service", "claude-code", "~/work/store", AgentState.Working, sinceMs = now - 300_000),
            Agent(machineId, "t9", "checkout", "Pick a payment gateway", "claude-code", "~/work/store", AgentState.Blocked, BlockedKind.Question, "Stripe or Adyen?", now - 45_000),
            Agent(machineId, "t10", "stock", "Sync the stock counts", "claude-code", "~/work/store", AgentState.Done, message = "38 checks pass", sinceMs = now - 120_000, turn = 1, seen = 1),
        ) else listOf(
            Agent(machineId, "t1", "infra", "Which region should the bucket use?", "claude-code", "~/infra", AgentState.Blocked, BlockedKind.Question, "eu-west-1 or us-east-1?", now - 30_000),
            Agent(machineId, "t2", "scratch", "", "shell", "~", AgentState.Idle, sinceMs = now - 3_600_000),
        )
    }

    override suspend fun run() { awaitCancellation() }

    /** The chat view's two commands, answered from [DemoTranscript]: where the file is, then its bytes. */
    override suspend fun readOutput(command: String, maxBytes: Int, timeoutMs: Long): ByteArray? {
        val id = DemoTranscript.agentIn(command)
        val bytes = DemoTranscript.with(said[id].orEmpty().filter { it.first <= nowMs() }, push = id == "t6")
        if (command.contains("wc -c")) {
            val offset = command.trim().split(' ').takeLast(3).first().trim('\'').toLongOrNull() ?: -1
            val size = bytes.size.toLong()
            val start = if (offset < 0) 0 else offset
            return ("S $size $start\n").toByteArray() + (if (start < size) bytes.copyOfRange(start.toInt(), size.toInt()) else ByteArray(0))
        }
        return ("T\t" + DemoTranscript.path(id) + "\t" + bytes.size + "\t0\n").toByteArray()
    }

    /** The shared seen mark, like herdr-core: unread (Done) while the turn is past it, Idle once it is looked at. */
    override suspend fun setSeen(id: String, turn: Long) = set(id) {
        val state = when { it.state == AgentState.Done && turn >= it.turn -> AgentState.Idle; it.state == AgentState.Idle && turn < it.turn -> AgentState.Done; else -> it.state }
        it.copy(seen = turn, state = state)
    }

    private fun find(id: String) = _agents.value.firstOrNull { it.id == id }

    override suspend fun readScreen(id: String, historyLines: Int): ScreenText {
        val a = find(id) ?: return ScreenText("")
        screens[id]?.let { return ScreenText(it) }
        return ScreenText(
            when (a.state) {
                AgentState.Blocked -> if (a.kind == BlockedKind.Question) DemoPrompts.region else if (a.id == "t6") DemoPrompts.push else DemoPrompts.script
                AgentState.Working -> "● Reading docs/install.md\n● Rewriting the prerequisites section\n\n  Thinking...\n"
                AgentState.Done -> "● All tests pass\n\n  212 passed, 0 failed in 41s\n  Report: https://example.com/runs/212\n  Next: Server/t1 can deploy, t5 has the notes.\n\n> \n"
                else -> "$ \n"
            },
        )
    }

    private fun set(id: String, f: (Agent) -> Agent) = _agents.update { l -> l.map { if (it.id == id) f(it) else it } }

    override suspend fun sendText(id: String, text: String, force: Boolean): SendResult {
        val a = find(id) ?: return SendResult.Sent
        if (a.state == AgentState.Blocked && !force) return SendResult.Refused("Waiting on an answer. Send anyway?")
        screens[id] = (screens[id] ?: readScreen(id).text) + "\n> $text\n"
        said[id] = said[id].orEmpty() + (nowMs() + DemoTranscript.DELAY_MS to text)
        set(id) { it.copy(state = AgentState.Working, kind = null, message = "", sinceMs = nowMs()) }
        return SendResult.Sent
    }

    override suspend fun sendKeys(id: String, keys: List<String>) {
        val a = find(id) ?: return
        // Any key the waiting agent is sent answers it, whatever the saved quick keys spell: the demo does not parse the answer.
        if (a.state == AgentState.Blocked && keys.isNotEmpty()) {
            set(id) { it.copy(state = AgentState.Working, kind = null, message = "", sinceMs = nowMs()) }
            screens[id] = "● Continuing\n\n  Thinking...\n"
        }
    }

    override suspend fun interrupt(id: String) { set(id) { it.copy(state = AgentState.Idle, sinceMs = nowMs()) } }

    override suspend fun startAgent(spec: StartSpec): String {
        val id = "t${_agents.value.size + 1}"
        val label = spec.name ?: when (val w = spec.what) {
            StartWhat.Shell -> "shell"
            is StartWhat.Line -> w.text
            is StartWhat.Program -> w.argv.joinToString(" ")
            is StartWhat.Template -> w.name
        }
        _agents.update { it + Agent(machineId, id, label, "", "", spec.cwd.orEmpty(), if (spec.what == StartWhat.Shell) AgentState.None else AgentState.Working, sinceMs = nowMs()) }
        spec.space?.let { t ->
            edit { SpacesDoc.place(it, t.spaceId ?: SpacesDoc.newId("sp"), t.name, spec.cwd.orEmpty(), SpacesDoc.newId("tb"), id, SpacesDoc.newId("p")) }
        }
        return id
    }

    override suspend fun gitInfo(dir: String): dev.dickey.herdroid.backend.GitInfo? = DemoChanges.info(dir)

    override suspend fun changes(dir: String) = DemoChanges.list(dir)

    override suspend fun fileDiff(dir: String, file: dev.dickey.herdroid.backend.ChangedFile) = DemoChanges.diff(dir, file)

    override suspend fun files(dir: String, path: String) = DemoFiles.open(dir, path)

    /** A fake repository with three worktrees, one with changes, so the worktrees screen shows without a server. Adds and removes apply here. */
    private val trees = mutableListOf(
        dev.dickey.herdroid.backend.Worktree("/home/demo/work/app", "main", main = true),
        dev.dickey.herdroid.backend.Worktree("/home/demo/.herdr/worktrees/app/fix-login", "fix/login"),
        dev.dickey.herdroid.backend.Worktree("/home/demo/.herdr/worktrees/app/release-notes", "release-notes", dirty = true),
    )

    override suspend fun worktrees(dir: String): dev.dickey.herdroid.backend.WorktreesResult? =
        if (dir.isBlank()) null else dev.dickey.herdroid.backend.WorktreesResult.Ok(trees.toList())

    override suspend fun branchExists(dir: String, branch: String): Boolean = trees.any { it.branch == branch }

    override suspend fun addWorktree(dir: String, branch: String, folder: String): dev.dickey.herdroid.backend.WorktreeWrite {
        trees += dev.dickey.herdroid.backend.Worktree(folder.replaceFirst("~", "/home/demo"), branch)
        return dev.dickey.herdroid.backend.WorktreeWrite.Done("Preparing worktree (new branch '$branch')")
    }

    override suspend fun removeWorktree(dir: String, path: String, force: Boolean): dev.dickey.herdroid.backend.WorktreeWrite {
        if (!trees.removeAll { it.path == path }) return dev.dickey.herdroid.backend.WorktreeWrite.Failed("'$path' is not a valid path")
        return dev.dickey.herdroid.backend.WorktreeWrite.Done(null)
    }

    override suspend fun vitals() = dev.dickey.herdroid.backend.Vitals(cpu = 23, mem = if (machineId == "demo-b") 91 else 54, disk = 62, load = 0.84)

    override suspend fun probeHost() = HostProbe("/home/demo", listOf("claude", "pi"))

    /** The demo's template files, in memory: a save lands and the list shows it, as on a machine. */
    private var templates0 = DEMO_TEMPLATES

    override suspend fun templates(): List<StartTemplate> = templates0.map { (name, text) -> StartTemplate(name, described(text)) }

    override suspend fun templateNames(): List<String> = templates0.keys.toList()

    override suspend fun templateText(name: String) = templates0[name]?.let { TemplateRead.Text(it) } ?: TemplateRead.Gone

    override suspend fun writeTemplate(name: String, text: String): TemplateSave {
        templates0 = templates0 + (name to text)
        return TemplateSave.Saved
    }

    override suspend fun moveToSpace(id: String, alsoIds: List<String>, to: SpaceTarget) = edit {
        val fresh = if (to.spaceId == null) SpacesDoc.NewSpace(to.name, find(id)?.cwd.orEmpty()) else null
        SpacesDoc.move(it, listOf(id) + alsoIds, to.spaceId ?: SpacesDoc.newId("sp"), SpacesDoc.newId("tb"), mapOf(id to SpacesDoc.newId("p")), fresh)
    }

    /** The demo's terminals carry no labels, so a space that goes simply stops listing them: they are in "No space". */
    override suspend fun deleteSpace(spaceId: String): List<String> {
        val before = SpacesDoc.parse(doc).spaces.firstOrNull { it.id == spaceId }?.terminals.orEmpty()
        edit { SpacesDoc.deleteSpace(it, spaceId) }
        return before
    }

    override suspend fun setKeep(id: String, keep: Boolean) = set(id) { it.copy(keep = keep) }

    override suspend fun kill(id: String) { _agents.update { l -> l.filterNot { it.id == id } } }
}

/** The description a template file states in its frontmatter, the way `templates.list` reports it. */
private fun described(text: String): String =
    text.lineSequence().firstOrNull { it.startsWith("description:") }?.substringAfter(':')?.trim().orEmpty()

/** Two template files, as herdr-core keeps them: frontmatter, then the instructions the template sends with the task. */
private val DEMO_TEMPLATES: Map<String, String> = mapOf(
    "reviewer" to """---
name: reviewer
description: Read-only review of a change
command: pi
---

Review the diff of this folder. Read-only: no edits, no commits.
Report what worries you, worst first, with the file and the line.
""".trimIndent() + "\n",
    "fix-issue" to """---
name: fix-issue
description: Fix the reported issue
command: claude
---

The task names an issue. Read it, find the cause, fix it and run the tests.
Say what was wrong in one line before you change anything.
""".trimIndent() + "\n",
)
