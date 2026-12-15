package dev.dickey.herdroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Source-level guards for a public repo. Tests run with `app/` as the working directory, so paths are tried as given, then with `../`. */
class RepoHygieneTest {
    private fun file(path: String) = File(path).takeIf { it.exists() } ?: File("../$path")

    private val scanned get() = listOf("app/src", ".github", "README.md", "CHANGELOG.md", "AGENTS.md", "scripts", "ci", "build.gradle.kts", "settings.gradle.kts", "gradle.properties", "app/build.gradle.kts", "app/proguard-rules.pro").map(::file).filter { it.exists() }.flatMap { root ->
        root.walkTopDown().filter { it.isFile && it.name != "RepoHygieneTest.kt" && it.extension in setOf("kt", "xml", "json", "txt", "md", "kts", "yml", "pro", "sh", "properties", "toml") }.toList()
    }

    @Test fun `no private addresses or key material are committed`() {
        val ip = Regex("""\b(192\.168\.\d+\.\d+|10\.(?!0\.2\.2\b)\d+\.\d+\.\d+|172\.(1[6-9]|2\d|3[01])\.\d+\.\d+|100\.(6[4-9]|[7-9]\d|1[01]\d|12[0-7])\.\d+\.\d+)\b""")
        val offenders = scanned.filter { f -> f.readText().let { ip.containsMatchIn(it) || it.contains("BEGIN PRIVATE KEY") || it.contains("BEGIN OPENSSH PRIVATE KEY") || it.contains(".ts.net") } }
        assertTrue("private addresses, tailnet names or keys in: $offenders", offenders.isEmpty())
    }

    @Test fun `the agents notes and scripts name no person or home network`() {
        val offenders = listOf("AGENTS.md", "scripts", "ci").map(::file).filter { it.exists() }.flatMap { it.walkTopDown().filter { f -> f.isFile }.toList() }
            .filter { f -> f.readText().let { Regex("""Justin|erisdor|nimbus""").containsMatchIn(it) } }
        assertTrue("personal names or hostnames in: $offenders", offenders.isEmpty())
    }

    @Test fun `no machine names of the maintainer's setup appear anywhere`() {
        val names = Regex("""ghost|tail4fe|jarvis|nimbus|erisdor""", RegexOption.IGNORE_CASE)
        val offenders = scanned.filter { names.containsMatchIn(it.readText()) }
        assertTrue("home machine names in: $offenders", offenders.isEmpty())
    }

    @Test fun `manifest turns off backup and device-transfer extraction`() {
        val m = file("app/src/main/AndroidManifest.xml").readText()
        assertTrue(m.contains("""android:allowBackup="false""""))
        assertTrue(m.contains("""android:dataExtractionRules="@xml/data_extraction_rules""""))
    }

    @Test fun `cleartext is off`() {
        assertTrue(file("app/src/main/res/xml/network_security_config.xml").readText().contains("""cleartextTrafficPermitted="false""""))
        assertFalse(file("app/src/main/AndroidManifest.xml").readText().contains("usesCleartextTraffic=\"true\""))
    }

    @Test fun `release workflow takes signing secrets only in the check and build steps and names the herdroid assets`() {
        val yml = file(".github/workflows/release.yml").readText()
        assertFalse("job-level env hands the keystore password to every step", yml.substringBefore("    steps:").contains("secrets.ANDROID_"))
        assertEquals(2, Regex("""secrets\.ANDROID_KEYSTORE_PASSWORD""").findAll(yml).count())
        assertTrue(yml.contains("dist/herdroid-") && !yml.contains("stereo", ignoreCase = true))
    }

    @Test fun `ci builds the minified release variant`() {
        assertTrue(file(".github/workflows/ci.yml").readText().contains("assembleRelease"))
    }

    @Test fun `the app id is herdroid`() {
        assertTrue(file("app/build.gradle.kts").readText().contains("dev.dickey.herdroid"))
    }

    @Test fun `notification components are private and no public link scheme exists`() {
        val m = file("app/src/main/AndroidManifest.xml").readText()
        assertTrue(!m.contains("android:scheme"))
        for (c in listOf(".notify.AlertReceiver", ".notify.WatchService")) {
            val tag = m.substring(m.indexOf("android:name=\"$c\""))
            assertTrue("$c must not be exported", tag.substringBefore("/>").contains("""android:exported="false""""))
        }
    }
}
