package dev.dickey.herdroid.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.ui.components.HideKeyboardOnLeave
import dev.dickey.herdroid.ui.components.IconAction
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import java.util.Locale

/** A search that is open. [at] of [of] counts from the oldest match; [of] is null while the words are not searched for yet. */
data class SearchUi(val words: String = "", val at: Int = 0, val of: Int? = null, /** What was searched, when that is not everything. */ val note: String? = null) {
    val count: String get() = when {
        words.isBlank() || of == null -> ""
        of == 0 -> "No match"
        else -> "$at of $of"
    }

    companion object {
        fun of(words: String, hits: Hits, note: String?) = SearchUi(words, hits.current + 1, hits.list.size.takeIf { hits.words == words }, note)
        fun lastLines(n: Int) = "Last %,d lines".format(Locale.US, n)
        const val SCREEN_ONLY = "This screen only"
    }
}

class SearchCallbacks(val onWords: (String) -> Unit = {}, val onPrevious: () -> Unit = {}, val onNext: () -> Unit = {}, val onClose: () -> Unit = {})

/** Stands in the place of the screen's header while a search is open. Up is the older match: the search starts at the newest. */
@Composable
fun SearchBar(ui: SearchUi, cb: SearchCallbacks) {
    BackHandler(onBack = cb.onClose)
    HideKeyboardOnLeave()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // The words of the last search are selected: typing replaces them.
    var field by remember { mutableStateOf(TextFieldValue(ui.words, TextRange(0, ui.words.length))) }
    LaunchedEffect(Unit) {
        runCatching { focus.requestFocus() }
        // A terminal that was being typed in closes its keyboard at this moment.
        withFrameNanos { }; withFrameNanos { }
        keyboard?.show()
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(HerdroidIcons.Back, "Close search", onClick = cb.onClose)
        Column(Modifier.weight(1f)) {
            Box {
                if (field.text.isEmpty()) Text("Search", color = TextMuted, fontSize = 16.sp, lineHeight = 24.sp)
                BasicTextField(
                    value = field, onValueChange = { val typed = it.text != field.text; field = it; if (typed) cb.onWords(it.text) }, singleLine = true,
                    textStyle = TextStyle(color = TextPrimary, fontSize = 16.sp, lineHeight = 24.sp), cursorBrush = SolidColor(AccentText),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Search" },
                )
            }
            ui.note?.let { Text(it, color = TextSecondary, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1) }
        }
        Text(ui.count, color = TextSecondary, fontSize = 13.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite })
        val some = (ui.of ?: 0) > 0
        IconAction(HerdroidIcons.ChevronUp, "Previous match", enabled = some, onClick = cb.onPrevious)
        IconAction(HerdroidIcons.ChevronDown, "Next match", enabled = some, onClick = cb.onNext)
    }
}
