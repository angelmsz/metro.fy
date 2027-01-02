package com.metrolist.shared.playlistimport

import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.metrolist.shared.api.ImportSearchSession
import com.metrolist.shared.api.YouTubeRepository
import com.metrolist.shared.api.YouTubeRepository.PlaybackTrackingSession
import com.metrolist.shared.api.playlistSongOccurrences
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.AlbumArtistMap
import com.metrolist.shared.db.entities.AlbumEntity
import com.metrolist.shared.db.entities.ArtistEntity
import com.metrolist.shared.db.entities.ImportTrackMatch
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.db.entities.PlaylistSongMap
import com.metrolist.shared.db.entities.SongArtistMap
import com.metrolist.shared.db.entities.SongEntity
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.favorites
import com.metrolist.shared.generated.resources.import_source_youtube_music
import com.metrolist.shared.generated.resources.imported_playlist
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.artworkExplicitness
import com.metrolist.shared.model.toEntity
import com.metrolist.shared.playlist.PlaylistChanges
import com.metrolist.shared.recommendations.MetrofyRecommendationEngine
import com.metrolist.shared.spotifyimport.LocalPlaylistRow
import com.metrolist.shared.spotifyimport.SpotifyPlaylistSyncBaselineStore
import com.metrolist.shared.spotifyimport.SpotifyPlaylistSyncException
import com.metrolist.shared.spotifyimport.SpotifySyncBaselineEntry
import com.metrolist.shared.spotifyimport.SpotifySyncErrorKind
import com.metrolist.shared.spotifyimport.SpotifySyncFinalRow
import com.metrolist.shared.spotifyimport.SpotifySyncMatchAssignment
import com.metrolist.shared.spotifyimport.SpotifySyncPlan
import com.metrolist.shared.spotifyimport.isConcreteSpotifyImportSource
import com.metrolist.shared.spotifyimport.isEligibleLocalSpotifySyncPlaylist
import com.metrolist.shared.state.SongLikeState
import com.metrolist.shared.youtube.playback.PlaybackEventKind
import com.metrolist.shared.youtube.playback.PlaybackEventLog
import io.ktor.http.Url
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.getString
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds

internal suspend fun resolveSongByVideoIdOrFallback(
    videoId: String?,
    metadataLookup: suspend (String) -> SongItem?,
    fallback: suspend () -> SongItem?,
): SongItem? {
    if (videoId != null) metadataLookup(videoId)?.let { return it }
    return fallback()
}

internal fun PlaylistImportManager.CsvTrack.toMatchSource(): SongMatchEngine.Source =
    SongMatchEngine.Source(
        title = title,
        artists = TrackMatchScorer.splitArtists(artist),
        album = album,
        durationSeconds = durationSeconds,
        trackNumber = trackNumber,
        explicit = explicit,
    )

class PlaylistImportManager(
    private val database: MusicDatabase,
    private val repository: YouTubeRepository,
    private val rateLimitController: ImportRateLimitController = ImportRateLimitController.shared,
    private val priority: ImportPriority = ImportPriority.MANUAL,
) {
    private sealed interface SearchCallOutcome<out T> {
        data class Success<T>(
            val value: T,
        ) : SearchCallOutcome<T>

        data class Failed(
            val error: Throwable,
            val isRateLimited: Boolean,
        ) : SearchCallOutcome<Nothing>
    }

    private suspend fun <T> withImportPriority(block: suspend () -> T): T =
        if (priority == ImportPriority.MANUAL) {
            rateLimitController.withManualPriority(block)
        } else {
            block()
        }

    fun isNetworkConnected(): Boolean = rateLimitController.isConnected()

    fun isUnderThrottlePressure(): Boolean = rateLimitController.isUnderThrottlePressure()

    private enum class ResolutionRoute {
        STEP1,
        STEP2,
        STEP3,
        STEP4,
        STEP5,
    }

    private class ResolutionStatsCollector {
        private val lock = SynchronizedObject()
        private val counts = IntArray(9)
        private val prefetchedTrackKeys = HashSet<String>()
        private var httpRequests = 0
        private var networkAttemptedTracks = 0

        fun markPrefetched(trackKey: String) {
            synchronized(lock) { prefetchedTrackKeys.add(trackKey) }
        }

        fun recordHttpRequests(count: Int) {
            synchronized(lock) { httpRequests += count }
        }

        fun recordNetworkTrackAttempt() {
            synchronized(lock) { networkAttemptedTracks++ }
        }

        fun recordCacheHit(trackKey: String?) {
            synchronized(lock) {
                if (trackKey != null && prefetchedTrackKeys.remove(trackKey)) {
                    counts[3]++
                } else {
                    counts[0]++
                }
            }
        }

        fun recordLocalLibrary() {
            synchronized(lock) { counts[1]++ }
        }

        fun recordCandidatePool() {
            synchronized(lock) { counts[2]++ }
        }

        fun recordLadderRoute(route: ResolutionRoute?) {
            val index =
                when (route) {
                    ResolutionRoute.STEP1 -> 4
                    ResolutionRoute.STEP2 -> 5
                    ResolutionRoute.STEP3 -> 6
                    ResolutionRoute.STEP4 -> 7
                    ResolutionRoute.STEP5 -> 8
                    null -> return
                }
            synchronized(lock) { counts[index]++ }
        }

        fun snapshot(): ImportResolutionStats =
            synchronized(lock) {
                ImportResolutionStats(
                    fastPathCache = counts[0],
                    fastPathLocalLibrary = counts[1],
                    fastPathCandidatePool = counts[2],
                    fastPathAlbumPrefetch = counts[3],
                    step1Song = counts[4],
                    step2Album = counts[5],
                    step3Qualified = counts[6],
                    step4Unfiltered = counts[7],
                    step5Video = counts[8],
                    httpRequestCount = httpRequests,
                    networkAttemptedTracks = networkAttemptedTracks,
                )
            }
    }

    private suspend fun countUncachedTracks(
        tracks: List<CsvTrack>,
        cached: Map<String, SongItem>,
    ): Int {
        var count = 0
        for (track in tracks) {
            if (track.isResolvedLocalReference) continue
            val key = track.matchKey()
            if (cached.containsKey(key)) continue
            if (getSessionCachedMatch(key) != null) continue
            count++
        }
        return count
    }

    private fun logResolutionStats(stats: ResolutionStatsCollector) {
        val snapshot = stats.snapshot()
        if (snapshot.httpRequestCount <= 0) return
        val averageScaled = (snapshot.averageRequestsPerNetworkTrack * 100.0).roundToInt()
        val averageText = "${averageScaled / 100}.${(averageScaled % 100).toString().padStart(2, '0')}"
        rateLimitController.debugBlockLogger?.invoke(
            "Import stats: httpRequests=${snapshot.httpRequestCount} " +
                "networkTracks=${snapshot.networkAttemptedTracks} avgReqPerTrack=$averageText " +
                "fastCache=${snapshot.fastPathCache} fastPool=${snapshot.fastPathCandidatePool} " +
                "fastAlbum=${snapshot.fastPathAlbumPrefetch}",
        )
    }

    private class SearchCandidatePool {
        private data class Entry(
            val song: SongItem,
            val trackNumber: Int? = null,
            val isFromAlbum: Boolean = false,
        )

        private val mutex = Mutex()
        private val byTitle = HashMap<String, LinkedHashMap<String, Entry>>()

        suspend fun index(songs: List<SongItem>) {
            if (songs.isEmpty()) return
            val entries = songs.map { Entry(it) }
            mutex.withLock {
                entries.forEach(::addLocked)
            }
        }

        suspend fun indexAlbumTracks(songs: List<SongItem>) {
            if (songs.isEmpty()) return
            mutex.withLock {
                songs.forEachIndexed { index, song ->
                    addLocked(
                        Entry(
                            song = song,
                            trackNumber = song.trackNumber ?: (index + 1),
                            isFromAlbum = true,
                        ),
                    )
                }
            }
        }

        private fun addLocked(entry: Entry) {
            val song = entry.song
            val keys =
                listOf(
                    TrackMatchScorer.normalizeFold(TrackMatchScorer.cleanSearchTitle(song.title)),
                    TrackMatchScorer.normalizeFold(song.title),
                ).filter(String::isNotEmpty).distinct()
            keys.forEach { key ->
                val bucket = byTitle.getOrPut(key) { LinkedHashMap() }
                val existing = bucket[song.id]
                if (existing == null || (!existing.isFromAlbum && entry.isFromAlbum)) {
                    bucket[song.id] = entry
                }
            }
        }

        suspend fun candidatesFor(track: CsvTrack): List<SongMatchEngine.Candidate> {
            val titleKeys =
                listOf(
                    TrackMatchScorer.normalizeFold(TrackMatchScorer.cleanSearchTitle(track.title)),
                    TrackMatchScorer.normalizeFold(track.title),
                ).filter(String::isNotEmpty).distinct()
            if (titleKeys.isEmpty()) return emptyList()
            return mutex.withLock {
                val seen = LinkedHashMap<String, SongMatchEngine.Candidate>()
                titleKeys.forEach { key ->
                    byTitle[key]?.values?.forEach { entry ->
                        seen.getOrPut(entry.song.id) {
                            SongMatchEngine.Candidate(
                                song = entry.song,
                                trackNumber = entry.trackNumber,
                                isFromAlbum = entry.isFromAlbum,
                            )
                        }
                    }
                }
                seen.values.toList()
            }
        }
    }

    private fun resolvePauseReason(
        hasPending: Boolean,
        anyRateLimited: Boolean,
    ): PendingImportPauseReason? =
        when {
            !hasPending -> null
            !rateLimitController.isConnected() -> PendingImportPauseReason.NETWORK
            anyRateLimited -> PendingImportPauseReason.RATE_LIMITED
            else -> PendingImportPauseReason.YOUTUBE_UNAVAILABLE
        }

    private class LazyImportSearchSession(
        private val factory: () -> ImportSearchSession,
    ) : AutoCloseable {
        private val mutex = Mutex()
        private var session: ImportSearchSession? = null

        suspend fun get(): ImportSearchSession =
            mutex.withLock {
                session ?: factory().also { session = it }
            }

        suspend fun rotate() {
            val current = mutex.withLock { session }
            current?.rotate()
        }

        override fun close() {
            session?.close()
            session = null
        }
    }

    suspend fun resolveImportTracks(
        tracks: List<CsvTrack>,
        destination: Destination?,
        provider: ImportSourceType?,
        onCoolingDown: (resumeAtEpochMs: Long, resolved: Int, total: Int) -> Unit = { _, _, _ -> },
        onProgress: (resolved: Int, total: Int, currentTrack: CsvTrack?) -> Unit = { _, _, _ -> },
    ): List<Pair<CsvTrack, SongItem>> =
        resolveImportTracksDetailed(
            tracks = tracks,
            destination = destination,
            provider = provider,
            onCoolingDown = onCoolingDown,
            onProgress = onProgress,
        ).matches

    suspend fun resolveImportTracksDetailed(
        tracks: List<CsvTrack>,
        destination: Destination?,
        provider: ImportSourceType?,
        onCoolingDown: (resumeAtEpochMs: Long, resolved: Int, total: Int) -> Unit = { _, _, _ -> },
        onProgress: (resolved: Int, total: Int, currentTrack: CsvTrack?) -> Unit = { _, _, _ -> },
    ): ResolvedImportBatch {
        if (destination?.isRemote == true && tracks.size > MAX_PLAYLIST_TRACKS) {
            throw ImportException(ImportErrorKey.TooManyTracks)
        }
        return withImportPriority {
            val importTracks = tracks
            val playlist = (destination as? Destination.EXISTING)?.playlist
            val allowLocalSongs = destination?.isRemote != true
            val cacheMutex = Mutex()
            val cachedMatches =
                if (provider != null) {
                    loadCachedImportMatches(playlist?.id, provider)
                } else {
                    CachedImportMatches(emptyMap())
                }
            val cached = cachedMatches.songs.toMutableMap()
            rateLimitController.beginImportSession(countUncachedTracks(importTracks, cached))
            val manualOverrideSongIds = cachedMatches.manualOverrideSongIds
            val localLibraryIndex = loadLocalLibraryIndex(includeLocalFiles = allowLocalSongs)
            val sessionHolder = LazyImportSearchSession { repository.createImportSearchSession() }
            val albumCache = AlbumLookupCache()
            val candidatePool = SearchCandidatePool()
            val stats = ResolutionStatsCollector()
            val albumExpansionTracker =
                AlbumExpansionTracker(
                    tracks = importTracks,
                    albumCache = albumCache,
                    candidatePool = candidatePool,
                    cacheMutex = cacheMutex,
                    cached = cached,
                    sessionHolder = sessionHolder,
                    stats = stats,
                )
            try {
                prefetchAlbumsForTracks(
                    tracks = importTracks,
                    cached = cached,
                    manualOverrideSongIds = manualOverrideSongIds,
                    localLibraryIndex = localLibraryIndex,
                    allowLocalSongs = allowLocalSongs,
                    sessionHolder = sessionHolder,
                    albumCache = albumCache,
                    candidatePool = candidatePool,
                    stats = stats,
                    total = importTracks.size,
                    onCoolingDown = onCoolingDown,
                )
                coroutineScope {
                    val progressMutex = Mutex()
                    val inFlightMutex = Mutex()
                    val inFlight = HashMap<String, CompletableDeferred<ResolvedTrackResult>>()
                    var completed = 0
                    var nextIndex = 0
                    var importAbortedByFailure = false
                    var importAbortRateLimited = false
                    val results = arrayOfNulls<ResolvedTrackResult>(importTracks.size)
                    val workerCount =
                        if (rateLimitController.isLargeImportMode || rateLimitController.isUnderThrottlePressure()) {
                            1
                        } else {
                            minOf(MAX_RESOLVE_CONCURRENCY, importTracks.size)
                        }
                    List(workerCount) {
                        async {
                            while (true) {
                                ensureActive()
                                val index = progressMutex.withLock { nextIndex++ }
                                if (index >= importTracks.size) break
                                val track = importTracks[index]
                                val trackKey = track.matchKey()
                                val (aborted, abortRateLimited) =
                                    progressMutex.withLock {
                                        importAbortedByFailure to importAbortRateLimited
                                    }
                                val resolved =
                                    if (aborted) {
                                        ResolvedTrackResult(
                                            track = track,
                                            song = null,
                                            confidence = null,
                                            searchFailed = true,
                                            rateLimited = abortRateLimited,
                                        )
                                    } else {
                                        val cachedSong = cacheMutex.withLock { cached[trackKey] }
                                        val fastMatch =
                                            resolveFromFastPaths(
                                                track = track,
                                                trackKey = trackKey,
                                                cached = cachedSong?.let { mapOf(trackKey to it) } ?: emptyMap(),
                                                localLibraryIndex = localLibraryIndex,
                                                allowLocalSongs = allowLocalSongs,
                                                manualOverrideSongIds = manualOverrideSongIds,
                                                sessionHolder = sessionHolder,
                                                candidatePool = candidatePool,
                                                stats = stats,
                                                onCooldown = { resumeAtMs ->
                                                    onCoolingDown(resumeAtMs, completed, importTracks.size)
                                                },
                                            )
                                        fastMatch
                                            ?: resolveWithInFlightDeduplication(
                                                track = track,
                                                trackKey = trackKey,
                                                sessionHolder = sessionHolder,
                                                albumCache = albumCache,
                                                inFlightMutex = inFlightMutex,
                                                inFlight = inFlight,
                                                candidatePool = candidatePool,
                                                albumExpansionTracker = albumExpansionTracker,
                                                stats = stats,
                                                onCooldown = { resumeAtMs -> onCoolingDown(resumeAtMs, completed, importTracks.size) },
                                            )
                                    }
                                val result =
                                    resolved.copy(
                                        song = resolved.song?.let { song -> track.withCustomTitle(song) },
                                        suggestedSong = resolved.suggestedSong?.let { song -> track.withCustomTitle(song) },
                                    )
                                val resolvedSong = result.song
                                if (resolvedSong != null && !result.searchFailed) {
                                    albumExpansionTracker.markResolved(track)
                                    cacheMutex.withLock { cached[trackKey] = resolvedSong }
                                    if (result.confidence == SongMatchEngine.Confidence.SURE) {
                                        putSessionCachedMatch(trackKey, resolvedSong)
                                    }
                                }
                                results[index] = result
                                progressMutex.withLock {
                                    if (result.searchFailed) {
                                        if (!importAbortedByFailure) {
                                            importAbortedByFailure = true
                                            importAbortRateLimited = result.rateLimited
                                        } else {
                                            importAbortRateLimited = importAbortRateLimited || result.rateLimited
                                        }
                                    }
                                    completed++
                                    onProgress(completed, importTracks.size, track)
                                }
                            }
                        }
                    }.awaitAll()
                    val finalResults =
                        results.mapIndexed { index, result ->
                            result ?: ResolvedTrackResult(importTracks[index], null, null)
                        }
                    val firstFailedIndex = finalResults.indexOfFirst { it.song == null && it.searchFailed }
                    val anyRateLimited = finalResults.any { it.searchFailed && it.rateLimited }
                    if (firstFailedIndex >= 0) {
                        for (index in firstFailedIndex + 1 until finalResults.size) {
                            val result = finalResults[index]
                            val lateSong = result.song
                            if (
                                !result.searchFailed &&
                                result.confidence == SongMatchEngine.Confidence.SURE &&
                                lateSong != null
                            ) {
                                val lateKey = result.track.matchKey()
                                cacheMutex.withLock { cached[lateKey] = lateSong }
                                putSessionCachedMatch(lateKey, lateSong)
                            }
                        }
                    }
                    val prefixResults =
                        if (firstFailedIndex >= 0) finalResults.subList(0, firstFailedIndex) else finalResults
                    val pendingResults =
                        if (firstFailedIndex >= 0) finalResults.subList(firstFailedIndex, finalResults.size) else emptyList()
                    val pendingTracks = pendingResults.map { it.track }
                    val pauseReason = resolvePauseReason(pendingTracks.isNotEmpty(), anyRateLimited)
                    ResolvedImportBatch(
                        matches = prefixResults.mapNotNull { result -> result.song?.let { result.track to it } },
                        unresolvedTracks = prefixResults.filter { it.song == null && !it.searchFailed }.map { it.track },
                        reviewTracks = prefixResults.mapNotNull { it.toReviewEntry(playlist?.id, provider) },
                        pendingTracks = pendingTracks,
                        pausedForRateLimit = pendingTracks.isNotEmpty() && anyRateLimited,
                        pauseReason = pauseReason,
                        resumeAfterEpochMs = if (pendingTracks.isEmpty()) 0L else rateLimitController.currentCooldownUntilMs,
                    )
                }
            } finally {
                withContext(NonCancellable) {
                    logResolutionStats(stats)
                    sessionHolder.close()
                }
            }
        }
    }

    suspend fun importResolvedTracks(
        name: String,
        matches: List<Pair<CsvTrack, SongItem>>,
        destination: Destination,
        provider: ImportSourceType?,
        sourceYouTubePlaylistId: String? = null,
        coverUrl: String? = null,
        description: String? = null,
        onProgress: (imported: Int, total: Int, currentSong: SongItem?) -> Unit = { _, _, _ -> },
    ): Result<ImportResult> {
        val songs = matches.map { it.second }
        val result = importVerbose(name, songs, destination, sourceYouTubePlaylistId, coverUrl, description, onProgress)
        val playlist = result.getOrNull()?.playlist ?: (result.exceptionOrNull() as? IncompleteImportException)?.playlist
        if (provider != null && playlist != null) {
            val importedIds = database.dao().playlistSongMaps(playlist.id, 0).mapTo(mutableSetOf()) { it.songId }
            database.importTrackMatchDao().upsert(
                matches
                    .filter { it.second.id in importedIds }
                    .map { (track, song) ->
                        ImportTrackMatch(playlist.id, provider.name, track.matchKey(), song.id)
                    }.distinctBy(ImportTrackMatch::trackKey),
            )
        }
        return result
    }

    /**
     * Applies a reviewed Spotify-to-local plan in one database transaction: playlist rows, positions,
     * new songs and import matches either all change or none do. Spotify itself is never mutated.
     */
    suspend fun applySpotifyPlaylistSync(
        playlist: PlaylistEntity,
        plan: SpotifySyncPlan,
        resolvedAdditions: Map<Int, SongItem>,
    ): Result<Unit> =
        try {
            val importSourceId =
                plan.importSourceId?.takeIf { it.isConcreteSpotifyImportSource() }
                    ?: throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.NOT_LINKED)
            if (plan.playlistId != playlist.id ||
                !playlist.isEligibleLocalSpotifySyncPlaylist(plan.playlistId, importSourceId)
            ) {
                throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.NOT_LINKED)
            }
            if (plan.additions.any { it.occurrenceIndex !in resolvedAdditions }) {
                throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.RESOLUTION_INCOMPLETE)
            }
            val additionsByOccurrence = plan.additions.associateBy { it.occurrenceIndex }
            val sourceRows = plan.sourceRows
            val sourceIds = sourceRows.mapTo(mutableSetOf()) { it.mappingId }
            if (sourceRows.size != sourceIds.size || sourceIds != plan.sourceMappingIds) {
                throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.AMBIGUOUS)
            }
            val keptExistingIds = mutableSetOf<Int>()
            val newOccurrences = mutableSetOf<Int>()
            for (row in plan.finalRows) {
                when (row) {
                    is SpotifySyncFinalRow.Existing -> {
                        if (!keptExistingIds.add(row.mappingId) || row.mappingId !in sourceIds) {
                            throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.AMBIGUOUS)
                        }
                    }

                    is SpotifySyncFinalRow.New -> {
                        if (!newOccurrences.add(row.occurrenceIndex) ||
                            row.occurrenceIndex !in additionsByOccurrence
                        ) {
                            throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.AMBIGUOUS)
                        }
                    }
                }
            }
            if (newOccurrences != additionsByOccurrence.keys) {
                throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.RESOLUTION_INCOMPLETE)
            }
            val sourceById = sourceRows.associateBy { it.mappingId }
            if (plan.finalRows
                    .filterIsInstance<SpotifySyncFinalRow.Existing>()
                    .any { row -> sourceById[row.mappingId]?.songId != row.songId }
            ) {
                throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.AMBIGUOUS)
            }
            if (plan.additions
                    .map { it.occurrenceIndex }
                    .toSet()
                    .size != plan.additions.size
            ) {
                throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.AMBIGUOUS)
            }
            val removalIds = plan.removals.mapTo(mutableSetOf()) { it.mappingId }
            if (plan.removals.size != removalIds.size ||
                !removalIds.all { it in sourceIds } ||
                plan.removals.any { removal -> sourceById[removal.mappingId]?.songId != removal.songId } ||
                keptExistingIds.any { it in removalIds } ||
                keptExistingIds + removalIds != sourceIds
            ) {
                throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.AMBIGUOUS)
            }
            for (assignment in plan.matchAssignments) {
                val valid =
                    (assignment.existingMappingId != null && assignment.existingMappingId in keptExistingIds) ||
                        (assignment.occurrenceIndex != null && assignment.occurrenceIndex in newOccurrences)
                if (!valid || (assignment.existingMappingId != null && assignment.occurrenceIndex != null)) {
                    throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.AMBIGUOUS)
                }
            }
            val resolvedNewSongs = mutableMapOf<Int, String>()
            val now = Clock.System.now().toLocalDateTime(TimeZone.UTC)
            var baselineEntries: List<SpotifySyncBaselineEntry>? = null
            database.useWriterConnection { connection ->
                connection.immediateTransaction {
                    val dao = database.dao()
                    val current =
                        dao.playlistEntityById(plan.playlistId)
                            ?: throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.NOT_LINKED)
                    if (!current.isEligibleLocalSpotifySyncPlaylist(plan.playlistId, importSourceId)) {
                        throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.NOT_LINKED)
                    }
                    val currentMaps = dao.playlistSongMaps(plan.playlistId, Int.MIN_VALUE)
                    val currentRows = currentMaps.map { LocalPlaylistRow(it.id, it.songId, it.position) }
                    if (currentRows != sourceRows ||
                        currentMaps.map { it.id } != plan.sourceMappingOrder
                    ) {
                        throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.STALE_LOCAL)
                    }
                    val currentMatches =
                        database
                            .importTrackMatchDao()
                            .importTrackMatches(plan.playlistId, ImportSourceType.SPOTIFY.name)
                            .map { it.trackKey to it.songId }
                            .toSet()
                    if (currentMatches != plan.sourceMatches.map { it.trackKey to it.songId }.toSet()) {
                        throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.STALE_LOCAL)
                    }
                    if (SpotifyPlaylistSyncBaselineStore.get(plan.playlistId, importSourceId) != plan.sourceBaseline) {
                        throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.STALE_LOCAL)
                    }
                    val mapsById = currentMaps.associateBy(PlaylistSongMap::id)
                    for (row in plan.finalRows) {
                        if (row is SpotifySyncFinalRow.Existing) {
                            val existing =
                                mapsById[row.mappingId]
                                    ?: throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.STALE_LOCAL)
                            if (existing.songId != row.songId) {
                                throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.STALE_LOCAL)
                            }
                        }
                    }
                    if (!plan.hasChanges) {
                        baselineEntries =
                            plan.finalRows.mapNotNull { row ->
                                val existing = row as? SpotifySyncFinalRow.Existing ?: return@mapNotNull null
                                val ref = existing.occurrenceRef ?: return@mapNotNull null
                                SpotifySyncBaselineEntry(ref.uri, ref.uid, ref.trackKey, existing.mappingId, existing.songId)
                            }
                        return@immediateTransaction
                    }
                    if (plan.removals.isNotEmpty()) {
                        dao.deletePlaylistMappings(plan.playlistId, plan.removals.map { it.mappingId })
                    }
                    for (addition in plan.additions) {
                        val song = resolvedAdditions.getValue(addition.occurrenceIndex)
                        val existingSong = dao.getSongById(song.id)?.song
                        if (existingSong == null) {
                            dao.upsert(song.toEntity())
                            storeMissingArtists(song)
                        } else if (dao.songArtistMap(song.id).isEmpty()) {
                            storeMissingArtists(song)
                        }
                        resolvedNewSongs[addition.occurrenceIndex] = song.id
                    }
                    plan.finalRows.forEachIndexed { index, row ->
                        when (row) {
                            is SpotifySyncFinalRow.Existing -> {
                                dao.updateMappingPosition(plan.playlistId, row.mappingId, index)
                            }

                            is SpotifySyncFinalRow.New -> {
                                val songId =
                                    resolvedNewSongs[row.occurrenceIndex]
                                        ?: throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.RESOLUTION_INCOMPLETE)
                                dao.insert(
                                    PlaylistSongMap(
                                        playlistId = plan.playlistId,
                                        songId = songId,
                                        position = index,
                                    ),
                                )
                            }
                        }
                    }
                    database.importTrackMatchDao().deleteMatchesForPlaylist(plan.playlistId, ImportSourceType.SPOTIFY.name)
                    val matches =
                        plan.matchAssignments
                            .mapNotNull { assignment: SpotifySyncMatchAssignment ->
                                val songId =
                                    assignment.existingMappingId?.let { mapsById[it]?.songId }
                                        ?: assignment.occurrenceIndex?.let { resolvedNewSongs[it] }
                                        ?: throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.AMBIGUOUS)
                                ImportTrackMatch(plan.playlistId, ImportSourceType.SPOTIFY.name, assignment.trackKey, songId)
                            }.distinctBy(ImportTrackMatch::trackKey)
                    if (matches.isNotEmpty()) database.importTrackMatchDao().upsert(matches)
                    dao.updatePlaylistLastUpdated(plan.playlistId, now)
                    val updatedMaps = dao.playlistSongMaps(plan.playlistId, Int.MIN_VALUE)
                    if (updatedMaps.size != plan.finalRows.size) {
                        throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.STALE_LOCAL)
                    }
                    val existingRowsById = plan.finalRows.filterIsInstance<SpotifySyncFinalRow.Existing>().associateBy { it.mappingId }
                    if (existingRowsById.size != plan.finalRows.count { it is SpotifySyncFinalRow.Existing }) {
                        throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.AMBIGUOUS)
                    }
                    val newRowsByPosition =
                        plan.finalRows
                            .withIndex()
                            .mapNotNull { (position, row) -> (row as? SpotifySyncFinalRow.New)?.let { position to it } }
                            .toMap()
                    val entries = ArrayList<SpotifySyncBaselineEntry>()
                    updatedMaps.forEachIndexed { index, map ->
                        val existingRow = existingRowsById[map.id]
                        if (existingRow != null) {
                            if (map.position != index || map.songId != existingRow.songId) {
                                throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.STALE_LOCAL)
                            }
                            existingRow.occurrenceRef?.let { ref ->
                                entries += SpotifySyncBaselineEntry(ref.uri, ref.uid, ref.trackKey, map.id, map.songId)
                            }
                        } else {
                            val newRow =
                                newRowsByPosition[index]
                                    ?: throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.STALE_LOCAL)
                            val expectedSongId =
                                resolvedNewSongs[newRow.occurrenceIndex]
                                    ?: throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.RESOLUTION_INCOMPLETE)
                            if (map.position != index || map.songId != expectedSongId) {
                                throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.STALE_LOCAL)
                            }
                            val ref = newRow.occurrenceRef
                            entries += SpotifySyncBaselineEntry(ref.uri, ref.uid, ref.trackKey, map.id, map.songId)
                        }
                    }
                    val expectedEntryCount = plan.finalRows.count { it.occurrenceRef != null }
                    if (entries.size != expectedEntryCount) {
                        throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.STALE_LOCAL)
                    }
                    baselineEntries = entries
                }
            }
            val savedBaseline =
                baselineEntries
                    ?: throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.GENERIC)
            SpotifyPlaylistSyncBaselineStore.save(
                playlistId = plan.playlistId,
                importSourceId = importSourceId,
                entries = savedBaseline,
            )
            if (plan.hasChanges) {
                PlaylistChanges.notifyChanged(plan.playlistId)
                MetrofyRecommendationEngine.default.invalidate()
            }
            Result.success(Unit)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }

    suspend fun prepareFromInput(
        input: String,
        fallbackTitles: PlaylistImportFallbackTitles? = null,
        onProgress: (loaded: Int, total: Int?) -> Unit = { _, _ -> },
    ): Result<ImportedPlaylistData> =
        try {
            val trimmed = input.trim()
            val data =
                if (UnifiedPlaylistImporter.isYouTubePlaylistInput(trimmed)) {
                    val (title, songs, coverUrl) = loadYouTubePlaylist(trimmed, fallbackTitles?.importedPlaylist).getOrThrow()
                    ImportedPlaylistData(
                        title = title,
                        tracks =
                            songs.map { song ->
                                CsvTrack(song.title, song.artists.joinToString { it.name }, song.id)
                            },
                        source = getString(Res.string.import_source_youtube_music),
                        sourceYouTubePlaylistId = parsePlaylistId(trimmed),
                        coverUrl = coverUrl,
                    )
                } else {
                    UnifiedPlaylistImporter.parseFromInput(trimmed, fallbackTitles, onProgress).getOrThrow()
                }
            Result.success(data)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }

    suspend fun loadYouTubePlaylist(
        input: String,
        fallbackTitle: String? = null,
    ): Result<Triple<String, List<SongItem>, String?>> =
        try {
            val playlistId = parsePlaylistId(input) ?: throw ImportException(ImportErrorKey.InvalidYouTubeUrl)
            val sections = repository.getPlaylist(playlistId, applyContentFilters = false)
            val items = sections.values.flatten()
            val title =
                items.filterIsInstance<PlaylistItem>().firstOrNull()?.title ?: fallbackTitle ?: getString(Res.string.imported_playlist)
            val coverUrl = items.filterIsInstance<PlaylistItem>().firstOrNull()?.thumbnail
            val songs = sections.playlistSongOccurrences()
            if (songs.isEmpty()) throw ImportException(ImportErrorKey.NoTracksToImport)
            Result.success(Triple(title, songs, coverUrl))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }

    suspend fun import(
        name: String,
        songs: List<SongItem>,
        destination: Destination,
        onProgress: (imported: Int, total: Int) -> Unit = { _, _ -> },
    ): Result<ImportResult> = importVerbose(name, songs, destination) { imp, tot, _ -> onProgress(imp, tot) }

    suspend fun importVerbose(
        name: String,
        songs: List<SongItem>,
        destination: Destination,
        sourceYouTubePlaylistId: String? = null,
        coverUrl: String? = null,
        description: String? = null,
        onProgress: (imported: Int, total: Int, currentSong: SongItem?) -> Unit = { _, _, _ -> },
    ): Result<ImportResult> {
        val importSongs = if (destination == Destination.Favorites) songs.distinctBy { it.id } else songs
        var createdRemotePlaylistId: String? = null
        var importedSongCount = 0
        var resumablePlaylist: PlaylistEntity? = null
        return try {
            if (name.isBlank()) throw ImportException(ImportErrorKey.EmptyInput)
            if (songs.isEmpty()) throw ImportException(ImportErrorKey.NoTracksToImport)
            if (destination is Destination.EXISTING && !destination.playlist.isEditable) {
                throw ImportException(ImportErrorKey.Generic)
            }
            val now = Clock.System.now().toLocalDateTime(TimeZone.UTC)
            if (destination.isRemote && importSongs.any(SongItem::isLocal)) {
                throw ImportException(ImportErrorKey.LocalFilesRequireLocalPlaylist)
            }

            if (destination == Destination.Favorites) {
                val playlist =
                    PlaylistEntity(
                        id = "favorites",
                        name = name.ifBlank { getString(Res.string.favorites) },
                        isLocal = true,
                    )
                resumablePlaylist = playlist
                val account = SongLikeState.activateCurrentAccount()
                val voteSession = SongLikeState.voteSession(repository, account)
                return SongLikeState.withImportVoteSync {
                    val appendLikes = SongLikeState.captureLikeImporter()
                    if (SongLikeState.activateCurrentAccount() != account) throw CancellationException("YouTube account changed")
                    val songsToLike = importSongs.filterNot { SongLikeState.isLiked(it.id) }

                    val persistedLikes = mutableListOf<SongItem>()
                    try {
                        suspend fun persistLikedSong(song: SongItem) {
                            database.useWriterConnection { connection ->
                                connection.immediateTransaction { persistSongToFavorites(song, now, isNewLike = true) }
                            }
                            importedSongCount++
                            persistedLikes += song
                            onProgress(importedSongCount, importSongs.size, song)
                        }

                        val pendingIds = songsToLike.mapTo(mutableSetOf(), SongItem::id)
                        importSongs.filter { it.id !in pendingIds }.forEach { song ->
                            database.useWriterConnection { connection ->
                                connection.immediateTransaction { persistSongToFavorites(song, now, isNewLike = false) }
                            }
                        }
                        val remoteSongs = songsToLike.filterNot(SongItem::isLocal)
                        val remoteById = remoteSongs.associateBy(SongItem::id)
                        if (SongLikeState.activateCurrentAccount() != account) throw CancellationException("YouTube account changed")
                        val voteResult =
                            repository.likeVideos(remoteSongs.map(SongItem::id), voteSession) { id ->
                                remoteById[id]?.let { persistLikedSong(it) }
                            }
                        if (!voteResult.authenticated) remoteSongs.forEach { persistLikedSong(it) }
                        songsToLike.filter(SongItem::isLocal).forEach { persistLikedSong(it) }
                        val failedSongCount = if (voteResult.authenticated) remoteSongs.size - voteResult.succeededIds.size else 0
                        if (failedSongCount > 0) {
                            return@withImportVoteSync Result.failure(
                                IncompleteImportException(playlist, importedSongCount, failedSongCount, null),
                            )
                        }
                        Result.success(ImportResult(playlist, importedSongCount))
                    } finally {
                        appendLikes(persistedLikes)
                    }
                }
            }

            val session = repository.playbackTrackingSession()
            val firstThumbnail = importSongs.firstOrNull { !it.thumbnail.isNullOrBlank() }?.thumbnail
            val normalizedCover = coverUrl?.takeIf(String::isNotBlank)
            val normalizedDescription = description?.takeIf(String::isNotBlank)
            var playlist =
                when (destination) {
                    Destination.NewLocal -> {
                        PlaylistEntity(
                            name = name.trim(),
                            isLocal = true,
                            bookmarkedAt = now,
                            createdAt = now,
                            lastUpdateTime = now,
                            thumbnailUrl = normalizedCover ?: firstThumbnail,
                            customThumbnailUrl = normalizedCover,
                            description = normalizedDescription,
                            remoteSongCount = importSongs.size,
                        )
                    }

                    Destination.NewSynced -> {
                        val remoteId = repository.createPlaylist(name).getOrThrow().removePrefix("VL")
                        createdRemotePlaylistId = remoteId
                        PlaylistEntity(
                            name = name.trim(),
                            browseId = remoteId,
                            bookmarkedAt = now,
                            createdAt = now,
                            lastUpdateTime = now,
                            isEditable = true,
                            isAutoSync = true,
                            isLocal = false,
                            thumbnailUrl = normalizedCover ?: firstThumbnail,
                            customThumbnailUrl = normalizedCover,
                            description = normalizedDescription,
                            remoteSongCount = importSongs.size,
                        )
                    }

                    is Destination.EXISTING -> {
                        destination.playlist.withImportedMetadata(normalizedCover, normalizedDescription, now)
                    }

                    Destination.Favorites -> {
                        error("Favorites handled above")
                    }
                }

            suspend fun currentDestination(): PlaylistEntity {
                val current =
                    database.dao().findPlaylistEntity(playlist.id)?.takeIf {
                        it.id == playlist.id && it.isEditable && it.isLocal == playlist.isLocal && it.browseId == playlist.browseId
                    } ?: throw ImportException(ImportErrorKey.Generic)
                val updated = current.withImportedMetadata(normalizedCover, normalizedDescription, now)
                if (updated != current) database.dao().upsert(updated)
                return updated
            }

            val remoteId = playlist.browseId?.removePrefix("VL")?.takeUnless { playlist.isLocal }
            resumablePlaylist = playlist.takeIf { remoteId != null || destination is Destination.EXISTING }
            val remoteCounts =
                if (shouldLoadRemotePlaylistSongs(remoteId, createdRemotePlaylistId)) {
                    remoteSongCounts(requireNotNull(remoteId)).toMutableMap()
                } else {
                    mutableMapOf()
                }
            val requestedCounts = mutableMapOf<String, Int>()

            fun nextOccurrence(song: SongItem): Int = (requestedCounts.getOrElse(song.id) { 0 } + 1).also { requestedCounts[song.id] = it }
            if (remoteId == null) {
                val batchSize = 250
                importSongs.chunked(batchSize).forEachIndexed { batchIndex, chunk ->
                    var committedCount = 0
                    database.useWriterConnection { connection ->
                        connection.immediateTransaction {
                            val dao = database.dao()
                            // Matching can outlive a rename or deletion. Never write the original destination back.
                            if (destination is Destination.EXISTING) {
                                playlist = currentDestination()
                            } else if (batchIndex == 0) {
                                dao.upsert(playlist)
                            }
                            val chunkSongIds = chunk.map(SongItem::id).distinct()
                            val chunkExistingSongIds =
                                dao.songEntitiesByIds(chunkSongIds).mapTo(mutableSetOf(), SongEntity::id)
                            val chunkExistingArtistIds = mutableSetOf<String>()
                            var nextPosition = dao.nextPlaylistPosition(playlist.id)
                            chunk.forEach { song ->
                                if (
                                    persistSong(
                                        playlist = playlist,
                                        song = song,
                                        nextPosition = nextPosition,
                                        occurrence = nextOccurrence(song),
                                        existingSongIds = chunkExistingSongIds,
                                        existingArtistIds = chunkExistingArtistIds,
                                        updatePlaylistTimestamp = false,
                                    )
                                ) {
                                    committedCount++
                                    nextPosition++
                                }
                            }
                            if (committedCount > 0) dao.updatePlaylistLastUpdated(playlist.id)
                        }
                    }
                    importedSongCount += committedCount
                    resumablePlaylist = playlist
                    onProgress(importedSongCount, importSongs.size, chunk.lastOrNull())
                }
            } else {
                if (destination is Destination.EXISTING) {
                    playlist = currentDestination()
                } else {
                    database.dao().upsert(playlist)
                }
                val originalRemoteCounts = remoteCounts.toMap()
                val selectedIds = importSongs.map { it.id }
                if (sourceYouTubePlaylistId != null && selectedIds.none { it in remoteCounts }) {
                    val sourceSongs = mutableListOf<SongItem>()
                    try {
                        repository.getPlaylistPages(sourceYouTubePlaylistId, applyContentFilters = false).collect { page ->
                            sourceSongs.addAll(page.sections.playlistSongOccurrences())
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        sourceSongs.clear()
                    }
                    if (sourceSongs.map { it.id } == selectedIds) {
                        val copied = repository.addPlaylistToPlaylist(remoteId, sourceYouTubePlaylistId, session)
                        if (copied.isSuccess) {
                            remoteCounts.putAll(selectedIds.groupingBy { it }.eachCount())
                        } else {
                            remoteCounts.clear()
                            remoteCounts.putAll(remoteSongCounts(remoteId))
                        }
                    }
                }
                var failedSongCount = 0
                var firstFailure: Throwable? = null
                importSongs.forEach { song ->
                    val occurrence = nextOccurrence(song)
                    val addedRemotely = remoteCounts.getOrElse(song.id) { 0 } < occurrence
                    if (addedRemotely) {
                        val addResult = addRemoteSong(remoteId, song.id, occurrence, session)
                        if (addResult.isFailure) {
                            failedSongCount++
                            if (firstFailure == null) firstFailure = addResult.exceptionOrNull()
                            onProgress(importedSongCount, importSongs.size, song)
                            return@forEach
                        }
                        remoteCounts[song.id] = occurrence
                    }
                    val persisted =
                        database.useWriterConnection { connection ->
                            connection.immediateTransaction {
                                if (destination is Destination.EXISTING) playlist = currentDestination()
                                persistSong(
                                    playlist,
                                    song,
                                    occurrence = occurrence,
                                )
                            }
                        }
                    if (persisted || originalRemoteCounts.getOrElse(song.id) { 0 } < occurrence) importedSongCount++
                    onProgress(importedSongCount, importSongs.size, song)
                }
                if (failedSongCount > 0) {
                    return Result.failure(
                        IncompleteImportException(
                            playlist = playlist,
                            importedSongCount = importedSongCount,
                            failedSongCount = failedSongCount,
                            cause = firstFailure,
                        ),
                    )
                }
            }
            Result.success(ImportResult(playlist, importedSongCount))
        } catch (error: CancellationException) {
            val partial = resumablePlaylist
            if (partial != null) throw CancelledImportException(partial, importedSongCount, error)
            throw error
        } catch (error: Exception) {
            val partial = resumablePlaylist
            Result.failure(
                if (partial != null && error !is IncompleteImportException) {
                    IncompleteImportException(
                        playlist = partial,
                        importedSongCount = importedSongCount,
                        failedSongCount = (importSongs.size - importedSongCount).coerceAtLeast(1),
                        cause = error,
                    )
                } else {
                    error
                },
            )
        } finally {
            // Earlier batches stay committed even if a later batch fails or the import is cancelled.
            val local = resumablePlaylist
            if (importedSongCount > 0) {
                withContext(NonCancellable) {
                    if (local?.isLocal == true) PlaylistChanges.notifyChanged(local.id)
                    MetrofyRecommendationEngine.default.invalidate()
                }
            }
        }
    }

    /** Finds an editable local playlist matching [importSourceId] or [name] so re-imports resume without duplicating. */
    suspend fun findExistingLocalPlaylist(
        name: String,
        importSourceId: String? = null,
    ): PlaylistEntity? {
        val localPlaylists =
            database
                .dao()
                .allPlaylists()
                .first()
                .filter { it.isLocal && it.isEditable }
        val normalizedSource = importSourceId?.trim()?.takeIf(String::isNotEmpty)
        if (normalizedSource != null) {
            localPlaylists.firstOrNull { it.importSourceId == normalizedSource }?.let { return it }
        }
        val normalizedName = name.trim()
        if (normalizedName.isEmpty()) return null
        return localPlaylists.firstOrNull {
            it.name.trim().equals(normalizedName, ignoreCase = true) &&
                (normalizedSource == null || it.importSourceId == null || it.importSourceId == normalizedSource)
        }
    }

    /**
     * Resolves and persists tracks in bounded chunks for local destinations so very long imports keep
     * committed progress and reuse [ImportTrackMatchDao] matches when resumed.
     */
    suspend fun importTracksProgressively(
        name: String,
        tracks: List<CsvTrack>,
        destination: Destination,
        provider: ImportSourceType?,
        coverUrl: String? = null,
        description: String? = null,
        importSourceId: String? = null,
        onResolving: (resolved: Int, total: Int, currentTrack: CsvTrack?) -> Unit = { _, _, _ -> },
        onSaving: (imported: Int, total: Int, currentSong: SongItem?) -> Unit = { _, _, _ -> },
        onCoolingDown: (resumeAtEpochMs: Long, resolved: Int, total: Int) -> Unit = { _, _, _ -> },
        onPlaylistReady: ((playlistId: String, importedSoFar: Int) -> Unit)? = null,
        appendToExisting: Boolean = false,
        priorSongOccurrences: Map<String, Int> = emptyMap(),
    ): Result<ProgressiveImportResult> {
        if (destination.isRemote) return Result.failure(IllegalArgumentException("Remote imports use the synced path"))
        if (name.isBlank()) return Result.failure(ImportException(ImportErrorKey.EmptyInput))
        if (tracks.isEmpty()) return Result.failure(ImportException(ImportErrorKey.NoTracksToImport))
        if (destination is Destination.EXISTING && !destination.playlist.isEditable) {
            return Result.failure(ImportException(ImportErrorKey.Generic))
        }
        return withImportPriority {
            if (destination == Destination.Favorites) {
                importFavoritesProgressively(
                    name = name,
                    tracks = tracks,
                    provider = provider,
                    onResolving = onResolving,
                    onSaving = onSaving,
                    onCoolingDown = onCoolingDown,
                    onPlaylistReady = onPlaylistReady,
                )
            } else {
                importLocalPlaylistProgressively(
                    name = name,
                    tracks = tracks,
                    destination = destination,
                    provider = provider,
                    coverUrl = coverUrl,
                    description = description,
                    importSourceId = importSourceId,
                    onResolving = onResolving,
                    onSaving = onSaving,
                    onCoolingDown = onCoolingDown,
                    onPlaylistReady = onPlaylistReady,
                    appendToExisting = appendToExisting,
                    priorSongOccurrences = priorSongOccurrences,
                )
            }
        }
    }

    suspend fun searchMatchCandidates(
        track: CsvTrack,
        customQuery: String? = null,
        limit: Int = 12,
    ): List<MatchCandidateOption> = searchMatchCandidatesDetailed(track, customQuery, limit).candidates

    suspend fun searchMatchCandidatesDetailed(
        track: CsvTrack,
        customQuery: String? = null,
        limit: Int = 12,
        maxAttempts: Int = 2,
    ): MatchSearchResult {
        if (limit <= 0) return MatchSearchResult(emptyList())
        return withImportPriority {
            val sessionHolder = LazyImportSearchSession { repository.createImportSearchSession() }
            val candidates = LinkedHashMap<String, SongItem>()
            var hadFailure = false
            var rateLimited = false
            try {
                suspend fun search(
                    description: String,
                    block: suspend (ImportSearchSession) -> List<YTItem>,
                ): Boolean {
                    val outcome =
                        executeImportSearch(
                            sessionHolder = sessionHolder,
                            onCooldown = {},
                            description = description,
                            maxAttempts = maxAttempts,
                            block = block,
                        )
                    return when (outcome) {
                        is SearchCallOutcome.Success -> {
                            outcome.value.filterIsInstance<SongItem>().forEach { song ->
                                candidates.putIfAbsent(song.id, song)
                            }
                            true
                        }

                        is SearchCallOutcome.Failed -> {
                            hadFailure = true
                            if (outcome.isRateLimited) rateLimited = true
                            !outcome.isRateLimited
                        }
                    }
                }

                val trimmedCustom = customQuery?.trim()?.takeIf(String::isNotEmpty)
                if (trimmedCustom != null) {
                    if (
                        search("manual match search '$trimmedCustom'") { session ->
                            repository.searchFilteredForImport(trimmedCustom, SearchFilter.SONG, session)
                        }
                    ) {
                        search("manual match unfiltered search '$trimmedCustom'") { session ->
                            repository.searchUnfilteredForImport(trimmedCustom, session)
                        }
                    }
                } else {
                    val queries = TrackMatchScorer.buildSearchQueries(track.title, track.artist, track.album)
                    val query1 = queries.firstOrNull()?.takeIf(String::isNotBlank)
                    if (query1 != null) {
                        val query2 = queries.getOrNull(1)?.takeIf { it.isNotBlank() && it != query1 }
                        val firstOk =
                            search("manual match search '$query1'") { session ->
                                repository.searchFilteredForImport(query1, SearchFilter.SONG, session)
                            }
                        if (firstOk) {
                            val secondOk =
                                search("manual match unfiltered search '$query1'") { session ->
                                    repository.searchUnfilteredForImport(query1, session)
                                }
                            if (secondOk && candidates.size < limit && query2 != null) {
                                val thirdOk =
                                    search("manual match search '$query2'") { session ->
                                        repository.searchFilteredForImport(query2, SearchFilter.SONG, session)
                                    }
                                if (thirdOk && candidates.size < limit) {
                                    search("manual match unfiltered search '$query2'") { session ->
                                        repository.searchUnfilteredForImport(query2, session)
                                    }
                                }
                            }
                        }
                    }
                }

                if (candidates.isEmpty()) {
                    return@withImportPriority MatchSearchResult(emptyList(), failed = hadFailure, rateLimited = rateLimited)
                }
                val source = track.toMatchSource()
                val options =
                    candidates.values
                        .map { song ->
                            val engineMatch = SongMatchEngine.evaluate(source, listOf(SongMatchEngine.Candidate(song)))
                            val rawScore = engineMatch?.score ?: TrackMatchScorer.scoreCandidate(track, song)
                            MatchCandidateOption(
                                song = song,
                                matchPercent = rawScore.coerceIn(0, 100),
                                confidence = engineMatch?.confidence,
                            )
                        }.sortedWith(
                            compareBy<MatchCandidateOption> { candidateConfidenceRank(it.confidence) }
                                .thenByDescending { it.matchPercent },
                        ).take(limit)
                MatchSearchResult(options, failed = hadFailure && options.isEmpty(), rateLimited = rateLimited)
            } finally {
                withContext(NonCancellable) {
                    sessionHolder.close()
                }
            }
        }
    }

    suspend fun resolveYouTubeUrlOrId(input: String): SongItem? {
        val videoId = parseYouTubeVideoId(input) ?: return null
        return try {
            repository.getSongMetadata(videoId)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    suspend fun overrideImportedTrackMatch(
        playlistId: String,
        provider: ImportSourceType,
        trackKey: String,
        oldSongId: String?,
        newSong: SongItem,
        mappingId: Int? = null,
    ): Boolean {
        writeImportedTrackMatch(
            playlistId = playlistId,
            provider = provider,
            trackKey = trackKey,
            oldSongId = oldSongId,
            newSong = newSong,
            mappingId = mappingId,
        )
        ImportManualMatchOverrides.setOverride(provider.name, trackKey, newSong.id)
        putSessionCachedMatch(trackKey, newSong)
        PlaylistChanges.notifyChanged(playlistId)
        MetrofyRecommendationEngine.default.invalidate()
        return true
    }

    suspend fun resetImportedTrackMatch(
        playlistId: String,
        provider: ImportSourceType,
        track: CsvTrack,
        trackKey: String,
        currentSongId: String?,
        mappingId: Int? = null,
    ): SongItem? {
        ImportManualMatchOverrides.removeOverride(provider.name, trackKey)
        removeSessionCachedMatch(trackKey)
        val sessionHolder = LazyImportSearchSession { repository.createImportSearchSession() }
        val albumCache = AlbumLookupCache()
        val resolution =
            try {
                resolveTrackWithLadder(
                    track = track,
                    sessionHolder = sessionHolder,
                    onCooldown = {},
                    albumCache = albumCache,
                )
            } finally {
                withContext(NonCancellable) {
                    sessionHolder.close()
                }
            }
        val autoSong =
            resolution.song?.takeIf {
                resolution.confidence == SongMatchEngine.Confidence.SURE ||
                    resolution.confidence == SongMatchEngine.Confidence.DOUBTFUL
            } ?: return null
        writeImportedTrackMatch(
            playlistId = playlistId,
            provider = provider,
            trackKey = trackKey,
            oldSongId = currentSongId,
            newSong = autoSong,
            mappingId = mappingId,
        )
        putSessionCachedMatch(trackKey, autoSong)
        PlaylistChanges.notifyChanged(playlistId)
        MetrofyRecommendationEngine.default.invalidate()
        return autoSong
    }

    private fun candidateConfidenceRank(confidence: SongMatchEngine.Confidence?): Int =
        when (confidence) {
            SongMatchEngine.Confidence.SURE -> 0
            SongMatchEngine.Confidence.DOUBTFUL -> 1
            SongMatchEngine.Confidence.OTHER_VERSION -> 2
            null -> 3
        }

    private suspend fun resolveSafeImportSourceId(
        targetPlaylistId: String,
        candidateSourceId: String?,
    ): String? {
        val normalized = candidateSourceId?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val hasCollision =
            database
                .dao()
                .allPlaylists()
                .first()
                .any { it.importSourceId == normalized && it.id != targetPlaylistId }
        return if (hasCollision) null else normalized
    }

    private suspend fun importLocalPlaylistProgressively(
        name: String,
        tracks: List<CsvTrack>,
        destination: Destination,
        provider: ImportSourceType?,
        coverUrl: String?,
        description: String?,
        importSourceId: String?,
        onResolving: (resolved: Int, total: Int, currentTrack: CsvTrack?) -> Unit,
        onSaving: (imported: Int, total: Int, currentSong: SongItem?) -> Unit,
        onCoolingDown: (resumeAtEpochMs: Long, resolved: Int, total: Int) -> Unit,
        onPlaylistReady: ((playlistId: String, importedSoFar: Int) -> Unit)?,
        appendToExisting: Boolean,
        priorSongOccurrences: Map<String, Int> = emptyMap(),
    ): Result<ProgressiveImportResult> {
        val now = Clock.System.now().toLocalDateTime(TimeZone.UTC)
        val normalizedCover = coverUrl?.takeIf(String::isNotBlank)
        val normalizedDescription = description?.takeIf(String::isNotBlank)
        val normalizedSourceId = importSourceId?.trim()?.takeIf(String::isNotEmpty)
        var playlist =
            when (destination) {
                Destination.NewLocal -> {
                    val created =
                        PlaylistEntity(
                            name = name.trim(),
                            isLocal = true,
                            bookmarkedAt = now,
                            createdAt = now,
                            lastUpdateTime = now,
                            thumbnailUrl = normalizedCover,
                            customThumbnailUrl = normalizedCover,
                            description = normalizedDescription,
                            remoteSongCount = tracks.size,
                        )
                    val safeSourceId = resolveSafeImportSourceId(created.id, normalizedSourceId)
                    created.copy(importSourceId = safeSourceId)
                }

                is Destination.EXISTING -> {
                    val safeSourceId = resolveSafeImportSourceId(destination.playlist.id, normalizedSourceId)
                    destination.playlist
                        .withImportedMetadata(normalizedCover, normalizedDescription, now)
                        .let { updated ->
                            if (safeSourceId != null && updated.importSourceId == null) {
                                updated.copy(importSourceId = safeSourceId)
                            } else {
                                updated
                            }
                        }
                }

                else -> {
                    error("Unsupported local playlist destination")
                }
            }
        var persistingPlaylist = destination is Destination.EXISTING
        var resumablePlaylist: PlaylistEntity? = playlist.takeIf { persistingPlaylist }
        var importedSongCount = 0
        var resolvedSongCount = 0
        val unresolved = mutableListOf<CsvTrack>()
        val pending = mutableListOf<CsvTrack>()
        val reviewTracks = mutableListOf<TrackReviewEntry>()
        val requestedCounts = mutableMapOf<String, Int>()
        if (priorSongOccurrences.isNotEmpty()) {
            requestedCounts.putAll(priorSongOccurrences)
        } else if (appendToExisting && destination is Destination.EXISTING) {
            database.dao().playlistSongMaps(destination.playlist.id, 0).forEach { map ->
                requestedCounts[map.songId] = requestedCounts.getOrElse(map.songId) { 0 } + 1
            }
        }
        var pausedForRateLimit = false
        val committedSongCounts = mutableMapOf<String, Int>()

        fun nextOccurrence(song: SongItem): Int = (requestedCounts.getOrElse(song.id) { 0 } + 1).also { requestedCounts[song.id] = it }

        val cacheProvider = provider ?: ImportSourceType.FILE_OR_TEXT
        val cachedMatches = loadCachedImportMatches(playlist.id, cacheProvider)
        val mutableCache = cachedMatches.songs.toMutableMap()
        rateLimitController.beginImportSession(countUncachedTracks(tracks, mutableCache))
        val manualOverrideSongIds = cachedMatches.manualOverrideSongIds
        val localLibraryIndex = loadLocalLibraryIndex(includeLocalFiles = true)
        val sessionHolder = LazyImportSearchSession { repository.createImportSearchSession() }
        val albumCache = AlbumLookupCache()
        val cacheMutex = Mutex()
        val candidatePool = SearchCandidatePool()
        val stats = ResolutionStatsCollector()
        val albumExpansionTracker =
            AlbumExpansionTracker(
                tracks = tracks,
                albumCache = albumCache,
                candidatePool = candidatePool,
                cacheMutex = cacheMutex,
                cached = mutableCache,
                sessionHolder = sessionHolder,
                stats = stats,
            )
        var processedCount = 0
        var firstFallbackThumbnail: String? = null
        var resolvedAny = false
        return try {
            val prefetchBeforeFirstChunk = tracks.size <= FIRST_LOCAL_IMPORT_CHUNK_SIZE
            if (prefetchBeforeFirstChunk) {
                prefetchAlbumsForTracks(
                    tracks = tracks,
                    cached = mutableCache,
                    manualOverrideSongIds = manualOverrideSongIds,
                    localLibraryIndex = localLibraryIndex,
                    allowLocalSongs = true,
                    sessionHolder = sessionHolder,
                    albumCache = albumCache,
                    candidatePool = candidatePool,
                    stats = stats,
                    total = tracks.size,
                    onCoolingDown = onCoolingDown,
                )
            }
            var albumsPrefetched = prefetchBeforeFirstChunk
            val chunks = progressiveImportChunks(tracks)
            for ((chunkIndex, chunk) in chunks.withIndex()) {
                val resolvedChunk =
                    resolveTrackChunk(
                        chunk = chunk,
                        cached = mutableCache,
                        cacheMutex = cacheMutex,
                        manualOverrideSongIds = manualOverrideSongIds,
                        localLibraryIndex = localLibraryIndex,
                        sessionHolder = sessionHolder,
                        albumCache = albumCache,
                        candidatePool = candidatePool,
                        albumExpansionTracker = albumExpansionTracker,
                        stats = stats,
                        completedBefore = processedCount,
                        total = tracks.size,
                        onResolving = onResolving,
                        onCoolingDown = onCoolingDown,
                    )
                processedCount += chunk.size
                if (resolvedChunk.any { it.searchFailed && it.rateLimited }) pausedForRateLimit = true
                val firstFailedIndex = resolvedChunk.indexOfFirst { it.song == null && it.searchFailed }
                if (firstFailedIndex >= 0) {
                    for (index in firstFailedIndex + 1 until resolvedChunk.size) {
                        val result = resolvedChunk[index]
                        val lateSong = result.song
                        if (
                            !result.searchFailed &&
                            result.confidence == SongMatchEngine.Confidence.SURE &&
                            lateSong != null
                        ) {
                            val lateKey = result.track.matchKey()
                            mutableCache[lateKey] = lateSong
                            putSessionCachedMatch(lateKey, lateSong)
                        }
                    }
                }
                val prefix = if (firstFailedIndex >= 0) resolvedChunk.subList(0, firstFailedIndex) else resolvedChunk
                val matches = prefix.mapNotNull { result -> result.song?.let { result.track to it } }
                val pendingChunk =
                    if (firstFailedIndex >= 0) chunk.subList(firstFailedIndex, chunk.size) else emptyList()
                unresolved += prefix.filter { it.song == null && !it.searchFailed }.map { it.track }
                pending += pendingChunk
                resolvedSongCount += matches.size
                matches.forEach { (track, song) -> mutableCache[track.matchKey()] = song }
                reviewTracks += prefix.mapNotNull { it.toReviewEntry(playlist.id, provider) }
                if (matches.isNotEmpty()) {
                    resolvedAny = true
                    if (normalizedCover == null && firstFallbackThumbnail == null) {
                        firstFallbackThumbnail = matches.firstOrNull { !it.second.thumbnail.isNullOrBlank() }?.second?.thumbnail
                    }
                    val verifiedSourceId =
                        if (normalizedSourceId != null && (!persistingPlaylist || destination is Destination.EXISTING)) {
                            resolveSafeImportSourceId(playlist.id, normalizedSourceId)
                        } else {
                            null
                        }
                    var committedCount = 0
                    var lastSong: SongItem? = null
                    database.useWriterConnection { connection ->
                        connection.immediateTransaction {
                            val dao = database.dao()
                            if (destination is Destination.EXISTING) {
                                val current =
                                    dao.findPlaylistEntity(playlist.id)?.takeIf {
                                        it.id == playlist.id && it.isEditable && it.isLocal == playlist.isLocal &&
                                            it.browseId == playlist.browseId
                                    } ?: throw ImportException(ImportErrorKey.Generic)
                                val updated =
                                    current
                                        .withImportedMetadata(normalizedCover, normalizedDescription, now)
                                        .let { entity ->
                                            if (verifiedSourceId != null && entity.importSourceId == null) {
                                                entity.copy(importSourceId = verifiedSourceId)
                                            } else {
                                                entity
                                            }
                                        }
                                if (updated != current) dao.upsert(updated)
                                playlist = updated
                            } else {
                                val firstCommit = !persistingPlaylist
                                if (firstCommit) {
                                    playlist =
                                        playlist.copy(
                                            thumbnailUrl = normalizedCover ?: firstFallbackThumbnail ?: playlist.thumbnailUrl,
                                            customThumbnailUrl = normalizedCover ?: playlist.customThumbnailUrl,
                                            description = normalizedDescription ?: playlist.description,
                                            importSourceId = verifiedSourceId,
                                        )
                                    dao.upsert(playlist)
                                    persistingPlaylist = true
                                }
                            }
                            val chunkSongIds = matches.map { it.second.id }.distinct()
                            val chunkExistingSongIds =
                                dao.songEntitiesByIds(chunkSongIds).mapTo(mutableSetOf(), SongEntity::id)
                            val chunkExistingArtistIds = mutableSetOf<String>()
                            var nextPosition = dao.nextPlaylistPosition(playlist.id)
                            val cacheRows = mutableListOf<ImportTrackMatch>()
                            matches.forEach { (track, song) ->
                                val occurrence = nextOccurrence(song)
                                if (
                                    persistSong(
                                        playlist = playlist,
                                        song = song,
                                        nextPosition = nextPosition,
                                        occurrence = occurrence,
                                        existingSongIds = chunkExistingSongIds,
                                        existingArtistIds = chunkExistingArtistIds,
                                        updatePlaylistTimestamp = false,
                                    )
                                ) {
                                    committedCount++
                                    committedSongCounts[song.id] = (committedSongCounts[song.id] ?: 0) + 1
                                    nextPosition++
                                }
                                cacheRows += ImportTrackMatch(playlist.id, cacheProvider.name, track.matchKey(), song.id)
                                lastSong = song
                            }
                            if (committedCount > 0) dao.updatePlaylistLastUpdated(playlist.id)
                            if (cacheRows.isNotEmpty()) {
                                database.importTrackMatchDao().upsert(cacheRows.distinctBy(ImportTrackMatch::trackKey))
                            }
                        }
                    }
                    importedSongCount += committedCount
                    resumablePlaylist = playlist
                    if (committedCount > 0) {
                        PlaylistChanges.notifyChanged(playlist.id)
                        onPlaylistReady?.invoke(playlist.id, importedSongCount)
                    }
                    onSaving(importedSongCount, tracks.size, lastSong)
                } else {
                    onSaving(importedSongCount, tracks.size, null)
                }
                if (pendingChunk.isNotEmpty()) {
                    for (remainingIndex in chunkIndex + 1 until chunks.size) {
                        pending += chunks[remainingIndex]
                    }
                    break
                }
                if (chunkIndex == 0 && !albumsPrefetched) {
                    albumsPrefetched = true
                    if (!rateLimitController.isUnderThrottlePressure() && tracks.size > FIRST_LOCAL_IMPORT_CHUNK_SIZE) {
                        prefetchAlbumsForTracks(
                            tracks = tracks.drop(FIRST_LOCAL_IMPORT_CHUNK_SIZE),
                            cached = mutableCache,
                            manualOverrideSongIds = manualOverrideSongIds,
                            localLibraryIndex = localLibraryIndex,
                            allowLocalSongs = true,
                            sessionHolder = sessionHolder,
                            albumCache = albumCache,
                            candidatePool = candidatePool,
                            stats = stats,
                            total = tracks.size,
                            onCoolingDown = onCoolingDown,
                        )
                    }
                }
            }
            val hasPending = pending.isNotEmpty()
            if (!resolvedAny && !hasPending) throw ImportException(ImportErrorKey.NoLibraryMatches)
            val pauseReason = resolvePauseReason(hasPending, pausedForRateLimit)
            Result.success(
                ProgressiveImportResult(
                    result = ImportResult(playlist, importedSongCount),
                    resolvedSongCount = resolvedSongCount,
                    unresolvedTracks = unresolved,
                    reviewTracks = reviewTracks,
                    pendingTracks = pending,
                    pausedForRateLimit = hasPending && pausedForRateLimit,
                    pauseReason = pauseReason,
                    resumeAfterEpochMs = if (hasPending) rateLimitController.currentCooldownUntilMs else 0L,
                    resolutionStats = stats.snapshot(),
                    committedSongCounts = committedSongCounts.toMap(),
                ),
            )
        } catch (error: CancellationException) {
            val partial = resumablePlaylist
            if (partial != null) throw CancelledImportException(partial, importedSongCount, error)
            throw error
        } catch (error: Exception) {
            val partial = resumablePlaylist
            Result.failure(
                if (partial != null && error !is IncompleteImportException) {
                    IncompleteImportException(
                        playlist = partial,
                        importedSongCount = importedSongCount,
                        failedSongCount = (tracks.size - importedSongCount).coerceAtLeast(1),
                        cause = error,
                    )
                } else {
                    error
                },
            )
        } finally {
            val local = resumablePlaylist
            withContext(NonCancellable) {
                logResolutionStats(stats)
                sessionHolder.close()
                if (local?.isLocal == true && importedSongCount > 0) {
                    PlaylistChanges.notifyChanged(local.id)
                    MetrofyRecommendationEngine.default.invalidate()
                }
            }
        }
    }

    private suspend fun importFavoritesProgressively(
        name: String,
        tracks: List<CsvTrack>,
        provider: ImportSourceType?,
        onResolving: (resolved: Int, total: Int, currentTrack: CsvTrack?) -> Unit,
        onSaving: (imported: Int, total: Int, currentSong: SongItem?) -> Unit,
        onCoolingDown: (resumeAtEpochMs: Long, resolved: Int, total: Int) -> Unit,
        onPlaylistReady: ((playlistId: String, importedSoFar: Int) -> Unit)?,
    ): Result<ProgressiveImportResult> {
        val now = Clock.System.now().toLocalDateTime(TimeZone.UTC)
        val playlist = PlaylistEntity(id = "favorites", name = name.ifBlank { getString(Res.string.favorites) }, isLocal = true)
        val account = SongLikeState.activateCurrentAccount()
        val appendLikes = SongLikeState.captureLikeImporter()
        val seenSongIds = mutableSetOf<String>()
        val pendingLikes = mutableListOf<SongItem>()
        var importedSongCount = 0
        var persistedSongCount = 0
        var resolvedSongCount = 0
        val committedSongCounts = mutableMapOf<String, Int>()
        val unresolved = mutableListOf<CsvTrack>()
        val pending = mutableListOf<CsvTrack>()
        val reviewTracks = mutableListOf<TrackReviewEntry>()
        var processedCount = 0
        var pausedForRateLimit = false
        val cacheProvider = provider ?: ImportSourceType.FILE_OR_TEXT
        val cachedMatches = loadCachedImportMatches(PlaylistEntity.LIKED_PLAYLIST_ID, cacheProvider)
        val mutableCache = cachedMatches.songs.toMutableMap()
        rateLimitController.beginImportSession(countUncachedTracks(tracks, mutableCache))
        val manualOverrideSongIds = cachedMatches.manualOverrideSongIds
        val localLibraryIndex = loadLocalLibraryIndex(includeLocalFiles = true)
        val sessionHolder = LazyImportSearchSession { repository.createImportSearchSession() }
        val albumCache = AlbumLookupCache()
        val cacheMutex = Mutex()
        val candidatePool = SearchCandidatePool()
        val stats = ResolutionStatsCollector()
        val albumExpansionTracker =
            AlbumExpansionTracker(
                tracks = tracks,
                albumCache = albumCache,
                candidatePool = candidatePool,
                cacheMutex = cacheMutex,
                cached = mutableCache,
                sessionHolder = sessionHolder,
                stats = stats,
            )

        return try {
            val prefetchBeforeFirstChunk = tracks.size <= FIRST_LOCAL_IMPORT_CHUNK_SIZE
            if (prefetchBeforeFirstChunk) {
                prefetchAlbumsForTracks(
                    tracks = tracks,
                    cached = mutableCache,
                    manualOverrideSongIds = manualOverrideSongIds,
                    localLibraryIndex = localLibraryIndex,
                    allowLocalSongs = true,
                    sessionHolder = sessionHolder,
                    albumCache = albumCache,
                    candidatePool = candidatePool,
                    stats = stats,
                    total = tracks.size,
                    onCoolingDown = onCoolingDown,
                )
            }
            var albumsPrefetched = prefetchBeforeFirstChunk
            SongLikeState.withImportVoteSync {
                val chunks = progressiveImportChunks(tracks)
                for ((chunkIndex, chunk) in chunks.withIndex()) {
                    if (SongLikeState.activateCurrentAccount() != account) throw CancellationException("YouTube account changed")
                    val resolvedChunk =
                        resolveTrackChunk(
                            chunk = chunk,
                            cached = mutableCache,
                            cacheMutex = cacheMutex,
                            manualOverrideSongIds = manualOverrideSongIds,
                            localLibraryIndex = localLibraryIndex,
                            sessionHolder = sessionHolder,
                            albumCache = albumCache,
                            candidatePool = candidatePool,
                            albumExpansionTracker = albumExpansionTracker,
                            stats = stats,
                            completedBefore = processedCount,
                            total = tracks.size,
                            onResolving = onResolving,
                            onCoolingDown = onCoolingDown,
                        )
                    processedCount += chunk.size
                    if (resolvedChunk.any { it.searchFailed && it.rateLimited }) pausedForRateLimit = true
                    val firstFailedIndex = resolvedChunk.indexOfFirst { it.song == null && it.searchFailed }
                    if (firstFailedIndex >= 0) {
                        for (index in firstFailedIndex + 1 until resolvedChunk.size) {
                            val result = resolvedChunk[index]
                            val lateSong = result.song
                            if (
                                !result.searchFailed &&
                                result.confidence == SongMatchEngine.Confidence.SURE &&
                                lateSong != null
                            ) {
                                val lateKey = result.track.matchKey()
                                mutableCache[lateKey] = lateSong
                                putSessionCachedMatch(lateKey, lateSong)
                            }
                        }
                    }
                    val prefix = if (firstFailedIndex >= 0) resolvedChunk.subList(0, firstFailedIndex) else resolvedChunk
                    val pendingChunk =
                        if (firstFailedIndex >= 0) chunk.subList(firstFailedIndex, chunk.size) else emptyList()
                    val newSongs = mutableListOf<SongItem>()
                    val resolvedMatches = mutableListOf<Pair<CsvTrack, SongItem>>()
                    prefix.forEach { result ->
                        val track = result.track
                        val song = result.song
                        if (song == null) {
                            unresolved += track
                        } else {
                            resolvedSongCount++
                            mutableCache[track.matchKey()] = song
                            resolvedMatches += track to song
                            if (seenSongIds.add(song.id)) newSongs += song
                        }
                    }
                    pending += pendingChunk
                    reviewTracks += prefix.mapNotNull { it.toReviewEntry(playlist.id, provider) }
                    if (newSongs.isNotEmpty() || resolvedMatches.isNotEmpty()) {
                        val newLikeIds = newSongs.filterNot { SongLikeState.isLiked(it.id) }.mapTo(hashSetOf(), SongItem::id)
                        database.useWriterConnection { connection ->
                            connection.immediateTransaction {
                                val dao = database.dao()
                                if (newSongs.isNotEmpty()) {
                                    val existingById = dao.songEntitiesByIds(newSongs.map(SongItem::id)).associateBy(SongEntity::id)
                                    val chunkExistingArtistIds = mutableSetOf<String>()
                                    newSongs.forEach { song ->
                                        persistSongToFavorites(
                                            song = song,
                                            now = now,
                                            isNewLike = song.id in newLikeIds,
                                            existingArtistIds = chunkExistingArtistIds,
                                            preloadedExisting = existingById[song.id],
                                            usePreloaded = true,
                                        )
                                    }
                                }
                                if (resolvedMatches.isNotEmpty()) {
                                    val cachePlaylistId = PlaylistEntity.LIKED_PLAYLIST_ID
                                    if (dao.findPlaylistEntity(cachePlaylistId) == null) {
                                        dao.insert(
                                            PlaylistEntity(
                                                id = cachePlaylistId,
                                                name = playlist.name,
                                                bookmarkedAt = null,
                                                isEditable = false,
                                                isLocal = false,
                                            ),
                                        )
                                    }
                                    val cacheRows =
                                        resolvedMatches
                                            .map { (track, song) ->
                                                ImportTrackMatch(cachePlaylistId, cacheProvider.name, track.matchKey(), song.id)
                                            }.distinctBy(ImportTrackMatch::trackKey)
                                    if (cacheRows.isNotEmpty()) {
                                        database.importTrackMatchDao().upsert(cacheRows)
                                    }
                                }
                            }
                        }
                        if (newSongs.isNotEmpty()) {
                            persistedSongCount += newSongs.size
                            newSongs.forEach { song ->
                                committedSongCounts[song.id] = (committedSongCounts[song.id] ?: 0) + 1
                            }
                            val newlyLiked = newSongs.filter { it.id in newLikeIds }
                            if (newlyLiked.isNotEmpty()) {
                                importedSongCount += newlyLiked.size
                                pendingLikes += newlyLiked
                                if (pendingLikes.size >= FAVORITE_LIKE_FLUSH_SIZE) {
                                    val batch = pendingLikes.toList()
                                    pendingLikes.clear()
                                    appendLikes(batch)
                                }
                            }
                        }
                    }
                    if (newSongs.isNotEmpty()) {
                        PlaylistChanges.notifyChanged(PlaylistEntity.LIKED_PLAYLIST_ID)
                        if (importedSongCount > 0) {
                            onPlaylistReady?.invoke(PlaylistEntity.LIKED_PLAYLIST_ID, importedSongCount)
                        }
                    }
                    onSaving(importedSongCount, tracks.size, newSongs.lastOrNull())
                    if (pendingChunk.isNotEmpty()) {
                        for (remainingIndex in chunkIndex + 1 until chunks.size) {
                            pending += chunks[remainingIndex]
                        }
                        break
                    }
                    if (chunkIndex == 0 && !albumsPrefetched) {
                        albumsPrefetched = true
                        if (!rateLimitController.isUnderThrottlePressure() && tracks.size > FIRST_LOCAL_IMPORT_CHUNK_SIZE) {
                            prefetchAlbumsForTracks(
                                tracks = tracks.drop(FIRST_LOCAL_IMPORT_CHUNK_SIZE),
                                cached = mutableCache,
                                manualOverrideSongIds = manualOverrideSongIds,
                                localLibraryIndex = localLibraryIndex,
                                allowLocalSongs = true,
                                sessionHolder = sessionHolder,
                                albumCache = albumCache,
                                candidatePool = candidatePool,
                                stats = stats,
                                total = tracks.size,
                                onCoolingDown = onCoolingDown,
                            )
                        }
                    }
                }
                val hasPending = pending.isNotEmpty()
                if (resolvedSongCount == 0 && !hasPending) throw ImportException(ImportErrorKey.NoLibraryMatches)
                if (pendingLikes.isNotEmpty()) {
                    val batch = pendingLikes.toList()
                    pendingLikes.clear()
                    appendLikes(batch)
                }
                val pauseReason = resolvePauseReason(hasPending, pausedForRateLimit)
                Result.success(
                    ProgressiveImportResult(
                        result = ImportResult(playlist, importedSongCount),
                        resolvedSongCount = resolvedSongCount,
                        unresolvedTracks = unresolved,
                        reviewTracks = reviewTracks,
                        pendingTracks = pending,
                        pausedForRateLimit = hasPending && pausedForRateLimit,
                        pauseReason = pauseReason,
                        resumeAfterEpochMs = if (hasPending) rateLimitController.currentCooldownUntilMs else 0L,
                        resolutionStats = stats.snapshot(),
                        committedSongCounts = committedSongCounts.toMap(),
                    ),
                )
            }
        } catch (error: CancellationException) {
            withContext(NonCancellable) {
                if (pendingLikes.isNotEmpty()) {
                    val batch = pendingLikes.toList()
                    pendingLikes.clear()
                    appendLikes(batch)
                }
            }
            if (persistedSongCount > 0) throw CancelledImportException(playlist, persistedSongCount, error)
            throw error
        } catch (error: Exception) {
            withContext(NonCancellable) {
                if (pendingLikes.isNotEmpty()) {
                    val batch = pendingLikes.toList()
                    pendingLikes.clear()
                    appendLikes(batch)
                }
            }
            Result.failure(
                if (persistedSongCount > 0 && error !is IncompleteImportException) {
                    IncompleteImportException(
                        playlist = playlist,
                        importedSongCount = persistedSongCount,
                        failedSongCount = (tracks.size - persistedSongCount).coerceAtLeast(1),
                        cause = error,
                    )
                } else {
                    error
                },
            )
        } finally {
            withContext(NonCancellable) {
                logResolutionStats(stats)
                sessionHolder.close()
                if (persistedSongCount > 0) {
                    PlaylistChanges.notifyChanged(PlaylistEntity.LIKED_PLAYLIST_ID)
                    MetrofyRecommendationEngine.default.invalidate()
                }
            }
        }
    }

    private inner class AlbumExpansionTracker(
        tracks: List<CsvTrack>,
        private val albumCache: AlbumLookupCache,
        private val candidatePool: SearchCandidatePool,
        private val cacheMutex: Mutex,
        private val cached: MutableMap<String, SongItem>,
        private val sessionHolder: LazyImportSearchSession,
        private val stats: ResolutionStatsCollector? = null,
    ) {
        private val mutex = Mutex()
        private val clusterTracks = HashMap<String, LinkedHashMap<String, CsvTrack>>()
        private val resolvedKeys = HashSet<String>()
        private val expandedAlbumIds = HashSet<String>()

        init {
            tracks.forEach { track ->
                val clusterKey = albumClusterKey(track) ?: return@forEach
                clusterTracks.getOrPut(clusterKey) { LinkedHashMap() }[track.matchKey()] = track
            }
        }

        suspend fun markResolved(track: CsvTrack) {
            mutex.withLock { resolvedKeys.add(track.matchKey()) }
        }

        suspend fun hasUnresolvedSiblings(track: CsvTrack): Boolean {
            val clusterKey = albumClusterKey(track) ?: return false
            return mutex.withLock {
                val cluster = clusterTracks[clusterKey] ?: return@withLock false
                val unresolvedCount =
                    cluster.values.count { sibling ->
                        val key = sibling.matchKey()
                        key !in resolvedKeys &&
                            sibling.videoId.isNullOrBlank() &&
                            !sibling.isResolvedLocalReference
                    }
                unresolvedCount >= 2
            }
        }

        suspend fun maybeExpandForStep1(
            track: CsvTrack,
            song: SongItem,
            onCooldown: (resumeAtEpochMs: Long) -> Unit,
        ) {
            val albumId = song.album?.id?.takeIf(String::isNotBlank) ?: return
            val clusterKey = albumClusterKey(track) ?: return
            if (rateLimitController.isUnderThrottlePressure()) return
            val albumAlreadyLoaded = albumCache.hasLoadedAlbumTracks(albumId)
            val siblings =
                mutex.withLock {
                    val cluster = clusterTracks[clusterKey] ?: return@withLock emptyList<CsvTrack>()
                    val remaining =
                        cluster.values.filter { sibling ->
                            val key = sibling.matchKey()
                            key !in resolvedKeys &&
                                sibling.videoId.isNullOrBlank() &&
                                !sibling.isResolvedLocalReference
                        }
                    val otherTracks = remaining.filter { it.matchKey() != track.matchKey() }
                    val shouldExpand =
                        otherTracks.isNotEmpty() &&
                            (otherTracks.size >= 2 || albumAlreadyLoaded) &&
                            expandedAlbumIds.add(albumId)
                    if (shouldExpand) otherTracks else emptyList()
                }
            if (siblings.isEmpty()) return
            val outcome =
                try {
                    albumCache.loadAlbumTracks(albumId, sessionHolder, onCooldown, stats)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Throwable) {
                    return
                }
            val albumTracks = (outcome as? SearchCallOutcome.Success)?.value ?: return
            if (albumTracks.isEmpty()) return
            candidatePool.indexAlbumTracks(albumTracks)
            val albumCandidates =
                albumTracks.mapIndexed { index, albumSong ->
                    SongMatchEngine.Candidate(
                        albumSong,
                        trackNumber = albumSong.trackNumber ?: (index + 1),
                        isFromAlbum = true,
                    )
                }
            siblings.forEach { sibling ->
                val match = SongMatchEngine.evaluate(sibling.toMatchSource(), albumCandidates)
                if (match != null && match.confidence == SongMatchEngine.Confidence.SURE) {
                    val key = sibling.matchKey()
                    val matchedSong = match.candidate.song
                    cacheMutex.withLock { cached[key] = matchedSong }
                    putSessionCachedMatch(key, matchedSong)
                }
            }
        }
    }

    private inner class AlbumLookupCache {
        private val mutex = Mutex()
        private val albumSearches = HashMap<String, CompletableDeferred<SearchCallOutcome<List<AlbumItem>>>>()
        private val albumTracks = HashMap<String, CompletableDeferred<SearchCallOutcome<List<SongItem>>>>()

        suspend fun hasCachedSearch(query: String): Boolean =
            mutex.withLock { albumSearches.containsKey(TrackMatchScorer.normalizeFold(query)) }

        suspend fun hasLoadedAlbumTracks(albumId: String): Boolean = mutex.withLock { albumTracks[albumId]?.isCompleted == true }

        suspend fun searchAlbums(
            query: String,
            sessionHolder: LazyImportSearchSession,
            onCooldown: (resumeAtEpochMs: Long) -> Unit,
            stats: ResolutionStatsCollector? = null,
        ): SearchCallOutcome<List<AlbumItem>> =
            lookup(albumSearches, TrackMatchScorer.normalizeFold(query)) {
                when (
                    val outcome =
                        executeImportSearch(
                            sessionHolder = sessionHolder,
                            onCooldown = onCooldown,
                            description = "album search '$query'",
                            stats = stats,
                        ) { session ->
                            repository.searchFilteredForImport(query, SearchFilter.ALBUM, session)
                        }
                ) {
                    is SearchCallOutcome.Success -> SearchCallOutcome.Success(outcome.value.filterIsInstance<AlbumItem>())
                    is SearchCallOutcome.Failed -> outcome
                }
            }

        suspend fun loadAlbumTracks(
            albumId: String,
            sessionHolder: LazyImportSearchSession,
            onCooldown: (resumeAtEpochMs: Long) -> Unit,
            stats: ResolutionStatsCollector? = null,
        ): SearchCallOutcome<List<SongItem>> =
            lookup(albumTracks, albumId) {
                executeImportSearch(
                    sessionHolder = sessionHolder,
                    onCooldown = onCooldown,
                    description = "album tracks '$albumId'",
                    stats = stats,
                ) { session ->
                    repository.getAlbumTracksForImport(albumId, session)
                }
            }

        private suspend fun <T> lookup(
            cache: HashMap<String, CompletableDeferred<SearchCallOutcome<T>>>,
            key: String,
            load: suspend () -> SearchCallOutcome<T>,
        ): SearchCallOutcome<T> {
            val (deferred, owner) =
                mutex.withLock {
                    val existing = cache[key]
                    if (existing != null) {
                        existing to false
                    } else {
                        CompletableDeferred<SearchCallOutcome<T>>().also { cache[key] = it } to true
                    }
                }
            if (!owner) return deferred.await()
            return try {
                val result = load()
                if (result is SearchCallOutcome.Failed) {
                    withContext(NonCancellable) {
                        mutex.withLock {
                            if (cache[key] === deferred) cache.remove(key)
                        }
                        deferred.complete(result)
                    }
                } else {
                    deferred.complete(result)
                }
                result
            } catch (error: Throwable) {
                withContext(NonCancellable) {
                    mutex.withLock {
                        if (cache[key] === deferred) cache.remove(key)
                    }
                    deferred.completeExceptionally(error)
                }
                throw error
            }
        }
    }

    private suspend fun prefetchAlbumsForTracks(
        tracks: List<CsvTrack>,
        cached: MutableMap<String, SongItem>,
        manualOverrideSongIds: Map<String, String> = emptyMap(),
        localLibraryIndex: Map<String, List<SongItem>>,
        allowLocalSongs: Boolean,
        sessionHolder: LazyImportSearchSession,
        albumCache: AlbumLookupCache,
        candidatePool: SearchCandidatePool? = null,
        stats: ResolutionStatsCollector? = null,
        total: Int,
        onCoolingDown: (resumeAtEpochMs: Long, resolved: Int, total: Int) -> Unit,
    ) {
        if (tracks.size < MIN_ALBUM_CLUSTER_SIZE || rateLimitController.isUnderThrottlePressure()) return
        val unresolvedByCluster = LinkedHashMap<String, MutableList<CsvTrack>>()
        for (track in tracks) {
            if (track.isResolvedLocalReference || !track.videoId.isNullOrBlank()) continue
            val trackKey = track.matchKey()
            val fastMatch =
                resolveFromFastPaths(
                    track = track,
                    trackKey = trackKey,
                    cached = cached,
                    localLibraryIndex = localLibraryIndex,
                    allowLocalSongs = allowLocalSongs,
                    manualOverrideSongIds = manualOverrideSongIds,
                    sessionHolder = sessionHolder,
                    candidatePool = candidatePool,
                    onCooldown = { resumeAtMs -> onCoolingDown(resumeAtMs, 0, total) },
                )
            if (fastMatch != null) continue
            val clusterKey = albumClusterKey(track) ?: continue
            unresolvedByCluster.getOrPut(clusterKey) { mutableListOf() }.add(track)
        }
        val eligibleClusters =
            unresolvedByCluster.values
                .map { clusterTracks -> clusterTracks.distinctBy(CsvTrack::matchKey) }
                .filter { it.size >= MIN_ALBUM_CLUSTER_SIZE }
                .sortedByDescending { it.size }
                .take(MAX_PREFETCH_ALBUMS)
        if (eligibleClusters.isEmpty()) return

        val cacheMutex = Mutex()
        val indexMutex = Mutex()
        var nextClusterIndex = 0
        var prefetchAborted = false
        coroutineScope {
            val workerCount =
                if (rateLimitController.isLargeImportMode || rateLimitController.isUnderThrottlePressure()) {
                    1
                } else {
                    minOf(MAX_RESOLVE_CONCURRENCY, eligibleClusters.size)
                }
            List(workerCount) {
                async {
                    while (true) {
                        ensureActive()
                        val idx =
                            indexMutex.withLock {
                                if (prefetchAborted) {
                                    eligibleClusters.size
                                } else {
                                    nextClusterIndex++
                                }
                            }
                        if (idx >= eligibleClusters.size) break
                        val clusterTracks = eligibleClusters[idx]
                        val sample = clusterTracks.first()
                        val cleanAlbum = TrackMatchScorer.cleanSearchTitle(sample.album).ifBlank { sample.album.trim() }
                        val cleanAlbumArtist =
                            sample.albumArtist
                                .trim()
                                .ifBlank { TrackMatchScorer.primaryArtist(sample.artist).trim() }
                        val albumQuery = listOf(cleanAlbum, cleanAlbumArtist).filter(String::isNotBlank).joinToString(" ")
                        if (albumQuery.isBlank()) continue
                        val onCooldown = { resumeAtMs: Long -> onCoolingDown(resumeAtMs, 0, total) }
                        val albumOutcome = albumCache.searchAlbums(albumQuery, sessionHolder, onCooldown, stats)
                        val albumCandidates =
                            when (albumOutcome) {
                                is SearchCallOutcome.Success -> {
                                    albumOutcome.value
                                }

                                is SearchCallOutcome.Failed -> {
                                    indexMutex.withLock { prefetchAborted = true }
                                    continue
                                }
                            }
                        val bestAlbum =
                            rankAlbumCandidates(cleanAlbum, cleanAlbumArtist, albumCandidates).firstOrNull() ?: continue
                        if (indexMutex.withLock { prefetchAborted }) continue
                        val albumTracksOutcome = albumCache.loadAlbumTracks(bestAlbum.id, sessionHolder, onCooldown, stats)
                        val albumTracks =
                            when (albumTracksOutcome) {
                                is SearchCallOutcome.Success -> {
                                    albumTracksOutcome.value
                                }

                                is SearchCallOutcome.Failed -> {
                                    indexMutex.withLock { prefetchAborted = true }
                                    continue
                                }
                            }
                        if (albumTracks.isEmpty()) continue
                        candidatePool?.indexAlbumTracks(albumTracks)
                        val albumCandidatesPool =
                            albumTracks.mapIndexed { index, song ->
                                SongMatchEngine.Candidate(
                                    song,
                                    trackNumber = song.trackNumber ?: (index + 1),
                                    isFromAlbum = true,
                                )
                            }
                        clusterTracks.forEach { track ->
                            val match = SongMatchEngine.evaluate(track.toMatchSource(), albumCandidatesPool)
                            if (match != null && match.confidence == SongMatchEngine.Confidence.SURE) {
                                val trackKey = track.matchKey()
                                val song = match.candidate.song
                                cacheMutex.withLock { cached[trackKey] = song }
                                putSessionCachedMatch(trackKey, song)
                                stats?.markPrefetched(trackKey)
                            }
                        }
                    }
                }
            }.awaitAll()
        }
    }

    private fun albumClusterKey(track: CsvTrack): String? {
        val rawAlbum = track.album.trim()
        if (rawAlbum.isEmpty()) return null
        val cleanedAlbum = TrackMatchScorer.cleanSearchTitle(rawAlbum).ifBlank { rawAlbum }
        val foldedAlbum = TrackMatchScorer.normalizeFold(cleanedAlbum)
        if (isGenericAlbumName(foldedAlbum)) return null
        val explicitUri = track.albumUri?.trim()?.takeIf(String::isNotEmpty)
        if (explicitUri != null) return explicitUri
        val rawArtist = track.albumArtist.trim().ifBlank { TrackMatchScorer.primaryArtist(track.artist).trim() }
        val foldedArtist = TrackMatchScorer.normalizeFold(rawArtist)
        if (foldedArtist.isEmpty()) return null
        return "$foldedAlbum|$foldedArtist"
    }

    private fun isGenericAlbumName(foldedAlbum: String): Boolean {
        val compact = foldedAlbum.filter(Char::isLetterOrDigit)
        return compact.isEmpty() || compact in GENERIC_ALBUM_NAMES
    }

    private fun rankAlbumCandidates(
        targetAlbum: String,
        targetArtist: String,
        candidates: List<AlbumItem>,
    ): List<AlbumItem> {
        if (candidates.isEmpty()) return emptyList()
        val targetAlbumCompact = TrackMatchScorer.normalizeFold(targetAlbum).filter(Char::isLetterOrDigit)
        if (targetAlbumCompact.isEmpty()) return emptyList()
        val targetArtistCompact = TrackMatchScorer.normalizeFold(targetArtist).filter(Char::isLetterOrDigit)
        val isVariousArtists = targetArtistCompact.isEmpty() || targetArtistCompact == "variousartists"

        fun artistMatches(album: AlbumItem): Boolean {
            if (isVariousArtists || album.artists.isEmpty()) return true
            val combined =
                TrackMatchScorer
                    .normalizeFold(album.artists.joinToString(" ") { it.name })
                    .filter(Char::isLetterOrDigit)
            return album.artists.any { artist ->
                val norm = TrackMatchScorer.normalizeFold(artist.name).filter(Char::isLetterOrDigit)
                norm.isNotEmpty() &&
                    (norm == targetArtistCompact || norm.contains(targetArtistCompact) || targetArtistCompact.contains(norm))
            } ||
                (combined.isNotEmpty() && (combined.contains(targetArtistCompact) || targetArtistCompact.contains(combined)))
        }

        fun titleScore(album: AlbumItem): Int {
            val cleanCandidate = TrackMatchScorer.cleanSearchTitle(album.title).ifBlank { album.title }
            val candidateCompact = TrackMatchScorer.normalizeFold(cleanCandidate).filter(Char::isLetterOrDigit)
            if (candidateCompact.isEmpty()) return 0
            return when {
                candidateCompact == targetAlbumCompact -> 3
                candidateCompact.contains(targetAlbumCompact) || targetAlbumCompact.contains(candidateCompact) -> 2
                else -> 0
            }
        }

        return candidates
            .mapNotNull { album ->
                val tScore = titleScore(album)
                if (tScore == 0) return@mapNotNull null
                val aMatch = artistMatches(album)
                if (!aMatch && tScore < 3) return@mapNotNull null
                album to (tScore * 10 + if (aMatch) 5 else 0)
            }.sortedByDescending { it.second }
            .map { it.first }
    }

    private suspend fun resolveTrackChunk(
        chunk: List<CsvTrack>,
        cached: Map<String, SongItem>,
        cacheMutex: Mutex,
        manualOverrideSongIds: Map<String, String> = emptyMap(),
        localLibraryIndex: Map<String, List<SongItem>>,
        sessionHolder: LazyImportSearchSession,
        albumCache: AlbumLookupCache,
        candidatePool: SearchCandidatePool,
        albumExpansionTracker: AlbumExpansionTracker,
        stats: ResolutionStatsCollector,
        completedBefore: Int,
        total: Int,
        onResolving: (resolved: Int, total: Int, currentTrack: CsvTrack?) -> Unit,
        onCoolingDown: (resumeAtEpochMs: Long, resolved: Int, total: Int) -> Unit,
    ): List<ResolvedTrackResult> =
        coroutineScope {
            val progressMutex = Mutex()
            val inFlightMutex = Mutex()
            val inFlight = HashMap<String, CompletableDeferred<ResolvedTrackResult>>()
            var completed = 0
            var nextIndex = 0
            var chunkAbortedByFailure = false
            var chunkAbortRateLimited = false
            val results = arrayOfNulls<ResolvedTrackResult>(chunk.size)
            val workerCount =
                if (rateLimitController.isLargeImportMode || rateLimitController.isUnderThrottlePressure()) {
                    1
                } else {
                    minOf(MAX_RESOLVE_CONCURRENCY, chunk.size)
                }
            List(workerCount) {
                async {
                    while (true) {
                        ensureActive()
                        val index = progressMutex.withLock { nextIndex++ }
                        if (index >= chunk.size) break
                        val track = chunk[index]
                        val (aborted, abortRateLimited) =
                            progressMutex.withLock {
                                chunkAbortedByFailure to chunkAbortRateLimited
                            }
                        val resolved =
                            if (aborted) {
                                ResolvedTrackResult(
                                    track = track,
                                    song = null,
                                    confidence = null,
                                    searchFailed = true,
                                    rateLimited = abortRateLimited,
                                )
                            } else {
                                val trackKey = track.matchKey()
                                val cachedSong = cacheMutex.withLock { cached[trackKey] }
                                val fastMatch =
                                    resolveFromFastPaths(
                                        track = track,
                                        trackKey = trackKey,
                                        cached = cachedSong?.let { mapOf(trackKey to it) } ?: emptyMap(),
                                        localLibraryIndex = localLibraryIndex,
                                        allowLocalSongs = true,
                                        manualOverrideSongIds = manualOverrideSongIds,
                                        sessionHolder = sessionHolder,
                                        candidatePool = candidatePool,
                                        stats = stats,
                                        onCooldown = { resumeAtMs ->
                                            onCoolingDown(resumeAtMs, completedBefore + completed, total)
                                        },
                                    )
                                fastMatch
                                    ?: resolveWithInFlightDeduplication(
                                        track = track,
                                        trackKey = trackKey,
                                        sessionHolder = sessionHolder,
                                        albumCache = albumCache,
                                        inFlightMutex = inFlightMutex,
                                        inFlight = inFlight,
                                        candidatePool = candidatePool,
                                        albumExpansionTracker = albumExpansionTracker,
                                        stats = stats,
                                        onCooldown = { resumeAtMs -> onCoolingDown(resumeAtMs, completedBefore + completed, total) },
                                    )
                            }
                        if (!resolved.searchFailed && resolved.song != null) {
                            albumExpansionTracker.markResolved(track)
                        }
                        results[index] = resolved
                        progressMutex.withLock {
                            if (resolved.searchFailed) {
                                if (!chunkAbortedByFailure) {
                                    chunkAbortedByFailure = true
                                    chunkAbortRateLimited = resolved.rateLimited
                                } else {
                                    chunkAbortRateLimited = chunkAbortRateLimited || resolved.rateLimited
                                }
                            }
                            completed++
                            onResolving(completedBefore + completed, total, track)
                        }
                    }
                }
            }.awaitAll()
            results.map { it ?: error("Missing resolved track") }
        }

    private suspend fun resolveFromFastPaths(
        track: CsvTrack,
        trackKey: String,
        cached: Map<String, SongItem>,
        localLibraryIndex: Map<String, List<SongItem>>,
        allowLocalSongs: Boolean,
        manualOverrideSongIds: Map<String, String> = emptyMap(),
        sessionHolder: LazyImportSearchSession? = null,
        candidatePool: SearchCandidatePool? = null,
        stats: ResolutionStatsCollector? = null,
        onCooldown: (resumeAtEpochMs: Long) -> Unit = {},
    ): ResolvedTrackResult? {
        manualOverrideSongIds[trackKey]?.let { overrideSongId ->
            val cachedOverride = getSessionCachedMatch(trackKey)?.takeIf { it.id == overrideSongId }
            val overrideSong =
                cachedOverride
                    ?: sessionHolder?.let { holder ->
                        when (
                            val outcome =
                                executeImportSearch(
                                    sessionHolder = holder,
                                    onCooldown = onCooldown,
                                    description = "manual match metadata '$overrideSongId'",
                                    stats = stats,
                                ) { session ->
                                    repository.getSongMetadata(overrideSongId)
                                }
                        ) {
                            is SearchCallOutcome.Success -> {
                                outcome.value
                            }

                            is SearchCallOutcome.Failed -> {
                                if (outcome.isRateLimited) {
                                    return ResolvedTrackResult(
                                        track = track,
                                        song = null,
                                        confidence = null,
                                        searchFailed = true,
                                        rateLimited = true,
                                    )
                                }
                                null
                            }
                        }
                    }
            if (overrideSong != null && (allowLocalSongs || !overrideSong.isLocal)) {
                putSessionCachedMatch(trackKey, overrideSong)
                stats?.recordCacheHit(trackKey)
                return ResolvedTrackResult(track, overrideSong, SongMatchEngine.Confidence.SURE)
            }
        }

        cached[trackKey]?.takeIf { allowLocalSongs || !it.isLocal }?.let {
            stats?.recordCacheHit(trackKey)
            return ResolvedTrackResult(track, it, SongMatchEngine.Confidence.SURE)
        }

        if (track.isResolvedLocalReference) {
            val song = localReferenceSong(track) ?: return null
            stats?.recordLocalLibrary()
            return ResolvedTrackResult(track, song, SongMatchEngine.Confidence.SURE)
        }

        getSessionCachedMatch(trackKey)?.takeIf { allowLocalSongs || !it.isLocal }?.let {
            stats?.recordCacheHit(trackKey)
            return ResolvedTrackResult(track, it, SongMatchEngine.Confidence.SURE)
        }

        val titleKeys =
            listOf(
                TrackMatchScorer.normalizeFold(TrackMatchScorer.cleanSearchTitle(track.title)),
                TrackMatchScorer.normalizeFold(track.title),
            ).filter(String::isNotEmpty).distinct()
        val localCandidates =
            titleKeys
                .flatMap { key -> localLibraryIndex[key].orEmpty() }
                .distinctBy(SongItem::id)
        if (localCandidates.isNotEmpty()) {
            val filteredCandidates = if (allowLocalSongs) localCandidates else localCandidates.filterNot(SongItem::isLocal)
            val localMatch =
                SongMatchEngine.evaluate(
                    track.toMatchSource(),
                    filteredCandidates.map { SongMatchEngine.Candidate(it) },
                )
            if (localMatch != null && localMatch.confidence == SongMatchEngine.Confidence.SURE) {
                val song = localMatch.candidate.song
                putSessionCachedMatch(trackKey, song)
                stats?.recordLocalLibrary()
                return ResolvedTrackResult(
                    track = track,
                    song = song,
                    confidence = SongMatchEngine.Confidence.SURE,
                    score = localMatch.score,
                )
            }
        }
        if (candidatePool != null) {
            val poolCandidates = candidatePool.candidatesFor(track)
            if (poolCandidates.isNotEmpty()) {
                val poolMatch = SongMatchEngine.evaluate(track.toMatchSource(), poolCandidates)
                if (poolMatch != null && poolMatch.confidence == SongMatchEngine.Confidence.SURE) {
                    val song = poolMatch.candidate.song
                    putSessionCachedMatch(trackKey, song)
                    stats?.recordCandidatePool()
                    return ResolvedTrackResult(
                        track = track,
                        song = song,
                        confidence = SongMatchEngine.Confidence.SURE,
                        score = poolMatch.score,
                    )
                }
            }
        }
        return null
    }

    private suspend fun resolveWithInFlightDeduplication(
        track: CsvTrack,
        trackKey: String,
        sessionHolder: LazyImportSearchSession,
        albumCache: AlbumLookupCache,
        inFlightMutex: Mutex,
        inFlight: MutableMap<String, CompletableDeferred<ResolvedTrackResult>>,
        candidatePool: SearchCandidatePool? = null,
        albumExpansionTracker: AlbumExpansionTracker? = null,
        stats: ResolutionStatsCollector? = null,
        onCooldown: (resumeAtEpochMs: Long) -> Unit,
    ): ResolvedTrackResult {
        var ownerDeferred: CompletableDeferred<ResolvedTrackResult>? = null
        val targetDeferred =
            inFlightMutex.withLock {
                inFlight[trackKey] ?: CompletableDeferred<ResolvedTrackResult>().also {
                    inFlight[trackKey] = it
                    ownerDeferred = it
                }
            }
        val owned = ownerDeferred
        return if (owned != null) {
            try {
                resolveTrack(
                    track = track,
                    sessionHolder = sessionHolder,
                    onCooldown = onCooldown,
                    albumCache = albumCache,
                    candidatePool = candidatePool,
                    albumExpansionTracker = albumExpansionTracker,
                    stats = stats,
                ).also { resolved ->
                    val resolvedSong = resolved.song
                    if (!resolved.searchFailed && resolved.confidence == SongMatchEngine.Confidence.SURE && resolvedSong != null) {
                        putSessionCachedMatch(trackKey, resolvedSong)
                    }
                    owned.complete(resolved)
                }
            } catch (error: Throwable) {
                withContext(NonCancellable) {
                    inFlightMutex.withLock {
                        if (inFlight[trackKey] === owned) inFlight.remove(trackKey)
                    }
                    owned.completeExceptionally(error)
                }
                throw error
            }
        } else {
            targetDeferred.await()
        }
    }

    private suspend fun loadLocalLibraryIndex(includeLocalFiles: Boolean = true): Map<String, List<SongItem>> {
        val songs = database.dao().allSongs().first()
        if (songs.isEmpty()) return emptyMap()
        val index = HashMap<String, MutableList<SongItem>>(songs.size)
        songs.forEach { song ->
            val item = song.toSongItem()
            if (includeLocalFiles || !item.isLocal) {
                val keys =
                    buildList {
                        add(TrackMatchScorer.normalizeFold(TrackMatchScorer.cleanSearchTitle(item.title)))
                        add(TrackMatchScorer.normalizeFold(item.title))
                        item.canonicalTitle?.takeIf(String::isNotBlank)?.let { canonical ->
                            add(TrackMatchScorer.normalizeFold(TrackMatchScorer.cleanSearchTitle(canonical)))
                            add(TrackMatchScorer.normalizeFold(canonical))
                        }
                    }.filter(String::isNotEmpty).distinct()
                keys.forEach { key ->
                    index.getOrPut(key) { mutableListOf() }.add(item)
                }
            }
        }
        return index
    }

    private data class CachedImportMatches(
        val songs: Map<String, SongItem>,
        val manualOverrideSongIds: Map<String, String> = emptyMap(),
    )

    private suspend fun loadCachedImportMatches(
        playlistId: String?,
        provider: ImportSourceType,
    ): CachedImportMatches {
        val matches = database.importTrackMatchDao().importTrackMatchesByProvider(provider.name)
        val resolved = LinkedHashMap<String, SongItem>(matches.size)
        if (matches.isNotEmpty()) {
            val songs = database.dao().getSongsByIds(matches.map(ImportTrackMatch::songId)).associateBy { it.id }
            matches.forEach { match ->
                if (playlistId == null || match.playlistId != playlistId) {
                    songs[match.songId]?.let { resolved[match.trackKey] = it.toSongItem() }
                }
            }
            if (playlistId != null) {
                matches.forEach { match ->
                    if (match.playlistId == playlistId) {
                        songs[match.songId]?.let { resolved[match.trackKey] = it.toSongItem() }
                    }
                }
            }
        }
        val pendingOverrides = LinkedHashMap<String, String>()
        val overrides = ImportManualMatchOverrides.overridesForProvider(provider.name)
        if (overrides.isNotEmpty()) {
            val overrideSongs =
                database
                    .dao()
                    .getSongsByIds(overrides.values.distinct())
                    .associateBy { it.id }
            overrides.forEach { (trackKey, songId) ->
                val overrideSong = overrideSongs[songId]
                if (overrideSong != null) {
                    resolved[trackKey] = overrideSong.toSongItem()
                } else {
                    resolved.remove(trackKey)
                    pendingOverrides[trackKey] = songId
                }
            }
        }
        putSessionCachedMatches(resolved)
        return CachedImportMatches(resolved, pendingOverrides)
    }

    /** Imports saved albums and followed artists from a Spotify/export source into the local library bookmarks. */
    suspend fun importLibraryBookmarks(
        albums: List<ImportedAlbum>,
        artists: List<ImportedArtist>,
    ): Int {
        if (albums.isEmpty() && artists.isEmpty()) return 0
        val now = Clock.System.now().toLocalDateTime(TimeZone.UTC)
        val sessionHolder = LazyImportSearchSession { repository.createImportSearchSession() }
        var imported = 0
        val tasks =
            albums.map { album -> LibraryBookmarkTask.Album(album) } +
                artists.map { artist -> LibraryBookmarkTask.Artist(artist) }
        return try {
            for (task in tasks) {
                when (task) {
                    is LibraryBookmarkTask.Album -> {
                        val album = findMatchingAlbum(task.album, sessionHolder) ?: continue
                        val existing = database.dao().albumEntitiesByIds(listOf(album.id)).firstOrNull()
                        val entity =
                            (
                                existing ?: AlbumEntity(
                                    id = album.id,
                                    playlistId = album.playlistId,
                                    title = album.title,
                                    year = album.year?.toIntOrNull(),
                                    thumbnailUrl = album.thumbnail,
                                    songCount = album.songCount ?: 0,
                                    duration = album.duration?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: 0,
                                    explicit = album.isExplicit,
                                )
                            ).copy(
                                playlistId = album.playlistId ?: existing?.playlistId,
                                title = album.title,
                                year = album.year?.toIntOrNull() ?: existing?.year,
                                thumbnailUrl = album.thumbnail ?: existing?.thumbnailUrl,
                                songCount = existing?.songCount?.takeIf { it > 0 } ?: album.songCount ?: 0,
                                duration =
                                    existing?.duration?.takeIf { it > 0 }
                                        ?: album.duration?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: 0,
                                explicit = album.isExplicit,
                                bookmarkedAt = existing?.bookmarkedAt ?: now,
                                inLibrary = existing?.inLibrary ?: now,
                                lastUpdateTime = now,
                            )
                        database.dao().upsert(entity)
                        if (album.artists.isNotEmpty()) {
                            database.dao().clearAlbumArtists(album.id)
                            album.artists.forEachIndexed { index, artist ->
                                val artistId = artist.id?.takeIf(String::isNotBlank) ?: "LA:${album.id}:$index"
                                val artistEntity =
                                    database.dao().getArtistById(artistId)?.let {
                                        it.copy(name = artist.name, thumbnailUrl = artist.thumbnail ?: it.thumbnailUrl)
                                    } ?: ArtistEntity(
                                        id = artistId,
                                        name = artist.name,
                                        thumbnailUrl = artist.thumbnail,
                                        isLocal = artist.id.isNullOrBlank(),
                                    )
                                database.dao().upsert(artistEntity)
                                database.dao().upsert(AlbumArtistMap(album.id, artistId, index))
                            }
                        }
                        imported++
                    }

                    is LibraryBookmarkTask.Artist -> {
                        val artist = findMatchingArtist(task.artist, sessionHolder) ?: continue
                        val existing = database.dao().getArtistById(artist.id)
                        database.dao().upsert(
                            (existing ?: ArtistEntity(id = artist.id, name = artist.title, thumbnailUrl = artist.thumbnail)).copy(
                                name = artist.title,
                                thumbnailUrl = artist.thumbnail ?: existing?.thumbnailUrl,
                                bookmarkedAt = existing?.bookmarkedAt ?: now,
                            ),
                        )
                        imported++
                    }
                }
            }
            imported
        } finally {
            withContext(NonCancellable) {
                sessionHolder.close()
            }
        }
    }

    private sealed interface LibraryBookmarkTask {
        data class Album(
            val album: ImportedAlbum,
        ) : LibraryBookmarkTask

        data class Artist(
            val artist: ImportedArtist,
        ) : LibraryBookmarkTask
    }

    private suspend fun findMatchingAlbum(
        album: ImportedAlbum,
        sessionHolder: LazyImportSearchSession,
    ): AlbumItem? {
        val query = listOf(album.title, album.artist).filter(String::isNotBlank).joinToString(" ")
        if (query.isBlank()) return null
        val outcome =
            executeImportSearch(
                sessionHolder = sessionHolder,
                onCooldown = {},
                description = "bookmark album '$query'",
            ) { session ->
                repository.searchFilteredForImport(query, SearchFilter.ALBUM, session)
            }
        val results =
            when (outcome) {
                is SearchCallOutcome.Success -> outcome.value.filterIsInstance<AlbumItem>()
                is SearchCallOutcome.Failed -> emptyList()
            }

        fun normalize(value: String) = TrackMatchScorer.normalizeFold(value).filter(Char::isLetterOrDigit)
        val targetTitle = normalize(album.title)
        val targetArtist = normalize(album.artist)
        return results.firstOrNull { candidate ->
            normalize(candidate.title) == targetTitle &&
                (
                    targetArtist.isEmpty() || candidate.artists.any { normalize(it.name) == targetArtist } ||
                        normalize(candidate.artists.joinToString(" ") { it.name }).contains(targetArtist)
                )
        } ?: results.firstOrNull { candidate -> normalize(candidate.title) == targetTitle }
    }

    private suspend fun findMatchingArtist(
        artist: ImportedArtist,
        sessionHolder: LazyImportSearchSession,
    ): ArtistItem? {
        if (artist.name.isBlank()) return null

        fun normalize(value: String) = TrackMatchScorer.normalizeFold(value).filter(Char::isLetterOrDigit)
        val target = normalize(artist.name)
        val outcome =
            executeImportSearch(
                sessionHolder = sessionHolder,
                onCooldown = {},
                description = "bookmark artist '${artist.name}'",
            ) { session ->
                repository.searchFilteredForImport(artist.name, SearchFilter.ARTIST, session)
            }
        val results =
            when (outcome) {
                is SearchCallOutcome.Success -> outcome.value.filterIsInstance<ArtistItem>()
                is SearchCallOutcome.Failed -> emptyList()
            }
        return results.firstOrNull { normalize(it.title) == target }
    }

    private suspend fun <T> executeImportSearch(
        sessionHolder: LazyImportSearchSession,
        onCooldown: (resumeAtEpochMs: Long) -> Unit,
        description: String,
        maxAttempts: Int? = null,
        stats: ResolutionStatsCollector? = null,
        block: suspend (ImportSearchSession) -> T,
    ): SearchCallOutcome<T> =
        try {
            SearchCallOutcome.Success(
                rateLimitController.execute(
                    onRotateSession = { sessionHolder.rotate() },
                    onCooldown = onCooldown,
                    priority = priority,
                    maxAttempts =
                        maxAttempts
                            ?: minOf(IMPORT_MAX_TRANSIENT_ATTEMPTS, rateLimitController.configuredMaxTransientAttempts),
                    failFastOnBlock = true,
                ) {
                    val tracker = ImportHttpAttemptTracker()
                    try {
                        withContext(ImportHttpAttemptContext(tracker)) {
                            block(sessionHolder.get())
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        throw enrichImportHttpError(error, tracker)
                    } finally {
                        stats?.recordHttpRequests(maxOf(1, tracker.httpRequestCount))
                    }
                },
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val isRateLimited = rateLimitController.isRateLimitOrBlockError(error)
            PlaybackEventLog.error(
                PlaybackEventKind.IMPORT,
                "PlaylistImport",
                "Import search failed during $description (rateLimited=$isRateLimited)",
                error,
            )
            SearchCallOutcome.Failed(error, isRateLimited)
        }

    private fun PlaylistEntity.withImportedMetadata(
        coverUrl: String?,
        description: String?,
        now: LocalDateTime,
    ): PlaylistEntity {
        if (coverUrl.isNullOrBlank() && description.isNullOrBlank()) return this
        return copy(
            thumbnailUrl = coverUrl?.takeIf(String::isNotBlank) ?: thumbnailUrl,
            customThumbnailUrl = coverUrl?.takeIf(String::isNotBlank) ?: customThumbnailUrl,
            description = description?.takeIf(String::isNotBlank) ?: this.description,
            lastUpdateTime = now,
        )
    }

    data class MatchCandidateOption(
        val song: SongItem,
        val matchPercent: Int,
        val confidence: SongMatchEngine.Confidence?,
    )

    data class MatchSearchResult(
        val candidates: List<MatchCandidateOption>,
        val failed: Boolean = false,
        val rateLimited: Boolean = false,
    )

    data class TrackReviewEntry(
        val track: CsvTrack,
        val confidence: SongMatchEngine.Confidence?,
        val song: SongItem? = null,
        val score: Int = 0,
        val playlistId: String? = null,
        val provider: ImportSourceType? = null,
        val pendingRetry: Boolean = false,
    )

    data class ResolvedTrackResult(
        val track: CsvTrack,
        val song: SongItem?,
        val confidence: SongMatchEngine.Confidence?,
        val suggestedSong: SongItem? = null,
        val score: Int = 0,
        val searchFailed: Boolean = false,
        val rateLimited: Boolean = false,
    )

    data class ResolvedImportBatch(
        val matches: List<Pair<CsvTrack, SongItem>>,
        val unresolvedTracks: List<CsvTrack>,
        val reviewTracks: List<TrackReviewEntry>,
        val pendingTracks: List<CsvTrack> = emptyList(),
        val pausedForRateLimit: Boolean = false,
        val pauseReason: PendingImportPauseReason? = null,
        val resumeAfterEpochMs: Long = 0L,
    )

    data class ImportResolutionStats(
        val fastPathCache: Int = 0,
        val fastPathLocalLibrary: Int = 0,
        val fastPathCandidatePool: Int = 0,
        val fastPathAlbumPrefetch: Int = 0,
        val step1Song: Int = 0,
        val step2Album: Int = 0,
        val step3Qualified: Int = 0,
        val step4Unfiltered: Int = 0,
        val step5Video: Int = 0,
        val httpRequestCount: Int = 0,
        val networkAttemptedTracks: Int = 0,
    ) {
        val averageRequestsPerNetworkTrack: Double
            get() = if (networkAttemptedTracks > 0) httpRequestCount.toDouble() / networkAttemptedTracks else 0.0
    }

    data class ProgressiveImportResult(
        val result: ImportResult,
        val resolvedSongCount: Int,
        val unresolvedTracks: List<CsvTrack>,
        val reviewTracks: List<TrackReviewEntry> = emptyList(),
        val pendingTracks: List<CsvTrack> = emptyList(),
        val pausedForRateLimit: Boolean = false,
        val pauseReason: PendingImportPauseReason? = null,
        val resumeAfterEpochMs: Long = 0L,
        val resolutionStats: ImportResolutionStats = ImportResolutionStats(),
        val committedSongCounts: Map<String, Int> = emptyMap(),
    )

    private fun progressiveImportChunks(tracks: List<CsvTrack>): List<List<CsvTrack>> {
        if (tracks.isEmpty()) return emptyList()
        val first = tracks.take(FIRST_LOCAL_IMPORT_CHUNK_SIZE)
        val rest = tracks.drop(FIRST_LOCAL_IMPORT_CHUNK_SIZE).chunked(LOCAL_IMPORT_CHUNK_SIZE)
        return listOf(first) + rest
    }

    private fun CsvTrack.withCustomTitle(song: SongItem): SongItem {
        val customTitle = customTitle?.takeIf(String::isNotBlank) ?: return song
        return song.copy(
            title = customTitle,
            customTitle = customTitle,
            canonicalTitle = song.canonicalTitle ?: song.title,
        )
    }

    private fun ResolvedTrackResult.toReviewEntry(
        playlistId: String?,
        provider: ImportSourceType?,
    ): TrackReviewEntry? {
        if (searchFailed) return null
        return when (confidence) {
            SongMatchEngine.Confidence.SURE -> {
                null
            }

            SongMatchEngine.Confidence.DOUBTFUL -> {
                TrackReviewEntry(
                    track = track,
                    confidence = confidence,
                    song = song,
                    score = score,
                    playlistId = playlistId,
                    provider = provider,
                )
            }

            SongMatchEngine.Confidence.OTHER_VERSION -> {
                TrackReviewEntry(
                    track = track,
                    confidence = confidence,
                    song = suggestedSong,
                    score = score,
                    playlistId = playlistId,
                    provider = provider,
                )
            }

            null -> {
                TrackReviewEntry(
                    track = track,
                    confidence = null,
                    song = null,
                    score = 0,
                    playlistId = playlistId,
                    provider = provider,
                )
            }
        }
    }

    private fun localReferenceSong(track: CsvTrack): SongItem? {
        val uri = track.directReference ?: return null
        return SongItem(
            id = uri,
            title = track.title,
            thumbnail = null,
            artists =
                track.artist
                    .takeIf(String::isNotBlank)
                    ?.let { listOf(ArtistTiny(null, it)) }
                    .orEmpty(),
            album = null,
            endpointParams = uri,
            isLocal = true,
        )
    }

    private suspend fun resolveTrack(
        track: CsvTrack,
        sessionHolder: LazyImportSearchSession,
        onCooldown: (resumeAtEpochMs: Long) -> Unit,
        albumCache: AlbumLookupCache,
        candidatePool: SearchCandidatePool? = null,
        albumExpansionTracker: AlbumExpansionTracker? = null,
        stats: ResolutionStatsCollector? = null,
    ): ResolvedTrackResult {
        if (track.isResolvedLocalReference) {
            val song = localReferenceSong(track)
            return ResolvedTrackResult(
                track = track,
                song = song,
                confidence = if (song != null) SongMatchEngine.Confidence.SURE else null,
            )
        }
        stats?.recordNetworkTrackAttempt()
        var hadSearchFailure = false
        var hadRateLimit = false
        val videoId = track.videoId
        if (videoId != null) {
            when (
                val metadataOutcome =
                    executeImportSearch(
                        sessionHolder = sessionHolder,
                        onCooldown = onCooldown,
                        description = "metadata lookup '$videoId'",
                        stats = stats,
                    ) {
                        repository.getSongMetadata(videoId)
                    }
            ) {
                is SearchCallOutcome.Success -> {
                    val metadataSong = metadataOutcome.value
                    if (metadataSong != null) {
                        return ResolvedTrackResult(track, metadataSong, SongMatchEngine.Confidence.SURE)
                    }
                }

                is SearchCallOutcome.Failed -> {
                    hadSearchFailure = true
                    if (metadataOutcome.isRateLimited) {
                        hadRateLimit = true
                        return ResolvedTrackResult(
                            track = track,
                            song = null,
                            confidence = null,
                            searchFailed = true,
                            rateLimited = true,
                        )
                    }
                }
            }
        }
        return resolveTrackWithLadder(
            track = track,
            sessionHolder = sessionHolder,
            onCooldown = onCooldown,
            albumCache = albumCache,
            candidatePool = candidatePool,
            albumExpansionTracker = albumExpansionTracker,
            stats = stats,
            initialSearchFailed = hadSearchFailure,
            initialRateLimited = hadRateLimit,
        )
    }

    private suspend fun resolveTrackWithLadder(
        track: CsvTrack,
        sessionHolder: LazyImportSearchSession,
        onCooldown: (resumeAtEpochMs: Long) -> Unit,
        albumCache: AlbumLookupCache,
        candidatePool: SearchCandidatePool? = null,
        albumExpansionTracker: AlbumExpansionTracker? = null,
        stats: ResolutionStatsCollector? = null,
        initialSearchFailed: Boolean = false,
        initialRateLimited: Boolean = false,
    ): ResolvedTrackResult {
        val source = track.toMatchSource()
        var hadSearchFailure = initialSearchFailed
        var hadRateLimit = initialRateLimited
        val accumulated = candidatePool?.candidatesFor(track).orEmpty().toMutableList()
        var best: SongMatchEngine.Match? = null
        var bestRoute: ResolutionRoute? = null

        fun failedResult(): ResolvedTrackResult =
            ResolvedTrackResult(
                track = track,
                song = null,
                confidence = null,
                searchFailed = true,
                rateLimited = hadRateLimit,
            )

        fun resultOf(match: SongMatchEngine.Match?): ResolvedTrackResult =
            when {
                match != null && match.confidence == SongMatchEngine.Confidence.SURE -> {
                    ResolvedTrackResult(
                        track = track,
                        song = match.candidate.song,
                        confidence = match.confidence,
                        score = match.score,
                    )
                }

                hadSearchFailure -> {
                    failedResult()
                }

                match == null -> {
                    ResolvedTrackResult(track, null, null)
                }

                match.confidence == SongMatchEngine.Confidence.OTHER_VERSION -> {
                    ResolvedTrackResult(
                        track = track,
                        song = null,
                        confidence = match.confidence,
                        suggestedSong = match.candidate.song,
                        score = match.score,
                    )
                }

                else -> {
                    ResolvedTrackResult(
                        track = track,
                        song = match.candidate.song,
                        confidence = match.confidence,
                        score = match.score,
                    )
                }
            }

        fun evaluateAccumulated(route: ResolutionRoute) {
            val match = SongMatchEngine.evaluate(source, accumulated)
            if (match != null) {
                val previous = best
                if (previous == null ||
                    previous.candidate.song.id != match.candidate.song.id ||
                    previous.confidence != match.confidence ||
                    previous.score != match.score
                ) {
                    bestRoute = route
                }
                best = match
            }
        }

        suspend fun finalizeResult(
            result: ResolvedTrackResult,
            route: ResolutionRoute? = bestRoute,
            allowExpansion: Boolean = true,
        ): ResolvedTrackResult {
            if (result.song != null) {
                stats?.recordLadderRoute(route)
                if (allowExpansion && route == ResolutionRoute.STEP1 && albumExpansionTracker != null) {
                    try {
                        albumExpansionTracker.maybeExpandForStep1(track, result.song, onCooldown)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Throwable) {
                        // Opportunistic album expansion must never fail an already resolved track.
                    }
                }
            }
            return result
        }

        suspend fun handleFailure(outcome: SearchCallOutcome.Failed): ResolvedTrackResult {
            hadSearchFailure = true
            if (outcome.isRateLimited) {
                hadRateLimit = true
            }
            return if (best?.confidence == SongMatchEngine.Confidence.SURE) {
                resultOf(best)
            } else {
                failedResult()
            }
        }

        suspend fun searchFiltered(
            description: String,
            query: String,
            filter: SearchFilter,
        ): SearchCallOutcome<List<YTItem>> =
            executeImportSearch(
                sessionHolder = sessionHolder,
                onCooldown = onCooldown,
                description = description,
                stats = stats,
            ) { session ->
                repository.searchFilteredForImport(query, filter, session)
            }

        suspend fun searchUnfiltered(
            description: String,
            query: String,
        ): SearchCallOutcome<List<YTItem>> =
            executeImportSearch(
                sessionHolder = sessionHolder,
                onCooldown = onCooldown,
                description = description,
                stats = stats,
            ) { session ->
                repository.searchUnfilteredForImport(query, session)
            }

        val searchQueries = resolutionSearchQueries(track, null)
        val query1 = searchQueries.firstOrNull()?.takeIf(String::isNotBlank) ?: return resultOf(null)
        val query2 = searchQueries.getOrNull(1)?.takeIf { it.isNotBlank() && it != query1 }

        // Step 1: Filtered SONG search with clean title + primary artist.
        when (val step1 = searchFiltered("song search '$query1'", query1, SearchFilter.SONG)) {
            is SearchCallOutcome.Success -> {
                val stepSongs = step1.value.filterIsInstance<SongItem>()
                candidatePool?.index(stepSongs)
                accumulated += stepSongs.map { SongMatchEngine.Candidate(it) }
                evaluateAccumulated(ResolutionRoute.STEP1)
                val step1Best = best
                if (step1Best?.confidence == SongMatchEngine.Confidence.SURE) return finalizeResult(resultOf(step1Best))
                if (
                    step1Best?.confidence == SongMatchEngine.Confidence.DOUBTFUL &&
                    step1Best.score >= 76 &&
                    (rateLimitController.isLargeImportMode || rateLimitController.isUnderThrottlePressure())
                ) {
                    return finalizeResult(resultOf(step1Best))
                }
            }

            is SearchCallOutcome.Failed -> {
                return handleFailure(step1)
            }
        }

        // Step 2: Album fallback for tracks missing from the individual song search.
        val rawAlbum = track.album.trim()
        if (rawAlbum.isNotEmpty()) {
            val cleanAlbum = TrackMatchScorer.cleanSearchTitle(rawAlbum).ifBlank { rawAlbum }
            val foldedAlbum = TrackMatchScorer.normalizeFold(cleanAlbum)
            if (!isGenericAlbumName(foldedAlbum)) {
                val cleanAlbumArtist =
                    track.albumArtist.trim().ifBlank { TrackMatchScorer.primaryArtist(track.artist).trim() }
                val albumQuery = listOf(cleanAlbum, cleanAlbumArtist).filter(String::isNotBlank).joinToString(" ")
                val bestBeforeStep2 = best
                val hasStrongDoubtful =
                    bestBeforeStep2 != null &&
                        bestBeforeStep2.confidence == SongMatchEngine.Confidence.DOUBTFUL &&
                        bestBeforeStep2.score >= 65
                val shouldTryAlbum =
                    albumQuery.isNotBlank() &&
                        !rateLimitController.isUnderThrottlePressure() &&
                        !hasStrongDoubtful &&
                        (
                            albumCache.hasCachedSearch(albumQuery) ||
                                albumExpansionTracker?.hasUnresolvedSiblings(track) == true ||
                                (bestBeforeStep2 == null && !rateLimitController.isLargeImportMode)
                        )
                if (shouldTryAlbum) {
                    when (
                        val albumOutcome =
                            albumCache.searchAlbums(albumQuery, sessionHolder, onCooldown, stats)
                    ) {
                        is SearchCallOutcome.Success -> {
                            val rankedAlbums =
                                rankAlbumCandidates(cleanAlbum, cleanAlbumArtist, albumOutcome.value).take(1)
                            for (album in rankedAlbums) {
                                when (
                                    val tracksOutcome =
                                        albumCache.loadAlbumTracks(album.id, sessionHolder, onCooldown, stats)
                                ) {
                                    is SearchCallOutcome.Success -> {
                                        val albumTracks = tracksOutcome.value
                                        if (albumTracks.isEmpty()) continue
                                        candidatePool?.indexAlbumTracks(albumTracks)
                                        accumulated +=
                                            albumTracks.mapIndexed { index, song ->
                                                SongMatchEngine.Candidate(
                                                    song,
                                                    trackNumber = song.trackNumber ?: (index + 1),
                                                    isFromAlbum = true,
                                                )
                                            }
                                        evaluateAccumulated(ResolutionRoute.STEP2)
                                        if (best?.confidence == SongMatchEngine.Confidence.SURE) return finalizeResult(resultOf(best))
                                    }

                                    is SearchCallOutcome.Failed -> {
                                        return handleFailure(tracksOutcome)
                                    }
                                }
                            }
                        }

                        is SearchCallOutcome.Failed -> {
                            return handleFailure(albumOutcome)
                        }
                    }
                }
            }
        }

        // Step 3: Unfiltered search (Top Result + Songs + Videos in 1 HTTP call).
        var unfilteredReturnedItems = false
        val bestBeforeUnfiltered = best
        val shouldRunUnfiltered =
            bestBeforeUnfiltered == null ||
                bestBeforeUnfiltered.confidence == SongMatchEngine.Confidence.OTHER_VERSION ||
                bestBeforeUnfiltered.score < 70
        if (shouldRunUnfiltered) {
            when (val unfiltered = searchUnfiltered("unfiltered search '$query1'", query1)) {
                is SearchCallOutcome.Success -> {
                    unfilteredReturnedItems = unfiltered.value.isNotEmpty()
                    val stepSongs = unfiltered.value.filterIsInstance<SongItem>()
                    candidatePool?.index(stepSongs)
                    accumulated += stepSongs.map { SongMatchEngine.Candidate(it) }
                    evaluateAccumulated(ResolutionRoute.STEP4)
                    if (best?.confidence == SongMatchEngine.Confidence.SURE) return finalizeResult(resultOf(best))
                }

                is SearchCallOutcome.Failed -> {
                    return handleFailure(unfiltered)
                }
            }
        }

        // Step 4: Filtered SONG search with clean title + primary artist + clean album.
        if (best == null && query2 != null && !rateLimitController.isUnderThrottlePressure()) {
            when (val step3 = searchFiltered("album-qualified song search '$query2'", query2, SearchFilter.SONG)) {
                is SearchCallOutcome.Success -> {
                    val stepSongs = step3.value.filterIsInstance<SongItem>()
                    candidatePool?.index(stepSongs)
                    accumulated += stepSongs.map { SongMatchEngine.Candidate(it) }
                    evaluateAccumulated(ResolutionRoute.STEP3)
                    if (best?.confidence == SongMatchEngine.Confidence.SURE) return finalizeResult(resultOf(best))
                }

                is SearchCallOutcome.Failed -> {
                    return handleFailure(step3)
                }
            }
        }

        // Step 5: Filtered VIDEO search only if nothing was found yet and the unfiltered search returned no items.
        if (
            best == null &&
            !unfilteredReturnedItems &&
            !rateLimitController.isUnderThrottlePressure() &&
            !rateLimitController.isLargeImportMode
        ) {
            when (val step5 = searchFiltered("video search '$query1'", query1, SearchFilter.VIDEO)) {
                is SearchCallOutcome.Success -> {
                    accumulated += step5.value.filterIsInstance<SongItem>().map { SongMatchEngine.Candidate(it) }
                    evaluateAccumulated(ResolutionRoute.STEP5)
                }

                is SearchCallOutcome.Failed -> {
                    return handleFailure(step5)
                }
            }
        }

        return finalizeResult(resultOf(best))
    }

    private suspend fun remoteSongCounts(playlistId: String): Map<String, Int> {
        val counts = mutableMapOf<String, Int>()
        repository.getPlaylistPages(playlistId, applyContentFilters = false).collect { page ->
            page.sections.playlistSongOccurrences().forEach { song -> counts[song.id] = counts.getOrElse(song.id) { 0 } + 1 }
        }
        return counts
    }

    private suspend fun addRemoteSong(
        playlistId: String,
        songId: String,
        occurrence: Int,
        session: PlaybackTrackingSession,
    ): Result<Unit> {
        var failure: Result<Unit> = repository.addToPlaylist(playlistId, songId, session = session)
        repeat(REMOTE_ADD_RETRIES) { attempt ->
            if (failure.isSuccess) return failure
            val remoteCounts =
                try {
                    Result.success(remoteSongCounts(playlistId))
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Result.failure(error)
                }
            if ((remoteCounts.getOrNull()?.get(songId) ?: 0) >= occurrence) return Result.success(Unit)
            if (!shouldRetryRemoteAdd(attempt, remoteCounts.isSuccess)) return failure
            delay((REMOTE_ADD_RETRY_DELAY_MILLIS * (attempt + 1)).milliseconds)
            failure = repository.addToPlaylist(playlistId, songId, session = session)
        }
        return failure
    }

    private suspend fun persistSong(
        playlist: PlaylistEntity,
        song: SongItem,
        nextPosition: Int? = null,
        occurrence: Int,
        existingSongIds: MutableSet<String>? = null,
        existingArtistIds: MutableSet<String>? = null,
        updatePlaylistTimestamp: Boolean = true,
    ): Boolean {
        val dao = database.dao()
        val customTitle = song.customTitle?.takeIf(String::isNotBlank)
        val alreadyInDb = existingSongIds != null && song.id in existingSongIds && customTitle == null
        val existing = if (alreadyInDb) null else persistImportedTitle(song)
        if (dao.checkInPlaylist(playlist.id, song.id) >= occurrence) return false
        if (!alreadyInDb && existing == null) {
            dao.upsert(song.toEntity())
            storeMissingArtists(song, existingArtistIds)
        }
        existingSongIds?.add(song.id)
        dao.insert(
            PlaylistSongMap(
                playlistId = playlist.id,
                songId = song.id,
                position =
                    nextPosition ?: dao.nextPlaylistPosition(playlist.id),
            ),
        )
        if (updatePlaylistTimestamp) dao.updatePlaylistLastUpdated(playlist.id)
        return true
    }

    private suspend fun persistImportedTitle(song: SongItem): SongEntity? {
        val dao = database.dao()
        val existing = dao.getSongById(song.id)?.song ?: return null
        val customTitle = song.customTitle?.takeIf(String::isNotBlank)
        return if (existing.customTitle == null && customTitle != null) {
            existing.copy(customTitle = customTitle).also { dao.upsert(it) }
        } else {
            existing
        }
    }

    private suspend fun persistSongToFavorites(
        song: SongItem,
        now: LocalDateTime,
        isNewLike: Boolean,
        existingArtistIds: MutableSet<String>? = null,
        preloadedExisting: SongEntity? = null,
        usePreloaded: Boolean = false,
    ) {
        val dao = database.dao()
        val existing =
            if (usePreloaded) {
                val customTitle = song.customTitle?.takeIf(String::isNotBlank)
                preloadedExisting?.let {
                    if (it.customTitle == null && customTitle != null) it.copy(customTitle = customTitle) else it
                }
            } else {
                persistImportedTitle(song)
            }
        val entity =
            existing?.copy(
                title = song.canonicalTitle ?: song.title,
                duration = song.duration?.toInt() ?: existing.duration,
                thumbnailUrl = song.thumbnail ?: existing.thumbnailUrl,
                albumId = song.album?.id ?: existing.albumId,
                albumName = song.album?.name ?: existing.albumName,
                explicit = song.isExplicit,
                explicitness = song.artworkExplicitness,
                inLibrary = if (isNewLike) now else existing.inLibrary ?: now,
                liked = true,
                likedDate = if (isNewLike) now else existing.likedDate ?: now,
                isLocal = song.isLocal,
            ) ?: song.toEntity().copy(
                inLibrary = now,
                liked = true,
                likedDate = now,
            )
        dao.upsert(entity)
        if (existing == null || dao.songArtistMap(song.id).isEmpty()) {
            storeMissingArtists(song, existingArtistIds)
        }
    }

    private suspend fun storeMissingArtists(
        song: SongItem,
        existingArtistIds: MutableSet<String>? = null,
    ) {
        val dao = database.dao()
        song.artists.forEachIndexed { index, artist ->
            val artistId = artist.id ?: ArtistEntity.generateArtistId()
            val knownExisting = existingArtistIds != null && artistId in existingArtistIds
            if (!knownExisting) {
                if (dao.getArtistById(artistId) == null) {
                    dao.upsert(
                        ArtistEntity(id = artistId, name = artist.name, thumbnailUrl = artist.thumbnail, isLocal = artist.id == null),
                    )
                }
                existingArtistIds?.add(artistId)
            }
            dao.upsert(SongArtistMap(song.id, artistId, index))
        }
    }

    private suspend fun writeImportedTrackMatch(
        playlistId: String,
        provider: ImportSourceType,
        trackKey: String,
        oldSongId: String?,
        newSong: SongItem,
        mappingId: Int?,
    ) {
        val now = Clock.System.now().toLocalDateTime(TimeZone.UTC)
        val favoritesPlaylistName =
            if (playlistId == PlaylistEntity.LIKED_PLAYLIST_ID) getString(Res.string.favorites) else ""
        database.useWriterConnection { connection ->
            connection.immediateTransaction {
                val dao = database.dao()
                if (dao.getSongById(newSong.id) == null) {
                    dao.upsert(newSong.toEntity())
                    storeMissingArtists(newSong)
                }
                if (playlistId == PlaylistEntity.LIKED_PLAYLIST_ID) {
                    persistSongToFavorites(newSong, now, isNewLike = true)
                    if (oldSongId != null && oldSongId != newSong.id) {
                        dao.getSongById(oldSongId)?.song?.let { oldSong ->
                            dao.upsert(oldSong.copy(liked = false, likedDate = null))
                        }
                    }
                    if (dao.findPlaylistEntity(playlistId) == null) {
                        dao.insert(
                            PlaylistEntity(
                                id = playlistId,
                                name = favoritesPlaylistName,
                                bookmarkedAt = null,
                                isEditable = false,
                                isLocal = false,
                            ),
                        )
                    }
                } else {
                    if (oldSongId != null) {
                        val targetMappingId = mappingId ?: dao.firstPlaylistSongMappingId(playlistId, oldSongId)
                        if (targetMappingId != null) {
                            dao.replaceSongInPlaylistMapping(targetMappingId, newSong.id)
                        } else {
                            dao.insert(
                                PlaylistSongMap(
                                    playlistId = playlistId,
                                    songId = newSong.id,
                                    position = dao.nextPlaylistPosition(playlistId),
                                ),
                            )
                        }
                    } else if (dao.checkInPlaylist(playlistId, newSong.id) == 0) {
                        dao.insert(
                            PlaylistSongMap(
                                playlistId = playlistId,
                                songId = newSong.id,
                                position = dao.nextPlaylistPosition(playlistId),
                            ),
                        )
                    }
                }
                dao.updatePlaylistLastUpdated(playlistId)
                database.importTrackMatchDao().upsert(
                    listOf(ImportTrackMatch(playlistId, provider.name, trackKey, newSong.id)),
                )
            }
        }
    }

    sealed interface Destination {
        val isRemote: Boolean get() = this == NewSynced || (this is EXISTING && !playlist.isLocal)

        data object NewLocal : Destination

        data object NewSynced : Destination

        data object Favorites : Destination

        data class EXISTING(
            val playlist: PlaylistEntity,
        ) : Destination
    }

    data class ImportResult(
        val playlist: PlaylistEntity,
        val importedSongCount: Int,
    )

    class CancelledImportException(
        val playlist: PlaylistEntity,
        val importedSongCount: Int,
        override val cause: CancellationException,
    ) : CancellationException("Playlist import cancelled")

    class IncompleteImportException(
        val playlist: PlaylistEntity,
        val importedSongCount: Int,
        val failedSongCount: Int,
        cause: Throwable?,
    ) : Exception(cause?.message, cause)

    data class CsvTrack(
        val title: String,
        val artist: String,
        val videoId: String?,
        val directReference: String? = null,
        val isResolvedLocalReference: Boolean = false,
        val album: String = "",
        val durationSeconds: Long? = null,
        val customTitle: String? = null,
        val albumUri: String? = null,
        val albumArtist: String = "",
        val trackNumber: Int? = null,
        val explicit: Boolean? = null,
    ) {
        fun matchKey(): String {
            val normalizedTitle =
                TrackMatchScorer
                    .normalizeFold(TrackMatchScorer.cleanSearchTitle(title))
                    .ifEmpty { TrackMatchScorer.normalizeFold(title) }
            val normalizedArtist =
                TrackMatchScorer
                    .normalizeFold(TrackMatchScorer.primaryArtist(artist))
                    .ifEmpty { TrackMatchScorer.normalizeFold(artist) }
            return listOfNotNull(normalizedTitle, normalizedArtist, directReference.orEmpty(), videoId).joinToString("\u0000")
        }
    }

    companion object {
        const val MAX_CSV_CHARACTERS = 50 * 1024 * 1024
        const val MAX_PLAYLIST_TRACKS = 100_000
        const val FIRST_LOCAL_IMPORT_CHUNK_SIZE = 10
        const val LOCAL_IMPORT_CHUNK_SIZE = 20
        const val MAX_RESOLVE_CONCURRENCY = 2
        private const val MIN_ALBUM_CLUSTER_SIZE = 3
        private const val MAX_PREFETCH_ALBUMS = 30
        private const val SESSION_MATCH_CACHE_MAX_ENTRIES = 20_000
        private const val FAVORITE_LIKE_FLUSH_SIZE = 500
        private const val REMOTE_ADD_RETRIES = 2
        private const val REMOTE_ADD_RETRY_DELAY_MILLIS = 500L
        private const val IMPORT_MAX_TRANSIENT_ATTEMPTS = 6

        private val GENERIC_ALBUM_NAMES =
            setOf("single", "greatesthits", "compilation", "bestof", "unknownalbum", "variousartists")

        private val sessionMatchCacheMutex = Mutex()
        private val sessionMatchCache = LinkedHashMap<String, SongItem>()

        private suspend fun getSessionCachedMatch(trackKey: String): SongItem? =
            sessionMatchCacheMutex.withLock {
                sessionMatchCache.remove(trackKey)?.also { sessionMatchCache[trackKey] = it }
            }

        private suspend fun putSessionCachedMatch(
            trackKey: String,
            song: SongItem,
        ) {
            sessionMatchCacheMutex.withLock {
                sessionMatchCache.remove(trackKey)
                sessionMatchCache[trackKey] = song
                if (sessionMatchCache.size > SESSION_MATCH_CACHE_MAX_ENTRIES) {
                    val iterator = sessionMatchCache.entries.iterator()
                    if (iterator.hasNext()) {
                        iterator.next()
                        iterator.remove()
                    }
                }
            }
        }

        private suspend fun putSessionCachedMatches(entries: Map<String, SongItem>) {
            if (entries.isEmpty()) return
            sessionMatchCacheMutex.withLock {
                entries.forEach { (key, song) ->
                    sessionMatchCache.remove(key)
                    sessionMatchCache[key] = song
                }
                if (sessionMatchCache.size > SESSION_MATCH_CACHE_MAX_ENTRIES) {
                    val iterator = sessionMatchCache.entries.iterator()
                    while (sessionMatchCache.size > SESSION_MATCH_CACHE_MAX_ENTRIES && iterator.hasNext()) {
                        iterator.next()
                        iterator.remove()
                    }
                }
            }
        }

        private suspend fun removeSessionCachedMatch(trackKey: String) {
            sessionMatchCacheMutex.withLock { sessionMatchCache.remove(trackKey) }
        }

        internal suspend fun clearSessionMatchCache() {
            sessionMatchCacheMutex.withLock { sessionMatchCache.clear() }
        }

        internal fun shouldRetryRemoteAdd(
            attempt: Int,
            verificationSucceeded: Boolean,
        ): Boolean = verificationSucceeded && attempt < REMOTE_ADD_RETRIES

        internal fun shouldLoadRemotePlaylistSongs(
            remoteId: String?,
            createdRemotePlaylistId: String?,
        ): Boolean = remoteId != null && createdRemotePlaylistId == null

        fun parsePlaylistId(input: String): String? {
            val trimmed = input.trim()
            val fromQuery = Regex("[?&]list=([^&#]+)").find(trimmed)?.groupValues?.get(1)
            return (fromQuery ?: trimmed.takeIf { it.matches(Regex("[A-Za-z0-9_-]{10,}")) })?.removePrefix("VL")
        }

        private val bareYouTubeVideoId = Regex("[A-Za-z0-9_-]{11}")
        private val youtubeVideoHosts =
            setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be")
        private val youtubeShortsOrEmbedPath = Regex("^/(?:shorts|embed)/([A-Za-z0-9_-]{11})(?:/.*)?$")

        fun parseYouTubeVideoId(input: String): String? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return null
            if (trimmed.matches(bareYouTubeVideoId)) return trimmed
            val normalized = if ("://" in trimmed) trimmed else "https://$trimmed"
            val url = runCatching { Url(normalized) }.getOrNull() ?: return null
            if (url.protocol.name.lowercase() !in setOf("http", "https")) return null
            if (url.user?.isNotEmpty() == true || url.password?.isNotEmpty() == true) return null
            if (url.port !in setOf(80, 443)) return null
            val host = url.host.lowercase()
            if (host !in youtubeVideoHosts) return null
            if (host == "youtu.be") {
                return url.encodedPath
                    .trim('/')
                    .substringBefore('/')
                    .takeIf { it.matches(bareYouTubeVideoId) }
            }
            val path = url.encodedPath.trimEnd('/')
            if (path == "/watch") {
                return url.parameters["v"]?.takeIf { it.matches(bareYouTubeVideoId) }
            }
            return youtubeShortsOrEmbedPath.find(path)?.groupValues?.get(1)
        }

        fun extractTrackFromMatchKey(
            trackKey: String,
            fallbackSong: SongItem? = null,
        ): CsvTrack {
            val parts = trackKey.split('\u0000')
            val title =
                fallbackSong
                    ?.title
                    ?.trim()
                    ?.takeIf(String::isNotEmpty)
                    ?: parts.getOrNull(0).orEmpty()
            val artist =
                fallbackSong
                    ?.artists
                    ?.map { it.name.trim() }
                    ?.filter(String::isNotEmpty)
                    ?.joinToString(", ")
                    ?.takeIf(String::isNotEmpty)
                    ?: parts.getOrNull(1).orEmpty()
            return CsvTrack(
                title = title,
                artist = artist,
                videoId = null,
            )
        }

        fun isLocalReference(input: String): Boolean {
            val value = input.trim()
            if (value.startsWith("//") || value.startsWith("\\\\") || value.startsWith("/") || value.startsWith("\\")) {
                return true
            }
            if (value.length >= 3 && value[0].isLetter() && value[1] == ':' && value[2] in setOf('\\', '/')) return true
            val scheme = uriScheme(value)
            return scheme == null || scheme.equals("file", ignoreCase = true)
        }

        internal fun bestTrackMatch(
            track: CsvTrack,
            candidates: List<SongItem>,
        ): SongItem? =
            SongMatchEngine
                .evaluate(track.toMatchSource(), candidates.map { SongMatchEngine.Candidate(it) })
                ?.takeIf { it.confidence != SongMatchEngine.Confidence.OTHER_VERSION }
                ?.candidate
                ?.song

        internal fun resolutionSearchQuery(track: CsvTrack): String? {
            if (
                track.directReference != null &&
                (isLocalReference(track.directReference) || track.title.isBlank() || track.artist.isBlank())
            ) {
                return null
            }
            return TrackMatchScorer.buildSearchQueries(track.title, track.artist, track.album).firstOrNull()
        }

        internal fun resolutionSearchQueries(
            track: CsvTrack,
            provider: ImportSourceType?,
        ): List<String> {
            if (
                track.directReference != null &&
                (isLocalReference(track.directReference) || track.title.isBlank() || track.artist.isBlank())
            ) {
                return emptyList()
            }
            return TrackMatchScorer.buildSearchQueries(track.title, track.artist, track.album)
        }

        fun parseCsv(
            text: String,
            resolveLocalReference: (String) -> String? = { null },
        ): List<CsvTrack> {
            val csv = CsvPlaylist.parse(text)
            return if (csv.rows.isEmpty()) emptyList() else csv.tracks(csv.guessMapping(), resolveLocalReference)
        }
    }
}
