package dev.dickey.herdroid.ui.newsession

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.dickey.herdroid.backend.TemplateEdit
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.components.SolidButton
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Background
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.OnAccent
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary

/** What the template editor draws. Stateless: the text and the save state come from the caller. */
data class TemplateEditorUi(
    val name: String,
    val text: String,
    /** A read or a write is on its way: the buttons are off meanwhile. */
    val busy: Boolean = false,
    /** What went wrong, in the app's plain words. */
    val error: String? = null,
)

/** Why a new name was refused, in words a user can act on. */
fun TemplateEdit.NameProblem.words(): String = when (this) {
    TemplateEdit.NameProblem.Empty -> "Give it a name."
    TemplateEdit.NameProblem.Slash -> "No slash in a name."
    TemplateEdit.NameProblem.Taken -> "That name is taken."
}

/** What the new-name dialog draws. */
data class DuplicateTemplateUi(val name: String, val proposed: String, val error: String? = null)

/**
 * A template's whole file in a monospace editor, with Save and Cancel. Saving writes the file through the machine; the caller decides
 * whether the machine still holds what was opened (see [dev.dickey.herdroid.backend.TemplateEdit]).
 */
@Composable
fun TemplateEditorContent(ui: TemplateEditorUi, onText: (String) -> Unit, onSave: () -> Unit, onCancel: () -> Unit) {
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Background).systemBarsPadding().imePadding()) {
            ScreenHeader(ui.name, "Template", onBack = onCancel)
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp)).background(Surface).padding(14.dp),
            ) {
                if (ui.text.isEmpty()) Text("No text in this template yet", color = TextMuted, fontSize = 13.sp)
                BasicTextField(
                    value = ui.text, onValueChange = onText,
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, color = TextPrimary, fontSize = 13.sp, lineHeight = 20.sp),
                    cursorBrush = SolidColor(AccentText),
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                )
            }
            if (ui.error != null) Text(
                ui.error.orEmpty(), color = Error, fontSize = 13.sp, lineHeight = 18.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SolidButton("Cancel", Modifier.weight(1f), fill = dev.dickey.herdroid.ui.theme.Track, onFill = TextPrimary, enabled = !ui.busy, onClick = onCancel)
                SolidButton(if (ui.busy) "Saving…" else "Save", Modifier.weight(1f), fill = Accent, onFill = OnAccent, enabled = !ui.busy, onClick = onSave)
            }
        }
    }
}

/**
 * Asks for a new template's name. A name that is taken or holds a slash is refused, with a word saying so. Its own dialog, not a
 * Material one: the app's cards are rounded surfaces on a scrim, and the editor above is built the same way.
 */
@Composable
fun DuplicateTemplateContent(ui: DuplicateTemplateUi, onName: (String) -> Unit, onSubmit: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(
            Modifier.fillMaxSize().background(Background).systemBarsPadding().imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
        Column(Modifier.padding(horizontal = 24.dp).widthIn(max = 420.dp).clip(RoundedCornerShape(16.dp)).background(Raised).padding(20.dp)) {
            Text("Duplicate ${ui.name}", color = TextPrimary, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Surface).padding(horizontal = 14.dp, vertical = 12.dp)) {
                if (ui.proposed.isEmpty()) Text("Name", color = TextMuted, fontSize = 15.sp)
                BasicTextField(
                    value = ui.proposed, onValueChange = onName, singleLine = true,
                    textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp), cursorBrush = SolidColor(AccentText),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrect = false, keyboardType = KeyboardType.Text),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 24.dp),
                )
            }
            if (ui.error != null) Text(
                ui.error.orEmpty(), color = Error, fontSize = 13.sp, lineHeight = 18.sp,
                modifier = Modifier.padding(top = 8.dp).semantics { contentDescription = "Name problem" },
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Cancel", color = TextMuted, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onDismiss).padding(horizontal = 12.dp)
                        .semantics { role = Role.Button },
                )
                SolidButton("Duplicate", fill = Accent, onFill = OnAccent, onClick = onSubmit)
            }
        }
        }
    }
}

/**
 * One template's file, read from the machine and written back to it. Opening reads; Save writes only when the machine still holds
 * what was read (the content is compared, never a time), and [onSaved] then refreshes the template list. A call that closes this
 * sheet runs in the app's own scope, not the composition's.
 */
@Composable
fun TemplateEditor(
    machineId: String,
    name: String,
    backend: () -> dev.dickey.herdroid.backend.HerdrBackend?,
    scope: CoroutineScope,
    onClose: () -> Unit,
    onSaved: () -> Unit,
) {
    var text by remember { mutableStateOf<String?>(null) }
    var opened by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(machineId, name) {
        text = null; opened = null; error = null; busy = true
        val r = backend()?.templateText(name)
        opened = (r as? dev.dickey.herdroid.backend.TemplateRead.Text)?.text
        text = opened
        busy = false
        if (opened == null) error = when (r) {
            dev.dickey.herdroid.backend.TemplateRead.Gone -> "This template is gone on the machine."
            dev.dickey.herdroid.backend.TemplateRead.Denied -> "This file cannot be read."
            dev.dickey.herdroid.backend.TemplateRead.TooBig -> "This template is too long to edit here."
            else -> "Could not read the template."
        }
    }
    fun save() {
        val body = text ?: return
        val from = opened
        busy = true; error = null
        // The sheet closes on a save that worked, so this runs in the app scope (a closed sheet cancels its own).
        scope.launch {
            val b = backend()
            val now = b?.templateText(name)
            val refused = TemplateEdit.check(from.orEmpty(), (now as? dev.dickey.herdroid.backend.TemplateRead.Text)?.text, body)
            if (refused != null) {
                busy = false
                error = when (refused) {
                    TemplateEdit.Refused.Changed -> "It changed on the machine. Copy the text again first."
                    TemplateEdit.Refused.Gone -> "This template is gone on the machine."
                }
                return@launch
            }
            when (b?.writeTemplate(name, body)) {
                dev.dickey.herdroid.backend.TemplateSave.Saved -> { onSaved(); onClose() }
                dev.dickey.herdroid.backend.TemplateSave.NoFolder -> { busy = false; error = "The machine has no template folder." }
                dev.dickey.herdroid.backend.TemplateSave.Failed -> { busy = false; error = "Could not write the template." }
                null -> { busy = false; error = "Could not write the template." }
            }
        }
    }
    TemplateEditorContent(
        TemplateEditorUi(name, text.orEmpty(), busy, error),
        onText = { text = it; error = null }, onSave = { save() }, onCancel = onClose,
    )
}
