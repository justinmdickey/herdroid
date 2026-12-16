package dev.dickey.herdroid.backend.detect

/**
 * The detection manifests bundled with the app: Herdr's own agent-detection files (Apache-2.0, see NOTICE), listed by `index.toml`
 * and read once from the app's resources. A file this evaluator cannot read is left out, not fatal; [failures] says why.
 */
object AgentManifests {
    private const val DIR = "agent-detection/"

    private fun read(name: String): String? =
        AgentManifests::class.java.classLoader?.getResourceAsStream(DIR + name)?.use { it.readBytes().toString(Charsets.UTF_8) }

    private class Loaded(val manifests: Map<String, DetectionManifest>, val failures: Map<String, String>)

    private val loaded: Loaded by lazy {
        val out = LinkedHashMap<String, DetectionManifest>()
        val bad = LinkedHashMap<String, String>()
        val index = try { read("index.toml")?.let { Toml.parse(it) } } catch (e: Toml.TomlException) { bad["index"] = e.message.orEmpty(); null }
        for (e in index?.get("agents") as? List<*> ?: emptyList<Any?>()) {
            val m = e as? Map<*, *> ?: continue
            val id = m["id"] as? String ?: continue
            val path = m["path"] as? String ?: continue
            try {
                out[id] = DetectionManifest.parse(read(path) ?: throw IllegalArgumentException("missing $path"))
            } catch (x: IllegalArgumentException) { bad[id] = x.message.orEmpty() }
        }
        Loaded(out, bad)
    }

    /** Manifests by id (`claude`, `agy`, `copilot`, ...). */
    val all: Map<String, DetectionManifest> get() = loaded.manifests

    /** Why a listed manifest could not be used, by id. Empty when all of them loaded. */
    val failures: Map<String, String> get() = loaded.failures

    operator fun get(id: String): DetectionManifest? = all[id]
}
