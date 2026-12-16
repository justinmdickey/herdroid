package dev.dickey.herdroid.ui.agent.chat

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.ui.logo.LocalLogoMotion
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextSecondary

/** Three dots, the time it has been at it and what it says it is doing. Still (no motion) when the user turned animations off. */
@Composable
fun WorkingIndicator(elapsed: String, line: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val still = !LocalLogoMotion.current || remember { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    Row(modifier.fillMaxWidth().padding(start = 36.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val t = rememberInfiniteTransition(label = "dots")
        repeat(3) { i ->
            val a = if (still) 0.8f else t.animateFloat(
                0.25f, 1f,
                infiniteRepeatable(keyframes { durationMillis = 1200; 0.25f at (i * 200); 1f at (i * 200 + 250); 0.25f at (i * 200 + 500) }, RepeatMode.Restart),
                label = "dot$i",
            ).value
            androidx.compose.foundation.layout.Box(Modifier.padding(end = 4.dp).size(6.dp).alpha(a).clip(CircleShape).background(AccentText))
        }
        Spacer(Modifier.width(6.dp))
        Text(("Working" + if (elapsed.isNotBlank() && elapsed != "now") " · $elapsed" else ""), color = TextSecondary, fontSize = 13.sp, maxLines = 1)
        if (line.isNotBlank()) Text("  " + line, color = TextMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
