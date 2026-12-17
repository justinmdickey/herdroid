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
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.TimeUnit

/**
 * Runs the real script, under every shell there is, on a throwaway folder. Here are links that leave the folder, so nothing in this class may
 * use Kotlin's `walk` or `deleteRecursively`: they follow links. [tree] does not.
 */
class FilesTest {
    private lateinit var box: File
    private lateinit var root: File
    private lateinit var shells: List<File>

    @Before fun setUp() {
        box = Files.createTempDirectory("files").toFile().canonicalFile
        root = File(box, "app").apply { mkdirs() }
        // The script starts `sh` by name: one folder for each shell, where that name is this shell.
        shells = listOf("/bin/sh", "/bin/dash", "/bin/bash", "/bin/busybox", "/usr/bin/busybox").map(::File).filter { it.canExecute() }.map { sh ->
            File(box, "shell-" + sh.path.replace('/', '_')).apply { mkdirs(); link(File(this, "sh"), sh.path) }
        }
        assertTrue(shells.isNotEmpty())
    }

    /** Everything under [box], each folder before what is in it. A link is one entry and is not followed. */
    private fun tree(): List<Path> = Files.walk(box.toPath()).use { s -> s.toArray().map { it as Path } }

    @After fun tearDown() { tree().asReversed().forEach(Files::delete) }

    private fun link(at: File, to: String) { Files.createSymbolicLink(at.toPath(), File(to).toPath()) }
    private fun write(path: String, text: String) = File(root, path).apply { parentFile!!.mkdirs(); writeText(text) }
    private fun sh(vararg argv: String) = assertEquals(0, ProcessBuilder(*argv).directory(root).start().waitFor())

    private fun exec(shell: File, command: String, path: String = "/usr/local/bin:/usr/bin:/bin", env: Map<String, String> = emptyMap()): ByteArray {
        val err = File(box, "stderr")
        val pb = ProcessBuilder(File(shell, "sh").path, "-c", command).directory(box).redirectError(err)
        pb.environment().clear()
        pb.environment() += mapOf("PATH" to "${shell.path}:$path", "HOME" to box.path, "CDPATH" to box.path) + env
        val p = pb.start()
        p.outputStream.close()
        val out = p.inputStream.readBytes()
        assertTrue(p.waitFor(30, TimeUnit.SECONDS))
        assertEquals("stderr stays empty", "", err.readText())
        return out
    }

    /** Every shell the machine has must give the same answer. */
    private fun open(path: String, dir: String = root.path): FilesResult = FilesProbe.known(path) ?: raw(path, dir)
    private fun raw(path: String, dir: String = root.path): FilesResult {
        val all = shells.map { exec(it, FilesProbe.command(dir, path)) }
        all.forEach { assertTrue(it.size <= FilesProbe.MAX_BYTES && it.contentEquals(all[0])) }
        return FilesProbe.parse(all[0])
    }
    private fun entries(path: String = "", dir: String = root.path) = (open(path, dir) as FilesResult.Folder).entries
    private fun lines(path: String, dir: String = root.path) = (open(path, dir) as FilesResult.Text).rows.map { it.text }
    private fun no(why: NoFile) = FilesResult.Nothing(why)

    @Test fun `folders first, then files by name with their size, and no git folder`() {
        write("b.txt", "12345"); write("A.txt", ""); write(".hidden", "x"); write("..odd", "xy"); write("zoo/in.txt", "1"); write("Docs/deep/x", "1"); write(".git/config", "x"); write(".github/x", "1")
        assertEquals(
            listOf(
                FileEntry(".github", FileKind.Folder), FileEntry("Docs", FileKind.Folder), FileEntry("zoo", FileKind.Folder),
                FileEntry("..odd", FileKind.File, 2), FileEntry(".hidden", FileKind.File, 1), FileEntry("A.txt", FileKind.File, 0), FileEntry("b.txt", FileKind.File, 5),
            ),
            entries(),
        )
        assertEquals(listOf(FileEntry("deep", FileKind.Folder)), entries("Docs"))
        assertEquals(listOf("1"), lines("Docs/deep/x"))
        File(root, "empty").mkdirs()
        assertEquals(FilesResult.Folder(emptyList()), open("empty"))
    }

    @Test fun `a worktree's git file is hidden too`() {
        write(".git", "gitdir: elsewhere"); write("a", "1")
        assertEquals(listOf("a"), entries().map { it.name })
    }

    @Test fun `only the root's own git folder is hidden`() {
        write("sub/.git/config", "x"); write("module/.git", "gitdir: elsewhere"); write(".git/config", "x"); link(File(root, "self"), ".")
        assertEquals(listOf(FileEntry(".git", FileKind.Folder)), entries("sub"))
        assertEquals(listOf(".git"), entries("module").map { it.name })
        for (p in listOf("", "self")) assertEquals(listOf("module", "sub", "self"), entries(p).map { it.name })
    }

    @Test fun `a program in the folder never runs, whatever is in PATH`() {
        write("a", "text"); write("sub/b", "1"); link(File(root, "l"), "a")
        for (d in listOf("", "bin/", "sub/", "sub/bin/")) for (t in listOf("sh", "timeout", "true", "stat", "readlink", "head", "wc", "find", "tr", "sleep"))
            write("$d$t", "#!/bin/sh\necho >>'${box.path}/RAN'\n").setExecutable(true)
        val ways = listOf("", "a", "l", "sub", "sub/b")
        val good = ways.map(::open)
        for (path in listOf(".:/usr/bin:/bin", ":/usr/bin:/bin", "bin:./bin:/usr/bin:/bin", "/usr/bin::/bin:", "..:.::bin:/usr/bin:.:/bin")) for (s in shells) {
            assertEquals(path, good, ways.map { FilesProbe.parse(exec(s, FilesProbe.command(root.path, it), path)) })
            assertFalse("$path in ${s.name}", File(box, "RAN").exists())
        }
    }

    @Test fun `the rest of PATH keeps its order and its strange names`() {
        val set = SafePath.SET + "printf %s \"\$PATH\""
        for ((from, to) in listOf("/b:.:/a b/*:/c" to "/b:/a b/*:/c", "/a" to "/a", "a:/a:/a:" to "/a:/a", ".::b" to "/usr/local/bin:/usr/bin:/bin", "" to "/usr/local/bin:/usr/bin:/bin"))
            for (s in shells) assertEquals(to, String(exec(s, "PATH='$from'; $set")))
    }

    @Test fun `an exported noglob does not empty the folder`() {
        write("a", "1"); write("d/x", "1")
        for (s in shells) assertEquals(open(""), FilesProbe.parse(exec(s, FilesProbe.command(root.path, ""), env = mapOf("SHELLOPTS" to "noglob"))))
    }

    @Test fun `a folder with too many files is refused before its names are read`() {
        repeat(FilesProbe.MAX_RAW) { Files.createFile(File(root, "f$it").toPath()) }
        assertTrue((open("") as FilesResult.Folder).cut)
        write("line\nbreak", "1")
        assertEquals(no(NoFile.TooMany), open(""))
        assertEquals("a file in it still opens", listOf("1"), lines("line\nbreak"))
    }

    @Test fun `the count stops at the limit`() {
        write("a", "1")
        val endless = tools("endless", timeout = true, "find" to "while printf './x\\000./y\\000./z\\000'; do :; done")
        // A Mac says it in the folder's link count: names and two more.
        fun mac(links: Int) = tools("mac-$links", timeout = false, "stat" to "[ \"\$1\" = -f ] || exit 1; case \"\$2\" in %l) echo $links;; %z) shift 2; exec /usr/bin/stat -c %s \"\$@\";; esac")
        val big = mac(FilesProbe.MAX_RAW + 3)
        val full = mac(FilesProbe.MAX_RAW + 2)
        fun ask(s: File, bin: File) = FilesProbe.parse(exec(s, FilesProbe.command(root.path, ""), bin.path))
        for (s in shells) {
            assertEquals(no(NoFile.TooMany), ask(s, endless))
            assertEquals(no(NoFile.TooMany), ask(s, big))
            assertEquals(open(""), ask(s, full))
        }
    }

    @Test fun `500 entries at most, and it says so`() {
        repeat(3) { File(root, "dir$it").mkdirs() }
        repeat(497) { write("f%03d".format(it), "x".repeat(it % 7)) }
        val all = open("") as FilesResult.Folder
        assertFalse(all.cut)
        assertEquals(500, all.entries.size)
        all.entries.drop(3).forEachIndexed { i, e -> assertEquals(FileEntry("f%03d".format(i), FileKind.File, (i % 7).toLong()), e) }
        write("one more", "1")
        val more = open("") as FilesResult.Folder
        assertTrue(more.cut)
        assertEquals(500, more.entries.size)
        repeat(501) { File(root, "many/d$it").mkdirs() }
        (open("many") as FilesResult.Folder).let { assertTrue(it.cut); assertEquals(500, it.entries.size) }
    }

    private val strange = listOf(
        "two words", "it's \"quoted\"", "line\nbreak", "ends in a break\n", "-rf", "--help", "-", "\$(touch RAN)", "`touch RAN`", "; touch RAN", "& touch RAN", "back\\slash", "\\000", "%s%n", "*", "[a]", "?", "~", "!!",
        "tab\tname", "bell\u0007\u001B[31m", "\u0001", "ünï", "\u202Etxt.exe", "\uD83D\uDE80", " lead", "trail ", "=0", "=1", "dir", "file", "s1", "...", "x", "#c", "\$HOME", "{a,b}", "'",
    )

    @Test fun `strange names stay names`() {
        val tricky = File(box, "-dir \$(touch RAN) it's\n\"x\" \\ [a]*\n").apply { mkdirs() }
        root = tricky
        for (n in strange) { write("files/$n", "in this file: $n"); write("dirs/$n/inner $n", "deep"); link(File(root, "dirs/to $n"), "../files/$n") }
        val files = entries("files", root.path)
        assertEquals(strange.toSet(), files.map { it.name }.toSet())
        assertEquals(strange.size, files.size)
        for (f in files) {
            assertEquals(f.name, FileEntry(f.name, FileKind.File, "in this file: ${f.name}".toByteArray().size.toLong()), f)
            assertEquals(f.name, "in this file: ${f.name}".removeSuffix("\n").split('\n').map(Visible::text), lines("files/${f.name}"))
        }
        val dirs = entries("dirs")
        assertEquals(strange.toSet(), dirs.filter { it.kind == FileKind.Folder }.map { it.name }.toSet())
        for (n in strange) {
            assertEquals(n, listOf("inner $n"), entries("dirs/$n").map { it.name })
            assertEquals(n, listOf("deep"), lines("dirs/$n/inner $n"))
            assertEquals(n, "../files/$n", dirs.single { it.name == "to $n" }.target)
            assertEquals(n, lines("files/$n"), lines("dirs/to $n"))
        }
        assertEquals(emptyList<Path>(), tree().filter { it.fileName.toString() == "RAN" })
        assertEquals("relative and starting with a dash", listOf("dirs", "files"), entries("", tricky.name).map { it.name })
    }

    @Test fun `a name that is not UTF-8 is listed but not opened`() {
        // Java cannot always name such a file, so a shell makes it and takes it away.
        sh("sh", "-c", "printf hello > \"\$(printf 'caf\\351')\"")
        try {
            val e = entries().single()
            assertEquals(5L, e.size)
            assertEquals(no(NoFile.BadName), open(e.name))
        } finally {
            sh("sh", "-c", "unlink \"\$(printf 'caf\\351')\"")
        }
    }

    @Test fun `two names that look the same are two entries, and neither opens`() {
        sh("sh", "-c", "printf 1 > \"\$(printf 'a\\377.sh')\"; printf 22 > \"\$(printf 'a\\376.sh')\"")
        try {
            val e = entries()
            assertEquals(listOf("a\uFFFD.sh", "a\uFFFD.sh"), e.map { it.name })
            assertEquals(listOf(1L, 2L), e.map { it.size!! }.sorted())
            e.forEach { assertEquals(no(NoFile.BadName), open(it.name)) }
            assertEquals(no(NoFile.BadName), open("a\uFFFD.sh/x"))
        } finally {
            sh("sh", "-c", "unlink \"\$(printf 'a\\377.sh')\"; unlink \"\$(printf 'a\\376.sh')\"")
        }
    }

    @Test fun `an entry that came as a folder and as a file is there once`() {
        assertEquals(FilesResult.Folder(listOf(FileEntry("a", FileKind.Folder), FileEntry("b", FileKind.File, 7))), FilesProbe.parse("dir\u0000da\u0000fa\u0000fb\u0000s5\n7\u0000=0\u0000".toByteArray()))
    }

    @Test fun `nothing above the folder opens`() {
        File(box, "secret").writeText("no"); File(box, "app2").mkdirs(); File(box, "app2/secret").writeText("no"); File(box, "app\n").mkdirs(); File(box, "app\n/secret").writeText("no")
        write("sub/a", "1")
        // Both the app and, without it, the script refuse.
        for (p in listOf("..", "../secret", "sub/../../secret", "sub/..", ".", "./sub", "sub/.", "sub//a", "/etc", "/etc/passwd", "/", "sub/", "../app2", "../app/sub", "../app\n/secret")) {
            assertEquals(p, no(NoFile.Outside), FilesProbe.known(p))
            assertEquals(p, no(NoFile.Outside), raw(p))
        }
        for (p in listOf(".. ", "..\n", "..\n/secret", "~", "\$PWD", "..\\secret")) assertEquals(p, no(NoFile.Gone), open(p))
    }

    @Test fun `a link is a link, and opens only inside the folder`() {
        File(box, "secret").writeText("no"); File(box, "app2").mkdirs(); File(box, "app2/f").writeText("no"); File(box, "app\n").mkdirs(); File(box, "app\n/f").writeText("no")
        write("real/note.txt", "hello"); write("real/deep/x", "1")
        val links = mapOf(
            "file" to "real/note.txt", "absolute" to "${root.path}/real/note.txt", "folder" to "real", "slash" to "real/.", "chain" to "file", "self" to ".", "around" to "../app/real/note.txt", "real/up" to "..",
            "out" to "../secret", "out-absolute" to "/etc/passwd", "parent" to "..", "sibling" to "../app2", "sibling-file" to "../app2/f", "look-alike" to "../app\n", "look-alike-file" to "../app\n/f", "chain-out" to "out",
            "gone" to "nope", "gone-out" to "../nope/x", "loop" to "loop", "loop1" to "loop2", "loop2" to "loop1", "device" to "/dev/zero",
        )
        links.forEach { (a, b) -> link(File(root, a), b) }
        val shown = entries().associateBy { it.name }
        links.filterKeys { '/' !in it }.forEach { (a, b) -> assertEquals(FileEntry(a, FileKind.Link, target = b), shown[a]) }

        for (p in listOf("file", "absolute", "chain", "around", "folder/note.txt", "slash/note.txt", "self/self/file", "folder/up/real/note.txt")) assertEquals(p, listOf("hello"), lines(p))
        for (p in listOf("folder", "slash", "self/real")) assertEquals(p, entries("real"), entries(p))
        assertEquals(entries(), entries("real/up"))
        for (p in listOf("out", "out-absolute", "parent", "sibling", "sibling-file", "look-alike", "look-alike-file", "chain-out", "parent/secret", "sibling/f", "look-alike/f", "parent/app2/f", "device")) assertEquals(p, no(NoFile.Outside), open(p))
        for (p in listOf("gone", "gone-out", "loop", "loop1")) assertEquals(p, no(NoFile.BrokenLink), open(p))
    }

    @Test fun `the agent's folder may itself be a link, or the top of the disk`() {
        write("a.txt", "1"); link(File(box, "way"), "app")
        assertEquals(listOf("1"), lines("a.txt", File(box, "way").path))
        assertEquals(listOf("1"), lines(root.path.drop(1) + "/a.txt", "/"))
        assertTrue(entries("", "/").any { it.name == "tmp" })
    }

    @Test fun `the first part of a 5 MB log, and that it is cut`() {
        val line = "2026-03-02 INFO request served in 12 ms, größer\n"
        File(root, "big.log").writeText(line.repeat(5_000_000 / line.toByteArray().size + 1))
        val r = open("big.log") as FilesResult.Text
        assertTrue(r.cut)
        assertEquals(File(root, "big.log").length(), r.size)
        assertEquals(line.trim(), r.rows[0].text)
        assertTrue(r.rows.size in 4_000..6_000)
        assertFalse(r.rows.any { '\uFFFD' in it.text })
    }

    @Test fun `a file of just the limit is whole, one byte more is cut`() {
        write("just", "x".repeat(99).plus("\n").repeat(FilesProbe.MAX_TEXT / 100))
        assertFalse((open("just") as FilesResult.Text).cut)
        File(root, "just").appendText("y")
        assertTrue((open("just") as FilesResult.Text).cut)
    }

    @Test fun `binary, empty, gone and not a folder`() {
        File(root, "a.bin").writeBytes(ByteArray(4_000) { (it * 7).toByte() }); write("empty", ""); write("mark", "a\u0000=rc0")
        assertEquals(no(NoFile.Binary), open("a.bin"))
        assertEquals(no(NoFile.Binary), open("mark"))
        assertEquals(FilesResult.Text(emptyList(), 0), open("empty"))
        for (p in listOf("nope", "nope/x", "empty/x")) assertEquals(p, no(NoFile.Gone), open(p))
        assertEquals(no(NoFile.Gone), open("", File(box, "nope").path))
        assertEquals(no(NoFile.Gone), open("", ""))
        assertEquals(no(NoFile.Gone), open("", File(root, "empty").path))
    }

    @Test fun `no permission`() {
        write("locked/in", "1"); write("shut", "1"); write("unlisted/in", "1")
        fun mode(f: String, m: String) = Files.setPosixFilePermissions(File(root, f).toPath(), PosixFilePermissions.fromString(m))
        mode("locked", "---------"); mode("shut", "---------"); mode("unlisted", "--x------")
        try {
            assumeTrue("root may read everything", !File(root, "shut").canRead())
            for (p in listOf("locked", "locked/in", "shut", "unlisted")) assertEquals(p, no(NoFile.Denied), open(p))
            assertEquals(no(NoFile.Denied), open("", File(root, "locked").path))
            assertEquals(listOf("1"), lines("unlisted/in"))
            assertEquals(1L, entries().single { it.name == "shut" }.size)
        } finally {
            mode("locked", "rwx------"); mode("unlisted", "rwx------")
        }
    }

    @Test fun `a pipe or a device is listed and never opened`() {
        sh("mkfifo", "pipe"); link(File(root, "to-pipe"), "pipe"); write("z", "1")
        val t = System.nanoTime()
        assertEquals(listOf(FileEntry("pipe", FileKind.Special), FileEntry("to-pipe", FileKind.Link, target = "pipe"), FileEntry("z", FileKind.File, 1)), entries())
        assertEquals(no(NoFile.Special), open("pipe"))
        assertEquals(no(NoFile.Special), open("to-pipe"))
        assertEquals(no(NoFile.Special), open("null", "/dev"))
        assertTrue("nothing waited", System.nanoTime() - t < TimeUnit.SECONDS.toNanos(FilesProbe.SECONDS.toLong()))
    }

    /** A folder of programs with one of them replaced, and `timeout` left out when [timeout] is false. */
    private fun tools(name: String, timeout: Boolean, fake: Pair<String, String>): File {
        val bin = File(box, name).apply { mkdirs() }
        for (t in listOf("head", "stat", "readlink", "sleep", "wc", "true", "find", "tr") + listOfNotNull("timeout".takeIf { timeout })) {
            if (fake.first != t) listOf("/usr/bin/$t", "/bin/$t").map(::File).firstOrNull { it.canExecute() }?.let { link(File(bin, t), it.path) }
        }
        File(bin, fake.first).apply { writeText("#!/bin/sh\n${fake.second}\n"); setExecutable(true) }
        return bin
    }

    @Test fun `it ends by itself, with timeout and without it`() {
        write("a", "text"); sh("mkfifo", "pipe")
        for (timeout in listOf(true, false)) {
            // As if the file became a pipe after the check: the read waits for ever.
            val bin = tools("bin-$timeout", timeout, "head" to "echo \$\$ > '${box.path}/pid'; exec /usr/bin/head -c 5 '${root.path}/pipe'")
            for (s in shells) {
                val t = System.nanoTime()
                assertEquals(no(NoFile.Failed), FilesProbe.parse(exec(s, FilesProbe.command(root.path, "a", seconds = 1), bin.path)))
                assertTrue(System.nanoTime() - t < TimeUnit.SECONDS.toNanos(10))
                val pid = File(box, "pid").readText().trim().toLong()
                // A zombie has ended: in a container without an init nobody clears it away, and ProcessHandle calls it alive.
                fun zombie() = runCatching { File("/proc/$pid/stat").readText().substringAfterLast(") ").startsWith("Z") }.getOrDefault(false)
                fun alive() = ProcessHandle.of(pid).map { it.isAlive }.orElse(false) && !zombie()
                var waited = 0
                while (alive() && waited++ < 50) Thread.sleep(100)
                assertFalse("the read is gone: ${s.name}, timeout $timeout", alive())
            }
        }
    }

    @Test fun `without timeout, and with the stat of a Mac, the answers are the same`() {
        write("a b", "text"); write("c\nd", "xy"); write("dir/x", "1"); link(File(root, "l"), "a b")
        // BSD stat knows -f %z and no -c.
        val bin = tools("mac", timeout = false, "stat" to "[ \"\$1\" = -f ] && [ \"\$2\" = %z ] || { echo illegal >&2; exit 1; }; shift 2; exec /usr/bin/stat -c %s \"\$@\"")
        for (s in shells) for (p in listOf("", "a b", "dir", "l")) assertEquals(p, open(p), FilesProbe.parse(exec(s, FilesProbe.command(root.path, p), bin.path)))
    }

    @Test fun `a file whose size cannot be read leaves the other sizes right`() {
        write("a", "1"); write("b", "22"); write("c", "333")
        // As if b went after the names were read: stat has no line for it.
        val bin = tools("race", timeout = true, "stat" to "shift 2; for f do [ \"\$f\" = ./b ] || /usr/bin/stat -c %s \"\$f\"; done; [ \"\$f\" != ./b ]")
        for (s in shells) {
            val r = FilesProbe.parse(exec(s, FilesProbe.command(root.path, ""), bin.path)) as FilesResult.Folder
            assertEquals(listOf(1L, null, 3L), r.entries.map { it.size })
        }
    }

    @Test fun `an answer that broke off is no answer`() {
        for (s in listOf("", "dir", "dir\u0000", "dir\u0000fa\u0000", "dir\u0000fa\u0000=0", "file\u00005\u0000hello", "file\u00005\u0000hello\u0000=rc1", "file\u00005", "what\u0000"))
            assertEquals(s, no(NoFile.Failed), FilesProbe.parse(s.toByteArray()))
        assertEquals(FilesResult.Folder(emptyList()), FilesProbe.parse("dir\u0000=0\u0000".toByteArray()))
    }

    private fun text(s: String) = FilesProbe.text(s.toByteArray(), s.length.toLong()) as FilesResult.Text

    @Test fun `a long line goes on in rows without a number`() {
        val r = text("a\n" + "\uD83D\uDE80".repeat(1_200) + "\nb")
        assertEquals(listOf(1, 2, null, null, 3), r.rows.map { it.number })
        assertEquals("\uD83D\uDE80".repeat(1_200), r.rows.subList(1, 4).joinToString("") { it.text })
        assertEquals(1_001, text("x" + "\uD83D\uDE80".repeat(500)).rows.sumOf { it.text.length })
        assertTrue(text("x" + "\uD83D\uDE80".repeat(900)).rows.all { it.text.length <= FilesProbe.MAX_CHARS && !it.text.last().isHighSurrogate() })
    }

    @Test fun `what one cannot see is written out, and line ends of Windows are not`() {
        assertEquals(listOf("a\\u202Eb", "    c", "\\u001B[31mred"), text("a\u202Eb\n\tc\n\u001B[31mred\n").rows.map { it.text })
        assertEquals(listOf("a", "", "b"), text("a\r\n\r\nb").rows.map { it.text })
        assertEquals(listOf("a"), text("a\r\n").rows.map { it.text })
        assertEquals(listOf("a\\r", "b"), text("a\r\nb\n").rows.map { it.text })
    }

    @Test fun `very many lines are cut, and noise without a zero byte is not text`() {
        val r = text("\n".repeat(FilesProbe.MAX_LINES + 5))
        assertEquals(FilesProbe.MAX_LINES, r.rows.size)
        assertTrue(r.cut)
        assertFalse(text("\n".repeat(FilesProbe.MAX_LINES)).cut)
        assertEquals(no(NoFile.Binary), FilesProbe.text(ByteArray(3_000) { (1 + it * 31 % 255).toByte() }, 3_000))
        val old = "Stra\u00DFe nach K\u00F6ln, zehn Kilometer weit\n".toByteArray(Charsets.ISO_8859_1)
        assertEquals("Stra\uFFFDe nach K\uFFFDln, zehn Kilometer weit", (FilesProbe.text(old, old.size.toLong()) as FilesResult.Text).rows.single().text)
    }

    @Test fun `a cut inside a character leaves no broken one`() {
        for (pad in 0..4) for (c in listOf("é", "€", "\uD83D\uDE80")) {
            val bytes = ("x".repeat(pad) + c.repeat(FilesProbe.MAX_TEXT)).toByteArray().copyOf(FilesProbe.MAX_TEXT + 1)
            assertFalse("$pad $c", (FilesProbe.text(bytes, 9_000_000) as FilesResult.Text).rows.any { '\uFFFD' in it.text })
        }
    }

    @Test fun `reading leaves the folder as it was`() {
        write("a", "1"); write("d/b", "2"); link(File(root, "l"), "d/b")
        fun state() = tree().filter { it.startsWith(root.toPath()) }.map { it.toString() to Files.getLastModifiedTime(it, java.nio.file.LinkOption.NOFOLLOW_LINKS) }
        val before = state()
        for (p in listOf("", "a", "d", "d/b", "l", "nope")) open(p)
        assertEquals(before, state())
        assertNull(FilesProbe.known("a/b c"))
    }
}
