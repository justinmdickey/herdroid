package dev.dickey.herdroid.backend.core

import dev.dickey.herdroid.backend.SpaceInfo
import dev.dickey.herdroid.backend.SpaceLayout
import dev.dickey.herdroid.backend.TabInfo
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonArray as Arr

/** The document refused an edit it cannot make safely (a shape we do not understand, a space that is not there). The message is for the user. */
class DocRefused(message: String) : Exception(message)

/**
 * The per-machine `herdr-app` document (what Herdr desktop and the official mobile app share): `{ spaces: [{ id, name, folder, tabs: [{ id,
 * name, root }] }] }`, `root` being the desktop's pane tree. Reading is lenient. Writing is by editing a copy of the JSON that was read:
 * every field this file does not name (on the document, a space, a tab, a pane) is passed through as it came, in its order, so a newer
 * Herdr's fields survive a write from here. All functions are pure.
 */
object SpacesDoc {
    const val NAME = "herdr-app"

    private fun JsonElement?.str(key: String): String? = (this as? JsonObject)?.get(key)?.let { (it as? JsonPrimitive)?.contentOrNull }
    private fun JsonElement?.list(key: String): List<JsonElement> = ((this as? JsonObject)?.get(key) as? JsonArray).orEmpty()

    /** The terminals in a pane tree, depth first (a block's `content.terminal`). */
    fun terminalsIn(node: JsonElement?): List<String> {
        if (node !is JsonObject) return emptyList()
        val own = (node["content"] as? JsonObject)?.get("terminal")?.let { (it as? JsonPrimitive)?.contentOrNull }
        return listOfNotNull(own) + node.list("children").flatMap { terminalsIn(it) }
    }

    /** The spaces a document value holds. A value that is not an object, or entries without an id, give nothing for them. */
    fun parse(value: JsonElement?, version: Long = 0): SpaceLayout = SpaceLayout(
        value.list("spaces").mapNotNull { s ->
            val id = s.str("id")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            SpaceInfo(
                id, s.str("name").orEmpty(), s.str("folder").orEmpty(),
                s.list("tabs").mapNotNull { t -> t.str("id")?.takeIf { it.isNotEmpty() }?.let { TabInfo(it, t.str("name").orEmpty(), terminalsIn((t as JsonObject)["root"])) } },
            )
        },
        version,
    )

    /** A fresh id: [prefix] and 32 hex digits, like Herdr's own. */
    fun newId(prefix: String, random: kotlin.random.Random = kotlin.random.Random.Default): String =
        prefix + (1..32).map { "0123456789abcdef"[random.nextInt(16)] }.joinToString("")

    /** A tab of one pane holding [terminal]: the tree the desktop builds when it adopts a labelled terminal. */
    fun newTab(tabId: String, name: String, terminals: List<String>, paneId: (String) -> String): JsonObject = JsonObject(
        mapOf(
            "id" to JsonPrimitive(tabId), "name" to JsonPrimitive(name),
            "root" to JsonObject(
                mapOf(
                    "id" to JsonPrimitive(tabId), "type" to JsonPrimitive("row"),
                    "children" to Arr(terminals.map { block(paneId(it), it) }),
                ),
            ),
        ),
    )

    private fun block(id: String, terminal: String) = JsonObject(
        mapOf("id" to JsonPrimitive(id), "type" to JsonPrimitive("block"), "content" to JsonObject(mapOf("terminal" to JsonPrimitive(terminal)))),
    )

    /** What to write over the document that was read: an object with a `spaces` array. Anything else is not ours to overwrite. */
    fun asEditable(value: JsonElement?): JsonObject = when {
        value == null || value is JsonNull -> JsonObject(mapOf("spaces" to Arr(emptyList())))
        value !is JsonObject -> throw DocRefused("This machine's layout is in a shape this app does not know, so it was left alone.")
        "spaces" !in value -> JsonObject(value + ("spaces" to Arr(emptyList())))
        value["spaces"] !is JsonArray -> throw DocRefused("This machine's layout is in a shape this app does not know, so it was left alone.")
        else -> value
    }

    private fun JsonObject.spaces(): List<JsonElement> = (this["spaces"] as JsonArray)
    private fun JsonObject.withSpaces(l: List<JsonElement>) = JsonObject(this + ("spaces" to Arr(l)))
    private fun JsonObject.with(key: String, v: JsonElement) = JsonObject(this + (key to v))

    /** The space [id] in [doc], with this tab added when it is not there. A missing space is added with the tab as its only one. */
    fun ensureSpace(doc: JsonObject, id: String, name: String, folder: String, tab: JsonObject): JsonObject {
        val spaces = doc.spaces()
        val at = spaces.indexOfFirst { it.str("id") == id }
        if (at < 0) {
            val s = JsonObject(mapOf("id" to JsonPrimitive(id), "name" to JsonPrimitive(name), "folder" to JsonPrimitive(folder), "tabs" to Arr(listOf(tab))))
            return doc.withSpaces(spaces + s)
        }
        // An existing (adopted) space keeps what it has; it only gets a name when it had none.
        var s = spaces[at] as? JsonObject ?: throw DocRefused("This machine's layout has an entry this app does not know, so it was left alone.")
        if (name.isNotEmpty() && s.str("name").isNullOrEmpty()) s = s.with("name", JsonPrimitive(name))
        return doc.withSpaces(spaces.toMutableList().also { it[at] = addTab(s, tab) })
    }

    /** This tab in the space [spaceId]; null when the document has no such space. */
    fun ensureTab(doc: JsonObject, spaceId: String, tab: JsonObject): JsonObject? {
        val spaces = doc.spaces()
        val at = spaces.indexOfFirst { it.str("id") == spaceId }
        if (at < 0) return null
        val s = spaces[at] as? JsonObject ?: return null
        return doc.withSpaces(spaces.toMutableList().also { it[at] = addTab(s, tab) })
    }

    private fun addTab(space: JsonObject, tab: JsonObject): JsonObject {
        val tabs = (space["tabs"] as? JsonArray).orEmpty()
        val id = tab.str("id")
        val at = tabs.indexOfFirst { it.str("id") == id }
        // A tab that is already there (the desktop adopted the terminal first) keeps its tree.
        if (at >= 0) return space
        return space.with("tabs", Arr(tabs + tab))
    }

    /** The result of taking terminals' panes out of a document: the new document and the pane nodes that were taken, by terminal. */
    class Removed(val doc: JsonObject, val panes: Map<String, JsonObject>)

    /**
     * Takes the panes of [terminals] out of every tab. A container left without children goes, and so does a tab left without a pane. A space left
     * without tabs stays, with an empty `tabs` array: the user decides when a space goes ([deleteSpace]), never a session leaving. A stack whose
     * active child went points at its first one.
     */
    fun removeTerminals(doc: JsonObject, terminals: Set<String>): Removed {
        val taken = LinkedHashMap<String, JsonObject>()
        fun prune(n: JsonElement): JsonElement? {
            if (n !is JsonObject) return n
            val t = (n["content"] as? JsonObject)?.get("terminal")?.let { (it as? JsonPrimitive)?.contentOrNull }
            if (t != null && t in terminals) { taken.putIfAbsent(t, n); return null }
            val kids = n["children"] as? JsonArray ?: return n
            if (kids.isEmpty()) return n   // it was empty before: not ours to close
            val left = kids.mapNotNull { prune(it) }
            if (left.isEmpty() && n.str("type") != "block") return null
            if (left.size == kids.size && left.indices.all { left[it] === kids[it] }) return n
            var out = n.with("children", Arr(left))
            val active = n.str("active")
            if (active != null && left.none { it.str("id") == active }) out = out.with("active", JsonPrimitive(left.first().str("id") ?: ""))
            return out
        }
        val spaces = doc.spaces().mapNotNull { s ->
            if (s !is JsonObject) return@mapNotNull s
            val tabs = (s["tabs"] as? JsonArray) ?: return@mapNotNull s
            val kept = tabs.mapNotNull { t ->
                if (t !is JsonObject) return@mapNotNull t
                val root = t["root"] ?: return@mapNotNull t
                val r = prune(root) ?: return@mapNotNull null
                if (r === root) t else t.with("root", r)
            }
            when {
                kept.size == tabs.size && kept.indices.all { kept[it] === tabs[it] } -> s
                kept.isEmpty() -> s.with("tabs", Arr(emptyList()))
                else -> s.with("tabs", Arr(kept))
            }
        }
        return Removed(doc.withSpaces(spaces), taken)
    }

    /**
     * Takes the space [id] out of the document, panes and all: its terminals are not in it any more, so they fall back to their labels and to
     * "No space". Every other space keeps its place and its fields. A space that is not there gives the document unchanged.
     */
    fun deleteSpace(doc: JsonObject, id: String): JsonObject {
        val spaces = doc.spaces()
        if (spaces.none { it.str("id") == id }) return doc
        return doc.withSpaces(spaces.filterNot { it.str("id") == id })
    }

    /** A space to make: an empty [name] is one nobody named, shown as its first agent's folder. */
    class NewSpace(val name: String, val folder: String)

    /** The terminals in the tab [tabId] of the space [spaceId]. */
    fun terminalsOf(doc: JsonObject, spaceId: String, tabId: String): List<String> =
        parse(doc).spaces.firstOrNull { it.id == spaceId }?.tabs?.firstOrNull { it.id == tabId }?.terminals.orEmpty()

    /**
     * Moves the panes of [terminals] (a parent first, then helpers that have a pane of their own) into one new tab [tabId] of the space
     * [toSpace], as Herdr's own commands would do it in two steps: close the panes, then open a tab. The pane nodes keep their ids and anything
     * else they carry. A terminal with no pane in the document gets a new one when [panes] has an id for it, else it is skipped; none to place is
     * refused. [fresh] makes [toSpace] a new space; otherwise it must be there. A space the move empties stays, empty.
     */
    fun move(doc: JsonObject, terminals: List<String>, toSpace: String, tabId: String, panes: Map<String, String> = emptyMap(), fresh: NewSpace? = null): JsonObject {
        if (fresh == null && doc.spaces().none { it.str("id") == toSpace }) throw DocRefused("That space is no longer on this machine.")
        val removed = removeTerminals(doc, terminals.toSet())
        val nodes = terminals.mapNotNull { t -> removed.panes[t] ?: panes[t]?.let { block(it, t) } }
        if (nodes.isEmpty()) throw DocRefused("This agent is not in a space's layout yet, so it cannot be moved.")
        val tab = JsonObject(
            mapOf(
                "id" to JsonPrimitive(tabId), "name" to JsonPrimitive(""),
                "root" to JsonObject(mapOf("id" to JsonPrimitive(tabId), "type" to JsonPrimitive("row"), "children" to Arr(nodes))),
            ),
        )
        if (fresh != null) return ensureSpace(removed.doc, toSpace, fresh.name, fresh.folder, tab)
        return ensureTab(removed.doc, toSpace, tab) ?: throw DocRefused("That space is no longer on this machine.")
    }

    /** The doc edited to hold [terminal] in the space [spaceId]: a new space, or a new tab of an existing one. */
    fun place(doc: JsonObject, spaceId: String, name: String, folder: String, tabId: String, terminal: String, paneId: String): JsonObject =
        ensureSpace(doc, spaceId, name, folder, newTab(tabId, "", listOf(terminal)) { paneId })
}
