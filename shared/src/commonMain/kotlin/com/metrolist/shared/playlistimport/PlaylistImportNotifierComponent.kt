@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.shared.playlistimport

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.dismiss
import com.metrolist.shared.generated.resources.import_cancelled_partial
import com.metrolist.shared.generated.resources.import_error_empty_input
import com.metrolist.shared.generated.resources.import_error_empty_playlist
import com.metrolist.shared.generated.resources.import_error_file_read_failed
import com.metrolist.shared.generated.resources.import_error_generic
import com.metrolist.shared.generated.resources.import_error_incomplete_source
import com.metrolist.shared.generated.resources.import_error_local_files_require_local_playlist
import com.metrolist.shared.generated.resources.import_error_no_library_matches
import com.metrolist.shared.generated.resources.import_error_no_tracks_recognized
import com.metrolist.shared.generated.resources.import_error_no_tracks_to_import
import com.metrolist.shared.generated.resources.import_error_resolution_failed
import com.metrolist.shared.generated.resources.import_error_track_limit
import com.metrolist.shared.generated.resources.import_error_unsupported_playlist_entries
import com.metrolist.shared.generated.resources.import_error_youtube_dedicated_flow
import com.metrolist.shared.generated.resources.import_eta_minutes
import com.metrolist.shared.generated.resources.import_eta_seconds
import com.metrolist.shared.generated.resources.import_open_playlist
import com.metrolist.shared.generated.resources.import_pending_resume
import com.metrolist.shared.generated.resources.import_status_completed
import com.metrolist.shared.generated.resources.import_status_cooling_down_countdown
import com.metrolist.shared.generated.resources.import_status_cooling_down_saved
import com.metrolist.shared.generated.resources.import_status_failed
import com.metrolist.shared.generated.resources.import_status_fetching_metadata
import com.metrolist.shared.generated.resources.import_status_fetching_tracks
import com.metrolist.shared.generated.resources.import_status_matching_tracks_eta
import com.metrolist.shared.generated.resources.import_status_matching_tracks_short
import com.metrolist.shared.generated.resources.import_status_paused_network
import com.metrolist.shared.generated.resources.import_status_paused_rate_limit
import com.metrolist.shared.generated.resources.import_status_paused_rate_limit_in
import com.metrolist.shared.generated.resources.import_status_paused_youtube_unavailable
import com.metrolist.shared.generated.resources.import_status_paused_youtube_unavailable_in
import com.metrolist.shared.generated.resources.import_status_saved_progress
import com.metrolist.shared.generated.resources.import_status_saved_progress_eta
import com.metrolist.shared.generated.resources.import_status_saving_tracks
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.ui.icons.MetrolistIcons
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds

fun formatImportCountdown(remainingSeconds: Int): String =
    if (remainingSeconds >= 60) {
        "${remainingSeconds / 60}:${(remainingSeconds % 60).toString().padStart(2, '0')}"
    } else {
        "${remainingSeconds}s"
    }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
@Suppress("FunctionName")
private fun ImportProgressLine(
    progress: Float?,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val width = with(LocalDensity.current) { 4.dp.toPx() }
    val stroke = Stroke(width = width, cap = StrokeCap.Round)
    if (progress == null) {
        LinearWavyProgressIndicator(
            modifier = modifier.height(8.dp),
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            stroke = stroke,
            trackStroke = stroke,
        )
    } else {
        LinearWavyProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = modifier.height(8.dp),
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            stroke = stroke,
            trackStroke = stroke,
        )
    }
}

@Composable
@Suppress("FunctionName")
fun PlaylistImportProgressCard(
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
    onResumePaused: ((ImportProgressState.Paused) -> Unit)? = null,
    onOpenPlaylist: ((String) -> Unit)? = null,
) {
    val current by PlaylistImportStatusManager.activeImport.collectAsState()
    val importInfo = current ?: return
    val terminal = !importInfo.isRunning
    val failed = importInfo.state is ImportProgressState.Failed
    val pausedState = importInfo.state as? ImportProgressState.Paused
    val openablePlaylistId =
        when (val state = importInfo.state) {
            is ImportProgressState.ResolvingTracks -> state.playlistId?.takeIf { state.savedCount > 0 }
            is ImportProgressState.CoolingDown -> state.playlistId?.takeIf { state.savedCount > 0 }
            is ImportProgressState.SavingToLibrary -> state.playlistId?.takeIf { state.saved > 0 }
            is ImportProgressState.Paused -> state.playlistId?.takeIf { state.importedTracks > 0 }
            is ImportProgressState.Completed -> state.playlistId?.takeIf { state.importedTracks > 0 }
            else -> null
        }
    val openPlaylistAction =
        if (openablePlaylistId != null && onOpenPlaylist != null) {
            { onOpenPlaylist(openablePlaylistId) }
        } else {
            null
        }
    var nowEpochMs by remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }

    LaunchedEffect(importInfo.id, importInfo.state) {
        if (importInfo.state is ImportProgressState.Completed) {
            delay(6000.milliseconds)
            PlaylistImportStatusManager.dismiss(importInfo.id)
        }
    }

    val countdownActive = importInfo.state is ImportProgressState.CoolingDown || importInfo.state is ImportProgressState.Paused
    LaunchedEffect(importInfo.id, countdownActive) {
        nowEpochMs = Clock.System.now().toEpochMilliseconds()
        if (countdownActive) {
            while (true) {
                delay(1000.milliseconds)
                nowEpochMs = Clock.System.now().toEpochMilliseconds()
            }
        }
    }

    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = importInfo.playlistTitle,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier
                        .weight(1f)
                        .then(
                            if (openPlaylistAction != null) {
                                Modifier.clickable(onClick = openPlaylistAction)
                            } else {
                                Modifier
                            },
                        ),
            )
            if (pausedState != null && onResumePaused != null) {
                TextButton(
                    onClick = { onResumePaused(pausedState) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(stringResource(Res.string.import_pending_resume))
                }
            }
            if (openPlaylistAction != null && pausedState == null) {
                TextButton(
                    onClick = openPlaylistAction,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(stringResource(Res.string.import_open_playlist))
                }
            }
            IconButton(
                onClick = {
                    onDismiss?.invoke()
                    if (terminal) PlaylistImportStatusManager.dismiss(importInfo.id) else PlaylistImportStatusManager.cancel(importInfo.id)
                },
                modifier = Modifier.size(32.dp),
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(
                    MetrolistIcons.Filled.Close,
                    contentDescription = stringResource(if (terminal) Res.string.dismiss else Res.string.cancel),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        ImportProgressLine(
            progress = importInfo.state.progressFraction(),
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = importInfo.state.statusText(nowEpochMs),
            style = MaterialTheme.typography.labelSmall,
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (importInfo.state is ImportProgressState.Cancelled) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
@Suppress("FunctionName")
fun PlaylistImportProgressIndicator(modifier: Modifier = Modifier) {
    val current by PlaylistImportStatusManager.activeImport.collectAsState()
    val importInfo = current ?: return
    val terminal = !importInfo.isRunning
    val failed = importInfo.state is ImportProgressState.Failed

    LaunchedEffect(importInfo.id, importInfo.state) {
        if (importInfo.state is ImportProgressState.Completed) {
            delay(6000.milliseconds)
            PlaylistImportStatusManager.dismiss(importInfo.id)
        }
    }

    Column(modifier.width(180.dp).padding(horizontal = 8.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = importInfo.playlistTitle,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = {
                    if (terminal) PlaylistImportStatusManager.dismiss(importInfo.id) else PlaylistImportStatusManager.cancel(importInfo.id)
                },
                modifier = Modifier.size(24.dp),
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(
                    MetrolistIcons.Filled.Close,
                    contentDescription = stringResource(if (terminal) Res.string.dismiss else Res.string.cancel),
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        ImportProgressLine(
            progress = importInfo.state.progressFraction(),
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun ImportProgressState.progressFraction(): Float? =
    when (this) {
        is ImportProgressState.LoadingTracks -> total?.takeIf { it > 0 }?.let { loaded.toFloat() / it }

        is ImportProgressState.ResolvingTracks -> resolved.toFloat() / total.coerceAtLeast(1)

        is ImportProgressState.CoolingDown -> resolved.toFloat() / total.coerceAtLeast(1)

        is ImportProgressState.SavingToLibrary -> saved.toFloat() / total.coerceAtLeast(1)

        is ImportProgressState.Paused -> importedTracks.toFloat() / totalSourceTracks.coerceAtLeast(1)

        is ImportProgressState.Completed,
        is ImportProgressState.Cancelled,
        is ImportProgressState.Failed,
        -> 1f

        else -> null
    }

@Composable
private fun ImportProgressState.statusText(nowEpochMs: Long): String =
    when (this) {
        is ImportProgressState.FetchingMetadata -> {
            stringResource(Res.string.import_status_fetching_metadata)
        }

        is ImportProgressState.LoadingTracks -> {
            stringResource(Res.string.import_status_fetching_tracks, loaded, total?.toString() ?: "…")
        }

        is ImportProgressState.ResolvingTracks -> {
            val etaSeconds = estimatedRemainingSeconds
            val etaText =
                if (etaSeconds != null && etaSeconds > 0) {
                    if (etaSeconds >= 60) {
                        stringResource(Res.string.import_eta_minutes, ((etaSeconds + 30) / 60).coerceAtLeast(1))
                    } else {
                        stringResource(Res.string.import_eta_seconds, etaSeconds)
                    }
                } else {
                    null
                }
            when {
                savedCount > 0 && etaText != null -> {
                    stringResource(Res.string.import_status_saved_progress_eta, savedCount, total, etaText)
                }

                savedCount > 0 -> {
                    stringResource(Res.string.import_status_saved_progress, savedCount, total)
                }

                etaText != null -> {
                    stringResource(Res.string.import_status_matching_tracks_eta, resolved, total, etaText)
                }

                else -> {
                    stringResource(Res.string.import_status_matching_tracks_short, resolved, total)
                }
            }
        }

        is ImportProgressState.CoolingDown -> {
            val remainingSeconds = (((resumeAtEpochMs - nowEpochMs).coerceAtLeast(0L) + 999L) / 1000L).toInt().coerceAtLeast(1)
            val countdown = formatImportCountdown(remainingSeconds)
            if (savedCount > 0) {
                stringResource(Res.string.import_status_cooling_down_saved, savedCount, countdown)
            } else {
                stringResource(Res.string.import_status_cooling_down_countdown, countdown)
            }
        }

        is ImportProgressState.SavingToLibrary -> {
            stringResource(Res.string.import_status_saving_tracks, saved, total)
        }

        is ImportProgressState.Paused -> {
            val retryMinutes =
                if (resumeAtEpochMs > nowEpochMs + 30_000L) {
                    (((resumeAtEpochMs - nowEpochMs) + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
                } else {
                    0
                }
            when (reason) {
                PendingImportPauseReason.RATE_LIMITED -> {
                    if (retryMinutes > 0) {
                        stringResource(
                            Res.string.import_status_paused_rate_limit_in,
                            importedTracks,
                            totalSourceTracks,
                            pendingTracksCount,
                            retryMinutes,
                        )
                    } else {
                        stringResource(
                            Res.string.import_status_paused_rate_limit,
                            importedTracks,
                            totalSourceTracks,
                            pendingTracksCount,
                        )
                    }
                }

                PendingImportPauseReason.YOUTUBE_UNAVAILABLE -> {
                    if (retryMinutes > 0) {
                        stringResource(
                            Res.string.import_status_paused_youtube_unavailable_in,
                            importedTracks,
                            totalSourceTracks,
                            pendingTracksCount,
                            retryMinutes,
                        )
                    } else {
                        stringResource(
                            Res.string.import_status_paused_youtube_unavailable,
                            importedTracks,
                            totalSourceTracks,
                            pendingTracksCount,
                        )
                    }
                }

                PendingImportPauseReason.NETWORK -> {
                    stringResource(
                        Res.string.import_status_paused_network,
                        importedTracks,
                        totalSourceTracks,
                        pendingTracksCount,
                    )
                }
            }
        }

        is ImportProgressState.Cancelled -> {
            stringResource(Res.string.import_cancelled_partial, saved, destinationName)
        }

        is ImportProgressState.Completed -> {
            stringResource(Res.string.import_status_completed)
        }

        is ImportProgressState.Failed -> {
            message.ifBlank {
                when (errorKey) {
                    ImportErrorKey.EmptyInput -> {
                        stringResource(Res.string.import_error_empty_input)
                    }

                    ImportErrorKey.YouTubeDedicatedFlow -> {
                        stringResource(Res.string.import_error_youtube_dedicated_flow)
                    }

                    ImportErrorKey.InvalidYouTubeUrl -> {
                        stringResource(Res.string.import_error_empty_playlist)
                    }

                    ImportErrorKey.NoTracksRecognized -> {
                        stringResource(Res.string.import_error_no_tracks_recognized)
                    }

                    ImportErrorKey.NoTracksToImport -> {
                        stringResource(Res.string.import_error_no_tracks_to_import)
                    }

                    ImportErrorKey.ResolutionFailed -> {
                        stringResource(Res.string.import_error_resolution_failed)
                    }

                    ImportErrorKey.IncompleteSource -> {
                        stringResource(Res.string.import_error_incomplete_source)
                    }

                    ImportErrorKey.NoLibraryMatches -> {
                        stringResource(Res.string.import_error_no_library_matches)
                    }

                    ImportErrorKey.UnsupportedPlaylistEntries -> {
                        stringResource(Res.string.import_error_unsupported_playlist_entries)
                    }

                    ImportErrorKey.LocalFilesRequireLocalPlaylist -> {
                        stringResource(
                            Res.string.import_error_local_files_require_local_playlist,
                        )
                    }

                    ImportErrorKey.TooManyTracks -> {
                        stringResource(Res.string.import_error_track_limit, PlaylistImportManager.MAX_PLAYLIST_TRACKS)
                    }

                    ImportErrorKey.FileReadFailed -> {
                        stringResource(Res.string.import_error_file_read_failed)
                    }

                    ImportErrorKey.Generic -> {
                        stringResource(Res.string.import_error_generic)
                    }

                    null -> {
                        stringResource(Res.string.import_status_failed)
                    }
                }
            }
        }

        is ImportProgressState.DuplicateDetected,
        ImportProgressState.Idle,
        -> {
            ""
        }
    }
