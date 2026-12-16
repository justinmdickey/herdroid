package dev.dickey.herdroid.ui.agent

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.components.SolidButton
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.Background
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.OnAccent
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.Warning

/** Puts [pasted] into [value] over its selection and leaves the cursor after it. */
fun insertAtCursor(value: TextFieldValue, pasted: String): TextFieldValue {
    if (pasted.isEmpty()) return value
    val sel = value.selection
    val text = value.text.replaceRange(sel.min, sel.max, pasted)
    return TextFieldValue(text, TextRange(sel.min + pasted.length))
}

/** The text on the clipboard, or null when it is empty or holds no text. */
fun clipboardText(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val item = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0) ?: return null
    return item.coerceToText(context)?.toString()?.takeIf { it.isNotEmpty() }
}

/**
 * A full-height editor for a long reply, shared by the agent screen and the live terminal. Stateless: the draft and the send
 * state come from a [ReplyState]. Send goes through the same guard as the reply box; the sheet closes when a send worked.
 */
@Composable
fun ComposeSheet(title: String, reply: ReplyState, connected: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    ComposeSheetContent(
        title, reply.draft, connected, reply.sending, reply.notice, reply.needsForce,
        onDraft = reply::onDraft, onPaste = { clipboardText(context) }, onSend = { reply.send(false) }, onSendAnyway = { reply.send(true) },
        onDismissNotice = reply::dismissNotice, onClose = onClose,
    )
    // A send that went through ends the compose: the draft is empty and the answer is on the terminal.
    val sent = reply.sentCount
    val first = remember { sent }
    LaunchedEffect(sent) { if (sent != first) onClose() }
}

@Composable
fun ComposeSheetContent(
    title: String, draft: String, connected: Boolean, sending: Boolean, notice: String?, needsForce: Boolean,
    onDraft: (String) -> Unit, onPaste: () -> String?, onSend: () -> Unit, onSendAnyway: () -> Unit, onDismissNotice: () -> Unit, onClose: () -> Unit,
) {
    var field by remember { mutableStateOf(TextFieldValue(draft, TextRange(draft.length))) }
    // The draft can change from outside (the saved one arriving, a send emptying it): follow it, keep our cursor otherwise.
    if (field.text != draft) field = TextFieldValue(draft, TextRange(draft.length))
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Background).systemBarsPadding().imePadding()) {
            ScreenHeader(title, onBack = onClose) {
                Text(
                    "Paste", color = AccentText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { onPaste()?.let { p -> field = insertAtCursor(field, p); onDraft(field.text) } }
                        .defaultMinSize(minHeight = 48.dp).padding(horizontal = 16.dp).padding(top = 14.dp),
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(Surface).padding(14.dp)) {
                if (field.text.isEmpty()) Text("Reply", color = TextMuted, fontSize = 15.sp)
                BasicTextField(
                    value = field, onValueChange = { field = it; if (it.text != draft) onDraft(it.text) },
                    textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp, lineHeight = 22.sp), cursorBrush = SolidColor(AccentText),
                    modifier = Modifier.fillMaxSize().focusRequester(focus),
                )
            }
            if (notice != null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(notice, color = if (needsForce) Warning else Error, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
                if (needsForce) Text("Send anyway", color = AccentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onSendAnyway).padding(8.dp))
                Text("Dismiss", color = TextMuted, fontSize = 13.sp, modifier = Modifier.clickable(onClick = onDismissNotice).padding(8.dp))
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val can = connected && draft.isNotBlank() && !sending
                SolidButton(if (sending) "Sending…" else "Send", Modifier.weight(1f), fill = Accent, onFill = OnAccent, enabled = can, onClick = onSend)
            }
        }
    }
}
