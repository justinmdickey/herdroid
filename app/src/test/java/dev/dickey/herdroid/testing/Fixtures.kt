package dev.dickey.herdroid.testing

import dev.dickey.herdroid.backend.core.CoreJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Terminal records shaped like the schema's `Terminal` (fields as the README and hc.openrpc.json define them). */
object Fixtures {
    private fun obj(s: String): JsonObject = CoreJson.parseToJsonElement(s).jsonObject

    fun working(addr: String = "t1", name: String = "docs", ms: Long = 1_000) = obj(
        """{"address":"$addr","name":"$name","title":"","cwd":"/work/docs","state":"live","reported":true,"status_ms":$ms,"turn":2,
        "status":{"state":"working","app":"claude-code","title":"Rewrite the guide"},"records":{},"argv":["claude"],"cols":80,"rows":24,"created_ms":1,"labels":{},"screen":"exact"}""",
    )

    fun blocked(addr: String = "t2", name: String = "api", kind: String = "permission", ms: Long = 2_000) = obj(
        """{"address":"$addr","name":"$name","title":"","cwd":"/work/api","state":"live","reported":true,"status_ms":$ms,"turn":0,
        "status":{"state":"blocked","kind":"$kind","app":"claude-code","title":"Migrate billing","msg":"Run rm -rf build/"},"records":{},"cols":80,"rows":24,"created_ms":1,"labels":{},"screen":"exact"}""",
    )

    fun plainShell(addr: String = "t3") = obj(
        """{"address":"$addr","name":null,"title":"zsh","cwd":"/home","state":"live","reported":false,"records":{},"cols":80,"rows":24,"created_ms":1,"labels":{},"screen":"exact","foreground":{"pid":5,"name":"zsh","argv":["zsh"],"cwd":"/home"}}""",
    )

    fun statusData(state: String, kind: String? = null, msg: String = "", ms: Long = 5_000) = obj(
        """{"status":{"state":"$state"${if (kind != null) ",\"kind\":\"$kind\"" else ""},"msg":"$msg"},"records":{},"reported":true,"status_ms":$ms}""",
    )
}
