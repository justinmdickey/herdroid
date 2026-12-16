package dev.dickey.herdroid.backend

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VitalsTest {
    private val linux = listOf(
        "cpu  1000 0 500 8000 500 0 0 0 0 0",
        "cpu  1100 0 550 8300 550 0 0 0 0 0",
        "MemTotal:       16000000 kB",
        "MemAvailable:    4000000 kB",
        "/dev/sda1       100000000 63000000 37000000      63% /",
        "0.42 0.30 0.20 1/300 12345",
    )

    @Test fun `parses a Linux read`() {
        // delta total = 100+50+300+50 = 500, delta idle = 300+50 = 350 -> 30% busy
        assertEquals(Vitals(cpu = 30, mem = 75, disk = 63, load = 0.42), VitalsProbe.parse(linux))
    }

    @Test fun `a machine without proc prints nothing and gives no vitals`() {
        assertNull(VitalsProbe.parse(emptyList()))
        assertNull(VitalsProbe.parse(listOf("sh: 1: cannot open /proc/stat")))
    }

    @Test fun `a partial read keeps what it has`() {
        assertEquals(Vitals(disk = 40), VitalsProbe.parse(listOf("overlay 1000 400 600 40% /")))
    }

    @Test fun `hot is above 85 percent only`() {
        val v = Vitals()
        assertTrue(v.hot(86)); assertEquals(false, v.hot(85)); assertEquals(false, v.hot(null))
    }

    @Test fun `the command is one sh -c word, reads only proc and df, and does nothing off Linux`() {
        val c = VitalsProbe.command()
        assertTrue(c.startsWith("sh -c '"))
        assertTrue(c.contains("exit 0"))
        assertEquals(false, c.contains("rm ") || c.contains("> /"))
    }

    @Test fun `the cache asks a machine at most once per minimum age and drops a machine that answers nothing`() = runTest {
        var now = 0L
        var calls = 0
        var answer: Vitals? = Vitals(cpu = 5)
        val b = object : HerdrBackend by dev.dickey.herdroid.demo.DemoBackend("x") { override suspend fun vitals(): Vitals? { calls++; return answer } }
        val cache = VitalsCache({ b }, { now }, minAgeMs = 25_000)
        cache.refresh("m"); cache.refresh("m")
        assertEquals(1, calls)
        assertEquals(Vitals(cpu = 5), cache.values.value["m"])
        now = 10_000; cache.refresh("m", maxAgeMs = 2_000)   // pull to refresh asks sooner
        assertEquals(2, calls)
        now = 100_000; answer = null; cache.refresh("m")
        assertNull(cache.values.value["m"])
    }
}
