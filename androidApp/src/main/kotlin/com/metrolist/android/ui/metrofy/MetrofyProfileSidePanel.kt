/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.metrolist.android.ui.metrofy

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.action_login
import com.metrolist.shared.generated.resources.profile
import com.metrolist.shared.generated.resources.recently_played
import com.metrolist.shared.generated.resources.report_problem
import com.metrolist.shared.generated.resources.settings
import com.metrolist.shared.generated.resources.spotify_view_profile
import com.metrolist.shared.generated.resources.statistics
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.metrofy.MetrofyColors
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MetrofyProfileSidePanel(
    isLoggedIn: Boolean,
    accountName: String,
    accountThumbnail: String,
    onOpenProfile: () -> Unit,
    onOpenStatistics: () -> Unit,
    onOpenRecents: () -> Unit,
    onOpenSettings: () -> Unit,
    onReportProblem: () -> Unit,
) {
    val displayName =
        if (isLoggedIn && accountName.isNotBlank()) {
            accountName
        } else {
            stringResource(Res.string.profile)
        }
    val subtitle =
        stringResource(
            if (isLoggedIn) Res.string.spotify_view_profile else Res.string.action_login,
        )

    BoxWithConstraints(modifier = Modifier.fillMaxHeight()) {
        val panelWidth = minOf(maxWidth * 0.82f, 360.dp)
        val panelInteractionSource = remember { MutableInteractionSource() }
        Surface(
            modifier =
                Modifier
                    .width(panelWidth)
                    .fillMaxHeight()
                    .clickable(
                        interactionSource = panelInteractionSource,
                        indication = null,
                        onClick = {},
                    ),
            shape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp),
            color = MetrofyColors.SheetBackground,
            contentColor = MetrofyColors.TextPrimary,
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState()),
            ) {
                Surface(
                    onClick = onOpenProfile,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 12.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = MetrofyColors.Elevated,
                    contentColor = MetrofyColors.TextPrimary,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MetrofyProfileAvatar(
                            url = accountThumbnail.takeIf { isLoggedIn && it.isNotBlank() },
                            size = 48.dp,
                            contentDescription = displayName,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayName,
                                color = MetrofyColors.TextPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = subtitle,
                                color = MetrofyColors.TextSecondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MetrofyColors.Elevated,
                )
                Spacer(Modifier.height(6.dp))
                MetrofyPanelMenuItem(
                    icon = MetrofyIcons.StatsChart,
                    title = stringResource(Res.string.statistics),
                    onClick = onOpenStatistics,
                )
                MetrofyPanelMenuItem(
                    icon = MetrofyIcons.HistoryClock,
                    title = stringResource(Res.string.recently_played),
                    onClick = onOpenRecents,
                )
                MetrofyPanelMenuItem(
                    icon = MetrofyIcons.SettingsGear,
                    title = stringResource(Res.string.settings),
                    onClick = onOpenSettings,
                )
                MetrofyPanelMenuItem(
                    icon = MetrolistIcons.Outlined.Warning,
                    title = stringResource(Res.string.report_problem),
                    onClick = onReportProblem,
                )
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun MetrofyPanelMenuItem(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MetrofyColors.TextPrimary,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(16.dp))
        Text(
            text = title,
            color = MetrofyColors.TextPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
