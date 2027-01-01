package com.metrolist.shared.playlist

import com.metrolist.shared.settings.Settings
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.random.Random
import kotlin.time.Clock

@Serializable
data class PlaylistFolder(
    val id: String,
    val name: String,
    val parentId: String? = null,
)

@Serializable
data class PlaylistFolderState(
    val folders: List<PlaylistFolder> = emptyList(),
    val assignments: Map<String, String> = emptyMap(),
    val manualAssignments: Set<String> = emptySet(),
) {
    fun folder(id: String?): PlaylistFolder? = folders.firstOrNull { it.id == id }

    fun childFolders(parentId: String?): List<PlaylistFolder> = folders.filter { it.parentId == parentId }.sortedBy { it.name.lowercase() }

    fun folderOf(playlistId: String): String? = assignments[playlistId]?.takeIf { folderId -> folders.any { it.id == folderId } }

    fun playlistsUnder(folderId: String): Set<String> {
        val descendants = folders.filter { folderId in ancestorIds(it.id) }.mapTo(mutableSetOf()) { it.id }
        return assignments.filterValues { it in descendants }.keys
    }

    fun ancestorIds(folderId: String): List<String> {
        val result = mutableListOf<String>()
        val visited = mutableSetOf<String>()
        var current = folder(folderId)
        while (current != null && visited.add(current.id)) {
            result += current.id
            current = folder(current.parentId)
        }
        return result
    }

    fun pathNames(folderId: String): List<String> = ancestorIds(folderId).reversed().mapNotNull { folder(it)?.name }
}

object PlaylistFolderStore {
    private val lock = SynchronizedObject()
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(PlaylistFolderState())
    private var hydrated = false

    val state: StateFlow<PlaylistFolderState>
        get() {
            synchronized(lock) { hydrateLocked() }
            return _state.asStateFlow()
        }

    private fun hydrateLocked() {
        if (hydrated) return
        val raw = runCatching { Settings.shared.playlistFolders }.getOrNull().orEmpty()
        hydrated = true
        if (raw.isBlank()) return
        runCatching { json.decodeFromString<PlaylistFolderState>(raw) }
            .onSuccess { decoded -> _state.value = normalize(decoded) }
    }

    fun createFolder(
        name: String,
        parentId: String? = null,
    ): String? {
        val trimmed = name.trim().takeIf { it.isNotEmpty() } ?: return null
        return synchronized(lock) {
            hydrateLocked()
            val state = _state.value
            if (parentId != null && state.folder(parentId) == null) return@synchronized null
            val parent = parentId
            var id: String
            do {
                id = "folder_${Clock.System.now().toEpochMilliseconds()}_${Random.nextInt(100_000, 999_999)}"
            } while (state.folders.any { it.id == id })
            id.takeIf { updateLocked(state.copy(folders = state.folders + PlaylistFolder(id, trimmed, parent))) }
        }
    }

    fun renameFolder(
        folderId: String,
        name: String,
    ): Boolean {
        val trimmed = name.trim().takeIf { it.isNotEmpty() } ?: return false
        return synchronized(lock) {
            hydrateLocked()
            val state = _state.value
            if (state.folders.none { it.id == folderId }) return@synchronized false
            updateLocked(
                state.copy(
                    manualAssignments = state.manualAssignments + state.playlistsUnder(folderId),
                    folders =
                        state.folders.map { folder ->
                            if (folder.id == folderId) folder.copy(name = trimmed) else folder
                        },
                ),
            )
        }
    }

    fun deleteFolder(folderId: String): Boolean {
        return synchronized(lock) {
            hydrateLocked()
            val state = _state.value
            val folder = state.folder(folderId) ?: return@synchronized false
            val parentId = folder.parentId?.takeIf { id -> state.folder(id) != null }
            val folders =
                state.folders
                    .filterNot { it.id == folderId }
                    .map { candidate ->
                        if (candidate.parentId == folderId) candidate.copy(parentId = parentId) else candidate
                    }
            val assignments =
                state.assignments
                    .mapNotNull { (playlistId, assigned) ->
                        when {
                            assigned != folderId -> playlistId to assigned
                            parentId != null -> playlistId to parentId
                            else -> null
                        }
                    }.toMap()
            updateLocked(
                state.copy(
                    folders = folders,
                    assignments = assignments,
                    manualAssignments = state.manualAssignments + state.playlistsUnder(folderId),
                ),
            )
        }
    }

    fun movePlaylistToFolder(
        playlistId: String,
        folderId: String?,
    ): Boolean {
        if (playlistId.isBlank()) return false
        return synchronized(lock) {
            hydrateLocked()
            val state = _state.value
            val target = folderId?.takeIf { id -> state.folder(id) != null }
            if (folderId != null && target == null) return@synchronized false
            val assignments =
                if (target == null) {
                    state.assignments - playlistId
                } else {
                    state.assignments + (playlistId to target)
                }
            updateLocked(
                state.copy(
                    assignments = assignments,
                    manualAssignments = state.manualAssignments + playlistId,
                ),
            )
        }
    }

    fun removePlaylistFromFolder(playlistId: String): Boolean = movePlaylistToFolder(playlistId, null)

    /** Assigns a playlist to the folder path returned by Spotify, preserving manual moves. */
    fun applyImportedFolderPath(
        playlistId: String,
        folderPath: List<String>,
    ): Boolean {
        val path = folderPath.map { it.trim() }.filter { it.isNotEmpty() }
        if (playlistId.isBlank() || path.isEmpty()) return false
        return synchronized(lock) {
            hydrateLocked()
            var state = _state.value
            if (playlistId in state.manualAssignments) return@synchronized false
            var parentId: String? = null
            var ordered = state.folders
            for (segment in path) {
                val existing =
                    ordered.firstOrNull { folder ->
                        folder.parentId == parentId && folder.name.trim().equals(segment, ignoreCase = true)
                    }
                val folder =
                    existing ?: run {
                        var id: String
                        do {
                            id = "folder_${Clock.System.now().toEpochMilliseconds()}_${Random.nextInt(100_000, 999_999)}"
                        } while (ordered.any { it.id == id })
                        PlaylistFolder(id, segment, parentId).also { ordered = ordered + it }
                    }
                parentId = folder.id
            }
            state = state.copy(folders = ordered, assignments = state.assignments + (playlistId to requireNotNull(parentId)))
            updateLocked(state)
        }
    }

    private fun updateLocked(state: PlaylistFolderState): Boolean {
        val normalized = normalize(state)
        if (normalized == _state.value) return true
        if (runCatching { Settings.shared.playlistFolders = json.encodeToString(normalized) }.isFailure) return false
        _state.value = normalized
        return true
    }

    private fun normalize(state: PlaylistFolderState): PlaylistFolderState {
        val valid = state.folders.filter { it.id.isNotBlank() && it.name.isNotBlank() }.distinctBy { it.id }
        val byId = valid.associateBy { it.id }
        val folderIds = byId.keys
        val folders =
            valid.map { folder ->
                val visited = mutableSetOf(folder.id)
                var ancestor = folder.parentId
                while (ancestor != null && visited.add(ancestor)) ancestor = byId[ancestor]?.parentId
                val parent = folder.parentId?.takeIf { it in folderIds && ancestor == null }
                folder.copy(parentId = parent, name = folder.name.trim())
            }
        val assignments =
            state.assignments.filter { (playlistId, folderId) ->
                playlistId.isNotBlank() && folderId in folderIds
            }
        val manual = state.manualAssignments.filterTo(mutableSetOf()) { it.isNotBlank() }
        return PlaylistFolderState(folders = folders, assignments = assignments, manualAssignments = manual)
    }
}
