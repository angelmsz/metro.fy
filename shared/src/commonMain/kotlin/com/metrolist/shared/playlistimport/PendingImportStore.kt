package com.metrolist.shared.playlistimport

import com.metrolist.shared.settings.Settings
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.time.Clock

@Serializable
data class PendingImportTrack(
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
    fun toCsvTrack(): PlaylistImportManager.CsvTrack =
        PlaylistImportManager.CsvTrack(
            title = title,
            artist = artist,
            videoId = videoId,
            directReference = directReference,
            isResolvedLocalReference = isResolvedLocalReference,
            album = album,
            durationSeconds = durationSeconds,
            customTitle = customTitle,
            albumUri = albumUri,
            albumArtist = albumArtist,
            trackNumber = trackNumber,
            explicit = explicit,
        )
}

fun PlaylistImportManager.CsvTrack.toPendingTrack(): PendingImportTrack =
    PendingImportTrack(
        title = title,
        artist = artist,
        videoId = videoId,
        directReference = directReference,
        isResolvedLocalReference = isResolvedLocalReference,
        album = album,
        durationSeconds = durationSeconds,
        customTitle = customTitle,
        albumUri = albumUri,
        albumArtist = albumArtist,
        trackNumber = trackNumber,
        explicit = explicit,
    )

@Serializable
enum class PendingImportDestinationKind {
    LOCAL,
    FAVORITES,
    EXISTING,
    SYNCED,
}

@Serializable
enum class PendingImportPauseReason {
    RATE_LIMITED,
    YOUTUBE_UNAVAILABLE,
    NETWORK,
}

@Serializable
data class PendingImportSnapshot(
    val id: String,
    val playlistId: String? = null,
    val playlistTitle: String,
    val source: String,
    val providerName: String? = null,
    val destinationKind: PendingImportDestinationKind,
    val coverUrl: String? = null,
    val description: String? = null,
    val sourceImportId: String? = null,
    val sourceFolderPath: List<String> = emptyList(),
    val totalSourceTracks: Int,
    val importedSoFar: Int,
    val resolvedSoFar: Int,
    val remainingTracks: List<PendingImportTrack>,
    val pausedAtEpochMs: Long,
    val resumeAfterEpochMs: Long,
    val pauseReason: PendingImportPauseReason,
)

object PendingImportStore {
    private const val MAX_SNAPSHOTS = 20

    private val lock = SynchronizedObject()
    private var idCounter: Long = 0L
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    private val snapshotsState = MutableStateFlow<List<PendingImportSnapshot>>(emptyList())

    val snapshots: StateFlow<List<PendingImportSnapshot>> = snapshotsState.asStateFlow()

    init {
        reloadFromSettings()
    }

    private fun load(): List<PendingImportSnapshot> =
        runCatching {
            val raw = Settings.shared.pendingPlaylistImports
            if (raw.isBlank()) {
                emptyList()
            } else {
                json.decodeFromString<List<PendingImportSnapshot>>(raw)
            }
        }.getOrElse { emptyList() }

    private fun persist(values: List<PendingImportSnapshot>) {
        Settings.shared.pendingPlaylistImports =
            if (values.isEmpty()) "" else json.encodeToString(values)
        snapshotsState.value = values
    }

    fun list(): List<PendingImportSnapshot> =
        synchronized(lock) {
            load().also { snapshotsState.value = it }
        }

    fun nextSnapshotId(): String =
        synchronized(lock) {
            idCounter++
            "pending-${Clock.System.now().toEpochMilliseconds()}-$idCounter"
        }

    fun get(id: String): PendingImportSnapshot? = list().firstOrNull { it.id == id }

    fun findMostAdvancedMatch(
        sourceImportId: String?,
        playlistTitle: String,
    ): PendingImportSnapshot? {
        val normalizedId = sourceImportId?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedTitle = playlistTitle.trim()
        return list()
            .filter { snapshot ->
                val snapshotSourceId = snapshot.sourceImportId?.trim()?.takeIf { it.isNotEmpty() }
                if (normalizedId != null && snapshotSourceId != null) {
                    snapshotSourceId == normalizedId
                } else {
                    normalizedTitle.isNotEmpty() &&
                        snapshot.playlistTitle.trim().equals(normalizedTitle, ignoreCase = true)
                }
            }.maxWithOrNull(
                compareBy<PendingImportSnapshot>(
                    { it.importedSoFar },
                    { it.resolvedSoFar },
                    { it.pausedAtEpochMs },
                ),
            )
    }

    fun save(snapshot: PendingImportSnapshot) {
        synchronized(lock) {
            val current = load()
            val updated = current.toMutableList()
            val existingIndex = updated.indexOfFirst { it.id == snapshot.id }
            if (existingIndex >= 0) {
                updated[existingIndex] = snapshot
            } else {
                updated.add(snapshot)
            }
            persist(updated.takeLast(MAX_SNAPSHOTS))
        }
    }

    fun remove(id: String) {
        synchronized(lock) {
            val current = load()
            val updated = current.filterNot { it.id == id }
            if (updated.size != current.size) {
                persist(updated)
            } else {
                snapshotsState.value = current
            }
        }
    }

    fun removeForPlaylist(playlistId: String) {
        synchronized(lock) {
            val current = load()
            val updated = current.filterNot { it.playlistId == playlistId }
            if (updated.size != current.size) {
                persist(updated)
            } else {
                snapshotsState.value = current
            }
        }
    }

    fun clearAll() {
        synchronized(lock) {
            persist(emptyList())
        }
    }

    fun reloadFromSettings() {
        synchronized(lock) {
            snapshotsState.value = load()
        }
    }
}
