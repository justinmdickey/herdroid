package dev.dickey.herdroid.backend.chat

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The one line a collapsed tool call shows. Tolerant: a tool it does not know gets its first short string argument. */
object ToolSummary {
    fun of(name: String, args: JsonObject): String {
        val lower = name.lowercase()
        val s = when (lower) {
            "bash", "shell", "exec_command", "local_shell", "run_command", "container.exec" -> str(args, "description") ?: commandOf(args)?.let(::firstStep)
            "read", "edit", "write", "multiedit", "notebookedit", "view", "read_file", "write_file", "edit_file" -> base(str(args, "file_path", "path", "notebook_path", "filename"))
            "grep", "glob", "search", "ls" -> str(args, "pattern", "query", "path")
            "task", "agent" -> str(args, "description", "prompt")
            "webfetch" -> str(args, "url")
            "websearch" -> str(args, "query")
            "todowrite", "update_plan" -> "Plan"
            "apply_patch" -> "Edit files"
            else -> null
        }
        val line = (s ?: firstShortString(args) ?: "").lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        return line.take(160)
    }

    /** The text shown expanded as the call's input. */
    fun inputText(name: String, args: JsonObject): String {
        val lower = name.lowercase()
        val cmd = if (lower in setOf("bash", "shell", "exec_command", "local_shell", "run_command", "container.exec")) commandOf(args) else null
        val text = cmd ?: if (args.size == 1) (args.values.first() as? JsonPrimitive)?.takeIf { it.isString }?.content else null
        return ChatLimits.clip(text ?: args.entries.joinToString("\n") { (k, v) -> k + ": " + flat(v) }, ChatLimits.INPUT)
    }

    private fun flat(v: JsonElement): String = if (v is JsonPrimitive) v.content else v.toString()

    /** Past the variables and `cd` a script starts with, which say nothing about what it does. */
    private fun firstStep(command: String): String = dev.dickey.herdroid.backend.approval.CommandPreview.read(command).steps.firstOrNull()?.text ?: command

    /** The command of a shell call, whole. */
    fun commandOf(a: JsonObject): String? {
        val c = a["command"] ?: a["cmd"] ?: return null
        if (c is JsonArray) {
            val parts = c.map { (it as? JsonPrimitive)?.content.orEmpty() }
            // ["bash", "-lc", "ls -la"]: the script is what the user cares about
            return if (parts.size >= 3 && parts[1].startsWith("-") && parts[1].endsWith("c")) parts.drop(2).joinToString(" ") else parts.joinToString(" ")
        }
        return (c as? JsonPrimitive)?.content
    }

    private fun str(a: JsonObject, vararg keys: String): String? = keys.firstNotNullOfOrNull { k -> (a[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() } }

    private fun base(p: String?): String? = p?.trimEnd('/')?.substringAfterLast('/')?.ifEmpty { null }

    private fun firstShortString(a: JsonObject): String? =
        a.values.firstNotNullOfOrNull { v -> (v as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() && it.length <= 120 } }
}
