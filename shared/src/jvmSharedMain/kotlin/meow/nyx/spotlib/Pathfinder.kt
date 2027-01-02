package meow.nyx.spotlib

import com.metrolist.shared.spotifyimport.SpotifyPathfinderQueries
import com.metrolist.shared.utils.decodeHtmlEntities
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

internal object Queries {
    const val PATHFINDER_URL = SpotifyPathfinderQueries.PATHFINDER_URL
    val LIBRARY_V3_HASHES = SpotifyPathfinderQueries.LIBRARY_V3_HASHES
    val PLAYLIST_CONTENTS_HASHES = SpotifyPathfinderQueries.PLAYLIST_CONTENTS_HASHES
    val PLAYLIST_MUTATION_HASHES = SpotifyPathfinderQueries.PLAYLIST_MUTATION_HASHES
    val SEARCH_DESKTOP_HASHES = SpotifyPathfinderQueries.SEARCH_DESKTOP_HASHES
    val LIBRARY_TRACKS_HASHES = SpotifyPathfinderQueries.LIBRARY_TRACKS_HASHES
    val PROFILE_ATTRIBUTES_HASHES = SpotifyPathfinderQueries.PROFILE_ATTRIBUTES_HASHES
    val SEARCH_SUGGESTIONS_HASHES = SpotifyPathfinderQueries.SEARCH_SUGGESTIONS_HASHES
    val LIBRARY_V3_HASH = LIBRARY_V3_HASHES.first()
    val PLAYLIST_CONTENTS_HASH = PLAYLIST_CONTENTS_HASHES.first()
    val PLAYLIST_MUTATION_HASH = PLAYLIST_MUTATION_HASHES.first()
    val SEARCH_DESKTOP_HASH = SEARCH_DESKTOP_HASHES.first()
    val LIBRARY_TRACKS_HASH = LIBRARY_TRACKS_HASHES.first()
    val PROFILE_ATTRIBUTES_HASH = PROFILE_ATTRIBUTES_HASHES.first()
    val SEARCH_SUGGESTIONS_HASH = SEARCH_SUGGESTIONS_HASHES.first()

    val LIBRARY_FEATURES =
        listOf(
            "LIKED_SONGS",
            "PRERELEASES",
            "PRERELEASES_V2",
        )
}

private val NON_IMPORTABLE_PLAYLIST_TYPES =
    setOf("NotFound", "GenericError", "RestrictedContent", "Error")

internal fun isNonImportablePlaylist(
    uri: String,
    name: String?,
): Boolean {
    val trimmedName = name?.trim()
    return trimmedName.isNullOrBlank() ||
        trimmedName.startsWith("spotify:", ignoreCase = true) ||
        uri.contains("your-episodes", ignoreCase = true) ||
        trimmedName.equals("Your Episodes", ignoreCase = true) ||
        trimmedName.equals("Tus episodios", ignoreCase = true)
}

private fun JsonObject?.string(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull

private fun JsonObject?.obj(key: String): JsonObject? = this?.get(key) as? JsonObject

private fun JsonObject?.array(key: String): JsonArray = this?.get(key) as? JsonArray ?: JsonArray(emptyList())

private fun JsonObject?.objects(key: String): List<JsonObject> =
    (this?.get(key) as? JsonArray)?.filterIsInstance<JsonObject>() ?: emptyList()

internal data class LibraryPage(
    val playlists: List<PlaylistMeta> = emptyList(),
    val folders: List<Pair<String, String>> = emptyList(),
    val likedSongs: PlaylistMeta? = null,
    val totalCount: Int = 0,
)

internal fun parseLibraryPage(
    page: JsonObject,
    folderPath: List<String>,
): LibraryPage {
    val library = page.obj("data")?.obj("me")?.obj("libraryV3") ?: return LibraryPage()
    val playlists = ArrayList<PlaylistMeta>()
    val folders = ArrayList<Pair<String, String>>()
    var likedSongs: PlaylistMeta? = null

    for (entry in library.array("items")) {
        val wrapper = (entry as? JsonObject)?.obj("item") ?: continue
        val data = wrapper.obj("data")
        val type = wrapper.string("__typename").orEmpty()
        val uri = data?.string("uri") ?: wrapper.string("_uri") ?: continue
        val name = data?.string("name") ?: uri
        when (type) {
            "LibraryFolderResponseWrapper" -> {
                folders.add(uri to decodeHtmlEntities(name))
            }

            "PlaylistResponseWrapper" -> {
                val dataType = data?.string("__typename").orEmpty()
                if (data == null || dataType in NON_IMPORTABLE_PLAYLIST_TYPES) continue
                val rawName = data.string("name")?.trim() ?: continue
                if (isNonImportablePlaylist(uri, rawName)) continue
                val decodedName = decodeHtmlEntities(rawName)
                if (isNonImportablePlaylist(uri, decodedName)) continue
                val image =
                    data
                        .obj("images")
                        ?.objects("items")
                        ?.firstOrNull()
                        ?.objects("sources")
                        ?.firstOrNull()
                        ?.string("url")
                playlists.add(
                    PlaylistMeta(
                        uri = uri,
                        name = decodedName,
                        owner =
                            data
                                .obj("ownerV2")
                                ?.obj("data")
                                ?.string("name")
                                ?.let(::decodeHtmlEntities),
                        description = decodeHtmlEntities(data.string("description").orEmpty()),
                        image = image,
                        folderPath = folderPath,
                    ),
                )
            }

            "LibraryPseudoPlaylistResponseWrapper" -> {
                if (uri == "spotify:collection:tracks") {
                    likedSongs =
                        PlaylistMeta(
                            uri = uri,
                            name = name,
                            folderPath = folderPath,
                            source = PlaylistSource.LIKED_SONGS,
                            trackCount =
                                data
                                    ?.get("count")
                                    ?.jsonPrimitive
                                    ?.content
                                    ?.toIntOrNull() ?: 0,
                        )
                }
            }
        }
    }
    return LibraryPage(
        playlists,
        folders,
        likedSongs,
        library["totalCount"]?.jsonPrimitive?.content?.toIntOrNull() ?: playlists.size,
    )
}

internal fun parseTrackItem(
    entry: JsonObject,
    position: Int,
): TrackItem {
    val wrapper = entry.obj("itemV2") ?: entry.obj("track") ?: entry
    val node = wrapper.obj("data") ?: wrapper
    val albumNode = node.obj("albumOfTrack")
    val durationRaw = node["duration"]
    val durationMs =
        when (durationRaw) {
            is JsonObject -> durationRaw["totalMilliseconds"]?.jsonPrimitive?.content?.toLongOrNull()
            null -> node.obj("trackDuration")?.string("totalMilliseconds")?.toLongOrNull()
            else -> durationRaw.jsonPrimitive.content.toLongOrNull()
        }
    val playable =
        node
            .obj("playability")
            ?.get("playable")
            ?.jsonPrimitive
            ?.content
            ?.toBooleanStrictOrNull()
            ?: node["isPlayable"]?.jsonPrimitive?.content?.toBooleanStrictOrNull()
    val uri = node.string("uri") ?: wrapper.string("_uri") ?: wrapper.string("uri").orEmpty()
    val uid = entry.string("uid") ?: wrapper.string("uid")
    return TrackItem(
        uri = uri,
        name = node.string("name").orEmpty(),
        type = node.string("__typename") ?: "Track",
        artists =
            node
                .obj("artists")
                ?.objects("items")
                ?.mapNotNull { it.obj("profile")?.string("name") }
                .orEmpty(),
        album = albumNode?.string("name"),
        albumUri = albumNode?.string("uri"),
        albumArtists =
            albumNode
                ?.obj("artists")
                ?.objects("items")
                ?.mapNotNull { it.obj("profile")?.string("name") }
                .orEmpty(),
        releaseDate = albumNode?.obj("date")?.string("isoString"),
        durationMs = durationMs,
        trackNumber = node["trackNumber"]?.jsonPrimitive?.content?.toIntOrNull(),
        discNumber = node["discNumber"]?.jsonPrimitive?.content?.toIntOrNull(),
        explicit = node.obj("contentRating")?.string("label") == "EXPLICIT",
        isLocal = uri.startsWith("spotify:local:"),
        isPlayable = playable,
        addedAt = entry.obj("addedAt")?.string("isoString"),
        addedBy = entry.obj("addedBy")?.obj("data")?.string("name") ?: entry.obj("addedBy")?.obj("data")?.string("username"),
        position = position,
        uid = uid,
    )
}

internal fun parseLikedSongsPage(page: JsonObject): Pair<List<TrackItem>, Int> {
    val tracks =
        page
            .obj("data")
            ?.obj("me")
            ?.obj("library")
            ?.obj("tracks") ?: return emptyList<TrackItem>() to 0
    val items =
        tracks.array("items").mapIndexedNotNull { index, item ->
            (item as? JsonObject)?.let { parseTrackItem(it, index + 1) }
        }
    return items to (tracks["totalCount"]?.jsonPrimitive?.content?.toIntOrNull() ?: items.size)
}

internal fun parsePlaylistContentsPage(page: JsonObject): Pair<List<TrackItem>, Int> {
    val content = page.obj("data")?.obj("playlistV2")?.obj("content") ?: return emptyList<TrackItem>() to 0
    val items =
        content.array("items").mapIndexedNotNull { index, item ->
            (item as? JsonObject)?.let { parseTrackItem(it, index + 1) }
        }
    return items to (content["totalCount"]?.jsonPrimitive?.content?.toIntOrNull() ?: items.size)
}

internal sealed interface StrictPlaylistContentsPage {
    data class Complete(
        val tracks: List<TrackItem>,
        val totalCount: Int,
    ) : StrictPlaylistContentsPage

    data class Rejected(
        val reason: String,
    ) : StrictPlaylistContentsPage
}

/**
 * Strict parser used by destructive Spotify-to-Metro.fy synchronization. Unlike the import parser it
 * rejects missing page metadata, unstable totals, filtered rows and malformed occurrences so a
 * partial response can never become a deletion.
 */
internal fun parsePlaylistContentsPageStrict(
    page: JsonObject,
    expectedUri: String? = null,
): StrictPlaylistContentsPage {
    if ((page["errors"] as? JsonArray)?.isNotEmpty() == true) {
        return StrictPlaylistContentsPage.Rejected("graphql errors")
    }
    val playlist = page.obj("data")?.obj("playlistV2") ?: return StrictPlaylistContentsPage.Rejected("missing playlistV2")
    if (expectedUri != null && "uri" in playlist && playlist["uri"]?.jsonPrimitive?.content != expectedUri) {
        return StrictPlaylistContentsPage.Rejected("unexpected playlist URI")
    }
    val content = playlist.obj("content") ?: return StrictPlaylistContentsPage.Rejected("missing content")
    val totalCount =
        content["totalCount"]?.jsonPrimitive?.content?.toIntOrNull()
            ?: return StrictPlaylistContentsPage.Rejected("missing totalCount")
    if (totalCount < 0) return StrictPlaylistContentsPage.Rejected("negative totalCount")
    val items = content["items"] as? JsonArray ?: return StrictPlaylistContentsPage.Rejected("missing items")
    val tracks = ArrayList<TrackItem>(items.size)
    for ((index, raw) in items.withIndex()) {
        val entry = raw as? JsonObject ?: return StrictPlaylistContentsPage.Rejected("malformed item")
        val track = parseTrackItem(entry, index + 1)
        if (!track.type.equals("Track", ignoreCase = true) || track.isLocal) {
            return StrictPlaylistContentsPage.Rejected("filtered item")
        }
        if (track.name.isBlank() || track.uri.isBlank()) {
            return StrictPlaylistContentsPage.Rejected("incomplete track")
        }
        tracks += track
    }
    if (tracks.size > totalCount) return StrictPlaylistContentsPage.Rejected("more items than totalCount")
    return StrictPlaylistContentsPage.Complete(tracks, totalCount)
}

internal fun parseProfile(page: JsonObject): AccountProfile {
    val profile = page.obj("data")?.obj("me")?.obj("profile") ?: return AccountProfile()
    return AccountProfile(
        name = profile.string("name"),
        username = profile.string("username"),
        uri = profile.string("uri"),
        avatar = profile.string("avatar"),
    )
}
