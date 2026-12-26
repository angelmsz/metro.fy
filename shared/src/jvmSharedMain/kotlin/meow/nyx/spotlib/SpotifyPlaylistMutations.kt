/*
 * Adapted from Metrofy by dude555afk (https://github.com/dude555afk/Metrofy), GPL-3.0.
 * Modified for Metro.fy, 2026-12-25.
 */

package meow.nyx.spotlib

import com.metrolist.shared.spotifyimport.SpotifyPathfinderQueries
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

private fun normalizePlaylistUri(playlistUriOrId: String): String =
    if (playlistUriOrId.startsWith("spotify:playlist:")) {
        playlistUriOrId
    } else {
        "spotify:playlist:$playlistUriOrId"
    }

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

suspend fun SpotifyClient.addTracksToPlaylist(
    playlistUriOrId: String,
    trackUris: List<String>,
) {
    require(trackUris.isNotEmpty()) { "trackUris must not be empty" }
    val variables =
        buildJsonObject {
            put("playlistUri", normalizePlaylistUri(playlistUriOrId))
            put("playlistItemUris", buildJsonArray { trackUris.forEach(::add) })
            put(
                "newPosition",
                buildJsonObject {
                    put("moveType", "BOTTOM_OF_PLAYLIST")
                    put("fromUid", JsonNull)
                },
            )
        }
    queryWithFallback(
        "addToPlaylist",
        SpotifyPathfinderQueries.PLAYLIST_MUTATION_HASHES,
        variables,
        transientRetries = 0,
    )
}

suspend fun SpotifyClient.removeTracksFromPlaylist(
    playlistUriOrId: String,
    uids: List<String>,
) {
    require(uids.isNotEmpty()) { "uids must not be empty" }
    val variables =
        buildJsonObject {
            put("playlistUri", normalizePlaylistUri(playlistUriOrId))
            put("uids", buildJsonArray { uids.forEach(::add) })
        }
    queryWithFallback(
        "removeFromPlaylist",
        SpotifyPathfinderQueries.PLAYLIST_MUTATION_HASHES,
        variables,
        transientRetries = 0,
    )
}

suspend fun SpotifyClient.moveItemsInPlaylist(
    playlistUriOrId: String,
    uids: List<String>,
    beforeUid: String?,
) {
    require(uids.isNotEmpty()) { "uids must not be empty" }
    val variables =
        buildJsonObject {
            put("playlistUri", normalizePlaylistUri(playlistUriOrId))
            put("uids", buildJsonArray { uids.forEach(::add) })
            put(
                "newPosition",
                buildJsonObject {
                    if (beforeUid != null) {
                        put("moveType", "BEFORE_UID")
                        put("fromUid", beforeUid)
                    } else {
                        put("moveType", "BOTTOM_OF_PLAYLIST")
                        put("fromUid", JsonNull)
                    }
                },
            )
        }
    queryWithFallback(
        "moveItemsInPlaylist",
        SpotifyPathfinderQueries.PLAYLIST_MUTATION_HASHES,
        variables,
        transientRetries = 0,
    )
}

suspend fun SpotifyClient.searchTracks(
    query: String,
    limit: Int = 10,
): List<TrackItem> {
    if (query.isBlank()) return emptyList()
    val response =
        queryWithFallback(
            "searchDesktop",
            SpotifyPathfinderQueries.SEARCH_DESKTOP_HASHES,
            buildJsonObject {
                put("searchTerm", query.trim())
                put("offset", 0)
                put("limit", limit.coerceIn(1, 30))
                put("numberOfTopResults", 5)
                put("includeAudiobooks", false)
                put("includeArtistHasConcertsField", false)
                put("includePreReleases", false)
                put("includeLocalConcertsField", false)
            },
        )
    val items =
        (response["data"] as? JsonObject)
            ?.get("searchV2")
            ?.let { it as? JsonObject }
            ?.get("tracksV2")
            ?.let { it as? JsonObject }
            ?.get("items")
            ?.let { it as? JsonArray }
            .orEmpty()
    return items.mapNotNull { entry ->
        val data =
            ((entry as? JsonObject)?.get("item") as? JsonObject)
                ?.get("data") as? JsonObject ?: return@mapNotNull null
        val uri = data.string("uri")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val album = data["albumOfTrack"] as? JsonObject
        val duration = data["duration"] as? JsonObject
        TrackItem(
            uri = uri,
            name = data.string("name").orEmpty(),
            artists =
                ((data["artists"] as? JsonObject)?.get("items") as? JsonArray)
                    .orEmpty()
                    .mapNotNull { artist ->
                        ((artist as? JsonObject)?.get("profile") as? JsonObject)?.string("name")
                    },
            album = album?.string("name"),
            durationMs = duration?.string("totalMilliseconds")?.toLongOrNull(),
        )
    }
}
