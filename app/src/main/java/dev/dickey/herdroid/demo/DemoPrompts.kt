package dev.dickey.herdroid.demo

/** The prompts the demo's agents wait on, drawn the way Claude Code draws them. */
object DemoPrompts {
    const val ABOUT = "Add a rounding test and run it"
    val SCRIPT = """
        SRC=~/work/billing
        cd "${'$'}SRC"
        cat > src/test/billing/TaxTest.kt <<'EOF'
        package billing

        class TaxTest {
            @Test fun roundsHalfUp() = assertEquals(11, roundTax(10.5))
            @Test fun keepsWholeCents() = assertEquals(10, roundTax(10.0))
        }
        EOF
        rm -rf build/
        ./gradlew test --tests '*TaxTest'
    """.trimIndent()

    private const val RULE = "────────────────────────────────────────"

    private fun ask(body: List<String>, reason: String, vararg options: String) =
        RULE + "\n Bash command\n\n" + body.joinToString("\n") { if (it.isBlank()) "" else "   $it" } + "\n\n   $reason\n\n Do you want to proceed?\n" +
            options.mapIndexed { i, o -> (if (i == 0) " ❯ " else "   ") + "${i + 1}. $o" }.joinToString("\n") + "\n\n Esc to cancel · Tab to amend\n"

    val script = "● I'll change it and run the tests.\n\n" + ask(SCRIPT.lines() + ABOUT, "Hook PreToolUse:Bash requires confirmation for this command: Deletes a folder (rm -rf). User must confirm.", "Yes", "No")

    const val PUSH = "git push origin v2.1"
    const val PUSH_ABOUT = "Push the release tag"
    val push = "● The tag is ready.\n\n" +
        ask(listOf(PUSH, PUSH_ABOUT), "Permission rule Bash(git push:*) requires confirmation for this command.", "Yes", "Yes, and don't ask again for git push commands in ~/work/app", "No")

    val region = "● The bucket needs a home.\n\n$RULE\n ☐ Region\n\nWhich region should the bucket use?\n\n❯ 1. eu-west-1\n     Close to most users\n  2. us-east-1\n     Cheapest\n\nEnter to select · ↑/↓ to navigate · Esc to cancel\n"
}
