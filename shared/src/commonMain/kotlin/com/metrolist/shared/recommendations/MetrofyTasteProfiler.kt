/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.recommendations

import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.time.Instant

internal const val METROFY_DAY_MS = 24L * 60L * 60L * 1000L

data class TasteEvent(
    val songId: String,
    val timestampMs: Long,
    val playTimeMs: Long,
    val playTimeKnown: Boolean = true,
)

data class TasteTrack(
    val song: SongItem,
    val liked: Boolean = false,
    val inLibrary: Boolean = false,
    val inPlaylist: Boolean = false,
    val inSavedAlbum: Boolean = false,
    val importedFromSpotify: Boolean = false,
    val likedAtMs: Long? = null,
    val inLibraryAtMs: Long? = null,
)

data class FollowedArtist(
    val artistId: String,
    val name: String,
)

data class ArtistScore(
    val artistId: String,
    val name: String,
    val score: Double,
)

data class TasteProfile(
    val songScores: Map<String, Double>,
    val repetitionScores: Map<String, Double>,
    val repeatRewindScores: Map<String, Double> = emptyMap(),
    val artistScores: Map<String, Double>,
    val artistNames: Map<String, String>,
    val likedSongIds: Set<String>,
    val librarySongIds: Set<String>,
    val playlistSongIds: Set<String>,
    val importedSpotifySongIds: Set<String>,
    val recentlyPlayedSongIds: Set<String>,
    val playedSongIds: Set<String>,
    val followedArtistIds: Set<String>,
    val artistCooccurrence: Map<Pair<String, String>, Double>,
    val daylistSongScores: Map<MetrofyDaylistPeriod, Map<String, Double>> = emptyMap(),
    val daylistArtistScores: Map<MetrofyDaylistPeriod, Map<String, Double>> = emptyMap(),
    val knownTrackSignatures: Set<String> = emptySet(),
    val skippedSongIds: Set<String> = emptySet(),
    val artistSkipRatio: Map<String, Double> = emptyMap(),
    val artistPmiCooccurrence: Map<Pair<String, String>, Double> = emptyMap(),
    val playlistMembershipCounts: Map<String, Int> = emptyMap(),
    val daylistWeekendSongScores: Map<MetrofyDaylistPeriod, Map<String, Double>> = emptyMap(),
    val daylistWeekendArtistScores: Map<MetrofyDaylistPeriod, Map<String, Double>> = emptyMap(),
    val daylistPlaylistVibeArtistScores: Map<MetrofyDaylistPeriod, Map<String, Double>> = emptyMap(),
    val coreArtistIds: Set<String> = emptySet(),
    val songFreshnessTieBreaker: Map<String, Double> = emptyMap(),
) {
    val knownSongIds: Set<String>
        get() = likedSongIds + librarySongIds + playlistSongIds

    val topArtists: List<ArtistScore>
        get() =
            artistScores.entries
                .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
                .map { entry ->
                    ArtistScore(
                        artistId = entry.key,
                        name = artistNames[entry.key] ?: entry.key,
                        score = entry.value,
                    )
                }

    fun songScore(songId: String): Double = songScores[songId] ?: 0.0

    fun artistScore(artistId: String): Double = artistScores[artistId] ?: 0.0

    fun cooccurrence(
        firstArtistId: String,
        secondArtistId: String,
    ): Double = artistCooccurrence[cooccurrenceKey(firstArtistId, secondArtistId)] ?: 0.0

    fun pmiCooccurrence(
        firstArtistId: String,
        secondArtistId: String,
    ): Double = artistPmiCooccurrence[cooccurrenceKey(firstArtistId, secondArtistId)] ?: 0.0

    fun daylistSongScore(
        period: MetrofyDaylistPeriod,
        songId: String,
    ): Double = daylistSongScores[period]?.get(songId) ?: 0.0

    fun daylistArtistScore(
        period: MetrofyDaylistPeriod,
        artistId: String,
    ): Double = daylistArtistScores[period]?.get(artistId) ?: 0.0

    fun daylistWeekendSongScore(
        period: MetrofyDaylistPeriod,
        songId: String,
    ): Double = daylistWeekendSongScores[period]?.get(songId) ?: 0.0

    fun daylistWeekendArtistScore(
        period: MetrofyDaylistPeriod,
        artistId: String,
    ): Double = daylistWeekendArtistScores[period]?.get(artistId) ?: 0.0

    fun daylistPlaylistVibeArtistScore(
        period: MetrofyDaylistPeriod,
        artistId: String,
    ): Double = daylistPlaylistVibeArtistScores[period]?.get(artistId) ?: 0.0

    fun freshnessTieBreaker(songId: String): Double = songFreshnessTieBreaker[songId] ?: 0.0
}

internal fun tasteArtistKey(artist: ArtistTiny): String = artist.id?.takeIf(String::isNotBlank) ?: "name:${artist.name.trim().lowercase()}"

internal fun cooccurrenceKey(
    first: String,
    second: String,
): Pair<String, String> = if (first <= second) first to second else second to first

fun daylistPeriodForHour(hour: Int): MetrofyDaylistPeriod =
    when (hour) {
        in 5..11 -> MetrofyDaylistPeriod.MORNING
        in 12..17 -> MetrofyDaylistPeriod.AFTERNOON
        in 18..22 -> MetrofyDaylistPeriod.EVENING
        else -> MetrofyDaylistPeriod.LATE_NIGHT
    }

fun spilloverDaylistPeriodForHour(hour: Int): MetrofyDaylistPeriod? =
    when (hour) {
        4 -> MetrofyDaylistPeriod.MORNING
        5 -> MetrofyDaylistPeriod.LATE_NIGHT
        11 -> MetrofyDaylistPeriod.AFTERNOON
        12 -> MetrofyDaylistPeriod.MORNING
        17 -> MetrofyDaylistPeriod.EVENING
        18 -> MetrofyDaylistPeriod.AFTERNOON
        22 -> MetrofyDaylistPeriod.LATE_NIGHT
        23 -> MetrofyDaylistPeriod.EVENING
        else -> null
    }

fun daylistPeriodForTimestamp(
    timestampMs: Long,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
): MetrofyDaylistPeriod {
    val hour = Instant.fromEpochMilliseconds(timestampMs).toLocalDateTime(timeZone).hour
    return daylistPeriodForHour(hour)
}

object TasteProfiler {
    const val RECENCY_HALF_LIFE_DAYS = 21.0
    const val SHORT_TERM_RECENCY_HALF_LIFE_DAYS = 3.0
    const val SHORT_TERM_RECENCY_BONUS = 1.25
    const val RECENT_REPETITION_HALF_LIFE_DAYS = 14.0
    const val DAYLIST_HALF_LIFE_DAYS = 45.0
    const val REPEAT_REWIND_HALF_LIFE_DAYS = 90.0
    const val FRESHNESS_HALF_LIFE_DAYS = 180.0
    const val REPETITION_WINDOW_DAYS = 30
    const val REPEAT_REWIND_SILENCE_DAYS = 21

    const val SKIP_RATIO = 0.15
    const val PARTIAL_PLAY_RATIO = 0.40
    const val COMPLETE_PLAY_RATIO = 0.75

    const val SKIP_WEIGHT = -0.75
    const val PARTIAL_PLAY_WEIGHT = 0.20
    const val ALMOST_COMPLETE_PLAY_WEIGHT = 0.60
    const val COMPLETE_PLAY_WEIGHT = 1.0
    const val UNKNOWN_PLAY_WEIGHT = 0.50
    const val REPETITION_BURST_BONUS = 0.30

    const val LIKED_SONG_WEIGHT = 4.0
    const val LIBRARY_SONG_WEIGHT = 2.0
    const val SAVED_ALBUM_SONG_WEIGHT = 1.5
    const val PLAYLIST_SONG_WEIGHT = 1.25
    const val SPOTIFY_IMPORT_WEIGHT = 0.75
    const val FOLLOWED_ARTIST_WEIGHT = 4.0

    const val SHARED_TRACK_COOCCURRENCE_WEIGHT = 2.0
    const val PLAYLIST_COOCCURRENCE_BASE_WEIGHT = 2.5
    const val SESSION_COOCCURRENCE_WEIGHT = 0.75

    const val MULTI_PLAYLIST_BONUS = 0.45
    const val MULTI_PLAYLIST_BONUS_CAP = 4
    const val LIKED_RECENCY_TIE_BREAKER = 0.05
    const val LIBRARY_RECENCY_TIE_BREAKER = 0.03
    const val DAYLIST_BOUNDARY_SPILLOVER = 0.25

    private const val REPETITION_WINDOW_MS = REPETITION_WINDOW_DAYS * METROFY_DAY_MS
    private const val REPEAT_REWIND_SILENCE_MS = REPEAT_REWIND_SILENCE_DAYS * METROFY_DAY_MS
    private const val SESSION_WINDOW_MS = 30L * 60L * 1000L
    private const val MAX_COOCCURRENCE_ARTISTS_PER_PLAYLIST = 40
    private const val MAX_CORE_ARTISTS = 24

    fun eventWeight(
        playTimeMs: Long,
        durationSeconds: Long?,
        playTimeKnown: Boolean = true,
    ): Double {
        if (!playTimeKnown) return UNKNOWN_PLAY_WEIGHT
        if (playTimeMs <= 0) return SKIP_WEIGHT
        val durationMs = durationSeconds?.takeIf { it > 0 }?.times(1000L) ?: return UNKNOWN_PLAY_WEIGHT
        val ratio = playTimeMs.toDouble() / durationMs.toDouble()
        return when {
            ratio < SKIP_RATIO -> SKIP_WEIGHT
            ratio < PARTIAL_PLAY_RATIO -> PARTIAL_PLAY_WEIGHT
            ratio < COMPLETE_PLAY_RATIO -> ALMOST_COMPLETE_PLAY_WEIGHT
            else -> COMPLETE_PLAY_WEIGHT
        }
    }

    fun recencyDecay(
        ageMs: Long,
        halfLifeDays: Double = RECENCY_HALF_LIFE_DAYS,
    ): Double {
        if (ageMs <= 0L || halfLifeDays <= 0.0) return 1.0
        val ageDays = ageMs.toDouble() / METROFY_DAY_MS.toDouble()
        return 0.5.pow(ageDays / halfLifeDays)
    }

    fun profile(
        tracks: List<TasteTrack>,
        followedArtists: List<FollowedArtist> = emptyList(),
        events: List<TasteEvent> = emptyList(),
        nowMs: Long,
        playlistSongGroups: Map<String, List<String>> = emptyMap(),
        timeZone: TimeZone = TimeZone.currentSystemDefault(),
        playlistNamesById: Map<String, String> = emptyMap(),
    ): TasteProfile {
        val trackById = LinkedHashMap<String, TasteTrack>()
        val artistKeysBySongId = HashMap<String, List<String>>()
        val artistNames = mutableMapOf<String, String>()
        tracks.forEach { track ->
            val songId = track.song.id
            if (songId.isBlank() || trackById.containsKey(songId)) return@forEach
            trackById[songId] = track
            artistKeysBySongId[songId] =
                track.song.artists
                    .map { artist ->
                        val key = tasteArtistKey(artist)
                        if (artist.name.isNotBlank()) artistNames.putIfAbsent(key, artist.name)
                        key
                    }.distinct()
        }

        val playlistSongIds = mutableSetOf<String>()
        val playlistMembershipCounts = mutableMapOf<String, Int>()
        playlistSongGroups.values.forEach { ids ->
            ids.distinct().forEach { songId ->
                if (songId in trackById) {
                    playlistSongIds += songId
                    playlistMembershipCounts[songId] = (playlistMembershipCounts[songId] ?: 0) + 1
                }
            }
        }

        val eventScoreBySong = mutableMapOf<String, Double>()
        val repetitionBySong = mutableMapOf<String, Double>()
        val historicAffinityBySong = mutableMapOf<String, Double>()
        val lastPlayedAtBySong = mutableMapOf<String, Long>()
        val playedSongIds = mutableSetOf<String>()
        val recentlyPlayedSongIds = mutableSetOf<String>()
        val skipCountBySong = mutableMapOf<String, Int>()
        val fullPlayCountBySong = mutableMapOf<String, Int>()
        val artistEventCounts = mutableMapOf<String, Int>()
        val artistSkipCounts = mutableMapOf<String, Int>()
        val daylistSongScores =
            MetrofyDaylistPeriod.entries.associateWith { mutableMapOf<String, Double>() }
        val daylistArtistScores =
            MetrofyDaylistPeriod.entries.associateWith { mutableMapOf<String, Double>() }
        val daylistWeekendSongScores =
            MetrofyDaylistPeriod.entries.associateWith { mutableMapOf<String, Double>() }
        val daylistWeekendArtistScores =
            MetrofyDaylistPeriod.entries.associateWith { mutableMapOf<String, Double>() }
        val positiveEventsBySong = mutableMapOf<String, MutableList<Long>>()
        val positiveTimeline = mutableListOf<Pair<Long, String>>()

        events.forEach { event ->
            if (event.songId.isBlank()) return@forEach
            val durationSeconds = trackById[event.songId]?.song?.duration
            val weight = eventWeight(event.playTimeMs, durationSeconds, event.playTimeKnown)
            val ageMs = (nowMs - event.timestampMs).coerceAtLeast(0L)
            val shortTermBonus =
                if (weight > 0.0) {
                    SHORT_TERM_RECENCY_BONUS * recencyDecay(ageMs, SHORT_TERM_RECENCY_HALF_LIFE_DAYS)
                } else {
                    0.0
                }
            val decayed = weight * recencyDecay(ageMs, RECENCY_HALF_LIFE_DAYS) + shortTermBonus
            eventScoreBySong[event.songId] = (eventScoreBySong[event.songId] ?: 0.0) + decayed
            playedSongIds += event.songId

            if (weight < 0.0) {
                skipCountBySong[event.songId] = (skipCountBySong[event.songId] ?: 0) + 1
            } else if (weight >= COMPLETE_PLAY_WEIGHT) {
                fullPlayCountBySong[event.songId] = (fullPlayCountBySong[event.songId] ?: 0) + 1
            }

            val previousLastPlayed = lastPlayedAtBySong[event.songId]
            if (previousLastPlayed == null || event.timestampMs > previousLastPlayed) {
                lastPlayedAtBySong[event.songId] = event.timestampMs
            }

            if (ageMs <= REPETITION_WINDOW_MS) {
                recentlyPlayedSongIds += event.songId
                val repetition = weight * recencyDecay(ageMs, RECENT_REPETITION_HALF_LIFE_DAYS)
                repetitionBySong[event.songId] = (repetitionBySong[event.songId] ?: 0.0) + repetition
            }

            if (ageMs >= REPEAT_REWIND_SILENCE_MS) {
                val historicAge = ageMs - REPEAT_REWIND_SILENCE_MS
                val historicContribution = weight * recencyDecay(historicAge, REPEAT_REWIND_HALF_LIFE_DAYS)
                historicAffinityBySong[event.songId] =
                    (historicAffinityBySong[event.songId] ?: 0.0) + historicContribution
            }

            val localDateTime = Instant.fromEpochMilliseconds(event.timestampMs).toLocalDateTime(timeZone)
            val hour = localDateTime.hour
            val isWeekend =
                localDateTime.dayOfWeek == DayOfWeek.SATURDAY ||
                    localDateTime.dayOfWeek == DayOfWeek.SUNDAY
            val period = daylistPeriodForHour(hour)
            val periodWeight = weight * recencyDecay(ageMs, DAYLIST_HALF_LIFE_DAYS)
            val attributions = mutableListOf(period to periodWeight)
            spilloverDaylistPeriodForHour(hour)?.let { adjacent ->
                attributions += adjacent to periodWeight * DAYLIST_BOUNDARY_SPILLOVER
            }
            val songArtists = artistKeysBySongId[event.songId].orEmpty()
            attributions.forEach { (attributedPeriod, attributedWeight) ->
                val periodSongs = daylistSongScores.getValue(attributedPeriod)
                periodSongs[event.songId] = (periodSongs[event.songId] ?: 0.0) + attributedWeight
                if (isWeekend) {
                    val weekendSongs = daylistWeekendSongScores.getValue(attributedPeriod)
                    weekendSongs[event.songId] = (weekendSongs[event.songId] ?: 0.0) + attributedWeight
                }
                if (songArtists.isNotEmpty()) {
                    val periodArtists = daylistArtistScores.getValue(attributedPeriod)
                    val artistShare = attributedWeight / songArtists.size
                    songArtists.forEach { key ->
                        periodArtists[key] = (periodArtists[key] ?: 0.0) + artistShare
                    }
                    if (isWeekend) {
                        val weekendArtists = daylistWeekendArtistScores.getValue(attributedPeriod)
                        songArtists.forEach { key ->
                            weekendArtists[key] = (weekendArtists[key] ?: 0.0) + artistShare
                        }
                    }
                }
            }
            if (songArtists.isNotEmpty()) {
                val isSkip = weight < 0.0
                songArtists.forEach { key ->
                    artistEventCounts[key] = (artistEventCounts[key] ?: 0) + 1
                    if (isSkip) {
                        artistSkipCounts[key] = (artistSkipCounts[key] ?: 0) + 1
                    }
                }
            }

            if (weight > 0.0) {
                positiveEventsBySong.getOrPut(event.songId) { mutableListOf() }.add(event.timestampMs)
                positiveTimeline += event.timestampMs to event.songId
            }
        }

        // Reward short-term repetition bursts (e.g. replaying a favorite multiple times within 24h).
        positiveEventsBySong.forEach { (songId, timestamps) ->
            if (timestamps.size < 2) return@forEach
            timestamps.sort()
            for (index in 1 until timestamps.size) {
                val gapMs = timestamps[index] - timestamps[index - 1]
                val ageMs = (nowMs - timestamps[index]).coerceAtLeast(0L)
                if (gapMs in 0L..METROFY_DAY_MS) {
                    val burst = REPETITION_BURST_BONUS * recencyDecay(ageMs, RECENCY_HALF_LIFE_DAYS)
                    eventScoreBySong[songId] = (eventScoreBySong[songId] ?: 0.0) + burst
                    if (ageMs <= REPETITION_WINDOW_MS) {
                        val repBurst = REPETITION_BURST_BONUS * recencyDecay(ageMs, RECENT_REPETITION_HALF_LIFE_DAYS)
                        repetitionBySong[songId] = (repetitionBySong[songId] ?: 0.0) + repBurst
                    }
                }
            }
        }

        val skippedSongIds = mutableSetOf<String>()
        eventScoreBySong.forEach { (songId, score) ->
            if (score < 0.0) skippedSongIds += songId
        }
        skipCountBySong.forEach { (songId, skipCount) ->
            if (skipCount >= 2 && (fullPlayCountBySong[songId] ?: 0) == 0) {
                skippedSongIds += songId
            }
        }

        val artistSkipRatio = mutableMapOf<String, Double>()
        artistEventCounts.forEach { (artistKey, totalEvents) ->
            if (totalEvents > 0) {
                artistSkipRatio[artistKey] =
                    (artistSkipCounts[artistKey] ?: 0).toDouble() / totalEvents.toDouble()
            }
        }

        val songScores = mutableMapOf<String, Double>()
        val repeatRewindScores = mutableMapOf<String, Double>()
        val artistScores = mutableMapOf<String, Double>()
        val artistCooccurrence = mutableMapOf<Pair<String, String>, Double>()
        val songFreshnessTieBreaker = mutableMapOf<String, Double>()
        val likedSongIds = mutableSetOf<String>()
        val librarySongIds = mutableSetOf<String>()
        val importedSpotifySongIds = mutableSetOf<String>()

        trackById.values.forEach { track ->
            val songId = track.song.id
            if (track.liked) likedSongIds += songId
            if (track.inLibrary) librarySongIds += songId
            if (track.inPlaylist) playlistSongIds += songId
            if (track.importedFromSpotify) importedSpotifySongIds += songId

            val effectiveTrack =
                if (!track.inPlaylist && songId in playlistSongIds) track.copy(inPlaylist = true) else track
            val playlistCount = playlistMembershipCounts[songId] ?: 0
            val playlistBonus =
                if (playlistCount > 1) {
                    MULTI_PLAYLIST_BONUS * minOf(playlistCount - 1, MULTI_PLAYLIST_BONUS_CAP).toDouble()
                } else {
                    0.0
                }
            val likedRecencyTie =
                track.likedAtMs?.let { likedAtMs ->
                    recencyDecay((nowMs - likedAtMs).coerceAtLeast(0L), FRESHNESS_HALF_LIFE_DAYS) *
                        LIKED_RECENCY_TIE_BREAKER
                } ?: 0.0
            val libraryRecencyTie =
                track.inLibraryAtMs?.let { inLibraryAtMs ->
                    recencyDecay((nowMs - inLibraryAtMs).coerceAtLeast(0L), FRESHNESS_HALF_LIFE_DAYS) *
                        LIBRARY_RECENCY_TIE_BREAKER
                } ?: 0.0
            val freshnessRecencyTimestamp = listOfNotNull(track.likedAtMs, track.inLibraryAtMs).maxOrNull()
            val freshnessRecency =
                freshnessRecencyTimestamp?.let { timestamp ->
                    recencyDecay((nowMs - timestamp).coerceAtLeast(0L), FRESHNESS_HALF_LIFE_DAYS)
                } ?: 0.0
            val freshnessMembership = minOf(playlistCount, 8).toDouble() / 8.0
            songFreshnessTieBreaker[songId] =
                0.55 * freshnessMembership +
                0.35 * freshnessRecency +
                0.10 * playlistBonus.coerceAtMost(1.0)
            val totalScore =
                (eventScoreBySong[songId] ?: 0.0) +
                    librarySignalWeight(effectiveTrack) +
                    playlistBonus +
                    likedRecencyTie +
                    libraryRecencyTie
            songScores[songId] = totalScore

            val artistKeys = artistKeysBySongId[songId].orEmpty()
            if (artistKeys.isNotEmpty()) {
                val share = totalScore / artistKeys.size
                artistKeys.forEach { key -> artistScores[key] = (artistScores[key] ?: 0.0) + share }
                for (firstIndex in artistKeys.indices) {
                    for (secondIndex in firstIndex + 1 until artistKeys.size) {
                        val pair = cooccurrenceKey(artistKeys[firstIndex], artistKeys[secondIndex])
                        artistCooccurrence[pair] = (artistCooccurrence[pair] ?: 0.0) + SHARED_TRACK_COOCCURRENCE_WEIGHT
                    }
                }
            }

            val lastPlayedAt = lastPlayedAtBySong[songId]
            val silentLongEnough = lastPlayedAt == null || (nowMs - lastPlayedAt) >= REPEAT_REWIND_SILENCE_MS
            if (silentLongEnough && totalScore > 0.0) {
                val historicPlay = historicAffinityBySong[songId] ?: 0.0
                val oldLikeBonus =
                    if (effectiveTrack.liked &&
                        (effectiveTrack.likedAtMs == null || nowMs - effectiveTrack.likedAtMs >= REPEAT_REWIND_SILENCE_MS)
                    ) {
                        2.5
                    } else {
                        0.0
                    }
                val oldSavedBonus =
                    if ((effectiveTrack.inLibrary || effectiveTrack.importedFromSpotify || effectiveTrack.inSavedAlbum) &&
                        (
                            effectiveTrack.inLibraryAtMs == null ||
                                nowMs - effectiveTrack.inLibraryAtMs >= REPEAT_REWIND_SILENCE_MS
                        )
                    ) {
                        1.0
                    } else {
                        0.0
                    }
                val rewindScore =
                    when {
                        historicPlay > 0.0 -> historicPlay * 2.0 + oldLikeBonus + oldSavedBonus
                        oldLikeBonus > 0.0 -> oldLikeBonus + oldSavedBonus * 0.5
                        else -> 0.0
                    }
                if (rewindScore > 0.0) {
                    repeatRewindScores[songId] = rewindScore
                }
            }
        }

        val knownTrackSignatures = mutableSetOf<String>()
        trackById.values.forEach { track ->
            val songId = track.song.id
            val isKnown =
                track.liked ||
                    track.inLibrary ||
                    track.inSavedAlbum ||
                    track.inPlaylist ||
                    track.importedFromSpotify ||
                    songId in playlistSongIds ||
                    songId in recentlyPlayedSongIds
            if (!isKnown) return@forEach
            val signature = normalizedTrackSignature(track.song)
            if (signature.isNotBlank()) knownTrackSignatures += signature
        }

        // Playlist cooccurrence graph: artists coexisting in the same playlists define style/mood clusters.
        // Tight playlists carry more genre signal than huge dumps, so weight by IDF-like playlist size.
        playlistSongGroups.values.forEach { songIds ->
            val distinctSongIds = songIds.distinct()
            val playlistSize = distinctSongIds.size
            val artistCounts = LinkedHashMap<String, Int>()
            distinctSongIds.forEach { songId ->
                artistKeysBySongId[songId].orEmpty().forEach { artistKey ->
                    artistCounts[artistKey] = (artistCounts[artistKey] ?: 0) + 1
                }
            }
            if (artistCounts.size < 2) return@forEach
            val rankedArtists =
                artistCounts.entries
                    .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                    .take(MAX_COOCCURRENCE_ARTISTS_PER_PLAYLIST)
            val normalization = sqrt(rankedArtists.size.toDouble())
            val playlistIdfWeight = 1.0 / ln(playlistSize + 2.0)
            for (firstIndex in rankedArtists.indices) {
                val first = rankedArtists[firstIndex]
                for (secondIndex in firstIndex + 1 until rankedArtists.size) {
                    val second = rankedArtists[secondIndex]
                    val pairStrength = minOf(first.value, second.value).coerceAtMost(3).toDouble()
                    val weight =
                        PLAYLIST_COOCCURRENCE_BASE_WEIGHT * playlistIdfWeight * pairStrength / normalization
                    val pair = cooccurrenceKey(first.key, second.key)
                    artistCooccurrence[pair] = (artistCooccurrence[pair] ?: 0.0) + weight
                }
            }
        }

        // Listening session cooccurrence: artists played back-to-back within 30 minutes reinforce affinity.
        if (positiveTimeline.size >= 2) {
            positiveTimeline.sortBy { it.first }
            for (index in 1 until positiveTimeline.size) {
                val (prevTs, prevSongId) = positiveTimeline[index - 1]
                val (currTs, currSongId) = positiveTimeline[index]
                if (currSongId == prevSongId || currTs - prevTs > SESSION_WINDOW_MS) continue
                val prevArtists = artistKeysBySongId[prevSongId].orEmpty()
                val currArtists = artistKeysBySongId[currSongId].orEmpty()
                for (first in prevArtists) {
                    for (second in currArtists) {
                        if (first == second) continue
                        val pair = cooccurrenceKey(first, second)
                        artistCooccurrence[pair] = (artistCooccurrence[pair] ?: 0.0) + SESSION_COOCCURRENCE_WEIGHT
                    }
                }
            }
        }

        // Cosine-normalized PMI: dampens hub artists so ubiquitous names do not merge every cluster.
        val artistDegree = mutableMapOf<String, Double>()
        artistCooccurrence.forEach { (pair, weight) ->
            if (weight <= 0.0) return@forEach
            artistDegree[pair.first] = (artistDegree[pair.first] ?: 0.0) + weight
            artistDegree[pair.second] = (artistDegree[pair.second] ?: 0.0) + weight
        }
        val artistPmiCooccurrence = mutableMapOf<Pair<String, String>, Double>()
        artistCooccurrence.forEach { (pair, weight) ->
            if (weight <= 0.0) return@forEach
            val firstDegree = artistDegree[pair.first] ?: 0.0
            val secondDegree = artistDegree[pair.second] ?: 0.0
            if (firstDegree > 0.0 && secondDegree > 0.0) {
                val normalized = weight / sqrt(firstDegree * secondDegree)
                if (normalized > 0.0) artistPmiCooccurrence[pair] = normalized
            }
        }

        val followedArtistIds = mutableSetOf<String>()
        followedArtists.forEach { artist ->
            if (artist.artistId.isBlank()) return@forEach
            followedArtistIds += artist.artistId
            artistScores[artist.artistId] = (artistScores[artist.artistId] ?: 0.0) + FOLLOWED_ARTIST_WEIGHT
            if (artist.name.isNotBlank()) artistNames.putIfAbsent(artist.artistId, artist.name)
        }

        val coreArtistIds = mutableSetOf<String>()
        val positiveArtistEntries =
            artistScores.entries
                .filter { it.value > 0.0 }
                .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
        if (positiveArtistEntries.isNotEmpty()) {
            val coreCount = ((positiveArtistEntries.size + 3) / 4).coerceIn(1, MAX_CORE_ARTISTS)
            positiveArtistEntries.take(coreCount).forEach { coreArtistIds += it.key }
        }
        followedArtistIds.forEach { artistId ->
            if ((artistScores[artistId] ?: 0.0) > 0.0) coreArtistIds += artistId
        }

        val daylistPlaylistVibeArtistScores =
            MetrofyDaylistPeriod.entries.associateWith { mutableMapOf<String, Double>() }
        if (playlistNamesById.isNotEmpty()) {
            playlistSongGroups.forEach { (playlistId, songIds) ->
                val playlistName = playlistNamesById[playlistId]?.takeIf(String::isNotBlank) ?: return@forEach
                val periods = inferPlaylistMoodPeriods(playlistName)
                if (periods.isEmpty()) return@forEach
                val distinctSongs = songIds.filter { it in trackById }.distinct()
                if (distinctSongs.isEmpty()) return@forEach
                val playlistIdfWeight = 1.0 / ln(distinctSongs.size + 2.0)
                val artistCounts = LinkedHashMap<String, Int>()
                distinctSongs.forEach { songId ->
                    artistKeysBySongId[songId].orEmpty().forEach { key ->
                        artistCounts[key] = (artistCounts[key] ?: 0) + 1
                    }
                }
                if (artistCounts.isEmpty()) return@forEach
                periods.forEach { period ->
                    val periodArtists = daylistPlaylistVibeArtistScores.getValue(period)
                    artistCounts.forEach { (key, count) ->
                        val contribution = playlistIdfWeight * minOf(count, 3).toDouble()
                        periodArtists[key] = (periodArtists[key] ?: 0.0) + contribution
                    }
                }
            }
        }

        return TasteProfile(
            songScores = songScores,
            repetitionScores = repetitionBySong,
            repeatRewindScores = repeatRewindScores,
            artistScores = artistScores,
            artistNames = artistNames,
            likedSongIds = likedSongIds,
            librarySongIds = librarySongIds,
            playlistSongIds = playlistSongIds,
            importedSpotifySongIds = importedSpotifySongIds,
            recentlyPlayedSongIds = recentlyPlayedSongIds,
            playedSongIds = playedSongIds,
            followedArtistIds = followedArtistIds,
            artistCooccurrence = artistCooccurrence,
            daylistSongScores = daylistSongScores,
            daylistArtistScores = daylistArtistScores,
            knownTrackSignatures = knownTrackSignatures,
            skippedSongIds = skippedSongIds,
            artistSkipRatio = artistSkipRatio,
            artistPmiCooccurrence = artistPmiCooccurrence,
            playlistMembershipCounts = playlistMembershipCounts,
            daylistWeekendSongScores = daylistWeekendSongScores,
            daylistWeekendArtistScores = daylistWeekendArtistScores,
            daylistPlaylistVibeArtistScores = daylistPlaylistVibeArtistScores,
            coreArtistIds = coreArtistIds,
            songFreshnessTieBreaker = songFreshnessTieBreaker,
        )
    }

    private fun librarySignalWeight(track: TasteTrack): Double {
        var weight = 0.0
        if (track.liked) weight += LIKED_SONG_WEIGHT
        if (track.inLibrary) weight += LIBRARY_SONG_WEIGHT
        if (track.inSavedAlbum) weight += SAVED_ALBUM_SONG_WEIGHT
        if (track.inPlaylist) weight += PLAYLIST_SONG_WEIGHT
        if (track.importedFromSpotify) weight += SPOTIFY_IMPORT_WEIGHT
        return weight
    }
}
