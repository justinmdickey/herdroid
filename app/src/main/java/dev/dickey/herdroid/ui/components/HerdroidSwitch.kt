package dev.dickey.herdroid.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.OnAccent

/** The themed switch: accent track when on, with an empty thumb slot so the thumb keeps one size. */
@Composable
fun HerdroidSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: SwitchColors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = OnAccent),
) {
    Switch(
        checked = checked, onCheckedChange = onCheckedChange, modifier = modifier, enabled = enabled, colors = colors,
        thumbContent = { Spacer(Modifier.size(SwitchDefaults.IconSize)) },
    )
}
