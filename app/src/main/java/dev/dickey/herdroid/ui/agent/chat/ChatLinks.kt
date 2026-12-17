package dev.dickey.herdroid.ui.agent.chat

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import com.mikepenz.markdown.annotator.DefaultAnnotatorSettings
import com.mikepenz.markdown.annotator.appendMarkdownLink
import com.mikepenz.markdown.annotator.appendMarkdownReference
import com.mikepenz.markdown.model.MarkdownAnnotator
import com.mikepenz.markdown.model.ReferenceLinkHandler
import com.mikepenz.markdown.model.markdownAnnotator
import com.mikepenz.markdown.utils.getUnescapedTextInNode
import dev.dickey.herdroid.ui.links.FoundLink
import dev.dickey.herdroid.ui.links.Links
import dev.dickey.herdroid.ui.links.WebAddress
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMTokenTypes

/**
 * The links of one message. The renderer's own links open any kind of address without a word, so every link is built here instead: one
 * that is not a web address is plain text, one whose words are not its address asks, and addresses of terminals work in text and in
 * inline code.
 */
internal fun chatLinks(source: String, links: Links, style: TextLinkStyles, code: SpanStyle, references: ReferenceLinkHandler): MarkdownAnnotator {
    val found = links.find(source)
    return markdownAnnotator { content, node ->
        when (node.type) {
            MarkdownElementTypes.INLINE_LINK, MarkdownElementTypes.SHORT_REFERENCE_LINK, MarkdownElementTypes.FULL_REFERENCE_LINK -> {
                // The renderer works out the words and the address; only what a tap does is ours.
                val plain = DefaultAnnotatorSettings(style, code, markdownAnnotator(), references.takeIf { node.type != MarkdownElementTypes.INLINE_LINK }, highlightSpanStyle = SpanStyle())
                val built = buildAnnotatedString { if (node.type == MarkdownElementTypes.INLINE_LINK) appendMarkdownLink(content, node, plain) else appendMarkdownReference(content, node, plain) }
                val url = built.getLinkAnnotations(0, built.length).firstNotNullOfOrNull { (it.item as? LinkAnnotation.Url)?.url }
                appendLink(built.text, url, links, style)
                true
            }
            MarkdownElementTypes.AUTOLINK -> { val t = node.getUnescapedTextInNode(content).removeSurrounding("<", ">"); appendLink(t, t, links, style); true }
            GFMTokenTypes.GFM_AUTOLINK -> { val t = node.getUnescapedTextInNode(content); appendLink(t, if (t.startsWith("www.", ignoreCase = true)) "https://$t" else t, links, style); true }
            MarkdownTokenTypes.EMAIL_AUTOLINK -> { append(node.getUnescapedTextInNode(content)); true }
            MarkdownTokenTypes.TEXT -> appendFound(content, node.startOffset, node.endOffset, node.getUnescapedTextInNode(content), source, found, links, style)
            MarkdownElementTypes.CODE_SPAN -> codeInside(node)?.let { (from, to) ->
                if (content != source || found.within(from, to).isEmpty()) false
                else { withStyle(code) { append(' '); appendFound(content, from, to, content.substring(from, to), source, found, links, style); append(' ') }; true }
            } ?: false
            else -> false
        }
    }
}

private fun AnnotatedString.Builder.appendLink(shown: String, url: String?, links: Links, style: TextLinkStyles) {
    val address = url?.let(WebAddress::parse)
    if (address == null) append(shown) else withLink(LinkAnnotation.Clickable("link", style) { links.open(address, shown) }) { append(shown) }
}

/** The links that are whole between [from] and [to]. They are in order: a long message has many pieces of text and many links. */
private fun List<FoundLink>.within(from: Int, to: Int): List<FoundLink> {
    val first = binarySearch { if (it.start < from) -1 else 1 }.inv()
    var last = first
    while (last < size && this[last].end <= to) last++
    return subList(first, last)
}

/** The text between the backticks. */
private fun codeInside(node: ASTNode): Pair<Int, Int>? = node.children.takeIf { it.size > 2 }?.let { it[1].startOffset to it[it.size - 2].endOffset }

/** Appends [text], the characters [from] until [to] of the message, with the links that are whole inside it. False when there is nothing to do. */
private fun AnnotatedString.Builder.appendFound(content: String, from: Int, to: Int, text: String, source: String, found: List<FoundLink>, links: Links, style: TextLinkStyles): Boolean {
    // Offsets only fit the text that was searched, and only where no escape was taken out of it.
    if (content != source || text.length != to - from) return false
    val inside = found.within(from, to)
    if (inside.isEmpty()) return false
    var at = from
    for (l in inside) {
        append(text.substring(at - from, l.start - from))
        withLink(LinkAnnotation.Clickable("link", style) { links.open(l) }) { append(text.substring(l.start - from, l.end - from)) }
        at = l.end
    }
    append(text.substring(at - from))
    return true
}
