/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.shared.ui.metrofy

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.action_download
import com.metrolist.shared.generated.resources.action_like
import com.metrolist.shared.generated.resources.add_to_playlist
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.delete
import com.metrolist.shared.generated.resources.deselect_all
import com.metrolist.shared.generated.resources.hours
import com.metrolist.shared.generated.resources.lock_queue
import com.metrolist.shared.generated.resources.minutes
import com.metrolist.shared.generated.resources.more_actions
import com.metrolist.shared.generated.resources.more_options
import com.metrolist.shared.generated.resources.n_selected
import com.metrolist.shared.generated.resources.now_playing
import com.metrolist.shared.generated.resources.pause
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.play_next
import com.metrolist.shared.generated.resources.queue
import com.metrolist.shared.generated.resources.queue_loading
import com.metrolist.shared.generated.resources.queue_move
import com.metrolist.shared.generated.resources.remove
import com.metrolist.shared.generated.resources.repeat
import com.metrolist.shared.generated.resources.repeat_mode_all
import com.metrolist.shared.generated.resources.repeat_mode_off
import com.metrolist.shared.generated.resources.repeat_mode_one
import com.metrolist.shared.generated.resources.select_all
import com.metrolist.shared.generated.resources.shuffle
import com.metrolist.shared.generated.resources.shuffle_mode_less_repeat
import com.metrolist.shared.generated.resources.shuffle_mode_off
import com.metrolist.shared.generated.resources.shuffle_mode_smart
import com.metrolist.shared.generated.resources.shuffle_mode_standard
import com.metrolist.shared.generated.resources.shuffle_mode_title
import com.metrolist.shared.generated.resources.shuffle_reshuffle
import com.metrolist.shared.generated.resources.sleep_timer
import com.metrolist.shared.generated.resources.sleep_timer_cancel
import com.metrolist.shared.generated.resources.sleep_timer_end_of_playlist
import com.metrolist.shared.generated.resources.sleep_timer_end_of_song
import com.metrolist.shared.generated.resources.sleep_timer_remaining
import com.metrolist.shared.generated.resources.suggested_tracks
import com.metrolist.shared.generated.resources.unlock_queue
import com.metrolist.shared.generated.resources.up_next
import com.metrolist.shared.model.RadioQueueChip
import com.metrolist.shared.playback.LocalPlayerSession
import com.metrolist.shared.playback.ShuffleMode
import com.metrolist.shared.playback.ShuffleModeControls
import com.metrolist.shared.playback.SleepTimerState
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.components.ChipShelf
import com.metrolist.shared.ui.components.ContainedLoadingIndicator
import com.metrolist.shared.ui.components.formatSleepTimerRemaining
import com.metrolist.shared.ui.haptics.HapticEvent
import com.metrolist.shared.ui.haptics.rememberMetrolistHaptics
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.menu.cursorContextMenu
import com.metrolist.shared.ui.menu.rememberCursorContextMenuState
import com.metrolist.shared.ui.navigation.NavigationBackHandler
import com.metrolist.shared.ui.player.ManualQueueBadge
import com.metrolist.shared.ui.player.QueueEvent
import com.metrolist.shared.ui.player.QueueScreenState
import com.metrolist.shared.ui.player.QueueTrack
import com.metrolist.shared.ui.player.collectWhilePlayerActive
import com.metrolist.shared.ui.player.sleepTimerContentDescription
import com.metrolist.shared.ui.utils.DragScrollableColumn
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlin.math.abs

private val queueSheetShape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
private val queueArtworkShape = RoundedCornerShape(4.dp)
private val QUEUE_SWIPE_THRESHOLD = 68.dp
private val QUEUE_SWIPE_MAX_DRAG = 116.dp
private val QUEUE_SWIPE_ACTION_ICON_SIZE = 24.dp
private val QUEUE_SWIPE_ICON_EDGE_ANCHOR = 24.dp
private const val QUEUE_SWIPE_RUBBER_BAND = 0.28f
private val QUEUE_SWIPE_SURFACE = Color(0xFF282828)
private val QUEUE_SWIPE_ICON_IDLE_TINT = Color(0xFFFFFFFF)

@Composable
fun MetrofyQueueSheet(
    state: QueueScreenState,
    onEvent: (QueueEvent) -> Unit,
    onDismiss: () -> Unit,
    canControlPlayback: Boolean,
    reorderEnabled: Boolean,
    listState: LazyListState,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    modifier: Modifier = Modifier,
    backHandlerEnabled: Boolean = true,
    handleDismissalBack: Boolean = true,
    onShowSleepTimer: (() -> Unit)? = null,
) {
    val hapticManager = rememberMetrolistHaptics()
    val playerSession = LocalPlayerSession.current
    val shuffleControls = playerSession as? ShuffleModeControls
    val shuffleMode = shuffleControls?.shuffleMode?.collectWhilePlayerActive()?.value
    val sleepTimerState by playerSession?.sleepTimerState?.collectWhilePlayerActive()
        ?: remember { mutableStateOf(SleepTimerState()) }
    var showSleepTimer by remember { mutableStateOf(false) }
    var showQueueOptions by remember { mutableStateOf(false) }
    var showShuffleModes by remember(canControlPlayback, shuffleMode != null) { mutableStateOf(false) }
    var isQueueLocked by remember { mutableStateOf(Settings.shared.isQueueLocked) }
    val isUnlocked = !isQueueLocked
    val hasSelection = state.selectedEntryKeys.isNotEmpty()
    val canSelect = isUnlocked && canControlPlayback
    val externalSleepTimer = onShowSleepTimer != null
    var announceRepeatChange by remember { mutableStateOf(false) }

    val currentTrack =
        remember(state.tracks, state.suggestedTracks, state.currentEntryKey) {
            state.tracks.firstOrNull { it.entryKey == state.currentEntryKey }
                ?: state.suggestedTracks.firstOrNull { it.entryKey == state.currentEntryKey }
        }
    val upcomingTracks =
        remember(state.tracks, state.currentEntryKey) {
            val currentIndex = state.tracks.indexOfFirst { it.entryKey == state.currentEntryKey }
            if (currentIndex >= 0) state.tracks.drop(currentIndex + 1) else state.tracks
        }
    val selectableKeys = remember(upcomingTracks) { upcomingTracks.filter { it.canRemove }.map(QueueTrack::entryKey) }
    val allSelected = selectableKeys.isNotEmpty() && selectableKeys.all { it in state.selectedEntryKeys }
    val allTracks = remember(state.tracks, state.suggestedTracks) { state.tracks + state.suggestedTracks }
    val canReorder = isUnlocked && canControlPlayback && reorderEnabled
    val navigationBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val timerOpen = !externalSleepTimer && showSleepTimer && playerSession != null
    val swipeFeedback = rememberMetrofySwipeFeedback()
    val playNextLabel = stringResource(Res.string.play_next)
    val repeatModeLabel =
        stringResource(
            when (state.repeatMode) {
                1 -> Res.string.repeat_mode_one
                2 -> Res.string.repeat_mode_all
                else -> Res.string.repeat_mode_off
            },
        )

    LaunchedEffect(listState) {
        listState.scrollToItem(0)
    }

    LaunchedEffect(Settings.shared.isQueueLocked) {
        isQueueLocked = Settings.shared.isQueueLocked
    }

    LaunchedEffect(canSelect) {
        if (!canSelect && hasSelection) onEvent(QueueEvent.ClearSelection)
    }

    LaunchedEffect(state.repeatMode) {
        if (announceRepeatChange) {
            announceRepeatChange = false
            swipeFeedback.show(repeatModeLabel)
        }
    }

    NavigationBackHandler(
        enabled = backHandlerEnabled && (showQueueOptions || showShuffleModes || timerOpen || hasSelection || handleDismissalBack),
    ) {
        when {
            showQueueOptions -> showQueueOptions = false
            showShuffleModes -> showShuffleModes = false
            hasSelection -> onEvent(QueueEvent.ClearSelection)
            timerOpen -> showSleepTimer = false
            else -> onDismiss()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (timerOpen && playerSession != null) {
            MetrofySleepTimerSheet(
                state = sleepTimerState,
                onDismiss = { showSleepTimer = false },
                onStart = playerSession::startSleepTimer,
                onStopAfterCurrentSong = playerSession::stopAfterCurrentSong,
                onStopAtEndOfPlaylist = playerSession::stopAtEndOfPlaylist,
                onCancelTimer = playerSession::cancelSleepTimer,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier =
                    Modifier
                        .matchParentSize()
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onEvent(QueueEvent.Dismiss) },
                        ),
            )

            Surface(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.62f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                shape = queueSheetShape,
                color = MetrofyColors.SheetBackground,
                contentColor = MetrofyColors.TextPrimary,
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(
                                WindowInsets.safeDrawing.only(
                                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                                ),
                            ),
                ) {
                    MetrofyQueueSheetHandle()

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text =
                                    if (hasSelection) {
                                        pluralStringResource(
                                            Res.plurals.n_selected,
                                            state.selectedEntryKeys.size,
                                            state.selectedEntryKeys.size,
                                        )
                                    } else {
                                        stringResource(Res.string.queue)
                                    },
                                color = MetrofyColors.TextPrimary,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.4).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val originName = state.playlist?.name?.takeIf { it.isNotBlank() }
                            if (!hasSelection && originName != null) {
                                Text(
                                    text = listOf(stringResource(Res.string.now_playing), originName).joinToString(" "),
                                    color = MetrofyColors.TextSecondary,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                        if (hasSelection) {
                            TextButton(
                                onClick = { onEvent(if (allSelected) QueueEvent.ClearSelection else QueueEvent.SelectAll) },
                                enabled = canControlPlayback && selectableKeys.isNotEmpty(),
                            ) {
                                Text(
                                    text = stringResource(if (allSelected) Res.string.deselect_all else Res.string.select_all),
                                    color = MetrofyColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                            }
                            MetrofyIconButton(
                                icon = MetrofyIcons.Close,
                                contentDescription = stringResource(Res.string.cancel),
                                onClick = { onEvent(QueueEvent.ClearSelection) },
                                tint = MetrofyColors.TextPrimary,
                                iconSize = 22.dp,
                            )
                        } else {
                            MetrofyIconButton(
                                icon = MetrolistIcons.Outlined.Tune,
                                contentDescription = stringResource(Res.string.more_actions),
                                onClick = { showQueueOptions = true },
                                tint = MetrofyColors.TextSecondary,
                                iconSize = 22.dp,
                            )
                        }
                    }

                    if (hasSelection) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            val firstSelected =
                                state.tracks.firstOrNull { it.entryKey in state.selectedEntryKeys }
                            MetrofyIconButton(
                                icon = MetrolistIcons.Rounded.PlayArrow,
                                contentDescription = stringResource(Res.string.play),
                                onClick = { firstSelected?.let { onEvent(QueueEvent.PlayTrack(it.entryKey)) } },
                                enabled = canControlPlayback && firstSelected != null,
                                iconSize = 24.dp,
                            )
                            MetrofyIconButton(
                                icon = MetrolistIcons.AutoMirrored.Outlined.PlaylistAdd,
                                contentDescription = stringResource(Res.string.add_to_playlist),
                                onClick = { onEvent(QueueEvent.AddSelectedToPlaylist) },
                                iconSize = 24.dp,
                            )
                            MetrofyIconButton(
                                icon = MetrolistIcons.Outlined.Download,
                                contentDescription = stringResource(Res.string.action_download),
                                onClick = { onEvent(QueueEvent.DownloadSelected) },
                                iconSize = 24.dp,
                            )
                            MetrofyIconButton(
                                icon = MetrolistIcons.Rounded.FavoriteBorder,
                                contentDescription = stringResource(Res.string.action_like),
                                onClick = { onEvent(QueueEvent.LikeSelected) },
                                iconSize = 24.dp,
                            )
                            MetrofyIconButton(
                                icon = MetrolistIcons.Outlined.Delete,
                                contentDescription = stringResource(Res.string.delete),
                                onClick = { onEvent(QueueEvent.DeleteSelected) },
                                enabled = canControlPlayback && state.tracks.any { it.canRemove && it.entryKey in state.selectedEntryKeys },
                                iconSize = 24.dp,
                            )
                        }
                    }

                    if (state.chips.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        ChipShelf(
                            options = state.chips,
                            selectedOption = state.chips.firstOrNull(RadioQueueChip::isSelected),
                            onSelectionChange = { chip -> chip?.let { onEvent(QueueEvent.SelectChip(it.id)) } },
                            label = { chip -> chip.title },
                            selectionRequired = true,
                        )
                    }

                    if (currentTrack != null) {
                        MetrofyCurrentTrackRow(
                            track = currentTrack,
                            isPlaying = state.isPlaying,
                            canControlPlayback = canControlPlayback,
                            onTogglePlayPause = { onEvent(QueueEvent.TogglePlayPause) },
                            onOpenMenu = { onEvent(QueueEvent.OpenTrackMenu(currentTrack.entryKey)) },
                        )
                    }

                    if (upcomingTracks.isNotEmpty()) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (state.isShuffleOn) {
                                Icon(
                                    imageVector = MetrofyIcons.Shuffle,
                                    contentDescription = null,
                                    tint = MetrofyColors.TextSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Text(
                                text = stringResource(if (state.isShuffleOn) Res.string.shuffle else Res.string.up_next),
                                color = MetrofyColors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    val currentAllTracks by rememberUpdatedState(allTracks)
                    val currentTracks by rememberUpdatedState(state.tracks)
                    val currentIsUnlocked by rememberUpdatedState(isUnlocked)
                    val currentOnEvent by rememberUpdatedState(onEvent)
                    val reorderableState =
                        rememberReorderableLazyListState(listState) { from, to ->
                            val fromTrack = currentAllTracks.firstOrNull { it.uniqueKey == from.key }
                            val toTrack = currentTracks.firstOrNull { it.uniqueKey == to.key }
                            if (currentIsUnlocked && fromTrack != null && toTrack != null) {
                                // Keep the viewport at its current index and offset while row keys move.
                                listState.requestScrollToItem(
                                    listState.firstVisibleItemIndex,
                                    listState.firstVisibleItemScrollOffset,
                                )
                                hapticManager.perform(HapticEvent.DRAG_SNAP)
                                currentOnEvent(QueueEvent.ReorderTrack(fromTrack.entryKey, toTrack.entryKey))
                            }
                        }
                    val isDragging = reorderableState.isAnyItemDragging
                    LaunchedEffect(isDragging) {
                        if (!isDragging) onEvent(QueueEvent.CommitReorder)
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        if (upcomingTracks.isEmpty() && state.suggestedTracks.isEmpty() && currentTrack == null) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                if (state.isQueueLoading) {
                                    ContainedLoadingIndicator(
                                        Modifier.size(24.dp),
                                        label = stringResource(Res.string.queue_loading),
                                    )
                                }
                            }
                        } else {
                            DragScrollableColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(bottom = 8.dp),
                            ) {
                                itemsIndexed(
                                    items = upcomingTracks,
                                    key = { _, item -> item.uniqueKey },
                                    contentType = { _, _ -> "spotify-queue-track" },
                                ) { upcomingIndex, track ->
                                    val firstUpcoming = upcomingTracks.firstOrNull()
                                    ReorderableItem(
                                        state = reorderableState,
                                        key = track.uniqueKey,
                                        enabled = canReorder && track.canRemove,
                                    ) { itemDragging ->
                                        val dragModifier =
                                            if (canReorder && track.canRemove) {
                                                Modifier.draggableHandle(
                                                    enabled = canReorder,
                                                    onDragStarted = {
                                                        hapticManager.perform(HapticEvent.DRAG_START)
                                                    },
                                                )
                                            } else {
                                                Modifier
                                            }
                                        val swipeUnlocked =
                                            isUnlocked &&
                                                canControlPlayback &&
                                                state.selectedEntryKeys.isEmpty() &&
                                                !isDragging &&
                                                !itemDragging
                                        val canSwipeNext =
                                            swipeUnlocked &&
                                                reorderEnabled &&
                                                track.canRemove &&
                                                upcomingIndex > 0 &&
                                                firstUpcoming != null &&
                                                firstUpcoming.entryKey != track.entryKey
                                        MetrofyQueueTrackRow(
                                            track = track,
                                            canControlPlayback = canControlPlayback,
                                            showDragHandle = canReorder && track.canRemove,
                                            dragHandleModifier = dragModifier,
                                            onClick = { onEvent(QueueEvent.PlayTrack(track.entryKey)) },
                                            onOpenMenu = { onEvent(QueueEvent.OpenTrackMenu(track.entryKey)) },
                                            selectionEnabled = canSelect && track.canRemove,
                                            isSelected = track.entryKey in state.selectedEntryKeys,
                                            onToggleSelection = {
                                                onEvent(
                                                    if (track.entryKey in state.selectedEntryKeys) {
                                                        QueueEvent.DeselectTrack(track.entryKey)
                                                    } else {
                                                        QueueEvent.SelectTrack(track.entryKey)
                                                    },
                                                )
                                            },
                                            isDragging = itemDragging,
                                            swipeEnabled = swipeUnlocked,
                                            allowSwipeRight = canSwipeNext,
                                            allowSwipeLeft = swipeUnlocked && track.canRemove,
                                            onSwipeRight = {
                                                if (firstUpcoming != null && firstUpcoming.entryKey != track.entryKey) {
                                                    onEvent(QueueEvent.ReorderTrack(track.entryKey, firstUpcoming.entryKey))
                                                    onEvent(QueueEvent.CommitReorder)
                                                    hapticManager.perform(HapticEvent.CONFIRM)
                                                    swipeFeedback.show(playNextLabel)
                                                }
                                            },
                                            onSwipeLeft = {
                                                onEvent(QueueEvent.RemoveTrack(track.entryKey))
                                                hapticManager.perform(HapticEvent.CONFIRM)
                                            },
                                        )
                                    }
                                }
                                if (state.suggestedTracks.isNotEmpty()) {
                                    item(key = "spotify-queue-suggested-heading", contentType = "heading") {
                                        Text(
                                            text = stringResource(Res.string.suggested_tracks),
                                            color = MetrofyColors.TextSecondary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier =
                                                Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 4.dp),
                                        )
                                    }
                                    items(
                                        items = state.suggestedTracks,
                                        key = { it.uniqueKey },
                                        contentType = { "spotify-queue-suggested-track" },
                                    ) { track ->
                                        MetrofyQueueTrackRow(
                                            track = track,
                                            canControlPlayback = canControlPlayback,
                                            showDragHandle = false,
                                            dragHandleModifier = Modifier,
                                            onClick = { onEvent(QueueEvent.PlayTrack(track.entryKey)) },
                                            onOpenMenu = { onEvent(QueueEvent.OpenTrackMenu(track.entryKey)) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    MetrofyQueueFooter(
                        isShuffleOn = state.isShuffleOn,
                        repeatMode = state.repeatMode,
                        sleepTimerState = sleepTimerState,
                        canControlPlayback = canControlPlayback,
                        canReshuffle = isUnlocked && upcomingTracks.count { !it.isSmartShuffle } > 1,
                        timerEnabled = playerSession != null || externalSleepTimer,
                        onToggleShuffle = { onEvent(QueueEvent.ToggleShuffle) },
                        onReshuffle = if (shuffleMode != null) shuffleControls::reshuffleQueue else null,
                        onCycleRepeat = {
                            announceRepeatChange = true
                            onEvent(QueueEvent.CycleRepeat)
                        },
                        onShowSleepTimer = {
                            val callback = onShowSleepTimer
                            if (callback != null) {
                                callback()
                            } else if (playerSession != null) {
                                showSleepTimer = true
                            }
                        },
                    )
                }
            }

            if (showQueueOptions) {
                MetrofyQueueOptionsSheet(
                    repeatMode = state.repeatMode,
                    isShuffleOn = state.isShuffleOn,
                    shuffleMode = shuffleMode,
                    isQueueLocked = isQueueLocked,
                    sleepTimerState = sleepTimerState,
                    canControlPlayback = canControlPlayback,
                    onCycleRepeat = {
                        announceRepeatChange = true
                        onEvent(QueueEvent.CycleRepeat)
                    },
                    onToggleShuffle = { onEvent(QueueEvent.ToggleShuffle) },
                    onOpenShuffleModes = {
                        showQueueOptions = false
                        showShuffleModes = true
                    },
                    onToggleQueueLock = {
                        val nextLocked = !isQueueLocked
                        isQueueLocked = nextLocked
                        Settings.shared.isQueueLocked = nextLocked
                        if (nextLocked) onEvent(QueueEvent.ClearSelection)
                    },
                    onShowSleepTimer = {
                        showQueueOptions = false
                        val callback = onShowSleepTimer
                        if (callback != null) {
                            callback()
                        } else if (playerSession != null) {
                            showSleepTimer = true
                        }
                    },
                    onDismiss = { showQueueOptions = false },
                )
            }

            if (showShuffleModes && canControlPlayback && shuffleMode != null) {
                MetrofyShuffleModeSheet(
                    selected = shuffleMode,
                    onSelect = shuffleControls::setShuffleMode,
                    onDismiss = { showShuffleModes = false },
                )
            }

            MetrofySwipeFeedbackBanner(
                state = swipeFeedback,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 86.dp + navigationBarBottomPadding),
            )

            SnackbarHost(
                hostState = snackbarHostState,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 84.dp + navigationBarBottomPadding),
            )
        }
    }
}

@Composable
private fun MetrofyQueueSheetHandle() {
    Box(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp),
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
}

@Composable
private fun MetrofyCurrentTrackRow(
    track: QueueTrack,
    isPlaying: Boolean,
    canControlPlayback: Boolean,
    onTogglePlayPause: () -> Unit,
    onOpenMenu: () -> Unit,
) {
    val contextMenu = rememberCursorContextMenuState()
    LaunchedEffect(contextMenu.expanded) {
        if (contextMenu.expanded) {
            onOpenMenu()
            contextMenu.dismiss()
        }
    }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .cursorContextMenu(contextMenu)
                .combinedClickable(
                    onClick = { if (canControlPlayback) onTogglePlayPause() },
                    onLongClickLabel = stringResource(Res.string.more_options),
                    onLongClick = onOpenMenu,
                ).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MetrofyArtwork(
            url = track.thumbnailUrl,
            modifier = Modifier.size(56.dp),
            shape = queueArtworkShape,
            contentDescription = track.title,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MetrofyNowPlayingBars(
                    isPlaying = isPlaying,
                    color = MetrofyColors.Accent,
                )
                Text(
                    text = track.title,
                    color = if (isPlaying) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (track.isAddedManually) ManualQueueBadge(MetrofyColors.Accent)
                if (track.isSmartShuffle) SmartShuffleBadge()
                if (track.isExplicit) MetrofyExplicitBadge()
                Text(
                    text = track.artist,
                    color = MetrofyColors.TextSecondary,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        MetrofyCircleButton(
            icon = if (isPlaying) MetrofyIcons.Pause else MetrofyIcons.Play,
            contentDescription = stringResource(if (isPlaying) Res.string.pause else Res.string.play),
            onClick = onTogglePlayPause,
            background = Color.White,
            tint = MetrofyColors.OnAccent,
            size = 40.dp,
            iconSize = 20.dp,
            enabled = canControlPlayback,
        )
    }
}

@Composable
private fun MetrofyQueueTrackRow(
    track: QueueTrack,
    canControlPlayback: Boolean,
    showDragHandle: Boolean,
    dragHandleModifier: Modifier,
    onClick: () -> Unit,
    onOpenMenu: () -> Unit,
    modifier: Modifier = Modifier,
    selectionEnabled: Boolean = false,
    isSelected: Boolean = false,
    onToggleSelection: () -> Unit = {},
    isDragging: Boolean = false,
    swipeEnabled: Boolean = false,
    allowSwipeRight: Boolean = false,
    allowSwipeLeft: Boolean = false,
    onSwipeRight: () -> Unit = {},
    onSwipeLeft: () -> Unit = {},
) {
    val contextMenu = rememberCursorContextMenuState()
    val moveDescription = stringResource(Res.string.queue_move)
    val swipeNextDescription = stringResource(Res.string.play_next)
    val swipeRemoveDescription = stringResource(Res.string.remove)
    LaunchedEffect(contextMenu.expanded) {
        if (contextMenu.expanded) {
            onOpenMenu()
            contextMenu.dismiss()
        }
    }

    val canSwipe = swipeEnabled && (allowSwipeRight || allowSwipeLeft)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val thresholdPx = with(density) { QUEUE_SWIPE_THRESHOLD.toPx() }
    val maxDragPx = with(density) { QUEUE_SWIPE_MAX_DRAG.toPx() }
    val offsetX = remember { Animatable(0f) }
    val currentOnSwipeRight by rememberUpdatedState(onSwipeRight)
    val currentOnSwipeLeft by rememberUpdatedState(onSwipeLeft)

    LaunchedEffect(canSwipe) {
        if (!canSwipe && offsetX.value != 0f) {
            offsetX.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
            )
        }
    }

    val currentOffset = offsetX.value
    val absOffset = abs(currentOffset)
    val progress = (absOffset / thresholdPx).coerceIn(0f, 1f)
    val crossedThreshold = absOffset >= thresholdPx
    val revealWidth = with(density) { absOffset.toDp() }
    val swipingRight = currentOffset > 0f
    val swipeAccent = if (swipingRight) MetrofyColors.Accent else MetrofyColors.Negative

    val swipeBackground by
        animateColorAsState(
            targetValue =
                if (crossedThreshold) {
                    swipeAccent
                } else {
                    lerp(QUEUE_SWIPE_SURFACE, swipeAccent, progress * 0.6f)
                },
            animationSpec = tween(160),
            label = "queueSwipeBackground",
        )
    val swipeIconTint by
        animateColorAsState(
            targetValue =
                if (crossedThreshold) {
                    if (swipingRight) MetrofyColors.OnAccent else Color.White
                } else {
                    QUEUE_SWIPE_ICON_IDLE_TINT
                },
            animationSpec = tween(160),
            label = "queueSwipeIconTint",
        )
    val swipeIconScale by
        animateFloatAsState(
            targetValue = if (crossedThreshold) 1.18f else 0.72f + 0.28f * progress,
            animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
            label = "queueSwipeIconScale",
        )
    val swipeIconAlpha = (progress * 1.4f).coerceIn(0f, 1f)

    val rowBackground by
        animateColorAsState(
            targetValue = if (isDragging) MetrofyColors.Elevated else MetrofyColors.SheetBackground,
            animationSpec = tween(140),
            label = "queueRowDragBackground",
        )
    val dragScale by
        animateFloatAsState(
            targetValue = if (isDragging) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
            label = "queueRowDragScale",
        )

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .clipToBounds(),
    ) {
        if (currentOffset > 0.5f && allowSwipeRight) {
            QueueSwipeActionStrip(
                revealWidth = revealWidth,
                anchoredToEnd = false,
                backgroundColor = swipeBackground,
                iconTint = swipeIconTint,
                iconScale = swipeIconScale,
                iconAlpha = swipeIconAlpha,
                icon = MetrofyIcons.AddToQueue,
                contentDescription = swipeNextDescription,
                modifier = Modifier.matchParentSize(),
            )
        } else if (currentOffset < -0.5f && allowSwipeLeft) {
            QueueSwipeActionStrip(
                revealWidth = revealWidth,
                anchoredToEnd = true,
                backgroundColor = swipeBackground,
                iconTint = swipeIconTint,
                iconScale = swipeIconScale,
                iconAlpha = swipeIconAlpha,
                icon = MetrofyIcons.Close,
                contentDescription = swipeRemoveDescription,
                modifier = Modifier.matchParentSize(),
            )
        }

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationX = offsetX.value
                        scaleX = 1f + 0.018f * dragScale
                        scaleY = 1f + 0.018f * dragScale
                    }.background(rowBackground)
                    .padding(end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier =
                    Modifier
                        .weight(1f)
                        .then(
                            if (canSwipe) {
                                Modifier.pointerInput(
                                    canSwipe,
                                    allowSwipeRight,
                                    allowSwipeLeft,
                                    thresholdPx,
                                    maxDragPx,
                                ) {
                                    var thresholdHapticTriggered = false
                                    val minOffset = if (allowSwipeLeft) -maxDragPx else 0f
                                    val maxOffset = if (allowSwipeRight) maxDragPx else 0f
                                    detectHorizontalDragGestures(
                                        onDragStart = {
                                            thresholdHapticTriggered = false
                                        },
                                        onHorizontalDrag = { change, dragAmount ->
                                            val clamped =
                                                queueResistedSwipeOffset(
                                                    current = offsetX.value,
                                                    dragAmount = dragAmount,
                                                    thresholdPx = thresholdPx,
                                                    minOffset = minOffset,
                                                    maxOffset = maxOffset,
                                                )
                                            if (clamped != offsetX.value) {
                                                change.consume()
                                                scope.launch { offsetX.snapTo(clamped) }
                                            }
                                            val nowPast =
                                                abs(clamped) >= thresholdPx &&
                                                    (if (clamped > 0f) allowSwipeRight else allowSwipeLeft)
                                            if (nowPast && !thresholdHapticTriggered) {
                                                thresholdHapticTriggered = true
                                                haptic.performHapticFeedback(
                                                    HapticFeedbackType.GestureThresholdActivate,
                                                )
                                            } else if (!nowPast) {
                                                thresholdHapticTriggered = false
                                            }
                                        },
                                        onDragEnd = {
                                            val finalOffset = offsetX.value
                                            if (finalOffset >= thresholdPx && allowSwipeRight) {
                                                currentOnSwipeRight()
                                            } else if (finalOffset <= -thresholdPx && allowSwipeLeft) {
                                                currentOnSwipeLeft()
                                            }
                                            scope.launch {
                                                offsetX.animateTo(
                                                    targetValue = 0f,
                                                    animationSpec =
                                                        spring(
                                                            dampingRatio = 0.85f,
                                                            stiffness = Spring.StiffnessMediumLow,
                                                        ),
                                                )
                                            }
                                        },
                                        onDragCancel = {
                                            scope.launch {
                                                offsetX.animateTo(
                                                    targetValue = 0f,
                                                    animationSpec =
                                                        spring(
                                                            dampingRatio = 0.85f,
                                                            stiffness = Spring.StiffnessMediumLow,
                                                        ),
                                                )
                                            }
                                        },
                                    )
                                }
                            } else {
                                Modifier
                            },
                        ).cursorContextMenu(contextMenu)
                        .combinedClickable(
                            onClick = { if (canControlPlayback) onClick() },
                            onLongClickLabel = stringResource(Res.string.more_options),
                            onLongClick = onOpenMenu,
                        ).padding(start = if (selectionEnabled) 4.dp else 16.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selectionEnabled) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { onToggleSelection() },
                    )
                }
                MetrofyArtwork(
                    url = track.thumbnailUrl,
                    modifier = Modifier.size(48.dp),
                    shape = queueArtworkShape,
                    contentDescription = track.title,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        color = MetrofyColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (track.isAddedManually) ManualQueueBadge(MetrofyColors.Accent)
                        if (track.isSmartShuffle) SmartShuffleBadge()
                        if (track.isExplicit) MetrofyExplicitBadge()
                        Text(
                            text = track.artist,
                            color = MetrofyColors.TextSecondary,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (showDragHandle) {
                Box(
                    modifier =
                        Modifier
                            .size(48.dp)
                            .semantics { contentDescription = moveDescription }
                            .then(dragHandleModifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MetrolistIcons.Outlined.DragHandle,
                        contentDescription = null,
                        tint = if (isDragging) MetrofyColors.TextPrimary else MetrofyColors.TextSecondary.copy(alpha = 0.9f),
                        modifier = Modifier.size(24.dp),
                    )
                }
            } else {
                Spacer(Modifier.width(12.dp))
            }
        }
    }
}

@Composable
private fun QueueSwipeActionStrip(
    revealWidth: Dp,
    anchoredToEnd: Boolean,
    backgroundColor: Color,
    iconTint: Color,
    iconScale: Float,
    iconAlpha: Float,
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val iconCenterFromEdge = (revealWidth / 2f).coerceAtMost(QUEUE_SWIPE_ICON_EDGE_ANCHOR)
    val iconTranslationPx =
        with(density) {
            (iconCenterFromEdge - QUEUE_SWIPE_ACTION_ICON_SIZE / 2f).toPx()
        }
    val contentAlignment = if (anchoredToEnd) Alignment.CenterEnd else Alignment.CenterStart
    Box(
        modifier = modifier,
        contentAlignment = contentAlignment,
    ) {
        Box(
            modifier =
                Modifier
                    .width(revealWidth)
                    .fillMaxHeight()
                    .clipToBounds()
                    .background(backgroundColor),
            contentAlignment = contentAlignment,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint,
                modifier =
                    Modifier
                        .size(QUEUE_SWIPE_ACTION_ICON_SIZE)
                        .graphicsLayer {
                            translationX = if (anchoredToEnd) -iconTranslationPx else iconTranslationPx
                            scaleX = iconScale
                            scaleY = iconScale
                            alpha = iconAlpha
                        },
            )
        }
    }
}

private fun queueResistedSwipeOffset(
    current: Float,
    dragAmount: Float,
    thresholdPx: Float,
    minOffset: Float,
    maxOffset: Float,
): Float {
    val proposed = current + dragAmount
    val proposedAbs = abs(proposed)
    val currentAbs = abs(current)
    val resisted =
        when {
            proposedAbs <= thresholdPx -> {
                proposed
            }

            proposedAbs <= currentAbs -> {
                proposed
            }

            current != 0f && current * proposed < 0f -> {
                proposed
            }

            currentAbs >= thresholdPx -> {
                val overshoot = currentAbs - thresholdPx
                val resistance = QUEUE_SWIPE_RUBBER_BAND / (1f + overshoot / thresholdPx)
                current + dragAmount * resistance
            }

            else -> {
                val direction = if (proposed > 0f) 1f else -1f
                val beyondThreshold = proposedAbs - thresholdPx
                direction * (thresholdPx + beyondThreshold * QUEUE_SWIPE_RUBBER_BAND)
            }
        }
    return resisted.coerceIn(minOffset, maxOffset)
}

@Composable
private fun SmartShuffleBadge() {
    Icon(
        imageVector = MetrolistIcons.Outlined.AutoAwesome,
        contentDescription = stringResource(Res.string.shuffle_mode_smart),
        tint = MetrofyColors.Accent,
        modifier = Modifier.size(15.dp),
    )
}

@Composable
private fun MetrofyQueueFooter(
    isShuffleOn: Boolean,
    repeatMode: Int,
    sleepTimerState: SleepTimerState,
    canControlPlayback: Boolean,
    canReshuffle: Boolean,
    timerEnabled: Boolean,
    onToggleShuffle: () -> Unit,
    onReshuffle: (() -> Unit)?,
    onCycleRepeat: () -> Unit,
    onShowSleepTimer: () -> Unit,
) {
    val hapticManager = rememberMetrolistHaptics()
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max)
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .navigationBarsPadding(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MetrofyQueueFooterButton(
            icon = MetrofyIcons.Shuffle,
            label = stringResource(Res.string.shuffle),
            contentDescription = stringResource(Res.string.shuffle),
            active = isShuffleOn,
            enabled = canControlPlayback,
            onClick = {
                hapticManager.perform(HapticEvent.PRESS)
                onToggleShuffle()
            },
            modifier = Modifier.weight(1f),
        )
        if (onReshuffle != null) {
            MetrofyQueueFooterButton(
                icon = MetrofyIcons.Shuffle,
                label = stringResource(Res.string.shuffle_reshuffle),
                contentDescription = stringResource(Res.string.shuffle_reshuffle),
                active = false,
                enabled = canControlPlayback && canReshuffle,
                onClick = {
                    hapticManager.perform(HapticEvent.CONFIRM)
                    onReshuffle()
                },
                modifier = Modifier.weight(1f),
            )
        }
        MetrofyQueueFooterButton(
            icon = if (repeatMode == 1) MetrofyIcons.RepeatOne else MetrofyIcons.Repeat,
            label =
                stringResource(
                    when (repeatMode) {
                        1 -> Res.string.repeat_mode_one
                        2 -> Res.string.repeat_mode_all
                        else -> Res.string.repeat
                    },
                ),
            contentDescription =
                stringResource(
                    when (repeatMode) {
                        1 -> Res.string.repeat_mode_one
                        2 -> Res.string.repeat_mode_all
                        else -> Res.string.repeat_mode_off
                    },
                ),
            active = repeatMode != 0,
            enabled = canControlPlayback,
            onClick = {
                hapticManager.perform(HapticEvent.PRESS)
                onCycleRepeat()
            },
            modifier = Modifier.weight(1f),
        )
        MetrofyQueueFooterButton(
            icon = MetrofyIcons.SleepTimer,
            label = stringResource(Res.string.sleep_timer),
            contentDescription = sleepTimerContentDescription(sleepTimerState),
            active = sleepTimerState.isActive,
            enabled = canControlPlayback && timerEnabled,
            onClick = {
                hapticManager.perform(HapticEvent.PRESS)
                onShowSleepTimer()
            },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun MetrofyQueueOptionsSheet(
    repeatMode: Int,
    isShuffleOn: Boolean,
    shuffleMode: ShuffleMode?,
    isQueueLocked: Boolean,
    sleepTimerState: SleepTimerState,
    canControlPlayback: Boolean,
    onCycleRepeat: () -> Unit,
    onToggleShuffle: () -> Unit,
    onOpenShuffleModes: () -> Unit,
    onToggleQueueLock: () -> Unit,
    onShowSleepTimer: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hapticManager = rememberMetrolistHaptics()
    val repeatStateText =
        stringResource(
            when (repeatMode) {
                1 -> Res.string.repeat_mode_one
                2 -> Res.string.repeat_mode_all
                else -> Res.string.repeat_mode_off
            },
        )
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier =
                Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
        )
        Surface(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            shape = queueSheetShape,
            color = MetrofyColors.SheetBackground,
            contentColor = MetrofyColors.TextPrimary,
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                            ),
                        ).navigationBarsPadding(),
            ) {
                MetrofyQueueSheetHandle()
                Text(
                    text = stringResource(Res.string.queue),
                    color = MetrofyColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                )
                HorizontalDivider(thickness = 0.5.dp, color = MetrofyColors.Divider)
                MetrofyQueueOptionRow(
                    icon = if (repeatMode == 1) MetrofyIcons.RepeatOne else MetrofyIcons.Repeat,
                    title = stringResource(Res.string.repeat),
                    trailingText = repeatStateText,
                    trailingTextColor = if (repeatMode != 0) MetrofyColors.Accent else MetrofyColors.TextSecondary,
                    enabled = canControlPlayback,
                    onClick = {
                        hapticManager.perform(HapticEvent.PRESS)
                        onCycleRepeat()
                    },
                )
                if (shuffleMode != null) {
                    MetrofyQueueOptionRow(
                        icon = MetrofyIcons.Shuffle,
                        title = stringResource(Res.string.shuffle_mode_title),
                        iconTint = if (isShuffleOn) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                        trailingText =
                            stringResource(
                                when (shuffleMode) {
                                    ShuffleMode.SMART -> Res.string.shuffle_mode_smart
                                    ShuffleMode.LESS_REPEAT -> Res.string.shuffle_mode_less_repeat
                                    ShuffleMode.STANDARD -> Res.string.shuffle_mode_standard
                                    ShuffleMode.OFF -> Res.string.shuffle_mode_off
                                },
                            ),
                        trailingTextColor = if (isShuffleOn) MetrofyColors.Accent else MetrofyColors.TextSecondary,
                        enabled = canControlPlayback,
                        onClick = {
                            hapticManager.perform(HapticEvent.PRESS)
                            onOpenShuffleModes()
                        },
                    )
                }
                MetrofyQueueOptionRow(
                    icon = MetrofyIcons.Shuffle,
                    title = stringResource(Res.string.shuffle),
                    iconTint = if (isShuffleOn) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                    trailingIcon = if (isShuffleOn) MetrofyIcons.CheckMark else null,
                    enabled = canControlPlayback,
                    onClick = {
                        hapticManager.perform(HapticEvent.PRESS)
                        onToggleShuffle()
                    },
                )
                MetrofyQueueOptionRow(
                    icon = if (isQueueLocked) MetrolistIcons.Rounded.LockOpen else MetrolistIcons.Rounded.Lock,
                    title = stringResource(if (isQueueLocked) Res.string.unlock_queue else Res.string.lock_queue),
                    onClick = {
                        hapticManager.perform(HapticEvent.PRESS)
                        onToggleQueueLock()
                    },
                )
                MetrofyQueueOptionRow(
                    icon = MetrofyIcons.SleepTimer,
                    title = stringResource(Res.string.sleep_timer),
                    trailingText =
                        if (sleepTimerState.isActive) {
                            stringResource(
                                Res.string.sleep_timer_remaining,
                                formatSleepTimerRemaining(sleepTimerState.remainingMs),
                            )
                        } else {
                            null
                        },
                    trailingTextColor = if (sleepTimerState.isActive) MetrofyColors.Accent else MetrofyColors.TextSecondary,
                    onClick = {
                        hapticManager.perform(HapticEvent.PRESS)
                        onShowSleepTimer()
                    },
                )
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun MetrofyQueueOptionRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    iconTint: Color = MetrofyColors.TextPrimary,
    trailingText: String? = null,
    trailingTextColor: Color = MetrofyColors.TextSecondary,
    trailingIcon: ImageVector? = null,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onClick)
                .height(52.dp)
                .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = title,
            color = MetrofyColors.TextPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailingText != null) {
            Text(
                text = trailingText,
                color = trailingTextColor,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (trailingIcon != null) {
            Icon(
                imageVector = trailingIcon,
                contentDescription = null,
                tint = MetrofyColors.Accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun MetrofyQueueFooterButton(
    icon: ImageVector,
    label: String,
    contentDescription: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val background by
        animateColorAsState(
            targetValue = if (active) MetrofyColors.Accent.copy(alpha = 0.18f) else MetrofyColors.Elevated,
            animationSpec = tween(160),
            label = "queueFooterBackground",
        )
    val content by
        animateColorAsState(
            targetValue = if (active) MetrofyColors.Accent else MetrofyColors.TextPrimary,
            animationSpec = tween(160),
            label = "queueFooterContent",
        )
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier =
            modifier
                .fillMaxHeight()
                .heightIn(min = 64.dp)
                .semantics { this.contentDescription = contentDescription },
        shape = RoundedCornerShape(10.dp),
        color = background,
        contentColor = content,
        border = if (active) BorderStroke(1.dp, MetrofyColors.Accent.copy(alpha = 0.6f)) else null,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun MetrofySleepTimerSheet(
    state: SleepTimerState,
    onDismiss: () -> Unit,
    onStart: (durationMs: Long, fadeOut: Boolean, finishCurrentSong: Boolean) -> Unit,
    onStopAfterCurrentSong: (fadeOut: Boolean) -> Unit,
    onCancelTimer: () -> Unit,
    modifier: Modifier = Modifier,
    onStopAtEndOfPlaylist: ((fadeOut: Boolean) -> Unit)? = null,
) {
    val defaults = remember { Settings.shared.sleepTimerDefaults }
    val hapticManager = rememberMetrolistHaptics()
    val minuteOptions = remember { listOf(5, 10, 15, 30, 45, 60) }

    NavigationBackHandler(enabled = true) { onDismiss() }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier =
                Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
        )

        Surface(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.60f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            shape = queueSheetShape,
            color = MetrofyColors.SheetBackground,
            contentColor = MetrofyColors.TextPrimary,
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal,
                            ),
                        ),
            ) {
                MetrofyQueueSheetHandle()
                Text(
                    text = stringResource(Res.string.sleep_timer),
                    color = MetrofyColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                )
                if (state.isActive) {
                    Text(
                        text = stringResource(Res.string.sleep_timer_remaining, formatSleepTimerRemaining(state.remainingMs)),
                        color = MetrofyColors.TextSecondary,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(thickness = 0.5.dp, color = MetrofyColors.Divider)
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                ) {
                    minuteOptions.forEach { minutes ->
                        val label =
                            if (minutes >= 60 && minutes % 60 == 0) {
                                val hours = minutes / 60
                                pluralStringResource(Res.plurals.hours, hours, hours)
                            } else {
                                pluralStringResource(Res.plurals.minutes, minutes, minutes)
                            }
                        MetrofySleepTimerOption(
                            label = label,
                            onClick = {
                                hapticManager.perform(HapticEvent.PRESS)
                                onStart(minutes * 60_000L, defaults.fadeOut, defaults.finishCurrentSong)
                                onDismiss()
                            },
                        )
                    }
                    MetrofySleepTimerOption(
                        label = stringResource(Res.string.sleep_timer_end_of_song),
                        onClick = {
                            hapticManager.perform(HapticEvent.PRESS)
                            onStopAfterCurrentSong(defaults.fadeOut)
                            onDismiss()
                        },
                    )
                    if (onStopAtEndOfPlaylist != null) {
                        MetrofySleepTimerOption(
                            label = stringResource(Res.string.sleep_timer_end_of_playlist),
                            onClick = {
                                hapticManager.perform(HapticEvent.PRESS)
                                onStopAtEndOfPlaylist(defaults.fadeOut)
                                onDismiss()
                            },
                        )
                    }
                    if (state.isActive) {
                        HorizontalDivider(thickness = 0.5.dp, color = MetrofyColors.Divider)
                        MetrofySleepTimerOption(
                            label = stringResource(Res.string.sleep_timer_cancel),
                            onClick = {
                                hapticManager.perform(HapticEvent.PRESS)
                                onCancelTimer()
                                onDismiss()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetrofySleepTimerOption(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .heightIn(min = 52.dp)
                .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = MetrofyColors.TextPrimary,
            fontSize = 17.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
