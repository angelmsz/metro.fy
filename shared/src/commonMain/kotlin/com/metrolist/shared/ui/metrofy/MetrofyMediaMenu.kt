/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)

package com.metrolist.shared.ui.metrofy

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.ui.components.PlayerMenuAction
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.menu.MediaMenuModel

@Composable
fun MetrofyMediaMenuSheetContent(model: MediaMenuModel) {
    val (leadingActions, actionGroups) = orderedMenuSections(model)

    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                .background(MetrofyColors.SheetBackground),
    ) {
        // Modal sheets already scroll through MenuSheetColumn; scroll here when mounted with bounded height.
        val scrollModifier =
            if (constraints.hasBoundedHeight) {
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            } else {
                Modifier.fillMaxWidth()
            }
        Column(modifier = scrollModifier) {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!model.thumbnail.isNullOrBlank()) {
                    MetrofyArtwork(
                        url = model.thumbnail,
                        modifier = Modifier.size(48.dp),
                        shape = if (model.artistId != null) CircleShape else RoundedCornerShape(4.dp),
                    )
                } else {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .background(MetrofyColors.Elevated, RoundedCornerShape(4.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = model.fallbackIcon ?: MetrofyIcons.PlaylistNote,
                            contentDescription = null,
                            tint = MetrofyColors.TextSecondary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = model.title,
                        color = MetrofyColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (model.isExplicit || !model.subtitle.isNullOrBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (model.isExplicit) {
                                MetrofyExplicitBadge()
                            }
                            if (!model.subtitle.isNullOrBlank()) {
                                Text(
                                    text = model.subtitle,
                                    color = MetrofyColors.TextSecondary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            if (!model.description.isNullOrBlank()) {
                Text(
                    text = model.description,
                    color = MetrofyColors.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            HorizontalDivider(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                thickness = 0.5.dp,
                color = MetrofyColors.Divider,
            )
            leadingActions.forEach { action ->
                MetrofyMenuActionRow(action)
            }
            actionGroups.forEach { group ->
                HorizontalDivider(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    thickness = 0.5.dp,
                    color = MetrofyColors.Divider,
                )
                group.forEach { action ->
                    MetrofyMenuActionRow(action)
                }
            }
            Spacer(Modifier.navigationBarsPadding().height(24.dp))
        }
    }
}

private enum class MetrofyMenuActionKind {
    Share,
    AddToPlaylist,
    Other,
}

private fun orderedMenuSections(model: MediaMenuModel): Pair<List<PlayerMenuAction>, List<List<PlayerMenuAction>>> {
    val seen = mutableListOf<PlayerMenuAction>()

    fun accept(actions: List<PlayerMenuAction>): List<PlayerMenuAction> =
        actions
            .filter { action ->
                if (seen.any { it === action }) {
                    false
                } else {
                    seen += action
                    true
                }
            }.sortedBy { menuActionRank(menuActionKind(it)) }
    val leading = accept(model.headerActions + model.primaryActions)
    val groups = model.actionGroups.map { accept(it) }.filter { it.isNotEmpty() }
    return leading to groups
}

// Match by singleton identity instead of localized labels or icon names.
private fun menuActionKind(action: PlayerMenuAction): MetrofyMenuActionKind {
    val icon = action.icon
    return when {
        icon === MetrolistIcons.Outlined.Share ||
            icon === MetrolistIcons.Filled.Share ||
            icon === MetrofyIcons.Share -> {
            MetrofyMenuActionKind.Share
        }

        icon === MetrolistIcons.AutoMirrored.Outlined.PlaylistAdd ||
            icon === MetrolistIcons.AutoMirrored.Filled.PlaylistAdd ||
            icon === MetrofyIcons.AddCircleOutline ||
            icon === MetrofyIcons.CreatePlus ||
            icon === MetrofyIcons.AddToQueue -> {
            MetrofyMenuActionKind.AddToPlaylist
        }

        else -> {
            MetrofyMenuActionKind.Other
        }
    }
}

private fun menuActionRank(kind: MetrofyMenuActionKind): Int =
    when (kind) {
        MetrofyMenuActionKind.Share -> 0
        MetrofyMenuActionKind.AddToPlaylist -> 1
        MetrofyMenuActionKind.Other -> 2
    }

@Composable
private fun MetrofyMenuActionRow(action: PlayerMenuAction) {
    val contentAlpha = if (action.enabled) 1f else 0.4f
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .then(
                    if (action.description.isNullOrBlank()) {
                        Modifier.height(52.dp)
                    } else {
                        Modifier.heightIn(min = 52.dp)
                    },
                ).combinedClickable(
                    enabled = action.enabled,
                    onClick = action.onClick,
                    onLongClick = action.onLongClick,
                ).padding(start = 24.dp, top = 12.dp, end = 20.dp, bottom = 12.dp)
                .alpha(contentAlpha),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (action.isLoading) {
            Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = MetrofyColors.Accent,
                    trackColor = MetrofyColors.TextSecondary.copy(alpha = 0.25f),
                    strokeWidth = 2.dp,
                )
            }
        } else {
            Icon(
                imageVector = action.icon,
                contentDescription = null,
                tint = if (action.selected == true) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = action.title,
                color = if (action.selected == true) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = if (action.prominent || action.selected == true) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!action.description.isNullOrBlank()) {
                Text(
                    text = action.description,
                    color = MetrofyColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (action.selected == true && action.icon !== MetrofyIcons.DownloadedCircleFilled) {
            Spacer(Modifier.width(12.dp))
            Icon(
                imageVector = MetrofyIcons.CheckMark,
                contentDescription = null,
                tint = MetrofyColors.Accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
