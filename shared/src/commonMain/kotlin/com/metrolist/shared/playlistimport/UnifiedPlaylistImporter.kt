package com.metrolist.shared.playlistimport

import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.import_default_imported_playlist_title
import com.metrolist.shared.generated.resources.import_source_text_file
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playlistimport.PlaylistImportManager.CancelledImportException
import com.metrolist.shared.playlistimport.PlaylistImportManager.IncompleteImportException
import com.metrolist.shared.recommendations.MetrofyRecommendationEngine
import com.metrolist.shared.youtube.playback.PlaybackEventKind
import com.metrolist.shared.youtube.playback.PlaybackEventLog
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.getString
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds

enum class ImportErrorKey {
    EmptyInput,
    YouTubeDedicatedFlow,
    InvalidYouTubeUrl,
    NoTracksRecognized,
    NoTracksToImport,
    NoLibraryMatches,
    ResolutionFailed,
    IncompleteSource,
    UnsupportedPlaylistEntries,
    LocalFilesRequireLocalPlaylist,
    FileReadFailed,
    TooManyTracks,
    Generic,
}

data class PlaylistImportFallbackTitles(
    val playlist: String,
    val importedPlaylist: String,
    val album: String,
    val track: String,
)

data class ImportedAlbum(
    val title: String,
    val artist: String = "",
    val uri: String? = null,
)

data class ImportedArtist(
    val name: String,
    val uri: String? = null,
)

data class ImportedPlaylistData(
    val title: String,
    val tracks: List<PlaylistImportManager.CsvTrack>,
    val description: String? = null,
    val source: String,
    val provider: ImportSourceType? = null,
    val csv: CsvPlaylist? = null,
    val sourcePlaylistCount: Int = 1,
    val sourceYouTubePlaylistId: String? = null,
    val coverUrl: String? = null,
    val isLikedSongs: Boolean = false,
    val sourceImportId: String? = null,
    val sourceFolderPath: List<String> = emptyList(),
    val savedAlbums: List<ImportedAlbum> = emptyList(),
    val followedArtists: List<ImportedArtist> = emptyList(),
)

sealed interface ImportProgressState {
    data object Idle : ImportProgressState

    data class FetchingMetadata(
        val source: String,
    ) : ImportProgressState

    data class LoadingTracks(
        val source: String,
        val loaded: Int,
        val total: Int?,
    ) : ImportProgressState

    data class ResolvingTracks(
        val resolved: Int,
        val total: Int,
        val currentTrackTitle: String,
        val currentTrackArtist: String,
        val playlistId: String? = null,
        val savedCount: Int = 0,
        val estimatedRemainingSeconds: Int? = null,
    ) : ImportProgressState

    data class CoolingDown(
        val resumeAtEpochMs: Long,
        val resolved: Int,
        val total: Int,
        val playlistId: String? = null,
        val savedCount: Int = 0,
    ) : ImportProgressState

    data class Paused(
        val playlistTitle: String,
        val totalSourceTracks: Int,
        val resolvedTracks: Int,
        val importedTracks: Int,
        val pendingTracksCount: Int,
        val destinationName: String,
        val resumeAtEpochMs: Long,
        val reason: PendingImportPauseReason,
        val playlistId: String? = null,
        val pendingImportId: String? = null,
    ) : ImportProgressState

    data class SavingToLibrary(
        val saved: Int,
        val total: Int,
        val playlistId: String? = null,
    ) : ImportProgressState

    data class Cancelled(
        val saved: Int,
        val destinationName: String,
    ) : ImportProgressState

    data class Completed(
        val playlistTitle: String,
        val totalSourceTracks: Int,
        val resolvedTracks: Int,
        val importedTracks: Int,
        val destinationName: String,
        val unresolvedTracks: List<PlaylistImportManager.CsvTrack> = emptyList(),
        val reviewTracks: List<PlaylistImportManager.TrackReviewEntry> = emptyList(),
        val playlistId: String? = null,
        val provider: ImportSourceType? = null,
        val pendingTracks: List<PlaylistImportManager.CsvTrack> = emptyList(),
        val pendingImportId: String? = null,
        val pausedReason: PendingImportPauseReason? = null,
        val resumeAtEpochMs: Long = 0L,
    ) : ImportProgressState

    data class Failed(
        val message: String,
        val cause: Throwable? = null,
        val errorKey: ImportErrorKey? = null,
    ) : ImportProgressState

    data class DuplicateDetected(
        val existingPlaylistName: String,
        val existingPlaylistId: String,
        val trackCount: Int,
    ) : ImportProgressState
}

enum class ImportSourceType(
    val displayName: String,
) {
    SPOTIFY("Spotify"),
    APPLE_MUSIC("Apple Music"),
    DEEZER("Deezer"),
    YOUTUBE("YouTube Music"),
    TIDAL("Tidal"),
    AMAZON("Amazon Music"),
    FILE_OR_TEXT("File / Text"),
    UNKNOWN("Link / Text"),
}

object UnifiedPlaylistImporter {
    const val DEFAULT_MAX_AUTO_RESUME_ATTEMPTS = 8
    const val MAX_TOTAL_AUTO_RESUMES = 100
    const val AUTO_RESUME_NETWORK_WAIT_TIMEOUT_MS = 90_000L

    private val bareYouTubePlaylistId =
        Regex("""(?:(?:VL)?(?:PL|UU|LL|FL|WL|HL|RD|TL)|OLAK5uy_)[A-Za-z0-9_-]{8,}""", RegexOption.IGNORE_CASE)

    fun detectSource(input: String): ImportSourceType {
        val trimmed = input.trim().lowercase()
        return when {
            SpotifyUrlPlaylistImporter.canHandle(trimmed) -> ImportSourceType.SPOTIFY
            trimmed.contains("music.apple.com") || trimmed.startsWith("pl.") -> ImportSourceType.APPLE_MUSIC
            DeezerPlaylistImporter.canHandle(trimmed) -> ImportSourceType.DEEZER
            trimmed.contains("youtube.com") || trimmed.contains("youtu.be") -> ImportSourceType.YOUTUBE
            trimmed.contains("tidal.com") -> ImportSourceType.TIDAL
            AmazonMusicPlaylistImporter.canHandle(trimmed) -> ImportSourceType.AMAZON
            else -> ImportSourceType.UNKNOWN
        }
    }

    fun isYouTubePlaylistInput(input: String): Boolean {
        val trimmed = input.trim()
        val source = detectSource(trimmed)
        return source == ImportSourceType.YOUTUBE ||
            (source == ImportSourceType.UNKNOWN && trimmed.matches(bareYouTubePlaylistId))
    }

    suspend fun parseFromInput(
        input: String,
        fallbackTitles: PlaylistImportFallbackTitles? = null,
        onProgress: (loaded: Int, total: Int?) -> Unit = { _, _ -> },
    ): Result<ImportedPlaylistData> {
        val trimmed = input.trim()
        if (trimmed.isBlank()) {
            return Result.failure(ImportException(ImportErrorKey.EmptyInput))
        }

        return try {
            val source = detectSource(trimmed)
            val parsed =
                when (source) {
                    ImportSourceType.SPOTIFY -> {
                        SpotifyUrlPlaylistImporter.loadPlaylist(trimmed, fallbackTitles, onProgress)
                    }

                    ImportSourceType.APPLE_MUSIC -> {
                        AppleMusicPlaylistImporter.loadPlaylist(trimmed, fallbackTitles = fallbackTitles, onProgress = onProgress)
                    }

                    ImportSourceType.DEEZER -> {
                        DeezerPlaylistImporter.loadPlaylist(trimmed, fallbackTitles, onProgress)
                    }

                    ImportSourceType.TIDAL -> {
                        if (TidalPlaylistImporter.canHandle(trimmed)) {
                            TidalPlaylistImporter.loadPlaylist(trimmed, fallbackTitles, onProgress)
                        } else {
                            fallbackTextImport(trimmed, source, fallbackTitles)
                        }
                    }

                    ImportSourceType.AMAZON -> {
                        if (AmazonMusicPlaylistImporter.canHandle(trimmed)) {
                            AmazonMusicPlaylistImporter.loadPlaylist(trimmed, fallbackTitles, onProgress)
                        } else {
                            fallbackTextImport(trimmed, source, fallbackTitles)
                        }
                    }

                    ImportSourceType.YOUTUBE -> {
                        val playlistId = PlaylistImportManager.parsePlaylistId(trimmed)
                        if (playlistId != null) {
                            Result.failure(ImportException(ImportErrorKey.YouTubeDedicatedFlow))
                        } else {
                            Result.failure(ImportException(ImportErrorKey.InvalidYouTubeUrl))
                        }
                    }

                    else -> {
                        fallbackTextImport(trimmed, source, fallbackTitles)
                    }
                }
            parsed.map {
                it.copy(
                    provider =
                        source.takeIf { provider ->
                            provider !in setOf(ImportSourceType.UNKNOWN, ImportSourceType.YOUTUBE) &&
                                (provider != ImportSourceType.TIDAL || TidalPlaylistImporter.canHandle(trimmed)) &&
                                (provider != ImportSourceType.AMAZON || AmazonMusicPlaylistImporter.canHandle(trimmed))
                        },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun fallbackTextImport(
        text: String,
        source: ImportSourceType,
        fallbackTitles: PlaylistImportFallbackTitles?,
    ): Result<ImportedPlaylistData> {
        val tracks = UniversalPlaylistParser.parse(text)
        if (tracks.isEmpty()) {
            return Result.failure(ImportException(ImportErrorKey.NoTracksRecognized))
        }
        return Result.success(
            ImportedPlaylistData(
                title = fallbackTitles?.importedPlaylist ?: getString(Res.string.import_default_imported_playlist_title),
                tracks = tracks,
                source = if (source != ImportSourceType.UNKNOWN) source.displayName else getString(Res.string.import_source_text_file),
            ),
        )
    }

    suspend fun checkForDuplicate(
        database: MusicDatabase,
        title: String,
        destination: PlaylistImportManager.Destination,
    ): ImportProgressState.DuplicateDetected? {
        if (destination is PlaylistImportManager.Destination.EXISTING) return null
        if (destination == PlaylistImportManager.Destination.Favorites) return null
        val existing = database.dao().findPlaylistByName(title.trim()) ?: return null
        val songCount = database.dao().playlistSongMaps(existing.id, 0).size
        return ImportProgressState.DuplicateDetected(
            existingPlaylistName = existing.name,
            existingPlaylistId = existing.id,
            trackCount = songCount,
        )
    }

    suspend fun executeImport(
        manager: PlaylistImportManager,
        title: String,
        tracks: List<PlaylistImportManager.CsvTrack>,
        destination: PlaylistImportManager.Destination,
        provider: ImportSourceType? = null,
        sourceYouTubePlaylistId: String? = null,
        coverUrl: String? = null,
        description: String? = null,
        sourceImportId: String? = null,
        sourceFolderPath: List<String> = emptyList(),
        savedAlbums: List<ImportedAlbum> = emptyList(),
        followedArtists: List<ImportedArtist> = emptyList(),
        source: String? = null,
        existingPendingImportId: String? = null,
        priorTotalSourceTracks: Int? = null,
        priorImportedTracks: Int = 0,
        priorResolvedTracks: Int = 0,
        nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
        delayMs: suspend (Long) -> Unit = { delay(it.milliseconds) },
        maxAutoResumeAttempts: Int = DEFAULT_MAX_AUTO_RESUME_ATTEMPTS,
        waitForNetwork: (suspend () -> Unit)? = null,
        onStateUpdate: (ImportProgressState) -> Unit,
    ): Result<ImportProgressState.Completed> {
        return try {
            val hasBookmarks = savedAlbums.isNotEmpty() || followedArtists.isNotEmpty()
            if (tracks.isEmpty() && !hasBookmarks) {
                val failure =
                    ImportProgressState.Failed(
                        message = "",
                        errorKey = ImportErrorKey.NoTracksToImport,
                    )
                onStateUpdate(failure)
                return Result.failure(ImportException(ImportErrorKey.NoTracksToImport))
            }
            val destinationName =
                when (destination) {
                    is PlaylistImportManager.Destination.EXISTING -> destination.playlist.name
                    PlaylistImportManager.Destination.NewLocal -> title
                    PlaylistImportManager.Destination.NewSynced -> title
                    PlaylistImportManager.Destination.Favorites -> title
                }
            if (tracks.isEmpty()) {
                val importedBookmarks = manager.importLibraryBookmarks(savedAlbums, followedArtists)
                if (importedBookmarks > 0) MetrofyRecommendationEngine.default.invalidate()
                val completed =
                    ImportProgressState.Completed(
                        playlistTitle = title,
                        totalSourceTracks = 0,
                        resolvedTracks = 0,
                        importedTracks = 0,
                        destinationName = destinationName,
                    )
                onStateUpdate(completed)
                return Result.success(completed)
            }
            val importedBookmarks = if (hasBookmarks) manager.importLibraryBookmarks(savedAlbums, followedArtists) else 0

            val initialPlaylistId =
                when (destination) {
                    is PlaylistImportManager.Destination.EXISTING -> destination.playlist.id
                    PlaylistImportManager.Destination.Favorites -> PlaylistEntity.LIKED_PLAYLIST_ID
                    else -> null
                }
            onStateUpdate(
                ImportProgressState.ResolvingTracks(
                    resolved = priorResolvedTracks,
                    total = priorTotalSourceTracks ?: tracks.size,
                    currentTrackTitle = tracks.firstOrNull()?.title.orEmpty(),
                    currentTrackArtist = tracks.firstOrNull()?.artist.orEmpty(),
                    playlistId = initialPlaylistId,
                    savedCount = priorImportedTracks,
                    estimatedRemainingSeconds = null,
                ),
            )

            var resolvedCount = 0
            var importedCount = 0
            var unresolvedTracksList: List<PlaylistImportManager.CsvTrack> = emptyList()
            var reviewTracksList: List<PlaylistImportManager.TrackReviewEntry> = emptyList()
            var completedPlaylistId: String? = null
            var pendingTracksList: List<PlaylistImportManager.CsvTrack> = emptyList()
            var pendingReason: PendingImportPauseReason? = null
            var pendingResumeAtEpochMs: Long = 0L
            var pendingSnapshot: PendingImportSnapshot? = null
            if (!destination.isRemote) {
                val effectiveTotal = priorTotalSourceTracks ?: tracks.size
                var totalResolved = priorResolvedTracks
                var totalImported = priorImportedTracks
                val allUnresolved = mutableListOf<PlaylistImportManager.CsvTrack>()
                val allReviewTracks = mutableListOf<PlaylistImportManager.TrackReviewEntry>()
                var activePlaylistId: String? = initialPlaylistId
                var savedCount = totalImported
                var remainingTracks = tracks
                var currentDestination: PlaylistImportManager.Destination = destination
                val snapshotId = existingPendingImportId ?: PendingImportStore.nextSnapshotId()
                var totalAutoResumes = 0
                var consecutiveZeroProgressResumes = 0
                val committedSongCounts = mutableMapOf<String, Int>()
                val etaSamples = ArrayDeque<Pair<Long, Int>>()
                var etaSmoothedRate: Double? = null
                val minEtaTracks = minOf(15, maxOf(5, effectiveTotal / 4))
                val runStartMs = nowMs()
                var hadPauseInRun = false
                val processedAtRunStart = (effectiveTotal - tracks.size).coerceAtLeast(0)
                while (true) {
                    val resolvedBeforeAttempt = totalResolved
                    val processedBeforeAttempt = (effectiveTotal - remainingTracks.size).coerceAtLeast(0)
                    val importedBeforeAttempt = totalImported
                    etaSamples.clear()
                    etaSmoothedRate = null
                    val result =
                        manager
                            .importTracksProgressively(
                                name = title,
                                tracks = remainingTracks,
                                destination = currentDestination,
                                provider = provider,
                                coverUrl = coverUrl,
                                description = description,
                                importSourceId = sourceImportId,
                                appendToExisting =
                                    (
                                        existingPendingImportId != null &&
                                            priorImportedTracks > 0 &&
                                            committedSongCounts.isEmpty()
                                    ),
                                priorSongOccurrences = committedSongCounts.toMap(),
                                onResolving = { resolved, _, currentTrack ->
                                    val currentProcessed = (processedBeforeAttempt + resolved).coerceAtMost(effectiveTotal)
                                    val now = nowMs()
                                    etaSamples.addLast(now to currentProcessed)
                                    while (etaSamples.size > 40) {
                                        etaSamples.removeFirst()
                                    }
                                    while (etaSamples.size > 1 && now - etaSamples.first().first > 45_000L) {
                                        etaSamples.removeFirst()
                                    }
                                    val estimatedRemainingSeconds =
                                        run {
                                            val firstSample = etaSamples.first()
                                            val deltaTracks = currentProcessed - firstSample.second
                                            val deltaMs = now - firstSample.first
                                            if (deltaTracks < minEtaTracks || deltaMs < 10_000L) {
                                                null
                                            } else if (manager.isUnderThrottlePressure()) {
                                                null
                                            } else {
                                                val windowRate = deltaTracks / (deltaMs / 1000.0)
                                                if (windowRate < 0.25) {
                                                    null
                                                } else {
                                                    val breatherFactor =
                                                        if (effectiveTotal >= ImportRateLimitController.LARGE_IMPORT_TRACK_THRESHOLD) {
                                                            1.0 +
                                                                (ImportRateLimitController.BREATHER_DURATION_MS / 1000.0) /
                                                                ImportRateLimitController.BREATHER_EVERY_REQUESTS
                                                        } else {
                                                            1.0
                                                        }
                                                    val pacedWindowRate = windowRate / breatherFactor
                                                    val processedThisRun =
                                                        (currentProcessed - processedAtRunStart).coerceAtLeast(0)
                                                    val effectiveRate =
                                                        if (
                                                            hadPauseInRun &&
                                                            processedThisRun >= minEtaTracks &&
                                                            (now - runStartMs) >= 15_000L
                                                        ) {
                                                            val elapsedSeconds = (now - runStartMs) / 1000.0
                                                            if (elapsedSeconds > 0.0) {
                                                                val wallRateIncludingPauses = processedThisRun / elapsedSeconds
                                                                minOf(pacedWindowRate, wallRateIncludingPauses)
                                                            } else {
                                                                pacedWindowRate
                                                            }
                                                        } else {
                                                            pacedWindowRate
                                                        }
                                                    val smoothed =
                                                        etaSmoothedRate?.let { 0.3 * effectiveRate + 0.7 * it } ?: effectiveRate
                                                    etaSmoothedRate = smoothed
                                                    val remaining = (effectiveTotal - currentProcessed).coerceAtLeast(0)
                                                    (remaining / smoothed).toInt().coerceAtLeast(1)
                                                }
                                            }
                                        }
                                    onStateUpdate(
                                        ImportProgressState.ResolvingTracks(
                                            resolved = currentProcessed,
                                            total = effectiveTotal,
                                            currentTrackTitle = currentTrack?.title.orEmpty(),
                                            currentTrackArtist = currentTrack?.artist.orEmpty(),
                                            playlistId = activePlaylistId,
                                            savedCount = savedCount,
                                            estimatedRemainingSeconds = estimatedRemainingSeconds,
                                        ),
                                    )
                                },
                                onSaving = { imported, _, _ ->
                                    val totalSaved = importedBeforeAttempt + imported
                                    savedCount = totalSaved
                                    onStateUpdate(
                                        ImportProgressState.SavingToLibrary(
                                            saved = totalSaved,
                                            total = effectiveTotal,
                                            playlistId = activePlaylistId,
                                        ),
                                    )
                                },
                                onCoolingDown = { resumeAtMs, resolved, _ ->
                                    hadPauseInRun = true
                                    etaSamples.clear()
                                    etaSmoothedRate = null
                                    onStateUpdate(
                                        ImportProgressState.CoolingDown(
                                            resumeAtEpochMs = resumeAtMs,
                                            resolved = (processedBeforeAttempt + resolved).coerceAtMost(effectiveTotal),
                                            total = effectiveTotal,
                                            playlistId = activePlaylistId,
                                            savedCount = savedCount,
                                        ),
                                    )
                                },
                                onPlaylistReady = { playlistId, importedSoFar ->
                                    activePlaylistId = playlistId
                                    savedCount = importedBeforeAttempt + importedSoFar
                                },
                            ).getOrThrow()
                    result.committedSongCounts.forEach { (songId, count) ->
                        committedSongCounts[songId] = (committedSongCounts[songId] ?: 0) + count
                    }
                    totalResolved = resolvedBeforeAttempt + result.resolvedSongCount
                    totalImported = importedBeforeAttempt + result.result.importedSongCount
                    savedCount = totalImported
                    allUnresolved += result.unresolvedTracks
                    allReviewTracks += result.reviewTracks
                    val persistedPlaylistId =
                        when {
                            destination == PlaylistImportManager.Destination.Favorites -> {
                                PlaylistEntity.LIKED_PLAYLIST_ID
                            }

                            currentDestination is PlaylistImportManager.Destination.EXISTING -> {
                                currentDestination.playlist.id
                            }

                            result.resolvedSongCount > 0 -> {
                                result.result.playlist.id
                            }

                            else -> {
                                null
                            }
                        }
                    if (persistedPlaylistId != null) {
                        completedPlaylistId = persistedPlaylistId
                        if (activePlaylistId == null) activePlaylistId = persistedPlaylistId
                    }
                    val pendingTracks = result.pendingTracks
                    if (pendingTracks.isEmpty()) {
                        PendingImportStore.remove(snapshotId)
                        if (existingPendingImportId != null && existingPendingImportId != snapshotId) {
                            PendingImportStore.remove(existingPendingImportId)
                        }
                        pendingTracksList = emptyList()
                        pendingReason = null
                        pendingResumeAtEpochMs = 0L
                        pendingSnapshot = null
                        break
                    }
                    if (totalAutoResumes > 0) {
                        if (result.resolvedSongCount >= 1) {
                            consecutiveZeroProgressResumes = 0
                        } else {
                            consecutiveZeroProgressResumes++
                        }
                    }
                    val nowEpochMs = nowMs()
                    val pauseReason = result.pauseReason ?: PendingImportPauseReason.RATE_LIMITED
                    val pausedPlaylistId =
                        if (destination == PlaylistImportManager.Destination.Favorites) {
                            PlaylistEntity.LIKED_PLAYLIST_ID
                        } else {
                            persistedPlaylistId ?: activePlaylistId
                        }
                    completedPlaylistId = pausedPlaylistId
                    val destinationKind =
                        when (destination) {
                            PlaylistImportManager.Destination.Favorites -> PendingImportDestinationKind.FAVORITES
                            is PlaylistImportManager.Destination.EXISTING -> PendingImportDestinationKind.EXISTING
                            else -> PendingImportDestinationKind.LOCAL
                        }
                    val canAutoResume =
                        totalAutoResumes < MAX_TOTAL_AUTO_RESUMES &&
                            consecutiveZeroProgressResumes < maxAutoResumeAttempts
                    val escalatingWaitMs =
                        when (pauseReason) {
                            PendingImportPauseReason.RATE_LIMITED -> {
                                ImportRateLimitController.cooldownDurationForBlockStrike(
                                    consecutiveZeroProgressResumes + 1,
                                )
                            }

                            PendingImportPauseReason.YOUTUBE_UNAVAILABLE, PendingImportPauseReason.NETWORK -> {
                                (30_000L shl consecutiveZeroProgressResumes.coerceAtMost(3)).coerceAtMost(300_000L)
                            }
                        }
                    val controllerWaitMs = (result.resumeAfterEpochMs - nowEpochMs).coerceAtLeast(0L)
                    val waitMs =
                        maxOf(escalatingWaitMs, controllerWaitMs)
                            .coerceAtMost(ImportRateLimitController.MAX_BLOCK_COOLDOWN_MS)
                    val resumeAtEpochMs =
                        if (canAutoResume) {
                            nowEpochMs + waitMs
                        } else if (pauseReason == PendingImportPauseReason.RATE_LIMITED) {
                            result.resumeAfterEpochMs.coerceAtLeast(
                                nowEpochMs + ImportRateLimitController.BLOCK_BASE_COOLDOWN_MS,
                            )
                        } else {
                            result.resumeAfterEpochMs.coerceAtLeast(nowEpochMs + 60_000L)
                        }
                    val snapshot =
                        PendingImportSnapshot(
                            id = snapshotId,
                            playlistId = pausedPlaylistId,
                            playlistTitle = title,
                            source = source ?: provider?.displayName.orEmpty(),
                            providerName = provider?.name,
                            destinationKind = destinationKind,
                            coverUrl = coverUrl,
                            description = description,
                            sourceImportId = sourceImportId,
                            sourceFolderPath = sourceFolderPath,
                            totalSourceTracks = effectiveTotal,
                            importedSoFar = totalImported,
                            resolvedSoFar = totalResolved,
                            remainingTracks = pendingTracks.map { it.toPendingTrack() },
                            pausedAtEpochMs = nowEpochMs,
                            resumeAfterEpochMs = resumeAtEpochMs,
                            pauseReason = pauseReason,
                        )
                    pendingSnapshot = snapshot
                    pendingReason = snapshot.pauseReason
                    pendingResumeAtEpochMs = snapshot.resumeAfterEpochMs
                    pendingTracksList = pendingTracks
                    PendingImportStore.save(snapshot)
                    if (canAutoResume) {
                        onStateUpdate(
                            ImportProgressState.CoolingDown(
                                resumeAtEpochMs = resumeAtEpochMs,
                                resolved = totalResolved,
                                total = effectiveTotal,
                                playlistId = activePlaylistId,
                                savedCount = totalImported,
                            ),
                        )
                        if (!manager.isNetworkConnected()) {
                            val networkReady =
                                withTimeoutOrNull(AUTO_RESUME_NETWORK_WAIT_TIMEOUT_MS) {
                                    if (waitForNetwork != null) {
                                        waitForNetwork.invoke()
                                    } else {
                                        PlaybackNetworkStateStore.state.first { it.connected }
                                    }
                                    true
                                }
                            if (networkReady == null) break
                        }
                        delayMs(waitMs)
                        hadPauseInRun = true
                        totalAutoResumes++
                        remainingTracks = pendingTracks
                        currentDestination =
                            when {
                                destination == PlaylistImportManager.Destination.Favorites -> {
                                    PlaylistImportManager.Destination.Favorites
                                }

                                currentDestination is PlaylistImportManager.Destination.EXISTING -> {
                                    currentDestination
                                }

                                // A new local playlist is persisted only on the first commit.
                                result.resolvedSongCount > 0 -> {
                                    PlaylistImportManager.Destination.EXISTING(result.result.playlist)
                                }

                                else -> {
                                    destination
                                }
                            }
                        continue
                    }
                    break
                }
                resolvedCount = totalResolved - priorResolvedTracks
                importedCount = totalImported - priorImportedTracks
                unresolvedTracksList = allUnresolved
                reviewTracksList = allReviewTracks
            } else {
                val batch =
                    manager.resolveImportTracksDetailed(
                        tracks = tracks,
                        destination = destination,
                        provider = provider,
                        onCoolingDown = { resumeAtMs, resolved, total ->
                            onStateUpdate(ImportProgressState.CoolingDown(resumeAtMs, resolved, total))
                        },
                    ) { completed, total, currentTrack ->
                        onStateUpdate(
                            ImportProgressState.ResolvingTracks(
                                resolved = completed,
                                total = total,
                                currentTrackTitle = currentTrack?.title.orEmpty(),
                                currentTrackArtist = currentTrack?.artist.orEmpty(),
                            ),
                        )
                    }
                val matches = batch.matches
                val resolvedSongs = matches.map { it.second }
                unresolvedTracksList = batch.unresolvedTracks
                pendingTracksList = batch.pendingTracks
                if (resolvedSongs.isEmpty() && pendingTracksList.isEmpty()) {
                    if (existingPendingImportId != null) {
                        PendingImportStore.remove(existingPendingImportId)
                    }
                    val failure =
                        ImportProgressState.Failed(
                            message = "",
                            errorKey = ImportErrorKey.NoLibraryMatches,
                        )
                    onStateUpdate(failure)
                    return Result.failure(ImportException(ImportErrorKey.NoLibraryMatches))
                }
                if (resolvedSongs.isNotEmpty()) {
                    onStateUpdate(ImportProgressState.SavingToLibrary(0, resolvedSongs.size))
                    val importResult =
                        manager.importResolvedTracks(
                            name = title,
                            matches = matches,
                            destination = destination,
                            provider = provider,
                            sourceYouTubePlaylistId = sourceYouTubePlaylistId,
                            coverUrl = coverUrl,
                            description = description,
                        ) { imported, total, _ ->
                            onStateUpdate(ImportProgressState.SavingToLibrary(imported, total))
                        }
                    val importedResult = importResult.getOrThrow()
                    val importedPlaylist = importedResult.playlist
                    resolvedCount = resolvedSongs.size
                    importedCount = importedResult.importedSongCount
                    completedPlaylistId = importedPlaylist.id
                    reviewTracksList =
                        batch.reviewTracks.map {
                            it.copy(playlistId = importedPlaylist.id, provider = provider)
                        }
                }
                if (pendingTracksList.isNotEmpty()) {
                    val nowEpochMs = Clock.System.now().toEpochMilliseconds()
                    val pauseReason = batch.pauseReason ?: PendingImportPauseReason.RATE_LIMITED
                    val destinationKind =
                        if (destination is PlaylistImportManager.Destination.EXISTING) {
                            PendingImportDestinationKind.EXISTING
                        } else {
                            PendingImportDestinationKind.SYNCED
                        }
                    val snapshot =
                        PendingImportSnapshot(
                            id = existingPendingImportId ?: PendingImportStore.nextSnapshotId(),
                            playlistId = completedPlaylistId,
                            playlistTitle = title,
                            source = source ?: provider?.displayName.orEmpty(),
                            providerName = provider?.name,
                            destinationKind = destinationKind,
                            coverUrl = coverUrl,
                            description = description,
                            sourceImportId = sourceImportId,
                            sourceFolderPath = sourceFolderPath,
                            totalSourceTracks = priorTotalSourceTracks ?: tracks.size,
                            importedSoFar = priorImportedTracks + importedCount,
                            resolvedSoFar = priorResolvedTracks + resolvedCount,
                            remainingTracks = pendingTracksList.map { it.toPendingTrack() },
                            pausedAtEpochMs = nowEpochMs,
                            resumeAfterEpochMs = batch.resumeAfterEpochMs.coerceAtLeast(nowEpochMs + 60_000L),
                            pauseReason = pauseReason,
                        )
                    pendingReason = snapshot.pauseReason
                    pendingResumeAtEpochMs = snapshot.resumeAfterEpochMs
                    pendingSnapshot = snapshot
                }
            }

            if (importedCount > 0 || importedBookmarks > 0) {
                MetrofyRecommendationEngine.default.invalidate()
            }

            val snapshot = pendingSnapshot
            if (snapshot != null) {
                PendingImportStore.save(snapshot)
                val paused =
                    ImportProgressState.Paused(
                        playlistTitle = title,
                        totalSourceTracks = snapshot.totalSourceTracks,
                        resolvedTracks = snapshot.resolvedSoFar,
                        importedTracks = snapshot.importedSoFar,
                        pendingTracksCount = snapshot.remainingTracks.size,
                        destinationName = destinationName,
                        resumeAtEpochMs = snapshot.resumeAfterEpochMs,
                        reason = snapshot.pauseReason,
                        playlistId = snapshot.playlistId,
                        pendingImportId = snapshot.id,
                    )
                onStateUpdate(paused)
                val pausedCompleted =
                    ImportProgressState.Completed(
                        playlistTitle = title,
                        totalSourceTracks = snapshot.totalSourceTracks,
                        resolvedTracks = snapshot.resolvedSoFar,
                        importedTracks = snapshot.importedSoFar,
                        destinationName = destinationName,
                        unresolvedTracks = unresolvedTracksList,
                        reviewTracks = reviewTracksList,
                        playlistId = completedPlaylistId,
                        provider = provider,
                        pendingTracks = pendingTracksList,
                        pendingImportId = snapshot.id,
                        pausedReason = snapshot.pauseReason,
                        resumeAtEpochMs = snapshot.resumeAfterEpochMs,
                    )
                return Result.success(pausedCompleted)
            }
            if (pendingTracksList.isEmpty() && existingPendingImportId != null) {
                PendingImportStore.remove(existingPendingImportId)
            }

            val completed =
                ImportProgressState.Completed(
                    playlistTitle = title,
                    totalSourceTracks = priorTotalSourceTracks ?: tracks.size,
                    resolvedTracks = priorResolvedTracks + resolvedCount,
                    importedTracks = priorImportedTracks + importedCount,
                    destinationName = destinationName,
                    unresolvedTracks = unresolvedTracksList,
                    reviewTracks = reviewTracksList,
                    playlistId = completedPlaylistId,
                    provider = provider,
                    pendingTracks = pendingTracksList,
                    pausedReason = pendingReason,
                    resumeAtEpochMs = pendingResumeAtEpochMs,
                )
            onStateUpdate(completed)
            Result.success(completed)
        } catch (e: CancellationException) {
            (e as? CancelledImportException)?.let {
                onStateUpdate(ImportProgressState.Cancelled(it.importedSongCount, it.playlist.name))
            }
            throw e
        } catch (e: Exception) {
            var current: Throwable? = e
            var depth = 0
            var extractedKey: ImportErrorKey? = null
            while (current != null && depth <= 3) {
                if (current is ImportException && extractedKey == null) {
                    extractedKey = current.errorKey
                }
                val next = current.cause
                if (next == null || next === current) break
                if (current is IncompleteImportException || current is ImportException) {
                    current = next
                    depth++
                } else {
                    break
                }
            }
            val rootCause = current ?: e
            PlaybackEventLog.error(PlaybackEventKind.IMPORT, "PlaylistImport", "Import failed for $title", rootCause)
            val failure =
                ImportProgressState.Failed(
                    message = "",
                    cause = e,
                    errorKey = extractedKey ?: ImportErrorKey.Generic,
                )
            onStateUpdate(failure)
            Result.failure(e)
        }
    }

    fun unresolvedTracks(
        tracks: List<PlaylistImportManager.CsvTrack>,
        matches: List<Pair<PlaylistImportManager.CsvTrack, SongItem>>,
    ): List<PlaylistImportManager.CsvTrack> {
        val remainingMatches = matches.groupingBy { it.first }.eachCount().toMutableMap()
        return tracks.filter { track ->
            val remaining = remainingMatches[track] ?: 0
            if (remaining > 0) remainingMatches[track] = remaining - 1
            remaining == 0
        }
    }
}

class ImportException(
    val errorKey: ImportErrorKey,
    cause: Throwable? = null,
) : Exception(errorKey.name, cause)
