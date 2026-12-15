package dev.dickey.herdroid

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.ui.shell.HerdroidRoot
import dev.dickey.herdroid.ui.theme.Background
import dev.dickey.herdroid.ui.theme.HerdroidTheme
import dev.dickey.herdroid.ui.theme.ThemeState

class MainActivity : ComponentActivity() {
    /** An agent asked for by a `herdroid://agent/<machine>/<agent>` link; the root opens it and clears it. */
    private var deepLink by mutableStateOf<AgentRef?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        deepLink = parse(intent)
        val container = (application as HerdroidApp).container
        setContent {
            val dark = ThemeState.isDark
            // Bar icons follow the in-app theme, not the phone's: dark icons on the light theme.
            DisposableEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(style, style)
                onDispose {}
            }
            HerdroidTheme {
                Box(Modifier.fillMaxSize().background(Background).safeDrawingPadding()) {
                    HerdroidRoot(container, deepLink) { deepLink = null }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        parse(intent)?.let { deepLink = it }
    }

    override fun onStart() { super.onStart(); (application as HerdroidApp).container.updates.onAppForeground() }
    override fun onStop() { (application as HerdroidApp).container.updates.onAppBackground(); super.onStop() }

    private fun parse(i: Intent?): AgentRef? {
        val u = i?.data ?: return null
        if (u.scheme != "herdroid" || u.host != "agent") return null
        val seg = u.pathSegments
        return if (seg.size >= 2) AgentRef(seg[0], seg.drop(1).joinToString("/")) else null
    }
}
