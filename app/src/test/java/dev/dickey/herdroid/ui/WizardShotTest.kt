package dev.dickey.herdroid.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import dev.dickey.herdroid.ui.machines.ConnectBar
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.conn.ServerScan
import dev.dickey.herdroid.data.AuthMode
import dev.dickey.herdroid.ssh.Reach
import dev.dickey.herdroid.ui.Shots.shot
import dev.dickey.herdroid.ui.machines.ConnectStep
import dev.dickey.herdroid.ui.machines.MachineSuggestion
import dev.dickey.herdroid.ui.machines.MachineSuggestions
import dev.dickey.herdroid.ui.machines.ScanState
import dev.dickey.herdroid.ui.machines.ServersStep
import dev.dickey.herdroid.ui.machines.StepBar
import dev.dickey.herdroid.ui.machines.TrustState
import dev.dickey.herdroid.ui.machines.TrustStep
import dev.dickey.herdroid.ui.machines.WizardForm
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class WizardShotTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    private val pub = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIExampleExampleExampleExampleExample herdroid"
    private val form = WizardForm(name = "Workstation", host = "203.0.113.7", user = "me")

    @Test fun connect() = with(rule) {
        shot("wizard-1-connect") {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    StepBar(0)
                    ConnectStep(form, {}, false, {}, pub, Reach.Reachable, null, false, {}, false)
                }
                ConnectBar(null, canCopy = true, canContinue = true, onCopy = {}, onContinue = {})
            }
        }
    }

    private val seen = listOf(
        MachineSuggestion("gate", "Workstation", "ops@work.example"),
        MachineSuggestion("gate", "Edge box", "dev@edge.example:2222"),
    )

    @Test fun connectWithSeenMachines() = with(rule) {
        shot("wizard-1-seen") {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    StepBar(0)
                    ConnectStep(form, {}, false, {}, pub, Reach.Reachable, null, false, {}, false, seen, {})
                }
                ConnectBar(null, canCopy = true, canContinue = true, onCopy = {}, onContinue = {})
            }
        }
    }

    @Test fun tappingASeenMachinePicksItsFillIn() = with(rule) {
        var picked: MachineSuggestion? = null
        setContent {
            ConnectStep(form, {}, false, {}, pub, Reach.Reachable, null, false, {}, false, seen) { picked = it }
        }
        onNodeWithText("Edge box").performClick()
        val s = requireNotNull(picked)
        assertEquals("gate", s.source)
        assertEquals("dev@edge.example:2222", s.target)
        val filled = MachineSuggestions.fill(s, form)
        assertEquals("Edge box", filled.name)
        assertEquals("dev", filled.user)
        assertEquals("edge.example", filled.host)
        assertEquals("2222", filled.port)
    }

    @Test fun connectMoreOptionsPassword() = with(rule) {
        shot("wizard-1-more") {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    StepBar(0)
                    ConnectStep(form.copy(port = "2222", jump = "ops@gate.example", auth = AuthMode.Password), {}, true, {}, pub, Reach.Unreachable("No answer"), null, false, {}, false)
                }
                ConnectBar(null, canCopy = false, canContinue = true, onCopy = {}, onContinue = {})
            }
        }
    }

    @Test fun trust() = with(rule) {
        shot("wizard-2-trust") {
            Column { StepBar(1); TrustStep(TrustState.Ask("Workstation", "SHA256:Xx0aEXAMPLEfingerprintEXAMPLEfingerprintEXAM", false), {}, {}, {}, {}) }
        }
    }

    @Test fun servers() = with(rule) {
        shot("wizard-3-servers") {
            Column { StepBar(2); ServersStep(ScanState.Done(ServerScan("0.1.23", "0.9.5")), BackendKind.Auto, {}, false, {}, {}, {}, {}, true) }
        }
    }

    @Test fun serversRefused() = with(rule) {
        shot("wizard-3-refused") {
            Column { StepBar(2); ServersStep(ScanState.Failed("Sign-in refused", true), BackendKind.Auto, {}, false, {}, {}, {}, {}, true) }
        }
    }
}
