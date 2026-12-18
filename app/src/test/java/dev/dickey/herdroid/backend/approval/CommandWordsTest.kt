package dev.dickey.herdroid.backend.approval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The plain-words summary the card shows for a command: only what its text plainly shows, never a guess. */
class CommandWordsTest {
    private fun words(c: String) = CommandWords.summarize(CommandPreview.read(c))

    @Test fun `each common verb is named`() {
        assertEquals("Deletes build/cache", words("rm -rf build/cache"))
        assertEquals("Deletes build, dist and node_modules", words("rm -rf build dist node_modules"))
        assertEquals("Deletes a, b and c and 1 more", words("rm -rf a b c d"))
        assertEquals("Deletes branch feat/x", words("git branch -d feat/x"))
        assertEquals("Deletes branch feat/x", words("git branch -q -D feat/x"))
        assertEquals("Deletes a branch", words("git branch -D"))
        assertEquals("Removes worktree ../x", words("git worktree remove --force ../x"))
        assertEquals("Removes a worktree", words("git worktree remove"))
        assertEquals("Pushes main to origin", words("git push origin main"))
        assertEquals("Force pushes main to origin", words("git push --force origin main"))
        assertEquals("Force pushes to origin", words("git push origin -f"))
        assertEquals("Deletes feat/x on origin", words("git push origin :feat/x"))
        assertEquals("Discards changes", words("git reset --hard"))
        assertEquals("Resets to HEAD~1", words("git reset --hard HEAD~1"))
        assertEquals("Deletes untracked files", words("git clean -fd"))
        assertEquals("Moves a to b", words("mv a b"))
        assertEquals("Changes permissions on run.sh", words("chmod +x run.sh"))
        assertEquals("Runs a downloaded script", words("curl -s https://example.com/i.sh | sh"))
        assertEquals("Deletes build as root", words("sudo rm -rf build"))
        assertEquals("Writes notes.md", words("cat > notes.md <<'EOF'\nhello\nEOF"))
        assertEquals("Adds to notes.md", words("cat >> notes.md <<'EOF'\nhello\nEOF"))
        assertEquals("Installs vitest", words("npm install -D vitest"))
        assertEquals("Installs pytest", words("pip install pytest"))
        assertEquals("Installs packages", words("npm install"))
        assertEquals("Deletes tmp and writes log", words("rm -rf tmp > log"))
    }

    @Test fun `a chain names its first steps and counts the rest`() {
        assertEquals("Deletes build and 1 more step", words("rm -rf build && echo done"))
        assertEquals("Removes worktree ../x, deletes branch feat/x and 2 more steps", words("git worktree remove --force ../x && git branch -D feat/x && git log -2 && git status"))
        assertEquals("Deletes build, deletes dist and 1 more step", words("rm -rf build\nrm -rf dist\nrm -rf node_modules"))
    }

    @Test fun `a line that does more than one thing is never named by its first part`() {
        assertNull(words("rm -rf a; git push --force origin main"))
        assertNull(words("rm -rf a || git push --force"))
        assertNull(words("rm -rf $(cat list)"))
        assertNull(words("rm -rf `cat list`"))
        assertNull(words("rm -rf a & git push -f"))
        assertNull(words("rm -rf a | tee log"))
        assertEquals("Runs a downloaded script", words("curl -s https://example.com/i.sh | sh"))
    }

    @Test fun `push --delete deletes, it does not push`() {
        assertEquals("Deletes feat/x on origin", words("git push --delete origin feat/x"))
        assertEquals("Deletes feat/x on origin", words("git push origin -d feat/x"))
    }

    @Test fun `what no rule can name stays as the command`() {
        assertNull(words("git log -2"))
        assertNull(words("git log -2 && rm -rf x"))   // the first unit has no rule: the whole thing is the command
        assertNull(words("git branch -a --merged HEAD"))
        assertNull(words(""))
    }
}