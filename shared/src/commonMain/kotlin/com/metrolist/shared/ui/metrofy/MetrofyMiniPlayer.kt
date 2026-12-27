/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.shared.ui.metrofy

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.metrolist.shared.cast.CastState
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.cast
import com.metrolist.shared.generated.resources.edit
import com.metrolist.shared.generated.resources.pause
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.saved
import com.metrolist.shared.generated.resources.spotify_added_to_liked_songs
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.LocalPlayerSession
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.displayNames
import com.metrolist.shared.ui.components.ContainedLoadingIndicator
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.player.LocalPlayerPlatform
import com.metrolist.shared.ui.theme.rememberArtworkSeedColor
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import com.metrolist.shared.model.previewThumbnailUrl as songPreviewThumbnailUrl

@Composable
fun MetrofyMiniPlayerContent(
    song: SongItem,
    isPlaying: Boolean,
    isLoading: Boolean,
    isLiked: Boolean,
    progress: () -> Float,
    onTogglePlay: () -> Unit,
    onLike: () -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    isLive: Boolean = false,
    dragOffsetX: () -> Float = { 0f },
    previousSong: SongItem? = null,
    nextSong: SongItem? = null,
) {
    val artworkUrl = song.songPreviewThumbnailUrl
    val seed = rememberArtworkSeedColor(artworkUrl) ?: MetrofyColors.Elevated
    val startColor by animateColorAsState(
        targetValue = remember(seed) { lerp(seed, Color.Black, 0.56f) },
        animationSpec = tween(280),
        label = "miniTintStart",
    )
    val endColor by animateColorAsState(
        targetValue = remember(seed) { lerp(seed, MetrofyColors.Surface, 0.72f) },
        animationSpec = tween(280),
        label = "miniTintEnd",
    )
    val colors = remember(startColor, endColor) { listOf(startColor, endColor) }
    val isSavedInLibrary = rememberIsSongSavedInLibrary(songId = song.id, isLiked = isLiked)
    var showSavedInSheet by remember(song.id) { mutableStateOf(false) }
    val feedbackState = rememberMetrofySwipeFeedback()
    val addedToLikedLabel = stringResource(Res.string.spotify_added_to_liked_songs)
    val changeLabel = stringResource(Res.string.edit)
    val changesSavedLabel = stringResource(Res.string.saved)
    val bannerOffsetPx = with(LocalDensity.current) { 64.dp.roundToPx() }
    val playerPlatform = LocalPlayerPlatform.current
    val playerSession = LocalPlayerSession.current
    val isGuest = playerPlatform.isListenTogetherGuest()
    val castState = playerSession?.castState?.collectAsState()?.value ?: CastState()
    var showDeviceConnectSheet by remember { mutableStateOf(false) }
    val openCastDialog = playerPlatform.rememberCastDialogLauncher { showDeviceConnectSheet = true }
    val showCastButton = !isGuest && playerPlatform.supportsCasting && Settings.shared.isPlayerCastButtonVisible
    val openIntegrations = LocalMetrofyOpenIntegrations.current

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
                .height(56.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Brush.horizontalGradient(colors))
                .clickable(onClick = onExpand),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Crossfade(
                targetState = artworkUrl,
                animationSpec = tween(220),
                label = "miniArtwork",
                modifier = Modifier.size(40.dp),
            ) { displayedArtworkUrl ->
                MetrofyArtwork(
                    url = displayedArtworkUrl,
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(4.dp),
                    contentDescription = song.title,
                )
            }
            Spacer(Modifier.width(12.dp))
            var textSlotWidthPx by remember { mutableIntStateOf(0) }
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .clipToBounds()
                        .onSizeChanged { textSlotWidthPx = it.width },
                contentAlignment = Alignment.CenterStart,
            ) {
                val rawDrag = dragOffsetX()
                val stride = textSlotWidthPx.toFloat().coerceAtLeast(1f)
                SongMiniInfo(
                    song = song,
                    modifier =
                        Modifier.fillMaxWidth().graphicsLayer {
                            translationX = rawDrag
                            alpha = (1f - (abs(rawDrag) / stride) * 0.75f).coerceIn(0.2f, 1f)
                        },
                )
                if (rawDrag < -1f && nextSong != null) {
                    SongMiniInfo(
                        song = nextSong,
                        modifier =
                            Modifier.fillMaxWidth().graphicsLayer {
                                translationX = rawDrag + stride
                                alpha = (abs(rawDrag) / stride * 1.15f).coerceIn(0f, 1f)
                            },
                    )
                }
                if (rawDrag > 1f && previousSong != null) {
                    SongMiniInfo(
                        song = previousSong,
                        modifier =
                            Modifier.fillMaxWidth().graphicsLayer {
                                translationX = rawDrag - stride
                                alpha = (abs(rawDrag) / stride * 1.15f).coerceIn(0f, 1f)
                            },
                    )
                }
            }
            if (showCastButton) {
                IconButton(
                    onClick = openCastDialog,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = MetrofyIcons.ConnectDevices,
                        contentDescription = stringResource(Res.string.cast),
                        tint = if (castState.isConnected) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            MetrofySaveToggleButton(
                isSaved = isSavedInLibrary,
                onClick = {
                    if (isSavedInLibrary) {
                        showSavedInSheet = true
                    } else {
                        onLike()
                        feedbackState.show(
                            text = addedToLikedLabel,
                            actionLabel = changeLabel,
                            onAction = { showSavedInSheet = true },
                        )
                    }
                },
                circleSize = 22.dp,
                iconSize = 15.dp,
                touchTargetSize = 40.dp,
            )
            IconButton(onClick = onTogglePlay, modifier = Modifier.size(40.dp)) {
                if (isLoading) {
                    ContainedLoadingIndicator(Modifier.size(20.dp))
                } else {
                    Icon(
                        imageVector = if (isPlaying) MetrofyIcons.Pause else MetrofyIcons.Play,
                        contentDescription = stringResource(if (isPlaying) Res.string.pause else Res.string.play),
                        tint = MetrofyColors.TextPrimary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
        Canvas(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .height(2.dp),
        ) {
            val fraction = if (isLive) 1f else progress().coerceIn(0f, 1f)
            val start = Offset(0f, center.y)
            drawLine(Color.White.copy(alpha = 0.28f), start, Offset(size.width, center.y), size.height, StrokeCap.Round)
            if (fraction > 0f) {
                drawLine(Color.White, start, Offset(size.width * fraction, center.y), size.height, StrokeCap.Round)
            }
        }
        if (feedbackState.message != null) {
            Popup(
                alignment = Alignment.TopCenter,
                offset = IntOffset(0, -bannerOffsetPx),
                properties = PopupProperties(focusable = false),
            ) {
                MetrofySwipeFeedbackBanner(state = feedbackState)
            }
        }
    }

    if (showSavedInSheet) {
        MetrofySavedInSheet(
            song = song,
            onDismiss = { showSavedInSheet = false },
            onSaved = { feedbackState.show(changesSavedLabel) },
        )
    }

    if (showDeviceConnectSheet) {
        playerPlatform.DeviceConnectSheet(
            onDismiss = { showDeviceConnectSheet = false },
            onNavigateToIntegrations = {
                showDeviceConnectSheet = false
                openIntegrations?.invoke()
            },
        )
    }
}

@Composable
private fun SongMiniInfo(
    song: SongItem,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = song.title,
            color = MetrofyColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = song.artists.displayNames(),
            color = MetrofyColors.TextSecondary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
