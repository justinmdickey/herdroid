package dev.dickey.herdroid.backend

/**
 * Which program an agent is, for its logo. Recognised from the name the program gives itself ([Agent.app]) and, failing that,
 * the name of the process in the foreground ([Agent.program], herdr-core only). Names come from what the two servers report:
 * herdr-core `status.app` (the program's own words, "claude-code") and the Herdr TUI's detected agent ("claude", "github-copilot").
 */
enum class AgentProgram(val label: String, val monogram: String) {
    Claude("Claude Code", "C"), Codex("Codex", "Cx"), Pi("Pi", "π"), PiG("PiG", "Pg"), Omp("oh-my-pi", "π"), OpenCode("OpenCode", "O"),
    Gemini("Gemini", "G"), Cursor("Cursor", "Cu"), Copilot("Copilot", "Co"), Hermes("Hermes", "H"), Aider("Aider", "A"),
    Goose("goose", "Go"), Amp("Amp", "Am"), Kimi("Kimi", "K"), Qwen("Qwen", "Q"), Cline("Cline", "Cl"), Droid("Droid", "D"),
    Grok("Grok", "Gr"), Kiro("Kiro", "Ki"), Kilo("Kilo", "Kl"), Windsurf("Windsurf", "W"), DeepSeek("DeepSeek", "Ds"),
    DeepSeekHarness("DeepSeek Harness", "Dh"),
    Devin("Devin", "Dv"), Antigravity("Antigravity", "Ag"), Mastra("Mastra Code", "M"), Qoder("Qoder", "Qd"),
    Letta("Letta", "L"), Maki("Maki", "Mk"), Muse("Muse", "Mu"), CommandCode("Command Code", "Cc"), Ollama("Ollama", "Ol"), Crush("Crush", "Cr"),
    OpenHands("OpenHands", "Oh"), Continue("Continue", "Cn"), MistralVibe("Mistral Vibe", "Mv"), Auggie("Auggie", "Au"),
    Vim("Vim", "V"), Neovim("Neovim", "N"), Helix("Helix", "Hx"), Python("Python", "Py"), Node("Node", "Nd"), Tmux("tmux", "T"),
    /** A plain shell: drawn with the terminal glyph. */
    Shell("Shell", ">_");

    companion object {
        private val names: Map<String, AgentProgram> = buildMap {
            fun add(p: AgentProgram, vararg n: String) = n.forEach { put(it, p) }
            add(Claude, "claude", "claude-code", "claudecode")
            add(Codex, "codex", "codex-cli")
            add(Pi, "pi", "pi-coding-agent")
            add(PiG, "pig")
            add(Omp, "omp", "oh-my-pi")
            add(OpenCode, "opencode")
            add(Gemini, "gemini", "gemini-cli")
            add(Cursor, "cursor", "cursor-agent", "agent")
            add(Copilot, "copilot", "github-copilot", "githubcopilot")
            add(Hermes, "hermes", "hermes-agent")
            add(Aider, "aider")
            add(Goose, "goose")
            add(Amp, "amp")
            add(Kimi, "kimi", "kimi-code", "kimicodecli")
            add(Qwen, "qwen", "qwen-code")
            add(Cline, "cline")
            add(Droid, "droid")
            add(Grok, "grok", "grok-build")
            add(Kiro, "kiro", "kiro-cli")
            add(Kilo, "kilo", "kilocode")
            add(Windsurf, "windsurf")
            add(DeepSeek, "deepseek")
            add(DeepSeekHarness, "dsh-tui")
            add(Devin, "devin")
            add(Antigravity, "antigravity", "agy")
            add(Mastra, "mastracode")
            add(Qoder, "qoder", "qodercli")
            add(Letta, "letta")
            add(Maki, "maki")
            add(Muse, "muse")
            add(CommandCode, "command-code", "commandcode")
            add(Ollama, "ollama")
            add(Crush, "crush")
            add(OpenHands, "openhands", "openhands-cli")
            add(Continue, "cn", "continue")
            add(MistralVibe, "vibe", "vibe-rs", "mistral-vibe")
            add(Auggie, "auggie", "augment")
            add(Vim, "vim", "vi", "view")
            add(Neovim, "nvim", "neovim")
            add(Helix, "hx", "helix")
            add(Python, "python", "python3", "ipython")
            add(Node, "node", "nodejs")
            add(Tmux, "tmux")
            add(Shell, "bash", "zsh", "fish", "sh", "dash", "nu", "pwsh", "powershell", "elvish", "xonsh", "tcsh", "csh", "ksh")
        }

        /** The lookup key for a reported name: lower case, no folder, no `.exe`. Exact words only, so "pip" is never "pi". */
        fun normalise(name: String): String = name.trim().substringAfterLast('/').substringAfterLast('\\').removeSuffix(".exe").lowercase()

        /** The program for one reported name, or null when it is not one we know. */
        fun fromName(name: String): AgentProgram? = names[normalise(name)]

        /**
         * The program behind an agent: its own name for itself first, then the foreground process. Null = unknown (the app shows a
         * terminal glyph). A foreground "node" (what many agent CLIs run as) is no evidence of Node when the program named itself.
         */
        fun of(app: String, program: String = "", name: String = ""): AgentProgram? {
            val p = fromName(app) ?: fromName(program)
            // qwen-code is a gemini-cli fork and may call itself "gemini": the process or the terminal's own name says Qwen.
            if (p == Gemini && (fromName(program) == Qwen || fromName(name) == Qwen)) return Qwen
            return p
        }
    }
}
