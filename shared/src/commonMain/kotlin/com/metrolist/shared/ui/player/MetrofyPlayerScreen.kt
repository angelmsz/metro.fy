/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)

package com.metrolist.shared.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.cast.CastState
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.cast
import com.metrolist.shared.generated.resources.edit
import com.metrolist.shared.generated.resources.liked_songs
import com.metrolist.shared.generated.resources.lyrics
import com.metrolist.shared.generated.resources.more_options
import com.metrolist.shared.generated.resources.next
import com.metrolist.shared.generated.resources.now_playing
import com.metrolist.shared.generated.resources.pause
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.previous
import com.metrolist.shared.generated.resources.queue
import com.metrolist.shared.generated.resources.repeat
import com.metrolist.shared.generated.resources.repeat_mode_all
import com.metrolist.shared.generated.resources.repeat_mode_off
import com.metrolist.shared.generated.resources.repeat_mode_one
import com.metrolist.shared.generated.resources.saved
import com.metrolist.shared.generated.resources.share
import com.metrolist.shared.generated.resources.show_lyrics
import com.metrolist.shared.generated.resources.shuffle
import com.metrolist.shared.generated.resources.shuffle_mode_title
import com.metrolist.shared.generated.resources.sleep_timer
import com.metrolist.shared.generated.resources.spotify_added_to_liked_songs
import com.metrolist.shared.generated.resources.spotify_collapse_player
import com.metrolist.shared.generated.resources.spotify_expand_lyrics
import com.metrolist.shared.generated.resources.spotify_playlist_label
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.previewThumbnailUrl
import com.metrolist.shared.playback.LocalPlayerSession
import com.metrolist.shared.playback.MusicQueueState
import com.metrolist.shared.playback.ShuffleModeControls
import com.metrolist.shared.playback.SleepTimerState
import com.metrolist.shared.playback.isLikedQueuePlaylistId
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.displayNames
import com.metrolist.shared.ui.components.BottomSheetState
import com.metrolist.shared.ui.components.PlayerMenuAction
import com.metrolist.shared.ui.components.PopupVisibility
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.metrofy.LocalMetrofyShareSong
import com.metrolist.shared.ui.metrofy.MetrofyActiveDot
import com.metrolist.shared.ui.metrofy.MetrofyArtwork
import com.metrolist.shared.ui.metrofy.MetrofyCircleButton
import com.metrolist.shared.ui.metrofy.MetrofyColors
import com.metrolist.shared.ui.metrofy.MetrofyExplicitBadge
import com.metrolist.shared.ui.metrofy.MetrofyIconButton
import com.metrolist.shared.ui.metrofy.MetrofySaveToggleButton
import com.metrolist.shared.ui.metrofy.MetrofySavedInSheet
import com.metrolist.shared.ui.metrofy.MetrofyShareSheet
import com.metrolist.shared.ui.metrofy.MetrofyShuffleModeSheet
import com.metrolist.shared.ui.metrofy.MetrofySleepTimerSheet
import com.metrolist.shared.ui.metrofy.MetrofySwipeFeedbackBanner
import com.metrolist.shared.ui.metrofy.rememberIsSongSavedInLibrary
import com.metrolist.shared.ui.metrofy.rememberMetrofyHeaderColors
import com.metrolist.shared.ui.metrofy.rememberMetrofySwipeFeedback
import com.metrolist.shared.ui.navigation.NavigationBackHandler
import com.metrolist.shared.ui.theme.rememberArtworkSeedColor
import com.metrolist.shared.viewmodels.PlayerViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

@Composable
internal fun MetrofyPlayerScreen(
    viewModel: PlayerViewModel,
    bottomSheetState: BottomSheetState,
    onClose: () -> Unit,
    onNavigateToPlaylist: (String, String, String) -> Unit = { _, _, _ -> },
    onNavigateToAlbum: (String) -> Unit,
    onNavigateToArtist: (String) -> Unit,
    onNavigateToListenTogether: () -> Unit,
    onNavigateToIntegrations: () -> Unit = {},
    modifier: Modifier = Modifier,
    requestPlayPauseFocus: Boolean = false,
    onPlayPauseFocusRequested: () -> Unit = {},
    onLyricsVisibleChange: (Boolean) -> Unit = {},
    isScreenVisible: Boolean = true,
    showCollapseButton: Boolean = true,
) {
    val contentActive = isScreenVisible && !bottomSheetState.isCollapsed
    val isPlayerContentVisible by remember(bottomSheetState) {
        derivedStateOf { bottomSheetState.value > bottomSheetState.collapsedBound && !bottomSheetState.isCollapsed }
    }
    val playerContentState =
        resolvePlayerContentState(
            isContentVisible = isPlayerContentVisible,
            isSettledExpanded = bottomSheetState.isSettledExpanded,
            isScreenVisible = isScreenVisible,
        )
    val uiState by viewModel.uiState.collectWhilePlayerActive(contentActive)
    val platform = LocalPlayerPlatform.current
    val isGuest = platform.isListenTogetherGuest()
    val canControlPlayback = !isGuest
    val currentSong = uiState.currentSong
    val artworkUrl = currentSong?.displayThumbnail
    val headerColors = rememberMetrofyHeaderColors(artworkUrl)
    val artworkSeedColor = rememberArtworkSeedColor(artworkUrl) ?: MetrofyColors.Elevated
    val duration = uiState.duration
    val repeatMode = uiState.repeatMode
    val isPlaying = uiState.isPlaying
    val playerConnection = LocalPlayerSession.current
    val shuffleControls = playerConnection as? ShuffleModeControls
    val shuffleMode = shuffleControls?.shuffleMode?.collectWhilePlayerActive(contentActive)?.value
    val isPlaybackLoading by playerConnection?.isPlaybackLoading?.collectWhilePlayerActive(contentActive)
        ?: remember { mutableStateOf(false) }
    val sleepTimerState by playerConnection?.sleepTimerState?.collectWhilePlayerActive(contentActive)
        ?: remember { mutableStateOf(SleepTimerState()) }
    val castState by playerConnection?.castState?.collectWhilePlayerActive(contentActive)
        ?: remember { mutableStateOf(CastState()) }
    val queueState by playerConnection?.queueState?.collectWhilePlayerActive(contentActive)
        ?: remember { mutableStateOf(MusicQueueState()) }
    val previousSong = queueState.entries.getOrNull(queueState.currentIndex - 1)?.song
    val nextSong = queueState.entries.getOrNull(queueState.currentIndex + 1)?.song
    val previousArtworkUrl = previousSong?.previewThumbnailUrl
    val nextArtworkUrl = nextSong?.previewThumbnailUrl
    val canSkipToNext = nextArtworkUrl != null || uiState.canSkipNext
    val canSkipToPrevious = previousArtworkUrl != null || queueState.currentIndex > 0
    val likedSongsTitle = stringResource(Res.string.liked_songs)
    val playlistFallbackTitle = stringResource(Res.string.spotify_playlist_label)
    val originPlaylistId = currentSong?.queuePlaylistId?.takeIf { it.isNotBlank() }
    val originSongId = currentSong?.id?.takeIf { it.isNotBlank() }
    val originIsLiked = originPlaylistId.isLikedQueuePlaylistId()
    val originPlaylistTitle =
        originPlaylistId?.let {
            if (originIsLiked) likedSongsTitle else uiState.queueTitle?.takeIf { title -> title.isNotBlank() } ?: playlistFallbackTitle
        }
    val originAlbumId = currentSong?.queueAlbumId?.takeIf { it.isNotBlank() }
    val originAlbumTitle =
        originAlbumId?.let {
            currentSong?.album?.takeIf { title -> title.isNotBlank() } ?: uiState.queueTitle?.takeIf { title -> title.isNotBlank() }
        }
    val sourceTitle =
        originPlaylistTitle
            ?: originAlbumTitle
            ?: uiState.queueTitle?.takeIf { it.isNotBlank() }.orEmpty()
    val onSourceClick: (() -> Unit)? =
        when {
            originPlaylistId != null -> {
                {
                    onClose()
                    onNavigateToPlaylist(originPlaylistId, originPlaylistTitle.orEmpty(), originSongId.orEmpty())
                }
            }

            originAlbumId != null -> {
                {
                    onClose()
                    onNavigateToAlbum(originAlbumId)
                }
            }

            else -> {
                null
            }
        }

    var showPlayerMenu by remember { mutableStateOf(false) }
    var showSongDetails by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showShuffleModes by remember(canControlPlayback, shuffleMode != null) { mutableStateOf(false) }
    var announceRepeatChange by remember { mutableStateOf(false) }
    var showDeviceConnectSheet by remember { mutableStateOf(false) }
    val openCastDialog = platform.rememberCastDialogLauncher { showDeviceConnectSheet = true }
    var shareSheetSong by remember { mutableStateOf<SongItem?>(null) }
    var savedInSheetSong by remember { mutableStateOf<SongItem?>(null) }
    val feedbackState = rememberMetrofySwipeFeedback()
    val repeatModeFeedback =
        stringResource(
            when (repeatMode) {
                1 -> Res.string.repeat_mode_one
                2 -> Res.string.repeat_mode_all
                else -> Res.string.repeat_mode_off
            },
        )
    val isSavedInLibrary = rememberIsSongSavedInLibrary(songId = currentSong?.id, isLiked = uiState.isLiked)
    val addedToLikedLabel = stringResource(Res.string.spotify_added_to_liked_songs)
    val changeLabel = stringResource(Res.string.edit)
    val changesSavedLabel = stringResource(Res.string.saved)
    val playPauseFocusRequester = remember { FocusRequester() }
    val artworkOffsetX = remember { Animatable(0f) }
    var pendingSkipSongId by remember { mutableStateOf<String?>(null) }
    val showNextCover by remember(nextArtworkUrl) {
        derivedStateOf { artworkOffsetX.value < -1f && nextArtworkUrl != null }
    }
    val showPreviousCover by remember(previousArtworkUrl) {
        derivedStateOf { artworkOffsetX.value > 1f && previousArtworkUrl != null }
    }
    val density = LocalDensity.current
    val swipeThresholdPx = with(density) { 72.dp.toPx() }
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val validLyrics = remember(uiState.lyrics) { uiState.lyrics.filter { it.text.isNotBlank() } }
    val shouldLoadLyrics = playerContentState.isActive
    LaunchedEffect(
        currentSong?.id,
        shouldLoadLyrics,
        uiState.isLyricsVisible,
        uiState.isSubtitleActive,
        Settings.shared.lyricsFetchProviders,
        Settings.shared.preferWordSyncedLyrics,
    ) {
        if (shouldLoadLyrics && currentSong != null) {
            viewModel.loadLyrics(currentSong)
        }
    }
    val nextLyricsSong = uiState.queueItems.getOrNull(uiState.currentQueueIndex + 1)
    LaunchedEffect(currentSong?.id, nextLyricsSong?.id, shouldLoadLyrics) {
        if (shouldLoadLyrics && nextLyricsSong != null) {
            viewModel.currentPosition
                .map { it >= 30_000L }
                .distinctUntilChanged()
                .collectLatest { shouldPrefetch ->
                    if (shouldPrefetch) {
                        delay(1_000L.milliseconds)
                        viewModel.prefetchLyrics(nextLyricsSong)
                    }
                }
        }
    }
    val currentPositionMs by viewModel.currentPosition.collectWhilePlayerActive(
        contentActive && !uiState.isLyricsVisible && validLyrics.isNotEmpty(),
    )

    SideEffect { onLyricsVisibleChange(uiState.isLyricsVisible) }

    LaunchedEffect(repeatMode) {
        if (announceRepeatChange) {
            announceRepeatChange = false
            feedbackState.show(repeatModeFeedback)
        }
    }

    LaunchedEffect(bottomSheetState.isCollapsed, bottomSheetState.isDismissed) {
        if ((bottomSheetState.isCollapsed || bottomSheetState.isDismissed) && uiState.isFullscreen) {
            viewModel.setFullscreen(false)
        }
    }

    LaunchedEffect(currentSong?.id) {
        pendingSkipSongId = null
        artworkOffsetX.snapTo(0f)
    }

    LaunchedEffect(pendingSkipSongId) {
        val skippedSongId = pendingSkipSongId ?: return@LaunchedEffect
        delay(700L)
        if (currentSong?.id.orEmpty() == skippedSongId) {
            pendingSkipSongId = null
            artworkOffsetX.animateTo(
                targetValue = 0f,
                animationSpec =
                    spring(
                        dampingRatio = 0.88f,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
            )
        }
    }

    LaunchedEffect(requestPlayPauseFocus, contentActive) {
        if (requestPlayPauseFocus && contentActive && canControlPlayback) {
            onPlayPauseFocusRequested()
            runCatching { playPauseFocusRequester.requestFocus() }
        }
    }

    NavigationBackHandler(enabled = contentActive) {
        when {
            showSleepTimerDialog -> showSleepTimerDialog = false
            uiState.isQueueVisible -> viewModel.setQueueVisible(false)
            uiState.isLyricsVisible -> viewModel.setLyricsVisible(false)
            else -> onClose()
        }
    }

    val mainPlayerBody: @Composable (Modifier) -> Unit = { bodyModifier ->
        Column(modifier = bodyModifier) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showCollapseButton) {
                    MetrofyIconButton(
                        icon = MetrofyIcons.ChevronDown,
                        contentDescription = stringResource(Res.string.spotify_collapse_player),
                        onClick = onClose,
                        iconSize = 26.dp,
                    )
                } else {
                    Spacer(Modifier.size(48.dp))
                }
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .then(if (onSourceClick != null) Modifier.clickable(onClick = onSourceClick) else Modifier)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(Res.string.now_playing),
                        color = MetrofyColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                    )
                    if (sourceTitle.isNotBlank()) {
                        Text(
                            text = sourceTitle,
                            color = MetrofyColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                MetrofyIconButton(
                    icon = MetrofyIcons.MoreVert,
                    contentDescription = stringResource(Res.string.more_options),
                    onClick = { showPlayerMenu = true },
                    iconSize = 24.dp,
                )
            }

            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                val coverSize = minOf(maxWidth - 48.dp, maxHeight * 0.84f).coerceAtLeast(0.dp)
                val pageSpacingPx = constraints.maxWidth.toFloat()
                val pageGapPx = with(density) { 24.dp.toPx() }
                val pageStridePx = (pageSpacingPx + pageGapPx).coerceAtLeast(1f)
                AnimatedContent(
                    targetState = uiState.isLyricsVisible,
                    modifier = Modifier.fillMaxSize(),
                    label = "spotifyPlayerLyrics",
                ) { showLyrics ->
                    if (showLyrics) {
                        LyricsViewWithPosition(
                            viewModel = viewModel,
                            lyrics = uiState.lyrics,
                            songwriters = uiState.lyricsSongwriters,
                            agents = uiState.lyricsAgents,
                            provider = uiState.lyricsProvider,
                            timingOffsetMs = uiState.lyricsOffsetMs,
                            onSeek = viewModel::seekToPosition,
                            isLoading = uiState.isLyricsLoading,
                            textColor = MetrofyColors.TextPrimary,
                            isCasting = castState.isConnected,
                            isBuffering = isPlaybackLoading,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .clipToBounds()
                                    .pointerInput(
                                        canControlPlayback,
                                        currentSong?.id,
                                        swipeThresholdPx,
                                        pageStridePx,
                                        canSkipToNext,
                                        canSkipToPrevious,
                                    ) {
                                        if (!canControlPlayback) return@pointerInput
                                        val velocityTracker = VelocityTracker()
                                        var thresholdHapticTriggered = false
                                        detectHorizontalDragGestures(
                                            onDragStart = {
                                                thresholdHapticTriggered = false
                                                velocityTracker.resetTracking()
                                            },
                                            onHorizontalDrag = { change, dragAmount ->
                                                change.consume()
                                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                                val currentOffset = artworkOffsetX.value
                                                val resistedDelta =
                                                    when {
                                                        dragAmount < 0f && !canSkipToNext -> dragAmount * 0.25f
                                                        dragAmount > 0f && !canSkipToPrevious -> dragAmount * 0.25f
                                                        else -> dragAmount
                                                    }
                                                val rawOffset = currentOffset + resistedDelta
                                                val maxRubberBand = swipeThresholdPx * 1.6f
                                                val nextOffset =
                                                    when {
                                                        rawOffset < 0f && !canSkipToNext -> {
                                                            rawOffset.coerceIn(-maxRubberBand, 0f)
                                                        }

                                                        rawOffset > 0f && !canSkipToPrevious -> {
                                                            rawOffset.coerceIn(0f, maxRubberBand)
                                                        }

                                                        else -> {
                                                            rawOffset.coerceIn(-pageStridePx, pageStridePx)
                                                        }
                                                    }
                                                scope.launch { artworkOffsetX.snapTo(nextOffset) }
                                                val canSkipDirection =
                                                    if (nextOffset < 0f) canSkipToNext else canSkipToPrevious
                                                val crossed = canSkipDirection && abs(nextOffset) >= swipeThresholdPx
                                                if (crossed && !thresholdHapticTriggered) {
                                                    thresholdHapticTriggered = true
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                } else if (!crossed) {
                                                    thresholdHapticTriggered = false
                                                }
                                            },
                                            onDragEnd = {
                                                val velocityX = velocityTracker.calculateVelocity().x
                                                val finalOffset = artworkOffsetX.value
                                                val shouldSkipNext =
                                                    (finalOffset <= -swipeThresholdPx || velocityX <= -650f) &&
                                                        canSkipToNext
                                                val shouldSkipPrevious =
                                                    (finalOffset >= swipeThresholdPx || velocityX >= 650f) &&
                                                        canSkipToPrevious
                                                when {
                                                    shouldSkipNext -> {
                                                        scope.launch {
                                                            artworkOffsetX.animateTo(
                                                                targetValue = -pageStridePx,
                                                                animationSpec =
                                                                    spring(
                                                                        dampingRatio = 0.92f,
                                                                        stiffness = Spring.StiffnessMedium,
                                                                    ),
                                                                initialVelocity =
                                                                    velocityX.coerceIn(-pageStridePx * 4f, 0f),
                                                            )
                                                            pendingSkipSongId = currentSong?.id.orEmpty()
                                                            viewModel.next()
                                                        }
                                                    }

                                                    shouldSkipPrevious -> {
                                                        scope.launch {
                                                            artworkOffsetX.animateTo(
                                                                targetValue = pageStridePx,
                                                                animationSpec =
                                                                    spring(
                                                                        dampingRatio = 0.92f,
                                                                        stiffness = Spring.StiffnessMedium,
                                                                    ),
                                                                initialVelocity =
                                                                    velocityX.coerceIn(0f, pageStridePx * 4f),
                                                            )
                                                            pendingSkipSongId = currentSong?.id.orEmpty()
                                                            viewModel.previous()
                                                        }
                                                    }

                                                    else -> {
                                                        scope.launch {
                                                            artworkOffsetX.animateTo(
                                                                targetValue = 0f,
                                                                animationSpec =
                                                                    spring(
                                                                        dampingRatio = 0.88f,
                                                                        stiffness = Spring.StiffnessMediumLow,
                                                                    ),
                                                            )
                                                        }
                                                    }
                                                }
                                            },
                                            onDragCancel = {
                                                scope.launch {
                                                    artworkOffsetX.animateTo(
                                                        targetValue = 0f,
                                                        animationSpec =
                                                            spring(
                                                                dampingRatio = 0.88f,
                                                                stiffness = Spring.StiffnessMediumLow,
                                                            ),
                                                    )
                                                }
                                            },
                                        )
                                    },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (previousArtworkUrl != null && showPreviousCover) {
                                MetrofyArtwork(
                                    url = previousArtworkUrl,
                                    modifier =
                                        Modifier
                                            .size(coverSize)
                                            .graphicsLayer {
                                                val dragX = artworkOffsetX.value
                                                translationX = dragX - pageStridePx
                                                val progress = (dragX / pageStridePx).coerceIn(0f, 1f)
                                                val scale = 0.95f + 0.05f * progress
                                                scaleX = scale
                                                scaleY = scale
                                                alpha = 0.7f + 0.3f * progress
                                            }.shadow(28.dp, RoundedCornerShape(8.dp)),
                                    shape = RoundedCornerShape(8.dp),
                                    contentDescription = previousSong?.title,
                                )
                            }
                            if (nextArtworkUrl != null && showNextCover) {
                                MetrofyArtwork(
                                    url = nextArtworkUrl,
                                    modifier =
                                        Modifier
                                            .size(coverSize)
                                            .graphicsLayer {
                                                val dragX = artworkOffsetX.value
                                                translationX = dragX + pageStridePx
                                                val progress = (-dragX / pageStridePx).coerceIn(0f, 1f)
                                                val scale = 0.95f + 0.05f * progress
                                                scaleX = scale
                                                scaleY = scale
                                                alpha = 0.7f + 0.3f * progress
                                            }.shadow(28.dp, RoundedCornerShape(8.dp)),
                                    shape = RoundedCornerShape(8.dp),
                                    contentDescription = nextSong?.title,
                                )
                            }
                            MetrofyArtwork(
                                url = artworkUrl,
                                modifier =
                                    Modifier
                                        .size(coverSize)
                                        .graphicsLayer {
                                            val dragX = artworkOffsetX.value
                                            translationX = dragX
                                            val fraction = (abs(dragX) / pageStridePx).coerceIn(0f, 1f)
                                            scaleX = 1f - 0.04f * fraction
                                            scaleY = 1f - 0.04f * fraction
                                        }.shadow(28.dp, RoundedCornerShape(8.dp)),
                                shape = RoundedCornerShape(8.dp),
                                contentDescription = currentSong?.title,
                            )
                        }
                    }
                }
            }

            if (currentSong != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentSong.title,
                            color = MetrofyColors.TextPrimary,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.5).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val artistNames = currentSong.artists.displayNames()
                        val artistId = currentSong.artists.firstOrNull { !it.id.isNullOrBlank() }?.id
                        if (currentSong.isExplicit || artistNames.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (currentSong.isExplicit) {
                                    MetrofyExplicitBadge()
                                }
                                if (artistNames.isNotBlank()) {
                                    Text(
                                        text = artistNames,
                                        color = MetrofyColors.TextSecondary,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier =
                                            if (artistId != null) {
                                                Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .clickable { onNavigateToArtist(artistId) }
                                            } else {
                                                Modifier
                                            },
                                    )
                                }
                            }
                        }
                    }
                    MetrofySaveToggleButton(
                        isSaved = isSavedInLibrary,
                        onClick = {
                            val songItem = currentSong.toSongItem()
                            if (isSavedInLibrary) {
                                savedInSheetSong = songItem
                            } else {
                                viewModel.toggleLike()
                                feedbackState.show(
                                    text = addedToLikedLabel,
                                    actionLabel = changeLabel,
                                    onAction = { savedInSheetSong = songItem },
                                )
                            }
                        },
                        circleSize = 26.dp,
                        iconSize = 17.dp,
                        touchTargetSize = 40.dp,
                    )
                }
            }

            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                PlayerProgressSlider(
                    viewModel = viewModel,
                    duration = duration,
                    isPlaying = isPlaying,
                    textBackgroundColor = MetrofyColors.TextSecondary,
                    canSeek = canControlPlayback,
                    isCasting = false,
                    songId = currentSong?.id,
                    showTimers = true,
                    timerTextStyle = MaterialTheme.typography.labelSmall,
                    isLive = uiState.isLive,
                    useSpotifyColors = true,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .combinedClickable(
                                    role = Role.Button,
                                    enabled = canControlPlayback,
                                    onClick = viewModel::toggleShuffle,
                                    onLongClickLabel = if (shuffleMode != null) stringResource(Res.string.shuffle_mode_title) else null,
                                    onLongClick = if (shuffleMode != null) ({ showShuffleModes = true }) else null,
                                ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MetrofyIcons.Shuffle,
                            contentDescription = stringResource(Res.string.shuffle),
                            tint = if (uiState.isShuffleOn) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    MetrofyActiveDot(visible = uiState.isShuffleOn)
                }
                MetrofyIconButton(
                    icon = MetrofyIcons.SkipPrevious,
                    contentDescription = stringResource(Res.string.previous),
                    onClick = viewModel::previous,
                    enabled = canControlPlayback,
                    iconSize = 34.dp,
                )
                MetrofyCircleButton(
                    icon = if (isPlaying) MetrofyIcons.Pause else MetrofyIcons.Play,
                    contentDescription = stringResource(if (isPlaying) Res.string.pause else Res.string.play),
                    onClick = viewModel::togglePlayPause,
                    modifier = Modifier.focusRequester(playPauseFocusRequester),
                    background = Color.White,
                    tint = MetrofyColors.OnAccent,
                    size = 64.dp,
                    iconSize = 30.dp,
                    enabled = canControlPlayback,
                )
                MetrofyIconButton(
                    icon = MetrofyIcons.SkipNext,
                    contentDescription = stringResource(Res.string.next),
                    onClick = viewModel::next,
                    enabled = canControlPlayback,
                    iconSize = 34.dp,
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    MetrofyIconButton(
                        icon = if (repeatMode == 1) MetrofyIcons.RepeatOne else MetrofyIcons.Repeat,
                        contentDescription =
                            stringResource(
                                when (repeatMode) {
                                    1 -> Res.string.repeat_mode_one
                                    2 -> Res.string.repeat_mode_all
                                    else -> Res.string.repeat_mode_off
                                },
                            ),
                        onClick = {
                            announceRepeatChange = true
                            viewModel.toggleRepeat()
                        },
                        tint = if (repeatMode != 0) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                        enabled = canControlPlayback,
                        iconSize = 24.dp,
                    )
                    MetrofyActiveDot(visible = repeatMode != 0)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val showCastButton = !isGuest && platform.supportsCasting && Settings.shared.isPlayerCastButtonVisible
                if (showCastButton) {
                    MetrofyIconButton(
                        icon = MetrofyIcons.ConnectDevices,
                        contentDescription = stringResource(Res.string.cast),
                        onClick = openCastDialog,
                        tint = if (castState.isConnected) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                        iconSize = 24.dp,
                    )
                } else {
                    Spacer(Modifier.size(48.dp))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MetrofyIconButton(
                        icon = MetrofyIcons.SleepTimer,
                        contentDescription = stringResource(Res.string.sleep_timer),
                        onClick = { showSleepTimerDialog = true },
                        tint = if (sleepTimerState.isActive) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                        enabled = canControlPlayback && playerConnection != null,
                        iconSize = 22.dp,
                    )
                    MetrofyIconButton(
                        icon = MetrofyIcons.Share,
                        contentDescription = stringResource(Res.string.share),
                        onClick = { shareSheetSong = currentSong?.toSongItem() },
                        tint = MetrofyColors.TextPrimary,
                        iconSize = 22.dp,
                    )
                    MetrofyIconButton(
                        icon = MetrofyIcons.Queue,
                        contentDescription = stringResource(Res.string.queue),
                        onClick = { viewModel.setQueueVisible(!uiState.isQueueVisible) },
                        tint = if (uiState.isQueueVisible) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                        iconSize = 22.dp,
                    )
                }
            }
        }
    }

    CompositionLocalProvider(
        LocalPlayerContentActive provides contentActive,
        LocalPlayerPositionActive provides (playerContentState.isPositionActive && !uiState.isQueueVisible),
    ) {
        Box(
            modifier =
                modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(headerColors)),
        ) {
            if (uiState.isLyricsVisible) {
                mainPlayerBody(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing))
            } else {
                BoxWithConstraints(
                    modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
                ) {
                    val viewportHeight = maxHeight
                    val mainSectionHeight = if (viewportHeight >= 640.dp) viewportHeight - 44.dp else viewportHeight
                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                    ) {
                        mainPlayerBody(Modifier.fillMaxWidth().height(mainSectionHeight))
                        MetrofyLyricsPreviewCard(
                            lyrics = validLyrics,
                            currentPositionMs = currentPositionMs + uiState.lyricsOffsetMs,
                            seedColor = artworkSeedColor,
                            onExpand = { viewModel.setLyricsVisible(true) },
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                        )
                    }
                }
            }

            if (uiState.isQueueVisible) {
                QueueScreen(
                    onClose = { viewModel.setQueueVisible(false) },
                    onNavigateToAlbum = { albumId ->
                        viewModel.setQueueVisible(false)
                        onNavigateToAlbum(albumId)
                    },
                    onNavigateToArtist = { artistId ->
                        viewModel.setQueueVisible(false)
                        onNavigateToArtist(artistId)
                    },
                    onNavigateToListenTogether = {
                        viewModel.setQueueVisible(false)
                        onNavigateToListenTogether()
                    },
                    viewModel = viewModel,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            PopupVisibility(visible = showPlayerMenu) {
                val repeatStateDescription =
                    stringResource(
                        when (repeatMode) {
                            1 -> Res.string.repeat_mode_one
                            2 -> Res.string.repeat_mode_all
                            else -> Res.string.repeat_mode_off
                        },
                    )
                val openShare: () -> Unit = {
                    showPlayerMenu = false
                    shareSheetSong = currentSong?.toSongItem()
                }
                CompositionLocalProvider(LocalMetrofyShareSong provides openShare) {
                    platform.PlayerMenu(
                        viewModel = viewModel,
                        hasSleepTimerButton = true,
                        onDismiss = { showPlayerMenu = false },
                        onNavigateToAlbum = onNavigateToAlbum,
                        onNavigateToArtist = onNavigateToArtist,
                        onNavigateToListenTogether = onNavigateToListenTogether,
                        onShowSongDetails = {
                            showPlayerMenu = false
                            showSongDetails = true
                        },
                        extraActions =
                            listOf(
                                PlayerMenuAction(
                                    icon = if (repeatMode == 1) MetrofyIcons.RepeatOne else MetrofyIcons.Repeat,
                                    title = stringResource(Res.string.repeat),
                                    description = repeatStateDescription,
                                    enabled = canControlPlayback,
                                    selected = repeatMode != 0,
                                    onClick = {
                                        announceRepeatChange = true
                                        viewModel.toggleRepeat()
                                    },
                                ),
                                PlayerMenuAction(
                                    icon = if (uiState.isLyricsVisible) MetrolistIcons.Filled.Lyrics else MetrolistIcons.Outlined.Lyrics,
                                    title = stringResource(Res.string.lyrics),
                                    selected = uiState.isLyricsVisible,
                                    onClick = {
                                        showPlayerMenu = false
                                        viewModel.setLyricsVisible(!uiState.isLyricsVisible)
                                    },
                                ),
                            ),
                    )
                }
            }

            PopupVisibility(visible = showSongDetails) {
                platform.SongDetailsSheet(
                    viewModel = viewModel,
                    onDismiss = { showSongDetails = false },
                )
            }

            PopupVisibility(visible = showSleepTimerDialog) {
                MetrofySleepTimerSheet(
                    state = sleepTimerState,
                    onDismiss = { showSleepTimerDialog = false },
                    onStart = { durationMs, fadeOut, finishCurrentSong ->
                        playerConnection?.startSleepTimer(durationMs, fadeOut, finishCurrentSong)
                    },
                    onStopAfterCurrentSong = { fadeOut -> playerConnection?.stopAfterCurrentSong(fadeOut) },
                    onStopAtEndOfPlaylist = { fadeOut -> playerConnection?.stopAtEndOfPlaylist(fadeOut) },
                    onCancelTimer = { playerConnection?.cancelSleepTimer() },
                )
            }

            if (showDeviceConnectSheet) {
                platform.DeviceConnectSheet(
                    onDismiss = { showDeviceConnectSheet = false },
                    onNavigateToIntegrations = {
                        showDeviceConnectSheet = false
                        onNavigateToIntegrations()
                    },
                )
            }

            if (showShuffleModes && canControlPlayback && shuffleControls != null && shuffleMode != null) {
                MetrofyShuffleModeSheet(
                    selected = shuffleMode,
                    onSelect = shuffleControls::setShuffleMode,
                    onDismiss = { showShuffleModes = false },
                )
            }

            MetrofySwipeFeedbackBanner(
                state = feedbackState,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(bottom = 16.dp),
            )

            shareSheetSong?.let { song ->
                MetrofyShareSheet(
                    song = song,
                    lyrics = if (currentSong?.id == song.id) uiState.lyrics else emptyList(),
                    onDismiss = { shareSheetSong = null },
                    onCopyLink = { viewModel.copySongLink(song) != null },
                    onShareText = viewModel::shareText,
                )
            }
            savedInSheetSong?.let { sheetSong ->
                MetrofySavedInSheet(
                    song = sheetSong,
                    onDismiss = { savedInSheetSong = null },
                    onSaved = { feedbackState.show(changesSavedLabel) },
                )
            }
        }
    }
}

@Composable
private fun MetrofyLyricsPreviewCard(
    lyrics: List<LyricsEntry>,
    currentPositionMs: Long,
    seedColor: Color,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardColor = remember(seedColor) { lerp(seedColor, Color.Black, 0.28f) }
    val previewLines =
        remember(lyrics, currentPositionMs) {
            if (lyrics.isEmpty()) {
                emptyList()
            } else {
                val hasTimestamps = lyrics.any { it.time > 0L }
                val activeIndex =
                    if (hasTimestamps) {
                        lyrics.indexOfLast { it.time <= currentPositionMs }.coerceAtLeast(0)
                    } else {
                        0
                    }
                lyrics.drop(activeIndex).take(4)
            }
        }

    Surface(
        modifier = modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onExpand),
        shape = RoundedCornerShape(16.dp),
        color = cardColor,
        contentColor = MetrofyColors.TextPrimary,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(Res.string.lyrics),
                    color = MetrofyColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    onClick = onExpand,
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.28f),
                    contentColor = MetrofyColors.TextPrimary,
                    modifier = Modifier.size(32.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = MetrofyIcons.ExpandLyrics,
                            contentDescription = stringResource(Res.string.spotify_expand_lyrics),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            if (previewLines.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    previewLines.forEachIndexed { index, entry ->
                        Text(
                            text = entry.text,
                            color =
                                if (index == 0) {
                                    MetrofyColors.TextPrimary
                                } else {
                                    MetrofyColors.TextPrimary.copy(alpha = 0.72f)
                                },
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 25.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(Res.string.show_lyrics),
                    color = MetrofyColors.TextPrimary.copy(alpha = 0.82f),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
