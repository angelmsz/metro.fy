package com.metrolist.shared.spotifyimport

import com.metrolist.shared.playlistimport.CsvColumnMapping
import com.metrolist.shared.playlistimport.CsvPlaylist
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.utils.decodeHtmlEntities
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class SpotifyExportTrack(
    val title: String,
    val artist: String = "",
    val album: String = "",
    val uri: String? = null,
    val durationSeconds: Long? = null,
) {
    fun toCsvTrack(): PlaylistImportManager.CsvTrack =
        PlaylistImportManager.CsvTrack(
            title = title,
            artist = artist,
            videoId = null,
            directReference = uri?.takeIf(String::isNotBlank),
            album = album,
            durationSeconds = durationSeconds,
        )
}

data class SpotifyExportAlbum(
    val title: String,
    val artist: String = "",
    val uri: String? = null,
)

data class SpotifyExportArtist(
    val name: String,
    val uri: String? = null,
)

data class SpotifyExportPlaylist(
    val name: String,
    val description: String = "",
    val coverUrl: String? = null,
    val tracks: List<SpotifyExportTrack> = emptyList(),
)

data class SpotifyExportData(
    val playlists: List<SpotifyExportPlaylist> = emptyList(),
    val likedTracks: List<SpotifyExportTrack> = emptyList(),
    val albums: List<SpotifyExportAlbum> = emptyList(),
    val artists: List<SpotifyExportArtist> = emptyList(),
    val streamingHistory: List<SpotifyExportTrack> = emptyList(),
) {
    val isEmpty: Boolean
        get() =
            playlists.isEmpty() && likedTracks.isEmpty() && albums.isEmpty() && artists.isEmpty() &&
                streamingHistory.isEmpty()
}

/** Parses the files inside Spotify's downloadable account data export. */
object SpotifyExportParser {
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    fun isSpotifyExport(
        fileName: String,
        text: String,
    ): Boolean {
        val normalizedName = fileName.substringAfterLast('/').substringAfterLast('\\').lowercase()
        val trimmed = text.removePrefix("\uFEFF").trimStart()
        return when {
            normalizedName.startsWith("yourlibrary") && normalizedName.endsWith(".json") -> {
                true
            }

            normalizedName.startsWith("playlist") && normalizedName.endsWith(".json") -> {
                isPlaylistExport(trimmed) || isYourLibraryExport(trimmed)
            }

            normalizedName.startsWith("streaminghistory") && normalizedName.endsWith(".json") -> {
                isStreamingHistoryExport(trimmed)
            }

            normalizedName.endsWith(".json") -> {
                isPlaylistExport(trimmed) || isYourLibraryExport(trimmed)
            }

            else -> {
                false
            }
        }
    }

    fun parse(
        fileName: String,
        text: String,
    ): SpotifyExportData {
        val trimmed = text.removePrefix("\uFEFF").trim()
        if (trimmed.isEmpty()) return SpotifyExportData()
        val root =
            runCatching { json.parseToJsonElement(trimmed) }.getOrNull()
                ?: return parseDelimited(fileName, trimmed)
        return when (root) {
            is JsonObject -> parseJsonObject(root)
            is JsonArray -> SpotifyExportData(streamingHistory = parseStreamingHistoryArray(root))
            else -> SpotifyExportData()
        }
    }

    fun isExportifyCsv(text: String): Boolean {
        val header =
            text
                .removePrefix("\uFEFF")
                .lineSequence()
                .firstOrNull()
                ?.lowercase() ?: return false
        return "track name" in header && ("track uri" in header || "artist name" in header)
    }

    fun parseCsv(text: String): List<PlaylistImportManager.CsvTrack> {
        val csv = CsvPlaylist.parse(text)
        if (csv.rows.isEmpty()) return emptyList()
        return csv.tracks(csv.guessMapping())
    }

    fun guessedCsvMapping(text: String): CsvColumnMapping? {
        val csv = CsvPlaylist.parse(text)
        return csv.guessMapping().takeIf { it.isValid(csv.columnCount) }
    }

    private fun parseDelimited(
        fileName: String,
        text: String,
    ): SpotifyExportData {
        if (!fileName.endsWith(".csv", ignoreCase = true) && ',' !in text && ';' !in text) {
            return SpotifyExportData()
        }
        val tracks =
            parseCsv(text).map { track ->
                SpotifyExportTrack(
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    uri = track.directReference,
                    durationSeconds = track.durationSeconds,
                )
            }
        return SpotifyExportData(playlists = listOf(SpotifyExportPlaylist(name = fileName, tracks = tracks)))
    }

    private fun isPlaylistExport(trimmed: String): Boolean =
        trimmed.startsWith("{") &&
            runCatching {
                val root = json.parseToJsonElement(trimmed) as? JsonObject ?: return false
                root["playlists"] is JsonArray
            }.getOrDefault(false)

    private fun isYourLibraryExport(trimmed: String): Boolean =
        trimmed.startsWith("{") &&
            runCatching {
                val root = json.parseToJsonElement(trimmed) as? JsonObject ?: return false
                root["tracks"] is JsonArray &&
                    (root["albums"] is JsonArray || root["artists"] is JsonArray)
            }.getOrDefault(false)

    private fun isStreamingHistoryExport(trimmed: String): Boolean =
        trimmed.startsWith("[") &&
            runCatching {
                val root = json.parseToJsonElement(trimmed) as? JsonArray ?: return false
                root.firstOrNull() is JsonObject
            }.getOrDefault(false)

    private fun parseJsonObject(root: JsonObject): SpotifyExportData {
        val playlists = root.array("playlists")?.let(::parsePlaylists)
        if (playlists != null) return SpotifyExportData(playlists = playlists)
        return SpotifyExportData(
            likedTracks = root.array("tracks")?.let(::parseTracks).orEmpty(),
            albums = root.array("albums")?.mapNotNull(::parseAlbum).orEmpty(),
            artists = root.array("artists")?.mapNotNull(::parseArtist).orEmpty(),
        )
    }

    private fun parsePlaylists(array: JsonArray): List<SpotifyExportPlaylist> =
        array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = obj.string("name", "title")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val tracks =
                obj.array("items")?.mapNotNull(::parsePlaylistItem)
                    ?: obj.array("tracks")?.let(::parseTracks)
                    ?: emptyList()
            SpotifyExportPlaylist(
                name = decodeHtmlEntities(name),
                description = obj.string("description").orEmpty().let(::decodeHtmlEntities),
                coverUrl = obj.coverUrl(),
                tracks = tracks,
            )
        }

    private fun parsePlaylistItem(element: JsonElement): SpotifyExportTrack? {
        val obj = element as? JsonObject ?: return null
        val trackElement = obj["track"] ?: obj
        return when (trackElement) {
            is JsonObject -> {
                parseTrack(trackElement)
            }

            is JsonPrimitive -> {
                trackElement.contentOrNull?.let { title ->
                    SpotifyExportTrack(title = decodeHtmlEntities(title))
                }
            }

            else -> {
                null
            }
        }
    }

    private fun parseTracks(array: JsonArray): List<SpotifyExportTrack> = array.mapNotNull(::parseTrack)

    private fun parseTrack(element: JsonElement): SpotifyExportTrack? {
        val obj = element as? JsonObject ?: return null
        val title =
            obj
                .string("track", "trackName", "track_name", "title", "name")
                ?.takeIf(String::isNotBlank)
                ?: return null
        val artist =
            obj.string("artist", "artistName", "artist_name")
                ?: obj.stringArray("artists").joinToString(", ")
        val album = obj.string("album", "albumName", "album_name").orEmpty()
        val uri = obj.string("uri", "trackUri", "track_uri", "url")
        val durationMs =
            obj
                .string("durationMs", "duration_ms", "duration")
                ?.toLongOrNull()
                ?: obj.string("msPlayed", "ms_played")?.toLongOrNull()
        return SpotifyExportTrack(
            title = decodeHtmlEntities(title),
            artist = decodeHtmlEntities(artist),
            album = decodeHtmlEntities(album),
            uri = uri,
            durationSeconds = durationMs?.takeIf { it > 0 }?.let { it / 1000 },
        )
    }

    private fun parseAlbum(element: JsonElement): SpotifyExportAlbum? {
        val obj = element as? JsonObject ?: return null
        val title =
            obj
                .string("album", "albumName", "title", "name")
                ?.takeIf(String::isNotBlank)
                ?: obj["album"]
                    ?.let { album ->
                        (album as? JsonObject)?.string("name") ?: (album as? JsonPrimitive)?.contentOrNull
                    }?.takeIf(String::isNotBlank)
                ?: return null
        return SpotifyExportAlbum(
            title = decodeHtmlEntities(title),
            artist = decodeHtmlEntities(obj.string("artist", "artistName", "artist_name") ?: obj.stringArray("artists").joinToString(", ")),
            uri = obj.string("uri", "albumUri", "album_uri", "url"),
        )
    }

    private fun parseArtist(element: JsonElement): SpotifyExportArtist? {
        val obj = element as? JsonObject ?: return null
        val name =
            obj
                .string("name", "artist", "artistName", "artist_name")
                ?.takeIf(String::isNotBlank)
                ?: return null
        return SpotifyExportArtist(
            name = decodeHtmlEntities(name),
            uri = obj.string("uri", "artistUri", "artist_uri", "url"),
        )
    }

    private fun parseStreamingHistoryArray(array: JsonArray): List<SpotifyExportTrack> {
        val seen = mutableSetOf<String>()
        return array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val title =
                obj
                    .string(
                        "trackName",
                        "master_metadata_track_name",
                        "track_name",
                        "title",
                    )?.takeIf(String::isNotBlank)
                    ?: return@mapNotNull null
            val artist =
                obj
                    .string(
                        "artistName",
                        "master_metadata_album_artist_name",
                        "artist_name",
                    ).orEmpty()
            val key = (title.lowercase() + "\u0000" + artist.lowercase())
            if (!seen.add(key)) return@mapNotNull null
            val ms =
                obj.string("msPlayed", "ms_played")?.toLongOrNull()
                    ?: obj.string("durationMs", "duration_ms")?.toLongOrNull()
            SpotifyExportTrack(
                title = decodeHtmlEntities(title),
                artist = decodeHtmlEntities(artist),
                album =
                    decodeHtmlEntities(
                        obj
                            .string(
                                "albumName",
                                "master_metadata_album_album_name",
                                "album_name",
                            ).orEmpty(),
                    ),
                uri = obj.string("spotifyTrackUri", "spotify_track_uri", "uri"),
                durationSeconds = ms?.takeIf { it > 0 }?.let { it / 1000 },
            )
        }
    }

    private fun JsonObject.string(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key ->
            val value = this[key] as? JsonPrimitive ?: return@firstNotNullOfOrNull null
            if (value is JsonNull) null else value.contentOrNull?.takeIf(String::isNotBlank)
        }

    private fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray

    private fun JsonObject.stringArray(key: String): List<String> =
        (this[key] as? JsonArray).orEmpty().mapNotNull { item ->
            when (item) {
                is JsonObject -> item.string("name")
                is JsonPrimitive -> item.contentOrNull
                else -> null
            }
        }

    private fun JsonObject.coverUrl(): String? {
        for (key in listOf("image", "cover", "coverUrl", "thumbnail", "thumbnailUrl", "images", "coverArt")) {
            val value = this[key] ?: continue
            extractImageUrl(value)?.let { return it }
        }
        return null
    }

    private fun extractImageUrl(element: JsonElement): String? =
        when (element) {
            is JsonPrimitive -> {
                element.contentOrNull?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            }

            is JsonObject -> {
                listOf("url", "uri", "src", "image").firstNotNullOfOrNull { key ->
                    element[key]?.let(::extractImageUrl)
                }
            }

            is JsonArray -> {
                element.firstNotNullOfOrNull(::extractImageUrl)
            }
        }
}
