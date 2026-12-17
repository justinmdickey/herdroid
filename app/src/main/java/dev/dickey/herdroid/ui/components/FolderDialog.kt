package dev.dickey.herdroid.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.TextPrimary

/** The working folder in full, as the server gave it, with the one action it needs: Copy. Opened from a session header's machine · folder line. */
@Composable
fun FolderDialog(path: String, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Raised, shape = RoundedCornerShape(12.dp),
        title = { Text("Working folder", fontSize = 18.sp, fontWeight = FontWeight.Bold) },
        text = { Text(path, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp) },
        confirmButton = { TextButton(onClick = { clipboard.setText(AnnotatedString(path)); onDismiss() }) { Text("Copy", color = AccentText) } },
    )
}
