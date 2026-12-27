package com.metrolist.shared.ui.metrofy

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.action_download
import com.metrolist.shared.generated.resources.download_error_generic
import com.metrolist.shared.generated.resources.download_failed_description
import com.metrolist.shared.generated.resources.download_partial_description
import com.metrolist.shared.generated.resources.download_paused
import com.metrolist.shared.generated.resources.download_paused_description
import com.metrolist.shared.generated.resources.download_progress_description
import com.metrolist.shared.generated.resources.download_remove_collection_description
import com.metrolist.shared.generated.resources.downloaded
import com.metrolist.shared.generated.resources.downloading
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.icons.MetrolistIcons
import org.jetbrains.compose.resources.stringResource

enum class TrackDownloadStatus {
    NOT_DOWNLOADED,
    QUEUED,
    DOWNLOADING,
    PAUSED,
    FAILED,
    DOWNLOADED,
}

data class TrackDownloadState(
    val status: TrackDownloadStatus,
    val progress: Float? = null,
)

val LocalTrackDownloadStates = compositionLocalOf<Map<String, TrackDownloadState>> { emptyMap() }

enum class CollectionDownloadStatus {
    EMPTY,
    NOT_DOWNLOADED,
    PARTIAL,
    DOWNLOADING,
    PAUSED,
    FAILED,
    DOWNLOADED,
}

data class CollectionDownloadState(
    val status: CollectionDownloadStatus,
    val totalCount: Int = 0,
    val downloadedCount: Int = 0,
    val activeCount: Int = 0,
    val pausedCount: Int = 0,
    val failedCount: Int = 0,
) {
    val progress: Float
        get() = if (totalCount > 0) (downloadedCount.toFloat() / totalCount).coerceIn(0f, 1f) else 0f
}

fun resolveTrackDownloadState(
    songId: String,
    downloadedSongIds: Set<String>,
    activeStates: Map<String, TrackDownloadState>,
): TrackDownloadState =
    when {
        songId.isBlank() -> TrackDownloadState(TrackDownloadStatus.NOT_DOWNLOADED)
        songId in downloadedSongIds -> TrackDownloadState(TrackDownloadStatus.DOWNLOADED, 1f)
        else -> activeStates[songId] ?: TrackDownloadState(TrackDownloadStatus.NOT_DOWNLOADED)
    }

fun computeCollectionDownloadState(
    songs: List<SongItem>,
    downloadedSongIds: Set<String>,
    activeStates: Map<String, TrackDownloadState>,
): CollectionDownloadState {
    val eligibleIds =
        songs
            .filter { !it.isUnavailable && !it.isLocal && it.id.isNotBlank() }
            .map { it.id }
            .distinct()
    if (eligibleIds.isEmpty()) return CollectionDownloadState(CollectionDownloadStatus.EMPTY)

    val downloadedCount = eligibleIds.count { it in downloadedSongIds }
    var activeCount = 0
    var pausedCount = 0
    var failedCount = 0
    eligibleIds.forEach { id ->
        if (id !in downloadedSongIds) {
            when (activeStates[id]?.status) {
                TrackDownloadStatus.QUEUED, TrackDownloadStatus.DOWNLOADING -> activeCount++
                TrackDownloadStatus.PAUSED -> pausedCount++
                TrackDownloadStatus.FAILED -> failedCount++
                else -> Unit
            }
        }
    }
    val totalCount = eligibleIds.size
    val status =
        when {
            downloadedCount == totalCount -> CollectionDownloadStatus.DOWNLOADED
            activeCount > 0 -> CollectionDownloadStatus.DOWNLOADING
            pausedCount > 0 -> CollectionDownloadStatus.PAUSED
            failedCount > 0 -> CollectionDownloadStatus.FAILED
            downloadedCount > 0 -> CollectionDownloadStatus.PARTIAL
            else -> CollectionDownloadStatus.NOT_DOWNLOADED
        }
    return CollectionDownloadState(
        status = status,
        totalCount = totalCount,
        downloadedCount = downloadedCount,
        activeCount = activeCount,
        pausedCount = pausedCount,
        failedCount = failedCount,
    )
}

@Composable
fun MetrofyCollectionDownloadButton(
    state: CollectionDownloadState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.status == CollectionDownloadStatus.EMPTY) return
    val description =
        when (state.status) {
            CollectionDownloadStatus.EMPTY -> {
                return
            }

            CollectionDownloadStatus.NOT_DOWNLOADED -> {
                stringResource(Res.string.action_download)
            }

            CollectionDownloadStatus.PARTIAL -> {
                stringResource(Res.string.download_partial_description, state.downloadedCount, state.totalCount)
            }

            CollectionDownloadStatus.DOWNLOADING -> {
                stringResource(Res.string.download_progress_description, state.downloadedCount, state.totalCount)
            }

            CollectionDownloadStatus.PAUSED -> {
                stringResource(Res.string.download_paused_description, state.downloadedCount, state.totalCount)
            }

            CollectionDownloadStatus.FAILED -> {
                stringResource(Res.string.download_failed_description, state.failedCount, state.totalCount)
            }

            CollectionDownloadStatus.DOWNLOADED -> {
                stringResource(Res.string.download_remove_collection_description)
            }
        }
    Row(
        modifier =
            modifier
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(50))
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (state.status) {
            CollectionDownloadStatus.EMPTY -> {
                Unit
            }

            CollectionDownloadStatus.NOT_DOWNLOADED, CollectionDownloadStatus.PARTIAL -> {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = MetrofyIcons.DownloadCircleOutline,
                        contentDescription = null,
                        tint = MetrofyColors.TextSecondary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            CollectionDownloadStatus.DOWNLOADED -> {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = MetrofyIcons.DownloadedCircleFilled,
                        contentDescription = null,
                        tint = MetrofyColors.Accent,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            CollectionDownloadStatus.DOWNLOADING -> {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    CollectionDownloadingIndicator(state)
                }
                Text(
                    text = "${state.downloadedCount}/${state.totalCount}",
                    color = MetrofyColors.Accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.padding(end = 4.dp),
                )
            }

            CollectionDownloadStatus.PAUSED -> {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    CollectionPausedIndicator(state)
                }
                Text(
                    text = "${state.downloadedCount}/${state.totalCount}",
                    color = MetrofyColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    modifier = Modifier.padding(end = 4.dp),
                )
            }

            CollectionDownloadStatus.FAILED -> {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(24.dp)) {
                        val strokeWidth = 2.dp.toPx()
                        drawCircle(
                            color = MetrofyColors.Negative,
                            radius = (size.minDimension - strokeWidth) / 2f,
                            style = Stroke(width = strokeWidth),
                        )
                    }
                    Icon(
                        imageVector = MetrolistIcons.Outlined.Refresh,
                        contentDescription = null,
                        tint = MetrofyColors.Negative,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun MetrofyTrackDownloadIndicator(
    state: TrackDownloadState,
    modifier: Modifier = Modifier,
) {
    when (state.status) {
        TrackDownloadStatus.NOT_DOWNLOADED -> {
            Unit
        }

        TrackDownloadStatus.DOWNLOADED -> {
            Icon(
                imageVector = MetrofyIcons.DownloadedCircleFilled,
                contentDescription = stringResource(Res.string.downloaded),
                tint = MetrofyColors.Accent,
                modifier = modifier.size(14.dp),
            )
        }

        TrackDownloadStatus.QUEUED, TrackDownloadStatus.DOWNLOADING -> {
            TrackProgressIndicator(state = state, modifier = modifier)
        }

        TrackDownloadStatus.PAUSED -> {
            TrackPausedIndicator(state = state, modifier = modifier)
        }

        TrackDownloadStatus.FAILED -> {
            Icon(
                imageVector = MetrolistIcons.Outlined.Warning,
                contentDescription = stringResource(Res.string.download_error_generic),
                tint = MetrofyColors.Negative,
                modifier = modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun rememberDownloadRotation(): Float {
    val transition = rememberInfiniteTransition(label = "downloadRotation")
    val rotation by
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 1000, easing = LinearEasing),
                ),
            label = "downloadRotation",
        )
    return rotation
}

@Composable
private fun CollectionDownloadingIndicator(
    state: CollectionDownloadState,
    modifier: Modifier = Modifier,
) {
    val rotation = if (state.downloadedCount == 0) rememberDownloadRotation() else 0f
    Canvas(modifier = modifier.size(24.dp)) {
        val strokeWidth = 2.dp.toPx()
        val inset = strokeWidth / 2f
        val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
        drawCircle(
            color = MetrofyColors.TextSecondary.copy(alpha = 0.28f),
            radius = (size.minDimension - strokeWidth) / 2f,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )
        if (state.downloadedCount == 0) {
            drawArc(
                color = MetrofyColors.Accent,
                startAngle = -90f + rotation,
                sweepAngle = 95f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        } else {
            drawArc(
                color = MetrofyColors.Accent,
                startAngle = -90f,
                sweepAngle = (state.progress * 360f).coerceIn(28f, 360f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        }
        val squareSize = 7.dp.toPx()
        val corner = 1.5.dp.toPx()
        drawRoundRect(
            color = MetrofyColors.Accent,
            topLeft = Offset((size.width - squareSize) / 2f, (size.height - squareSize) / 2f),
            size = Size(squareSize, squareSize),
            cornerRadius = CornerRadius(corner, corner),
        )
    }
}

@Composable
private fun CollectionPausedIndicator(
    state: CollectionDownloadState,
    modifier: Modifier = Modifier,
) {
    val pauseColor = Color(0xFFF59B23)
    Canvas(modifier = modifier.size(24.dp)) {
        val strokeWidth = 2.dp.toPx()
        val inset = strokeWidth / 2f
        drawCircle(
            color = MetrofyColors.TextSecondary.copy(alpha = 0.3f),
            radius = (size.minDimension - strokeWidth) / 2f,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )
        val sweepAngle = (state.progress * 360f).coerceIn(0f, 360f)
        if (sweepAngle > 0f) {
            drawArc(
                color = pauseColor,
                startAngle = -90f,
                sweepAngle = sweepAngle,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(size.width - strokeWidth, size.height - strokeWidth),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        }
        val barWidth = 2.dp.toPx()
        val barHeight = 8.dp.toPx()
        val gap = 3.dp.toPx()
        val centerY = size.height / 2f
        val leftBarX = size.width / 2f - barWidth - gap / 2f
        val rightBarX = size.width / 2f + gap / 2f
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
        drawRoundRect(
            color = pauseColor,
            topLeft = Offset(leftBarX, centerY - barHeight / 2f),
            size = Size(barWidth, barHeight),
            cornerRadius = corner,
        )
        drawRoundRect(
            color = pauseColor,
            topLeft = Offset(rightBarX, centerY - barHeight / 2f),
            size = Size(barWidth, barHeight),
            cornerRadius = corner,
        )
    }
}

@Composable
private fun TrackProgressIndicator(
    state: TrackDownloadState,
    modifier: Modifier = Modifier,
) {
    val downloadingDesc = stringResource(Res.string.downloading)
    val progress = state.progress
    val rotation = if (progress != null && progress > 0f) 0f else rememberDownloadRotation()
    Canvas(
        modifier =
            modifier
                .size(14.dp)
                .semantics { contentDescription = downloadingDesc },
    ) {
        val strokeWidth = 1.6.dp.toPx()
        val inset = strokeWidth / 2f
        val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
        drawCircle(
            color = MetrofyColors.TextSecondary.copy(alpha = 0.28f),
            radius = (size.minDimension - strokeWidth) / 2f,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )
        if (progress != null && progress > 0f) {
            drawArc(
                color = MetrofyColors.Accent,
                startAngle = -90f,
                sweepAngle = progress.coerceIn(0f, 1f) * 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        } else {
            drawArc(
                color = MetrofyColors.Accent,
                startAngle = -90f + rotation,
                sweepAngle = 95f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
private fun TrackPausedIndicator(
    state: TrackDownloadState,
    modifier: Modifier = Modifier,
) {
    val pausedDesc = stringResource(Res.string.download_paused)
    val pauseColor = Color(0xFFF59B23)
    val progress = state.progress
    Canvas(
        modifier =
            modifier
                .size(14.dp)
                .semantics { contentDescription = pausedDesc },
    ) {
        val strokeWidth = 1.6.dp.toPx()
        val inset = strokeWidth / 2f
        drawCircle(
            color = MetrofyColors.TextSecondary.copy(alpha = 0.3f),
            radius = (size.minDimension - strokeWidth) / 2f,
            style = Stroke(width = strokeWidth),
        )
        if (progress != null && progress > 0f) {
            drawArc(
                color = pauseColor,
                startAngle = -90f,
                sweepAngle = progress.coerceIn(0f, 1f) * 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(size.width - strokeWidth, size.height - strokeWidth),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        }
        val barWidth = 1.4.dp.toPx()
        val barHeight = 5.dp.toPx()
        val gap = 1.6.dp.toPx()
        val centerY = size.height / 2f
        val leftBarX = size.width / 2f - barWidth - gap / 2f
        val rightBarX = size.width / 2f + gap / 2f
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
        drawRoundRect(
            color = pauseColor,
            topLeft = Offset(leftBarX, centerY - barHeight / 2f),
            size = Size(barWidth, barHeight),
            cornerRadius = corner,
        )
        drawRoundRect(
            color = pauseColor,
            topLeft = Offset(rightBarX, centerY - barHeight / 2f),
            size = Size(barWidth, barHeight),
            cornerRadius = corner,
        )
    }
}
