package com.metrolist.android.spotifyimport

import com.metrolist.android.playlistimport.AndroidPlaylistImportTransfer
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.liked_songs
import com.metrolist.shared.playlist.PlaylistChanges
import com.metrolist.shared.playlistimport.ImportErrorKey
import com.metrolist.shared.playlistimport.ImportException
import com.metrolist.shared.playlistimport.ImportPriority
import com.metrolist.shared.playlistimport.ImportRateLimitController
import com.metrolist.shared.playlistimport.ImportSourceType
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.recommendations.MetrofyRecommendationEngine
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.spotifyimport.SpotifyImportManager
import com.metrolist.shared.state.GlobalYouTubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import meow.nyx.spotlib.PlaylistMeta
import meow.nyx.spotlib.PlaylistSource
import org.jetbrains.compose.resources.getString
import timber.log.Timber
import kotlin.time.Clock

sealed interface SpotifyAutoSyncState {
    data object Idle : SpotifyAutoSyncState

    data object Syncing : SpotifyAutoSyncState

    data class Completed(
        val addedTracks: Int,
        val syncedPlaylists: Int,
    ) : SpotifyAutoSyncState

    data class Error(
        val message: String,
    ) : SpotifyAutoSyncState
}

object SpotifyAutoSyncManager {
    private const val TAG = "SpotifyAutoSync"
    private const val MIN_SYNC_INTERVAL_MS = 15L * 60L * 1000L

    private val syncMutex = Mutex()
    private val attemptedUnmatchedKeysByPlaylist = mutableMapOf<String, MutableSet<String>>()
    private val _state = MutableStateFlow<SpotifyAutoSyncState>(SpotifyAutoSyncState.Idle)
    val state: StateFlow<SpotifyAutoSyncState> = _state.asStateFlow()

    private data class SyncOutcome(
        val addedTracks: Int = 0,
        val metadataUpdated: Boolean = false,
        val rateLimitPaused: Boolean = false,
    )

    private fun isManualImportActive(): Boolean =
        AndroidPlaylistImportTransfer.isRunning() || ImportRateLimitController.shared.isManualActive()

    suspend fun syncIfDue(
        database: MusicDatabase,
        force: Boolean = false,
    ) {
        if (!force && !Settings.shared.spotifyAutoSyncEnabled) return
        if (!force && isManualImportActive()) {
            Timber.tag(TAG).d("Skipping Spotify auto-sync while a manual playlist import is active")
            return
        }
        if (Settings.shared.spotifySession.isBlank()) return
        val nowMs = System.currentTimeMillis()
        if (!force && nowMs - Settings.shared.spotifyLastAutoSyncAt < MIN_SYNC_INTERVAL_MS) return
        if (!syncMutex.tryLock()) return

        try {
            withContext(Dispatchers.IO) {
                _state.value = SpotifyAutoSyncState.Syncing
                Timber.tag(TAG).i("Starting incremental Spotify sync (force=%s)", force)

                val syncResult =
                    runCatching {
                        val restored = androidSpotifyImportManager.restorePersistedSession()
                        if (!restored) {
                            Timber.tag(TAG).d("Skipping Spotify sync: persisted session could not be restored")
                            _state.value = SpotifyAutoSyncState.Idle
                            return@withContext
                        }

                        val spotifyPlaylists = androidSpotifyImportManager.loadPlaylists()
                        val localPlaylists = database.dao().allPlaylists().first()
                        val importManager =
                            PlaylistImportManager(
                                database = database,
                                repository = GlobalYouTubeRepository.instance,
                                priority = ImportPriority.BACKGROUND,
                            )

                        val byImportSource =
                            localPlaylists
                                .mapNotNull { playlist -> playlist.importSourceId?.let { it to playlist } }
                                .toMap()
                                .toMutableMap()
                        val unlinkedPlaylists =
                            localPlaylists.filter { it.importSourceId == null && it.isEditable }
                        val boundPlaylistIds = mutableSetOf<String>()

                        var totalAddedTracks = 0
                        var totalSyncedPlaylists = 0
                        var rateLimitPaused = false

                        for (meta in spotifyPlaylists) {
                            if (!force && isManualImportActive()) {
                                Timber.tag(TAG).i("Pausing Spotify auto-sync because a manual playlist import started")
                                _state.value = SpotifyAutoSyncState.Idle
                                return@withContext
                            }
                            when (meta.source) {
                                PlaylistSource.LIKED_SONGS -> {
                                    val outcome = syncLikedSongs(database, importManager, meta, force)
                                    if (outcome.addedTracks > 0) {
                                        totalAddedTracks += outcome.addedTracks
                                        totalSyncedPlaylists++
                                    }
                                    if (outcome.rateLimitPaused) {
                                        rateLimitPaused = true
                                        break
                                    }
                                }

                                PlaylistSource.PLAYLIST -> {
                                    val sourceId = "spotify:${meta.uri}"
                                    var existing =
                                        byImportSource[sourceId]
                                            ?: unlinkedPlaylists.firstOrNull { candidate ->
                                                candidate.id !in boundPlaylistIds &&
                                                    candidate.name.trim().equals(meta.name.trim(), ignoreCase = true)
                                            }
                                    if (existing == null || !existing.isEditable) continue

                                    if (existing.importSourceId == null) {
                                        database.dao().bindPlaylistImportSource(existing.id, sourceId)
                                        existing = existing.copy(importSourceId = sourceId)
                                        byImportSource[sourceId] = existing
                                        boundPlaylistIds += existing.id
                                        Timber.tag(TAG).i("Linked local playlist '%s' to %s", existing.name, sourceId)
                                    }

                                    val outcome = syncPlaylist(database, importManager, meta, existing, force)
                                    if (outcome.addedTracks > 0 || outcome.metadataUpdated) {
                                        totalAddedTracks += outcome.addedTracks
                                        totalSyncedPlaylists++
                                    }
                                    if (outcome.rateLimitPaused) {
                                        rateLimitPaused = true
                                        break
                                    }
                                }
                            }
                        }

                        if (totalAddedTracks > 0) {
                            MetrofyRecommendationEngine.default.invalidate()
                        }
                        if (rateLimitPaused) {
                            Timber.tag(TAG).w("Pausing Spotify auto-sync after a rate limit or block pause")
                            Settings.shared.spotifyLastAutoSyncAt = System.currentTimeMillis()
                            _state.value = SpotifyAutoSyncState.Idle
                            return@withContext
                        }
                        Settings.shared.spotifyLastAutoSyncAt = System.currentTimeMillis()
                        _state.value =
                            SpotifyAutoSyncState.Completed(
                                addedTracks = totalAddedTracks,
                                syncedPlaylists = totalSyncedPlaylists,
                            )
                        Timber.tag(TAG).i(
                            "Spotify incremental sync finished: addedTracks=%d, syncedPlaylists=%d",
                            totalAddedTracks,
                            totalSyncedPlaylists,
                        )
                    }

                syncResult.onFailure { error ->
                    if (error is CancellationException) {
                        _state.value = SpotifyAutoSyncState.Idle
                        throw error
                    }
                    Timber.tag(TAG).w(error, "Spotify incremental sync failed")
                    _state.value = SpotifyAutoSyncState.Error(error.message.orEmpty())
                }
            }
        } finally {
            syncMutex.unlock()
        }
    }

    private suspend fun syncLikedSongs(
        database: MusicDatabase,
        importManager: PlaylistImportManager,
        meta: PlaylistMeta,
        force: Boolean,
    ): SyncOutcome {
        val loaded =
            loadPlaylistSafely(meta) ?: return SyncOutcome()
        val csvTracks = loaded.tracks.toCsvTracks()
        val existingKeys =
            database
                .importTrackMatchDao()
                .importTrackMatches(PlaylistEntity.LIKED_PLAYLIST_ID, ImportSourceType.SPOTIFY.name)
                .mapTo(hashSetOf()) { it.trackKey }
        val skippedKeys = skippedUnmatchedKeys(PlaylistEntity.LIKED_PLAYLIST_ID, force)
        val newTracks =
            csvTracks.filter { track ->
                val key = track.matchKey()
                key !in existingKeys && key !in skippedKeys
            }
        if (newTracks.isEmpty()) return SyncOutcome()

        Timber.tag(TAG).i("Syncing %d new Spotify liked songs", newTracks.size)
        val playlistName = loaded.name.ifBlank { getString(Res.string.liked_songs) }
        val result =
            importManager.importTracksProgressively(
                name = playlistName,
                tracks = newTracks,
                destination = PlaylistImportManager.Destination.Favorites,
                provider = ImportSourceType.SPOTIFY,
            )
        recordProgressiveUnmatchedKeys(PlaylistEntity.LIKED_PLAYLIST_ID, newTracks, result)
        val progressive = result.getOrNull()
        return SyncOutcome(
            addedTracks = result.extractImportedCount(),
            rateLimitPaused =
                progressive != null &&
                    (progressive.pendingTracks.isNotEmpty() || progressive.pausedForRateLimit),
        )
    }

    private suspend fun syncPlaylist(
        database: MusicDatabase,
        importManager: PlaylistImportManager,
        meta: PlaylistMeta,
        existing: PlaylistEntity,
        force: Boolean,
    ): SyncOutcome {
        val loaded =
            loadPlaylistSafely(meta) ?: return SyncOutcome()
        val csvTracks = loaded.tracks.toCsvTracks()
        val existingKeys =
            database
                .importTrackMatchDao()
                .importTrackMatches(existing.id, ImportSourceType.SPOTIFY.name)
                .mapTo(hashSetOf()) { it.trackKey }
        val skippedKeys = skippedUnmatchedKeys(existing.id, force)
        val newTracks =
            csvTracks.filter { track ->
                val key = track.matchKey()
                key !in existingKeys && key !in skippedKeys
            }

        if (newTracks.isNotEmpty()) {
            Timber.tag(TAG).i("Syncing %d new tracks into playlist '%s'", newTracks.size, existing.name)
            val destination = PlaylistImportManager.Destination.EXISTING(existing)
            val outcome =
                if (!destination.isRemote) {
                    val result =
                        importManager.importTracksProgressively(
                            name = existing.name,
                            tracks = newTracks,
                            destination = destination,
                            provider = ImportSourceType.SPOTIFY,
                            coverUrl = loaded.image,
                            description = loaded.description,
                        )
                    recordProgressiveUnmatchedKeys(existing.id, newTracks, result)
                    val progressive = result.getOrNull()
                    val added = result.extractImportedCount()
                    SyncOutcome(
                        addedTracks = added,
                        metadataUpdated = added > 0,
                        rateLimitPaused =
                            progressive != null &&
                                (progressive.pendingTracks.isNotEmpty() || progressive.pausedForRateLimit),
                    )
                } else {
                    val batch =
                        importManager.resolveImportTracksDetailed(
                            tracks = newTracks,
                            destination = destination,
                            provider = ImportSourceType.SPOTIFY,
                        )
                    val matches = batch.matches
                    updateAttemptedUnmatchedKeys(existing.id, newTracks, batch.unresolvedTracks)
                    val added =
                        if (matches.isEmpty()) {
                            0
                        } else {
                            importManager
                                .importResolvedTracks(
                                    name = existing.name,
                                    matches = matches,
                                    destination = destination,
                                    provider = ImportSourceType.SPOTIFY,
                                    coverUrl = loaded.image,
                                    description = loaded.description,
                                ).extractResolvedImportedCount()
                        }
                    SyncOutcome(
                        addedTracks = added,
                        metadataUpdated = added > 0,
                        rateLimitPaused = batch.pendingTracks.isNotEmpty() || batch.pausedForRateLimit,
                    )
                }
            return outcome
        }

        val normalizedCover = loaded.image?.takeIf(String::isNotBlank)
        val normalizedDescription = loaded.description?.takeIf(String::isNotBlank)
        val coverChanged = normalizedCover != null && normalizedCover != existing.customThumbnailUrl
        val descriptionChanged = normalizedDescription != null && normalizedDescription != existing.description
        if (!coverChanged && !descriptionChanged) return SyncOutcome()

        val now = Clock.System.now().toLocalDateTime(TimeZone.UTC)
        val updated =
            existing.copy(
                thumbnailUrl = normalizedCover ?: existing.thumbnailUrl,
                customThumbnailUrl = normalizedCover ?: existing.customThumbnailUrl,
                description = normalizedDescription ?: existing.description,
                lastUpdateTime = now,
            )
        database.dao().upsert(updated)
        if (updated.isLocal) PlaylistChanges.notifyChanged(updated.id)
        Timber.tag(TAG).d("Updated metadata for playlist '%s'", existing.name)
        return SyncOutcome(metadataUpdated = true)
    }

    private fun skippedUnmatchedKeys(
        playlistId: String,
        force: Boolean,
    ): Set<String> {
        if (force) return emptySet()
        return synchronized(attemptedUnmatchedKeysByPlaylist) {
            attemptedUnmatchedKeysByPlaylist[playlistId]?.toSet().orEmpty()
        }
    }

    private fun recordProgressiveUnmatchedKeys(
        playlistId: String,
        attemptedTracks: List<PlaylistImportManager.CsvTrack>,
        result: Result<PlaylistImportManager.ProgressiveImportResult>,
    ) {
        val progressive = result.getOrNull()
        if (progressive != null) {
            val pendingKeys = progressive.pendingTracks.mapTo(hashSetOf()) { it.matchKey() }
            val unresolved =
                progressive.unresolvedTracks.filterNot { it.matchKey() in pendingKeys }
            updateAttemptedUnmatchedKeys(playlistId, attemptedTracks, unresolved)
            return
        }
        val error = result.exceptionOrNull()
        val rootCause = (error as? PlaylistImportManager.IncompleteImportException)?.cause ?: error
        if ((rootCause as? ImportException)?.errorKey == ImportErrorKey.NoLibraryMatches) {
            updateAttemptedUnmatchedKeys(playlistId, attemptedTracks, attemptedTracks)
        }
    }

    private fun updateAttemptedUnmatchedKeys(
        playlistId: String,
        attemptedTracks: List<PlaylistImportManager.CsvTrack>,
        unresolvedTracks: List<PlaylistImportManager.CsvTrack>,
    ) {
        val unresolvedKeys = unresolvedTracks.mapTo(hashSetOf()) { it.matchKey() }
        val resolvedKeys =
            attemptedTracks
                .map { it.matchKey() }
                .filterTo(hashSetOf()) { it !in unresolvedKeys }
        synchronized(attemptedUnmatchedKeysByPlaylist) {
            val bucket = attemptedUnmatchedKeysByPlaylist.getOrPut(playlistId) { hashSetOf() }
            bucket.removeAll(resolvedKeys)
            bucket.addAll(unresolvedKeys)
            if (bucket.isEmpty()) attemptedUnmatchedKeysByPlaylist.remove(playlistId)
        }
    }

    private suspend fun loadPlaylistSafely(meta: PlaylistMeta): SpotifyImportManager.LoadedPlaylist? =
        runCatching { androidSpotifyImportManager.loadPlaylist(meta) }
            .onFailure { error ->
                if (error is CancellationException) throw error
                Timber.tag(TAG).w(error, "Skipping Spotify playlist '%s' during auto-sync", meta.name)
            }.getOrNull()

    private fun List<SpotifyImportManager.ImportTrack>.toCsvTracks(): List<PlaylistImportManager.CsvTrack> =
        map { track ->
            PlaylistImportManager.CsvTrack(
                title = track.title,
                artist = track.artist,
                videoId = null,
                album = track.album,
                durationSeconds = track.durationSeconds,
            )
        }

    private fun Result<PlaylistImportManager.ProgressiveImportResult>.extractImportedCount(): Int =
        getOrNull()?.result?.importedSongCount
            ?: (exceptionOrNull() as? PlaylistImportManager.IncompleteImportException)?.importedSongCount
            ?: 0

    private fun Result<PlaylistImportManager.ImportResult>.extractResolvedImportedCount(): Int =
        getOrNull()?.importedSongCount
            ?: (exceptionOrNull() as? PlaylistImportManager.IncompleteImportException)?.importedSongCount
            ?: 0
}
