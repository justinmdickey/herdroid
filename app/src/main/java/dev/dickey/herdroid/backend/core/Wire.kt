package dev.dickey.herdroid.backend.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** JSON-RPC 2.0 line framing: build a request line, read an incoming line. Pure, so tests pin it. */
object Wire {
    fun request(id: Long, method: String, params: JsonObject): String = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("method", method)
        put("params", params)
    }.toString()

    /** Parses one line; garbage and shapes this client does not use are [Incoming.Ignored], never a crash. */
    fun parse(line: String): Incoming {
        val obj = runCatching { CoreJson.parseToJsonElement(line).jsonObject }.getOrNull() ?: return Incoming.Ignored
        val method = (obj["method"] as? JsonPrimitive)?.contentOrNull
        val id = (obj["id"] as? JsonPrimitive)?.longOrNull
        if (method != null && id == null) {
            val params = obj["params"] as? JsonObject ?: JsonObject(emptyMap())
            return Incoming.Note(Notification(method, params))
        }
        if (id == null) return Incoming.Ignored
        val err = obj["error"] as? JsonObject
        if (err != null) {
            val data = err["data"] as? JsonObject
            return Incoming.Response(
                id, null,
                RpcError(
                    code = (err["code"] as? JsonPrimitive)?.intOrNull ?: 0,
                    message = (err["message"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                    kind = (data?.get("kind") as? JsonPrimitive)?.contentOrNull ?: "error",
                    hint = (data?.get("hint") as? JsonPrimitive)?.contentOrNull.orEmpty(),
                ),
            )
        }
        val result = obj["result"]?.takeUnless { it is JsonNull }
        return Incoming.Response(id, result ?: JsonNull, null)
    }
}
