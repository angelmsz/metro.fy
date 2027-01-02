package com.metrolist.shared.playback

import com.metrolist.shared.model.SongItem
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

object StoredQueueSnapshotSerializer : KSerializer<MusicQueueSnapshot> {
    override val descriptor: SerialDescriptor = StoredQueueSnapshot.serializer().descriptor

    override fun serialize(
        encoder: Encoder,
        value: MusicQueueSnapshot,
    ) {
        val queue = if (value.originalIndices.size == value.displayedItems.size) value else value.forRestore(true)
        val songs = queue.originalItems.distinct()
        val indices = songs.withIndex().associate { it.value to it.index }
        encoder.encodeSerializableValue(
            StoredQueueSnapshot.serializer(),
            StoredQueueSnapshot(
                songs = songs,
                playlistIds = songs.map { it.queuePlaylistId }.takeIf { ids -> ids.any { it != null } },
                albumIds = songs.map { it.queueAlbumId }.takeIf { ids -> ids.any { it != null } },
                occurrences = queue.originalItems.map(indices::getValue),
                originalIndices = queue.originalIndices,
                currentIndex = queue.currentIndex,
                isShuffled = queue.isShuffled,
                recommendationsSongsOnly = queue.recommendationsSongsOnly,
                shuffleMode = queue.shuffleMode,
            ),
        )
    }

    override fun deserialize(decoder: Decoder): MusicQueueSnapshot {
        val stored = decoder.decodeSerializableValue(StoredQueueSnapshot.serializer())
        val canonical =
            stored.songs?.let { songs ->
                val restored =
                    stored.playlistIds?.let { ids ->
                        songs.mapIndexed { index, song -> ids.getOrNull(index)?.let { song.copy(queuePlaylistId = it) } ?: song }
                    } ?: songs
                val restoredAlbums =
                    stored.albumIds?.let { ids ->
                        restored.mapIndexed { index, song -> ids.getOrNull(index)?.let { song.copy(queueAlbumId = it) } ?: song }
                    } ?: restored
                stored.occurrences.map(restoredAlbums::get)
            } ?: stored.originalItems
        val displayed = if (stored.songs != null) stored.originalIndices.map(canonical::get) else stored.displayedItems
        return MusicQueueSnapshot(
            displayed,
            canonical,
            stored.currentIndex,
            stored.isShuffled,
            stored.originalIndices,
            stored.recommendationsSongsOnly,
            stored.shuffleMode ?: if (stored.isShuffled) ShuffleMode.STANDARD else ShuffleMode.OFF,
        )
    }
}

@Serializable
private data class StoredQueueSnapshot(
    val songs: List<SongItem>? = null,
    val playlistIds: List<String?>? = null,
    val albumIds: List<String?>? = null,
    val occurrences: List<Int> = emptyList(),
    val originalIndices: List<Int> = emptyList(),
    val currentIndex: Int = -1,
    val isShuffled: Boolean = false,
    val recommendationsSongsOnly: Boolean = false,
    val shuffleMode: ShuffleMode? = null,
    val displayedItems: List<SongItem> = emptyList(),
    val originalItems: List<SongItem> = emptyList(),
)

fun MusicQueueSnapshot.hasSameStructure(other: MusicQueueSnapshot): Boolean =
    isShuffled == other.isShuffled && recommendationsSongsOnly == other.recommendationsSongsOnly &&
        shuffleMode == other.shuffleMode &&
        (displayedItems === other.displayedItems || displayedItems == other.displayedItems) &&
        (originalItems === other.originalItems || originalItems == other.originalItems) &&
        (originalIndices === other.originalIndices || originalIndices == other.originalIndices)
