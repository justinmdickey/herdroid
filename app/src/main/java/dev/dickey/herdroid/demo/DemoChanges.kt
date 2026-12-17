package dev.dickey.herdroid.demo

import dev.dickey.herdroid.backend.ChangedFile
import dev.dickey.herdroid.backend.ChangesResult
import dev.dickey.herdroid.backend.DiffKind
import dev.dickey.herdroid.backend.DiffProbe
import dev.dickey.herdroid.backend.DiffResult
import dev.dickey.herdroid.backend.FileMark
import dev.dickey.herdroid.backend.GitInfo
import dev.dickey.herdroid.backend.LastCommit
import dev.dickey.herdroid.backend.NoChanges

/** Invented changes in the demo's folders. The numbers are counted from the diffs, so the lists and the diffs agree. */
object DemoChanges {
    private class Repo(val branch: String, val files: List<Pair<ChangedFile, DiffResult>>)

    private fun file(path: String, mark: FileMark, patch: String, from: String? = null): Pair<ChangedFile, DiffResult> {
        val d = DiffProbe.patch(patch.trimIndent() + "\n")
        val lines = (d as? DiffResult.Lines)?.lines
        return ChangedFile(path, mark, from, lines?.count { it.kind == DiffKind.Added }, lines?.count { it.kind == DiffKind.Removed }, untracked = mark == FileMark.New) to d
    }

    private val repos: Map<String, Repo> by lazy {
        mapOf(
            "~/work/billing" to Repo("main", listOf(
                file("src/billing/Cents.kt", FileMark.New, """
                    @@ -0,0 +1,6 @@
                    +package billing
                    +
                    +/** An amount in whole cents. */
                    +@JvmInline value class Cents(val value: Long) {
                    +    operator fun plus(other: Cents) = Cents(value + other.value)
                    +}
                """),
                file("src/billing/LegacyTax.kt", FileMark.Deleted, """
                    @@ -1,5 +0,0 @@
                    -package billing
                    -
                    -object LegacyTax {
                    -    fun round(cents: Double) = cents.toInt()
                    -}
                """),
                file("src/billing/Tax.kt", FileMark.Changed, """
                    @@ -12,7 +12,8 @@ class Tax(private val rates: Rates)
                         fun rateFor(region: String): Double =
                             rates[region] ?: rates.default
                     
                    -    fun total(cents: Long, region: String): Long = roundTax(cents * rateFor(region))
                    +    /** Tax on an amount, rounded half up, so that the lines of an invoice add up to its total. */
                    +    fun total(amount: Cents, region: String): Cents = Cents(roundTax(amount.value * rateFor(region)))
                     
                         fun isExempt(region: String) = region in exempt
                     }
                    @@ -41 +42 @@ class Tax(private val rates: Rates)
                    -fun roundTax(cents: Double): Long = cents.toLong()
                    +fun roundTax(cents: Double): Long = Math.round(cents)
                """),
            )),
            "~/work/app" to Repo("release-2.1", listOf(
                file("CHANGELOG.md", FileMark.Changed, """
                    @@ -1,4 +1,9 @@
                     # Changelog
                     
                    +## 2.1
                    +
                    +- Sign in with a passkey
                    +- Faster start
                    +
                     ## 2.0
                     
                """),
                file("assets/logo.png", FileMark.Changed, "Binary files a/assets/logo.png and b/assets/logo.png differ"),
                file("package.json", FileMark.Changed, """
                    @@ -1,5 +1,5 @@
                     {
                       "name": "web-app",
                    -  "version": "2.0.3",
                    +  "version": "2.1.0",
                       "private": true,
                       "scripts": {
                """),
                file("src/login/session.ts", FileMark.Renamed, """
                    @@ -8,3 +8,3 @@ export class Session
                       get expired(): boolean {
                    -    return Date.now() > this.until
                    +    return Date.now() >= this.until
                       }
                """, from = "src/login/token.ts"),
                file("test/login.test.ts", FileMark.Changed, """
                    @@ -21,5 +21,6 @@ describe('login', () => {
                       it('ends the session on time', async () => {
                    -    await sleep(1000)
                    +    clock.tick(1000)
                    +    await settled()
                         expect(session.expired).toBe(true)
                       })
                     })
                """),
            )),
            "~/work/docs" to Repo("install-guide", listOf(
                file("docs/install.md", FileMark.Changed, """
                    @@ -3,5 +3,8 @@
                     ## Before you start
                     
                    -You need a recent version of everything.
                    +You need:
                    +
                    +- Node 22 or newer
                    +- 2 GB of free disk space
                     
                     ## Install
                """),
            )),
            "~/infra" to Repo("main", emptyList()),
        )
    }

    private fun repo(dir: String) = repos[dir.trimEnd('/')]

    fun info(dir: String): GitInfo? = repo(dir)?.let { r -> GitInfo(r.branch, r.files.size, r.files.sumOf { it.first.added ?: 0 }, r.files.sumOf { it.first.removed ?: 0 }) }
    fun list(dir: String): ChangesResult = repo(dir)?.let { r -> ChangesResult.Files(r.branch, r.files.map { it.first }, commit = LastCommit("4e1f0c2", System.currentTimeMillis() - 2 * 3_600_000L - 60_000)) } ?: ChangesResult.Nothing(NoChanges.NotARepo)
    fun diff(dir: String, file: ChangedFile): DiffResult = repo(dir)?.files?.firstOrNull { it.first.path == file.path }?.second ?: DiffResult.Gone
}
