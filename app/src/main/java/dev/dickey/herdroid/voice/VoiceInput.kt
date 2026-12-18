package dev.dickey.herdroid.voice

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.composed
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.OnAccent
import dev.dickey.herdroid.ui.theme.TextSecondary
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class MicPhase { Idle, Listening, Transcribing }

/** What the microphone button shows. [level] is 0..1 while [phase] is Listening. */
data class MicUi(val phase: MicPhase = MicPhase.Idle, val level: Float = 0f)

/**
 * The round microphone: tap to start, tap again to stop. While listening it is red and grows with the voice.
 * [hold] adds the reply box's press-and-slide-up-to-send gesture; with [hold] false a press does nothing but the tap.
 */
@Composable
fun MicButton(ui: MicUi, enabled: Boolean, onHoldStart: () -> Unit = {}, onHoldEnd: (send: Boolean) -> Unit = {}, target: androidx.compose.ui.unit.Dp = 44.dp, onTap: () -> Unit, hold: Boolean = true) {
    val desc = when (ui.phase) { MicPhase.Idle -> "Dictate"; MicPhase.Listening -> "Stop dictating"; MicPhase.Transcribing -> "Transcribing" }
    Box(
        Modifier.defaultMinSize(minWidth = target, minHeight = target).padding0().clip(CircleShape)
            .then(if (ui.phase == MicPhase.Listening) Modifier.background(Error.copy(alpha = 0.18f)) else Modifier)
            .then(
                if (!enabled || ui.phase == MicPhase.Transcribing) Modifier
                else if (hold) Modifier.holdToTalk(onTap, onHoldStart, onHoldEnd)
                else Modifier.clickable(onClick = onTap),
            )
            .semantics { contentDescription = desc; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        when (ui.phase) {
            MicPhase.Transcribing -> CircularProgressIndicator(Modifier.size(20.dp), color = TextSecondary, strokeWidth = 2.dp)
            MicPhase.Listening -> {
                // A ring that follows the loudness: the live level meter.
                Box(Modifier.size(40.dp).scale(0.6f + 0.4f * ui.level).clip(CircleShape).background(Error.copy(alpha = 0.35f)))
                Icon(HerdroidIcons.Mic, null, tint = Error, modifier = Modifier.size(22.dp))
            }
            MicPhase.Idle -> Icon(HerdroidIcons.Mic, null, tint = if (enabled) TextSecondary else dev.dickey.herdroid.ui.theme.TextMuted, modifier = Modifier.size(22.dp))
        }
    }
}

private fun Modifier.padding0() = this

/** How far up (dp) a held press must slide before letting go sends the dictation as well. */
internal const val SLIDE_TO_SEND_DP = 72

/** Tap = [onTap]. Press and hold = [onHoldStart], then [onHoldEnd] on release (`send` when it ended well above where it began). */
private fun Modifier.holdToTalk(onTap: () -> Unit, onHoldStart: () -> Unit, onHoldEnd: (Boolean) -> Unit): Modifier = composed {
    val tapNow by rememberUpdatedState(onTap); val startNow by rememberUpdatedState(onHoldStart); val endNow by rememberUpdatedState(onHoldEnd)
    val slidePx = with(LocalDensity.current) { SLIDE_TO_SEND_DP.dp.toPx() }
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation() }
            if (up != null) { tapNow(); return@awaitEachGesture }
            // Timed out: still down (up == null can also mean cancelled early, which waitForUpOrCancellation reports as null too).
            if (!currentEvent.changes.any { it.pressed }) return@awaitEachGesture
            startNow()
            var lastY = down.position.y
            while (true) {
                val ev = awaitPointerEvent()
                val ch = ev.changes.firstOrNull() ?: break
                lastY = ch.position.y
                ch.consume()
                if (!ch.pressed) break
            }
            endNow(down.position.y - lastY > slidePx)
        }
    }
}

/** Result of [rememberVoiceInput]: what to draw, and the tap handler. */
class VoiceInput(val ui: MicUi, val error: String?, val onTap: () -> Unit, val dismissError: () -> Unit, val onHoldStart: () -> Unit = {}, val onHoldEnd: (Boolean) -> Unit = {})

/**
 * Dictation into the composer. Tap starts, tap again stops. On device uses Android's recogniser; Custom records an m4a and posts it
 * to the configured service. The text goes to [onText] (the caller puts it in the field for editing; nothing is sent).
 */
@Composable
fun rememberVoiceInput(onSend: () -> Unit = {}, onText: (String) -> Unit): VoiceInput {
    val c = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var ui by remember { mutableStateOf(MicUi()) }
    var error by remember { mutableStateOf<String?>(null) }
    val level = remember { mutableFloatStateOf(0f) }
    val recorder = remember { Recorder(context) }
    var sendAfter by remember { mutableStateOf(false) }
    var meter by remember { mutableStateOf<Job?>(null) }
    val speech = remember { OnDeviceSpeech(context, { level.floatValue = it; ui = ui.copy(level = it) }, { t -> ui = MicUi(); onText(t); if (sendAfter) { sendAfter = false; onSend() } }, { m -> ui = MicUi(); error = m }) }
    var customActive by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { meter?.cancel(); recorder.cancel(); speech.cancel() } }

    fun begin() {
        scope.launch {
            error = null
            val cfg = c.voice.current()
            if (cfg.service == VoiceService.Custom) {
                if (!cfg.customReady) { error = "Set the speech address and model in Settings > Voice input."; return@launch }
                runCatching { recorder.start() }.onFailure { error = "Could not start the microphone."; return@launch }
                customActive = true; ui = MicUi(MicPhase.Listening)
                meter = launch { while (isActive) { ui = ui.copy(level = recorder.level()); delay(80) } }
            } else {
                if (!speech.available()) { error = "This phone has no speech recogniser. Set a custom service in Settings > Voice input."; return@launch }
                customActive = false; ui = MicUi(MicPhase.Listening); speech.start(cfg.language)
            }
        }
    }

    fun finish() {
        if (!customActive) { speech.stop(); ui = MicUi(MicPhase.Transcribing); return }
        meter?.cancel()
        val f = recorder.stop()
        customActive = false
        if (f == null) { ui = MicUi(); error = "Nothing was recorded."; return }
        ui = MicUi(MicPhase.Transcribing)
        scope.launch {
            try {
                val cfg = c.voice.current()
                val text = Transcriber(c.http).transcribe(cfg, c.voice.key(), f.readBytes())
                if (text.isBlank()) error = "Did not catch that." else { onText(text); if (sendAfter) onSend() }
            } catch (e: TranscribeFailure) {
                error = e.message
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Transcription failed."
            } finally { f.delete(); ui = MicUi(); sendAfter = false }
        }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) begin() else error = "Microphone permission is off. Allow it in the phone's app settings." }
    val tap = {
        when (ui.phase) {
            MicPhase.Listening -> finish()
            MicPhase.Transcribing -> Unit
            MicPhase.Idle ->
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) begin() else ask.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val holdStart = { if (ui.phase == MicPhase.Idle) { sendAfter = false; tap() } }
    val holdEnd = { send: Boolean -> if (ui.phase == MicPhase.Listening) { sendAfter = send; finish() } }
    return VoiceInput(ui, error, tap, { error = null }, holdStart, holdEnd)
}
