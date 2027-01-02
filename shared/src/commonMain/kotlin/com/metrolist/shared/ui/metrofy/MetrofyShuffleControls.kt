/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.metrofy

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.shuffle_mode_less_repeat
import com.metrolist.shared.generated.resources.shuffle_mode_less_repeat_desc
import com.metrolist.shared.generated.resources.shuffle_mode_off
import com.metrolist.shared.generated.resources.shuffle_mode_off_desc
import com.metrolist.shared.generated.resources.shuffle_mode_smart
import com.metrolist.shared.generated.resources.shuffle_mode_smart_desc
import com.metrolist.shared.generated.resources.shuffle_mode_standard
import com.metrolist.shared.generated.resources.shuffle_mode_standard_desc
import com.metrolist.shared.generated.resources.shuffle_mode_title
import com.metrolist.shared.playback.ShuffleMode
import com.metrolist.shared.ui.icons.MetrofyIcons
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MetrofyShuffleModeSheet(
    selected: ShuffleMode,
    onSelect: (ShuffleMode) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        containerColor = MetrofyColors.SheetBackground,
        contentColor = MetrofyColors.TextPrimary,
        dragHandle = {
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(width = 36.dp, height = 4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MetrofyColors.SheetHandle),
                )
            }
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 20.dp)) {
            Text(
                text = stringResource(Res.string.shuffle_mode_title),
                color = MetrofyColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            )
            HorizontalDivider(thickness = 0.5.dp, color = MetrofyColors.Divider)
            listOf(
                ShuffleMode.OFF to (Res.string.shuffle_mode_off to Res.string.shuffle_mode_off_desc),
                ShuffleMode.STANDARD to (Res.string.shuffle_mode_standard to Res.string.shuffle_mode_standard_desc),
                ShuffleMode.SMART to (Res.string.shuffle_mode_smart to Res.string.shuffle_mode_smart_desc),
                ShuffleMode.LESS_REPEAT to (Res.string.shuffle_mode_less_repeat to Res.string.shuffle_mode_less_repeat_desc),
            ).forEach { (mode, labels) ->
                val isSelected = mode == selected
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable {
                                onSelect(mode)
                                onDismiss()
                            }.padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(labels.first),
                            color = if (isSelected) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(labels.second),
                            color = MetrofyColors.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (isSelected) {
                        Icon(
                            imageVector = MetrofyIcons.CheckMark,
                            contentDescription = null,
                            tint = MetrofyColors.Accent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}
