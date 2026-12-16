package dev.dickey.herdroid.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import dev.dickey.herdroid.MainActivity
import dev.dickey.herdroid.notify.AlertIds
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.Success
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Warning

/** Home-screen widget: who needs you. Tap a row to open that agent, anywhere else to open the app. */
class HerdroidWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, WIDE, TALL))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        WidgetBus.restore(context)
        provideContent {
            val s by WidgetBus.state.collectAsState()
            WidgetContent(s, LocalSize.current)
        }
    }

    companion object {
        val SMALL = DpSize(110.dp, 110.dp)
        val WIDE = DpSize(250.dp, 110.dp)
        val TALL = DpSize(250.dp, 220.dp)
    }
}

class HerdroidWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HerdroidWidget()
}

private fun cp(c: Color) = ColorProvider(c)

private fun open(context: Context, ref: String?): androidx.glance.action.Action {
    val i = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    if (ref != null) i.putExtra(AlertIds.EXTRA_REF, ref).setData(android.net.Uri.parse("herdroid://agent/" + android.net.Uri.encode(ref)))
    return actionStartActivity(i)
}

@Composable
internal fun WidgetContent(s: WidgetState, size: DpSize) {
    val context = androidx.glance.LocalContext.current
    val accent = when { !s.known -> TextMuted; s.needs > 0 -> Warning; s.failed > 0 -> Error; else -> Success }
    val head = if (!s.known) "Open Herdroid" else needsText(s)
    val rows = when { size.height >= HerdroidWidget.TALL.height -> 4; size.width >= HerdroidWidget.WIDE.width -> 2; else -> 0 }
    Box(GlanceModifier.fillMaxSize().cornerRadius(20.dp).background(cp(Raised)).clickable(open(context, null)).padding(14.dp)) {
        if (rows == 0 || s.items.isEmpty()) {
            Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                if (s.known && (s.needs > 0 || s.failed > 0)) Text((if (s.needs > 0) s.needs else s.failed).toString(), style = TextStyle(color = cp(accent), fontSize = 34.sp, fontWeight = FontWeight.Bold))
                Text(if (s.known && (s.needs > 0 || s.failed > 0)) head.substringAfter(' ') else head, style = TextStyle(color = cp(if (s.known && s.needs == 0 && s.failed == 0) accent else TextPrimary), fontSize = if (s.needs > 0 || s.failed > 0) 14.sp else 17.sp, fontWeight = FontWeight.Medium))
                countsText(s).takeIf { it.isNotEmpty() }?.let { Text(it, style = TextStyle(color = cp(TextSecondary), fontSize = 12.sp)) }
            }
        } else {
            Column(GlanceModifier.fillMaxSize()) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(GlanceModifier.size(9.dp).cornerRadius(5.dp).background(cp(accent))) {}
                    Spacer(GlanceModifier.width(8.dp))
                    Text(head, style = TextStyle(color = cp(TextPrimary), fontSize = 16.sp, fontWeight = FontWeight.Bold))
                }
                countsText(s).takeIf { it.isNotEmpty() }?.let { Text(it, style = TextStyle(color = cp(TextSecondary), fontSize = 12.sp), modifier = GlanceModifier.padding(start = 17.dp)) }
                Spacer(GlanceModifier.height(8.dp))
                s.items.take(rows).forEach { it2 ->
                    Column(GlanceModifier.fillMaxWidth().padding(vertical = 5.dp).clickable(open(context, it2.ref))) {
                        Text(it2.name, maxLines = 1, style = TextStyle(color = cp(TextPrimary), fontSize = 14.sp, fontWeight = FontWeight.Medium))
                        Text((it2.machine + if (it2.line.isNotEmpty()) " · " + it2.line else ""), maxLines = 1, style = TextStyle(color = cp(if (it2.error) Error else TextSecondary), fontSize = 12.sp))
                    }
                }
                if (s.items.size > rows || s.needs + s.failed > rows) Text("+ ${s.needs + s.failed - rows} more", style = TextStyle(color = cp(TextMuted), fontSize = 12.sp))
            }
        }
    }
}
