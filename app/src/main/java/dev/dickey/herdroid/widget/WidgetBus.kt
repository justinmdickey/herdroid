package dev.dickey.herdroid.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import dev.dickey.herdroid.backend.AgentRow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

/**
 * The widget's state. A running Glance session does not call provideGlance again on updateAll, so the widget reads [state]
 * inside provideContent and a change here redraws it. The last state is kept in a small preference file, so a widget redrawn
 * before the machines are connected still shows what was true when the app last ran.
 */
object WidgetBus {
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(WidgetState.EMPTY)
    val state: StateFlow<WidgetState> = _state

    private fun prefs(c: Context) = c.getSharedPreferences("widget_state", Context.MODE_PRIVATE)

    fun restore(c: Context) {
        if (_state.value.known) return
        val saved = runCatching { json.decodeFromString(WidgetState.serializer(), prefs(c).getString("s", null) ?: return) }.getOrNull() ?: return
        _state.value = saved.copy(known = true)
    }

    /** Pushes [s]; redraws the placed widgets only when it changed. */
    suspend fun publish(c: Context, s: WidgetState) {
        if (_state.value == s) return
        _state.value = s
        runCatching { prefs(c).edit().putString("s", json.encodeToString(WidgetState.serializer(), s)).apply() }
        runCatching { if (GlanceAppWidgetManager(c).getGlanceIds(HerdroidWidget::class.java).isNotEmpty()) HerdroidWidget().updateAll(c) }
    }

    /** Follows the rows for as long as the caller collects; one widget redraw per real change. */
    suspend fun follow(c: Context, rows: Flow<List<AgentRow>>) =
        rows.map(::widgetState).distinctUntilChanged().collect { publish(c, it) }
}
