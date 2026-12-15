package dev.dickey.herdroid

import androidx.compose.runtime.compositionLocalOf

/** The app container for screens that need live data. Content composables take plain parameters instead, so previews and tests skip it. */
val LocalContainer = compositionLocalOf<AppContainer> { error("no AppContainer provided") }
