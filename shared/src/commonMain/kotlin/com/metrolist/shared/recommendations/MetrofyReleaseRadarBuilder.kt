/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.recommendations

import com.metrolist.shared.api.YouTubeRepository
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.isNonMusicalVideo
import com.metrolist.shared.model.isPodcast
import com.metrolist.shared.model.isPodcastBrowseId
import com.metrolist.shared.playlistimport.TrackMatchScorer
import com.metrolist.shared.settings.BlockedContent
import com.metrolist.shared.settings.SongBlockSnapshot
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

const val SPOTIFY_RELEASE_RADAR_MAX_ARTISTS = 16
const val SPOTIFY_RELEASE_RADAR_ARTIST_TIMEOUT_MS = 4_500L
const val SPOTIFY_RELEASE_RADAR_CONCURRENCY = 4

private const val RELEASE_RADAR_MAX_SINGLE_TRACKS = 2
private const val RELEASE_RADAR_MAX_ALBUM_TRACKS = 3
private const val RELEASE_RADAR_FOLLOWED_ARTIST_BOOST = 8.0
private const val RELEASE_RADAR_RECENCY_EXPLICIT_NEW = 2.2
private const val RELEASE_RADAR_RECENCY_CURRENT_YEAR = 1.6
private const val RELEASE_RADAR_RECENCY_PREVIOUS_YEAR = 0.95
private const val RELEASE_RADAR_RECENCY_UNKNOWN_YEAR = 0.4
private const val RELEASE_RADAR_RECENCY_OLD = 0.2
private const val RELEASE_RADAR_UNHEARD_MULTIPLIER = 1.65
private const val RELEASE_RADAR_KNOWN_MULTIPLIER = 0.25
private const val RELEASE_RADAR_LEAD_TRACK_BOOST = 1.15
private const val RELEASE_RADAR_NOISE_MULTIPLIER = 0.12
private const val RELEASE_RADAR_NEGATIVE_ARTIST_MULTIPLIER = 0.35
private const val RELEASE_RADAR_NEGATIVE_SONG_MULTIPLIER = 0.5
private const val RELEASE_RADAR_SECONDARY_RANK_START = 10
private const val RELEASE_RADAR_SECONDARY_RANK_WINDOW = 20
private const val RELEASE_RADAR_ROTATION_SLOTS = 4
private const val RELEASE_RADAR_MAX_ALBUMS_PER_ARTIST = 4
private const val RELEASE_RADAR_MAX_SIMILAR_ARTISTS = 6
private const val RELEASE_RADAR_MAX_SIMILAR_ARTIST_PASS = 4
private const val RELEASE_RADAR_MIN_PERSONALIZED_ALBUMS = 8

private val YEAR_REGEX = Regex("(19|20)\\d{2}")
private val EP_TOKEN_SPLIT_REGEX = Regex("[^a-z0-9]+")
private val NOISE_TITLE_PHRASES =
    listOf(
        "full album",
        "full ep",
        "teaser",
        "trailer",
        "reaction",
        "live stream",
        "behind the scenes",
        "making of",
        "unboxing",
        "interview",
        "podcast",
        "compilation",
    )

data class SpotifyReleaseCandidate(
    val song: SongItem,
    val artistId: String,
    val releaseYear: Int?,
    val isExplicitlyNew: Boolean,
    val isSingleOrEp: Boolean,
    val trackOrderInRelease: Int,
)

data class SpotifyAlbumReleaseCandidate(
    val album: AlbumItem,
    val artistId: String,
    val releaseYear: Int?,
    val isExplicitlyNew: Boolean,
    val isSingleOrEp: Boolean,
    val isFromSimilarArtist: Boolean = false,
)

data class SpotifyArtistReleaseBundle(
    val tracks: List<SpotifyReleaseCandidate> = emptyList(),
    val albums: List<SpotifyAlbumReleaseCandidate> = emptyList(),
    val similarArtistIds: List<String> = emptyList(),
)

private data class RankedAlbumRelease(
    val candidate: SpotifyAlbumReleaseCandidate,
    val artistId: String,
    val tier: Int,
    val signature: String,
    val score: Double,
)

private data class RecentReleaseEntry(
    val album: AlbumItem,
    val year: Int?,
    val isExplicitlyNew: Boolean,
    val isSingleOrEp: Boolean,
)

private data class RankedRelease(
    val candidate: SpotifyReleaseCandidate,
    val song: SongItem,
    val artistId: String,
    val signature: String,
    val score: Double,
)

private data class IndexedSong(
    val index: Int,
    val song: SongItem,
)

private fun SongItem.isValidReleaseRadarSong(): Boolean = id.isNotBlank() && !isPodcast && !isNonMusicalVideo

private fun SpotifyArtistReleaseBundle.hasContent(): Boolean = tracks.isNotEmpty() || albums.isNotEmpty() || similarArtistIds.isNotEmpty()

private fun String?.isCandidateArtistId(): Boolean = this != null && isNotBlank() && !startsWith("name:") && !startsWith("song:")

internal fun parseReleaseYear(raw: String?): Int? = raw?.let { YEAR_REGEX.find(it)?.value?.toIntOrNull() }

internal fun currentReleaseYear(): Int =
    Clock.System
        .now()
        .toLocalDateTime(TimeZone.currentSystemDefault())
        .year

private fun normalizeSignaturePart(text: String): String {
    val normalized = TrackMatchScorer.normalizeFold(text)
    val builder = StringBuilder(normalized.length)
    var pendingSpace = false
    for (char in normalized) {
        if (char.isLetterOrDigit()) {
            if (pendingSpace && builder.isNotEmpty()) builder.append(' ')
            builder.append(char)
            pendingSpace = false
        } else {
            pendingSpace = true
        }
    }
    return builder.toString()
}

fun releaseRadarSignature(
    title: String,
    primaryArtist: String,
): String = normalizedTrackSignature(title, primaryArtist)

fun releaseRadarSignature(song: SongItem): String = normalizedTrackSignature(song)

private fun normalizeKnownSignature(raw: String): String {
    val parts = raw.split('|', limit = 2)
    return if (parts.size == 2) {
        "${normalizeSignaturePart(parts[0])}|${normalizeSignaturePart(parts[1])}"
    } else {
        normalizeSignaturePart(raw)
    }
}

internal fun isLowQualityReleaseTitle(title: String): Boolean {
    val normalized = normalizeSignaturePart(title)
    if (normalized.isEmpty()) return true
    return NOISE_TITLE_PHRASES.any { phrase ->
        normalized == phrase ||
            normalized.startsWith("$phrase ") ||
            normalized.endsWith(" $phrase") ||
            normalized.contains(" $phrase ")
    }
}

private fun String.looksLikeSinglesOrEpSection(): Boolean {
    val lower = lowercase()
    if (lower.contains("single") || lower.contains("sencillo") || lower.contains("extended play")) return true
    return lower
        .split(EP_TOKEN_SPLIT_REGEX)
        .any { token -> token == "ep" || token == "eps" || token == "ep's" || token == "eps'" }
}

private fun AlbumItem.looksLikeSingleOrEpRelease(): Boolean = type?.looksLikeSinglesOrEpSection() == true || songCount == 1

private fun recentReleasePriority(
    entry: RecentReleaseEntry,
    currentYear: Int,
): Int {
    val year = entry.year
    return when {
        year != null && year >= currentYear -> 4
        entry.isExplicitlyNew && (year == null || year >= currentYear) -> 3
        year != null && year == currentYear - 1 -> 2
        entry.isExplicitlyNew -> 1
        else -> 0
    }
}

private fun recentReleaseComparator(currentYear: Int): Comparator<RecentReleaseEntry> =
    compareByDescending<RecentReleaseEntry> { recentReleasePriority(it, currentYear) }
        .thenByDescending { it.year ?: Int.MIN_VALUE }
        .thenByDescending { it.isExplicitlyNew }
        .thenByDescending { it.isSingleOrEp }
        .thenBy { it.album.id }

private fun selectRecentReleases(
    sorted: List<RecentReleaseEntry>,
    currentYear: Int,
): List<RecentReleaseEntry> {
    if (sorted.isEmpty()) return emptyList()
    val first = sorted.first()
    val firstTier = recentReleasePriority(first, currentYear)
    val second =
        sorted.firstOrNull { entry ->
            entry.album.id != first.album.id &&
                entry.isSingleOrEp != first.isSingleOrEp &&
                recentReleasePriority(entry, currentYear) >= firstTier
        } ?: sorted.firstOrNull { it.album.id != first.album.id }
    return listOfNotNull(first, second)
}

private fun trackPriorityComparator(albumTitle: String): Comparator<IndexedSong> {
    val normalizedAlbumTitle = normalizeSignaturePart(albumTitle)
    return compareBy<IndexedSong> { indexed ->
        val song = indexed.song
        val trackNumber = song.trackNumber
        when {
            trackNumber == 1 -> 0
            normalizeSignaturePart(song.title) == normalizedAlbumTitle -> 1
            trackNumber != null -> 2 + trackNumber
            else -> 100 + indexed.index
        }
    }.thenBy { it.index }
}

private fun releaseCandidateComparator(): Comparator<SpotifyReleaseCandidate> =
    compareByDescending<SpotifyReleaseCandidate> { it.isExplicitlyNew }
        .thenByDescending { it.releaseYear ?: Int.MIN_VALUE }
        .thenByDescending { it.isSingleOrEp }
        .thenBy { it.trackOrderInRelease }
        .thenBy { it.song.id }

suspend fun fetchArtistGenuineRecentReleaseBundle(
    channelId: String,
    currentYear: Int,
    repository: YouTubeRepository = GlobalYouTubeRepository.instance,
    isFromSimilarArtist: Boolean = false,
): SpotifyArtistReleaseBundle {
    if (!PlaybackNetworkStateStore.current.connected) return SpotifyArtistReleaseBundle()
    if (channelId.isBlank()) return SpotifyArtistReleaseBundle()

    val page =
        try {
            repository.getArtist(channelId)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return SpotifyArtistReleaseBundle()
        }
    if (page.sections.isEmpty()) return SpotifyArtistReleaseBundle()

    val excludedSections =
        buildSet {
            page.librarySection?.let(::add)
            addAll(page.videoSections)
            page.topTracksSection?.let(::add)
            add("header")
            page.sections.keys.forEach { sectionTitle ->
                if (page.sectionBrowseIds[sectionTitle]?.first.isPodcastBrowseId()) add(sectionTitle)
            }
        }

    val releasesById = LinkedHashMap<String, RecentReleaseEntry>()
    page.sections.forEach { (sectionTitle, items) ->
        if (sectionTitle.isBlank() || sectionTitle in excludedSections) return@forEach
        val isSinglesSection = sectionTitle.looksLikeSinglesOrEpSection()
        items.filterIsInstance<AlbumItem>().forEach { album ->
            val entry =
                RecentReleaseEntry(
                    album = album,
                    year = parseReleaseYear(album.year),
                    isExplicitlyNew = album.isNew,
                    isSingleOrEp = isSinglesSection || album.looksLikeSingleOrEpRelease(),
                )
            val existing = releasesById[album.id]
            releasesById[album.id] =
                if (existing == null) {
                    entry
                } else {
                    RecentReleaseEntry(
                        album = existing.album,
                        year = existing.year ?: entry.year,
                        isExplicitlyNew = existing.isExplicitlyNew || entry.isExplicitlyNew,
                        isSingleOrEp = existing.isSingleOrEp || entry.isSingleOrEp,
                    )
                }
        }
    }

    val recentReleases =
        releasesById.values
            .filter { entry ->
                entry.isExplicitlyNew || (entry.year?.let { it >= currentYear - 1 } == true)
            }.sortedWith(recentReleaseComparator(currentYear))
    val albums =
        recentReleases
            .take(RELEASE_RADAR_MAX_ALBUMS_PER_ARTIST)
            .map { entry ->
                SpotifyAlbumReleaseCandidate(
                    album = entry.album,
                    artistId = channelId,
                    releaseYear = entry.year,
                    isExplicitlyNew = entry.isExplicitlyNew,
                    isSingleOrEp = entry.isSingleOrEp,
                    isFromSimilarArtist = isFromSimilarArtist,
                )
            }
    val similarArtistIds =
        page.sections.values
            .asSequence()
            .flatten()
            .filterIsInstance<ArtistItem>()
            .mapNotNull { artist ->
                artist.id.takeIf { it.startsWith("UC") && it != channelId }
                    ?: artist.channelId?.takeIf { it.startsWith("UC") && it != channelId }
            }.distinct()
            .take(RELEASE_RADAR_MAX_SIMILAR_ARTISTS)
            .toList()

    if (isFromSimilarArtist) {
        return SpotifyArtistReleaseBundle(albums = albums, similarArtistIds = similarArtistIds)
    }

    val candidates = mutableListOf<SpotifyReleaseCandidate>()
    selectRecentReleases(recentReleases, currentYear).forEach { entry ->
        val albumPage =
            try {
                repository.getAlbum(entry.album.id, loadAllPages = false)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
        val songs =
            albumPage
                ?.songs
                .orEmpty()
                .filter { it.isValidReleaseRadarSong() }
        if (songs.isEmpty()) return@forEach

        val releaseYear =
            entry.year ?: parseReleaseYear(albumPage?.album?.year) ?: songs.firstNotNullOfOrNull { it.year }
        val isExplicitlyNew = entry.isExplicitlyNew || albumPage?.album?.isNew == true
        val isSingleOrEp = entry.isSingleOrEp || albumPage?.album?.looksLikeSingleOrEpRelease() == true
        val maxTracks = if (isSingleOrEp) RELEASE_RADAR_MAX_SINGLE_TRACKS else RELEASE_RADAR_MAX_ALBUM_TRACKS
        val selectedSongs =
            songs
                .mapIndexed { index, song -> IndexedSong(index, song) }
                .sortedWith(trackPriorityComparator(entry.album.title))
                .take(maxTracks)

        selectedSongs.forEach { indexed ->
            val song = indexed.song
            candidates +=
                SpotifyReleaseCandidate(
                    song = song,
                    artistId = channelId,
                    releaseYear = releaseYear ?: song.year,
                    isExplicitlyNew = isExplicitlyNew || song.isNew,
                    isSingleOrEp = isSingleOrEp,
                    trackOrderInRelease =
                        song.trackNumber?.let { (it - 1).coerceAtLeast(0) } ?: indexed.index,
                )
        }
    }

    return SpotifyArtistReleaseBundle(
        tracks =
            candidates
                .filter { it.song.isValidReleaseRadarSong() }
                .distinctBy { it.song.id }
                .sortedWith(releaseCandidateComparator()),
        albums = albums,
        similarArtistIds = similarArtistIds,
    )
}

suspend fun fetchArtistGenuineRecentReleases(
    channelId: String,
    currentYear: Int,
    repository: YouTubeRepository = GlobalYouTubeRepository.instance,
): List<SpotifyReleaseCandidate> =
    fetchArtistGenuineRecentReleaseBundle(
        channelId = channelId,
        currentYear = currentYear,
        repository = repository,
    ).tracks

private fun selectReleaseRadarArtistIds(
    profile: SpotifyTasteProfile,
    maxArtists: Int,
    nowMs: Long,
): List<String> {
    if (maxArtists <= 0) return emptyList()
    val weekNumber = nowMs.coerceAtLeast(0L) / (7L * SPOTIFY_DAY_MS)
    val followedIds =
        profile.followedArtistIds
            .filter { it.isCandidateArtistId() }
            .distinct()
    val followedSet = followedIds.toSet()
    val topIds =
        profile.topArtists
            .map { it.artistId }
            .filter { it.isCandidateArtistId() }
            .distinct()

    val priorityScore: (String) -> Double = { artistId ->
        profile.artistScore(artistId) +
            if (artistId in followedSet) RELEASE_RADAR_FOLLOWED_ARTIST_BOOST else 0.0
    }
    val primaryPool =
        (followedIds + topIds.take(RELEASE_RADAR_SECONDARY_RANK_START))
            .distinct()
            .sortedWith(compareByDescending<String> { priorityScore(it) }.thenBy { it })

    val selected = LinkedHashSet<String>()
    val rotationSlots =
        if (maxArtists >= 8) {
            RELEASE_RADAR_ROTATION_SLOTS
        } else {
            (maxArtists / 4).coerceAtMost(RELEASE_RADAR_ROTATION_SLOTS)
        }
    val primarySlots = (maxArtists - rotationSlots).coerceAtLeast(0)
    primaryPool.take(primarySlots).forEach { selected += it }

    val secondaryPool =
        (topIds.drop(RELEASE_RADAR_SECONDARY_RANK_START).take(RELEASE_RADAR_SECONDARY_RANK_WINDOW) + followedIds)
            .distinct()
            .filter { it !in selected }
    if (secondaryPool.isNotEmpty() && selected.size < maxArtists) {
        val rotationTake = minOf(rotationSlots, maxArtists - selected.size, secondaryPool.size)
        val start = ((weekNumber * rotationTake.toLong()) % secondaryPool.size).toInt()
        repeat(rotationTake) { offset ->
            selected += secondaryPool[(start + offset) % secondaryPool.size]
        }
    }

    if (selected.size < maxArtists) {
        primaryPool.forEach { if (selected.size < maxArtists) selected += it }
    }
    if (selected.size < maxArtists) {
        topIds.forEach { if (selected.size < maxArtists) selected += it }
    }
    return selected.take(maxArtists)
}

suspend fun loadReleaseRadarCandidatesParallel(
    profile: SpotifyTasteProfile,
    currentYear: Int = currentReleaseYear(),
    releaseLoader: suspend (String, Int) -> List<SpotifyReleaseCandidate> = { channelId, year ->
        fetchArtistGenuineRecentReleases(channelId, year)
    },
    nowMs: Long = Clock.System.now().toEpochMilliseconds(),
    maxArtists: Int = SPOTIFY_RELEASE_RADAR_MAX_ARTISTS,
    timeoutMs: Long = SPOTIFY_RELEASE_RADAR_ARTIST_TIMEOUT_MS,
): Map<String, List<SpotifyReleaseCandidate>> {
    val artistIds = selectReleaseRadarArtistIds(profile, maxArtists, nowMs)
    if (artistIds.isEmpty()) return emptyMap()

    val semaphore = Semaphore(SPOTIFY_RELEASE_RADAR_CONCURRENCY)
    val loaded =
        coroutineScope {
            artistIds
                .map { artistId ->
                    async {
                        val candidates =
                            try {
                                semaphore.withPermit {
                                    withTimeoutOrNull(timeoutMs) {
                                        releaseLoader(artistId, currentYear)
                                    }.orEmpty()
                                }
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                emptyList()
                            }
                        artistId to
                            candidates
                                .filter { it.song.isValidReleaseRadarSong() }
                                .distinctBy { it.song.id }
                    }
                }.awaitAll()
        }
    return loaded.filter { it.second.isNotEmpty() }.toMap(LinkedHashMap())
}

suspend fun loadReleaseBundlesParallel(
    profile: SpotifyTasteProfile,
    currentYear: Int = currentReleaseYear(),
    bundleLoader: suspend (String, Int, Boolean) -> SpotifyArtistReleaseBundle = { artistId, year, isFromSimilar ->
        fetchArtistGenuineRecentReleaseBundle(
            channelId = artistId,
            currentYear = year,
            isFromSimilarArtist = isFromSimilar,
        )
    },
    nowMs: Long = Clock.System.now().toEpochMilliseconds(),
    maxArtists: Int = SPOTIFY_RELEASE_RADAR_MAX_ARTISTS,
    timeoutMs: Long = SPOTIFY_RELEASE_RADAR_ARTIST_TIMEOUT_MS,
    blockSnapshot: SongBlockSnapshot = BlockedContent.feedSnapshot(),
): Map<String, SpotifyArtistReleaseBundle> {
    val artistIds = selectReleaseRadarArtistIds(profile, maxArtists, nowMs)
    if (artistIds.isEmpty()) return emptyMap()
    val semaphore = Semaphore(SPOTIFY_RELEASE_RADAR_CONCURRENCY)

    suspend fun loadBundles(
        ids: List<String>,
        isFromSimilarArtist: Boolean,
    ): List<Pair<String, SpotifyArtistReleaseBundle>> =
        coroutineScope {
            ids
                .map { artistId ->
                    async {
                        val bundle =
                            try {
                                semaphore.withPermit {
                                    withTimeoutOrNull(timeoutMs) {
                                        bundleLoader(artistId, currentYear, isFromSimilarArtist)
                                    }
                                } ?: SpotifyArtistReleaseBundle()
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                SpotifyArtistReleaseBundle()
                            }
                        artistId to bundle
                    }
                }.awaitAll()
        }

    val ownBundles = loadBundles(artistIds, isFromSimilarArtist = false)
    val result = LinkedHashMap<String, SpotifyArtistReleaseBundle>()
    ownBundles.forEach { (artistId, bundle) ->
        if (bundle.hasContent()) result[artistId] = bundle
    }

    val validOwnAlbumCount =
        result.values
            .asSequence()
            .flatMap { it.albums.asSequence() }
            .map { it.album }
            .filter { it.id.isNotBlank() && !BlockedContent.isBlocked(it, blockSnapshot) }
            .distinctBy { it.id }
            .count()
    if (validOwnAlbumCount >= RELEASE_RADAR_MIN_PERSONALIZED_ALBUMS) return result

    val loadedArtistIds = artistIds.toSet()
    val similarArtistIds =
        result.values
            .asSequence()
            .flatMap { it.similarArtistIds.asSequence() }
            .filter { artistId ->
                artistId.isNotBlank() &&
                    artistId !in loadedArtistIds &&
                    !BlockedContent.isBlocked(ArtistItem(id = artistId, title = artistId, thumbnail = null), blockSnapshot)
            }.distinct()
            .take(RELEASE_RADAR_MAX_SIMILAR_ARTIST_PASS)
            .toList()
    if (similarArtistIds.isEmpty()) return result

    loadBundles(similarArtistIds, isFromSimilarArtist = true).forEach { (artistId, bundle) ->
        if (artistId !in result && bundle.hasContent()) result[artistId] = bundle
    }
    return result
}

fun rankPersonalizedNewReleases(
    profile: SpotifyTasteProfile,
    releasesByArtistId: Map<String, List<SpotifyAlbumReleaseCandidate>>,
    currentYear: Int,
    limit: Int = 14,
    maxReleasesPerArtist: Int = 2,
    blockSnapshot: SongBlockSnapshot = BlockedContent.feedSnapshot(),
): List<AlbumItem> {
    if (limit <= 0) return emptyList()
    val maxPerArtist = maxReleasesPerArtist.coerceAtLeast(1)
    val scored = mutableListOf<RankedAlbumRelease>()
    for ((mapArtistId, candidates) in releasesByArtistId) {
        for (candidate in candidates) {
            val album = candidate.album
            if (album.id.isBlank()) continue
            val isRecent =
                candidate.isExplicitlyNew ||
                    (candidate.releaseYear != null && candidate.releaseYear >= currentYear - 1)
            if (!isRecent) continue
            if (BlockedContent.isBlocked(album, blockSnapshot)) continue

            val artistId =
                candidate.artistId
                    .ifBlank { mapArtistId }
                    .ifBlank {
                        album.artists
                            .firstOrNull()
                            ?.let(::spotifyArtistKey)
                            .orEmpty()
                    }
            if (artistId.isBlank()) continue

            val isFollowed =
                artistId in profile.followedArtistIds || mapArtistId in profile.followedArtistIds
            val isOwnArtist =
                isFollowed ||
                    artistId in profile.artistScores ||
                    mapArtistId in profile.artistScores ||
                    artistId in profile.artistNames ||
                    mapArtistId in profile.artistNames
            val tier =
                when {
                    candidate.isFromSimilarArtist -> 0
                    isOwnArtist -> 2
                    else -> 1
                }
            val rawArtistScore = profile.artistScore(artistId)
            val artistAffinity =
                rawArtistScore.coerceAtLeast(1.0) +
                    if (isFollowed && !candidate.isFromSimilarArtist) RELEASE_RADAR_FOLLOWED_ARTIST_BOOST else 0.0
            val recencyMultiplier =
                when {
                    candidate.isExplicitlyNew -> {
                        RELEASE_RADAR_RECENCY_EXPLICIT_NEW
                    }

                    candidate.releaseYear != null && candidate.releaseYear >= currentYear -> {
                        RELEASE_RADAR_RECENCY_CURRENT_YEAR
                    }

                    candidate.releaseYear == currentYear - 1 -> {
                        RELEASE_RADAR_RECENCY_PREVIOUS_YEAR
                    }

                    else -> {
                        RELEASE_RADAR_RECENCY_UNKNOWN_YEAR
                    }
                }
            val tierBoost =
                when (tier) {
                    2 -> 100.0
                    1 -> 10.0
                    else -> 0.0
                }
            val formatMultiplier = if (candidate.isSingleOrEp) 1.05 else 1.0
            val score = tierBoost + artistAffinity * recencyMultiplier * formatMultiplier
            val primaryArtist =
                album.artists.firstOrNull { it.name.isNotBlank() }?.name
                    ?: album.artists
                        .firstOrNull()
                        ?.name
                        .orEmpty()
            val signature = normalizedTrackSignature(album.title, primaryArtist)
            scored +=
                RankedAlbumRelease(
                    candidate = candidate,
                    artistId = artistId,
                    tier = tier,
                    signature = signature,
                    score = score,
                )
        }
    }
    if (scored.isEmpty()) return emptyList()

    val sorted =
        scored.sortedWith(
            compareByDescending<RankedAlbumRelease> { it.tier }
                .thenByDescending { it.score }
                .thenByDescending { it.candidate.isExplicitlyNew }
                .thenByDescending { it.candidate.releaseYear ?: Int.MIN_VALUE }
                .thenBy { it.candidate.album.id },
        )

    val seenIds = mutableSetOf<String>()
    val seenSignatures = mutableSetOf<String>()
    val unique = mutableListOf<RankedAlbumRelease>()
    sorted.forEach { ranked ->
        if (!seenIds.add(ranked.candidate.album.id)) return@forEach
        if (ranked.signature.isNotBlank() && !seenSignatures.add(ranked.signature)) return@forEach
        unique += ranked
    }

    val remaining = unique.toMutableList()
    val result = mutableListOf<AlbumItem>()
    val artistCounts = mutableMapOf<String, Int>()
    var lastArtistId: String? = null
    while (result.size < limit && remaining.isNotEmpty()) {
        fun eligible(ranked: RankedAlbumRelease): Boolean = (artistCounts[ranked.artistId] ?: 0) < maxPerArtist
        val nonRepeatIndex =
            remaining.indexOfFirst { ranked -> eligible(ranked) && ranked.artistId != lastArtistId }
        val chosenIndex =
            if (nonRepeatIndex >= 0) {
                nonRepeatIndex
            } else {
                remaining.indexOfFirst(::eligible)
            }
        if (chosenIndex < 0) break
        val chosen = remaining.removeAt(chosenIndex)
        artistCounts[chosen.artistId] = (artistCounts[chosen.artistId] ?: 0) + 1
        lastArtistId = chosen.artistId
        result += chosen.candidate.album
    }
    return result
}

fun rankReleaseRadarTracks(
    profile: SpotifyTasteProfile,
    releasesByArtistId: Map<String, List<SpotifyReleaseCandidate>>,
    knownSignatures: Set<String>,
    currentYear: Int,
    limit: Int = SPOTIFY_RELEASE_RADAR_LIMIT,
    maxSongsPerArtist: Int = 2,
    predicate: (SongItem) -> Boolean = { true },
): List<SongItem> {
    if (limit <= 0) return emptyList()
    val maxPerArtist = maxSongsPerArtist.coerceAtLeast(1)
    val normalizedKnownSignatures = knownSignatures.mapTo(mutableSetOf()) { normalizeKnownSignature(it) }
    val knownSongIds = profile.knownSongIds
    val playedSongIds = profile.playedSongIds

    val scored = mutableListOf<RankedRelease>()
    for ((mapArtistId, candidates) in releasesByArtistId) {
        for (candidate in candidates) {
            val song = candidate.song
            if (!song.isValidReleaseRadarSong()) continue
            if (!predicate(song)) continue

            val artistId =
                candidate.artistId
                    .ifBlank { mapArtistId }
                    .ifBlank {
                        song.artists
                            .firstOrNull()
                            ?.let(::spotifyArtistKey)
                            .orEmpty()
                    }
            if (artistId.isBlank()) continue

            val rawArtistScore = profile.artistScore(artistId)
            val isFollowed =
                artistId in profile.followedArtistIds || mapArtistId in profile.followedArtistIds
            val artistAffinity =
                rawArtistScore.coerceAtLeast(1.0) +
                    if (isFollowed) RELEASE_RADAR_FOLLOWED_ARTIST_BOOST else 0.0
            val recencyMultiplier =
                when {
                    candidate.isExplicitlyNew -> {
                        RELEASE_RADAR_RECENCY_EXPLICIT_NEW
                    }

                    candidate.releaseYear != null && candidate.releaseYear >= currentYear -> {
                        RELEASE_RADAR_RECENCY_CURRENT_YEAR
                    }

                    candidate.releaseYear == currentYear - 1 -> {
                        RELEASE_RADAR_RECENCY_PREVIOUS_YEAR
                    }

                    candidate.releaseYear == null -> {
                        RELEASE_RADAR_RECENCY_UNKNOWN_YEAR
                    }

                    else -> {
                        RELEASE_RADAR_RECENCY_OLD
                    }
                }
            val signature = releaseRadarSignature(song)
            val isKnown =
                song.id in knownSongIds ||
                    song.id in playedSongIds ||
                    signature in normalizedKnownSignatures
            val freshnessMultiplier =
                if (isKnown) RELEASE_RADAR_KNOWN_MULTIPLIER else RELEASE_RADAR_UNHEARD_MULTIPLIER
            val leadMultiplier =
                if (candidate.isSingleOrEp || candidate.trackOrderInRelease in 0..1) {
                    RELEASE_RADAR_LEAD_TRACK_BOOST
                } else {
                    1.0
                }
            var score = artistAffinity * recencyMultiplier * freshnessMultiplier * leadMultiplier
            if (rawArtistScore < 0.0) score *= RELEASE_RADAR_NEGATIVE_ARTIST_MULTIPLIER
            if (profile.songScore(song.id) < 0.0) score *= RELEASE_RADAR_NEGATIVE_SONG_MULTIPLIER
            if (isLowQualityReleaseTitle(song.title)) score *= RELEASE_RADAR_NOISE_MULTIPLIER

            scored +=
                RankedRelease(
                    candidate = candidate,
                    song = song,
                    artistId = artistId,
                    signature = signature,
                    score = score,
                )
        }
    }
    if (scored.isEmpty()) return emptyList()

    val sorted =
        scored.sortedWith(
            compareByDescending<RankedRelease> { it.score }
                .thenByDescending { it.candidate.isExplicitlyNew }
                .thenByDescending { it.candidate.releaseYear ?: Int.MIN_VALUE }
                .thenBy { it.song.id },
        )

    val seenIds = mutableSetOf<String>()
    val seenSignatures = mutableSetOf<String>()
    val unique = mutableListOf<RankedRelease>()
    sorted.forEach { ranked ->
        if (ranked.song.id in seenIds) return@forEach
        if (!seenSignatures.add(ranked.signature)) return@forEach
        seenIds += ranked.song.id
        unique += ranked
    }

    val remaining = unique.toMutableList()
    val result = mutableListOf<SongItem>()
    val artistCounts = mutableMapOf<String, Int>()
    var lastArtistId: String? = null
    while (result.size < limit && remaining.isNotEmpty()) {
        fun eligible(ranked: RankedRelease): Boolean = (artistCounts[ranked.artistId] ?: 0) < maxPerArtist
        val nonRepeatIndex =
            remaining.indexOfFirst { ranked -> eligible(ranked) && ranked.artistId != lastArtistId }
        val chosenIndex =
            if (nonRepeatIndex >= 0) {
                nonRepeatIndex
            } else {
                remaining.indexOfFirst(::eligible)
            }
        if (chosenIndex < 0) break
        val chosen = remaining.removeAt(chosenIndex)
        artistCounts[chosen.artistId] = (artistCounts[chosen.artistId] ?: 0) + 1
        lastArtistId = chosen.artistId
        result += chosen.song
    }
    return result
}

fun fromSongListFallback(
    releasesByArtistId: Map<String, List<SongItem>>,
    currentYear: Int = currentReleaseYear(),
): Map<String, List<SpotifyReleaseCandidate>> {
    val result = LinkedHashMap<String, List<SpotifyReleaseCandidate>>()
    releasesByArtistId.forEach { (artistKey, songs) ->
        val candidates =
            songs
                .mapIndexed { index, song ->
                    val candidateArtistId =
                        artistKey.ifBlank {
                            song.artists
                                .firstOrNull()
                                ?.let(::spotifyArtistKey)
                                .orEmpty()
                        }
                    SpotifyReleaseCandidate(
                        song = song,
                        artistId = candidateArtistId,
                        releaseYear = song.year ?: if (song.isNew) currentYear else null,
                        isExplicitlyNew = song.isNew,
                        isSingleOrEp = false,
                        trackOrderInRelease =
                            song.trackNumber?.let { (it - 1).coerceAtLeast(0) } ?: index,
                    )
                }.filter { it.song.isValidReleaseRadarSong() }
        if (candidates.isNotEmpty()) result[artistKey] = candidates
    }
    return result
}

fun fromSongListFallback(
    profile: SpotifyTasteProfile,
    releasesByArtistId: Map<String, List<SongItem>>,
    currentYear: Int = currentReleaseYear(),
    relatedBySeedId: Map<String, List<SongItem>> = emptyMap(),
    limit: Int = SPOTIFY_RELEASE_RADAR_LIMIT,
    maxSongsPerArtist: Int = 2,
): List<SongItem> {
    val candidateMap = LinkedHashMap(fromSongListFallback(releasesByArtistId, currentYear))
    val initialCount = candidateMap.values.sumOf { it.size }
    if (initialCount < limit && relatedBySeedId.isNotEmpty()) {
        val priorityArtistIds =
            (profile.followedArtistIds + profile.topArtists.take(10).map { it.artistId }).toSet()
        for (relatedSongs in relatedBySeedId.values) {
            for (song in relatedSongs) {
                if (!song.isValidReleaseRadarSong()) continue
                if (song.id in profile.knownSongIds || song.id in profile.playedSongIds) continue
                val matchingArtistId =
                    song.artists
                        .map(::spotifyArtistKey)
                        .firstOrNull { it in priorityArtistIds } ?: continue
                val existing = candidateMap[matchingArtistId].orEmpty()
                if (existing.any { it.song.id == song.id }) continue
                val candidate =
                    SpotifyReleaseCandidate(
                        song = song,
                        artistId = matchingArtistId,
                        releaseYear = song.year ?: if (song.isNew) currentYear else null,
                        isExplicitlyNew = song.isNew,
                        isSingleOrEp = false,
                        trackOrderInRelease = existing.size,
                    )
                candidateMap[matchingArtistId] = existing + candidate
            }
        }
    }
    return rankReleaseRadarTracks(
        profile = profile,
        releasesByArtistId = candidateMap,
        knownSignatures = emptySet(),
        currentYear = currentYear,
        limit = limit,
        maxSongsPerArtist = maxSongsPerArtist,
    )
}
