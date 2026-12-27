package com.metrolist.android.ui.metrofy

import android.content.Context
import com.metrolist.shared.model.AlbumTiny
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playlistimport.ImportSourceType
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.playlistimport.SongMatchEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class PendingReviewBatch(
    val id: String,
    val playlistId: String?,
    val playlistTitle: String,
    val provider: ImportSourceType?,
    val coverUrl: String?,
    val entries: List<PlaylistImportManager.TrackReviewEntry>,
)

object MetrofyPendingReviewStore {
    private const val PREFERENCES_NAME = "metrofy_import_reviews"
    private const val KEY_BATCHES = "batches"
    private const val MAX_BATCHES = 15

    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    private val mutableBatches = MutableStateFlow<List<PendingReviewBatch>>(emptyList())
    val batches: StateFlow<List<PendingReviewBatch>> = mutableBatches.asStateFlow()

    @Synchronized
    fun reload(context: Context) {
        mutableBatches.value = read(context)
    }

    @Synchronized
    fun save(
        context: Context,
        batch: PendingReviewBatch,
    ) {
        val current = read(context)
        val updated =
            if (batch.entries.isEmpty()) {
                current.filterNot { it.id == batch.id }
            } else {
                current.filterNot { it.id == batch.id } + batch
            }
        write(context, updated.takeLast(MAX_BATCHES))
    }

    @Synchronized
    fun remove(
        context: Context,
        batchId: String,
    ) {
        val updated = read(context).filterNot { it.id == batchId }
        write(context, updated)
    }

    private fun read(context: Context): List<PendingReviewBatch> {
        val raw = preferences(context).getString(KEY_BATCHES, null)
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json
                .decodeFromString<List<PendingReviewBatchDto>>(raw)
                .map { it.toModel() }
                .takeLast(MAX_BATCHES)
        }.getOrDefault(emptyList())
    }

    private fun write(
        context: Context,
        batches: List<PendingReviewBatch>,
    ) {
        val trimmed = batches.takeLast(MAX_BATCHES)
        val encoded = json.encodeToString(trimmed.map { it.toDto() })
        preferences(context).edit().putString(KEY_BATCHES, encoded).apply()
        mutableBatches.value = trimmed
    }

    private fun preferences(context: Context) = context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
}

@Serializable
private data class PendingReviewBatchDto(
    val id: String,
    val playlistId: String? = null,
    val playlistTitle: String = "",
    val provider: String? = null,
    val coverUrl: String? = null,
    val entries: List<PendingReviewEntryDto> = emptyList(),
)

@Serializable
private data class PendingReviewEntryDto(
    val track: PendingCsvTrackDto,
    val confidence: String? = null,
    val song: PendingSongDto? = null,
    val score: Int = 0,
    val playlistId: String? = null,
    val provider: String? = null,
    val pendingRetry: Boolean = false,
)

@Serializable
private data class PendingCsvTrackDto(
    val title: String,
    val artist: String,
    val videoId: String? = null,
    val directReference: String? = null,
    val isResolvedLocalReference: Boolean = false,
    val album: String = "",
    val durationSeconds: Long? = null,
    val customTitle: String? = null,
    val albumUri: String? = null,
    val albumArtist: String = "",
    val trackNumber: Int? = null,
    val explicit: Boolean? = null,
)

@Serializable
private data class PendingSongDto(
    val id: String,
    val title: String,
    val artists: List<PendingArtistDto> = emptyList(),
    val thumbnail: String? = null,
    val duration: Long? = null,
    val album: PendingAlbumDto? = null,
    val isExplicit: Boolean = false,
)

@Serializable
private data class PendingArtistDto(
    val id: String? = null,
    val name: String,
    val thumbnail: String? = null,
)

@Serializable
private data class PendingAlbumDto(
    val id: String? = null,
    val name: String = "",
)

private fun PendingReviewBatch.toDto() =
    PendingReviewBatchDto(
        id = id,
        playlistId = playlistId,
        playlistTitle = playlistTitle,
        provider = provider?.name,
        coverUrl = coverUrl,
        entries = entries.map { it.toDto() },
    )

private fun PendingReviewBatchDto.toModel(): PendingReviewBatch =
    PendingReviewBatch(
        id = id,
        playlistId = playlistId,
        playlistTitle = playlistTitle,
        provider = provider?.let { name -> ImportSourceType.entries.firstOrNull { it.name == name } },
        coverUrl = coverUrl,
        entries = entries.map { it.toModel() },
    )

private fun PlaylistImportManager.TrackReviewEntry.toDto() =
    PendingReviewEntryDto(
        track = track.toDto(),
        confidence = confidence?.name,
        song = song?.toDto(),
        score = score,
        playlistId = playlistId,
        provider = provider?.name,
        pendingRetry = pendingRetry,
    )

private fun PendingReviewEntryDto.toModel() =
    PlaylistImportManager.TrackReviewEntry(
        track = track.toModel(),
        confidence = confidence?.let { name -> SongMatchEngine.Confidence.entries.firstOrNull { it.name == name } },
        song = song?.toModel(),
        score = score,
        playlistId = playlistId,
        provider = provider?.let { name -> ImportSourceType.entries.firstOrNull { it.name == name } },
        pendingRetry = pendingRetry,
    )

private fun PlaylistImportManager.CsvTrack.toDto() =
    PendingCsvTrackDto(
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

private fun PendingCsvTrackDto.toModel() =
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

private fun SongItem.toDto() =
    PendingSongDto(
        id = id,
        title = title,
        artists =
            artists.map { artist ->
                PendingArtistDto(
                    id = artist.id,
                    name = artist.name,
                    thumbnail = artist.thumbnail,
                )
            },
        thumbnail = thumbnail,
        duration = duration,
        album = album?.let { PendingAlbumDto(id = it.id, name = it.name) },
        isExplicit = isExplicit,
    )

private fun PendingSongDto.toModel() =
    SongItem(
        id = id,
        title = title,
        thumbnail = thumbnail,
        artists = artists.map { ArtistTiny(id = it.id, name = it.name, thumbnail = it.thumbnail) },
        album = album?.let { AlbumTiny(id = it.id, name = it.name) },
        duration = duration,
        isExplicit = isExplicit,
    )
