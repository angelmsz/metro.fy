package com.metrolist.desktop.spotifyimport

import com.metrolist.desktop.state.app.AppState
import com.metrolist.desktop.state.auth.AuthState
import com.metrolist.desktop.state.content.LibraryContentState
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.favorites
import com.metrolist.shared.generated.resources.import_error_resolution_failed
import com.metrolist.shared.generated.resources.playlist_import_success
import com.metrolist.shared.playlistimport.ImportErrorKey
import com.metrolist.shared.playlistimport.ImportException
import com.metrolist.shared.playlistimport.ImportProgressState
import com.metrolist.shared.playlistimport.ImportSourceType
import com.metrolist.shared.playlistimport.PendingImportDestinationKind
import com.metrolist.shared.playlistimport.PendingImportPauseReason
import com.metrolist.shared.playlistimport.PendingImportSnapshot
import com.metrolist.shared.playlistimport.PendingImportStore
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.playlistimport.PlaylistImportManager.Destination
import com.metrolist.shared.playlistimport.PlaylistImportStatusManager
import com.metrolist.shared.playlistimport.UnifiedPlaylistImporter
import com.metrolist.shared.playlistimport.toPendingTrack
import com.metrolist.shared.spotifyimport.SpotifyImportManager
import com.metrolist.shared.spotifyimport.SpotifyImportOperationGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import java.util.Locale
import java.util.logging.Logger
import kotlin.time.Clock

internal class DesktopPlaylistImportExecutor(
    private val playlistManager: PlaylistImportManager,
    private val providerName: String,
    private val provider: ImportSourceType,
    private val logger: Logger,
    private val onDismissRequest: () -> Unit,
    private val onStatus: (String) -> Unit,
    private val noMatchedSongs: String,
    private val importFailed: String,
    private val importedAll: String,
    private val importedPartial: String,
    private val importedNone: String,
    private val canceled: String,
    private val allAlreadyInDestination: String,
) {
    fun importBatch(sourcePlaylists: List<SpotifyImportManager.LoadedPlaylist>) {
        onDismissRequest()
        AppState.scope.launch {
            if (!SpotifyImportOperationGate.tryStart()) return@launch
            var importedPlaylists = 0
            var importedSongs = 0
            var failedPlaylists = 0
            try {
                sourcePlaylists.forEachIndexed { index, playlist ->
                    val statusId =
                        PlaylistImportStatusManager.startImport(
                            playlistTitle = playlist.name,
                            source = "$providerName (${index + 1}/${sourcePlaylists.size})",
                            job = currentCoroutineContext()[Job],
                        )

                    try {
                        // Signed-out batches have no YouTube Music account to create playlists in.
                        val batchDestination = if (AuthState.isSignedIn) Destination.NewSynced else Destination.NewLocal
                        importedSongs +=
                            importPlaylist(statusId, playlist, batchDestination, playlist.name, playlist.image).importedTracks
                        importedPlaylists++
                    } catch (error: CancellationException) {
                        PlaylistImportStatusManager.finishCancellation(statusId, error)
                        throw error
                    } catch (error: Exception) {
                        logger.warning(
                            "Failed to import playlist '${playlist.name}' (${index + 1}/${sourcePlaylists.size}): ${error.message}",
                        )
                        (error as? PlaylistImportManager.IncompleteImportException)?.let {
                            importedSongs += it.importedSongCount
                        }
                        PlaylistImportStatusManager.fail(
                            statusId,
                            ImportProgressState.Failed(importFailureMessage(error)),
                        )
                        failedPlaylists++
                    }
                }
                if (importedPlaylists > 0 || importedSongs > 0) LibraryContentState.fetchLibraryData(force = true)
                onStatus(
                    when {
                        importedPlaylists == sourcePlaylists.size -> {
                            formatResource(importedAll, importedPlaylists, importedSongs)
                        }

                        importedPlaylists > 0 -> {
                            formatResource(importedPartial, importedPlaylists, sourcePlaylists.size, importedSongs, failedPlaylists)
                        }

                        else -> {
                            importedNone
                        }
                    },
                )
            } catch (_: CancellationException) {
                if (importedPlaylists > 0) {
                    LibraryContentState.fetchLibraryData(force = true)
                    onStatus(formatResource(canceled, importedPlaylists, sourcePlaylists.size))
                }
            } finally {
                SpotifyImportOperationGate.finish()
            }
        }
    }

    fun importSingle(
        sourcePlaylists: List<SpotifyImportManager.LoadedPlaylist>,
        destination: Destination,
        name: String,
    ) {
        val source = sourcePlaylists.singleOrNull() ?: return
        onDismissRequest()
        AppState.scope.launch {
            if (!SpotifyImportOperationGate.tryStart()) return@launch
            val statusId =
                PlaylistImportStatusManager.startImport(
                    playlistTitle = source.name,
                    source = providerName,
                    job = currentCoroutineContext()[Job],
                )
            try {
                val destinationName =
                    when (destination) {
                        Destination.Favorites -> getString(Res.string.favorites)
                        is Destination.EXISTING -> destination.playlist.name
                        else -> name
                    }
                val importedSongs =
                    importPlaylist(statusId, source, destination, destinationName).importedTracks
                LibraryContentState.fetchLibraryData(force = true)
                onStatus(
                    if (importedSongs == 0) {
                        allAlreadyInDestination
                    } else {
                        getPluralString(Res.plurals.playlist_import_success, importedSongs, importedSongs)
                    },
                )
            } catch (error: CancellationException) {
                PlaylistImportStatusManager.finishCancellation(statusId, error)
            } catch (error: Exception) {
                logger.warning("Failed to import playlist '$name': ${error.message}")
                PlaylistImportStatusManager.fail(
                    statusId,
                    ImportProgressState.Failed(importFailureMessage(error)),
                )
                (error as? PlaylistImportManager.IncompleteImportException)?.let {
                    if (it.importedSongCount > 0) LibraryContentState.fetchLibraryData(force = true)
                }
                onStatus(importFailureMessage(error))
            } finally {
                SpotifyImportOperationGate.finish()
            }
        }
    }

    /** Matches and saves [source], reporting to [statusId], and returns the completed import state. */
    private suspend fun importPlaylist(
        statusId: String,
        source: SpotifyImportManager.LoadedPlaylist,
        destination: Destination,
        destinationName: String,
        coverUrl: String? = null,
    ): ImportProgressState.Completed {
        val tracks =
            source.tracks.map {
                PlaylistImportManager.CsvTrack(it.title, it.artist, null, album = it.album, durationSeconds = it.durationSeconds)
            }
        val effectiveCoverUrl = coverUrl ?: source.image
        if (!destination.isRemote) {
            val progressive =
                playlistManager
                    .importTracksProgressively(
                        name = source.name,
                        tracks = tracks,
                        destination = destination,
                        provider = provider,
                        coverUrl = effectiveCoverUrl,
                        description = source.description,
                        onResolving = { resolved, total, currentTrack ->
                            PlaylistImportStatusManager.updateProgress(
                                statusId,
                                ImportProgressState.ResolvingTracks(
                                    resolved = resolved,
                                    total = total,
                                    currentTrackTitle = currentTrack?.title.orEmpty(),
                                    currentTrackArtist = currentTrack?.artist.orEmpty(),
                                ),
                            )
                        },
                        onSaving = { imported, total, _ ->
                            PlaylistImportStatusManager.updateProgress(
                                statusId,
                                ImportProgressState.SavingToLibrary(imported, total),
                            )
                        },
                    ).getOrThrow()
            val playlistId = progressive.result.playlist.id
            var pendingImportId: String? = null
            var pausedReason: PendingImportPauseReason? = null
            var pausedResumeAtEpochMs = 0L
            if (progressive.pendingTracks.isNotEmpty()) {
                val nowEpochMs = Clock.System.now().toEpochMilliseconds()
                val pauseReason = progressive.pauseReason ?: PendingImportPauseReason.RATE_LIMITED
                val pausedPlaylistId =
                    if (destination == Destination.Favorites) {
                        PlaylistEntity.LIKED_PLAYLIST_ID
                    } else {
                        playlistId.takeIf {
                            progressive.resolvedSongCount > 0 || destination is Destination.EXISTING
                        }
                    }
                val destinationKind =
                    when (destination) {
                        Destination.Favorites -> PendingImportDestinationKind.FAVORITES
                        is Destination.EXISTING -> PendingImportDestinationKind.EXISTING
                        else -> PendingImportDestinationKind.LOCAL
                    }
                val snapshot =
                    PendingImportSnapshot(
                        id = PendingImportStore.nextSnapshotId(),
                        playlistId = pausedPlaylistId,
                        playlistTitle = source.name,
                        source = providerName,
                        providerName = provider.name,
                        destinationKind = destinationKind,
                        coverUrl = effectiveCoverUrl,
                        description = source.description,
                        sourceImportId = null,
                        totalSourceTracks = tracks.size,
                        importedSoFar = progressive.result.importedSongCount,
                        resolvedSoFar = progressive.resolvedSongCount,
                        remainingTracks = progressive.pendingTracks.map { it.toPendingTrack() },
                        pausedAtEpochMs = nowEpochMs,
                        resumeAfterEpochMs = progressive.resumeAfterEpochMs.coerceAtLeast(nowEpochMs + 60_000L),
                        pauseReason = pauseReason,
                    )
                PendingImportStore.save(snapshot)
                pendingImportId = snapshot.id
                pausedReason = snapshot.pauseReason
                pausedResumeAtEpochMs = snapshot.resumeAfterEpochMs
                PlaylistImportStatusManager.pause(
                    statusId,
                    ImportProgressState.Paused(
                        playlistTitle = source.name,
                        totalSourceTracks = snapshot.totalSourceTracks,
                        resolvedTracks = snapshot.resolvedSoFar,
                        importedTracks = snapshot.importedSoFar,
                        pendingTracksCount = snapshot.remainingTracks.size,
                        destinationName = destinationName,
                        resumeAtEpochMs = snapshot.resumeAfterEpochMs,
                        reason = snapshot.pauseReason,
                        playlistId = snapshot.playlistId,
                        pendingImportId = snapshot.id,
                    ),
                )
            }
            val completed =
                ImportProgressState.Completed(
                    playlistTitle = source.name,
                    totalSourceTracks = tracks.size,
                    resolvedTracks = progressive.resolvedSongCount,
                    importedTracks = progressive.result.importedSongCount,
                    destinationName = destinationName,
                    unresolvedTracks = progressive.unresolvedTracks,
                    reviewTracks = progressive.reviewTracks,
                    playlistId = playlistId,
                    provider = provider,
                    pendingTracks = progressive.pendingTracks,
                    pendingImportId = pendingImportId,
                    pausedReason = pausedReason,
                    resumeAtEpochMs = pausedResumeAtEpochMs,
                )
            if (progressive.pendingTracks.isEmpty()) {
                PlaylistImportStatusManager.complete(statusId, completed)
            }
            return completed
        }
        val batch =
            playlistManager.resolveImportTracksDetailed(tracks, destination, provider) { resolved, total, _ ->
                PlaylistImportStatusManager.updateProgress(
                    statusId,
                    ImportProgressState.ResolvingTracks(
                        resolved = resolved,
                        total = total,
                        currentTrackTitle = tracks.getOrNull(resolved)?.title.orEmpty(),
                        currentTrackArtist = tracks.getOrNull(resolved)?.artist.orEmpty(),
                    ),
                )
            }
        val matches = batch.matches
        if (matches.isEmpty() && batch.pendingTracks.isEmpty()) {
            throw IllegalStateException(noMatchedSongs)
        }
        var playlistId: String? = null
        var importedTracks = 0
        var resolvedTracks = 0
        var reviewTracks = emptyList<PlaylistImportManager.TrackReviewEntry>()
        if (matches.isNotEmpty()) {
            PlaylistImportStatusManager.updateProgress(
                statusId,
                ImportProgressState.SavingToLibrary(0, matches.size),
            )
            val result =
                playlistManager
                    .importResolvedTracks(
                        destinationName,
                        matches,
                        destination,
                        provider,
                        coverUrl = effectiveCoverUrl,
                        description = source.description,
                    ) { imported, total, _ ->
                        PlaylistImportStatusManager.updateProgress(
                            statusId,
                            ImportProgressState.SavingToLibrary(imported, total),
                        )
                    }.getOrThrow()
            playlistId = result.playlist.id
            importedTracks = result.importedSongCount
            resolvedTracks = matches.size
            reviewTracks =
                batch.reviewTracks.map {
                    it.copy(playlistId = result.playlist.id, provider = provider)
                }
        }
        var pendingImportId: String? = null
        var pausedReason: PendingImportPauseReason? = null
        var pausedResumeAtEpochMs = 0L
        if (batch.pendingTracks.isNotEmpty()) {
            val nowEpochMs = Clock.System.now().toEpochMilliseconds()
            val pauseReason = batch.pauseReason ?: PendingImportPauseReason.RATE_LIMITED
            val snapshot =
                PendingImportSnapshot(
                    id = PendingImportStore.nextSnapshotId(),
                    playlistId = playlistId,
                    playlistTitle = source.name,
                    source = providerName,
                    providerName = provider.name,
                    destinationKind =
                        if (destination is Destination.EXISTING) {
                            PendingImportDestinationKind.EXISTING
                        } else {
                            PendingImportDestinationKind.SYNCED
                        },
                    coverUrl = effectiveCoverUrl,
                    description = source.description,
                    sourceImportId = null,
                    totalSourceTracks = tracks.size,
                    importedSoFar = importedTracks,
                    resolvedSoFar = resolvedTracks,
                    remainingTracks = batch.pendingTracks.map { it.toPendingTrack() },
                    pausedAtEpochMs = nowEpochMs,
                    resumeAfterEpochMs = batch.resumeAfterEpochMs.coerceAtLeast(nowEpochMs + 60_000L),
                    pauseReason = pauseReason,
                )
            PendingImportStore.save(snapshot)
            pendingImportId = snapshot.id
            pausedReason = snapshot.pauseReason
            pausedResumeAtEpochMs = snapshot.resumeAfterEpochMs
            PlaylistImportStatusManager.pause(
                statusId,
                ImportProgressState.Paused(
                    playlistTitle = source.name,
                    totalSourceTracks = snapshot.totalSourceTracks,
                    resolvedTracks = snapshot.resolvedSoFar,
                    importedTracks = snapshot.importedSoFar,
                    pendingTracksCount = snapshot.remainingTracks.size,
                    destinationName = destinationName,
                    resumeAtEpochMs = snapshot.resumeAfterEpochMs,
                    reason = snapshot.pauseReason,
                    playlistId = snapshot.playlistId,
                    pendingImportId = snapshot.id,
                ),
            )
        }
        val completed =
            ImportProgressState.Completed(
                playlistTitle = source.name,
                totalSourceTracks = tracks.size,
                resolvedTracks = resolvedTracks,
                importedTracks = importedTracks,
                destinationName = destinationName,
                unresolvedTracks = batch.unresolvedTracks,
                reviewTracks = reviewTracks,
                playlistId = playlistId,
                provider = provider,
                pendingTracks = batch.pendingTracks,
                pendingImportId = pendingImportId,
                pausedReason = pausedReason,
                resumeAtEpochMs = pausedResumeAtEpochMs,
            )
        if (batch.pendingTracks.isEmpty()) {
            PlaylistImportStatusManager.complete(statusId, completed)
        }
        return completed
    }

    fun resumePending(
        snapshot: PendingImportSnapshot,
        database: MusicDatabase,
    ) {
        onDismissRequest()
        AppState.scope.launch {
            if (!SpotifyImportOperationGate.tryStart()) return@launch
            val statusId =
                PlaylistImportStatusManager.startImport(
                    playlistTitle = snapshot.playlistTitle,
                    source = snapshot.source,
                    job = currentCoroutineContext()[Job],
                )
            try {
                val completed =
                    resumePendingPlaylistImport(
                        playlistManager = playlistManager,
                        database = database,
                        snapshot = snapshot,
                        statusId = statusId,
                        fallbackProvider = provider,
                    )
                if (completed.importedTracks > 0) LibraryContentState.fetchLibraryData(force = true)
                if (completed.pendingTracks.isEmpty()) {
                    PlaylistImportStatusManager.complete(statusId, completed)
                }
                onStatus(
                    if (completed.importedTracks == 0) {
                        allAlreadyInDestination
                    } else {
                        getPluralString(Res.plurals.playlist_import_success, completed.importedTracks, completed.importedTracks)
                    },
                )
            } catch (error: CancellationException) {
                PlaylistImportStatusManager.finishCancellation(statusId, error)
            } catch (error: Exception) {
                logger.warning("Failed to resume playlist import '${snapshot.playlistTitle}': ${error.message}")
                PlaylistImportStatusManager.fail(
                    statusId,
                    ImportProgressState.Failed(importFailureMessage(error)),
                )
                onStatus(importFailureMessage(error))
            } finally {
                SpotifyImportOperationGate.finish()
            }
        }
    }

    private suspend fun importFailureMessage(error: Exception): String =
        if (error is ImportException && error.errorKey == ImportErrorKey.ResolutionFailed) {
            getString(Res.string.import_error_resolution_failed)
        } else {
            error.message ?: importFailed
        }

    private fun formatResource(
        template: String,
        vararg values: Any,
    ) = String.format(Locale.getDefault(), template, *values)
}

internal suspend fun resumePendingPlaylistImport(
    playlistManager: PlaylistImportManager,
    database: MusicDatabase,
    snapshot: PendingImportSnapshot,
    statusId: String,
    fallbackProvider: ImportSourceType? = null,
): ImportProgressState.Completed {
    val destination = resolvePendingImportDestination(database, snapshot)
    val provider =
        snapshot.providerName?.let { name ->
            runCatching { ImportSourceType.valueOf(name) }.getOrNull()
        } ?: fallbackProvider
    return UnifiedPlaylistImporter
        .executeImport(
            manager = playlistManager,
            title = snapshot.playlistTitle,
            tracks = snapshot.remainingTracks.map { it.toCsvTrack() },
            destination = destination,
            provider = provider,
            coverUrl = snapshot.coverUrl,
            description = snapshot.description,
            sourceImportId = snapshot.sourceImportId,
            source = snapshot.source,
            existingPendingImportId = snapshot.id,
            priorTotalSourceTracks = snapshot.totalSourceTracks,
            priorImportedTracks = snapshot.importedSoFar,
            priorResolvedTracks = snapshot.resolvedSoFar,
            onStateUpdate = { state ->
                if (state is ImportProgressState.Paused) {
                    PlaylistImportStatusManager.pause(statusId, state)
                } else {
                    PlaylistImportStatusManager.updateProgress(statusId, state)
                }
            },
        ).getOrThrow()
}

private suspend fun resolvePendingImportDestination(
    database: MusicDatabase,
    snapshot: PendingImportSnapshot,
): Destination =
    when (snapshot.destinationKind) {
        PendingImportDestinationKind.FAVORITES -> {
            Destination.Favorites
        }

        PendingImportDestinationKind.SYNCED -> {
            val existing =
                snapshot.playlistId
                    ?.let { playlistId ->
                        withContext(Dispatchers.IO) {
                            database.dao().findPlaylistEntity(playlistId)
                        }
                    }?.takeIf { it.isEditable }
            existing?.let { Destination.EXISTING(it) } ?: Destination.NewSynced
        }

        PendingImportDestinationKind.LOCAL,
        PendingImportDestinationKind.EXISTING,
        -> {
            val existing =
                snapshot.playlistId
                    ?.let { playlistId ->
                        withContext(Dispatchers.IO) {
                            database.dao().findPlaylistEntity(playlistId)
                        }
                    }?.takeIf { it.isEditable }
            existing?.let { Destination.EXISTING(it) } ?: Destination.NewLocal
        }
    }
