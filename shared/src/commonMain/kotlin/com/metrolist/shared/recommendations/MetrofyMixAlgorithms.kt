/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:Suppress("ktlint:standard:filename")

package com.metrolist.shared.recommendations

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.isNonMusicalVideo
import com.metrolist.shared.model.isPodcast
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val MIX_MAX_CLUSTERS = 6
private const val MIX_DEFAULT_RADIO_SEEDS = 14
private const val MIX_DEFAULT_DISCOVER_LIMIT = 30
private const val MIX_DEFAULT_DAYLIST_LIMIT = 25
private const val MIX_RELATED_SEED_LIMIT = 18
private const val MIX_BALANCE_PENALTY = 0.02
private const val MIX_EPSILON = 1e-9
private const val MIX_SECONDARY_SEED_POOL = 5
private const val MIX_DAYLIST_FAMILIAR_RATIO = 0.55

private const val MIX_WEEK_MS = 7L * SPOTIFY_DAY_MS

private data class MixScoredSong(
    val song: SongItem,
    val signature: String,
    val score: Double,
)

private data class MixDiscoverCandidate(
    val song: SongItem,
    val signature: String,
    val score: Double,
    val primaryCluster: Int,
    val isCore: Boolean,
)

private class MixDiscoverAccumulator(
    val song: SongItem,
    val contributionsBySeed: MutableMap<String, Double> = HashMap(),
    val clustersBySeed: MutableMap<String, Int> = HashMap(),
) {
    fun record(
        seedId: String,
        contribution: Double,
        clusterIndex: Int,
    ) {
        val existing = contributionsBySeed[seedId]
        if (existing == null || contribution > existing) {
            contributionsBySeed[seedId] = contribution
            clustersBySeed[seedId] = clusterIndex
        }
    }
}

private class MixRelatedAccumulator(
    val song: SongItem,
    val contributionsBySeed: MutableMap<String, Double> = HashMap(),
) {
    fun record(
        seedId: String,
        contribution: Double,
    ) {
        val existing = contributionsBySeed[seedId]
        if (existing == null || contribution > existing) {
            contributionsBySeed[seedId] = contribution
        }
    }
}

object SpotifyMixAlgorithms {
    /**
     * Clusters artists with PMI-weighted farthest-point K-medoids seeding followed by
     * iterative modularity-style refinement with gentle cluster-size balancing.
     */
    fun clusterArtistsPmiKMedoids(
        artists: List<SpotifyArtistScore>,
        mixCount: Int,
        artistPmiCooccurrence: Map<Pair<String, String>, Double> = emptyMap(),
        artistCooccurrence: Map<Pair<String, String>, Double> = emptyMap(),
        refinementPasses: Int = 6,
    ): List<List<SpotifyArtistScore>> {
        if (mixCount <= 0 || artists.isEmpty()) return emptyList()
        val ordered =
            artists
                .distinctBy { it.artistId }
                .sortedWith(compareByDescending<SpotifyArtistScore> { it.score }.thenBy { it.artistId })
        val clusterCount = mixCount.coerceAtMost(ordered.size)
        val artistCount = ordered.size
        val degrees = cooccurrenceDegrees(artistCooccurrence)
        val similarity =
            Array(artistCount) { firstIndex ->
                DoubleArray(artistCount) { secondIndex ->
                    if (firstIndex == secondIndex) {
                        0.0
                    } else {
                        artistSimilarity(
                            first = ordered[firstIndex].artistId,
                            second = ordered[secondIndex].artistId,
                            pmiCooccurrence = artistPmiCooccurrence,
                            cooccurrence = artistCooccurrence,
                            degrees = degrees,
                        )
                    }
                }
            }

        val clusters = List(clusterCount) { mutableListOf<Int>() }
        val assignment = IntArray(artistCount) { -1 }
        val selectedMedoids = BooleanArray(artistCount)
        val medoidIndices = mutableListOf(0)
        clusters[0] += 0
        assignment[0] = 0
        selectedMedoids[0] = true

        for (clusterIndex in 1 until clusterCount) {
            var chosen = -1
            var bestMaxSimilarity = Double.NEGATIVE_INFINITY
            var bestScore = Double.NEGATIVE_INFINITY
            for (candidateIndex in 0 until artistCount) {
                if (selectedMedoids[candidateIndex]) continue
                var maxSimilarity = Double.NEGATIVE_INFINITY
                for (medoidIndex in medoidIndices) {
                    val value = similarity[candidateIndex][medoidIndex]
                    if (value > maxSimilarity) maxSimilarity = value
                }
                val score = ordered[candidateIndex].score
                val better =
                    chosen == -1 ||
                        maxSimilarity < bestMaxSimilarity - MIX_EPSILON ||
                        (
                            abs(maxSimilarity - bestMaxSimilarity) <= MIX_EPSILON &&
                                score > bestScore + MIX_EPSILON
                        )
                if (better) {
                    chosen = candidateIndex
                    bestMaxSimilarity = maxSimilarity
                    bestScore = score
                }
            }
            if (chosen == -1) break
            selectedMedoids[chosen] = true
            medoidIndices += chosen
            assignment[chosen] = clusterIndex
            clusters[clusterIndex] += chosen
        }

        // Assign remaining artists by highest size-penalized average similarity.
        for (artistIndex in 0 until artistCount) {
            if (selectedMedoids[artistIndex]) continue
            var bestCluster = 0
            var bestValue = Double.NEGATIVE_INFINITY
            for (clusterIndex in clusters.indices) {
                val members = clusters[clusterIndex]
                if (members.isEmpty()) continue
                val average =
                    members.sumOf { memberIndex -> similarity[artistIndex][memberIndex] } /
                        members.size
                val value = average - MIX_BALANCE_PENALTY * members.size
                val smallerTie =
                    abs(value - bestValue) <= MIX_EPSILON &&
                        members.size < clusters[bestCluster].size
                if (value > bestValue + MIX_EPSILON || smallerTie) {
                    bestValue = value
                    bestCluster = clusterIndex
                }
            }
            clusters[bestCluster] += artistIndex
            assignment[artistIndex] = bestCluster
        }

        // Iterative refinement: move artists when another cluster is meaningfully stronger.
        val passes = refinementPasses.coerceAtLeast(0)
        for (pass in 0 until passes) {
            var moved = false
            for (artistIndex in 0 until artistCount) {
                val currentCluster = assignment[artistIndex]
                val currentMembers = clusters[currentCluster]
                if (currentMembers.size <= 1) continue
                val currentAverage =
                    currentMembers.sumOf { memberIndex ->
                        if (memberIndex == artistIndex) 0.0 else similarity[artistIndex][memberIndex]
                    } / (currentMembers.size - 1)
                val currentAdjusted =
                    currentAverage - MIX_BALANCE_PENALTY * (currentMembers.size - 1)

                var bestCluster = -1
                var bestAdjusted = Double.NEGATIVE_INFINITY
                for (clusterIndex in clusters.indices) {
                    if (clusterIndex == currentCluster) continue
                    val members = clusters[clusterIndex]
                    if (members.isEmpty()) continue
                    val average =
                        members.sumOf { memberIndex -> similarity[artistIndex][memberIndex] } /
                            members.size
                    val adjusted = average - MIX_BALANCE_PENALTY * members.size
                    if (adjusted > bestAdjusted + MIX_EPSILON) {
                        bestAdjusted = adjusted
                        bestCluster = clusterIndex
                    }
                }
                val threshold = currentAdjusted + abs(currentAdjusted) * 0.05 + MIX_EPSILON
                if (bestCluster >= 0 && bestAdjusted > threshold) {
                    clusters[currentCluster].remove(artistIndex)
                    clusters[bestCluster] += artistIndex
                    assignment[artistIndex] = bestCluster
                    moved = true
                }
            }
            if (!moved) break
        }

        return clusters
            .filter { it.isNotEmpty() }
            .map { members ->
                members
                    .map { index -> ordered[index] }
                    .sortedWith(compareByDescending<SpotifyArtistScore> { it.score }.thenBy { it.artistId })
            }
    }

    /**
     * Selects diverse radio seeds spread across Daily Mix clusters, plus 2-3 seeds
     * dedicated to the active Daylist period/vibe.
     */
    fun selectClusterAwareRadioSeeds(
        profile: SpotifyTasteProfile,
        songsById: Map<String, SongItem>,
        period: SpotifyDaylistPeriod,
        nowMs: Long = 0L,
        clusters: List<List<SpotifyArtistScore>> = emptyList(),
        maxSeeds: Int = MIX_DEFAULT_RADIO_SEEDS,
        artistPmiCooccurrence: Map<Pair<String, String>, Double> = emptyMap(),
        daylistVibeArtistScores: Map<SpotifyDaylistPeriod, Map<String, Double>> = emptyMap(),
        skippedSongIds: Set<String> = emptySet(),
        isNoiseTrack: (SongItem) -> Boolean = { false },
    ): List<SongItem> {
        if (maxSeeds <= 0) return emptyList()
        val resolvedClusters =
            resolveMixClusters(
                profile = profile,
                clusters = clusters,
                artistPmiCooccurrence = artistPmiCooccurrence,
            )
        val dayNumber = nowMs.coerceAtLeast(0L) / SPOTIFY_DAY_MS
        val eligibleSongs =
            songsById.values
                .filter { song ->
                    song.isMixRadioSeed() &&
                        song.id !in skippedSongIds &&
                        !isNoiseTrack(song)
                }.distinctBy { it.id }

        val result = mutableListOf<SongItem>()
        val usedSongIds = HashSet<String>()
        val usedArtistKeys = HashSet<String>()

        fun isUnusedByArtist(song: SongItem): Boolean {
            if (song.id in usedSongIds) return false
            return song.spotifyMixArtistKeys().none { it in usedArtistKeys }
        }

        fun addSeed(song: SongItem) {
            usedSongIds += song.id
            song.spotifyMixArtistKeys().forEach { usedArtistKeys += it }
            result += song
        }

        val clusterSongs =
            resolvedClusters.map { cluster ->
                val clusterArtistIds = cluster.mapTo(HashSet()) { it.artistId }
                eligibleSongs
                    .filter { song ->
                        profile.songScore(song.id) > 0.0 &&
                            song.spotifyMixArtistKeys().any { it in clusterArtistIds }
                    }.sortedWith(
                        compareByDescending<SongItem> { song -> profile.songScore(song.id) }
                            .thenBy { song -> song.id },
                    )
            }

        val daylistReserve = if (maxSeeds >= 2) 2 else 0
        val clusterBudget = (maxSeeds - daylistReserve).coerceAtLeast(0)

        // First pass: top-affinity seed from every Daily Mix cluster.
        for (clusterIndex in resolvedClusters.indices) {
            if (result.size >= clusterBudget) break
            val primary =
                clusterSongs[clusterIndex].firstOrNull { song -> isUnusedByArtist(song) } ?: continue
            addSeed(primary)
        }

        // Second pass: distinct-artist secondary seed rotated deterministically by day.
        for (clusterIndex in resolvedClusters.indices) {
            if (result.size >= clusterBudget) break
            val secondaryPool =
                clusterSongs[clusterIndex]
                    .filter { song -> isUnusedByArtist(song) }
                    .distinctBy { song -> song.spotifyMixArtistKeys().first() }
                    .take(MIX_SECONDARY_SEED_POOL)
            if (secondaryPool.isEmpty()) continue
            val rotatedIndex = ((dayNumber + clusterIndex) % secondaryPool.size).toInt()
            addSeed(secondaryPool[rotatedIndex])
        }

        val daylistBudget = minOf(3, maxSeeds - result.size).coerceAtLeast(0)
        if (daylistBudget <= 0) return result

        val periodSongScores = profile.daylistSongScores[period].orEmpty()
        val periodArtistScores = profile.daylistArtistScores[period].orEmpty()
        val vibeArtistScores = daylistVibeArtistScores[period].orEmpty()
        val rotatedFallbackArtistIds =
            if (resolvedClusters.isNotEmpty()) {
                val fallbackIndex =
                    ((dayNumber + period.ordinal) % resolvedClusters.size).toInt()
                resolvedClusters[fallbackIndex].mapTo(HashSet()) { it.artistId }
            } else {
                emptySet()
            }

        val rankedDaylistSeeds =
            eligibleSongs
                .filter { song -> song.id !in usedSongIds }
                .mapNotNull { song ->
                    val artistKeys = song.spotifyMixArtistKeys()
                    val periodSong = periodSongScores[song.id] ?: 0.0
                    val periodArtist =
                        artistKeys.maxOfOrNull { periodArtistScores[it] ?: 0.0 } ?: 0.0
                    val vibeArtist =
                        artistKeys.maxOfOrNull { vibeArtistScores[it] ?: 0.0 } ?: 0.0
                    val fallbackHit = artistKeys.any { it in rotatedFallbackArtistIds }
                    val direct =
                        periodSong * 1.0 + periodArtist * 1.5 + vibeArtist * 1.4
                    val score =
                        when {
                            direct > 0.0 -> {
                                direct +
                                    (if (fallbackHit) 0.10 else 0.0) +
                                    profile.songScore(song.id) * 0.05
                            }

                            fallbackHit -> {
                                0.25 + profile.songScore(song.id) * 0.05
                            }

                            else -> {
                                0.0
                            }
                        }
                    if (score <= 0.0) null else song to score
                }.sortedWith(
                    compareByDescending<Pair<SongItem, Double>> { it.second }
                        .thenBy { it.first.id },
                )

        var selectedDaylist = 0
        for ((song, _) in rankedDaylistSeeds) {
            if (selectedDaylist >= daylistBudget || result.size >= maxSeeds) break
            if (!isUnusedByArtist(song)) continue
            addSeed(song)
            selectedDaylist++
        }

        // Small libraries may not have enough unused artists; only then relax artist diversity.
        if (selectedDaylist < daylistBudget && result.size < maxSeeds) {
            var lastSeedArtistKeys = emptySet<String>()
            for ((song, _) in rankedDaylistSeeds) {
                if (selectedDaylist >= daylistBudget || result.size >= maxSeeds) break
                if (song.id in usedSongIds) continue
                val artistKeys = song.spotifyMixArtistKeys()
                if (artistKeys.any { it in lastSeedArtistKeys }) continue
                addSeed(song)
                lastSeedArtistKeys = artistKeys.toSet()
                selectedDaylist++
            }
        }
        return result
    }

    /**
     * Plans Discover Weekly with collaborative-filtering consensus, novelty calibration,
     * skip fatigue, weekly rotation, balanced cluster round-robin, and artist spacing.
     */
    fun planDiscoverWeeklyV2(
        profile: SpotifyTasteProfile,
        relatedBySeedId: Map<String, List<SongItem>>,
        limit: Int = MIX_DEFAULT_DISCOVER_LIMIT,
        maxSongsPerArtist: Int = 2,
        nowMs: Long = 0L,
        clusters: List<List<SpotifyArtistScore>> = emptyList(),
        artistPmiCooccurrence: Map<Pair<String, String>, Double> = emptyMap(),
        knownTrackSignatures: Set<String> = emptySet(),
        skippedSongIds: Set<String> = emptySet(),
        coreArtistIds: Set<String> = emptySet(),
        artistSkipRatio: Map<String, Double> = emptyMap(),
        isNoiseTrack: (SongItem) -> Boolean = { false },
        trackSignature: (SongItem) -> String = { it.id },
    ): List<SongItem> {
        if (limit <= 0) return emptyList()
        val maxPerArtist = maxSongsPerArtist.coerceAtLeast(1)
        val weekNumber = if (nowMs > 0L) nowMs / MIX_WEEK_MS else 0L
        val resolvedClusters =
            resolveMixClusters(
                profile = profile,
                clusters = clusters,
                artistPmiCooccurrence = artistPmiCooccurrence,
            )
        val clusterCount = resolvedClusters.size.coerceAtLeast(1)
        val artistToCluster = HashMap<String, Int>()
        resolvedClusters.forEachIndexed { clusterIndex, members ->
            members.forEach { artist -> artistToCluster.putIfAbsent(artist.artistId, clusterIndex) }
        }

        val excludedSongIds =
            profile.knownSongIds + profile.recentlyPlayedSongIds + skippedSongIds
        val signatureCache = HashMap<String, String>()

        fun signatureOf(song: SongItem): String = signatureCache.getOrPut(song.id) { trackSignature(song) }

        val candidates = LinkedHashMap<String, MixDiscoverAccumulator>()
        profile.songScores.entries
            .filter { it.value > 0.0 }
            .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
            .forEachIndexed { seedRank, entry ->
                val seedId = entry.key
                val seedScore = entry.value
                val seedDecay = 1.0 / (1.0 + seedRank * 0.35)
                relatedBySeedId[seedId].orEmpty().forEachIndexed { rank, candidate ->
                    if (!candidate.isMixCandidate() || candidate.id == seedId) return@forEachIndexed
                    if (candidate.id in excludedSongIds) return@forEachIndexed
                    if (isNoiseTrack(candidate)) return@forEachIndexed
                    val signature = signatureOf(candidate)
                    if (signature in knownTrackSignatures) return@forEachIndexed

                    val artistKeys = candidate.spotifyMixArtistKeys()
                    val artistAffinity =
                        artistKeys.maxOfOrNull { key -> profile.artistScore(key) } ?: 0.0
                    val relationDecay = 1.0 / (1.0 + rank * 0.08)
                    val contribution =
                        seedScore * seedDecay * relationDecay + artistAffinity * 0.75
                    val clusterIndex =
                        artistKeys.firstNotNullOfOrNull { key -> artistToCluster[key] }
                            ?: (seedRank % clusterCount)
                    val accumulator =
                        candidates.getOrPut(signature) { MixDiscoverAccumulator(candidate) }
                    accumulator.record(seedId, contribution, clusterIndex)
                }
            }

        if (candidates.isEmpty()) return emptyList()

        val scoredCandidates =
            candidates.values.mapNotNull { candidate ->
                val seedHits = candidate.contributionsBySeed.size
                if (seedHits <= 0) return@mapNotNull null
                val baseScore = candidate.contributionsBySeed.values.sum()
                if (baseScore <= 0.0) return@mapNotNull null
                val artistKeys = candidate.song.spotifyMixArtistKeys()
                val consensusMultiplier =
                    if (seedHits >= 2) {
                        1.0 + 0.60 * ln(seedHits.toDouble() + 0.5)
                    } else {
                        1.0
                    }
                val isCore = artistKeys.any { key -> key in coreArtistIds }
                val noveltyMultiplier = if (isCore) 0.72 else 1.35
                val skipRatio =
                    artistKeys
                        .maxOfOrNull { key -> (artistSkipRatio[key] ?: 0.0).coerceIn(0.0, 1.0) }
                        ?: 0.0
                val skipMultiplier = (1.0 - 0.5 * skipRatio).coerceIn(0.5, 1.0)
                val rotationMultiplier =
                    weeklyRotationFactor(candidateKey = signatureOf(candidate.song), weekNumber = weekNumber)
                val finalScore =
                    baseScore * consensusMultiplier * noveltyMultiplier * skipMultiplier * rotationMultiplier
                val clusterTotals = HashMap<Int, Double>()
                candidate.contributionsBySeed.forEach { (seedId, contribution) ->
                    val clusterIndex = candidate.clustersBySeed[seedId] ?: 0
                    clusterTotals[clusterIndex] = (clusterTotals[clusterIndex] ?: 0.0) + contribution
                }
                val primaryCluster =
                    clusterTotals.entries
                        .maxWithOrNull(
                            compareBy<Map.Entry<Int, Double>> { it.value }.thenByDescending { -it.key },
                        )?.key ?: 0
                MixDiscoverCandidate(
                    song = candidate.song,
                    signature = signatureOf(candidate.song),
                    score = finalScore,
                    primaryCluster = primaryCluster,
                    isCore = isCore,
                )
            }
        if (scoredCandidates.isEmpty()) return emptyList()

        val freshArtistCapacity =
            scoredCandidates
                .filter { !it.isCore }
                .groupBy { candidate -> candidate.song.spotifyMixArtistKeys().first() }
                .values
                .sumOf { candidatesForArtist -> minOf(candidatesForArtist.size, maxPerArtist) }
        val coreArtistCap = if (freshArtistCapacity >= limit) 1 else maxPerArtist
        val buckets =
            scoredCandidates
                .groupBy { it.primaryCluster }
                .entries
                .sortedBy { it.key }
                .map { (_, items) ->
                    items
                        .sortedWith(
                            compareByDescending<MixDiscoverCandidate> { it.score }
                                .thenBy { it.song.id },
                        ).toMutableList()
                }
        if (buckets.isEmpty()) return emptyList()

        val result = mutableListOf<SongItem>()
        val artistCounts = HashMap<String, Int>()
        val selectedSignatures = HashSet<String>()
        var lastArtistKeys = emptySet<String>()
        val startOffset =
            if (weekNumber > 0L) (weekNumber % buckets.size).toInt() else 0

        fun takeNextEligible(bucket: MutableList<MixDiscoverCandidate>): MixDiscoverCandidate? {
            var index = 0
            while (index < bucket.size) {
                val candidate = bucket[index]
                val artistKeys = candidate.song.spotifyMixArtistKeys()
                val cap = if (candidate.isCore) coreArtistCap else maxPerArtist
                val exceedsCap = artistKeys.any { key -> (artistCounts[key] ?: 0) >= cap }
                if (candidate.signature in selectedSignatures || exceedsCap) {
                    bucket.removeAt(index)
                    continue
                }
                if (lastArtistKeys.isNotEmpty() && artistKeys.any { key -> key in lastArtistKeys }) {
                    index++
                    continue
                }
                bucket.removeAt(index)
                return candidate
            }
            return null
        }

        var madeProgress = true
        while (result.size < limit && madeProgress) {
            madeProgress = false
            for (step in buckets.indices) {
                if (result.size >= limit) break
                val bucket = buckets[(startOffset + step) % buckets.size]
                val candidate = takeNextEligible(bucket) ?: continue
                val artistKeys = candidate.song.spotifyMixArtistKeys()
                selectedSignatures += candidate.signature
                artistKeys.forEach { key -> artistCounts[key] = (artistCounts[key] ?: 0) + 1 }
                lastArtistKeys = artistKeys.toSet()
                result += candidate.song
                madeProgress = true
            }
        }
        return result
    }

    /**
     * Plans an adaptive Daylist for one time-of-day period using direct period history,
     * playlist mood affinity, weekend signals, and a day/period-rotated cluster fallback.
     */
    fun planDaylistV2(
        profile: SpotifyTasteProfile,
        songsById: Map<String, SongItem>,
        relatedBySeedId: Map<String, List<SongItem>>,
        period: SpotifyDaylistPeriod,
        limit: Int = MIX_DEFAULT_DAYLIST_LIMIT,
        nowMs: Long = 0L,
        dayOfWeek: Int = 0,
        isWeekend: Boolean = false,
        clusters: List<List<SpotifyArtistScore>> = emptyList(),
        artistPmiCooccurrence: Map<Pair<String, String>, Double> = emptyMap(),
        daylistVibeArtistScores: Map<SpotifyDaylistPeriod, Map<String, Double>> = emptyMap(),
        weekendSongScores: Map<String, Double> = emptyMap(),
        weekendArtistScores: Map<String, Double> = emptyMap(),
        avoidSongIds: Set<String> = emptySet(),
        skippedSongIds: Set<String> = emptySet(),
        knownTrackSignatures: Set<String> = emptySet(),
        artistSkipRatio: Map<String, Double> = emptyMap(),
        isNoiseTrack: (SongItem) -> Boolean = { false },
        trackSignature: (SongItem) -> String = { it.id },
        maxSongsPerArtist: Int = 2,
    ): PlannedSpotifyMix? {
        if (limit <= 0) return null
        val maxPerArtist = maxSongsPerArtist.coerceAtLeast(1)
        val resolvedClusters =
            resolveMixClusters(
                profile = profile,
                clusters = clusters,
                artistPmiCooccurrence = artistPmiCooccurrence,
            )
        val degrees = cooccurrenceDegrees(profile.artistCooccurrence)
        val effectiveDayOfWeek =
            if (dayOfWeek in 1..7) dayOfWeek else weekdayFromEpochMs(nowMs)
        val effectiveIsWeekend = isWeekend || effectiveDayOfWeek >= 6
        val signatureCache = HashMap<String, String>()

        fun signatureOf(song: SongItem): String = signatureCache.getOrPut(song.id) { trackSignature(song) }

        val periodSongScores = profile.daylistSongScores[period].orEmpty()
        val periodArtistScores = profile.daylistArtistScores[period].orEmpty()
        val vibeArtistScores = daylistVibeArtistScores[period].orEmpty()
        val fallbackClusterArtistIds: Set<String> =
            if (resolvedClusters.isNotEmpty()) {
                val fallbackIndex =
                    ((effectiveDayOfWeek + period.ordinal) % resolvedClusters.size + resolvedClusters.size) %
                        resolvedClusters.size
                resolvedClusters[fallbackIndex].mapTo(HashSet()) { it.artistId }
            } else {
                emptySet()
            }

        val effectiveKnownSignatures = HashSet(knownTrackSignatures)
        (profile.knownSongIds + profile.recentlyPlayedSongIds)
            .mapNotNull(songsById::get)
            .forEach { song -> effectiveKnownSignatures += signatureOf(song) }
        val avoidSignatures =
            avoidSongIds.mapNotNull(songsById::get).mapTo(HashSet()) { signatureOf(it) }

        val knownPool =
            (profile.knownSongIds + profile.playedSongIds)
                .mapNotNull(songsById::get)
                .distinctBy { it.id }
                .filter { song ->
                    song.isMixCandidate() &&
                        song.id !in skippedSongIds &&
                        !isNoiseTrack(song)
                }
        if (knownPool.isEmpty()) return null

        fun skipMultiplierFor(artistKeys: List<String>): Double {
            val skipRatio =
                artistKeys
                    .maxOfOrNull { key -> (artistSkipRatio[key] ?: 0.0).coerceIn(0.0, 1.0) }
                    ?: 0.0
            return (1.0 - 0.5 * skipRatio).coerceIn(0.5, 1.0)
        }

        fun avoidMultiplierFor(
            song: SongItem,
            signature: String,
        ): Double = if (song.id in avoidSongIds || signature in avoidSignatures) 0.35 else 1.0

        fun dailySignalScore(
            song: SongItem,
            artistKeys: List<String>,
        ): Double {
            val periodSong = periodSongScores[song.id] ?: 0.0
            val periodArtist =
                artistKeys.maxOfOrNull { key -> periodArtistScores[key] ?: 0.0 } ?: 0.0
            val vibeArtist =
                artistKeys.maxOfOrNull { key -> vibeArtistScores[key] ?: 0.0 } ?: 0.0
            val weekendContribution =
                if (effectiveIsWeekend) {
                    (weekendSongScores[song.id] ?: 0.0) * 1.5 +
                        (artistKeys.maxOfOrNull { key -> weekendArtistScores[key] ?: 0.0 } ?: 0.0) * 1.2
                } else {
                    0.0
                }
            return periodSong * 1.0 + periodArtist * 1.5 + vibeArtist * 1.4 + weekendContribution
        }

        fun fallbackScore(artistKeys: List<String>): Double =
            fallbackClusterAffinity(
                artistKeys = artistKeys,
                clusterArtistIds = fallbackClusterArtistIds,
                pmiCooccurrence = artistPmiCooccurrence,
                cooccurrence = profile.artistCooccurrence,
                degrees = degrees,
            )

        val knownScoredDirectNonAvoid = mutableListOf<MixScoredSong>()
        val knownScoredFallbackNonAvoid = mutableListOf<MixScoredSong>()
        val knownScoredDirectAvoid = mutableListOf<MixScoredSong>()
        val knownScoredFallbackAvoid = mutableListOf<MixScoredSong>()

        knownPool.forEach { song ->
            val signature = signatureOf(song)
            val artistKeys = song.spotifyMixArtistKeys()
            val direct = dailySignalScore(song, artistKeys)
            val fallback = fallbackScore(artistKeys)
            val profileScore = profile.songScore(song.id).coerceAtLeast(0.0)
            val base =
                if (direct > 0.0) {
                    direct + profileScore * 0.15 + fallback * 0.25
                } else {
                    fallback * 1.5 + profileScore * 0.20
                }
            val isAvoided = song.id in avoidSongIds || signature in avoidSignatures
            val score =
                base * skipMultiplierFor(artistKeys) * avoidMultiplierFor(song, signature)
            if (score <= 0.0) return@forEach
            val scored = MixScoredSong(song = song, signature = signature, score = score)
            when {
                direct > 0.0 && !isAvoided -> knownScoredDirectNonAvoid += scored
                !isAvoided -> knownScoredFallbackNonAvoid += scored
                direct > 0.0 -> knownScoredDirectAvoid += scored
                else -> knownScoredFallbackAvoid += scored
            }
        }
        val comparator = compareByDescending<MixScoredSong> { it.score }.thenBy { it.song.id }
        knownScoredDirectNonAvoid.sortWith(comparator)
        knownScoredFallbackNonAvoid.sortWith(comparator)
        knownScoredDirectAvoid.sortWith(comparator)
        knownScoredFallbackAvoid.sortWith(comparator)

        val knownTarget = (limit * MIX_DAYLIST_FAMILIAR_RATIO).roundToInt().coerceIn(1, limit)
        val relatedTarget = limit - knownTarget

        val selectedKnown = mutableListOf<SongItem>()
        val selectedRelated = mutableListOf<SongItem>()
        val usedSongIds = HashSet<String>()
        val usedSignatures = HashSet<String>()
        val artistCounts = HashMap<String, Int>()
        val knownScoreById = HashMap<String, Double>()

        fun trySelect(
            scored: MixScoredSong,
            target: MutableList<SongItem>,
            enforceArtistCap: Boolean = true,
        ): Boolean {
            if (scored.song.id in usedSongIds || scored.signature in usedSignatures) return false
            val artistKeys = scored.song.spotifyMixArtistKeys()
            if (enforceArtistCap && artistKeys.any { key -> (artistCounts[key] ?: 0) >= maxPerArtist }) return false
            usedSongIds += scored.song.id
            usedSignatures += scored.signature
            artistKeys.forEach { key -> artistCounts[key] = (artistCounts[key] ?: 0) + 1 }
            target += scored.song
            return true
        }

        fun fillKnownFrom(
            pool: List<MixScoredSong>,
            targetCount: Int,
            enforceArtistCap: Boolean,
        ) {
            for (scored in pool) {
                if (selectedKnown.size + selectedRelated.size >= limit || selectedKnown.size >= targetCount) break
                if (trySelect(scored, selectedKnown, enforceArtistCap)) {
                    knownScoreById[scored.song.id] = scored.score
                }
            }
        }

        fillKnownFrom(knownScoredDirectNonAvoid, knownTarget, enforceArtistCap = true)
        fillKnownFrom(knownScoredDirectNonAvoid, knownTarget, enforceArtistCap = false)
        fillKnownFrom(knownScoredFallbackNonAvoid, knownTarget, enforceArtistCap = true)
        fillKnownFrom(knownScoredDirectAvoid, knownTarget, enforceArtistCap = true)
        fillKnownFrom(knownScoredFallbackAvoid, knownTarget, enforceArtistCap = true)

        // Collaborative radio expansion seeded by the chosen on-vibe familiar tracks.
        val seedSongs =
            selectedKnown
                .ifEmpty {
                    knownPool.sortedWith(
                        compareByDescending<SongItem> { profile.songScore(it.id) }.thenBy { it.id },
                    )
                }.take(MIX_RELATED_SEED_LIMIT)
        val relatedAccumulators = LinkedHashMap<String, MixRelatedAccumulator>()
        seedSongs.forEachIndexed { seedRank, seed ->
            val seedAffinity =
                knownScoreById[seed.id]?.coerceAtLeast(0.1)
                    ?: profile.songScore(seed.id).coerceAtLeast(0.1)
            val seedWeight = seedAffinity / (1.0 + seedRank * 0.25)
            relatedBySeedId[seed.id].orEmpty().forEachIndexed { rank, candidate ->
                if (!candidate.isMixCandidate() || candidate.id == seed.id) return@forEachIndexed
                if (candidate.id in profile.knownSongIds) return@forEachIndexed
                if (candidate.id in profile.recentlyPlayedSongIds) return@forEachIndexed
                if (candidate.id in skippedSongIds || isNoiseTrack(candidate)) return@forEachIndexed
                val signature = signatureOf(candidate)
                if (signature in effectiveKnownSignatures || signature in usedSignatures) {
                    return@forEachIndexed
                }
                val artistKeys = candidate.spotifyMixArtistKeys()
                val relationDecay = 1.0 / (1.0 + rank * 0.08)
                val direct = dailySignalScore(candidate, artistKeys)
                val fallback = fallbackScore(artistKeys)
                val artistAffinity =
                    artistKeys.maxOfOrNull { key -> profile.artistScore(key) } ?: 0.0
                val contribution =
                    seedWeight * relationDecay +
                        direct * 0.60 +
                        fallback * 0.50 +
                        artistAffinity * 0.15
                val accumulator =
                    relatedAccumulators.getOrPut(signature) { MixRelatedAccumulator(candidate) }
                accumulator.record(seed.id, contribution)
            }
        }

        val relatedScored =
            relatedAccumulators
                .map { (signature, accumulator) ->
                    val song = accumulator.song
                    val artistKeys = song.spotifyMixArtistKeys()
                    val baseScore = accumulator.contributionsBySeed.values.sum()
                    val score =
                        baseScore *
                            skipMultiplierFor(artistKeys) *
                            avoidMultiplierFor(song, signature)
                    MixScoredSong(song = song, signature = signature, score = score)
                }.filter { it.score > 0.0 }
                .sortedWith(compareByDescending<MixScoredSong> { it.score }.thenBy { it.song.id })

        for (scored in relatedScored) {
            if (selectedRelated.size >= relatedTarget) break
            trySelect(scored, selectedRelated)
        }

        // Backfill any shortage prioritizing direct-period non-avoid tracks before fallback/avoid pools.
        if (selectedKnown.size + selectedRelated.size < limit) {
            fillKnownFrom(knownScoredDirectNonAvoid, limit, enforceArtistCap = true)
            fillKnownFrom(knownScoredDirectNonAvoid, limit, enforceArtistCap = false)
            fillKnownFrom(knownScoredFallbackNonAvoid, limit, enforceArtistCap = true)
            fillKnownFrom(knownScoredFallbackNonAvoid, limit, enforceArtistCap = false)
            fillKnownFrom(knownScoredDirectAvoid, limit, enforceArtistCap = true)
            fillKnownFrom(knownScoredFallbackAvoid, limit, enforceArtistCap = true)
        }
        if (selectedKnown.size + selectedRelated.size < limit) {
            for (scored in relatedScored) {
                if (selectedKnown.size + selectedRelated.size >= limit) break
                trySelect(scored, selectedRelated)
            }
        }

        val effectiveArtistCap = maxOf(maxPerArtist, artistCounts.values.maxOrNull() ?: maxPerArtist)
        val songs =
            interleaveWithArtistSpacing(
                known = selectedKnown,
                fresh = selectedRelated,
                knownRun = 2,
                freshRun = 2,
                maxPerArtist = effectiveArtistCap,
                trackSignature = { song -> signatureOf(song) },
                allowConsecutiveFallback = true,
            )
        if (songs.isEmpty()) return null
        return PlannedSpotifyMix(
            kind = SpotifyMixKind.DAYLIST,
            index = 0,
            songs = songs,
            topArtistNames = mixTopArtistNames(songs),
            daylistPeriod = period,
        )
    }

    /**
     * Interleaves familiar and fresh tracks in fixed runs while enforcing per-artist caps,
     * signature deduplication, and no back-to-back tracks by the same artist.
     */
    fun interleaveWithArtistSpacing(
        known: List<SongItem>,
        fresh: List<SongItem>,
        knownRun: Int = 3,
        freshRun: Int = 2,
        maxPerArtist: Int = 2,
        trackSignature: (SongItem) -> String = { it.id },
        allowConsecutiveFallback: Boolean = false,
    ): List<SongItem> {
        if (known.isEmpty() && fresh.isEmpty()) return emptyList()
        val knownRunSize = knownRun.coerceAtLeast(1)
        val freshRunSize = freshRun.coerceAtLeast(1)
        val artistCap = maxPerArtist.coerceAtLeast(1)
        val knownQueue = known.toMutableList()
        val freshQueue = fresh.toMutableList()
        val signatureCache = HashMap<String, String>()

        fun signatureOf(song: SongItem): String = signatureCache.getOrPut(song.id) { trackSignature(song) }

        val result = mutableListOf<SongItem>()
        val artistCounts = HashMap<String, Int>()
        val selectedSignatures = HashSet<String>()
        var lastArtistKeys = emptySet<String>()

        fun takeNext(
            queue: MutableList<SongItem>,
            allowSameArtist: Boolean = false,
        ): SongItem? {
            var index = 0
            while (index < queue.size) {
                val song = queue[index]
                val signature = signatureOf(song)
                val artistKeys = song.spotifyMixArtistKeys()
                val exceedsCap = artistKeys.any { key -> (artistCounts[key] ?: 0) >= artistCap }
                if (signature in selectedSignatures || exceedsCap) {
                    queue.removeAt(index)
                    continue
                }
                if (!allowSameArtist && lastArtistKeys.isNotEmpty() && artistKeys.any { key -> key in lastArtistKeys }) {
                    index++
                    continue
                }
                queue.removeAt(index)
                return song
            }
            return null
        }

        fun addSong(song: SongItem) {
            val signature = signatureOf(song)
            val artistKeys = song.spotifyMixArtistKeys()
            selectedSignatures += signature
            artistKeys.forEach { key -> artistCounts[key] = (artistCounts[key] ?: 0) + 1 }
            lastArtistKeys = artistKeys.toSet()
            result += song
        }

        var madeProgress = true
        while (madeProgress) {
            madeProgress = false
            repeat(knownRunSize) {
                val song = takeNext(knownQueue)
                if (song != null) {
                    addSong(song)
                    madeProgress = true
                }
            }
            repeat(freshRunSize) {
                val song = takeNext(freshQueue)
                if (song != null) {
                    addSong(song)
                    madeProgress = true
                }
            }
            if (!madeProgress && allowConsecutiveFallback) {
                val fallbackSong = takeNext(knownQueue, allowSameArtist = true) ?: takeNext(freshQueue, allowSameArtist = true)
                if (fallbackSong != null) {
                    addSong(fallbackSong)
                    madeProgress = true
                }
            }
        }
        return result
    }
}

private fun SongItem.spotifyMixArtistKeys(): List<String> = artists.map(::spotifyArtistKey).distinct().ifEmpty { listOf("song:$id") }

private fun SongItem.isMixCandidate(): Boolean = id.isNotBlank() && !isPodcast && !isNonMusicalVideo

private fun SongItem.isMixRadioSeed(): Boolean = isMixCandidate() && !isLocal && !id.startsWith("local_")

private fun pairValue(
    map: Map<Pair<String, String>, Double>,
    first: String,
    second: String,
): Double? {
    map[cooccurrenceKey(first, second)]?.takeIf { it.isFinite() }?.let { return it }
    if (first != second) {
        map[first to second]?.takeIf { it.isFinite() }?.let { return it }
        map[second to first]?.takeIf { it.isFinite() }?.let { return it }
    }
    return null
}

private fun cooccurrenceDegrees(cooccurrence: Map<Pair<String, String>, Double>): Map<String, Double> {
    val degrees = HashMap<String, Double>()
    cooccurrence.forEach { (pair, raw) ->
        if (!raw.isFinite() || raw <= 0.0) return@forEach
        val (first, second) = pair
        degrees[first] = (degrees[first] ?: 0.0) + raw
        if (second != first) {
            degrees[second] = (degrees[second] ?: 0.0) + raw
        }
    }
    return degrees
}

private fun artistSimilarity(
    first: String,
    second: String,
    pmiCooccurrence: Map<Pair<String, String>, Double>,
    cooccurrence: Map<Pair<String, String>, Double>,
    degrees: Map<String, Double>,
): Double {
    if (first == second) return 0.0
    pairValue(pmiCooccurrence, first, second)?.let { return it }
    val raw = pairValue(cooccurrence, first, second) ?: return 0.0
    val firstDegree = degrees[first] ?: 0.0
    val secondDegree = degrees[second] ?: 0.0
    val denominator = sqrt(firstDegree * secondDegree)
    return if (denominator > MIX_EPSILON) raw / denominator else 0.0
}

private fun fallbackClusterAffinity(
    artistKeys: List<String>,
    clusterArtistIds: Set<String>,
    pmiCooccurrence: Map<Pair<String, String>, Double>,
    cooccurrence: Map<Pair<String, String>, Double>,
    degrees: Map<String, Double>,
): Double {
    if (clusterArtistIds.isEmpty() || artistKeys.isEmpty()) return 0.0
    if (artistKeys.any { it in clusterArtistIds }) return 1.0
    var best = 0.0
    for (key in artistKeys) {
        val average =
            clusterArtistIds.sumOf { clusterId ->
                artistSimilarity(key, clusterId, pmiCooccurrence, cooccurrence, degrees)
            } / clusterArtistIds.size
        if (average > best) best = average
    }
    return best.coerceAtLeast(0.0)
}

private fun resolveMixClusters(
    profile: SpotifyTasteProfile,
    clusters: List<List<SpotifyArtistScore>>,
    artistPmiCooccurrence: Map<Pair<String, String>, Double>,
    maxMixes: Int = MIX_MAX_CLUSTERS,
): List<List<SpotifyArtistScore>> {
    if (clusters.isNotEmpty()) return clusters
    val positiveArtists = profile.topArtists.filter { it.score > 0.0 }
    if (positiveArtists.isEmpty()) return emptyList()
    val mixCount = dailyMixCountFor(positiveArtists.size, maxMixes)
    val pool = positiveArtists.take((mixCount * 6).coerceAtLeast(6))
    return SpotifyMixAlgorithms.clusterArtistsPmiKMedoids(
        artists = pool,
        mixCount = mixCount,
        artistPmiCooccurrence = artistPmiCooccurrence,
        artistCooccurrence = profile.artistCooccurrence,
    )
}

private fun dailyMixCountFor(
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

private fun weeklyRotationFactor(
    candidateKey: String,
    weekNumber: Long,
): Double {
    if (weekNumber <= 0L) return 1.0
    var hash = weekNumber * -7046029254386353131L
    for (ch in candidateKey) {
        hash = (hash xor ch.code.toLong()) * 1099511628211L
    }
    hash = hash xor (hash ushr 33)
    val normalized = ((hash ushr 11) and 0x1FFFFFL).toDouble() / 0x200000.toDouble()
    return 0.65 + normalized * 0.70
}

private fun weekdayFromEpochMs(timestampMs: Long): Int {
    if (timestampMs <= 0L) return 1
    val epochDay = timestampMs / SPOTIFY_DAY_MS
    val mod = ((epochDay + 3L) % 7L + 7L) % 7L
    return mod.toInt() + 1
}

private fun mixTopArtistNames(
    songs: List<SongItem>,
    limit: Int = 3,
): List<String> {
    if (limit <= 0) return emptyList()
    val counts = LinkedHashMap<String, Pair<String, Int>>()
    for (song in songs) {
        for (artist in song.artists) {
            val key = spotifyArtistKey(artist)
            val name = artist.name.trim().takeIf(String::isNotBlank) ?: continue
            val existing = counts[key]
            counts[key] = name to ((existing?.second ?: 0) + 1)
        }
    }
    return counts.values
        .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
        .map { it.first }
        .take(limit)
}
