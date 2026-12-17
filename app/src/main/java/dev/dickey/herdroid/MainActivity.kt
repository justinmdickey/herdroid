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
    /** An agent a notification asked for; the root opens it and clears it. */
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

    override fun onStart() { super.onStart(); (application as HerdroidApp).container.run { foreground.value = true; updates.onAppForeground(); resumeWatching() } }
    override fun onStop() { (application as HerdroidApp).container.run { foreground.value = false; updates.onAppBackground() }; super.onStop() }

    override fun onResume() { super.onResume(); (application as HerdroidApp).container.openSession.inFront(true) }
    override fun onPause() { (application as HerdroidApp).container.openSession.inFront(false); super.onPause() }

    private fun parse(i: Intent?): AgentRef? {
        // A notification opens an agent through an explicit intent with the ref as an extra. There is no public link scheme.
        i?.getStringExtra(dev.dickey.herdroid.notify.AlertIds.EXTRA_REF)?.let { return AgentRef.decode(it) }
        return null
    }
}
