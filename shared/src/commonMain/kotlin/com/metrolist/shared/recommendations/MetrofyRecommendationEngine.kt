/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.recommendations

import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.daos.PlaylistSongMembership
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.db.entities.PlaylistSongMap
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.db.recordRelatedSongs
import com.metrolist.shared.db.upsertHistorySongs
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.isNonMusicalVideo
import com.metrolist.shared.model.isPodcast
import com.metrolist.shared.playlist.PlaylistChanges
import com.metrolist.shared.settings.BlockedContent
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.Instant

const val METROFY_ON_REPEAT_LIMIT = 30
const val METROFY_REPEAT_REWIND_LIMIT = 30
const val METROFY_DISCOVER_WEEKLY_LIMIT = 30
const val METROFY_DISCOVER_WEEKLY_MAX_PER_ARTIST = 2
const val METROFY_DAILY_MIX_LIMIT = 25
const val METROFY_DAILY_MIX_KNOWN_RATIO = 0.6
const val METROFY_MAX_DAILY_MIXES = 6
const val METROFY_RELEASE_RADAR_LIMIT = 25
const val METROFY_DAYLIST_LIMIT = 25
const val METROFY_RECOMMENDATION_CACHE_TTL_MS = 12L * 60L * 60L * 1000L

internal const val METROFY_TASTE_HISTORY_DAYS = 365L
internal const val METROFY_MIN_PERSONALIZATION_TRACKS = 4
internal const val METROFY_RELATED_SEED_LIMIT = 18
internal const val METROFY_MAX_RADIO_SEEDS = 14
internal const val METROFY_MAX_RELEASE_RADAR_ARTISTS = 6
internal const val METROFY_RELEASE_RADAR_TIMEOUT_MS = 6_000L
internal const val METROFY_ON_REPEAT_MIN_HISTORY_TRACKS = 4
internal const val METROFY_RADIO_CONCURRENCY = 4
internal const val METROFY_RADIO_SEED_TIMEOUT_MS = 5_000L
internal const val RECENT_HISTORY_REFRESH_COOLDOWN_MS = 15L * 60L * 1000L

private const val METROFY_DAILY_MIX_FRESH_PER_ARTIST = 3
private const val METROFY_DAILY_MIX_MAX_KNOWN_PER_ARTIST = 5
private const val METROFY_RELEASE_RADAR_RANK_MAX_PER_ARTIST = 2

enum class MetrofyMixKind {
    DAILY_MIX,
    DISCOVER_WEEKLY,
    RELEASE_RADAR,
    ON_REPEAT,
    REPEAT_REWIND,
    DAYLIST,
}

enum class MetrofyDaylistPeriod {
    MORNING,
    AFTERNOON,
    EVENING,
    LATE_NIGHT,
}

data class MetrofyMix(
    val id: String,
    val kind: MetrofyMixKind,
    val index: Int,
    val songs: List<SongItem>,
    val topArtistNames: List<String>,
    val generatedAtMs: Long,
    val daylistPeriod: MetrofyDaylistPeriod? = null,
    val daylistContext: MetrofyDaylistContext? = null,
)

data class MetrofyRecommendationBundle(
    val hasEnoughData: Boolean,
    val mixes: List<MetrofyMix>,
    val generatedAtMs: Long,
    val newReleases: List<AlbumItem> = emptyList(),
) {
    val dailyMixes: List<MetrofyMix>
        get() = mixes.filter { it.kind == MetrofyMixKind.DAILY_MIX }

    val discoverWeekly: MetrofyMix?
        get() = mixes.firstOrNull { it.kind == MetrofyMixKind.DISCOVER_WEEKLY }

    val releaseRadar: MetrofyMix?
        get() = mixes.firstOrNull { it.kind == MetrofyMixKind.RELEASE_RADAR }

    val onRepeat: MetrofyMix?
        get() = mixes.firstOrNull { it.kind == MetrofyMixKind.ON_REPEAT }

    val repeatRewind: MetrofyMix?
        get() = mixes.firstOrNull { it.kind == MetrofyMixKind.REPEAT_REWIND }

    val daylist: MetrofyMix?
        get() = mixes.firstOrNull { it.kind == MetrofyMixKind.DAYLIST }
}

data class PlannedMetrofyMix(
    val kind: MetrofyMixKind,
    val index: Int,
    val songs: List<SongItem>,
    val topArtistNames: List<String>,
    val daylistPeriod: MetrofyDaylistPeriod? = null,
    val daylistContext: MetrofyDaylistContext? = null,
)

private data class CandidateAccumulator(
    val song: SongItem,
    var score: Double,
    val clusterScores: MutableMap<Int, Double> = mutableMapOf(),
)

private fun SongItem.isRecommendationCandidate(): Boolean = id.isNotBlank() && !isPodcast && !isNonMusicalVideo

private fun SongItem.isUsableRadioSeed(): Boolean = isRecommendationCandidate() && !isLocal && !id.startsWith("local_")

private fun SongItem.recommendationArtistKeys(): List<String> = artists.map(::tasteArtistKey).distinct().ifEmpty { listOf("song:$id") }

internal fun filterTastePlaylistMemberships(
    memberships: List<PlaylistSongMembership>,
    excludedSongIds: Set<String>,
    excludedPlaylistIds: Set<String>,
): List<PlaylistSongMembership> =
    if (excludedSongIds.isEmpty() && excludedPlaylistIds.isEmpty()) {
        memberships
    } else {
        memberships.filter { membership ->
            membership.playlistId !in excludedPlaylistIds && membership.songId !in excludedSongIds
        }
    }

internal fun filterTastePlaylistNames(
    playlists: List<PlaylistEntity>,
    excludedPlaylistIds: Set<String>,
): Map<String, String> =
    playlists
        .filter { playlist ->
            playlist.id !in excludedPlaylistIds &&
                (playlist.browseId == null || playlist.browseId !in excludedPlaylistIds)
        }.associate { it.id to it.name }

internal fun List<SongItem>.withoutExcludedTasteSongs(excludedSongIds: Set<String>): List<SongItem> =
    if (excludedSongIds.isEmpty()) this else filter { it.id !in excludedSongIds }

internal fun filterRecentReleaseCandidates(
    releasesByArtistId: Map<String, List<MetrofyReleaseCandidate>>,
    currentYear: Int,
): Map<String, List<MetrofyReleaseCandidate>> =
    releasesByArtistId
        .mapValues { (_, candidates) ->
            candidates.filter { candidate ->
                candidate.song.isRecommendationCandidate() &&
                    (
                        candidate.isExplicitlyNew ||
                            candidate.releaseYear == null ||
                            candidate.releaseYear >= currentYear - 1
                    )
            }
        }.filterValues { it.isNotEmpty() }

private fun weekdayFromEpochMs(timestampMs: Long): Int {
    if (timestampMs <= 0L) return 1
    val epochDay = timestampMs / METROFY_DAY_MS
    val mod = ((epochDay + 3L) % 7L + 7L) % 7L
    return mod.toInt() + 1
}

private fun clusterPositiveArtists(
    profile: TasteProfile,
    maxMixes: Int = METROFY_MAX_DAILY_MIXES,
): List<List<ArtistScore>> {
    if (maxMixes <= 0) return emptyList()
    val positiveArtists = profile.topArtists.filter { it.score > 0.0 }
    if (positiveArtists.isEmpty()) return emptyList()
    val mixCount = MetrofyRecommendationPlanner.dailyMixCount(positiveArtists.size, maxMixes)
    val artists = positiveArtists.take((mixCount * 6).coerceAtLeast(6))
    return MetrofyMixAlgorithms.clusterArtistsPmiKMedoids(
        artists = artists,
        mixCount = mixCount,
        artistPmiCooccurrence = profile.artistPmiCooccurrence,
        artistCooccurrence = profile.artistCooccurrence,
    )
}

internal fun topArtistNamesForSongs(
    songs: List<SongItem>,
    limit: Int = 3,
): List<String> {
    if (limit <= 0) return emptyList()
    val counts = LinkedHashMap<String, Pair<String, Int>>()
    songs.forEach { song ->
        song.artists.forEach { artist ->
            val key = tasteArtistKey(artist)
            val name = artist.name.trim().takeIf(String::isNotBlank) ?: return@forEach
            val existing = counts[key]
            counts[key] = name to ((existing?.second ?: 0) + 1)
        }
    }
    return counts.values
        .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
        .map { it.first }
        .take(limit)
}

object MetrofyRecommendationPlanner {
    fun buildOnRepeat(
        profile: TasteProfile,
        songsById: Map<String, SongItem>,
        limit: Int = METROFY_ON_REPEAT_LIMIT,
    ): List<SongItem> {
        if (limit <= 0) return emptyList()
        val result = mutableListOf<SongItem>()
        val seen = mutableSetOf<String>()

        fun add(song: SongItem?) {
            if (song == null || song.id in seen || result.size >= limit) return
            seen += song.id
            result += song
        }

        profile.repetitionScores.entries
            .filter { it.value > 0.0 && it.key in songsById }
            .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
            .forEach { entry ->
                val song = songsById[entry.key]
                if (song != null && song.isRecommendationCandidate() && !isLowQualityRecommendationNoise(song)) {
                    add(song)
                }
            }

        if (result.size < METROFY_ON_REPEAT_MIN_HISTORY_TRACKS) {
            (profile.likedSongIds + profile.librarySongIds + profile.playlistSongIds)
                .mapNotNull { id -> songsById[id]?.takeIf { it.isRecommendationCandidate() && !isLowQualityRecommendationNoise(it) } }
                .filter { profile.songScore(it.id) >= 0.0 }
                .sortedWith(compareByDescending<SongItem> { profile.songScore(it.id) }.thenBy { it.id })
                .forEach(::add)
        }
        return result
    }

    fun buildRepeatRewind(
        profile: TasteProfile,
        songsById: Map<String, SongItem>,
        limit: Int = METROFY_REPEAT_REWIND_LIMIT,
        maxSongsPerArtist: Int = 3,
    ): List<SongItem> {
        if (limit <= 0) return emptyList()
        val maxPerArtist = maxSongsPerArtist.coerceAtLeast(1)
        val ranked =
            profile.repeatRewindScores.entries
                .filter { it.value > 0.0 && it.key in songsById }
                .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
                .mapNotNull { entry ->
                    songsById[entry.key]?.takeIf { it.isRecommendationCandidate() && !isLowQualityRecommendationNoise(it) }
                }

        val result = mutableListOf<SongItem>()
        val seen = mutableSetOf<String>()
        val artistCounts = mutableMapOf<String, Int>()
        val deferred = mutableListOf<SongItem>()

        ranked.forEach { song ->
            if (result.size >= limit || song.id in seen) return@forEach
            val artistKeys = song.recommendationArtistKeys()
            if (artistKeys.any { (artistCounts[it] ?: 0) >= maxPerArtist }) {
                deferred += song
                return@forEach
            }
            seen += song.id
            artistKeys.forEach { key -> artistCounts[key] = (artistCounts[key] ?: 0) + 1 }
            result += song
        }
        deferred.forEach { song ->
            if (result.size >= limit || !seen.add(song.id)) return@forEach
            result += song
        }
        return result
    }

    fun buildDiscoverWeekly(
        profile: TasteProfile,
        relatedBySeedId: Map<String, List<SongItem>>,
        limit: Int = METROFY_DISCOVER_WEEKLY_LIMIT,
        maxSongsPerArtist: Int = METROFY_DISCOVER_WEEKLY_MAX_PER_ARTIST,
        nowMs: Long = 0L,
        clusters: List<List<ArtistScore>> = emptyList(),
        excludedSongIds: Set<String> = emptySet(),
        userPrefersLiveOrRemix: Boolean = false,
    ): List<SongItem> {
        if (limit <= 0) return emptyList()
        val planned =
            MetrofyMixAlgorithms.planDiscoverWeeklyV2(
                profile = profile,
                relatedBySeedId = relatedBySeedId,
                limit = limit,
                maxSongsPerArtist = maxSongsPerArtist,
                nowMs = nowMs,
                clusters = clusters.ifEmpty { clusterPositiveArtists(profile) },
                artistPmiCooccurrence = profile.artistPmiCooccurrence,
                knownTrackSignatures = profile.knownTrackSignatures,
                skippedSongIds = profile.skippedSongIds + excludedSongIds,
                coreArtistIds = profile.coreArtistIds,
                artistSkipRatio = profile.artistSkipRatio,
                isNoiseTrack = { song -> isLowQualityRecommendationNoise(song, userPrefersLiveOrRemix) },
                trackSignature = ::normalizedTrackSignature,
            )
        return planned.withoutExcludedTasteSongs(excludedSongIds)
    }

    fun buildReleaseRadar(
        profile: TasteProfile,
        releasesByArtistId: Map<String, List<SongItem>>,
        relatedBySeedId: Map<String, List<SongItem>> = emptyMap(),
        limit: Int = METROFY_RELEASE_RADAR_LIMIT,
        maxSongsPerArtist: Int = 4,
        excludedSongIds: Set<String> = emptySet(),
    ): List<SongItem> {
        if (limit <= 0) return emptyList()
        val maxPerArtist = maxSongsPerArtist.coerceAtLeast(1)
        val candidates = LinkedHashMap<String, CandidateAccumulator>()

        releasesByArtistId.forEach { (artistId, songs) ->
            val isFollowed = artistId in profile.followedArtistIds
            val artistBase = profile.artistScore(artistId).coerceAtLeast(1.0) + if (isFollowed) 6.0 else 0.0
            songs.forEachIndexed { rank, song ->
                if (!song.isRecommendationCandidate()) return@forEachIndexed
                if (song.id in excludedSongIds || isLowQualityRecommendationNoise(song)) return@forEachIndexed
                val isExactKnown = song.id in profile.knownSongIds || song.id in profile.playedSongIds
                if (!isExactKnown && normalizedTrackSignature(song) in profile.knownTrackSignatures) {
                    return@forEachIndexed
                }
                val freshnessMultiplier =
                    when {
                        song.id !in profile.knownSongIds && song.id !in profile.playedSongIds -> 1.5
                        song.id !in profile.recentlyPlayedSongIds -> 0.85
                        else -> 0.40
                    }
                val score = artistBase * freshnessMultiplier * (1.0 / (1.0 + rank * 0.18))
                val accumulator = candidates.getOrPut(song.id) { CandidateAccumulator(song, 0.0) }
                accumulator.score = maxOf(accumulator.score, score)
            }
        }

        // Offline/sparse fallback: surface unheard songs by followed or top artists from local related graph.
        if (candidates.size < limit) {
            val priorityArtistIds =
                (profile.followedArtistIds + profile.topArtists.take(10).map { it.artistId }).toSet()
            relatedBySeedId.values.forEach { relatedSongs ->
                relatedSongs.forEachIndexed { rank, song ->
                    if (!song.isRecommendationCandidate()) return@forEachIndexed
                    if (song.id in excludedSongIds || isLowQualityRecommendationNoise(song)) return@forEachIndexed
                    if (song.id in profile.knownSongIds || song.id in profile.playedSongIds) return@forEachIndexed
                    if (normalizedTrackSignature(song) in profile.knownTrackSignatures) return@forEachIndexed
                    val matchingArtistId =
                        song.recommendationArtistKeys().firstOrNull { it in priorityArtistIds }
                            ?: return@forEachIndexed
                    val isFollowed = matchingArtistId in profile.followedArtistIds
                    val score =
                        (profile.artistScore(matchingArtistId).coerceAtLeast(1.0) + if (isFollowed) 4.0 else 0.0) *
                            (1.0 / (1.0 + rank * 0.2)) * 0.65
                    val accumulator = candidates.getOrPut(song.id) { CandidateAccumulator(song, 0.0) }
                    accumulator.score = maxOf(accumulator.score, score)
                }
            }
        }

        val artistCounts = mutableMapOf<String, Int>()
        val result = mutableListOf<SongItem>()
        candidates.values
            .sortedWith(compareByDescending<CandidateAccumulator> { it.score }.thenBy { it.song.id })
            .forEach { candidate ->
                if (result.size >= limit) return@forEach
                val artistKeys = candidate.song.recommendationArtistKeys()
                if (artistKeys.any { (artistCounts[it] ?: 0) >= maxPerArtist }) return@forEach
                artistKeys.forEach { key -> artistCounts[key] = (artistCounts[key] ?: 0) + 1 }
                result += candidate.song
            }
        return result
    }

    fun buildDaylist(
        profile: TasteProfile,
        songsById: Map<String, SongItem>,
        relatedBySeedId: Map<String, List<SongItem>>,
        period: MetrofyDaylistPeriod,
        limit: Int = METROFY_DAYLIST_LIMIT,
        nowMs: Long = 0L,
        dayOfWeek: Int = 0,
        isWeekend: Boolean = false,
        clusters: List<List<ArtistScore>> = emptyList(),
        avoidSongIds: Set<String> = emptySet(),
        excludedSongIds: Set<String> = emptySet(),
        playlistNames: Collection<String> = emptyList(),
    ): PlannedMetrofyMix? {
        if (limit <= 0) return null
        val planned =
            MetrofyMixAlgorithms.planDaylistV2(
                profile = profile,
                songsById = songsById,
                relatedBySeedId = relatedBySeedId,
                period = period,
                limit = limit,
                nowMs = nowMs,
                dayOfWeek = dayOfWeek,
                isWeekend = isWeekend,
                clusters = clusters,
                artistPmiCooccurrence = profile.artistPmiCooccurrence,
                daylistVibeArtistScores = profile.daylistPlaylistVibeArtistScores,
                weekendSongScores = profile.daylistWeekendSongScores[period].orEmpty(),
                weekendArtistScores = profile.daylistWeekendArtistScores[period].orEmpty(),
                avoidSongIds = avoidSongIds,
                skippedSongIds = profile.skippedSongIds + excludedSongIds,
                knownTrackSignatures = profile.knownTrackSignatures,
                artistSkipRatio = profile.artistSkipRatio,
                isNoiseTrack = { song -> isLowQualityRecommendationNoise(song) },
                trackSignature = ::normalizedTrackSignature,
            ) ?: return null
        val context =
            MetrofyDaylistDescriptor.inferMood(
                period = period,
                isWeekend = isWeekend,
                playlistNames = playlistNames,
                songs = planned.songs,
            )
        return planned.copy(daylistContext = context)
    }

    fun buildDailyMixes(
        profile: TasteProfile,
        tracksById: Map<String, SongItem>,
        relatedBySeedId: Map<String, List<SongItem>>,
        limitPerMix: Int = METROFY_DAILY_MIX_LIMIT,
        maxMixes: Int = METROFY_MAX_DAILY_MIXES,
        clusters: List<List<ArtistScore>> = emptyList(),
        excludedSongIds: Set<String> = emptySet(),
    ): List<PlannedMetrofyMix> {
        if (limitPerMix <= 0 || maxMixes <= 0) return emptyList()
        val knownSongs =
            (profile.knownSongIds + profile.playedSongIds)
                .mapNotNull(tracksById::get)
                .distinctBy { it.id }
                .filter { song ->
                    song.isRecommendationCandidate() &&
                        song.id !in excludedSongIds &&
                        !isLowQualityRecommendationNoise(song)
                }
        if (knownSongs.isEmpty() && relatedBySeedId.values.all { it.isEmpty() }) return emptyList()

        val resolvedClusters = clusters.ifEmpty { clusterPositiveArtists(profile, maxMixes) }
        val usedSongIds = mutableSetOf<String>()
        val mixes = mutableListOf<PlannedMetrofyMix>()

        val knownTarget =
            (limitPerMix * METROFY_DAILY_MIX_KNOWN_RATIO)
                .roundToInt()
                .coerceIn(1, limitPerMix)
        val relatedTarget = limitPerMix - knownTarget

        resolvedClusters.forEach { cluster ->
            val clusterArtistIds = cluster.map { it.artistId }.toSet()
            val clusterKnown =
                knownSongs
                    .filter { song -> song.recommendationArtistKeys().any { it in clusterArtistIds } }
                    .sortedWith(compareByDescending<SongItem> { profile.songScore(it.id) }.thenBy { it.id })
            val selectedKnown = mutableListOf<SongItem>()
            clusterKnown.forEach { song ->
                if (selectedKnown.size < knownTarget && usedSongIds.add(song.id)) selectedKnown += song
            }
            if (selectedKnown.size < knownTarget) {
                knownSongs
                    .filter { it.id !in usedSongIds }
                    .sortedWith(
                        compareByDescending<SongItem> { song ->
                            clusterAffinityForSong(profile, song, clusterArtistIds) * 3.0 + profile.songScore(song.id)
                        }.thenBy { it.id },
                    ).forEach { song ->
                        if (selectedKnown.size < knownTarget && usedSongIds.add(song.id)) selectedKnown += song
                    }
            }

            val relatedCandidates =
                relatedCandidatesForCluster(
                    profile = profile,
                    clusterArtistIds = clusterArtistIds,
                    seedSongs = clusterKnown.ifEmpty { knownSongs },
                    relatedBySeedId = relatedBySeedId,
                    excludedIds =
                        usedSongIds +
                            profile.knownSongIds +
                            profile.recentlyPlayedSongIds +
                            excludedSongIds,
                )
            val selectedRelated = mutableListOf<SongItem>()
            relatedCandidates.forEach { song ->
                if (selectedRelated.size < relatedTarget && usedSongIds.add(song.id)) selectedRelated += song
            }
            if (selectedKnown.size + selectedRelated.size < limitPerMix) {
                knownSongs
                    .filter { it.id !in usedSongIds }
                    .sortedWith(
                        compareByDescending<SongItem> { song ->
                            clusterAffinityForSong(profile, song, clusterArtistIds) * 3.0 + profile.songScore(song.id)
                        }.thenBy { it.id },
                    ).forEach { song ->
                        if (selectedKnown.size + selectedRelated.size < limitPerMix && usedSongIds.add(song.id)) {
                            selectedKnown += song
                        }
                    }
            }

            val interleaved =
                MetrofyMixAlgorithms.interleaveWithArtistSpacing(
                    known = selectedKnown,
                    fresh = selectedRelated,
                    knownRun = 3,
                    freshRun = 2,
                    maxPerArtist = METROFY_DAILY_MIX_MAX_KNOWN_PER_ARTIST,
                    trackSignature = ::normalizedTrackSignature,
                )
            val songs =
                if (interleaved.size >= (selectedKnown.size + selectedRelated.size).coerceAtMost(limitPerMix)) {
                    interleaved
                } else {
                    val result = interleaved.toMutableList()
                    val selectedIds = result.mapTo(mutableSetOf()) { it.id }
                    val selectedSignatures = result.mapTo(mutableSetOf()) { normalizedTrackSignature(it) }
                    (selectedKnown + selectedRelated).forEach { song ->
                        if (
                            result.size < limitPerMix &&
                            song.id !in selectedIds &&
                            selectedSignatures.add(normalizedTrackSignature(song))
                        ) {
                            selectedIds += song.id
                            result += song
                        }
                    }
                    result
                }
            if (songs.isNotEmpty()) {
                val orderedArtists =
                    cluster.sortedWith(compareByDescending<ArtistScore> { it.score }.thenBy { it.artistId })
                val topArtistNames = orderedArtists.map { it.name }.distinct().take(3)
                mixes +=
                    PlannedMetrofyMix(
                        kind = MetrofyMixKind.DAILY_MIX,
                        index = mixes.size + 1,
                        songs = songs,
                        topArtistNames = topArtistNames,
                    )
            }
        }
        return mixes
    }

    internal fun dailyMixCount(
        artistCount: Int,
        maxMixes: Int,
    ): Int {
        val desired =
            when {
                artistCount >= 18 -> 6
                artistCount >= 14 -> 5
                artistCount >= 10 -> 4
                artistCount >= 7 -> 3
                artistCount >= 4 -> 2
                else -> 1
            }
        return desired.coerceAtMost(maxMixes.coerceAtLeast(1))
    }

    internal fun clusterArtists(
        profile: TasteProfile,
        artists: List<ArtistScore>,
        mixCount: Int,
    ): List<List<ArtistScore>> {
        if (mixCount <= 0) return emptyList()
        return MetrofyMixAlgorithms.clusterArtistsPmiKMedoids(
            artists = artists,
            mixCount = mixCount,
            artistPmiCooccurrence = profile.artistPmiCooccurrence,
            artistCooccurrence = profile.artistCooccurrence,
        )
    }

    private fun clusterAffinityForSong(
        profile: TasteProfile,
        song: SongItem,
        clusterArtistIds: Set<String>,
    ): Double {
        val artistKeys = song.recommendationArtistKeys()
        if (artistKeys.any { it in clusterArtistIds }) return 5.0
        if (clusterArtistIds.isEmpty()) return 0.0
        return artistKeys.maxOfOrNull { key ->
            clusterArtistIds.sumOf { memberId -> profile.cooccurrence(key, memberId) } / clusterArtistIds.size.toDouble()
        } ?: 0.0
    }

    private fun relatedCandidatesForCluster(
        profile: TasteProfile,
        clusterArtistIds: Set<String>,
        seedSongs: List<SongItem>,
        relatedBySeedId: Map<String, List<SongItem>>,
        excludedIds: Set<String>,
    ): List<SongItem> {
        val uniqueSeeds =
            seedSongs
                .sortedWith(compareByDescending<SongItem> { profile.songScore(it.id) }.thenBy { it.id })
                .distinctBy { it.id }
                .take(METROFY_RELATED_SEED_LIMIT)
        val candidates = LinkedHashMap<String, CandidateAccumulator>()
        uniqueSeeds.forEachIndexed { seedRank, seed ->
            val seedAffinity = profile.songScore(seed.id).coerceAtLeast(0.1)
            val seedWeight = seedAffinity / (1.0 + seedRank * 0.25)
            relatedBySeedId[seed.id].orEmpty().forEachIndexed { rank, candidate ->
                if (!candidate.isRecommendationCandidate() || candidate.id == seed.id) return@forEachIndexed
                if (candidate.id in excludedIds || isLowQualityRecommendationNoise(candidate)) {
                    return@forEachIndexed
                }
                val artistKeys = candidate.recommendationArtistKeys()
                val clusterBonus =
                    if (artistKeys.any { it in clusterArtistIds }) {
                        4.0
                    } else {
                        clusterAffinityForSong(profile, candidate, clusterArtistIds) * 1.5
                    }
                val artistAffinity = artistKeys.maxOfOrNull { profile.artistScore(it) } ?: 0.0
                val score = seedWeight * (1.0 / (1.0 + rank * 0.08)) + clusterBonus + artistAffinity * 0.4
                val accumulator = candidates.getOrPut(candidate.id) { CandidateAccumulator(candidate, 0.0) }
                accumulator.score += score
            }
        }
        return candidates.values
            .sortedWith(compareByDescending<CandidateAccumulator> { it.score }.thenBy { it.song.id })
            .map { it.song }
    }
}

private val DEFAULT_ARTIST_RELEASE_LOADER: suspend (String) -> List<SongItem> = ::loadArtistRecentReleases

class MetrofyRecommendationEngine(
    private val radioLoader: suspend (String) -> List<SongItem> = { seedId ->
        GlobalYouTubeRepository.instance.startRadioQueue(seedId).songs
    },
    private val artistReleaseLoader: suspend (String) -> List<SongItem> = DEFAULT_ARTIST_RELEASE_LOADER,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val cacheTtlMs: Long = METROFY_RECOMMENDATION_CACHE_TTL_MS,
    private val timeZone: () -> TimeZone = { TimeZone.currentSystemDefault() },
    private val releaseCandidateLoader: (suspend (String, Int) -> List<MetrofyReleaseCandidate>)? = null,
    private val albumReleaseLoader: (suspend (String, Int) -> List<MetrofyAlbumReleaseCandidate>)? = null,
) {
    private data class CachedRecommendations(
        val database: MusicDatabase,
        val bundle: MetrofyRecommendationBundle,
        val exclusionKey: Pair<Set<String>, Set<String>>,
        val latestHistoryEventId: Long?,
        val latestHistoryTimestampMs: Long?,
    )

    private data class LatestHistoryEvent(
        val eventId: Long?,
        val timestampMs: Long?,
    )

    private data class ReleaseRadarLoadResult(
        val candidatesByArtistId: Map<String, List<MetrofyReleaseCandidate>>,
        val albumsByArtistId: Map<String, List<MetrofyAlbumReleaseCandidate>>,
    )

    private val mutex = Mutex()
    private var cached: CachedRecommendations? = null

    companion object {
        val default: MetrofyRecommendationEngine by lazy { MetrofyRecommendationEngine() }
    }

    suspend fun load(
        database: MusicDatabase,
        forceRefresh: Boolean = false,
    ): MetrofyRecommendationBundle =
        mutex.withLock {
            val now = nowMs()
            val zone = timeZone()
            val currentPeriod = daylistPeriodForTimestamp(now, zone)
            val currentExclusionKey =
                MetrofyTasteExclusions.excludedSongIds() to MetrofyTasteExclusions.excludedPlaylistIds()
            val latestHistory = loadLatestHistoryEvent(database)
            val current = cached
            if (
                !forceRefresh &&
                current != null &&
                current.database === database &&
                current.exclusionKey == currentExclusionKey
            ) {
                val age = now - current.bundle.generatedAtMs
                val sameDaylistPeriod =
                    current.bundle.daylist == null || current.bundle.daylist?.daylistPeriod == currentPeriod
                if (age in 0 until cacheTtlMs.coerceAtLeast(0L) && sameDaylistPeriod) {
                    val historyChanged =
                        current.latestHistoryEventId != latestHistory.eventId ||
                            current.latestHistoryTimestampMs != latestHistory.timestampMs
                    val cooldownElapsed = age >= RECENT_HISTORY_REFRESH_COOLDOWN_MS
                    if (!historyChanged || (current.bundle.hasEnoughData && !cooldownElapsed)) {
                        return@withLock current.bundle
                    }
                }
            }
            val bundle = withContext(Dispatchers.Default) { build(database, now, zone) }
            cached =
                CachedRecommendations(
                    database = database,
                    bundle = bundle,
                    exclusionKey = currentExclusionKey,
                    latestHistoryEventId = latestHistory.eventId,
                    latestHistoryTimestampMs = latestHistory.timestampMs,
                )
            bundle
        }

    private suspend fun loadLatestHistoryEvent(database: MusicDatabase): LatestHistoryEvent {
        val latest =
            database.dao().recommendationEvents(sinceMs = 0L, limit = 1).firstOrNull()
                ?: return LatestHistoryEvent(eventId = null, timestampMs = null)
        return LatestHistoryEvent(
            eventId = latest.id,
            timestampMs = latest.timestamp.toInstant(TimeZone.UTC).toEpochMilliseconds(),
        )
    }

    suspend fun refresh(database: MusicDatabase): MetrofyRecommendationBundle = load(database, forceRefresh = true)

    suspend fun loadNewReleases(
        database: MusicDatabase,
        forceRefresh: Boolean = false,
    ): List<AlbumItem> = load(database, forceRefresh).takeIf { it.hasEnoughData }?.newReleases.orEmpty()

    suspend fun invalidate() {
        mutex.withLock {
            cached = null
        }
    }

    private suspend fun build(
        database: MusicDatabase,
        now: Long,
        zone: TimeZone,
    ): MetrofyRecommendationBundle {
        val dao = database.dao()
        val excludedSongIds = MetrofyTasteExclusions.excludedSongIds()
        val excludedPlaylistIds = MetrofyTasteExclusions.excludedPlaylistIds()
        val playlistEntities = dao.allPlaylists().first()
        val excludedMembershipPlaylistIds =
            excludedPlaylistIds +
                playlistEntities
                    .filter { playlist ->
                        playlist.id in excludedPlaylistIds ||
                            (playlist.browseId != null && playlist.browseId in excludedPlaylistIds)
                    }.map { it.id }
        val playlistMemberships =
            filterTastePlaylistMemberships(
                memberships = dao.recommendationPlaylistMemberships(),
                excludedSongIds = excludedSongIds,
                excludedPlaylistIds = excludedMembershipPlaylistIds,
            )
        val playlistNamesById = filterTastePlaylistNames(playlistEntities, excludedPlaylistIds)
        val songs = dao.allSongs().first().filter { it.id !in excludedSongIds }
        val playlistSongIds = playlistMemberships.mapTo(mutableSetOf()) { it.songId }
        val playlistSongGroups = playlistMemberships.groupBy({ it.playlistId }, { it.songId })
        val savedAlbumIds = dao.bookmarkedAlbumIds().first().toSet()
        val spotifySongIds = database.importTrackMatchDao().spotifyMatchedSongIds().toSet()
        val followedArtists =
            dao.bookmarkedArtistEntities().map { FollowedArtist(artistId = it.id, name = it.name) }
        val songsById = LinkedHashMap<String, SongItem>()
        val tracks =
            songs.map { song ->
                val item = song.toSongItem()
                songsById.putIfAbsent(item.id, item)
                val inSavedAlbum =
                    song.song.albumId in savedAlbumIds || song.albums.any { it.id in savedAlbumIds }
                TasteTrack(
                    song = item,
                    liked = song.song.liked,
                    inLibrary = song.song.inLibrary != null,
                    inPlaylist = song.id in playlistSongIds,
                    inSavedAlbum = inSavedAlbum,
                    importedFromSpotify = song.id in spotifySongIds,
                    likedAtMs =
                        song.song.likedDate
                            ?.toInstant(TimeZone.UTC)
                            ?.toEpochMilliseconds(),
                    inLibraryAtMs =
                        song.song.inLibrary
                            ?.toInstant(TimeZone.UTC)
                            ?.toEpochMilliseconds(),
                )
            }
        val sinceMs = now - METROFY_TASTE_HISTORY_DAYS * METROFY_DAY_MS
        val events =
            dao.recommendationEvents(sinceMs).mapNotNull { event ->
                if (event.songId in excludedSongIds) return@mapNotNull null
                val timestampMs = event.timestamp.toInstant(TimeZone.UTC).toEpochMilliseconds()
                if (timestampMs <= 0L) {
                    null
                } else {
                    TasteEvent(
                        songId = event.songId,
                        timestampMs = timestampMs,
                        playTimeMs = event.playTime,
                        playTimeKnown = event.playTimeKnown,
                    )
                }
            }
        val profile =
            TasteProfiler.profile(
                tracks = tracks,
                followedArtists = followedArtists,
                events = events,
                nowMs = now,
                playlistSongGroups = playlistSongGroups,
                timeZone = zone,
                playlistNamesById = playlistNamesById,
            )
        if ((profile.knownSongIds + profile.playedSongIds).size < METROFY_MIN_PERSONALIZATION_TRACKS) {
            return MetrofyRecommendationBundle(hasEnoughData = false, mixes = emptyList(), generatedAtMs = now)
        }

        val localNow = Instant.fromEpochMilliseconds(now).toLocalDateTime(zone)
        val currentYear = localNow.year
        val isWeekend =
            localNow.dayOfWeek == DayOfWeek.SATURDAY || localNow.dayOfWeek == DayOfWeek.SUNDAY
        val currentPeriod = daylistPeriodForTimestamp(now, zone)
        val clusters = clusterPositiveArtists(profile)

        val (relatedBySeed, releaseRadarLoad) =
            coroutineScope {
                val relatedDeferred =
                    async {
                        loadRelatedBySeed(
                            database = database,
                            profile = profile,
                            songsById = songsById,
                            period = currentPeriod,
                            nowMs = now,
                            clusters = clusters,
                            excludedSongIds = excludedSongIds,
                        )
                    }
                val releasesDeferred = async { loadReleaseRadarData(profile, currentYear, now) }
                relatedDeferred.await() to releasesDeferred.await()
            }
        val releaseCandidates = releaseRadarLoad.candidatesByArtistId
        val newReleases =
            rankPersonalizedNewReleases(
                profile = profile,
                releasesByArtistId = releaseRadarLoad.albumsByArtistId,
                currentYear = currentYear,
                blockSnapshot = BlockedContent.feedSnapshot(),
            )

        val dailyPlans =
            MetrofyRecommendationPlanner.buildDailyMixes(
                profile = profile,
                tracksById = songsById,
                relatedBySeedId = relatedBySeed,
                clusters = clusters,
                excludedSongIds = excludedSongIds,
            )
        val discoverSongs =
            MetrofyRecommendationPlanner.buildDiscoverWeekly(
                profile = profile,
                relatedBySeedId = relatedBySeed,
                limit = METROFY_DISCOVER_WEEKLY_LIMIT,
                maxSongsPerArtist = METROFY_DISCOVER_WEEKLY_MAX_PER_ARTIST,
                nowMs = now,
                clusters = clusters,
                excludedSongIds = excludedSongIds,
            )
        val rankedReleaseRadar =
            rankReleaseRadarTracks(
                profile = profile,
                releasesByArtistId = releaseCandidates,
                knownSignatures = profile.knownTrackSignatures,
                currentYear = currentYear,
                limit = METROFY_RELEASE_RADAR_LIMIT,
                maxSongsPerArtist = METROFY_RELEASE_RADAR_RANK_MAX_PER_ARTIST,
                predicate = { song ->
                    song.isRecommendationCandidate() &&
                        song.id !in excludedSongIds &&
                        normalizedTrackSignature(song) !in profile.knownTrackSignatures &&
                        !isLowQualityRecommendationNoise(song)
                },
            )
        val releaseRadarSongs =
            rankedReleaseRadar.ifEmpty {
                MetrofyRecommendationPlanner.buildReleaseRadar(
                    profile = profile,
                    releasesByArtistId = emptyMap(),
                    relatedBySeedId = relatedBySeed,
                    limit = METROFY_RELEASE_RADAR_LIMIT,
                    maxSongsPerArtist = METROFY_RELEASE_RADAR_RANK_MAX_PER_ARTIST,
                    excludedSongIds = excludedSongIds,
                )
            }
        val onRepeatSongs =
            MetrofyRecommendationPlanner.buildOnRepeat(profile, songsById, METROFY_ON_REPEAT_LIMIT)
        val repeatRewindSongs =
            MetrofyRecommendationPlanner.buildRepeatRewind(profile, songsById, METROFY_REPEAT_REWIND_LIMIT)
        val daylistAvoidSongIds =
            dailyPlans
                .firstOrNull()
                ?.songs
                ?.mapTo(mutableSetOf()) { it.id }
                .orEmpty()
        val daylistPlan =
            MetrofyRecommendationPlanner.buildDaylist(
                profile = profile,
                songsById = songsById,
                relatedBySeedId = relatedBySeed,
                period = currentPeriod,
                limit = METROFY_DAYLIST_LIMIT,
                nowMs = now,
                dayOfWeek = localNow.dayOfWeek.ordinal + 1,
                isWeekend = isWeekend,
                clusters = clusters,
                avoidSongIds = daylistAvoidSongIds,
                excludedSongIds = excludedSongIds,
                playlistNames = playlistNamesById.values,
            )

        val mixes =
            buildList {
                dailyPlans.forEach { plan ->
                    add(
                        MetrofyMix(
                            id = "daily_mix_${plan.index}",
                            kind = plan.kind,
                            index = plan.index,
                            songs = plan.songs,
                            topArtistNames = plan.topArtistNames,
                            generatedAtMs = now,
                        ),
                    )
                }
                if (discoverSongs.isNotEmpty()) {
                    add(
                        MetrofyMix(
                            id = "discover_weekly",
                            kind = MetrofyMixKind.DISCOVER_WEEKLY,
                            index = 0,
                            songs = discoverSongs,
                            topArtistNames = topArtistNamesForSongs(discoverSongs),
                            generatedAtMs = now,
                        ),
                    )
                }
                if (releaseRadarSongs.isNotEmpty()) {
                    add(
                        MetrofyMix(
                            id = "release_radar",
                            kind = MetrofyMixKind.RELEASE_RADAR,
                            index = 0,
                            songs = releaseRadarSongs,
                            topArtistNames = topArtistNamesForSongs(releaseRadarSongs),
                            generatedAtMs = now,
                        ),
                    )
                }
                if (daylistPlan != null && daylistPlan.songs.isNotEmpty()) {
                    add(
                        MetrofyMix(
                            id = "daylist",
                            kind = MetrofyMixKind.DAYLIST,
                            index = 0,
                            songs = daylistPlan.songs,
                            topArtistNames = daylistPlan.topArtistNames,
                            generatedAtMs = now,
                            daylistPeriod = daylistPlan.daylistPeriod,
                            daylistContext = daylistPlan.daylistContext,
                        ),
                    )
                }
                if (onRepeatSongs.isNotEmpty()) {
                    add(
                        MetrofyMix(
                            id = "on_repeat",
                            kind = MetrofyMixKind.ON_REPEAT,
                            index = 0,
                            songs = onRepeatSongs,
                            topArtistNames = topArtistNamesForSongs(onRepeatSongs),
                            generatedAtMs = now,
                        ),
                    )
                }
                if (repeatRewindSongs.isNotEmpty()) {
                    add(
                        MetrofyMix(
                            id = "repeat_rewind",
                            kind = MetrofyMixKind.REPEAT_REWIND,
                            index = 0,
                            songs = repeatRewindSongs,
                            topArtistNames = topArtistNamesForSongs(repeatRewindSongs),
                            generatedAtMs = now,
                        ),
                    )
                }
            }
        return MetrofyRecommendationBundle(
            hasEnoughData = true,
            mixes = mixes,
            generatedAtMs = now,
            newReleases = newReleases,
        )
    }

    private suspend fun loadReleaseRadarData(
        profile: TasteProfile,
        currentYear: Int,
        now: Long,
    ): ReleaseRadarLoadResult {
        val usesDefaultTrackLoader =
            releaseCandidateLoader == null && artistReleaseLoader === DEFAULT_ARTIST_RELEASE_LOADER
        if (usesDefaultTrackLoader && albumReleaseLoader == null) {
            val bundles =
                loadReleaseBundlesParallel(
                    profile = profile,
                    currentYear = currentYear,
                    nowMs = now,
                )
            val candidatesByArtistId = LinkedHashMap<String, List<MetrofyReleaseCandidate>>()
            val albumsByArtistId = LinkedHashMap<String, List<MetrofyAlbumReleaseCandidate>>()
            bundles.forEach { (artistId, bundle) ->
                val tracks =
                    bundle.tracks
                        .filter { it.song.isRecommendationCandidate() }
                        .distinctBy { it.song.id }
                if (tracks.isNotEmpty()) candidatesByArtistId[artistId] = tracks
                val albums = bundle.albums.filter { it.album.id.isNotBlank() }
                if (albums.isNotEmpty()) albumsByArtistId[artistId] = albums
            }
            return ReleaseRadarLoadResult(candidatesByArtistId, albumsByArtistId)
        }

        val candidatesByArtistId = loadReleaseRadarCandidates(profile, currentYear, now)
        val albumsByArtistId =
            albumReleaseLoader
                ?.let { loader -> loadAlbumReleaseCandidates(profile, currentYear, now, loader) }
                .orEmpty()
        return ReleaseRadarLoadResult(candidatesByArtistId, albumsByArtistId)
    }

    private suspend fun loadAlbumReleaseCandidates(
        profile: TasteProfile,
        currentYear: Int,
        now: Long,
        loader: suspend (String, Int) -> List<MetrofyAlbumReleaseCandidate>,
    ): Map<String, List<MetrofyAlbumReleaseCandidate>> {
        val bundles =
            loadReleaseBundlesParallel(
                profile = profile,
                currentYear = currentYear,
                bundleLoader = { artistId, year, _ ->
                    MetrofyArtistReleaseBundle(
                        albums = loader(artistId, year).filter { it.album.id.isNotBlank() },
                    )
                },
                nowMs = now,
            )
        return bundles
            .mapValues { (_, bundle) -> bundle.albums }
            .filterValues { it.isNotEmpty() }
    }

    private suspend fun loadReleaseRadarCandidates(
        profile: TasteProfile,
        currentYear: Int,
        now: Long,
    ): Map<String, List<MetrofyReleaseCandidate>> {
        val loader: suspend (String, Int) -> List<MetrofyReleaseCandidate> =
            releaseCandidateLoader ?: { artistId, year ->
                if (artistReleaseLoader === DEFAULT_ARTIST_RELEASE_LOADER) {
                    fetchArtistGenuineRecentReleases(artistId, year)
                } else {
                    val songs =
                        try {
                            artistReleaseLoader(artistId)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            emptyList()
                        }
                    fromSongListFallback(mapOf(artistId to songs), year)[artistId].orEmpty()
                }
            }
        return loadReleaseRadarCandidatesParallel(
            profile = profile,
            currentYear = currentYear,
            releaseLoader = loader,
            nowMs = now,
        )
    }

    private suspend fun loadRelatedBySeed(
        database: MusicDatabase,
        profile: TasteProfile,
        songsById: Map<String, SongItem>,
        period: MetrofyDaylistPeriod,
        nowMs: Long,
        clusters: List<List<ArtistScore>>,
        excludedSongIds: Set<String>,
    ): Map<String, List<SongItem>> {
        val seeds =
            profile.songScores.entries
                .filter { it.value > 0.0 }
                .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
                .mapNotNull { entry ->
                    songsById[entry.key]?.takeIf { song ->
                        song.isUsableRadioSeed() && !isLowQualityRecommendationNoise(song)
                    }
                }.distinctBy { it.id }
        if (seeds.isEmpty()) return emptyMap()

        val relatedBySeed = LinkedHashMap<String, List<SongItem>>()
        seeds.take(METROFY_RELATED_SEED_LIMIT).forEach { seed ->
            val related =
                try {
                    database.dao().relatedSongs(seed.id).map { it.toSongItem() }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    emptyList()
                }
            val filtered =
                related
                    .filter { song ->
                        song.isRecommendationCandidate() &&
                            song.id != seed.id &&
                            song.id !in excludedSongIds &&
                            !isLowQualityRecommendationNoise(song)
                    }.distinctBy { it.id }
            if (filtered.isNotEmpty()) relatedBySeed[seed.id] = filtered
        }

        val radioSeeds =
            MetrofyMixAlgorithms.selectClusterAwareRadioSeeds(
                profile = profile,
                songsById = songsById,
                period = period,
                nowMs = nowMs,
                clusters = clusters,
                maxSeeds = METROFY_MAX_RADIO_SEEDS,
                artistPmiCooccurrence = profile.artistPmiCooccurrence,
                daylistVibeArtistScores = profile.daylistPlaylistVibeArtistScores,
                skippedSongIds = profile.skippedSongIds + excludedSongIds,
                isNoiseTrack = { song -> isLowQualityRecommendationNoise(song) },
            )
        val semaphore = Semaphore(METROFY_RADIO_CONCURRENCY)
        val radioResults =
            coroutineScope {
                radioSeeds
                    .map { seed ->
                        async {
                            if (!PlaybackNetworkStateStore.current.connected) return@async emptyList()
                            try {
                                semaphore.withPermit {
                                    val fetched =
                                        withTimeoutOrNull(METROFY_RADIO_SEED_TIMEOUT_MS) {
                                            radioLoader(seed.id)
                                        }.orEmpty()
                                    val filtered =
                                        fetched
                                            .filter { song ->
                                                song.isRecommendationCandidate() &&
                                                    song.id != seed.id &&
                                                    song.id !in excludedSongIds &&
                                                    !isLowQualityRecommendationNoise(song)
                                            }.distinctBy { it.id }
                                    if (filtered.isNotEmpty()) {
                                        persistRelatedSongs(database, seed.id, filtered)
                                    }
                                    filtered
                                }
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                emptyList()
                            }
                        }
                    }.awaitAll()
            }
        radioSeeds.forEachIndexed { index, seed ->
            val combined =
                (relatedBySeed[seed.id].orEmpty() + radioResults[index])
                    .filter { song ->
                        song.id !in excludedSongIds && !isLowQualityRecommendationNoise(song)
                    }.distinctBy { it.id }
            if (combined.isNotEmpty()) relatedBySeed[seed.id] = combined
        }
        return relatedBySeed
    }

    private suspend fun persistRelatedSongs(
        database: MusicDatabase,
        seedId: String,
        songs: List<SongItem>,
    ) {
        runCatching {
            database.recordRelatedSongs(seedId) { songs }
        }.onFailure { error ->
            if (error is CancellationException) throw error
        }
    }
}

private suspend fun loadArtistRecentReleases(channelId: String): List<SongItem> {
    if (!PlaybackNetworkStateStore.current.connected) return emptyList()
    val repository = GlobalYouTubeRepository.instance
    val page = repository.getArtist(channelId)
    if (page.sections.isEmpty()) return emptyList()

    val videoSections = page.videoSections
    val librarySection = page.librarySection
    val albumCandidates =
        page.sections.entries
            .filter { (title, _) -> title != librarySection && title !in videoSections }
            .flatMap { (_, items) -> items.filterIsInstance<AlbumItem>() }
            .distinctBy { it.id }
            .sortedWith(
                compareByDescending<AlbumItem> { it.isNew }
                    .thenByDescending { it.year?.trim()?.toIntOrNull() ?: 0 },
            )

    val latestAlbumSongs =
        albumCandidates
            .firstOrNull()
            ?.let { album ->
                try {
                    repository
                        .getAlbum(album.id, loadAllPages = false)
                        ?.songs
                        .orEmpty()
                        .take(4)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    emptyList()
                }
            }.orEmpty()

    val directSongs =
        page.sections.entries
            .filter { (title, _) -> title != librarySection && title !in videoSections }
            .sortedByDescending { (title, _) -> title == page.topTracksSection }
            .flatMap { (_, items) -> items.filterIsInstance<SongItem>() }

    return (latestAlbumSongs + directSongs)
        .filter { it.isRecommendationCandidate() }
        .distinctBy { it.id }
        .take(8)
}

suspend fun saveMetrofyMixAsPlaylist(
    database: MusicDatabase,
    mix: MetrofyMix,
    playlistName: String,
): Result<String> =
    try {
        require(mix.songs.isNotEmpty())
        val normalizedName = playlistName.trim()
        require(normalizedName.isNotEmpty())
        val entity = PlaylistEntity(name = normalizedName, isLocal = true)
        database.useWriterConnection { connection ->
            connection.immediateTransaction {
                val dao = database.dao()
                dao.insert(entity)
                var position = dao.nextPlaylistPosition(entity.id)
                dao.upsertHistorySongs(mix.songs)
                mix.songs.forEach { song ->
                    dao.insert(
                        PlaylistSongMap(
                            playlistId = entity.id,
                            songId = song.id,
                            position = position++,
                            setVideoId = null,
                            pendingAccountKey = null,
                        ),
                    )
                }
                dao.update(
                    entity.copy(
                        remoteSongCount = mix.songs.size,
                        lastUpdateTime = Clock.System.now().toLocalDateTime(TimeZone.UTC),
                    ),
                )
            }
        }
        PlaylistChanges.notifyChanged(entity.id)
        Result.success(entity.id)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Result.failure(error)
    }

/**
 * Picks playable, deduplicated recommendation candidates from the existing Metro.fy mixes.
 * The queue can return to the normal mode at any time because nothing here edits playlists.
 */
fun MetrofyRecommendationBundle.smartShuffleCandidates(
    excludedSongIds: Set<String>,
    limit: Int = 30,
): List<SongItem> {
    if (!hasEnoughData || limit <= 0 || mixes.isEmpty()) return emptyList()
    val priority =
        listOf(
            MetrofyMixKind.DISCOVER_WEEKLY,
            MetrofyMixKind.DAILY_MIX,
            MetrofyMixKind.DAYLIST,
            MetrofyMixKind.RELEASE_RADAR,
            MetrofyMixKind.REPEAT_REWIND,
            MetrofyMixKind.ON_REPEAT,
        )
    val result = ArrayList<SongItem>(limit)
    val seen = excludedSongIds.toMutableSet()
    for (kind in priority) {
        for (mix in mixes.filter { it.kind == kind }) {
            for (song in mix.songs) {
                if (result.size >= limit) return result
                val id = song.id
                if (id.isBlank() || id in seen) continue
                if (song.isUnavailable || song.isPodcast || song.isNonMusicalVideo || song.isLocal) continue
                if (BlockedContent.isBlocked(song)) continue
                seen += id
                result += song
            }
        }
    }
    return result
}
