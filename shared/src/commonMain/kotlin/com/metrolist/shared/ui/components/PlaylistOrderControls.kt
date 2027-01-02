@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.metrolist.shared.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.done
import com.metrolist.shared.generated.resources.playlist_direction_ascending
import com.metrolist.shared.generated.resources.playlist_direction_descending
import com.metrolist.shared.generated.resources.spotify_sort
import com.metrolist.shared.model.PlaylistSongSort
import com.metrolist.shared.model.SortDirection
import com.metrolist.shared.model.allowsReordering
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.metrofy.MetrofyColors
import org.jetbrains.compose.resources.stringResource

data class PlaylistOrderControlsText(
    val sortLabels: Map<PlaylistSongSort, String>,
    val sortOptions: String,
    val reorder: String,
    val lock: String = reorder,
)

@Composable
fun PlaylistOrderControls(
    text: PlaylistOrderControlsText,
    sort: PlaylistSongSort,
    sortDirection: SortDirection,
    reorderMode: Boolean,
    canReorder: Boolean,
    onSortChange: (PlaylistSongSort) -> Unit,
    onSortDirectionChange: (SortDirection) -> Unit,
    onReorderModeChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    if (compact) {
        var showOptions by remember { mutableStateOf(false) }
        val currentLabel = text.sortLabels.getValue(sort)
        Surface(
            onClick = { if (reorderMode) onReorderModeChange(false) else showOptions = true },
            modifier = modifier.height(40.dp).widthIn(max = 144.dp).semantics { stateDescription = currentLabel },
            shape = RoundedCornerShape(8.dp),
            color = MetrofyColors.TintedBase,
            contentColor = MetrofyColors.TextPrimary,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = if (reorderMode) MetrofyIcons.CheckMark else MetrofyIcons.SortArrows,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(if (reorderMode) Res.string.done else Res.string.spotify_sort),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showOptions) {
            val ascending = sortDirection == SortDirection.ASCENDING
            val flipDirection = {
                onSortDirectionChange(if (ascending) SortDirection.DESCENDING else SortDirection.ASCENDING)
                showOptions = false
            }
            ModalBottomSheet(
                onDismissRequest = { showOptions = false },
                sheetState = rememberModalSheetState(enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
                contentColor = MetrofyColors.TextPrimary,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 12.dp),
                ) {
                    Text(
                        text = text.sortOptions,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 14.dp),
                    )
                    HorizontalDivider(color = MetrofyColors.Divider)
                    text.sortLabels.forEach { (option, label) ->
                        PlaylistOrderOption(label, isSelected = option == sort) {
                            if (option == sort && !sort.allowsReordering()) {
                                flipDirection()
                            } else {
                                onSortChange(option)
                                showOptions = false
                            }
                        }
                    }
                    if (!sort.allowsReordering() || canReorder) HorizontalDivider(color = MetrofyColors.Divider)
                    if (!sort.allowsReordering()) {
                        PlaylistOrderOption(
                            label =
                                stringResource(
                                    if (ascending) Res.string.playlist_direction_ascending else Res.string.playlist_direction_descending,
                                ),
                            onClick = flipDirection,
                        )
                    }
                    if (canReorder && PlaylistSongSort.ORIGINAL in text.sortLabels) {
                        PlaylistOrderOption(text.reorder) {
                            showOptions = false
                            if (!sort.allowsReordering()) onSortChange(PlaylistSongSort.ORIGINAL)
                            onReorderModeChange(true)
                        }
                    }
                }
            }
        }
        return
    }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = SplitButtonDefaults.MediumContainerHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SortSplitButton(
            options = text.sortLabels.keys.toList(),
            selectedOption = sort,
            optionLabel = { text.sortLabels.getValue(it) },
            onOptionSelected = onSortChange,
            direction = sortDirection,
            onDirectionChange = onSortDirectionChange,
            modifier = Modifier.weight(1f),
            enabled = !reorderMode,
            directionEnabled = !reorderMode && sort != PlaylistSongSort.ORIGINAL,
            menuDescription = text.sortOptions,
            takesFocus = true,
        )
        if (canReorder) {
            ReorderToggleButton(
                reorderMode = reorderMode,
                canReorder = sort.allowsReordering(),
                onReorderModeChange = onReorderModeChange,
                reorderLabel = text.reorder,
                lockLabel = text.lock,
            )
        }
    }
}

@Composable
private fun PlaylistOrderOption(
    label: String,
    isSelected: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .semantics {
                    if (isSelected) selected = true
                }.heightIn(min = 48.dp)
                .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = if (isSelected) MetrofyColors.Accent else MetrofyColors.TextPrimary,
            fontSize = 16.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        if (isSelected) {
            Icon(MetrofyIcons.CheckMark, null, Modifier.size(20.dp), tint = MetrofyColors.Accent)
        }
    }
}
