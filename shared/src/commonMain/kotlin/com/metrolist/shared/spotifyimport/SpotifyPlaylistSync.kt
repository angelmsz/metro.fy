package com.metrolist.shared.spotifyimport

import com.metrolist.shared.db.entities.ImportTrackMatch
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.db.entities.PlaylistSongMap
import com.metrolist.shared.playlistimport.ImportManualMatchOverrides
import com.metrolist.shared.playlistimport.ImportSourceType
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.settings.Settings
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import meow.nyx.spotlib.TrackItem

const val SPOTIFY_SYNC_IMPORT_SOURCE_PREFIX = "spotify:spotify:playlist:"
private const val SPOTIFY_SYNC_PLAYLIST_URI_PREFIX = "spotify:playlist:"
private val LIKED_PLAYLIST_IDS =
    setOf(
        PlaylistEntity.LIKED_PLAYLIST_ID,
        PlaylistEntity.DOWNLOADED_PLAYLIST_ID,
        PlaylistEntity.WEEKLY_MOST_PLAYLIST_ID,
        PlaylistEntity.MONTHLY_MOST_PLAYLIST_ID,
        "favorites",
        "liked",
        "LM",
    )

fun String?.isConcreteSpotifyPlaylistUri(): Boolean =
    this != null &&
        startsWith(SPOTIFY_SYNC_PLAYLIST_URI_PREFIX) &&
        substringAfter(SPOTIFY_SYNC_PLAYLIST_URI_PREFIX).isNotBlank()

fun String?.isConcreteSpotifyImportSource(): Boolean =
    this != null &&
        startsWith(SPOTIFY_SYNC_IMPORT_SOURCE_PREFIX) &&
        substringAfter(SPOTIFY_SYNC_IMPORT_SOURCE_PREFIX).isNotBlank()

fun PlaylistEntity.isEligibleLocalSpotifySyncPlaylist(
    expectedPlaylistId: String,
    expectedImportSourceId: String?,
): Boolean =
    id == expectedPlaylistId &&
        isLocal &&
        browseId.isNullOrBlank() &&
        isEditable &&
        id !in LIKED_PLAYLIST_IDS &&
        expectedImportSourceId.isConcreteSpotifyImportSource() &&
        importSourceId == expectedImportSourceId

enum class SpotifySyncErrorKind {
    AMBIGUOUS,
    STALE_REMOTE,
    STALE_LOCAL,
    RESOLUTION_INCOMPLETE,
    NOT_LINKED,
    GENERIC,
}

class SpotifyPlaylistSyncException(
    val kind: SpotifySyncErrorKind,
    message: String = kind.name,
    cause: Throwable? = null,
) : Exception(message, cause)

enum class SpotifySyncConflictKind {
    LOCAL_ORDER_CHANGED,
    LOCAL_ROW_REMOVED,
}

@Serializable
data class SpotifySyncBaselineEntry(
    val uri: String,
    val uid: String? = null,
    val trackKey: String,
    val mappingId: Int,
    val songId: String? = null,
)

@Serializable
data class SpotifySyncBaseline(
    val importSourceId: String? = null,
    val entries: List<SpotifySyncBaselineEntry> = emptyList(),
)

object SpotifyPlaylistSyncBaselineStore {
    private val lock = SynchronizedObject()
    private val json = Json { ignoreUnknownKeys = true }

    private fun load(): MutableMap<String, SpotifySyncBaseline> {
        val raw = Settings.shared.spotifyPlaylistSyncBaselines
        if (raw.isBlank()) return mutableMapOf()
        val decoded =
            runCatching { json.decodeFromString<Map<String, SpotifySyncBaseline>>(raw) }.getOrNull()
        if (decoded != null) return decoded.toMutableMap()
        val legacy = runCatching { json.decodeFromString<Map<String, List<SpotifySyncBaselineEntry>>>(raw) }.getOrNull()
        return legacy?.mapValues { (_, entries) -> SpotifySyncBaseline(importSourceId = null, entries = entries) }?.toMutableMap()
            ?: mutableMapOf()
    }

    private fun save(values: Map<String, SpotifySyncBaseline>) {
        Settings.shared.spotifyPlaylistSyncBaselines = if (values.isEmpty()) "" else json.encodeToString(values)
    }

    fun get(playlistId: String): List<SpotifySyncBaselineEntry> = get(playlistId, expectedImportSourceId = null)

    fun get(
        playlistId: String,
        expectedImportSourceId: String?,
    ): List<SpotifySyncBaselineEntry> =
        synchronized(lock) {
            val stored = load()[playlistId] ?: return@synchronized emptyList()
            if (expectedImportSourceId != null && stored.importSourceId != expectedImportSourceId) {
                return@synchronized emptyList()
            }
            stored.entries
        }

    fun save(
        playlistId: String,
        importSourceId: String,
        entries: List<SpotifySyncBaselineEntry>,
    ) {
        require(playlistId.isNotBlank()) { "playlistId must not be blank" }
        require(importSourceId.isConcreteSpotifyImportSource()) { "Expected a linked Spotify playlist import source" }
        synchronized(lock) {
            val values = load()
            if (entries.isEmpty()) {
                values.remove(playlistId)
            } else {
                values[playlistId] = SpotifySyncBaseline(importSourceId = importSourceId, entries = entries)
            }
            save(values)
        }
    }
}

data class LocalPlaylistRow(
    val mappingId: Int,
    val songId: String,
    val position: Int = 0,
)

data class SpotifySyncAddition(
    val occurrenceIndex: Int,
    val trackKey: String,
    val uri: String,
    val uid: String?,
    val title: String,
    val artist: String,
    val album: String,
    val durationSeconds: Long?,
    val albumUri: String?,
    val albumArtist: String,
    val trackNumber: Int?,
    val explicit: Boolean?,
) {
    fun toCsvTrack(): PlaylistImportManager.CsvTrack =
        PlaylistImportManager.CsvTrack(
            title = title,
            artist = artist,
            videoId = null,
            album = album,
            durationSeconds = durationSeconds,
            albumUri = albumUri,
            albumArtist = albumArtist,
            trackNumber = trackNumber,
            explicit = explicit,
        )
}

data class SpotifySyncRemoval(
    val mappingId: Int,
    val songId: String,
    val trackKey: String,
)

data class SpotifySyncConflict(
    val kind: SpotifySyncConflictKind,
    val songId: String? = null,
)

data class SpotifySyncOccurrenceRef(
    val uri: String,
    val uid: String?,
    val trackKey: String,
)

sealed interface SpotifySyncFinalRow {
    val occurrenceRef: SpotifySyncOccurrenceRef?

    data class Existing(
        val mappingId: Int,
        val songId: String,
        val localOnly: Boolean,
        override val occurrenceRef: SpotifySyncOccurrenceRef? = null,
    ) : SpotifySyncFinalRow

    data class New(
        val occurrenceIndex: Int,
        override val occurrenceRef: SpotifySyncOccurrenceRef,
    ) : SpotifySyncFinalRow
}

data class SpotifySyncMatchAssignment(
    val trackKey: String,
    val existingMappingId: Int? = null,
    val occurrenceIndex: Int? = null,
)

data class SpotifySyncPlan(
    val playlistId: String,
    val fingerprint: String,
    val additions: List<SpotifySyncAddition>,
    val removals: List<SpotifySyncRemoval>,
    val finalRows: List<SpotifySyncFinalRow>,
    val conflicts: List<SpotifySyncConflict>,
    val orderChanges: Int,
    val localOnlyMappingIds: List<Int>,
    val matchAssignments: List<SpotifySyncMatchAssignment>,
    val sourceMappingIds: Set<Int>,
    val sourceMappingOrder: List<Int>,
    val remoteCount: Int,
    val localCount: Int,
    val baselineUsed: Boolean,
    val importSourceId: String? = null,
    val sourceRows: List<LocalPlaylistRow> = emptyList(),
    val sourceMatches: List<ImportTrackMatch> = emptyList(),
    val sourceBaseline: List<SpotifySyncBaselineEntry> = emptyList(),
    val needsBaseline: Boolean = sourceBaseline.isEmpty(),
) {
    val hasChanges: Boolean
        get() = additions.isNotEmpty() || removals.isNotEmpty() || orderChanges > 0

    val hasConflicts: Boolean get() = conflicts.isNotEmpty()
}

object SpotifyPlaylistSync {
    fun fromTrackItem(track: TrackItem): SpotifySyncAddition =
        SpotifySyncAddition(
            occurrenceIndex = 0,
            trackKey = trackKey(track),
            uri = track.uri,
            uid = track.uid,
            title = track.name.trim(),
            artist = track.artists.joinToString(", ").trim(),
            album = track.album.orEmpty(),
            durationSeconds = track.durationMs?.div(1000),
            albumUri = track.albumUri,
            albumArtist = track.albumArtists.joinToString(", ").trim(),
            trackNumber = track.trackNumber,
            explicit = track.explicit,
        )

    fun trackKey(track: TrackItem): String =
        PlaylistImportManager
            .CsvTrack(
                title = track.name.trim(),
                artist = track.artists.joinToString(", ").trim(),
                videoId = null,
                album = track.album.orEmpty(),
                durationSeconds = track.durationMs?.div(1000),
                albumUri = track.albumUri,
                albumArtist = track.albumArtists.joinToString(", ").trim(),
                trackNumber = track.trackNumber,
                explicit = track.explicit,
            ).matchKey()

    fun fingerprint(tracks: List<TrackItem>): String =
        buildString {
            append(tracks.size)
            tracks.forEachIndexed { index, track ->
                append('\n')
                append(index)
                append(':')
                append(track.uri)
                append(':')
                append(track.uid.orEmpty())
                append(':')
                append(trackKey(track))
            }
        }

    fun plan(
        playlistId: String,
        localRows: List<LocalPlaylistRow>,
        matches: List<ImportTrackMatch>,
        baseline: List<SpotifySyncBaselineEntry>,
        remoteTracks: List<TrackItem>,
        manualOverrides: Map<String, String> = emptyMap(),
        importSourceId: String? = null,
    ): SpotifySyncPlan {
        if (importSourceId != null && !importSourceId.isConcreteSpotifyImportSource()) {
            throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.NOT_LINKED, "Expected a concrete linked Spotify playlist")
        }
        val sortedLocal = localRows.sortedWith(compareBy<LocalPlaylistRow> { it.position }.thenBy { it.mappingId })
        if (sortedLocal.mapTo(mutableSetOf()) { it.mappingId }.size != sortedLocal.size) {
            throw SpotifyPlaylistSyncException(SpotifySyncErrorKind.AMBIGUOUS, "Duplicate local mapping ids")
        }
        val localById = sortedLocal.associateBy(LocalPlaylistRow::mappingId)
        val matchesByKey = matches.associate { it.trackKey to it.songId }
        val overrides =
            manualOverrides
                .ifEmpty { ImportManualMatchOverrides.overridesForProvider(ImportSourceType.SPOTIFY.name) }
                .filterValues { it.isNotBlank() }
        val effectiveMatch = matchesByKey.toMutableMap()
        effectiveMatch.putAll(overrides)
        val overrideKeys = overrides.keys
        val remote =
            remoteTracks.mapIndexed { index, track ->
                val key = trackKey(track)
                Triple(
                    index,
                    track,
                    SpotifySyncOccurrenceRef(track.uri, track.uid, key),
                )
            }
        val remoteKeys = remote.mapTo(mutableSetOf()) { it.third.trackKey }
        val fingerprint = fingerprint(remoteTracks)
        val distinctUrisByKey =
            remote.groupBy { it.third.trackKey }.mapValues { (_, rows) -> rows.map { it.second.uri }.distinct() }
        for (uris in distinctUrisByKey.values) {
            if (uris.size > 1) {
                throw SpotifyPlaylistSyncException(
                    SpotifySyncErrorKind.AMBIGUOUS,
                    "Multiple Spotify URIs share one import key",
                )
            }
        }

        val consumedBaseline = BooleanArray(baseline.size)
        val baselineByUid = HashMap<Pair<String, String>, ArrayDeque<Int>>()
        val baselineByUri = HashMap<String, ArrayDeque<Int>>()
        val baselineByUriWithoutUid = HashMap<String, ArrayDeque<Int>>()
        baseline.forEachIndexed { index, entry ->
            baselineByUri.getOrPut(entry.uri) { ArrayDeque() }.add(index)
            val uid = entry.uid?.takeIf { it.isNotBlank() }
            if (uid == null) {
                baselineByUriWithoutUid.getOrPut(entry.uri) { ArrayDeque() }.add(index)
            } else {
                baselineByUid.getOrPut(entry.uri to uid) { ArrayDeque() }.add(index)
            }
        }

        fun takeExactUidBaseline(
            uri: String,
            uid: String,
        ): Int? {
            val queue = baselineByUid[uri to uid] ?: return null
            while (queue.isNotEmpty()) {
                val index = queue.removeFirst()
                if (!consumedBaseline[index]) return index
            }
            return null
        }

        fun takeLegacyUriBaseline(uri: String): Int? {
            val queue = baselineByUriWithoutUid[uri] ?: return null
            while (queue.isNotEmpty()) {
                val index = queue.removeFirst()
                if (!consumedBaseline[index]) return index
            }
            return null
        }

        fun unconsumedBaselineForUri(uri: String): List<Int> = baselineByUri[uri]?.filterNot { consumedBaseline[it] }.orEmpty()

        fun takeAnyUriBaseline(
            uri: String,
            uid: String?,
            allowDifferentUid: Boolean,
        ): Int? {
            val candidates = unconsumedBaselineForUri(uri)
            if (candidates.isEmpty()) return null
            if (uid.isNullOrBlank()) {
                val distinctNonBlankUids =
                    candidates.mapNotNull { baseline[it].uid?.takeIf(String::isNotBlank) }.toSet()
                if (distinctNonBlankUids.size > 1) {
                    throw SpotifyPlaylistSyncException(
                        SpotifySyncErrorKind.AMBIGUOUS,
                        "Remote occurrence lacks UID while baseline has multiple UIDs",
                    )
                }
            } else if (allowDifferentUid) {
                val withDifferentUid =
                    candidates.filter { entry ->
                        val baselineUid = baseline[entry].uid?.takeIf(String::isNotBlank)
                        baselineUid != null && baselineUid != uid
                    }
                if (withDifferentUid.isNotEmpty()) {
                    val distinctNonBlankUids =
                        withDifferentUid.mapNotNull { baseline[it].uid?.takeIf(String::isNotBlank) }.toSet()
                    if (distinctNonBlankUids.size > 1 || candidates.size > 1) {
                        throw SpotifyPlaylistSyncException(
                            SpotifySyncErrorKind.AMBIGUOUS,
                            "UID changed while multiple unmatched occurrences share one URI",
                        )
                    }
                    return withDifferentUid.single()
                }
            }
            return candidates.first()
        }

        val usedLocalIds = mutableSetOf<Int>()
        val mappingByOccurrence = arrayOfNulls<LocalPlaylistRow>(remote.size)
        val additions = mutableListOf<SpotifySyncAddition>()
        val matchAssignments = mutableListOf<SpotifySyncMatchAssignment>()
        val conflicts = mutableListOf<SpotifySyncConflict>()
        val remainingBySongId = HashMap<String, ArrayDeque<LocalPlaylistRow>>()
        sortedLocal.forEach { row -> remainingBySongId.getOrPut(row.songId) { ArrayDeque() }.add(row) }
        val remainingMappedCounts = mutableMapOf<String, Int>()
        remote.forEach { (_, _, ref) ->
            effectiveMatch[ref.trackKey]?.let { songId ->
                remainingMappedCounts[songId] = (remainingMappedCounts[songId] ?: 0) + 1
            }
        }

        fun consumeBaseline(index: Int): LocalPlaylistRow? {
            consumedBaseline[index] = true
            val entry = baseline[index]
            val row = localById[entry.mappingId] ?: return null
            if (row.mappingId in usedLocalIds) {
                throw SpotifyPlaylistSyncException(
                    SpotifySyncErrorKind.AMBIGUOUS,
                    "Baseline assigns one local row more than once",
                )
            }
            usedLocalIds += row.mappingId
            return row
        }

        fun takeUnusedRow(songId: String): LocalPlaylistRow? {
            val queue = remainingBySongId[songId] ?: return null
            while (queue.isNotEmpty()) {
                val row = queue.first()
                if (row.mappingId in usedLocalIds) {
                    queue.removeFirst()
                    continue
                }
                queue.removeFirst()
                return row
            }
            return null
        }

        for ((index, track, ref) in remote) {
            val uid = ref.uid?.takeIf(String::isNotBlank)
            val baselineRow: LocalPlaylistRow? =
                if (uid != null) {
                    val exact = takeExactUidBaseline(ref.uri, uid)
                    if (exact != null) {
                        consumeBaseline(exact)
                    } else {
                        val legacy = takeLegacyUriBaseline(ref.uri)
                        if (legacy != null) {
                            consumeBaseline(legacy)
                        } else {
                            val uriFallback = takeAnyUriBaseline(ref.uri, uid, allowDifferentUid = true)
                            if (uriFallback != null) consumeBaseline(uriFallback) else null
                        }
                    }
                } else {
                    val any = takeAnyUriBaseline(ref.uri, null, allowDifferentUid = false)
                    if (any != null) consumeBaseline(any) else null
                }
            if (baselineRow != null) {
                mappingByOccurrence[index] = baselineRow
                matchAssignments += SpotifySyncMatchAssignment(ref.trackKey, existingMappingId = baselineRow.mappingId)
                effectiveMatch[ref.trackKey]?.let { songId ->
                    remainingMappedCounts[songId] = ((remainingMappedCounts[songId] ?: 1) - 1).coerceAtLeast(0)
                }
                continue
            }
            val mappedSongId = effectiveMatch[ref.trackKey]
            if (mappedSongId != null) {
                if (baseline.isEmpty() && ref.trackKey in overrideKeys) {
                    val candidateCount =
                        remainingBySongId[mappedSongId]?.count { row -> row.mappingId !in usedLocalIds } ?: 0
                    val remaining = remainingMappedCounts[mappedSongId] ?: 0
                    if (candidateCount > remaining) {
                        throw SpotifyPlaylistSyncException(
                            SpotifySyncErrorKind.AMBIGUOUS,
                            "Manual match does not identify one local occurrence",
                        )
                    }
                }
                val row = if (ref.trackKey in matchesByKey) takeUnusedRow(mappedSongId) else null
                if (row != null) {
                    mappingByOccurrence[index] = row
                    usedLocalIds += row.mappingId
                    matchAssignments += SpotifySyncMatchAssignment(ref.trackKey, existingMappingId = row.mappingId)
                    remainingMappedCounts[mappedSongId] = ((remainingMappedCounts[mappedSongId] ?: 1) - 1).coerceAtLeast(0)
                    continue
                }
                if (ref.trackKey in matchesByKey) {
                    conflicts += SpotifySyncConflict(SpotifySyncConflictKind.LOCAL_ROW_REMOVED, mappedSongId)
                }
            }
            additions += fromTrackItem(track).copy(occurrenceIndex = index)
            matchAssignments += SpotifySyncMatchAssignment(ref.trackKey, occurrenceIndex = index)
            effectiveMatch[ref.trackKey]?.let { songId ->
                remainingMappedCounts[songId] = ((remainingMappedCounts[songId] ?: 1) - 1).coerceAtLeast(0)
            }
        }

        val removalById = linkedMapOf<Int, SpotifySyncRemoval>()
        baseline.forEachIndexed { index, entry ->
            if (consumedBaseline[index]) return@forEachIndexed
            val row = localById[entry.mappingId] ?: return@forEachIndexed
            if (row.mappingId in usedLocalIds) {
                throw SpotifyPlaylistSyncException(
                    SpotifySyncErrorKind.AMBIGUOUS,
                    "Baseline removal targets a row used by the remote playlist",
                )
            }
            if (removalById.containsKey(row.mappingId)) {
                throw SpotifyPlaylistSyncException(
                    SpotifySyncErrorKind.AMBIGUOUS,
                    "Duplicate baseline removal for one local row",
                )
            }
            val expectedSongId = entry.songId ?: effectiveMatch[entry.trackKey]
            if (expectedSongId != null && row.songId != expectedSongId) {
                // Local correction changed this row after the baseline was recorded; keep it.
                return@forEachIndexed
            }
            removalById[row.mappingId] = SpotifySyncRemoval(row.mappingId, row.songId, entry.trackKey)
        }
        val baselineKeys = baseline.mapTo(mutableSetOf()) { it.trackKey }
        val staleBySongId =
            // Provider-wide manual matches are not evidence that a row was imported into this playlist.
            matchesByKey
                .filterKeys { it !in remoteKeys && it !in baselineKeys }
                .entries
                .groupBy({ it.value }, { it.key })
        for ((songId, staleKeys) in staleBySongId) {
            val rows =
                remainingBySongId[songId]
                    ?.filter { row -> row.mappingId !in usedLocalIds && row.mappingId !in removalById }
                    .orEmpty()
            if (rows.size > staleKeys.size) {
                throw SpotifyPlaylistSyncException(
                    SpotifySyncErrorKind.AMBIGUOUS,
                    "Ambiguous local occurrence for removed Spotify key",
                )
            }
            rows.forEach { row ->
                removalById[row.mappingId] = SpotifySyncRemoval(row.mappingId, row.songId, staleKeys.first())
            }
        }
        val removalIds = removalById.keys
        val localOnlyRows = sortedLocal.filter { it.mappingId !in usedLocalIds && it.mappingId !in removalIds }

        if (baseline.isNotEmpty()) {
            val baselineOrder =
                baseline.mapNotNull { entry ->
                    localById[entry.mappingId]?.takeIf { it.mappingId in usedLocalIds }?.mappingId
                }
            val currentOrder = sortedLocal.mapNotNull { row -> row.mappingId.takeIf { it in usedLocalIds } }
            if (baselineOrder != currentOrder) {
                conflicts += SpotifySyncConflict(SpotifySyncConflictKind.LOCAL_ORDER_CHANGED)
            }
            baseline.forEach { entry ->
                if (entry.trackKey in remoteKeys && localById[entry.mappingId] == null) {
                    conflicts += SpotifySyncConflict(SpotifySyncConflictKind.LOCAL_ROW_REMOVED)
                }
            }
        }

        val importedFinalRows: List<SpotifySyncFinalRow> =
            remote.map { (index, _, ref) ->
                val matched = mappingByOccurrence[index]
                if (matched != null) {
                    SpotifySyncFinalRow.Existing(
                        mappingId = matched.mappingId,
                        songId = matched.songId,
                        localOnly = false,
                        occurrenceRef = ref,
                    )
                } else {
                    SpotifySyncFinalRow.New(occurrenceIndex = index, occurrenceRef = ref)
                }
            }
        val anchorsByPosition = HashMap<Int, MutableList<SpotifySyncFinalRow.Existing>>()
        var usedBefore = 0
        for (row in sortedLocal) {
            when {
                row.mappingId in usedLocalIds -> {
                    usedBefore++
                }

                row.mappingId !in removalIds -> {
                    val position = usedBefore.coerceIn(0, importedFinalRows.size)
                    anchorsByPosition.getOrPut(position) { mutableListOf() } +=
                        SpotifySyncFinalRow.Existing(row.mappingId, row.songId, localOnly = true)
                }
            }
        }
        val finalRows = ArrayList<SpotifySyncFinalRow>(importedFinalRows.size + localOnlyRows.size)
        for (index in 0..importedFinalRows.size) {
            anchorsByPosition[index]?.let(finalRows::addAll)
            if (index < importedFinalRows.size) finalRows += importedFinalRows[index]
        }

        val desiredImportedOrder =
            finalRows.mapNotNull { row ->
                (row as? SpotifySyncFinalRow.Existing)?.takeUnless { it.localOnly }?.mappingId
            }
        val currentImportedOrder = sortedLocal.mapNotNull { row -> row.mappingId.takeIf { it in usedLocalIds } }
        val orderChanges =
            if (currentImportedOrder.size == desiredImportedOrder.size) {
                currentImportedOrder.indices.count { currentImportedOrder[it] != desiredImportedOrder[it] }
            } else {
                maxOf(currentImportedOrder.size, desiredImportedOrder.size)
            }

        return SpotifySyncPlan(
            playlistId = playlistId,
            fingerprint = fingerprint,
            additions = additions,
            removals = removalById.values.toList(),
            finalRows = finalRows,
            conflicts = conflicts.distinct(),
            orderChanges = orderChanges,
            localOnlyMappingIds = localOnlyRows.map { it.mappingId },
            matchAssignments = matchAssignments.distinct(),
            sourceMappingIds = sortedLocal.mapTo(mutableSetOf()) { it.mappingId },
            sourceMappingOrder = sortedLocal.map { it.mappingId },
            remoteCount = remoteTracks.size,
            localCount = sortedLocal.size,
            baselineUsed = baseline.isNotEmpty(),
            importSourceId = importSourceId,
            sourceRows = sortedLocal,
            sourceMatches = matches.toList(),
            sourceBaseline = baseline.toList(),
            needsBaseline = baseline.isEmpty() && remoteTracks.isNotEmpty(),
        )
    }

    fun fromMappings(maps: List<PlaylistSongMap>): List<LocalPlaylistRow> = maps.map { LocalPlaylistRow(it.id, it.songId, it.position) }
}
