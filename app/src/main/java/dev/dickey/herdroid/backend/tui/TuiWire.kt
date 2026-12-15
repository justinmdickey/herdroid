package dev.dickey.herdroid.backend.tui

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Line framing for the Herdr TUI socket: `{"id":"req_1","method":"ping","params":{}}` out, `{"id":..,"result":{"type":..}}` or
 * `{"id":..,"error":{"code":..,"message":..}}` back, pushed events as `{"event":"pane_created","data":{..}}`.
 * Source: docs socket-api.mdx "Socket transport", src/api/schema/response.rs.
 */
object TuiWire {
    fun request(id: String, method: String, params: JsonObject = JsonObject(emptyMap())): String = buildJsonObject {
        put("id", id)
        put("method", method)
        put("params", params)
    }.toString()

    /** Event subscriptions are dotted (`pane.created`), the pushed events snake_case (`pane_created`). */
    private val GLOBAL_SUBSCRIPTIONS = listOf(
        "workspace.created", "workspace.closed", "tab.created", "tab.closed",
        "pane.created", "pane.closed", "pane.exited", "pane.updated", "pane.agent_detected",
    )

    /** `pane.agent_status_changed` needs a `pane_id`, and one unknown pane fails the whole request, so the list is per snapshot. */
    fun subscribe(id: String, paneIds: Collection<String>): String = request(id, "events.subscribe", buildJsonObject {
        putJsonArray("subscriptions") {
            GLOBAL_SUBSCRIPTIONS.forEach { add(buildJsonObject { put("type", it) }) }
            paneIds.forEach { p -> add(buildJsonObject { put("type", "pane.agent_status_changed"); put("pane_id", p) }) }
        }
    })

    /** Events that change which panes exist: the subscription has to be rebuilt, not only the snapshot re-read. */
    fun changesPanes(event: String): Boolean = event in STRUCTURE_EVENTS

    private val STRUCTURE_EVENTS = setOf(
        "pane_created", "pane_closed", "pane_exited", "pane_agent_detected",
        "workspace_created", "workspace_closed", "tab_created", "tab_closed",
    )

    fun parse(line: String): TuiIncoming {
        val obj = runCatching { TuiJson.parseToJsonElement(line).jsonObject }.getOrNull() ?: return TuiIncoming.Ignored
        val event = (obj["event"] as? JsonPrimitive)?.contentOrNull
        if (event != null) return TuiIncoming.Event(event, obj["data"])
        val id = (obj["id"] as? JsonPrimitive)?.contentOrNull ?: return TuiIncoming.Ignored
        val err = obj["error"] as? JsonObject
        if (err != null) {
            return TuiIncoming.Response(id, null, TuiError((err["code"] as? JsonPrimitive)?.contentOrNull.orEmpty(), (err["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()))
        }
        val result = obj["result"] as? JsonObject ?: return TuiIncoming.Ignored
        return TuiIncoming.Response(id, result, null)
    }

    // Used by tests and the backend to build params without repeating key names.
    fun paneParams(paneId: String, block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}): JsonObject =
        buildJsonObject { put("pane_id", paneId); block() }
}
