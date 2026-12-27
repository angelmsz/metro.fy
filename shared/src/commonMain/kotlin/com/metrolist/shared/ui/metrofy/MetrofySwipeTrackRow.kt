/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.metrofy

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.action_like
import com.metrolist.shared.generated.resources.add_to_queue
import com.metrolist.shared.generated.resources.edit
import com.metrolist.shared.generated.resources.spotify_added_to_liked_songs
import com.metrolist.shared.generated.resources.spotify_added_to_queue
import com.metrolist.shared.generated.resources.spotify_removed_from_liked_songs
import com.metrolist.shared.generated.resources.unlike
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.state.SongLikeState
import com.metrolist.shared.ui.LocalIsTv
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.playback.LocalPlaybackController
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

private val SWIPE_THRESHOLD = 72.dp
private val SWIPE_MAX_DRAG = 116.dp
private val SWIPE_ACTION_ICON_SIZE = 24.dp
private val SWIPE_ICON_EDGE_ANCHOR = 24.dp
private const val SWIPE_RUBBER_BAND = 0.28f
private val SWIPE_SURFACE = Color(0xFF282828)
private val SWIPE_ICON_IDLE_TINT = Color(0xFFFFFFFF)

@Stable
class MetrofySwipeFeedbackState {
    var message by mutableStateOf<String?>(null)
        private set
    var actionLabel by mutableStateOf<String?>(null)
        private set
    var onAction by mutableStateOf<(() -> Unit)?>(null)
        private set
    internal var revision by mutableIntStateOf(0)
        private set

    fun show(
        text: String,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
    ) {
        message = text
        this.actionLabel = actionLabel
        this.onAction = onAction
        revision++
    }

    internal fun clear() {
        message = null
        actionLabel = null
        onAction = null
    }
}

@Composable
fun rememberMetrofySwipeFeedback(): MetrofySwipeFeedbackState {
    val state = remember { MetrofySwipeFeedbackState() }
    LaunchedEffect(state.revision) {
        if (state.message != null) {
            delay(if (state.actionLabel != null) 3_500L else 2_000L)
            state.clear()
        }
    }
    return state
}

@Composable
fun MetrofySwipeFeedbackBanner(
    state: MetrofySwipeFeedbackState,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = state.message != null,
        modifier = modifier,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
    ) {
        val text = state.message.orEmpty()
        val actionText = state.actionLabel
        val actionCallback = state.onAction
        val hasAction = !actionText.isNullOrBlank() && actionCallback != null
        val containerColor = if (hasAction) MetrofyColors.Elevated else MetrofyColors.TextPrimary
        val textColor = if (hasAction) MetrofyColors.TextPrimary else MetrofyColors.Background
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = containerColor,
            contentColor = textColor,
            border = if (hasAction) BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)) else null,
            shadowElevation = 8.dp,
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = text,
                    color = textColor,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (hasAction) {
                    Text(
                        text = actionText,
                        color = MetrofyColors.Accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier =
                            Modifier.clickable {
                                state.clear()
                                actionCallback()
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun MetrofySwipeActionStrip(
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
    val iconCenterFromEdge = (revealWidth / 2f).coerceAtMost(SWIPE_ICON_EDGE_ANCHOR)
    val iconTranslationPx =
        with(density) {
            (iconCenterFromEdge - SWIPE_ACTION_ICON_SIZE / 2f).toPx()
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
                        .size(SWIPE_ACTION_ICON_SIZE)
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

private fun resistedSwipeOffset(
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
                val resistance = SWIPE_RUBBER_BAND / (1f + overshoot / thresholdPx)
                current + dragAmount * resistance
            }

            else -> {
                val direction = if (proposed > 0f) 1f else -1f
                val beyondThreshold = proposedAbs - thresholdPx
                direction * (thresholdPx + beyondThreshold * SWIPE_RUBBER_BAND)
            }
        }
    return resisted.coerceIn(minOffset, maxOffset)
}

@Composable
fun MetrofySwipeTrackRow(
    onAddToQueue: () -> Unit,
    modifier: Modifier = Modifier,
    onToggleLike: (() -> Unit)? = null,
    isLiked: Boolean = false,
    enabled: Boolean = true,
    contentBackground: Color = MetrofyColors.Background,
    content: @Composable () -> Unit,
) {
    if (!enabled || LocalIsTv.current) {
        Box(modifier = modifier) { content() }
        return
    }

    val density = LocalDensity.current
    val thresholdPx = with(density) { SWIPE_THRESHOLD.toPx() }
    val maxDragPx = with(density) { SWIPE_MAX_DRAG.toPx() }
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val offsetX = remember { Animatable(0f) }

    val currentOnAddToQueue by rememberUpdatedState(onAddToQueue)
    val currentOnToggleLike by rememberUpdatedState(onToggleLike)
    val addToQueueDescription = stringResource(Res.string.add_to_queue)
    val toggleLikeDescription = stringResource(if (isLiked) Res.string.unlike else Res.string.action_like)

    val allowLeftSwipe = onToggleLike != null
    val currentOffset = offsetX.value
    val absOffset = abs(currentOffset)
    val progress = (absOffset / thresholdPx).coerceIn(0f, 1f)
    val crossedThreshold = absOffset >= thresholdPx
    val revealWidth = with(density) { absOffset.toDp() }

    val backgroundColor by
        animateColorAsState(
            targetValue =
                if (crossedThreshold) {
                    MetrofyColors.Accent
                } else {
                    lerp(SWIPE_SURFACE, MetrofyColors.Accent, progress * 0.6f)
                },
            animationSpec = tween(160),
            label = "spotifySwipeBackground",
        )
    val iconTint by
        animateColorAsState(
            targetValue = if (crossedThreshold) MetrofyColors.OnAccent else SWIPE_ICON_IDLE_TINT,
            animationSpec = tween(160),
            label = "spotifySwipeIconTint",
        )
    val iconScale by
        animateFloatAsState(
            targetValue = if (crossedThreshold) 1.18f else 0.72f + 0.28f * progress,
            animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
            label = "spotifySwipeIconScale",
        )
    val iconAlpha = (progress * 1.4f).coerceIn(0f, 1f)

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .clipToBounds()
                .pointerInput(allowLeftSwipe, thresholdPx, maxDragPx) {
                    var thresholdHapticTriggered = false
                    detectHorizontalDragGestures(
                        onDragStart = {
                            thresholdHapticTriggered = false
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            val minOffset = if (allowLeftSwipe) -maxDragPx else 0f
                            val clamped =
                                resistedSwipeOffset(
                                    current = offsetX.value,
                                    dragAmount = dragAmount,
                                    thresholdPx = thresholdPx,
                                    minOffset = minOffset,
                                    maxOffset = maxDragPx,
                                )
                            if (clamped != offsetX.value) {
                                change.consume()
                                scope.launch { offsetX.snapTo(clamped) }
                            }
                            val nowPast = abs(clamped) >= thresholdPx
                            if (nowPast && !thresholdHapticTriggered) {
                                thresholdHapticTriggered = true
                                haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                            } else if (!nowPast) {
                                thresholdHapticTriggered = false
                            }
                        },
                        onDragEnd = {
                            val finalOffset = offsetX.value
                            if (finalOffset >= thresholdPx) {
                                currentOnAddToQueue()
                            } else if (allowLeftSwipe && finalOffset <= -thresholdPx) {
                                currentOnToggleLike?.invoke()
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
                },
    ) {
        if (currentOffset > 0.5f) {
            MetrofySwipeActionStrip(
                revealWidth = revealWidth,
                anchoredToEnd = false,
                backgroundColor = backgroundColor,
                iconTint = iconTint,
                iconScale = iconScale,
                iconAlpha = iconAlpha,
                icon = MetrofyIcons.AddToQueue,
                contentDescription = addToQueueDescription,
                modifier = Modifier.matchParentSize(),
            )
        } else if (currentOffset < -0.5f && allowLeftSwipe) {
            MetrofySwipeActionStrip(
                revealWidth = revealWidth,
                anchoredToEnd = true,
                backgroundColor = backgroundColor,
                iconTint = iconTint,
                iconScale = iconScale,
                iconAlpha = iconAlpha,
                icon = if (isLiked) MetrofyIcons.CheckMark else MetrofyIcons.AddCircleOutline,
                contentDescription = toggleLikeDescription,
                modifier = Modifier.matchParentSize(),
            )
        }

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer { translationX = offsetX.value }
                    .background(contentBackground),
        ) {
            content()
        }
    }
}

@Composable
fun MetrofySongSwipeRow(
    song: SongItem,
    modifier: Modifier = Modifier,
    feedbackState: MetrofySwipeFeedbackState? = null,
    onChangeClick: ((SongItem) -> Unit)? = null,
    enabled: Boolean = true,
    contentBackground: Color = MetrofyColors.Background,
    content: @Composable () -> Unit,
) {
    val playbackController = LocalPlaybackController.current
    val isLiked = song.id in SongLikeState.likedSongIdsState
    val addedToQueueLabel = stringResource(Res.string.spotify_added_to_queue)
    val addedToLikedLabel = stringResource(Res.string.spotify_added_to_liked_songs)
    val removedFromLikedLabel = stringResource(Res.string.spotify_removed_from_liked_songs)
    val changeLabel = stringResource(Res.string.edit)

    MetrofySwipeTrackRow(
        onAddToQueue = {
            playbackController.addToQueue(listOf(song))
            feedbackState?.show(addedToQueueLabel)
        },
        onToggleLike = {
            val liked = SongLikeState.toggleLike(song)
            if (liked && onChangeClick != null) {
                feedbackState?.show(
                    text = addedToLikedLabel,
                    actionLabel = changeLabel,
                    onAction = { onChangeClick(song) },
                )
            } else {
                feedbackState?.show(if (liked) addedToLikedLabel else removedFromLikedLabel)
            }
        },
        isLiked = isLiked,
        enabled = enabled,
        contentBackground = contentBackground,
        modifier = modifier,
        content = content,
    )
}
