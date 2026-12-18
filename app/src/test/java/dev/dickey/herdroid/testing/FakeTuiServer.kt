package dev.dickey.herdroid.testing

import dev.dickey.herdroid.backend.core.LineChannel
import dev.dickey.herdroid.backend.tui.TuiJson
import dev.dickey.herdroid.backend.tui.TuiLinkOpener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** One pane of the fake TUI. [raw] replaces the generated AgentInfo (to test odd payloads). */
class FakePane(
    val id: String,
    var status: String = "idle",
    var name: String? = null,
    var agent: String? = "claude",
    var title: String? = null,
    var screen: String = "",
    var seq: Long = 1,
    var raw: JsonElement? = null,
    /** The pane's own label (`pane.rename`); null = none. */
    var label: String? = null,
    var terminalTitle: String? = null,
    var workspace: String = "w1",
    /** The pane's tab (`session.snapshot`): null = the workspace's first tab, as a pane started alone gets. */
    var tab: String? = null,
    /** The detection rule `agent.explain` says blocks this pane (a manifest rule id); null = no rule matched. */
    var rule: String? = null,
    /** Keys sent to the pane answer its prompt: the screen is replaced by this (null = the screen never changes). */
    var afterKeys: String? = null,
) {
    val tabId: String get() = tab ?: "$workspace:t1"

    /** `session.snapshot.panes[]` entry (schema/panes.rs PaneInfo): every pane is here, agent or not. */
    fun paneInfo(): JsonElement = raw ?: buildJsonObject {
        put("pane_id", id); put("terminal_id", "term_" + id.replace(':', '_')); put("workspace_id", workspace); put("tab_id", tabId); put("agent_status", status)
        label?.let { put("label", it) }; agent?.let { put("agent", it) }
        terminalTitle?.let { put("terminal_title", it); put("terminal_title_stripped", it) }
        put("cwd", "/work/$id")
    }

    fun info(workspace: String): JsonElement = raw ?: buildJsonObject {
        put("terminal_id", "term_$id"); name?.let { put("name", it) }; agent?.let { put("agent", it) }; title?.let { put("title", it) }
        put("agent_status", status); put("workspace_id", workspace); put("tab_id", tabId); put("pane_id", id)
        put("focused", false); put("state_change_seq", seq); put("cwd", "/work/$id"); put("revision", seq)
    }
}

/**
 * A Herdr TUI stand-in over in-memory streams. Shapes come from the TUI source (schema/response.rs, session.rs, agents.rs,
 * panes.rs): `{"id","result":{"type",..}}`, `{"id","error":{"code","message"}}`, subscription ack then `{"event","data"}` lines.
 * Like the real server it answers after a delay ([replyDelayMs], virtual time), not instantly.
 */
class FakeTuiServer(private val scope: CoroutineScope) {
    val panes = LinkedHashMap<String, FakePane>()
    var version = "0.9.5"
    var replyDelayMs = 20L
    /** Extra delay per method, e.g. "pane.read" to 60_000 to make it late. */
    val methodDelay = HashMap<String, Long>()
    /** Methods answered with an error: method to code. */
    val failing = HashMap<String, String>()
    /** Replace the snapshot body entirely (garbage test). */
    var snapshotOverride: JsonElement? = null
    val calls = mutableListOf<Pair<String, JsonObject>>()
    /** Workspaces made by `workspace.create`: id to label. */
    val workspaces = LinkedHashMap<String, String>()
    private var nextWorkspace = 2
    val opened = mutableListOf<TrackedChannel>()
    var subscribes = 0
    private val subscribers = mutableListOf<MemoryPipe>()

    inner class TrackedChannel(val pipe: MemoryPipe) : LineChannel {
        @Volatile var closed = false
        override suspend fun readLine(): String? = pipe.client.readLine()
        override suspend fun writeLine(line: String) = pipe.client.writeLine(line)
        override fun close() { closed = true; pipe.client.close() }
    }

    val opener = TuiLinkOpener {
        val p = MemoryPipe()
        val t = TrackedChannel(p); opened += t
        scope.launch { serve(p) }
        t
    }

    private fun snapshot(): JsonElement = snapshotOverride ?: buildJsonObject {
        put("type", "session_snapshot")
        put("snapshot", buildJsonObject {
            put("version", version); put("protocol", 19)
            put("workspaces", buildJsonArray {
                add(buildJsonObject { put("workspace_id", "w1"); put("label", "herdroid"); put("number", 1) })
                workspaces.forEach { (id, label) -> add(buildJsonObject { put("workspace_id", id); put("label", label); put("number", 2) }) }
            })
            // Tabs, as the real server lists them: one per pane tab, in first-seen order, unnamed until renamed.
            put("tabs", buildJsonArray {
                val seen = LinkedHashMap<String, Int>()
                panes.values.forEach { p -> seen.putIfAbsent(p.tabId, seen.size + 1) }
                seen.forEach { (tabId, n) ->
                    val ws = panes.values.first { it.tabId == tabId }.workspace
                    add(buildJsonObject { put("tab_id", tabId); put("workspace_id", ws); put("number", n); put("label", n.toString()); put("focused", false); put("pane_count", panes.values.count { it.tabId == tabId }); put("agent_status", "unknown") })
                }
            })
            put("panes", buildJsonArray { panes.values.forEach { add(it.paneInfo()) } })
            put("layouts", JsonArray(emptyList()))
            // The real snapshot lists only panes with a detected agent here; a plain shell is in `panes` alone.
            put("agents", buildJsonArray { panes.values.filter { it.agent != null || it.raw != null }.forEach { add(it.info(it.workspace)) } })
        })
    }

    private suspend fun serve(p: MemoryPipe) {
        while (true) {
            val line = p.serverRead() ?: return
            val req = TuiJson.parseToJsonElement(line).jsonObject
            val id = req["id"]!!.jsonPrimitive.content
            val method = req["method"]!!.jsonPrimitive.content
            val params = req["params"] as? JsonObject ?: JsonObject(emptyMap())
            calls += method to params
            delay(replyDelayMs + (methodDelay[method] ?: 0L))
            if (method == "events.subscribe") {
                subscribes++
                val subs = params["subscriptions"]!!.jsonArray
                val missing = subs.map { it.jsonObject }.firstOrNull { it["pane_id"] != null && it["pane_id"]!!.jsonPrimitive.content !in panes }
                if (missing != null) { p.serverWrite(error(id, "not_found", "pane not found")); p.closeFromServer(); return }
                subscribers += p
                p.serverWrite(ok(id, buildJsonObject { put("type", "subscription_started") }))
                continue // from here on the connection only pushes
            }
            p.serverWrite(respond(id, method, params))
        }
    }

    private fun ok(id: String, result: JsonElement) = buildJsonObject { put("id", id); put("result", result) }.toString()
    private fun error(id: String, code: String, message: String) =
        buildJsonObject { put("id", id); put("error", buildJsonObject { put("code", code); put("message", message) }) }.toString()

    private fun respond(id: String, method: String, params: JsonObject): String {
        failing[method]?.let { return error(id, it, "$method failed") }
        fun pane() = panes[params["pane_id"]?.jsonPrimitive?.content]
        return when (method) {
            "ping" -> ok(id, buildJsonObject { put("type", "pong"); put("version", version); put("protocol", 19) })
            "session.snapshot" -> ok(id, snapshot())
            "pane.list" -> ok(id, buildJsonObject { put("type", "pane_list"); put("panes", buildJsonArray { panes.values.forEach { add(it.paneInfo()) } }) })
            "pane.read" -> pane()?.let { p ->
                ok(id, buildJsonObject { put("type", "pane_read"); put("read", buildJsonObject {
                    put("pane_id", p.id); put("workspace_id", "w1"); put("tab_id", "w1:t1"); put("source", params["source"]!!.jsonPrimitive.content)
                    put("format", "text"); put("text", p.screen); put("revision", p.seq); put("truncated", false)
                }) })
            } ?: error(id, "not_found", "pane not found")
            "pane.send_input", "pane.send_keys" -> pane()?.let { if (method == "pane.send_keys") it.afterKeys?.let { n -> it.screen = n }; ok(id, buildJsonObject { put("type", "ok") }) } ?: error(id, "not_found", "pane not found")
            "pane.close" -> if (panes.remove(params["pane_id"]!!.jsonPrimitive.content) != null) ok(id, buildJsonObject { put("type", "ok") }) else error(id, "not_found", "pane not found")
            "workspace.create" -> {
                val w = "w${nextWorkspace++}"
                workspaces[w] = params["label"]?.jsonPrimitive?.content ?: "~"
                val np = FakePane("$w:p1", status = "unknown", agent = null, terminalTitle = "user@box: ~", workspace = w); panes[np.id] = np
                ok(id, buildJsonObject {
                    put("type", "workspace_created")
                    put("workspace", buildJsonObject { put("workspace_id", w); put("label", workspaces[w]!!) })
                    put("root_pane", np.paneInfo())
                })
            }
            "agent.start" -> pane()?.let { p ->
                if (params["kind"]?.jsonPrimitive?.content.isNullOrBlank()) return error(id, "invalid_params", "kind required")
                p.agent = params["kind"]!!.jsonPrimitive.content; p.name = params["name"]?.jsonPrimitive?.content; p.status = "working"
                ok(id, buildJsonObject { put("type", "agent_started"); put("agent", p.info(p.workspace)); put("argv", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(p.agent!!)) }) })
            } ?: error(id, "not_found", "pane not found")
            "agent.rename" -> panes[params["target"]?.jsonPrimitive?.content]?.let { p ->
                val n = params["name"]?.jsonPrimitive?.content
                if (n != null && !Regex("[a-z][a-z0-9_-]{0,31}").matches(n)) return error(id, "invalid_agent_name", "agent name must start with a lowercase letter")
                p.name = n; ok(id, buildJsonObject { put("type", "agent_info"); put("agent", p.info(p.workspace)) })
            } ?: error(id, "not_found", "agent not found")
            "pane.rename" -> pane()?.let { p -> p.label = params["label"]?.jsonPrimitive?.content; ok(id, buildJsonObject { put("type", "pane_info"); put("pane", p.paneInfo()) }) } ?: error(id, "not_found", "pane not found")
            "agent.explain" -> panes[params["target"]?.jsonPrimitive?.content]?.let { p ->
                val rules = p.rule?.let { buildJsonArray { add(buildJsonObject { put("id", it); put("matched", true); put("state", "blocked") }) } } ?: JsonArray(emptyList())
                ok(id, buildJsonObject {
                    put("type", "agent_explain")
                    put("explain", buildJsonObject {
                        put("state", if (p.rule != null) "blocked" else "idle")
                        put("matched_rule", p.rule?.let { JsonPrimitive(it) } ?: JsonNull)
                        put("evaluated_rules", rules)
                    })
                })
            } ?: error(id, "agent_not_found", "agent target not found")
            else -> error(id, "unknown_method", "unknown method $method")
        }
    }

    /** Pushes an event line to every subscriber. */
    fun emit(event: String, data: JsonObject = JsonObject(emptyMap())) {
        val line = buildJsonObject { put("event", event); put("data", data) }.toString()
        subscribers.forEach { it.serverWrite(line) }
    }

    /** The server fell behind this subscriber: error with code events_lost, then it closes the connection. */
    fun loseEvents() {
        val subs = subscribers.toList(); subscribers.clear()
        subs.forEach { it.serverWrite(error("sub_x", "events_lost", "event subscription fell behind retained history")); it.closeFromServer() }
    }

    /** What the real Herdr answers when a subscribed pane was closed a moment ago (the code is "pane_not_found", not "not_found"). */
    fun subscribeRefused(code: String, message: String) {
        val subs = subscribers.toList(); subscribers.clear()
        subs.forEach { it.serverWrite(error("sub_x", code, message)); it.closeFromServer() }
    }

    fun dropSubscribers() { val s = subscribers.toList(); subscribers.clear(); s.forEach { it.closeFromServer() } }

    fun sent(method: String) = calls.filter { it.first == method }.map { it.second }
}

