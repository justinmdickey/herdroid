package dev.dickey.herdroid.ui.approval

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.approval.Approval
import dev.dickey.herdroid.backend.approval.Choice
import dev.dickey.herdroid.backend.approval.LineKind
import dev.dickey.herdroid.backend.approval.PreviewLine
import dev.dickey.herdroid.ui.theme.Scrim
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Warning

/** Everything a prompt asks for, full height: the whole command or change, the full reason, and the answers under it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApprovalSheet(a: Approval, enabled: Boolean, onApprove: () -> Unit, onDeny: () -> Unit, onChoose: (Choice) -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Surface, scrimColor = Scrim) {
        ApprovalDetails(a, enabled, onApprove, onDeny, onChoose, Modifier.fillMaxHeight(0.96f).navigationBarsPadding())
    }
}

/** The sheet's contents. Nothing is cut here; the marked lines are the one the reason names and the risky ones. */
@Composable
fun ApprovalDetails(a: Approval, enabled: Boolean, onApprove: () -> Unit, onDeny: () -> Unit, onChoose: (Choice) -> Unit, modifier: Modifier = Modifier) {
    val kinds = remember(a) { HashMap<Int, LineKind>().apply { a.steps.forEach { s -> if (s.kind != LineKind.Note) s.lines.forEach { put(it, s.kind) } } } }
    val full = remember(a.full) { if (a.full.isBlank()) emptyList() else a.full.lines() }
    val screen = remember(a.screen, a.certain) { if (a.certain && full.isNotEmpty()) emptyList() else a.screen.lines().takeIf { a.screen.isNotBlank() }.orEmpty() }
    Column(modifier.fillMaxWidth().background(Surface)) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            item { Text(a.title, color = TextPrimary, fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold) }
            if (!a.certain) item { Text(NOT_SURE, color = Warning, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 8.dp)) }
            if (a.about.isNotEmpty()) item { Column(Modifier.padding(top = 8.dp)) { AgentSays(a.about) } }
            if (a.said.isNotEmpty()) item { Column(Modifier.padding(top = 8.dp)) { ProgramSays(a.said) } }
            if (a.reason.isNotEmpty()) item { Column(Modifier.padding(top = 8.dp)) { ReasonLine(a.reasonFull.ifEmpty { a.reason }) } }
            if (a.place.isNotEmpty()) item { Text(a.place, color = TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 12.dp)) }
            if (screen.isNotEmpty()) {
                item { Text("On its screen", color = TextMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)) }
                itemsIndexed(screen) { _, l -> CodeLine(PreviewLine(l.ifEmpty { " " })) }
            }
            item { Spacer(Modifier.height(12.dp)) }
            itemsIndexed(full) { i, l -> CodeLine(PreviewLine(l.ifEmpty { " " }, kinds[i] ?: LineKind.Plain, mark = i in a.marked)) }
            if (a.choices.isNotEmpty()) item { Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { a.choices.forEach { if (a.pair && it.lasting) LastingButton(it, enabled) { onChoose(it) } else ChoiceButton(it, enabled) { onChoose(it) } } } }
        }
        if (a.pair) AnswerPair(enabled, onApprove, onDeny, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), sure = a.certain)
    }
}
