/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.android.ui.download

import android.widget.Toast
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.metrolist.android.playback.AudioCacheManager
import com.metrolist.android.playback.DownloadQueueState
import com.metrolist.android.playback.DownloadRequest
import com.metrolist.android.playback.SongDownloadManager
import com.metrolist.android.ui.menu.removeMediaDownloads
import com.metrolist.android.ui.utils.downloadAllWithToast
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.download_cancel_action
import com.metrolist.shared.generated.resources.download_cancel_all_message
import com.metrolist.shared.generated.resources.download_cancel_all_title
import com.metrolist.shared.generated.resources.download_cancelled
import com.metrolist.shared.generated.resources.download_failed_message
import com.metrolist.shared.generated.resources.download_failed_title
import com.metrolist.shared.generated.resources.download_keep_downloading
import com.metrolist.shared.generated.resources.download_paused_message
import com.metrolist.shared.generated.resources.download_paused_title
import com.metrolist.shared.generated.resources.download_resume_action
import com.metrolist.shared.generated.resources.download_retry_action
import com.metrolist.shared.generated.resources.error_unknown
import com.metrolist.shared.generated.resources.remove
import com.metrolist.shared.generated.resources.removed_downloads
import com.metrolist.shared.generated.resources.stored_remove_selected_message
import com.metrolist.shared.generated.resources.stored_remove_selected_title
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.components.AlertDialog
import com.metrolist.shared.ui.components.PopupContent
import com.metrolist.shared.ui.metrofy.CollectionDownloadState
import com.metrolist.shared.ui.metrofy.CollectionDownloadStatus
import com.metrolist.shared.ui.metrofy.LocalTrackDownloadStates
import com.metrolist.shared.ui.metrofy.TrackDownloadState
import com.metrolist.shared.ui.metrofy.TrackDownloadStatus
import com.metrolist.shared.ui.metrofy.computeCollectionDownloadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

internal fun List<DownloadRequest>.toTrackDownloadStates(): Map<String, TrackDownloadState> =
    buildMap {
        for (request in this@toTrackDownloadStates) {
            val state =
                when (request.state) {
                    DownloadQueueState.QUEUED -> {
                        TrackDownloadState(TrackDownloadStatus.QUEUED, null)
                    }

                    DownloadQueueState.RUNNING -> {
                        TrackDownloadState(
                            TrackDownloadStatus.DOWNLOADING,
                            request.totalBytes?.takeIf { it > 0L }?.let {
                                (request.downloadedBytes.toFloat() / it).coerceIn(0f, 1f)
                            },
                        )
                    }

                    DownloadQueueState.PAUSED -> {
                        TrackDownloadState(
                            TrackDownloadStatus.PAUSED,
                            request.totalBytes?.takeIf { it > 0L }?.let {
                                (request.downloadedBytes.toFloat() / it).coerceIn(0f, 1f)
                            },
                        )
                    }

                    DownloadQueueState.FAILED -> {
                        TrackDownloadState(TrackDownloadStatus.FAILED, null)
                    }

                    DownloadQueueState.COMPLETED,
                    DownloadQueueState.CANCELLED,
                    DownloadQueueState.PREVIOUSLY_FAILED,
                    -> {
                        null
                    }
                }
            if (state != null) put(request.song.id, state)
        }
    }

internal class CollectionDownloadController(
    val state: CollectionDownloadState,
    val onClick: () -> Unit,
    val dialogs: @Composable () -> Unit,
)

private enum class CollectionDownloadDialog {
    CANCEL,
    PAUSED,
    FAILED,
}

private val activeDownloadStatuses =
    setOf(
        TrackDownloadStatus.QUEUED,
        TrackDownloadStatus.DOWNLOADING,
        TrackDownloadStatus.PAUSED,
    )

@Composable
internal fun rememberCollectionDownloadController(
    songs: List<SongItem>,
    downloadedSongIds: Set<String>,
    trackedPlaylistId: String? = null,
    loadAllSongs: suspend () -> List<SongItem> = { songs },
    resolveRemovalIds: suspend () -> Set<String> = {
        songs.mapTo(mutableSetOf()) { it.id } intersect downloadedSongIds
    },
): CollectionDownloadController {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloadManager: SongDownloadManager = koinInject()
    val audioCacheManager: AudioCacheManager = koinInject()
    val requireDownloadNotifications = rememberDownloadPermissionGate()
    val activeStates = LocalTrackDownloadStates.current
    val state =
        remember(songs, downloadedSongIds, activeStates) {
            computeCollectionDownloadState(songs, downloadedSongIds, activeStates)
        }
    var activeDialog by remember { mutableStateOf<CollectionDownloadDialog?>(null) }
    var pendingRemovalIds by remember { mutableStateOf<Set<String>?>(null) }

    fun startDownload() {
        requireDownloadNotifications {
            scope.launch {
                try {
                    if (trackedPlaylistId != null) downloadManager.trackPlaylist(trackedPlaylistId)
                    val allSongs = loadAllSongs()
                    downloadManager.downloadAllWithToast(context, allSongs, trackedPlaylistId)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    Toast.makeText(context, getString(Res.string.error_unknown), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun cancelCollection(cancelFailed: Boolean = false) {
        val statuses =
            if (cancelFailed) {
                activeDownloadStatuses + TrackDownloadStatus.FAILED
            } else {
                activeDownloadStatuses
            }
        scope.launch {
            try {
                if (trackedPlaylistId != null) downloadManager.stopTrackingPlaylist(trackedPlaylistId).join()
                songs.forEach { song ->
                    val status = activeStates[song.id]?.status
                    if (status != null && status in statuses) {
                        downloadManager.cancel(song).join()
                    }
                }
                Toast.makeText(context, getString(Res.string.download_cancelled), Toast.LENGTH_SHORT).show()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                Toast.makeText(context, getString(Res.string.error_unknown), Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun resumeCollection() {
        requireDownloadNotifications {
            scope.launch {
                try {
                    val allSongs = loadAllSongs()
                    val resumeJobs =
                        allSongs
                            .map { it.id }
                            .distinct()
                            .filter { activeStates[it]?.status == TrackDownloadStatus.PAUSED }
                            .map { downloadManager.resume(it) }
                    resumeJobs.joinAll()
                    val hasMissing =
                        allSongs.any { song ->
                            val status = activeStates[song.id]?.status
                            song.id !in downloadedSongIds && status == null
                        }
                    if (hasMissing) {
                        if (trackedPlaylistId != null) downloadManager.trackPlaylist(trackedPlaylistId)
                        downloadManager.downloadAll(allSongs, trackedPlaylistId)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    Toast.makeText(context, getString(Res.string.error_unknown), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun retryCollection() {
        requireDownloadNotifications {
            scope.launch {
                try {
                    val allSongs = loadAllSongs()
                    val retryJobs =
                        allSongs
                            .map { it.id }
                            .distinct()
                            .filter { activeStates[it]?.status == TrackDownloadStatus.FAILED }
                            .map { downloadManager.retryFailed(it) }
                    retryJobs.joinAll()
                    val hasMissing =
                        allSongs.any { song ->
                            val status = activeStates[song.id]?.status
                            song.id !in downloadedSongIds && status == null
                        }
                    if (hasMissing) {
                        if (trackedPlaylistId != null) downloadManager.trackPlaylist(trackedPlaylistId)
                        downloadManager.downloadAll(allSongs, trackedPlaylistId)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    Toast.makeText(context, getString(Res.string.error_unknown), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun removeCollection(ids: Set<String>) {
        scope.launch {
            try {
                if (trackedPlaylistId != null) downloadManager.stopTrackingPlaylist(trackedPlaylistId).join()
                val removed = removeMediaDownloads(ids) { id -> audioCacheManager.removeDownload(id) }
                Toast
                    .makeText(
                        context,
                        getPluralString(Res.plurals.removed_downloads, removed, removed),
                        Toast.LENGTH_SHORT,
                    ).show()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                Toast.makeText(context, getString(Res.string.error_unknown), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val onClick: () -> Unit = {
        when (state.status) {
            CollectionDownloadStatus.EMPTY -> {
                Unit
            }

            CollectionDownloadStatus.NOT_DOWNLOADED,
            CollectionDownloadStatus.PARTIAL,
            -> {
                startDownload()
            }

            CollectionDownloadStatus.DOWNLOADING -> {
                activeDialog = CollectionDownloadDialog.CANCEL
            }

            CollectionDownloadStatus.PAUSED -> {
                activeDialog = CollectionDownloadDialog.PAUSED
            }

            CollectionDownloadStatus.FAILED -> {
                activeDialog = CollectionDownloadDialog.FAILED
            }

            CollectionDownloadStatus.DOWNLOADED -> {
                scope.launch {
                    try {
                        val ids =
                            resolveRemovalIds()
                                .filterTo(mutableSetOf()) { it.isNotBlank() }
                                .ifEmpty { songs.mapTo(mutableSetOf()) { it.id } intersect downloadedSongIds }
                        if (ids.isNotEmpty()) pendingRemovalIds = ids
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        Toast.makeText(context, getString(Res.string.error_unknown), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    val dialogs: @Composable () -> Unit = {
        PopupContent(activeDialog) { dialog ->
            when (dialog) {
                CollectionDownloadDialog.CANCEL -> {
                    AlertDialog(
                        onDismissRequest = { activeDialog = null },
                        title = { Text(stringResource(Res.string.download_cancel_all_title)) },
                        text = {
                            Text(
                                stringResource(
                                    Res.string.download_cancel_all_message,
                                    state.downloadedCount,
                                    state.totalCount,
                                ),
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    activeDialog = null
                                    cancelCollection()
                                },
                                shapes = ButtonDefaults.shapes(),
                            ) { Text(stringResource(Res.string.download_cancel_action)) }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = { activeDialog = null },
                                shapes = ButtonDefaults.shapes(),
                            ) { Text(stringResource(Res.string.download_keep_downloading)) }
                        },
                    )
                }

                CollectionDownloadDialog.PAUSED -> {
                    AlertDialog(
                        onDismissRequest = { activeDialog = null },
                        title = { Text(stringResource(Res.string.download_paused_title)) },
                        text = {
                            Text(
                                stringResource(
                                    Res.string.download_paused_message,
                                    state.downloadedCount,
                                    state.totalCount,
                                ),
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    activeDialog = null
                                    resumeCollection()
                                },
                                shapes = ButtonDefaults.shapes(),
                            ) { Text(stringResource(Res.string.download_resume_action)) }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    activeDialog = null
                                    cancelCollection()
                                },
                                shapes = ButtonDefaults.shapes(),
                            ) { Text(stringResource(Res.string.download_cancel_action)) }
                        },
                    )
                }

                CollectionDownloadDialog.FAILED -> {
                    AlertDialog(
                        onDismissRequest = { activeDialog = null },
                        title = { Text(stringResource(Res.string.download_failed_title)) },
                        text = {
                            Text(
                                stringResource(
                                    Res.string.download_failed_message,
                                    state.failedCount,
                                    state.totalCount,
                                ),
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    activeDialog = null
                                    retryCollection()
                                },
                                shapes = ButtonDefaults.shapes(),
                            ) { Text(stringResource(Res.string.download_retry_action)) }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    activeDialog = null
                                    cancelCollection(cancelFailed = true)
                                },
                                shapes = ButtonDefaults.shapes(),
                            ) { Text(stringResource(Res.string.download_cancel_action)) }
                        },
                    )
                }
            }
        }
        PopupContent(pendingRemovalIds) { ids ->
            AlertDialog(
                onDismissRequest = { pendingRemovalIds = null },
                title = { Text(pluralStringResource(Res.plurals.stored_remove_selected_title, ids.size, ids.size)) },
                text = { Text(stringResource(Res.string.stored_remove_selected_message)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            pendingRemovalIds = null
                            removeCollection(ids)
                        },
                        shapes = ButtonDefaults.shapes(),
                    ) { Text(stringResource(Res.string.remove)) }
                },
                dismissButton = {
                    TextButton(
                        onClick = { pendingRemovalIds = null },
                        shapes = ButtonDefaults.shapes(),
                    ) { Text(stringResource(Res.string.cancel)) }
                },
            )
        }
    }

    return CollectionDownloadController(
        state = state,
        onClick = onClick,
        dialogs = dialogs,
    )
}
