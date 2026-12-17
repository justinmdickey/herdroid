package dev.dickey.herdroid.ui.agent.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownCodeBlock
import com.mikepenz.markdown.compose.elements.MarkdownCodeFence
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.ReferenceLinkHandlerImpl
import com.mikepenz.markdown.model.markdownPadding
import dev.dickey.herdroid.ui.links.LocalLinks
import dev.dickey.herdroid.ui.links.rememberLinked
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Hairline
import dev.dickey.herdroid.ui.theme.Inter
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Track

internal val ChatBody get() = TextStyle(fontFamily = Inter, color = TextPrimary, fontSize = 15.sp, lineHeight = 22.sp)
internal val ChatMono get() = TextStyle(fontFamily = FontFamily.Monospace, color = TextPrimary, fontSize = 12.5.sp, lineHeight = 18.sp)

/** The agent's words, rendered from markdown in the app's own colours and type. */
@Composable
fun ChatMarkdown(text: String, modifier: Modifier = Modifier) {
    val body = ChatBody
    val heading = body.copy(fontWeight = FontWeight.Bold)
    val inlineCode = body.copy(fontFamily = FontFamily.Monospace, fontSize = 13.5.sp, background = Track)
    val linkStyle = TextLinkStyles(SpanStyle(color = AccentText, textDecoration = TextDecoration.Underline))
    val links = LocalLinks.current
    val references = remember(text) { ReferenceLinkHandlerImpl() }
    val annotator = remember(text, links, references, AccentText, TextPrimary) { chatLinks(text, links, linkStyle, inlineCode.toSpanStyle(), references) }
    Markdown(
        content = text,
        colors = markdownColor(text = TextPrimary, codeBackground = Raised, inlineCodeBackground = Track, dividerColor = Hairline, tableBackground = Raised),
        typography = markdownTypography(
            h1 = heading.copy(fontSize = 21.sp, lineHeight = 28.sp), h2 = heading.copy(fontSize = 18.sp, lineHeight = 25.sp), h3 = heading.copy(fontSize = 16.sp, lineHeight = 23.sp),
            h4 = heading, h5 = heading, h6 = heading,
            text = body, paragraph = body, ordered = body, bullet = body, list = body,
            code = ChatMono, inlineCode = inlineCode,
            quote = body.copy(color = TextSecondary), table = body.copy(fontSize = 14.sp, lineHeight = 20.sp),
            textLink = linkStyle,
        ),
        annotator = annotator, referenceLinkHandler = references,
        padding = markdownPadding(block = 3.dp, codeBlock = PaddingValues(horizontal = 12.dp, vertical = 10.dp)),
        components = markdownComponents(
            codeFence = { m -> MarkdownCodeFence(m.content, m.node, m.typography.code) { code, lang, _ -> ChatCodeBlock(code, lang) } },
            codeBlock = { m -> MarkdownCodeBlock(m.content, m.node, m.typography.code) { code, lang, _ -> ChatCodeBlock(code, lang) } },
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

/** A fenced block: a small header (language, copy) over monospace that scrolls sideways instead of wrapping. */
@Composable
fun ChatCodeBlock(code: String, language: String?, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    Column(modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(12.dp)).background(Raised)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(language?.takeIf { it.isNotBlank() } ?: "code", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(
                "Copy", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable { copyText(ctx, code) }.padding(horizontal = 12.dp, vertical = 10.dp).semantics { role = Role.Button; contentDescription = "Copy code" },
            )
        }
        Text(rememberLinked(code.trimEnd()), style = ChatMono, modifier = Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 12.dp), softWrap = false)
    }
}

internal fun copyText(ctx: Context, text: String) {
    runCatching { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("code", text)) }
}
