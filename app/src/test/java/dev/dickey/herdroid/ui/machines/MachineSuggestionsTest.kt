package dev.dickey.herdroid.ui.machines

import dev.dickey.herdroid.backend.CoreMachine
import dev.dickey.herdroid.backend.core.CoreJson
import dev.dickey.herdroid.backend.core.MachineDto
import dev.dickey.herdroid.data.AuthMode
import dev.dickey.herdroid.data.Machine
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules for the "Seen by" suggestions, over the real outputs captured from a throwaway core host
 * (`machine.list` over the socket, `hc machine add` answers, herdr-core 0.1.23).
 */
class MachineSuggestionsTest {

    /** The `machine.list` result with no machines: the whole answer as the socket sent it. */
    private val emptyAnswer = """{"id":1,"jsonrpc":"2.0","result":{"machines":[]}}"""

    /** The two machines added on the host: one over ssh (a second session of the same box), one by command. */
    private val twoMachines = JsonArray(
        listOf(
            """{"host":"f8ee5434dea9","id":"2d7dfe0721b29f21fbcf837a9d9ad80b","keeps_running_after_logout":null,"logout_linger_user":null,"name":"localhost","session":"two","state":"connected","target":"tester@localhost","temporary":false,"version":"0.1.23","via":false}""",
            """{"host":"f8ee5434dea9","id":"7c1b2668b8fcf3ba410e390e37dcfd7d","keeps_running_after_logout":null,"logout_linger_user":null,"name":"via-one","session":"three","state":"connecting","target":"sh -c","temporary":false,"version":"0.1.23","via":true}""",
        ).map { CoreJson.parseToJsonElement(it).jsonObject },
    )

    private fun parse(answer: String): List<CoreMachine> {
        val result = CoreJson.parseToJsonElement(answer).jsonObject["result"]!!.jsonObject
        return CoreJson.decodeFromJsonElement(ListSerializer(MachineDto.serializer()), result["machines"]!!)
            .map { CoreMachine(it.name, it.target, it.via, it.temporary) }
    }

    private fun machine(name: String, host: String, port: Int = 22, user: String = "me") =
        Machine(id = name, name = name, host = host, port = port, username = user, auth = AuthMode.Key)

    @Test fun `the real empty answer parses to no machines`() {
        assertTrue(parse(emptyAnswer).isEmpty())
    }

    @Test fun `the real answer keeps names, targets, via and temporary`() {
        val m = parse(emptyAnswer.replace("[]", twoMachines.toString()))
        assertEquals(2, m.size)
        assertEquals(CoreMachine("localhost", "tester@localhost"), m[0])
        assertEquals(CoreMachine("via-one", "sh -c", via = true), m[1])
    }

    @Test fun `a machine reached by a command is not suggested (the phone signs in over ssh only)`() {
        // The real answer holds a command machine and one the core reaches as localhost: neither is any use to the phone.
        val seen = mapOf("gate" to parse(emptyAnswer.replace("[]", twoMachines.toString())))
        assertTrue(MachineSuggestions.of(seen, emptyList()).isEmpty())
        val ssh = mapOf("gate" to listOf(CoreMachine("box", "u@box"), CoreMachine("cmd", "sh -c", via = true)))
        assertEquals(listOf(MachineSuggestion("gate", "box", "u@box")), MachineSuggestions.of(ssh, emptyList()))
    }

    @Test fun `a machine Herdroid already has is skipped, matched by address`() {
        val seen = mapOf("gate" to listOf(
            CoreMachine("box", "tester@box.example"),
            CoreMachine("other", "dev@other.example:2222"),
        ))
        // Same host and port as a saved machine: skipped, whatever the user is called or the case.
        val saved = listOf(machine("Front", "Box.Example"), machine("Port", "other.example", 2222))
        assertTrue(MachineSuggestions.of(seen, saved).isEmpty())
        // A different port is a different machine; a trailing dot and another case still match.
        assertEquals(listOf("other"), MachineSuggestions.of(seen, listOf(machine("X", "Box.Example."))).map { it.name })
    }

    @Test fun `machines with no name or target are skipped`() {
        val seen = mapOf("gate" to listOf(CoreMachine("", "tester@x"), CoreMachine("nameless", ""), CoreMachine("ok", "u@h")))
        assertEquals(listOf("ok"), MachineSuggestions.of(seen, emptyList()).map { it.name })
    }

    @Test fun `fill splits the target into name, user and host, and keeps a typed port out of the host`() {
        val form = WizardForm(name = "old", user = "kept")
        val filled = MachineSuggestions.fill(MachineSuggestion("gate", "Workstation", "ops@work.example:2222"), form)
        assertEquals("Workstation", filled.name)
        assertEquals("ops", filled.user)
        assertEquals("work.example", filled.host)
        assertEquals("2222", filled.port)
        // Port 22 leaves the port field empty (the field's own placeholder says 22).
        assertEquals("", MachineSuggestions.fill(MachineSuggestion("gate", "W", "ops@work.example"), form).port)
        // A target with no user (an ssh config alias) keeps the user already in the form.
        val kept = MachineSuggestions.fill(MachineSuggestion("gate", "Vps", "vps"), form)
        assertEquals("kept", kept.user)
        assertEquals("vps", kept.host)
    }

    @Test fun `every source keeps its own order and label`() {
        val seen = LinkedHashMap<String, List<CoreMachine>>(mapOf(
            "one" to listOf(CoreMachine("a", "u@a")),
            "two" to listOf(CoreMachine("b", "u@b"), CoreMachine("c", "u@c")),
        ))
        val out = MachineSuggestions.of(seen, emptyList())
        assertEquals(listOf("one" to "a", "two" to "b", "two" to "c"), out.map { it.source to it.name })
        assertTrue(out.all { it.target.isNotBlank() })
    }

    @Test fun `a machine the core reaches as localhost, a temporary one, or one two cores know is suggested at most once`() {
        val seen = LinkedHashMap<String, List<CoreMachine>>(mapOf(
            "one" to listOf(CoreMachine("self", "me@localhost"), CoreMachine("loop", "me@127.0.0.1:2222"), CoreMachine("v6", "me@[::1]"),
                CoreMachine("sandbox", "me@sb.example", temporary = true), CoreMachine("box", "me@box.example")),
            "two" to listOf(CoreMachine("box again", "other@BOX.example")),
        ))
        assertEquals(listOf("one" to "box"), MachineSuggestions.of(seen, emptyList()).map { it.source to it.name })
    }
}
