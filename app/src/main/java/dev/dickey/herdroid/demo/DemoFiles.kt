package dev.dickey.herdroid.demo

import dev.dickey.herdroid.backend.FileEntry
import dev.dickey.herdroid.backend.FileKind
import dev.dickey.herdroid.backend.FilesProbe
import dev.dickey.herdroid.backend.FilesResult
import dev.dickey.herdroid.backend.NoFile

/** Invented files in the demo's folders. They go through the real parser, so a preview is cut and checked as on a machine. */
object DemoFiles {
    private val logo = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D) + ByteArray(6_200) { (it * 31).toByte() }

    private val log: ByteArray by lazy {
        buildString {
            var i = 0
            while (length < 1_400_000) {
                append("2026-03-02T09:%02d:%02d.%03dZ ".format(i / 60 % 60, i % 60, i * 37 % 1000))
                append(if (i % 9 == 4) "WARN  slow query on invoices, 412 ms, 1 row\n" else "INFO  POST /invoices 201 ${12 + i % 30} ms\n")
                i++
            }
        }.toByteArray()
    }

    private val billing = mapOf(
        "README.md" to "# billing-api\n\nInvoices, taxes and payments.\n\n## Run it\n\n    ./gradlew run\n",
        "build.gradle.kts" to "plugins {\n    kotlin(\"jvm\")\n    application\n}\n\napplication { mainClass = \"billing.MainKt\" }\n",
        ".gitignore" to "build/\nlogs/\n",
        "src/billing/Cents.kt" to "package billing\n\n/** An amount in whole cents. */\n@JvmInline value class Cents(val value: Long) {\n    operator fun plus(other: Cents) = Cents(value + other.value)\n}\n",
        "src/billing/Tax.kt" to """
            package billing

            /** Tax by region. */
            class Tax(private val rates: Rates) {
                private val exempt = setOf("none")

                fun rateFor(region: String): Double =
                    rates[region] ?: rates.default

                /** Tax on an amount, rounded half up, so that the lines of an invoice add up to its total. */
                fun total(amount: Cents, region: String): Cents = Cents(roundTax(amount.value * rateFor(region)))

                fun isExempt(region: String) = region in exempt
            }

            fun roundTax(cents: Double): Long = Math.round(cents)
        """.trimIndent() + "\n",
        "test/billing/TaxTest.kt" to "package billing\n\nclass TaxTest {\n    @Test fun roundsHalfUp() = assertEquals(3, roundTax(2.5))\n}\n",
        "logs/.keep" to "",
    )

    private val app = mapOf(
        "CHANGELOG.md" to "# Changelog\n\n## 2.1\n\n- Sign in with a passkey\n- Faster start\n\n## 2.0\n",
        "package.json" to "{\n  \"name\": \"web-app\",\n  \"version\": \"2.1.0\",\n  \"private\": true\n}\n",
        "src/login/session.ts" to "export class Session {\n  constructor(private until: number) {}\n\n  get expired(): boolean {\n    return Date.now() >= this.until\n  }\n}\n",
        "test/login.test.ts" to "describe('login', () => {\n  it('ends the session on time', async () => {\n    clock.tick(1000)\n    await settled()\n    expect(session.expired).toBe(true)\n  })\n})\n",
    )

    private val trees: Map<String, Map<String, ByteArray>> by lazy {
        fun tree(texts: Map<String, String>, vararg more: Pair<String, ByteArray>) = texts.mapValues { it.value.toByteArray() } + more
        mapOf(
            "~/work/billing" to tree(billing, "logs/server.log" to log),
            "~/work/app" to tree(app, "assets/logo.png" to logo),
            "~/work/docs" to tree(mapOf("docs/install.md" to "# Install\n\n## Before you start\n\nYou need:\n\n- Node 22 or newer\n- 2 GB of free disk space\n\n## Install\n")),
            "~/infra" to tree(mapOf("main.tf" to "resource \"storage_bucket\" \"backups\" {\n  region = var.region\n}\n", "variables.tf" to "variable \"region\" {\n  type = string\n}\n")),
        )
    }

    /** Links by folder: path to target. The second one leaves its folder. */
    private val links = mapOf("~/work/billing" to mapOf("latest.log" to "logs/server.log", "shared" to "../shared"))

    fun open(dir: String, path: String): FilesResult {
        FilesProbe.known(path)?.let { return it }
        val root = dir.trimEnd('/')
        val tree = trees[root].orEmpty()
        val ways = links[root].orEmpty()
        val at = ways[path] ?: path
        if (at.startsWith("../")) return FilesResult.Nothing(NoFile.Outside)
        tree[at]?.let { return FilesProbe.text(it.copyOf(minOf(it.size, FilesProbe.MAX_TEXT + 1)), it.size.toLong()) }
        val top = if (at.isEmpty()) "" else "$at/"
        val here = tree.keys.filter { it.startsWith(top) }
        if (here.isEmpty() && at.isNotEmpty()) return FilesResult.Nothing(NoFile.Gone)
        val entries = here.map { it.removePrefix(top) }.map { p ->
            if ('/' in p) FileEntry(p.substringBefore('/'), FileKind.Folder) else FileEntry(p, FileKind.File, size = tree.getValue(top + p).size.toLong())
        } + if (at.isEmpty()) ways.map { FileEntry(it.key, FileKind.Link, target = it.value) } else emptyList()
        return FilesResult.Folder(FilesProbe.sorted(entries.distinct()))
    }
}
