/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.cd_playback_position
import com.metrolist.shared.generated.resources.live
import com.metrolist.shared.generated.resources.playback_position_time
import com.metrolist.shared.playback.PendingSeekPosition
import com.metrolist.shared.playback.interpolatePlaybackPosition
import com.metrolist.shared.ui.components.LiveBadge
import com.metrolist.shared.ui.components.sliders.MetroProgressTransitionState
import com.metrolist.shared.ui.components.sliders.PlaybackProgressSlider
import com.metrolist.shared.ui.components.sliders.collectPlaybackDisplayState
import com.metrolist.shared.ui.components.sliders.progressAtPixel
import com.metrolist.shared.ui.components.sliders.progressStepDelayMs
import com.metrolist.shared.ui.components.sliders.rememberPendingSeekPosition
import com.metrolist.shared.ui.haptics.HapticEvent
import com.metrolist.shared.ui.haptics.rememberMetrolistHaptics
import com.metrolist.shared.utils.Logger
import com.metrolist.shared.utils.formatDuration
import com.metrolist.shared.viewmodels.PlayerViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.time.TimeSource

@Composable
internal fun PlayerProgressSlider(
    viewModel: PlayerViewModel,
    duration: Long,
    isPlaying: Boolean,
    textBackgroundColor: Color,
    canSeek: Boolean,
    isCasting: Boolean,
    songId: String? = null,
    showTimers: Boolean = true,
    timerTextStyle: TextStyle = MaterialTheme.typography.labelMedium,
    isLive: Boolean = false,
    useSpotifyColors: Boolean = false,
) {
    val active = LocalPlayerContentActive.current
    val positionActive = LocalPlayerPositionActive.current
    var trackWidthPx by remember { mutableIntStateOf(0) }
    val progressWidthPx = trackWidthPx
    val sampledPositionState = key(songId) { viewModel.currentPosition.collectWhilePlayerActive(positionActive) }
    val playbackSpeed by viewModel.playbackSpeed.collectWhilePlayerActive(positionActive)
    val interpolationSpeed = if (isCasting) 1f else playbackSpeed
    val isPlaybackLoading by viewModel.isPlaybackLoading.collectWhilePlayerActive(positionActive)
    val isProgressAnimating = active && isPlaying && !isPlaybackLoading && !isLive
    val latestSpeed by rememberUpdatedState(interpolationSpeed)
    val latestDuration by rememberUpdatedState(duration)
    val stepDelayMs = progressStepDelayMs(duration, progressWidthPx, interpolationSpeed)
    val displayedPositionState =
        produceState(
            viewModel.currentPosition.value,
            songId,
            positionActive,
            duration,
            interpolationSpeed,
            isProgressAnimating,
            stepDelayMs,
        ) {
            value = viewModel.currentPosition.value
            if (!positionActive) return@produceState
            if (isProgressAnimating) {
                var sampledPosition = viewModel.currentPosition.value
                var sampleMark = TimeSource.Monotonic.markNow()
                while (true) {
                    val newSample = viewModel.currentPosition.value
                    if (newSample != sampledPosition) {
                        sampledPosition = newSample
                        sampleMark = TimeSource.Monotonic.markNow()
                    }
                    value =
                        interpolatePlaybackPosition(
                            sampledPositionMs = sampledPosition,
                            elapsedRealtimeMs = sampleMark.elapsedNow().inWholeMilliseconds,
                            playbackSpeed = latestSpeed,
                            durationMs = latestDuration,
                        )
                    if (stepDelayMs <= 50L) {
                        delay(stepDelayMs)
                    } else {
                        withTimeoutOrNull(stepDelayMs) {
                            viewModel.currentPosition.first { it != sampledPosition && abs(it - value) >= 1_000L }
                        }
                    }
                }
            } else {
                viewModel.currentPosition.collect { value = it }
            }
        }
    // Read the rendered clock when the slider requests it, including the frame that acknowledges a seek.
    val progress = {
        if (isLive) {
            1f
        } else if (duration > 0L) {
            progressAtPixel(displayedPositionState.value.toFloat() / duration, progressWidthPx)
        } else {
            0f
        }
    }
    val currentSecond by key(songId) {
        viewModel.currentPosition.collectPlaybackDisplayState(positionActive) { it.coerceAtLeast(0L) / 1_000L }
    }
    val bufferedProgress by viewModel.bufferedProgress.collectPlaybackDisplayState(positionActive) {
        progressAtPixel(it, progressWidthPx)
    }
    var sliderValue by remember(songId, duration, isLive) { mutableFloatStateOf(0f) }
    var isDraggingSlider by remember(songId, duration, isLive) { mutableStateOf(false) }
    var pendingSeek by rememberPendingSeekPosition(
        songId = songId,
        durationMs = duration,
        enabled = canSeek && !isLive && duration > 0L,
        position = { sampledPositionState.value },
        renderedPosition = { displayedPositionState.value },
    )
    val hapticManager = rememberMetrolistHaptics()
    val displayedSecond =
        when {
            isDraggingSlider -> (sliderValue.toDouble() * duration).toLong() / 1_000L
            pendingSeek != null -> pendingSeek!!.targetMs / 1_000L
            else -> currentSecond
        }
    val elapsedText = remember(displayedSecond) { formatDuration(displayedSecond * 1_000L) }
    val durationText = remember(duration) { formatDuration(duration) }
    val positionLabel = stringResource(Res.string.cd_playback_position)
    val liveLabel = stringResource(Res.string.live)
    val timeDescription =
        if (isLive) {
            stringResource(Res.string.playback_position_time, elapsedText, liveLabel)
        } else {
            stringResource(Res.string.playback_position_time, elapsedText, durationText)
        }

    val metroTransitionState = remember { MetroProgressTransitionState() }
    val occurrenceId by viewModel.currentTrackOccurrenceId.collectWhilePlayerActive(positionActive)
    key(songId, isLive) {
        val modifier =
            Modifier
                .onSizeChanged { trackWidthPx = it.width }
                .semantics {
                    contentDescription = positionLabel
                    stateDescription = timeDescription
                }
        val valueProvider: () -> Float = {
            if (isLive) {
                1f
            } else if (isDraggingSlider) {
                sliderValue
            } else {
                pendingSeek?.let { it.targetMs.toFloat() / duration } ?: progress()
            }
        }
        val onValueChange: (Float) -> Unit = { newValue ->
            if (canSeek && !isLive && duration > 0L) {
                pendingSeek = null
                isDraggingSlider = true
                sliderValue = newValue
            }
        }
        val onValueChangeFinished: () -> Unit = {
            if (isDraggingSlider && canSeek && !isLive && duration > 0L) {
                Logger.d("Haptics", "Trigger PlayerScreen slider release value=$sliderValue")
                hapticManager.perform(HapticEvent.CONFIRM)
                val seek =
                    PendingSeekPosition(
                        targetMs = (sliderValue.coerceIn(0f, 1f).toDouble() * duration).toLong(),
                        previousPositionMs = viewModel.currentPosition.value,
                    )
                if (viewModel.seekTo(sliderValue, duration, songId)) pendingSeek = seek
            }
            isDraggingSlider = false
        }
        val enabled = canSeek && !isLive && duration > 0L
        if (useSpotifyColors) {
            SpotifySeekBar(modifier, valueProvider, onValueChange, onValueChangeFinished, enabled)
        } else {
            PlaybackProgressSlider(
                songId = occurrenceId,
                metroTransitionState = metroTransitionState,
                modifier = modifier,
                value = if (isLive) 1f else remember { progress() },
                valueProvider = valueProvider,
                onValueChange = onValueChange,
                onValueChangeFinished = onValueChangeFinished,
                enabled = enabled,
                showThumb = true,
                isPlaying = isPlaying && !isPlaybackLoading,
                bufferedFraction = if (isLive) 1f else bufferedProgress,
                animate = active,
                colors =
                    if (isLive) {
                        val activeColor = MaterialTheme.colorScheme.primary
                        val inactiveColor = activeColor.copy(alpha = 0.24f)
                        SliderDefaults.colors(
                            thumbColor = activeColor,
                            activeTrackColor = activeColor,
                            inactiveTrackColor = inactiveColor,
                            disabledThumbColor = activeColor,
                            disabledActiveTrackColor = activeColor,
                            disabledInactiveTrackColor = inactiveColor,
                        )
                    } else {
                        val activeColor = MaterialTheme.colorScheme.primary
                        val inactive = activeColor.copy(alpha = activeColor.alpha * (77f / 255f))
                        SliderDefaults.colors(
                            thumbColor = activeColor,
                            activeTrackColor = activeColor,
                            inactiveTrackColor = inactive,
                            disabledThumbColor = activeColor,
                            disabledActiveTrackColor = activeColor,
                            disabledInactiveTrackColor = inactive,
                        )
                    },
            )
        }
    }

    if (showTimers) {
        val timerColor =
            if (useSpotifyColors) {
                Color.White.copy(alpha = 0.72f)
            } else {
                textBackgroundColor.copy(alpha = 0.75f)
            }
        val timerStyle =
            if (useSpotifyColors) {
                timerTextStyle.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            } else {
                timerTextStyle
            }
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (useSpotifyColors) 6.dp else 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isLive) {
                LiveBadge()
                Text(
                    text = elapsedText,
                    style = timerStyle,
                    color = timerColor,
                )
            } else {
                Text(
                    text = elapsedText,
                    style = timerStyle,
                    color = timerColor,
                )
                Text(
                    text = durationText,
                    style = timerStyle,
                    color = timerColor,
                )
            }
        }
    }
}

@Composable
private fun SpotifySeekBar(
    modifier: Modifier,
    position: () -> Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    enabled: Boolean,
) {
    val latestPosition by rememberUpdatedState(position)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)
    val foreground = Color.White
    var value by remember { mutableFloatStateOf(latestPosition().coerceIn(0f, 1f)) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        snapshotFlow { latestPosition() }.collect { next ->
            if (!dragging) value = next.coerceIn(0f, 1f)
        }
    }
    val density = LocalDensity.current
    val thumbRadiusPx = with(density) { 6.dp.toPx() }
    val activeThumbRadiusPx = with(density) { 8.dp.toPx() }
    val trackThicknessPx = with(density) { 3.5.dp.toPx() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(
        modifier =
            modifier
                .fillMaxWidth()
                .height(20.dp)
                .pointerInput(enabled, rtl, thumbRadiusPx) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)

                        fun update(pointerX: Float) {
                            val usableWidth = (size.width - thumbRadiusPx * 2f).coerceAtLeast(1f)
                            val fraction = ((pointerX - thumbRadiusPx) / usableWidth).coerceIn(0f, 1f)
                            val next = if (rtl) 1f - fraction else fraction
                            if (next != value) {
                                value = next
                                latestOnValueChange(next)
                            }
                        }
                        dragging = true
                        update(down.position.x)
                        down.consume()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            update(change.position.x)
                            change.consume()
                        }
                        dragging = false
                        latestOnValueChangeFinished()
                    }
                },
    ) {
        val startX = if (rtl) size.width - thumbRadiusPx else thumbRadiusPx
        val endX = if (rtl) thumbRadiusPx else size.width - thumbRadiusPx
        val playedX = startX + (endX - startX) * value
        drawLine(
            color = Color.White.copy(alpha = 0.25f),
            start = Offset(startX, center.y),
            end = Offset(endX, center.y),
            strokeWidth = trackThicknessPx,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = foreground,
            start = Offset(startX, center.y),
            end = Offset(playedX, center.y),
            strokeWidth = trackThicknessPx,
            cap = StrokeCap.Round,
        )
        drawCircle(
            color = foreground,
            radius = if (dragging) activeThumbRadiusPx else thumbRadiusPx,
            center = Offset(playedX, center.y),
        )
    }
}
