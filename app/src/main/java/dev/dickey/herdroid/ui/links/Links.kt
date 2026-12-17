package dev.dickey.herdroid.ui.links

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.ui.agent.toastOnMain
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary

/** What a tap on a link does. [onWeb] gets the address and whether to ask first. */
@Stable
class Links(val addresses: AgentAddresses = AgentAddresses.NONE, private val onWeb: (WebAddress, ask: Boolean) -> Unit = { _, _ -> }, private val onAgent: (AgentRef) -> Unit = {}) {
    fun find(text: String): List<FoundLink> = LinkFinder.find(text, addresses)

    fun open(link: FoundLink) = when (link) {
        is FoundLink.Web -> onWeb(link.address, link.address.ask || link.unsure)
        is FoundLink.Terminal -> onAgent(link.ref)
    }

    /** A link that carries its own address (Markdown, OSC 8): [shown] is what the screen says, [unsure] when a part of that cannot be seen. */
    fun open(address: WebAddress, shown: String, unsure: Boolean = false) = onWeb(address, address.ask || unsure || !address.shownAs(shown))
}

/** The links of the page that is drawn. Without a [LinkHost] around it nothing opens. */
val LocalLinks = staticCompositionLocalOf { Links() }

/** Makes the links in [content], the output of agent [self], work: web addresses open in the browser, terminal addresses call [onAgent]. */
@Composable
fun LinkHost(self: AgentRef, rows: List<AgentRow>, onAgent: (AgentRef) -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val addresses = remember(rows, self) { AgentAddresses.of(rows, self) }
    val toAgent by rememberUpdatedState(onAgent)
    var asking by remember(self) { mutableStateOf<WebAddress?>(null) }
    // Keyed by value: the rows change every few seconds, the addresses rarely.
    val links = remember(addresses, context) { Links(addresses, { a, ask -> if (ask) asking = a else openInBrowser(context, a) }, { toAgent(it) }) }
    CompositionLocalProvider(LocalLinks provides links, content = content)
    asking?.let { a -> OpenLinkDialog(a, onOpen = { asking = null; openInBrowser(context, a) }, onDismiss = { asking = null }) }
}

/** Shows the whole address with its host in front, and asks. */
@Composable
fun OpenLinkDialog(address: WebAddress, onOpen: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Raised,
        title = { Text("Open this link?", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    buildAnnotatedString {
                        // After the last @ of the part before the path: the host may stand in the user name or the path too.
                        val start = address.url.indexOf("://") + 3
                        val stop = address.url.indexOfAny(charArrayOf('/', '?', '#'), start).let { if (it < 0) address.url.length else it }
                        val host = address.url.lastIndexOf('@', stop - 1).let { if (it < start) start else it + 1 }
                        append(address.url.substring(0, host))
                        withStyle(SpanStyle(color = TextPrimary, fontWeight = FontWeight.SemiBold)) { append(address.host) }
                        append(address.url.substring(host + address.host.length))
                    },
                    color = TextSecondary, fontSize = 15.sp, lineHeight = 22.sp, modifier = Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()),
                )
                if (!address.encrypted) Text("Not encrypted.", color = TextSecondary, fontSize = 13.sp)
            }
        },
        confirmButton = { Text("Open", color = AccentText, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(role = Role.Button, onClick = onOpen).padding(12.dp)) },
        dismissButton = { Text("Cancel", color = TextSecondary, modifier = Modifier.clickable(role = Role.Button, onClick = onDismiss).padding(12.dp)) },
    )
}

private fun openInBrowser(context: Context, address: WebAddress) {
    val view = Intent(Intent.ACTION_VIEW, address.url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(view) }.onFailure { toastOnMain(context, "No app opens this link") }
}

private val UNDERLINED = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))

/**
 * [text] with its links tappable and underlined. [cols] is the width of the terminal the text was read from, where it was: the text does
 * not say which lines are wrapped, so an address that fills its line and may go on in the next one asks first. So does one with a part in
 * [unseen], the parts of the text (in order) that are hard to see.
 */
fun Links.mark(text: AnnotatedString, cols: Int? = null, unseen: List<IntRange> = emptyList()): AnnotatedString {
    val found = find(text.text)
    if (found.isEmpty()) return text
    return AnnotatedString.Builder(text).apply {
        var u = 0
        for (l in found) {
            while (u < unseen.size && unseen[u].last < l.start) u++
            val partUnseen = u < unseen.size && unseen[u].first < l.end
            val link = if (l is FoundLink.Web && (partUnseen || cols != null && mayGoOn(text.text, l.end, cols))) l.copy(unsure = true) else l
            addLink(LinkAnnotation.Clickable("link", UNDERLINED) { open(link) }, l.start, l.end)
        }
    }.toAnnotatedString()
}

internal fun mayGoOn(text: String, end: Int, cols: Int): Boolean {
    if (text.getOrNull(end) != '\n' || text.getOrNull(end + 1)?.isWhitespace() != false) return false
    val start = text.lastIndexOf('\n', end - 1) + 1
    return text.codePointCount(start, end) >= cols
}

@Composable
fun rememberLinked(text: String): AnnotatedString {
    val links = LocalLinks.current
    return remember(text, links) { links.mark(AnnotatedString(text)) }
}
