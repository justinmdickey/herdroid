package dev.dickey.herdroid.backend

/**
 * What Herdr's own program list knows: which processes are shells, which are interpreters or launchers to look through (node, bun,
 * uv, sudo, env ...), which command starts each agent and the other names it runs under, and a plain name for the common non-agent
 * tools.
 *
 * The data below is transcribed from herdr-app `defaults/programs.json` at commit 11ca88f (Apache-2.0, copyright the Herdr authors;
 * see NOTICE in the repository root). Kept: shells, interpreters, and per program its key, name, run command and match names, in
 * the file's own order. Dropped: icon, tint, tile and color (the app draws its own logos) and the personal-home overrides Herdr
 * layers on top at run time. Nothing here is read from a file at run time.
 */
object Programs {

    private val SHELLS = setOf("zsh", "bash", "fish", "sh", "dash", "nu", "pwsh", "powershell", "cmd", "elvish", "xonsh", "tcsh", "csh", "ksh", "ion")

    private val INTERPRETERS = setOf("node", "bun", "bunx", "deno", "python", "python3", "npx", "pnpm", "yarn", "uv", "uvx", "ruby", "bundle", "env", "sudo", "nice", "time", "watch", "nodemon")

    private class Entry(val key: String, val name: String, val run: List<String>, val match: List<String>)

    private val ENTRIES = listOf(
        Entry("claude", "Claude Code", listOf("claude"), listOf("claude-code")),
        Entry("codex", "Codex", listOf("codex", "--no-daemon"), emptyList()),
        Entry("pi", "Pi", listOf("pi"), emptyList()),
        Entry("pig", "PiG", listOf("pig"), emptyList()),
        Entry("opencode", "OpenCode", listOf("opencode"), emptyList()),
        Entry("cursor", "Cursor", listOf("agent"), listOf("agent", "cursor-agent")),
        Entry("copilot", "Copilot", listOf("copilot"), listOf("github-copilot")),
        Entry("amp", "Amp", listOf("amp"), emptyList()),
        Entry("grok", "Grok", listOf("grok"), listOf("grok-build")),
        Entry("dsh-tui", "DeepSeek Harness", listOf("dsh-tui"), emptyList()),
        Entry("goose", "goose", listOf("goose"), emptyList()),
        Entry("antigravity", "Antigravity", listOf("agy"), listOf("agy")),
        Entry("kimi", "Kimi", listOf("kimi"), listOf("kimi-code", "kimicodecli")),
        Entry("kiro", "Kiro", listOf("kiro-cli"), listOf("kiro-cli")),
        Entry("hermes", "Hermes", listOf("hermes"), emptyList()),
        Entry("mastracode", "Mastra Code", emptyList(), emptyList()),
        Entry("qoder", "Qoder", listOf("qodercli"), listOf("qodercli")),
        Entry("muse", "Muse", emptyList(), emptyList()),
        Entry("crush", "Crush", listOf("crush"), emptyList()),
        Entry("command-code", "Command Code", emptyList(), emptyList()),
        Entry("prime-agent", "Prime", emptyList(), emptyList()),
        Entry("gemini", "Gemini", listOf("gemini"), emptyList()),
        Entry("ollama", "Ollama", emptyList(), emptyList()),
        Entry("omp", "oh-my-pi", listOf("omp"), listOf("oh-my-pi")),
        Entry("agent", "Agent", emptyList(), emptyList()),
        Entry("shell", "Shell", emptyList(), emptyList()),
        Entry("program", "Program", emptyList(), emptyList()),
        Entry("vim", "Vim", emptyList(), listOf("vi", "view")),
        Entry("nvim", "Neovim", emptyList(), emptyList()),
        Entry("hx", "Helix", emptyList(), listOf("helix")),
        Entry("emacs", "Emacs", emptyList(), emptyList()),
        Entry("nano", "nano", emptyList(), emptyList()),
        Entry("less", "Pager", emptyList(), listOf("more", "man", "bat")),
        Entry("lazygit", "Git Changes", emptyList(), listOf("gitui", "tig")),
        Entry("git", "Git", emptyList(), emptyList()),
        Entry("gh", "GitHub", emptyList(), emptyList()),
        Entry("glab", "GitLab", emptyList(), emptyList()),
        Entry("htop", "Activity", emptyList(), listOf("btop", "top", "btm", "glances")),
        Entry("ssh", "SSH", emptyList(), listOf("mosh", "et")),
        Entry("tmux", "tmux", emptyList(), listOf("zellij", "screen")),
        Entry("rg", "Search", emptyList(), listOf("grep", "fzf", "fd", "find")),
        Entry("curl", "curl", emptyList(), listOf("wget", "http", "httpie", "xh")),
        Entry("ffmpeg", "FFmpeg", emptyList(), emptyList()),
        Entry("make", "Make", emptyList(), listOf("just", "ninja")),
        Entry("cmake", "CMake", emptyList(), emptyList()),
        Entry("jupyter", "Jupyter", emptyList(), emptyList()),
        Entry("node", "Node", emptyList(), emptyList()),
        Entry("bun", "Bun", emptyList(), listOf("bunx")),
        Entry("deno", "Deno", emptyList(), emptyList()),
        Entry("python", "Python", emptyList(), listOf("python3", "ipython", "pip", "pip3")),
        Entry("uv", "uv", emptyList(), listOf("uvx")),
        Entry("poetry", "Poetry", emptyList(), emptyList()),
        Entry("ruby", "Ruby", emptyList(), listOf("irb", "bundle", "gem", "rails")),
        Entry("go", "Go", emptyList(), emptyList()),
        Entry("cargo", "Cargo", emptyList(), listOf("rustc", "rustup")),
        Entry("java", "Java", emptyList(), listOf("javac", "jshell")),
        Entry("gradle", "Gradle", emptyList(), listOf("gradlew")),
        Entry("mvn", "Maven", emptyList(), listOf("mvnw")),
        Entry("dotnet", ".NET", emptyList(), emptyList()),
        Entry("php", "PHP", emptyList(), listOf("artisan")),
        Entry("composer", "Composer", emptyList(), emptyList()),
        Entry("iex", "Elixir", emptyList(), listOf("elixir", "mix")),
        Entry("erl", "Erlang", emptyList(), emptyList()),
        Entry("ghci", "Haskell", emptyList(), listOf("ghc", "stack", "cabal")),
        Entry("ocaml", "OCaml", emptyList(), listOf("utop", "dune", "opam")),
        Entry("zig", "Zig", emptyList(), emptyList()),
        Entry("swift", "Swift", emptyList(), emptyList()),
        Entry("kotlin", "Kotlin", emptyList(), listOf("kotlinc")),
        Entry("scala", "Scala", emptyList(), listOf("sbt")),
        Entry("lua", "Lua", emptyList(), listOf("luajit")),
        Entry("perl", "Perl", emptyList(), emptyList()),
        Entry("R", "R", emptyList(), listOf("Rscript")),
        Entry("julia", "Julia", emptyList(), emptyList()),
        Entry("dart", "Dart", emptyList(), emptyList()),
        Entry("flutter", "Flutter", emptyList(), emptyList()),
        Entry("tsc", "TypeScript", emptyList(), listOf("tsx", "ts-node")),
        Entry("npm", "npm", emptyList(), listOf("npx")),
        Entry("pnpm", "pnpm", emptyList(), emptyList()),
        Entry("yarn", "Yarn", emptyList(), emptyList()),
        Entry("vite", "Vite", emptyList(), emptyList()),
        Entry("next", "Next.js", emptyList(), emptyList()),
        Entry("astro", "Astro", emptyList(), emptyList()),
        Entry("nuxt", "Nuxt", emptyList(), listOf("nuxi")),
        Entry("turbo", "Turborepo", emptyList(), emptyList()),
        Entry("webpack", "webpack", emptyList(), emptyList()),
        Entry("esbuild", "esbuild", emptyList(), emptyList()),
        Entry("vitest", "Vitest", emptyList(), emptyList()),
        Entry("jest", "Jest", emptyList(), emptyList()),
        Entry("pytest", "pytest", emptyList(), emptyList()),
        Entry("eslint", "ESLint", emptyList(), emptyList()),
        Entry("prettier", "Prettier", emptyList(), emptyList()),
        Entry("biome", "Biome", emptyList(), emptyList()),
        Entry("ruff", "Ruff", emptyList(), emptyList()),
        Entry("expo", "Expo", emptyList(), emptyList()),
        Entry("tauri", "Tauri", emptyList(), emptyList()),
        Entry("electron", "Electron", emptyList(), emptyList()),
        Entry("prisma", "Prisma", emptyList(), emptyList()),
        Entry("supabase", "Supabase", emptyList(), emptyList()),
        Entry("django-admin", "Django", emptyList(), emptyList()),
        Entry("flask", "Flask", emptyList(), emptyList()),
        Entry("fastapi", "FastAPI", emptyList(), emptyList()),
        Entry("psql", "PostgreSQL", emptyList(), listOf("postgres")),
        Entry("mysql", "MySQL", emptyList(), listOf("mariadb")),
        Entry("sqlite3", "SQLite", emptyList(), listOf("sqlite")),
        Entry("redis-cli", "Redis", emptyList(), listOf("redis-server")),
        Entry("mongosh", "MongoDB", emptyList(), listOf("mongo")),
        Entry("docker", "Docker", emptyList(), listOf("docker-compose", "lazydocker")),
        Entry("podman", "Podman", emptyList(), emptyList()),
        Entry("kubectl", "Kubernetes", emptyList(), listOf("k9s", "minikube", "kind")),
        Entry("helm", "Helm", emptyList(), emptyList()),
        Entry("terraform", "Terraform", emptyList(), listOf("tofu")),
        Entry("ansible", "Ansible", emptyList(), listOf("ansible-playbook")),
        Entry("gcloud", "Google Cloud", emptyList(), emptyList()),
        Entry("vercel", "Vercel", emptyList(), emptyList()),
        Entry("netlify", "Netlify", emptyList(), emptyList()),
        Entry("wrangler", "Cloudflare", emptyList(), emptyList()),
        Entry("fly", "Fly.io", emptyList(), listOf("flyctl")),
        Entry("caddy", "Caddy", emptyList(), emptyList()),
        Entry("nginx", "nginx", emptyList(), emptyList()),
        Entry("nix", "Nix", emptyList(), listOf("nix-shell", "nixos-rebuild")),
        Entry("brew", "Homebrew", emptyList(), emptyList()),
        Entry("apt", "apt", emptyList(), listOf("apt-get", "dpkg")),
        Entry("dnf", "dnf", emptyList(), listOf("rpm-ostree")),
        Entry("pacman", "pacman", emptyList(), listOf("yay", "paru")),
    )

    private val byName: Map<String, Entry> by lazy {
        buildMap { for (e in ENTRIES) { put(e.key.lowercase(), e); e.match.forEach { putIfAbsent(it.lowercase(), e) } } }
    }

    fun isShell(process: String) = AgentProgram.normalise(process) in SHELLS

    /** A process that only starts another one (node, bun, uv, sudo, env, watch ...). */
    fun isInterpreter(process: String) = AgentProgram.normalise(process) in INTERPRETERS

    /** The plain name Herdr gives a tool ("Activity" for htop, "Git Changes" for lazygit), or null for a program it does not list. */
    fun friendlyName(process: String): String? = byName[AgentProgram.normalise(process)]?.name

    /**
     * The arguments Herdr puts after [command] when it starts that agent from its menu ("codex" runs `codex --no-daemon`), or empty.
     * Only where Herdr runs the same executable.
     */
    fun launchArgs(command: String): List<String> {
        val e = byName[AgentProgram.normalise(command)] ?: return emptyList()
        return if (e.run.firstOrNull() == AgentProgram.normalise(command)) e.run.drop(1) else emptyList()
    }

    /** The commands Herdr starts an agent with (the first word of each `run`): what the New session probe looks for. */
    fun runCommands(): List<String> = ENTRIES.mapNotNull { it.run.firstOrNull() }

    /** Every name Herdr lists for an agent that has a launch command ("agent" and "cursor-agent" for Cursor). */
    fun agentNames(): Set<String> = buildSet { for (e in ENTRIES) if (e.run.isNotEmpty()) { add(e.key); addAll(e.match) } }.map { it.lowercase() }.toSet()

    /**
     * The program a terminal really runs. For a plain process that is [name]; for an interpreter or launcher (node, bun, python, uv,
     * sudo, env ...) the first argument that names a program we know: a script `claude.js`, `bin/codex`, or the package folder under
     * `node_modules` (`@anthropic-ai/claude-code/cli.js`). [argv] is the process's own command line; with none the answer is [name].
     */
    fun seeThrough(name: String, argv: List<String>): String {
        if (!isInterpreter(name) || argv.size < 2) return name
        val valued = VALUE_FLAGS[AgentProgram.normalise(name)].orEmpty()
        var valued_next = false
        var looked = 0
        for (arg in argv.drop(1)) {
            // The word after a flag that takes a value is the value (sudo's user, uv's package), never the program.
            if (valued_next) { valued_next = false; continue }
            if (arg.startsWith("-")) { if (arg in valued) valued_next = true; continue }
            // An environment assignment (`env A=B`, `env PATH=/x`): a value is not a program, whatever follows its slash.
            if (arg.substringBefore('/').contains('=')) continue
            // The script or command comes first; later words are its own arguments ("node server.js --editor vim").
            if (++looked > 3) break
            val segments = arg.split('/', '\\').filter { it.isNotEmpty() }
            val last = segments.lastOrNull() ?: continue
            for (candidate in listOf(last, last.substringBeforeLast('.', last))) {
                val hit = known(candidate)
                if (hit != null) return candidate
            }
            val nm = segments.indexOf("node_modules")
            if (nm >= 0) {
                val pkg = segments.drop(nm + 1).let { s -> if (s.firstOrNull()?.startsWith("@") == true) s.drop(1).firstOrNull() else s.firstOrNull() }
                if (pkg != null && known(pkg) != null) return pkg
            }
        }
        return name
    }

    /**
     * Flags of the wrappers whose next word is a value, not the program (the user of `sudo`, the package of `uv run --with`): a
     * value that happens to be a known program's name is skipped, so a wrapper never resolves to a wrong program.
     */
    private val VALUE_FLAGS: Map<String, Set<String>> = mapOf(
        "sudo" to setOf("-u", "-g", "-h", "-r", "-T", "--user", "--group", "--host", "--type", "--role"),
        "uv" to setOf("--with", "--with-editable", "--with-requirements", "--python", "--directory"),
        "uvx" to setOf("--with", "--with-editable", "--with-requirements", "--python"),
        "nice" to setOf("-n", "--adjustment"),
        "watch" to setOf("-n"),
    )

    private fun known(n: String): AgentProgram? = AgentProgram.fromName(n)?.takeIf { it !in WRAPPERS }

    private val WRAPPERS = setOf(AgentProgram.Node, AgentProgram.Python, AgentProgram.Shell)
}
