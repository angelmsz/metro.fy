/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.haptics.rememberMetrolistHaptics
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.metrofy.MetrofyColors

@Composable
fun ExpressiveSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptics = rememberMetrolistHaptics()
    val checkedChange: ((Boolean) -> Unit)? =
        onCheckedChange?.let { onChange ->
            { value: Boolean ->
                haptics.toggle(value)
                onChange(value)
            }
        }
    if (Settings.shared.spotifyUiEnabled) {
        Switch(
            checked = checked,
            onCheckedChange = checkedChange,
            modifier = modifier,
            enabled = enabled,
            colors =
                SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = MetrofyColors.Accent,
                    checkedBorderColor = Color.Transparent,
                    uncheckedThumbColor = Color(0xFFE0E0E0),
                    uncheckedTrackColor = Color(0xFF535353),
                    uncheckedBorderColor = Color.Transparent,
                    disabledCheckedThumbColor = Color.White.copy(alpha = 0.6f),
                    disabledCheckedTrackColor = MetrofyColors.Accent.copy(alpha = 0.38f),
                    disabledUncheckedThumbColor = Color(0xFF9E9E9E),
                    disabledUncheckedTrackColor = Color(0xFF333333),
                    disabledUncheckedBorderColor = Color.Transparent,
                ),
        )
    } else {
        Switch(
            checked = checked,
            onCheckedChange = checkedChange,
            modifier = modifier,
            enabled = enabled,
            thumbContent = {
                if (checked) {
                    Icon(
                        imageVector = MetrolistIcons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(SwitchDefaults.IconSize),
                    )
                } else {
                    Icon(
                        imageVector = MetrolistIcons.Filled.Close,
                        contentDescription = null,
                        modifier = Modifier.size(SwitchDefaults.IconSize),
                    )
                }
            },
        )
    }
}
