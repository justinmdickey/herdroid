package dev.dickey.herdroid.backend

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Runs the real scripts, with the real git, on throwaway repositories. */
class GitChangesTest {
    private lateinit var root: File
    private lateinit var repo: File
    private val ran get() = File(root, "RAN")

    @Before fun setUp() {
        root = Files.createTempDirectory("changes").toFile().canonicalFile
        assumeTrue("needs git", runCatching { exec(root, "git", "--version").first == 0 }.getOrDefault(false))
        repo = File(root, "repo").apply { mkdirs() }
        git("init", "-q"); git("symbolic-ref", "HEAD", "refs/heads/main")
    }

    @After fun tearDown() { root.deleteRecursively() }

    private fun exec(dir: File, vararg argv: String): Pair<Int, ByteArray> {
        val pb = ProcessBuilder(*argv).directory(dir)
        pb.environment().clear()
        pb.environment() += mapOf(
            "PATH" to "/usr/local/bin:/usr/bin:/bin", "HOME" to root.path, "GIT_CONFIG_NOSYSTEM" to "1", "GIT_CEILING_DIRECTORIES" to root.path,
            "GIT_AUTHOR_NAME" to "t", "GIT_AUTHOR_EMAIL" to "t", "GIT_COMMITTER_NAME" to "t", "GIT_COMMITTER_EMAIL" to "t",
        )
        val err = File(root, "stderr")
        val p = pb.redirectError(err).start()
        p.outputStream.close()
        val out = p.inputStream.readBytes()
        val code = p.waitFor()
        if (argv[0] != "git") assertEquals("stderr stays empty", "", err.readText())
        return code to out
    }

    private fun git(vararg a: String, dir: File = repo) { assertEquals("git ${a.toList()}", 0, exec(dir, "git", *a).first) }
    private fun write(path: String, text: String) = File(repo, path).apply { parentFile!!.mkdirs(); writeText(text) }
    private fun commit() { git("add", "-A"); git("commit", "-q", "-m", "c") }

    private val shells = listOf("/bin/sh", "/bin/dash", "/bin/bash").filter { File(it).canExecute() }

    /**
     * The scripts' time budget here: the app's own limit is [SafeGit.SECONDS], but a loaded machine (four test JVMs at once) runs every
     * process slower, and a script cut short by its budget answers "failed" where an idle one answers well. Room, not a loosened check.
     */
    private val budget = 60

    /** Every shell the machine has must give the same answer. */
    private fun run(command: String): ByteArray = shells.map { exec(root, it, "-c", command).second }.also { all -> all.forEach { assertTrue(it.contentEquals(all[0])) } }[0]
    private fun list(dir: File = repo) = ChangesProbe.parse(run(ChangesProbe.command(dir.path, seconds = budget)))
    private fun files(dir: File = repo) = (list(dir) as ChangesResult.Files).files
    private fun diff(f: ChangedFile, dir: File = repo) = DiffProbe.known(f) ?: DiffProbe.parse(run(DiffProbe.command(dir.path, f, seconds = budget)))
    private fun lines(f: ChangedFile) = (diff(f) as DiffResult.Lines).lines
    private fun draw(l: DiffLine) = when (l.kind) { DiffKind.Added -> "+"; DiffKind.Removed -> "-"; DiffKind.Same -> " "; DiffKind.Gap -> "@"; DiffKind.Note -> "!" } + l.text

    @Test fun `changed, new, deleted and renamed files, staged or not`() {
        write("edit.txt", "one\ntwo\nthree\n"); write("staged.txt", "a\n"); write("gone.txt", "x\ny\n"); write("old name.txt", (1..20).joinToString("\n", postfix = "\n"))
        commit()
        write("edit.txt", "one\n2\nthree\nfour\n")
        write("staged.txt", "a\nb\n"); git("add", "staged.txt"); write("staged.txt", "a\nb\nc\n")
        File(repo, "gone.txt").delete()
        git("mv", "old name.txt", "moved.txt")
        write("dir/new.txt", "1\n2\n3")
        write("added.txt", "1\n"); git("add", "added.txt")
        val r = list() as ChangesResult.Files
        assertEquals("main", r.branch)
        assertFalse(r.cut)
        assertEquals(
            listOf(
                ChangedFile("added.txt", FileMark.New, null, 1, 0), ChangedFile("dir/new.txt", FileMark.New, null, 3, 0, untracked = true),
                ChangedFile("edit.txt", FileMark.Changed, null, 2, 1), ChangedFile("gone.txt", FileMark.Deleted, null, 0, 2),
                ChangedFile("moved.txt", FileMark.Renamed, "old name.txt", 0, 0), ChangedFile("staged.txt", FileMark.Changed, null, 2, 0),
            ),
            r.files,
        )
        val f = r.files.associateBy { it.path }
        assertEquals(
            listOf(DiffLine(DiffKind.Gap, ""), DiffLine(DiffKind.Same, "one", 1, 1), DiffLine(DiffKind.Removed, "two", old = 2), DiffLine(DiffKind.Added, "2", new = 2), DiffLine(DiffKind.Same, "three", 3, 3), DiffLine(DiffKind.Added, "four", new = 4)),
            lines(f.getValue("edit.txt")),
        )
        assertEquals(listOf("@", " a", "+b", "+c"), lines(f.getValue("staged.txt")).map(::draw))
        assertEquals(listOf("@", "-x", "-y"), lines(f.getValue("gone.txt")).map(::draw))
        assertEquals(listOf("@", "+1", "+2", "+3", "!No line break at the end"), lines(f.getValue("dir/new.txt")).map(::draw))
        assertEquals(emptyList<DiffLine>(), lines(f.getValue("moved.txt")))
    }

    @Test fun `a plain folder, a missing one, a clean one and one without a commit`() {
        val plain = File(root, "plain").apply { mkdirs() }
        assertEquals(ChangesResult.Nothing(NoChanges.NotARepo), list(plain))
        assertEquals(ChangesResult.Nothing(NoChanges.NoFolder), list(File(root, "nope")))
        assertEquals(ChangesResult.Nothing(NoChanges.NotARepo), list(File(repo, ".git")))
        assertEquals(ChangesResult.Files("main", emptyList()), list())
        write("a.txt", "1\n"); git("add", "a.txt"); write("b.txt", "1\n2\n")
        assertEquals(listOf(ChangedFile("a.txt", FileMark.New, null, 1, 0), ChangedFile("b.txt", FileMark.New, null, 2, 0, untracked = true)), files())
        assertEquals(listOf("@", "+1"), lines(files()[0]).map(::draw))
        commit()
        assertEquals(ChangesResult.Files("main", emptyList(), commit = lastCommit()), list())
    }

    @Test fun `a folder deeper inside, also through a link, shows the whole repository`() {
        write("top.txt", "1\n"); write("a/b/in.txt", "1\n"); commit()
        write("top.txt", "2\n"); write("a/b/in.txt", "2\n"); write("a/new.txt", "n\n")
        val link = File(root, "link").also { Files.createSymbolicLink(it.toPath(), File(repo, "a/b").toPath()) }
        for (d in listOf(File(repo, "a/b"), link)) {
            assertEquals(listOf("a/b/in.txt", "a/new.txt", "top.txt"), files(d).map { it.path })
            files(d).forEach { assertTrue(it.path, (diff(it, d) as DiffResult.Lines).lines.size > 1) }
        }
    }

    @Test fun `strange names stay names`() {
        val names = listOf(
            "two words.txt", "it's \"quoted\".txt", "line\nbreak.txt", "-rf", "--output=x", "\$(touch RAN)", "`touch RAN`", "; touch RAN", "back\\slash", "*", ":(top)x", "tab\tname", "=numbers", "ünï.txt", " lead", "trail ",
        )
        val tricky = File(root, "-dir \$(touch RAN) it's\n\"x\"").apply { mkdirs() }
        repo.renameTo(File(tricky, "repo")); repo = File(tricky, "repo")
        names.forEach { write("known $it", "1\n"); write("$it.k", "1\n") }
        write("plain.txt", "keep\n"); commit()
        names.forEach { write("known $it", "2\n"); write("$it.k", "2\n"); write(it, "new\n") }
        val got = files()
        assertEquals((names + names.map { "known $it" } + names.map { "$it.k" }).sorted(), got.map { it.path })
        for (f in got) {
            assertEquals(f.path, if (f.untracked) listOf(1, 0) else listOf(1, 1), listOf(f.added, f.removed))
            assertEquals(f.path, if (f.untracked) listOf("@", "+new") else listOf("@", "-1", "+2"), lines(f).map(::draw))
        }
        assertEquals(emptyList<String>(), root.walk().filter { it.name == "RAN" || it.name == "x" }.map { it.path }.toList())
    }

    @Test fun `a file renamed to the name of a mark does not break the list`() {
        write("=numbers", "1\n2\n3\n"); commit()
        git("mv", "=numbers", "z")
        assertEquals(listOf(ChangedFile("z", FileMark.Renamed, "=numbers", 0, 0)), files())
    }

    @Test fun `binary, very large and special files`() {
        File(repo, "pic.bin").writeBytes(ByteArray(100) { it.toByte() }); write("big.txt", "x\n"); commit()
        File(repo, "pic.bin").writeBytes(ByteArray(100) { (it + 1).toByte() })
        File(repo, "new.bin").writeBytes(ByteArray(100) { it.toByte() })
        write("big.txt", "0123456789\n".repeat(1_100_000))
        write("bignew.txt", "0123456789\n".repeat(1_100_000))
        Files.createSymbolicLink(File(repo, "link").toPath(), File("/etc/hostname").toPath())
        File(repo, "inner").mkdirs(); git("init", "-q", dir = File(repo, "inner")); File(repo, "inner/x").writeText("x")
        val f = files().associateBy { it.path }
        assertEquals(setOf("big.txt", "bignew.txt", "inner/", "link", "new.bin", "pic.bin"), f.keys)
        for (n in listOf("big.txt", "bignew.txt", "new.bin", "pic.bin")) assertNull(n, f.getValue(n).added)
        assertEquals(DiffResult.Binary, diff(f.getValue("pic.bin")))
        assertEquals(DiffResult.Binary, diff(f.getValue("new.bin")))
        assertEquals(DiffResult.TooLarge, diff(f.getValue("big.txt")))
        assertEquals(DiffResult.TooLarge, diff(f.getValue("bignew.txt")))
        assertEquals(DiffResult.Folder, diff(f.getValue("inner/")))
        assertEquals(listOf("!A link, not a file", "@", "+/etc/hostname"), lines(f.getValue("link")).map(::draw))
        assertEquals(DiffResult.Gone, diff(ChangedFile("nope", FileMark.New, untracked = true)))
        commitAllBut("inner"); git("rm", "-q", "--cached", "big.txt"); File(repo, "big.txt").delete()
        assertEquals("deleted, so only git knows its size", DiffResult.TooLarge, diff(files().first { it.path == "big.txt" }))
    }

    private fun commitAllBut(dir: String) { git("add", "-A", "--", ".", ":!$dir"); git("commit", "-q", "-m", "c") }

    @Test fun `a long diff stops at the limit and says so`() {
        write("long.txt", "a\n"); commit()
        write("long.txt", "line\n".repeat(DiffProbe.MAX_LINES + 50))
        val r = diff(files()[0]) as DiffResult.Lines
        assertTrue(r.cut); assertEquals(DiffProbe.MAX_LINES, r.lines.size)
        write("long.txt", ("y".repeat(3_000) + "\n").repeat(400))
        val wide = diff(files()[0]) as DiffResult.Lines
        assertTrue(wide.cut); assertTrue(wide.lines.size in 100..140)
        assertTrue(wide.lines.all { it.text.length <= DiffProbe.MAX_CHARS + 1 })
    }

    @Test fun `many new files are listed up to the limit`() {
        repeat(ChangesProbe.MAX_FILES + 5) { write("n/%04d".format(it), "1\n") }
        val r = list() as ChangesResult.Files
        assertTrue(r.cut); assertEquals(ChangesProbe.MAX_FILES, r.files.size)
        assertEquals(ChangesProbe.MAX_COUNTED, r.files.count { it.added != null })
    }

    @Test fun `a merge conflict and a changed permission`() {
        write("f.txt", "a\n"); write("run.sh", "x\n"); commit()
        git("checkout", "-q", "-b", "other"); write("f.txt", "o\n"); commit()
        git("checkout", "-q", "main"); write("f.txt", "m\n"); commit()
        assertEquals(1, exec(repo, "git", "merge", "other").first)
        File(repo, "run.sh").setExecutable(true)
        val f = files()
        assertEquals(listOf(FileMark.Conflict, FileMark.Changed), f.map { it.mark })
        assertEquals(listOf("@", "+<<<<<<< HEAD", " m", "+=======", "+o", "+>>>>>>> other"), lines(f[0]).map(::draw))
        assertEquals(listOf("!Permissions: 644 to 755"), lines(f[1]).map(::draw))
    }

    @Test fun `nothing the repository names is run, and nothing in it is written`() {
        write(".gitattributes", "*.txt filter=evil diff=evil\n*.k filter=we.ird-name\n"); write("a.txt", "1\n"); write("a.k", "1\n"); write("same.txt", "1\n"); commit()
        val touch = "touch '${ran.path}'; cat"
        val hook = File(repo, ".git/hooks/evil").apply { parentFile!!.mkdirs(); writeText("#!/bin/sh\ntouch '${ran.path}'\n"); setExecutable(true) }
        for (h in listOf("post-index-change", "pre-commit", "fsmonitor-watchman")) hook.copyTo(File(hook.parentFile, h), overwrite = true).setExecutable(true)
        for ((k, v) in listOf(
            "filter.evil.clean" to touch, "filter.evil.smudge" to touch, "filter.evil.process" to touch, "filter.evil.required" to "true",
            "filter.we.ird-name.clean" to touch, "filter.we.ird-name.required" to "true",
            "diff.evil.textconv" to hook.path, "diff.evil.command" to hook.path, "diff.external" to hook.path,
            "core.fsmonitor" to hook.path, "core.pager" to touch, "pager.status" to touch, "pager.diff" to touch, "core.sshCommand" to hook.path, "core.editor" to hook.path,
            "color.ui" to "always", "diff.noprefix" to "true", "diff.submodule" to "log", "status.showUntrackedFiles" to "no", "status.short" to "true",
        )) git("config", k, v)
        Thread.sleep(20)
        write("a.txt", "2\n"); write("a.k", "2\n"); write("new.txt", "n\n")
        File(repo, "same.txt").setLastModified(1_000_000_000_000)   // looks changed until it is read: what a plain status writes back
        fun state() = File(repo, ".git").walk().filter { it.isFile }.associate { it.path to Pair(it.lastModified(), it.readBytes().toList()) }
        val before = state()
        assertEquals(listOf("a.k", "a.txt", "new.txt"), files().map { it.path })
        files().forEach { f -> assertEquals(f.path, if (f.untracked) listOf("@", "+n") else listOf("@", "-1", "+2"), lines(f).map(::draw)) }
        // The list keeps to status.showUntrackedFiles, so the new file is not in its count.
        assertEquals(GitInfo("main", 2, 2, 2), GitProbe.parse(String(run(GitProbe.command(repo.path))).lines()))
        assertFalse("a program of the repository ran", ran.exists())
        assertEquals(before, state())
        // The same repository with a plain git does run them: the test can fail.
        exec(repo, "git", "status", "--porcelain")
        assertTrue(ran.exists())
    }

    @Test fun `a detached head is named by its short commit`() {
        write("f.txt", "a\n"); commit()
        val clean = String(run(GitProbe.command(repo.path))).lines()
        println("clean: ${clean.joinToString(" | ")}")
        assertEquals("main", GitProbe.parse(clean)!!.branch)
        val head = String(exec(repo, "git", "rev-parse", "--short", "HEAD").second).trim()
        git("checkout", "-q", "--detach", "HEAD")
        val det = String(run(GitProbe.command(repo.path))).lines()
        println("detached: ${det.joinToString(" | ")}")
        val d = GitProbe.parse(det)
        assertEquals(GitInfo("detached at $head", 0, 0, 0), d)
        // An unborn repository names its branch: nothing crashes, nothing is null.
        val unborn = File(root, "unborn").apply { mkdirs() }
        git("init", "-q", dir = unborn)
        val unb = String(run(GitProbe.command(unborn.path))).lines()
        println("unborn: ${unb.joinToString(" | ")}")
        val u = GitProbe.parse(unb)
        assertTrue(u != null && u.branch.isNotBlank())
        // A folder that is no repository answers nothing.
        val plain = File(root, "plain").apply { mkdirs() }
        val not = String(run(GitProbe.command(plain.path))).lines()
        println("not a repo: ${not.joinToString(" | ")}")
        assertNull(GitProbe.parse(not))
    }

    @Test fun `a filter that cannot be switched off stops the reading`() {
        write("a.txt", "1\n"); commit()
        git("config", "filter.a=b.clean", "touch '${ran.path}'")
        assertEquals(ChangesResult.Nothing(NoChanges.Failed), list())
        assertNull(GitProbe.parse(String(run(GitProbe.command(repo.path))).lines()))
        assertFalse(ran.exists())
    }

    @Test fun `a submodule's own config is not used either`() {
        val sub = File(root, "sub").apply { mkdirs() }
        git("init", "-q", dir = sub); File(sub, "s.txt").writeText("1\n"); File(sub, ".gitattributes").writeText("* filter=evil\n")
        git("add", "-A", dir = sub); git("commit", "-q", "-m", "c", dir = sub)
        git("-c", "protocol.file.allow=always", "submodule", "add", "-q", sub.path, "sub"); commit()
        val inner = File(repo, "sub")
        git("config", "filter.evil.clean", "touch '${ran.path}'; cat", dir = inner)
        Thread.sleep(20)
        File(inner, "s.txt").writeText("2\n")
        assertEquals(emptyList<ChangedFile>(), files())
        assertFalse(ran.exists())
    }

    @Test fun `a missing object of a partial clone is not fetched`() {
        write("a.txt", "1\n"); commit()
        val id = String(exec(repo, "git", "rev-parse", "HEAD:a.txt").second).trim()
        git("config", "core.repositoryFormatVersion", "1"); git("config", "extensions.partialClone", "origin")
        git("config", "remote.origin.url", "ssh://host.invalid/x"); git("config", "remote.origin.promisor", "true")
        git("config", "core.sshCommand", "touch '${ran.path}'; false")
        File(repo, ".git/objects/${id.take(2)}/${id.drop(2)}").delete()
        write("a.txt", "22\n")
        list(); diff(ChangedFile("a.txt", FileMark.Changed))
        assertFalse(ran.exists())
        exec(repo, "git", "diff")
        assertTrue("a plain diff does fetch", ran.exists())
    }

    @Test fun `the answer of a script that broke off is a failure, not an empty list`() {
        write("a.txt", "1\n")
        val out = run(ChangesProbe.command(repo.path))
        assertEquals(ChangesResult.Nothing(NoChanges.Failed), ChangesProbe.parse(out.copyOf(out.size - 3)))
        assertEquals(ChangesResult.Nothing(NoChanges.Failed), ChangesProbe.parse(ByteArray(0)))
        assertEquals(DiffResult.Failed, DiffProbe.parse(ByteArray(0)))
        assertEquals(DiffResult.Failed, DiffProbe.parse("ok".toByteArray()))
    }

    @Test fun `a name that is not UTF-8 is not sent back`() {
        assertEquals(DiffResult.BadName, DiffProbe.known(ChangedFile("a\uFFFD.txt", FileMark.Changed)))
    }

    @Test fun `hidden characters are written out`() {
        assertEquals("a\\u202Eb\\u001B[31m    x\\u200B", Visible.text("a\u202Eb\u001B[31m\tx\u200B"))
        write("a.txt", "a\r\nb\r\n"); commit()
        write("a.txt", "a\r\nc\r\n")
        assertEquals(listOf("@", " a", "-b", "+c"), lines(files()[0]).map(::draw))
        write("a.txt", "a\r\nb\n")
        assertEquals(listOf("@", " a\\r", "-b\\r", "+b"), lines(files()[0]).map(::draw))
    }

    @Test fun `a line that looks like a header stays a line`() {
        write("a.txt", "-- a/x\n@@ -1 +1 @@\n"); commit()
        write("a.txt", "++ b/x\nBinary files a and b differ\n")
        assertEquals(listOf("@", "--- a/x", "-@@ -1 +1 @@", "+++ b/x", "+Binary files a and b differ"), lines(files()[0]).map(::draw))
    }

    private fun said(vararg a: String) = String(exec(repo, "git", *a).second).trim()
    private fun lastCommit() = LastCommit(said("rev-parse", "HEAD").take(7), said("log", "-1", "--format=%ct").toLong() * 1000)
    private fun dropObject(path: String) { val id = said("rev-parse", "HEAD:$path"); assertTrue(File(repo, ".git/objects/${id.take(2)}/${id.drop(2)}").delete()) }

    // Review finding 3

    @Test fun `a file cannot forge the counts of another`() {
        write("auth.txt", "old\n"); write("z.txt", "x\n"); commit()
        write("auth.txt", "new\n".repeat(300))
        write("z.txt", "x".repeat(9_000) + "\n\u00000\t0\tauth.txt\u0000\u0000\u0000=new\u0000")
        val f = files().associateBy { it.path }
        assertEquals(setOf("auth.txt", "z.txt"), f.keys)
        assertEquals(300 to 1, f.getValue("auth.txt").let { it.added to it.removed })
    }

    @Test fun `the counts come without the text of the files`() {
        write("a.txt", "1\n"); commit(); write("a.txt", "SECRET LINE\n")
        assertFalse("SECRET" in String(run(ChangesProbe.command(repo.path))))
        assertFalse("SECRET" in String(run(GitProbe.command(repo.path))))
    }

    @Test fun `the first numbers of a file count`() {
        val out = "ok\u0000## main\u0000 M a\u0000\u0000=rc0\u0000\u0000\u0000=numbers\u00003\t1\ta\u00000\t0\ta\u0000\u0000=rc0\u0000\u0000\u0000=new\u0000\u0000\u0000=more\u00000\u00000\u00000\u0000\u0000\u0000\u0000=end\u0000"
        assertEquals(ChangedFile("a", FileMark.Changed, null, 3, 1), (ChangesProbe.parse(out.toByteArray()) as ChangesResult.Files).files.single())
    }

    // Finding 4

    @Test fun `a diff git could not make is a failure, not the same text`() {
        write("a.txt", "1\n"); commit(); dropObject("a.txt"); write("a.txt", "22\n")
        val f = files().single()
        assertNull("not counted is not zero", f.added)
        assertEquals(DiffResult.Failed, diff(f))
        File(repo, ".git/info/attributes").apply { parentFile!!.mkdirs(); writeText("a.txt -diff\n") }
        assertEquals("also when git was told it is not text", DiffResult.Failed, diff(f))
    }

    @Test fun `a new file that cannot be read is a failure`() {
        write("a.txt", "1\n"); commit(); write("new.txt", "n\n").setReadable(false)
        assumeTrue("not as root", !File(repo, "new.txt").canRead())
        assertEquals(DiffResult.Failed, diff(files().single()))
    }

    @Test fun `a diff that broke off is a failure, whatever it holds`() {
        write("a.txt", "1\n"); commit(); write("a.txt", "2\n")
        val out = run(DiffProbe.command(repo.path, files().single()))
        assertEquals(3, (DiffProbe.parse(out) as DiffResult.Lines).lines.size)
        for (n in 1..8) assertEquals(DiffResult.Failed, DiffProbe.parse(out.copyOf(out.size - n)))
    }

    @Test fun `empty files are called empty, a pure rename the same text`() {
        write("gone.txt", ""); write("old.txt", "a\nb\nc\n"); commit()
        File(repo, "gone.txt").delete(); git("mv", "old.txt", "new.txt"); write("e.txt", ""); write("staged.txt", ""); git("add", "staged.txt")
        val f = files().associateBy { it.path }
        for (n in listOf("gone.txt", "e.txt", "staged.txt")) assertEquals(n, listOf("!Empty file"), lines(f.getValue(n)).map(::draw))
        assertEquals(emptyList<DiffLine>(), lines(f.getValue("new.txt")))
    }

    // Finding 5

    @Test fun `files git was told to hide are counted`() {
        write("a.txt", "1\n"); write("b.txt", "1\n"); write("c.txt", "1\n"); commit()
        assertEquals(0, (list() as ChangesResult.Files).hidden)
        git("update-index", "--assume-unchanged", "a.txt"); git("update-index", "--skip-worktree", "b.txt")
        write("a.txt", "2\n"); write("b.txt", "2\n")
        File(repo, ".git/info/exclude").apply { parentFile!!.mkdirs(); writeText("# a comment\n*.log\n") }
        write("x.log", "1\n"); write("deep/er/line\nbreak.log", "1\n")
        assertEquals(ChangesResult.Files("main", emptyList(), hidden = 4, commit = lastCommit()), list())
        write("more.ignored", "1\n"); write("own", "*.ignored\n"); git("config", "core.excludesFile", File(repo, "own").path)
        assertEquals("a list of the repository's own", 5, (list() as ChangesResult.Files).hidden)
    }

    @Test fun `files left out by a sparse checkout are not called hidden`() {
        write("in/a.txt", "1\n"); write("out/b.txt", "1\n"); commit()
        git("config", "core.sparseCheckout", "true"); File(repo, ".git/info/sparse-checkout").apply { parentFile!!.mkdirs(); writeText("/in/\n") }
        git("read-tree", "-mu", "HEAD")
        assertFalse(File(repo, "out/b.txt").exists())
        assertEquals(0, (list() as ChangesResult.Files).hidden)
    }

    @Test fun `very many hidden files are counted up to the limit`() {
        commitOne(); repeat(ChangesProbe.MAX_HIDDEN + 20) { write("h/$it.log", "") }
        File(repo, ".git/info/exclude").apply { parentFile!!.mkdirs(); writeText("*.log\n") }
        assertEquals(ChangesProbe.MAX_HIDDEN, (list() as ChangesResult.Files).hidden)
    }

    private fun commitOne() { write("one.txt", "1\n"); commit() }

    @Test fun `a text file git was told not to show is shown`() {
        write("a.txt", "1\n"); write("gone.txt", "1\n"); write("pic.bin", "\u0000\u0001"); commit()
        File(repo, ".git/info/attributes").apply { parentFile!!.mkdirs(); writeText("* -diff\n") }
        write("a.txt", "2\n"); write("new.txt", "n\n"); File(repo, "gone.txt").delete(); write("pic.bin", "now text\n")
        val f = files().associateBy { it.path }
        assertEquals(listOf("@", "-1", "+2"), lines(f.getValue("a.txt")).map(::draw))
        assertEquals(listOf("@", "+n"), lines(f.getValue("new.txt")).map(::draw))
        assertEquals(listOf("@", "-1"), lines(f.getValue("gone.txt")).map(::draw))
        assertEquals(DiffResult.Binary, diff(f.getValue("pic.bin")))
    }

    @Test fun `a repository inside is counted and its new commit says it was not checked`() {
        val sub = File(root, "sub").apply { mkdirs() }
        git("init", "-q", dir = sub); File(sub, "s.txt").writeText("1\n"); git("add", "-A", dir = sub); git("commit", "-q", "-m", "c", dir = sub)
        git("-c", "protocol.file.allow=always", "submodule", "add", "-q", sub.path, "sub"); commit()
        assertEquals(1, (list() as ChangesResult.Files).inner)
        val inner = File(repo, "sub")
        File(inner, "s.txt").writeText("2\n"); git("commit", "-q", "-a", "-m", "d", dir = inner)
        assertEquals("!Its own repository, not checked", lines(files().single()).map(::draw).first())
        inner.deleteRecursively(); inner.mkdirs()
        assertEquals("not checked out: nothing in it to miss", 0, (list() as ChangesResult.Files).inner)
    }

    // Finding 6

    @Test fun `a status cut right at the end of a name is cut`() {
        // "## main" and 312 names of 641 bytes fill the part of 200,000 bytes exactly.
        commitOne(); File(repo, "one.txt").writeText("1\n")
        val dir = List(3) { "d".repeat(199) }.joinToString("/")   // 599, with the slash 600
        repeat(330) { write("$dir/" + "%037d".format(it), "") }
        val r = list() as ChangesResult.Files
        assertEquals(312, r.files.size); assertTrue(r.cut)
    }

    @Test fun `new files do not push changed ones off a full list`() {
        write("z/real.kt", "1\n"); commit(); write("z/real.kt", "2\n")
        repeat(ChangesProbe.MAX_FILES + 5) { write("!a%04d".format(it), "1\n") }
        val r = list() as ChangesResult.Files
        assertTrue(r.cut); assertEquals(ChangesProbe.MAX_FILES, r.files.size)
        assertEquals("z/real.kt", r.files.last().path)
    }

    // Finding 7

    @Test fun `links and files that can be run are named`() {
        write("file.txt", "x\n"); Files.createSymbolicLink(File(repo, "link").toPath(), File("/one").toPath()); Files.createSymbolicLink(File(repo, "back").toPath(), File("/one").toPath()); commit()
        File(repo, "file.txt").delete(); Files.createSymbolicLink(File(repo, "file.txt").toPath(), File("/etc/hostname").toPath())
        File(repo, "link").delete(); Files.createSymbolicLink(File(repo, "link").toPath(), File("/two").toPath())
        File(repo, "back").delete(); write("back", "y\n").setExecutable(true)
        write("run.sh", "r\n").setExecutable(true); write("staged.sh", "s\n").setExecutable(true); git("add", "staged.sh")
        Files.createSymbolicLink(File(repo, "odd").toPath(), File("a\n@@ -1 +1 @@\nb").toPath())
        Files.createSymbolicLink(File(repo, "dir").toPath(), root.toPath())
        val f = files().associateBy { it.path }
        fun drawn(n: String) = lines(f.getValue(n)).map(::draw)
        assertEquals(listOf("@", "-x", "!Now a link, was a file", "@", "+/etc/hostname", "!No line break at the end"), drawn("file.txt"))
        assertEquals("!A link, not a file", drawn("link").first())
        assertTrue("!Now a file that can be run, was a link" in drawn("back"))
        assertEquals(listOf("!New file, can be run", "@", "+r"), drawn("run.sh"))
        assertEquals(listOf("!New file, can be run", "@", "+s"), drawn("staged.sh"))
        assertEquals(listOf("!A link, not a file", "@", "+a", "+@@ -1 +1 @@", "+b"), drawn("odd"))
        assertEquals(listOf("!A link, not a file", "@", "+${root.path}"), drawn("dir"))
    }

    // Finding 8

    @Test fun `every invisible character is written out, emoji and accents are not`() {
        for (c in listOf(0x3164, 0xFFA0, 0x115F, 0x1160, 0xAD, 0x180E, 0x34F, 0xE000, 0xFFF9, 0x17B4)) {
            val s = String(Character.toChars(c))
            assertEquals("a\\u%04Xb".format(c), Visible.text("a${s}b"))
        }
        for (c in listOf(0xE0041, 0xE0100, 0xF0000, 0x1D173)) assertEquals("a\\u{%X}b".format(c), Visible.text("a" + String(Character.toChars(c)) + "b"))
        assertEquals("a half of a pair", "a\\uD83Db", Visible.text("a\uD83Db"))
        assertEquals("x\\uFE0F = 1", Visible.text("x\uFE0F = 1"))
        for (s in listOf("\uD83D\uDE00 caf\u00E9 cafe\u0301 \u65E5\u672C \u0627\u0644", "\u2764\uFE0F", "\uD83D\uDEE0\uFE0F")) assertEquals(s, Visible.text(s))
    }

    // Finding 11

    private val slow get() = File(root, "slow.pid")

    /** A folder of programs for PATH: the machine's own without the ones in [without], and a git whose status never ends. */
    private fun slowGit(vararg without: String): String {
        val bin = File(root, "bin-" + without.joinToString("-")).apply { mkdirs() }
        for (d in listOf("/usr/bin", "/bin")) File(d).listFiles().orEmpty().filter { it.name !in without && it.name != "git" && it.canExecute() && it.isFile }
            .forEach { File(bin, it.name).let { l -> if (!l.exists()) Files.createSymbolicLink(l.toPath(), it.toPath()) } }
        val real = listOf("/usr/bin/git", "/bin/git", "/usr/local/bin/git").first { File(it).canExecute() }
        File(bin, "git").apply { writeText("#!/bin/sh\nfor a; do [ \"\$a\" != status ] || { echo \$\$ >>'${slow.path}'; exec sleep 60; }; done\nexec $real \"\$@\"\n"); setExecutable(true) }
        return bin.path
    }

    @Test fun `a git that does not end is ended on the machine, with and without timeout`() {
        commitOne()
        for (path in listOf(slowGit(), slowGit("timeout"))) for (sh in shells) {
            slow.delete()
            val began = System.nanoTime()
            val out = exec(root, sh, "-c", "PATH='$path'; export PATH; " + ChangesProbe.command(repo.path, seconds = 2)).second
            assertEquals(ChangesResult.Nothing(NoChanges.Failed), ChangesProbe.parse(out))
            // A loaded machine runs every process slowly: the cap is for "the machine's own limit ended it, not the 60 s sleep".
            assertTrue("$sh took too long", System.nanoTime() - began < 30_000_000_000)
            assertTrue("$sh: the hung git never started, so nothing was ended", slow.exists())
            val pid = slow.readText().trim()
            assertFalse("$sh: git still runs", File("/proc/$pid/cmdline").let { it.exists() && "sleep" in it.readText() })
        }
    }

    @Test fun `a program in the repository never runs, whatever is in PATH`() {
        write("a.txt", "1\n"); commit(); write("a.txt", "2\n"); write("n.txt", "n\n")
        for (d in listOf("", "bin/")) for (t in listOf("git", "sh", "timeout", "date", "sleep", "head", "tail", "tr", "wc", "awk", "grep", "xargs", "readlink", "sed", "true"))
            write("$d$t", "#!/bin/sh\necho >>'${ran.path}'\n").setExecutable(true)
        val known = ChangedFile("a.txt", FileMark.Changed)
        val new = ChangedFile("n.txt", FileMark.New, untracked = true)
        for (cmd in listOf(ChangesProbe.command(repo.path), GitProbe.command(repo.path), DiffProbe.command(repo.path, known), DiffProbe.command(repo.path, new))) {
            val good = run(cmd)
            for (path in listOf(".:/usr/bin:/bin", ":/usr/bin:/bin", "bin:/usr/bin:/bin:")) for (sh in shells) {
                val out = exec(root, sh, "-c", "PATH='$path'; export PATH; $cmd").second
                assertFalse("$path in $sh", ran.exists())
                assertTrue("$path in $sh", good.contentEquals(out))
            }
        }
    }

    @Test fun `without timeout the answers are the same`() {
        write("a.txt", "1\n"); commit(); write("a.txt", "2\n"); write("n.txt", "n\n")
        val path = slowGit("timeout").also { File(it, "git").writeText("#!/bin/sh\nexec ${listOf("/usr/bin/git", "/bin/git", "/usr/local/bin/git").first { g -> File(g).canExecute() }} \"\$@\"\n") }
        val cmd = ChangesProbe.command(repo.path)
        for (sh in shells) assertTrue(sh, run(cmd).contentEquals(exec(root, sh, "-c", "PATH='$path'; export PATH; $cmd").second))
    }
}
