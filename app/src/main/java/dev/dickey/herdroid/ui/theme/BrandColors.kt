package dev.dickey.herdroid.ui.theme

import dev.dickey.herdroid.backend.AgentProgram

/**
 * Tile colours of the agent logos (ARGB). These are data about other people's brands, not theme tokens, so they are the one
 * place besides Color.kt and AccentColor.kt where colour literals live. A mark that Simple Icons publishes carries its published
 * brand colour; a monogram carries a colour Herdroid picked (nobody's official one). Provenance of each: docs/ICONS.md.
 */
object BrandColors {
    private val tiles: Map<AgentProgram, Int> = mapOf(
        // Simple Icons 16.41.0 `hex`.
        AgentProgram.Claude to 0xFFD97757.toInt(), AgentProgram.Gemini to 0xFF8E75B2.toInt(), AgentProgram.Cursor to 0xFF000000.toInt(),
        AgentProgram.Ollama to 0xFF000000.toInt(), AgentProgram.OpenCode to 0xFF000000.toInt(), AgentProgram.Cline to 0xFF18181B.toInt(),
        AgentProgram.Qwen to 0xFF6950EF.toInt(), AgentProgram.Kimi to 0xFF1783FF.toInt(), AgentProgram.Windsurf to 0xFF0B100F.toInt(),
        AgentProgram.DeepSeek to 0xFF5786FE.toInt(), AgentProgram.Vim to 0xFF019733.toInt(), AgentProgram.Helix to 0xFF281733.toInt(),
        AgentProgram.Python to 0xFF3776AB.toInt(), AgentProgram.Node to 0xFF5FA04E.toInt(), AgentProgram.Tmux to 0xFF1BB91F.toInt(),
        // Published brand colours of marks outside Simple Icons (the colour in the source file); Pi, Copilot, Droid and Auggie ship black or white only, so they take the neutral tile.
        AgentProgram.Kiro to 0xFF9046FF.toInt(), AgentProgram.Kilo to 0xFFFAF74F.toInt(), AgentProgram.Antigravity to 0xFF3186FF.toInt(),
        AgentProgram.MistralVibe to 0xFFFA520F.toInt(), AgentProgram.Continue to 0xFF6C707E.toInt(),
        // Chosen by Herdroid for monograms (and, for Goose and Amp, whose files carry no single flat colour, the tile behind the mark).
        AgentProgram.Codex to 0xFF10A37F.toInt(), AgentProgram.Omp to 0xFFF97316.toInt(),
        AgentProgram.Hermes to 0xFFCD7F32.toInt(), AgentProgram.Aider to 0xFF2E9E4F.toInt(),
        AgentProgram.Crush to 0xFFE0457B.toInt(), AgentProgram.Goose to 0xFF3D7EAA.toInt(), AgentProgram.Amp to 0xFFF34E3F.toInt(),
        AgentProgram.Grok to 0xFF000000.toInt(), 
        AgentProgram.Devin to 0xFF1F8F8A.toInt(), AgentProgram.Mastra to 0xFF2F8F5B.toInt(),
        AgentProgram.Qoder to 0xFF2563EB.toInt(), AgentProgram.Letta to 0xFF7A8C2A.toInt(), AgentProgram.Maki to 0xFFC24E4E.toInt(),
        AgentProgram.Muse to 0xFFB04BA0.toInt(), AgentProgram.CommandCode to 0xFF3B3B3B.toInt(), AgentProgram.Neovim to 0xFF57A143.toInt(),
        AgentProgram.PiG to 0xFFEC6FA3.toInt(), AgentProgram.DeepSeekHarness to 0xFF5786FE.toInt(),
    )

    /** The tile colour for [p], or null when the tile should be neutral (shell, unknown, or a brand colour that would vanish on black). */
    fun tile(p: AgentProgram): Int? = tiles[p]?.takeIf { luminance(it) >= DARK_BELOW }

    /** True when the program's mark is a published outline (else a monogram is drawn). */
    fun hasMark(p: AgentProgram): Boolean = p in MARKED

    /** Below this relative luminance a brand tile would disappear on the dark theme's black ground; those use the neutral tile instead. */
    const val DARK_BELOW = 0.04

    /** WCAG relative luminance of an ARGB int. */
    fun luminance(argb: Int): Double {
        fun ch(shift: Int): Double {
            val c = ((argb shr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
    }

    private val MARKED = setOf(
        AgentProgram.Qoder, AgentProgram.Mastra, AgentProgram.Muse, AgentProgram.CommandCode, AgentProgram.Devin, AgentProgram.Neovim,
        AgentProgram.Hermes, AgentProgram.Grok, AgentProgram.Aider, AgentProgram.Codex, AgentProgram.Omp, AgentProgram.Crush,
        AgentProgram.Claude, AgentProgram.Gemini, AgentProgram.Cursor, AgentProgram.Ollama, AgentProgram.OpenCode, AgentProgram.Cline,
        AgentProgram.Qwen, AgentProgram.Kimi, AgentProgram.Windsurf, AgentProgram.DeepSeek, AgentProgram.Vim, AgentProgram.Helix,
        AgentProgram.Python, AgentProgram.Node, AgentProgram.Tmux,
        AgentProgram.Pi, AgentProgram.Copilot, AgentProgram.Kilo, AgentProgram.Goose, AgentProgram.Amp, AgentProgram.Droid, AgentProgram.Kiro, AgentProgram.Antigravity,
        AgentProgram.OpenHands, AgentProgram.Continue, AgentProgram.MistralVibe, AgentProgram.Auggie,
    )
}
