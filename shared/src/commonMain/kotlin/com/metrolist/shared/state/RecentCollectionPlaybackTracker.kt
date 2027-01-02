package com.metrolist.shared.state

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.Clock

object RecentCollectionPlaybackTracker {
    private const val MAX_RECENT_COLLECTIONS = 120
    private const val PLAYLIST_PREFIX = "p"
    private const val ALBUM_PREFIX = "a"

    private val lock = SynchronizedObject()
    private val _playlistLastPlays = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val _albumLastPlays = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val playlistLastPlaysFlow = _playlistLastPlays.asStateFlow()
    private val albumLastPlaysFlow = _albumLastPlays.asStateFlow()
    private var hydrated = false

    val playlistLastPlays: StateFlow<Map<String, Long>>
        get() {
            ensureHydrated()
            return playlistLastPlaysFlow
        }

    val albumLastPlays: StateFlow<Map<String, Long>>
        get() {
            ensureHydrated()
            return albumLastPlaysFlow
        }

    fun recordPlaylistPlay(
        playlistId: String?,
        timestampMs: Long = currentTimeMs(),
    ) = record(playlistId, timestampMs, _playlistLastPlays)

    fun recordAlbumPlay(
        albumId: String?,
        timestampMs: Long = currentTimeMs(),
    ) = record(albumId, timestampMs, _albumLastPlays)

    fun recordPlayback(
        song: SongItem,
        timestampMs: Long = currentTimeMs(),
    ) {
        val playlistId = song.queuePlaylistId?.takeIf { it.isNotBlank() }
        if (playlistId != null) {
            recordPlaylistPlay(playlistId, timestampMs)
        } else {
            recordAlbumPlay(song.queueAlbumId, timestampMs)
        }
    }

    private fun currentTimeMs(): Long = Clock.System.now().toEpochMilliseconds()

    private fun ensureHydrated() {
        synchronized(lock) { hydrateLocked() }
    }

    private fun hydrateLocked() {
        if (hydrated) return
        val stored = runCatching { Settings.shared.recentPlayedCollections }.getOrNull() ?: return
        hydrated = true
        if (stored.isEmpty()) return
        runCatching { decodeRecentPlayedCollections(stored) }.onSuccess { (playlists, albums) ->
            _playlistLastPlays.value = playlists
            _albumLastPlays.value = albums
        }
    }

    private fun record(
        collectionId: String?,
        timestampMs: Long,
        target: MutableStateFlow<Map<String, Long>>,
    ) {
        val id = collectionId?.takeIf { it.isNotBlank() } ?: return
        if ('\n' in id || '\r' in id) return
        ensureHydrated()
        synchronized(lock) {
            val current = target.value
            val existing = current[id]
            val updatedTimestamp = if (existing == null) timestampMs else maxOf(existing, timestampMs)
            if (existing != null && updatedTimestamp == existing) return
            target.value = trimMostRecent(current + (id to updatedTimestamp))
            persistLocked()
        }
    }

    private fun persistLocked() {
        if (!hydrated) hydrateLocked()
        if (!hydrated) return
        val encoded = encodeRecentPlayedCollections(_playlistLastPlays.value, _albumLastPlays.value)
        runCatching { Settings.shared.recentPlayedCollections = encoded }
    }

    private fun encodeRecentPlayedCollections(
        playlists: Map<String, Long>,
        albums: Map<String, Long>,
    ): String =
        buildList {
            playlists.forEach { (id, timestampMs) ->
                if (id.isNotBlank() && '\n' !in id && '\r' !in id) add("$PLAYLIST_PREFIX:$id=$timestampMs")
            }
            albums.forEach { (id, timestampMs) ->
                if (id.isNotBlank() && '\n' !in id && '\r' !in id) add("$ALBUM_PREFIX:$id=$timestampMs")
            }
        }.joinToString("\n")

    private fun decodeRecentPlayedCollections(raw: String): Pair<Map<String, Long>, Map<String, Long>> {
        val playlists = mutableMapOf<String, Long>()
        val albums = mutableMapOf<String, Long>()
        raw.lineSequence().forEach { line ->
            if (line.isBlank()) return@forEach
            val separator = line.lastIndexOf('=')
            if (separator <= 2) return@forEach
            val prefixAndId = line.substring(0, separator)
            val timestampMs = line.substring(separator + 1).toLongOrNull() ?: return@forEach
            val prefix = prefixAndId.substringBefore(':')
            val id = prefixAndId.substringAfter(':', missingDelimiterValue = "")
            if (id.isBlank()) return@forEach
            val target =
                when (prefix) {
                    PLAYLIST_PREFIX -> playlists
                    ALBUM_PREFIX -> albums
                    else -> return@forEach
                }
            val existing = target[id]
            if (existing == null || timestampMs > existing) target[id] = timestampMs
        }
        return trimMostRecent(playlists) to trimMostRecent(albums)
    }

    private fun trimMostRecent(values: Map<String, Long>): Map<String, Long> {
        if (values.size <= MAX_RECENT_COLLECTIONS) return values
        return values.entries
            .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
            .take(MAX_RECENT_COLLECTIONS)
            .associate { it.key to it.value }
    }
}

internal fun mergeLastPlayMaps(
    databaseLastPlays: Map<String, Long>,
    recentLastPlays: Map<String, Long>,
): Map<String, Long> {
    if (recentLastPlays.isEmpty()) return databaseLastPlays
    val merged = LinkedHashMap<String, Long>(databaseLastPlays.size + recentLastPlays.size)
    merged.putAll(databaseLastPlays)
    recentLastPlays.forEach { (id, timestampMs) ->
        val existing = merged[id]
        if (existing == null || timestampMs > existing) merged[id] = timestampMs
    }
    return merged
}
