package dev.dickey.herdroid.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Puts the soft keyboard away when this screen is left (back gesture, back button, top-bar back), so it does not stay up on the list. [keep] true skips it, e.g. hopping to another session. */
@Composable
fun HideKeyboardOnLeave(keep: () -> Boolean = { false }) {
    val view = LocalView.current
    DisposableEffect(view) {
        onDispose {
            if (!keep()) ViewCompat.getWindowInsetsController(view)?.hide(WindowInsetsCompat.Type.ime())
        }
    }
}
