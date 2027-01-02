package com.metrolist.shared.playback

import com.metrolist.shared.model.SongItem

const val QUEUE_SOURCE_ADDED_MANUALLY = "metrolist:queue-source:added-manually"
const val QUEUE_SOURCE_AUTO_MIX = "metrolist:queue-source:auto-mix"
const val QUEUE_SOURCE_RECOMMENDED = "metrolist:queue-source:recommended"
const val QUEUE_SOURCE_SMART_SHUFFLE = "metrolist:queue-source:smart-shuffle"
const val QUEUE_PLAYLIST_LIKED = "LM"

fun String?.isRecommendedQueueSource(): Boolean = this == QUEUE_SOURCE_RECOMMENDED || this == "Recommended"

fun String?.isAutoMixQueueSource(): Boolean = this == QUEUE_SOURCE_AUTO_MIX

fun String?.isSmartShuffleQueueSource(): Boolean = this == QUEUE_SOURCE_SMART_SHUFFLE

fun String?.isRecommendationGeneratedQueueSource(): Boolean = isRecommendedQueueSource() || isAutoMixQueueSource()

fun String?.isLikedQueuePlaylistId(): Boolean {
    val id = this?.removePrefix("VL") ?: return false
    return id == QUEUE_PLAYLIST_LIKED || id == "LP_LIKED" || id == "liked" || id.startsWith("$QUEUE_PLAYLIST_LIKED:")
}

fun SongItem.asManuallyAddedQueueItem(): SongItem =
    copy(
        queueSourceTitle =
            queueSourceTitle
                ?.takeUnless(String::isRecommendationGeneratedQueueSource)
                ?: QUEUE_SOURCE_ADDED_MANUALLY,
    )

private fun String?.queuePlaylistId(): String? = this?.removePrefix("VL")?.takeIf(String::isNotBlank)

private fun String?.queueAlbumId(): String? = this?.takeIf(String::isNotBlank)

fun SongItem.fromPlaylist(playlistId: String?): SongItem =
    playlistId.queuePlaylistId()?.let { copy(queuePlaylistId = it, queueAlbumId = null) } ?: this

fun List<SongItem>.fromPlaylist(playlistId: String?): List<SongItem> {
    val id = playlistId.queuePlaylistId() ?: return this
    return map { it.copy(queuePlaylistId = id, queueAlbumId = null) }
}

fun SongItem.fromAlbum(albumId: String?): SongItem = albumId.queueAlbumId()?.let { copy(queueAlbumId = it, queuePlaylistId = null) } ?: this

fun List<SongItem>.fromAlbum(albumId: String?): List<SongItem> {
    val id = albumId.queueAlbumId() ?: return this
    return map { it.copy(queueAlbumId = id, queuePlaylistId = null) }
}
