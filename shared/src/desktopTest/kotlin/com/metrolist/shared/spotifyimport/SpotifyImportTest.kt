package com.metrolist.shared.spotifyimport

import com.metrolist.shared.db.entities.ImportTrackMatch
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.db.entities.PlaylistSongMap
import com.metrolist.shared.db.entities.SongEntity
import com.metrolist.shared.db.getDesktopDatabaseBuilder
import com.metrolist.shared.playlistimport.ImportSourceType
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.spotifyimport.SpotifyPlaylistSyncException
import com.metrolist.shared.spotifyimport.SpotifySyncBaselineEntry
import com.metrolist.shared.spotifyimport.SpotifySyncErrorKind
import com.metrolist.shared.spotifyimport.SpotifySyncFinalRow
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.youtube.playback.PlaybackEventLog
import com.russhwolf.settings.MapSettings
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import meow.nyx.spotlib.LogLevel
import meow.nyx.spotlib.PlaylistMeta
import meow.nyx.spotlib.PlaylistSource
import meow.nyx.spotlib.SpotifyClient
import meow.nyx.spotlib.SpotifyConfig
import meow.nyx.spotlib.SpotifyException
import meow.nyx.spotlib.SpotifySession
import meow.nyx.spotlib.SpotifySessionExpiredException
import meow.nyx.spotlib.StrictPlaylistContentsPage
import meow.nyx.spotlib.TrackItem
import meow.nyx.spotlib.addTracksToPlaylist
import meow.nyx.spotlib.moveItemsInPlaylist
import meow.nyx.spotlib.parseLibraryPage
import meow.nyx.spotlib.parsePlaylistContentsPage
import meow.nyx.spotlib.parsePlaylistContentsPageStrict
import meow.nyx.spotlib.removeTracksFromPlaylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertFailsWith

class SpotifyImportTest {
    @Test
    fun `only one spotify import can run at once`() {
        assertTrue(SpotifyImportOperationGate.tryStart())
        try {
            assertFalse(SpotifyImportOperationGate.tryStart())
        } finally {
            SpotifyImportOperationGate.finish()
        }
        assertTrue(SpotifyImportOperationGate.tryStart())
        SpotifyImportOperationGate.finish()
    }

    @Test
    fun `session cookie parser returns only sp dc`() {
        assertEquals(
            "spotify-session-value",
            spotifySessionCookie("sp_t=device; sp_dc=spotify-session-value; other=value=with-equals"),
        )
        assertNull(spotifySessionCookie("sp_t=device; other=value"))
        assertNull(spotifySessionCookie("sp_dc="))
        assertNull(spotifySessionCookie(null))
    }

    @Test
    fun `spotify tracks become metadata import tracks even when unavailable on spotify`() {
        val tracks =
            SpotifyImportManager.tracksForImport(
                listOf(
                    TrackItem(
                        uri = "spotify:track:one",
                        name = "  Track title  ",
                        artists = listOf("Artist one", "Artist two"),
                        album = "Source album",
                        durationMs = 180_500,
                    ),
                    TrackItem(uri = "spotify:track:blank", name = "  ", artists = listOf("Artist")),
                    TrackItem(uri = "spotify:episode:one", name = "Episode", type = "Episode"),
                    TrackItem(uri = "spotify:local:one", name = "Local song", isLocal = true),
                    TrackItem(uri = "spotify:track:blocked", name = "Blocked song", isPlayable = false),
                ),
            )

        assertEquals(
            listOf(
                SpotifyImportManager.ImportTrack("Track title", "Artist one, Artist two", "Source album", 180),
                SpotifyImportManager.ImportTrack("Blocked song", "", "", null),
            ),
            tracks,
        )
    }

    @Test
    fun `spotify session is saved restored refreshed and cleared only on logout or expiry`() =
        runBlocking {
            var stored = ""
            val tokenCount = AtomicInteger()
            val manager =
                SpotifyImportManager(
                    clientFactory = { spotifyClient(tokenCount) },
                    loadStoredSession = { stored },
                    saveStoredSession = { stored = it },
                )

            manager.authenticate("cookie-one")
            assertTrue(manager.isAuthenticated)
            assertEquals("cookie-one", Json.decodeFromString<SpotifySession>(stored).cookies["sp_dc"])
            assertEquals("access-1", Json.decodeFromString<SpotifySession>(stored).accessToken)

            manager.close()
            val restored =
                SpotifyImportManager(
                    clientFactory = { spotifyClient(tokenCount) },
                    loadStoredSession = { stored },
                    saveStoredSession = { stored = it },
                )
            assertTrue(restored.restorePersistedSession())
            assertTrue(restored.isAuthenticated)
            assertEquals("cookie-one", Json.decodeFromString<SpotifySession>(stored).cookies["sp_dc"])

            restored.logout()
            assertFalse(restored.isAuthenticated)
            assertEquals("", stored)

            stored = SpotifyImportManager.sessionJsonForTest(SpotifySession(cookies = mapOf("sp_dc" to "cookie-two")))
            val expired =
                SpotifyImportManager(
                    clientFactory = { spotifyClient(tokenCount, tokenStatus = HttpStatusCode.Unauthorized) },
                    loadStoredSession = { stored },
                    saveStoredSession = { stored = it },
                )
            assertFalse(expired.restorePersistedSession())
            assertEquals("", stored)

            stored =
                SpotifyImportManager.sessionJsonForTest(
                    SpotifySession(
                        cookies = mapOf("sp_dc" to "cookie-three"),
                        accessToken = "old-access",
                        accessTokenExpiresAtMs = 0,
                        clientToken = "client-token",
                        clientTokenFetchedAtMs = System.currentTimeMillis(),
                    ),
                )
            val refreshed =
                SpotifyImportManager(
                    clientFactory = { spotifyClient(tokenCount) },
                    loadStoredSession = { stored },
                    saveStoredSession = { stored = it },
                )
            assertTrue(refreshed.restorePersistedSession())
            assertEquals("access-3", Json.decodeFromString<SpotifySession>(stored).accessToken)
        }

    @Test
    fun `delayed stored session cannot replace a newer sign in`() = runBlocking { verifyDelayedRestoreCannotReplace("new-cookie") }

    @Test
    fun `delayed stored session cannot undo logout`() = runBlocking { verifyDelayedRestoreCannotReplace(null) }

    @Test
    fun `parseLibraryPage filters phantom playlists and Your Episodes`() {
        val pageJson =
            Json
                .parseToJsonElement(
                    """
                    {
                      "data": {
                        "me": {
                          "libraryV3": {
                            "totalCount": 10,
                            "items": [
                              {
                                "item": {
                                  "__typename": "PlaylistResponseWrapper",
                                  "data": {
                                    "__typename": "Playlist",
                                    "uri": "spotify:playlist:valid1",
                                    "name": "Rock &amp; Roll"
                                  }
                                }
                              },
                              {
                                "item": {
                                  "__typename": "PlaylistResponseWrapper",
                                  "_uri": "spotify:playlist:5ikWv4qcF3NRwciQUHLJTW",
                                  "data": {
                                    "__typename": "NotFound"
                                  }
                                }
                              },
                              {
                                "item": {
                                  "__typename": "PlaylistResponseWrapper",
                                  "data": {
                                    "__typename": "RestrictedContent",
                                    "uri": "spotify:playlist:restricted",
                                    "name": "Restricted"
                                  }
                                }
                              },
                              {
                                "item": {
                                  "__typename": "PlaylistResponseWrapper",
                                  "_uri": "spotify:playlist:6Tugaw4a41irRQcQAXvJnH",
                                  "data": {
                                    "__typename": "Playlist",
                                    "uri": "spotify:playlist:6Tugaw4a41irRQcQAXvJnH",
                                    "name": null
                                  }
                                }
                              },
                              {
                                "item": {
                                  "__typename": "PlaylistResponseWrapper",
                                  "data": {
                                    "__typename": "Playlist",
                                    "uri": "spotify:playlist:ghost",
                                    "name": "spotify:playlist:ghost"
                                  }
                                }
                              },
                              {
                                "item": {
                                  "__typename": "PlaylistResponseWrapper",
                                  "data": {
                                    "__typename": "Playlist",
                                    "uri": "spotify:playlist:episodes1",
                                    "name": "Your Episodes"
                                  }
                                }
                              },
                              {
                                "item": {
                                  "__typename": "PlaylistResponseWrapper",
                                  "data": {
                                    "__typename": "Playlist",
                                    "uri": "spotify:playlist:episodes2",
                                    "name": "Tus episodios"
                                  }
                                }
                              },
                              {
                                "item": {
                                  "__typename": "PlaylistResponseWrapper",
                                  "data": {
                                    "__typename": "Playlist",
                                    "uri": "spotify:collection:your-episodes",
                                    "name": "Podcasts"
                                  }
                                }
                              },
                              {
                                "item": {
                                  "__typename": "LibraryPseudoPlaylistResponseWrapper",
                                  "data": {
                                    "uri": "spotify:collection:tracks",
                                    "name": "Liked Songs",
                                    "count": 42
                                  }
                                }
                              }
                            ]
                          }
                        }
                      }
                    }
                    """.trimIndent(),
                ).jsonObject

        val parsed = parseLibraryPage(pageJson, emptyList())
        assertEquals(listOf("spotify:playlist:valid1"), parsed.playlists.map { it.uri })
        assertEquals(listOf("Rock & Roll"), parsed.playlists.map { it.name })
        assertEquals("spotify:collection:tracks", parsed.likedSongs?.uri)
        assertEquals(42, parsed.likedSongs?.trackCount)

        val filtered =
            SpotifyImportManager.playlistsForImport(
                listOf(
                    PlaylistMeta("spotify:collection:tracks", "spotify:collection:tracks", source = PlaylistSource.LIKED_SONGS),
                    PlaylistMeta("spotify:playlist:ok", "Valid"),
                    PlaylistMeta("spotify:playlist:blank", "   "),
                    PlaylistMeta("spotify:playlist:uri", "spotify:playlist:uri"),
                    PlaylistMeta("spotify:collection:your-episodes", "Episodes"),
                    PlaylistMeta("spotify:playlist:ep1", "Your Episodes"),
                    PlaylistMeta("spotify:playlist:ep2", "Tus episodios"),
                ),
            )
        assertEquals(
            listOf("spotify:collection:tracks", "spotify:playlist:ok"),
            filtered.map { it.uri },
        )
    }

    @Test
    fun `batch import skips empty playlists silently without reporting failures`(): Unit =
        runBlocking {
            val errors = mutableListOf<String>()
            val responses =
                mapOf(
                    "ok" to playlistTracks(2),
                    "empty" to playlistTracks(0),
                    "podcasts" to
                        """{"data":{"playlistV2":{"content":{"totalCount":2,"items":[{"name":"Podcast","__typename":"Episode"},{"uri":"spotify:local:a","name":"Local"}]}}}}""",
                )
            val manager =
                SpotifyImportManager({
                    spotifyClient(playlistResponse = { request ->
                        val uri =
                            Json
                                .parseToJsonElement(
                                    (request.body as TextContent).text,
                                ).jsonObject
                                .getValue("variables")
                                .jsonObject
                                .getValue("uri")
                                .jsonPrimitive.content
                        respond(responses.getValue(uri))
                    })
                })
            try {
                manager.authenticate("cookie")
                val result =
                    manager.loadPlaylistsForImport(
                        listOf(
                            PlaylistMeta("ok", "Good"),
                            PlaylistMeta("empty", "Empty"),
                            PlaylistMeta("podcasts", "Podcasts"),
                        ),
                        onError = { playlist, _ -> errors += playlist.name },
                    )
                assertEquals(listOf("ok"), result.playlists.map { it.uri })
                assertEquals(0, result.failedCount)
                assertTrue(result.failures.isEmpty())
                assertTrue(errors.isEmpty())

                assertFailsWith<IllegalStateException> {
                    manager.loadPlaylistsForImport(listOf(PlaylistMeta("empty", "Empty")))
                }
            } finally {
                manager.close()
            }
        }

    @Test
    fun `batch import retains successes and reports individual failures`() =
        runBlocking {
            val errors = mutableListOf<String>()
            val manager =
                SpotifyImportManager({
                    spotifyClient(playlistResponse = { request ->
                        val uri =
                            Json
                                .parseToJsonElement(
                                    (request.body as TextContent).text,
                                ).jsonObject
                                .getValue("variables")
                                .jsonObject
                                .getValue("uri")
                                .jsonPrimitive.content
                        if (uri == "failed") respond("{}", HttpStatusCode.NotFound) else respond(playlistTracks(1))
                    })
                })
            try {
                manager.authenticate("cookie")
                val result =
                    manager.loadPlaylistsForImport(listOf(PlaylistMeta("ok", "Good"), PlaylistMeta("failed", "Failed")), onError = {
                        playlist,
                        _,
                        ->
                        errors +=
                            playlist.name
                    })
                assertEquals(listOf("ok"), result.playlists.map { it.uri })
                assertEquals(1, result.failedCount)
                assertEquals(listOf("Failed"), errors)
                assertEquals(listOf("Failed"), result.failures.map { it.playlistName })
            } finally {
                manager.close()
            }
        }

    @Test
    fun `batch import stops on expired session and cancellation`() =
        runBlocking {
            for (cancel in listOf(false, true)) {
                PlaybackEventLog.clear()
                var requests = 0
                var stored = ""
                val manager =
                    SpotifyImportManager({
                        spotifyClient(playlistResponse = {
                            requests++
                            if (cancel) throw CancellationException("Cancelled import")
                            respond("{}", HttpStatusCode.Unauthorized)
                        })
                    }, saveStoredSession = { stored = it })
                try {
                    manager.authenticate("cookie")
                    val selected = listOf(PlaylistMeta("first", "First"), PlaylistMeta("second", "Second"))
                    if (cancel) {
                        assertFailsWith<CancellationException> { manager.loadPlaylistsForImport(selected) }
                        assertTrue(manager.isAuthenticated)
                    } else {
                        assertFailsWith<SpotifySessionExpiredException> { manager.loadPlaylistsForImport(selected) }
                        assertFalse(manager.isAuthenticated)
                        assertEquals("", stored)
                        assertEquals(1, PlaybackEventLog.events.value.size)
                    }
                    assertEquals(1, requests)
                } finally {
                    manager.close()
                }
            }
        }

    @Test
    fun `batch loading keeps every track for local chunked imports`() =
        runBlocking {
            val limit = PlaylistImportManager.MAX_PLAYLIST_TRACKS
            val pages =
                mapOf(
                    "first" to playlistTracks(limit / 2),
                    "second" to playlistTracks(limit / 4),
                    "third" to playlistTracks(limit - limit / 2 - limit / 4),
                    "extra" to playlistTracks(1),
                    "oversized" to playlistTracks(limit + 1),
                )
            val manager =
                SpotifyImportManager({
                    spotifyClient(playlistResponse = { request ->
                        val uri =
                            Json
                                .parseToJsonElement(
                                    (request.body as TextContent).text,
                                ).jsonObject
                                .getValue("variables")
                                .jsonObject
                                .getValue("uri")
                                .jsonPrimitive.content
                        respond(pages.getValue(uri))
                    })
                })
            try {
                manager.authenticate("cookie")
                val selected = listOf("first", "second", "third").map { PlaylistMeta(it, it) }
                val result = manager.loadPlaylistsForImport(selected)
                assertEquals(limit, result.playlists.sumOf { it.tracks.size })
                val withExtra =
                    manager.loadPlaylistsForImport(selected + PlaylistMeta("extra", "Extra"))
                assertEquals(limit + 1, withExtra.playlists.sumOf { it.tracks.size })
                val oversized = manager.loadPlaylistsForImport(listOf(PlaylistMeta("oversized", "Oversized"))).playlists.single()
                assertEquals(limit + 1, oversized.tracks.size)
                assertFalse(oversized.reachedTrackLimit)
            } finally {
                manager.close()
            }
        }

    @Test
    fun `listPlaylists falls back to the previous hash and reuses it on the next page`() =
        runBlocking {
            val requestedHashes = mutableListOf<String>()
            val requestedOffsets = mutableListOf<Int>()
            val client =
                spotifyClient(
                    playlistResponse = { request ->
                        val (hash, offset) = pathfinderRequest(request)
                        requestedHashes += hash
                        requestedOffsets += offset
                        if (hash == SpotifyPathfinderQueries.LIBRARY_V3_HASHES[0]) {
                            respond(
                                """{"errors":[{"message":"PersistedQueryNotFound"}]}""",
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else {
                            val items =
                                if (offset == 0) {
                                    """
                                    [
                                      {
                                        "item": {
                                          "__typename": "PlaylistResponseWrapper",
                                          "data": {
                                            "__typename": "Playlist",
                                            "uri": "spotify:playlist:one",
                                            "name": "One"
                                          }
                                        }
                                      }
                                    ]
                                    """.trimIndent()
                                } else {
                                    "[]"
                                }
                            respond(
                                """{"data":{"me":{"libraryV3":{"totalCount":60,"items":$items}}}}""",
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    },
                )
            try {
                client.loginWithSession("cookie")
                val playlists = client.listPlaylists(includeLikedSongs = false)
                assertEquals(listOf("spotify:playlist:one"), playlists.map { it.uri })
                assertEquals(
                    listOf(
                        SpotifyPathfinderQueries.LIBRARY_V3_HASHES[0],
                        SpotifyPathfinderQueries.LIBRARY_V3_HASHES[1],
                        SpotifyPathfinderQueries.LIBRARY_V3_HASHES[1],
                    ),
                    requestedHashes,
                )
                assertEquals(listOf(0, 0, 50), requestedOffsets)
            } finally {
                client.close()
            }
        }

    @Test
    fun `playlistTracks falls back to the previous hash and reuses it on the next page`() =
        runBlocking {
            val requestedHashes = mutableListOf<String>()
            val requestedOffsets = mutableListOf<Int>()
            val client =
                spotifyClient(
                    playlistResponse = { request ->
                        val (hash, offset) = pathfinderRequest(request)
                        requestedHashes += hash
                        requestedOffsets += offset
                        if (hash == SpotifyPathfinderQueries.PLAYLIST_CONTENTS_HASHES[0]) {
                            respond(
                                """{"errors":[{"message":"PersistedQueryNotFound"}]}""",
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else {
                            val items =
                                if (offset == 0) {
                                    """[{"itemV2":{"data":{"uri":"spotify:track:one","name":"Track One"}}}]"""
                                } else {
                                    "[]"
                                }
                            respond(
                                """{"data":{"playlistV2":{"content":{"totalCount":60,"items":$items}}}}""",
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    },
                )
            try {
                client.loginWithSession("cookie")
                val tracks = client.playlistTracks("spotify:playlist:one")
                assertEquals(listOf("Track One"), tracks.map { it.name })
                assertEquals(
                    listOf(
                        SpotifyPathfinderQueries.PLAYLIST_CONTENTS_HASHES[0],
                        SpotifyPathfinderQueries.PLAYLIST_CONTENTS_HASHES[1],
                        SpotifyPathfinderQueries.PLAYLIST_CONTENTS_HASHES[1],
                    ),
                    requestedHashes,
                )
                assertEquals(listOf(0, 0, 50), requestedOffsets)
            } finally {
                client.close()
            }
        }

    @Test
    fun `playlist tracks and parsed contents preserve mutation uids`() =
        runBlocking {
            val page =
                Json
                    .parseToJsonElement(
                        """
                        {
                          "data": {
                            "playlistV2": {
                              "content": {
                                "totalCount": 2,
                                "items": [
                                  {"uid": "uid-one", "itemV2": {"data": {"uri": "spotify:track:one", "name": "Track One"}}},
                                  {"itemV2": {"uid": "uid-two", "data": {"uri": "spotify:track:two", "name": "Track Two"}}}
                                ]
                              }
                            }
                          }
                        }
                        """.trimIndent(),
                    ).jsonObject
            val (parsed, parsedTotal) = parsePlaylistContentsPage(page)
            assertEquals(2, parsedTotal)
            assertEquals(listOf("uid-one", "uid-two"), parsed.map { it.uid })

            val client =
                spotifyClient(
                    playlistResponse = { request ->
                        val (_, offset) = pathfinderRequest(request)
                        val items =
                            if (offset == 0) {
                                """[{"uid":"uid-one","itemV2":{"data":{"uri":"spotify:track:one","name":"Track One"}}},{"uid":"uid-two","itemV2":{"data":{"uri":"spotify:track:two","name":"Track Two"}}}]"""
                            } else {
                                "[]"
                            }
                        respond(
                            """{"data":{"playlistV2":{"content":{"totalCount":2,"items":$items}}}}""",
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    },
                )
            try {
                client.loginWithSession("cookie")
                val tracks = client.playlistTracks("spotify:playlist:abc123")
                assertEquals(listOf("uid-one", "uid-two"), tracks.map { it.uid })
            } finally {
                client.close()
            }
        }

    @Test
    fun `addTracksToPlaylist sends expected pathfinder mutation`() =
        runBlocking {
            var payload: JsonObject? = null
            val client =
                spotifyClient(
                    playlistResponse = { request ->
                        payload = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                        respond(
                            """{"data":{"playlistV2":{"__typename":"Playlist"}}}""",
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    },
                )
            try {
                client.loginWithSession("cookie")
                client.addTracksToPlaylist("abc123", listOf("spotify:track:one", "spotify:track:two"))
            } finally {
                client.close()
            }
            val body = payload ?: error("No request captured")
            assertEquals("addToPlaylist", body.getValue("operationName").jsonPrimitive.content)
            val variables = body.getValue("variables").jsonObject
            assertEquals("spotify:playlist:abc123", variables.getValue("playlistUri").jsonPrimitive.content)
            assertEquals(
                listOf("spotify:track:one", "spotify:track:two"),
                variables.getValue("playlistItemUris").jsonArray.map { it.jsonPrimitive.content },
            )
            val newPosition = variables.getValue("newPosition").jsonObject
            assertEquals("BOTTOM_OF_PLAYLIST", newPosition.getValue("moveType").jsonPrimitive.content)
            assertEquals(JsonNull, newPosition.getValue("fromUid"))
        }

    @Test
    fun `removeTracksFromPlaylist sends expected pathfinder mutation`() =
        runBlocking {
            var payload: JsonObject? = null
            val client =
                spotifyClient(
                    playlistResponse = { request ->
                        payload = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                        respond(
                            """{"data":{"playlistV2":{"__typename":"Playlist"}}}""",
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    },
                )
            try {
                client.loginWithSession("cookie")
                client.removeTracksFromPlaylist("spotify:playlist:abc123", listOf("uid-one", "uid-two"))
            } finally {
                client.close()
            }
            val body = payload ?: error("No request captured")
            assertEquals("removeFromPlaylist", body.getValue("operationName").jsonPrimitive.content)
            val variables = body.getValue("variables").jsonObject
            assertEquals("spotify:playlist:abc123", variables.getValue("playlistUri").jsonPrimitive.content)
            assertEquals(
                listOf("uid-one", "uid-two"),
                variables.getValue("uids").jsonArray.map { it.jsonPrimitive.content },
            )
        }

    @Test
    fun `moveItemsInPlaylist sends before uid or bottom position`() =
        runBlocking {
            val payloads = mutableListOf<JsonObject>()
            val client =
                spotifyClient(
                    playlistResponse = { request ->
                        payloads += Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                        respond(
                            """{"data":{"playlistV2":{"__typename":"Playlist"}}}""",
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    },
                )
            try {
                client.loginWithSession("cookie")
                client.moveItemsInPlaylist("abc123", listOf("uid-a"), beforeUid = "uid-before")
                client.moveItemsInPlaylist("abc123", listOf("uid-b"), beforeUid = null)
            } finally {
                client.close()
            }
            assertEquals(2, payloads.size)
            assertEquals("moveItemsInPlaylist", payloads[0].getValue("operationName").jsonPrimitive.content)
            val firstVariables = payloads[0].getValue("variables").jsonObject
            assertEquals("spotify:playlist:abc123", firstVariables.getValue("playlistUri").jsonPrimitive.content)
            assertEquals(listOf("uid-a"), firstVariables.getValue("uids").jsonArray.map { it.jsonPrimitive.content })
            val firstPosition = firstVariables.getValue("newPosition").jsonObject
            assertEquals("BEFORE_UID", firstPosition.getValue("moveType").jsonPrimitive.content)
            assertEquals("uid-before", firstPosition.getValue("fromUid").jsonPrimitive.content)

            val secondVariables = payloads[1].getValue("variables").jsonObject
            assertEquals("spotify:playlist:abc123", secondVariables.getValue("playlistUri").jsonPrimitive.content)
            assertEquals(listOf("uid-b"), secondVariables.getValue("uids").jsonArray.map { it.jsonPrimitive.content })
            val secondPosition = secondVariables.getValue("newPosition").jsonObject
            assertEquals("BOTTOM_OF_PLAYLIST", secondPosition.getValue("moveType").jsonPrimitive.content)
            assertEquals(JsonNull, secondPosition.getValue("fromUid"))
        }

    @Test
    fun `playlist mutations fail on graphql errors and http 500`() =
        runBlocking {
            for (failure in listOf("graphql", "http")) {
                val client =
                    spotifyClient(
                        playlistResponse = {
                            if (failure == "graphql") {
                                respond(
                                    """{"errors":[{"message":"Mutation failed"}]}""",
                                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                                )
                            } else {
                                respond(
                                    "{}",
                                    HttpStatusCode.InternalServerError,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                                )
                            }
                        },
                    )
                try {
                    client.loginWithSession("cookie")
                    assertFailsWith<SpotifyException> {
                        client.addTracksToPlaylist("abc123", listOf("spotify:track:one"))
                    }
                    assertFailsWith<SpotifyException> {
                        client.removeTracksFromPlaylist("abc123", listOf("uid-one"))
                    }
                    assertFailsWith<SpotifyException> {
                        client.moveItemsInPlaylist("abc123", listOf("uid-one"), beforeUid = null)
                    }
                } finally {
                    client.close()
                }
            }
        }

    private fun pathfinderRequest(request: HttpRequestData): Pair<String, Int> {
        val payload = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
        val hash =
            payload
                .getValue("extensions")
                .jsonObject
                .getValue("persistedQuery")
                .jsonObject
                .getValue("sha256Hash")
                .jsonPrimitive
                .content
        val offset =
            payload
                .getValue("variables")
                .jsonObject
                .getValue("offset")
                .jsonPrimitive
                .content
                .toInt()
        return hash to offset
    }

    @Test
    fun `strict playlist parser rejects incomplete filtered or malformed responses`() {
        val rejected =
            listOf(
                """{"data":{"playlistV2":{}}}""",
                """{"data":{"playlistV2":{"content":{"items":[]}}}}""",
                """{"data":{"playlistV2":{"content":{"totalCount":1}}}}""",
                """{"data":{"playlistV2":{"content":{"totalCount":1,"items":[{"itemV2":{"data":{"uri":"spotify:episode:x","name":"Episode","__typename":"Episode"}}}]}}}}""",
                """{"data":{"playlistV2":{"content":{"totalCount":1,"items":[{"itemV2":{"data":{"uri":"spotify:local:x","name":"Local","__typename":"Track"}}}]}}}}""",
                """{"data":{"playlistV2":{"content":{"totalCount":1,"items":[{"itemV2":{"data":{"uri":"spotify:track:x","name":"Track","__typename":"Track"}}},null]}}}}""",
                """{"data":{"playlistV2":{"content":{"totalCount":1,"items":[{"itemV2":{"data":{"uri":"","name":"Track","__typename":"Track"}}}]}}}}""",
            )
        rejected.forEach { json ->
            val parsed = parsePlaylistContentsPageStrict(Json.parseToJsonElement(json).jsonObject)
            assertTrue(json, parsed is StrictPlaylistContentsPage.Rejected)
        }
        val valid =
            Json
                .parseToJsonElement(
                    """{"data":{"playlistV2":{"content":{"totalCount":2,"items":[{"uid":"u1","itemV2":{"data":{"uri":"spotify:track:one","name":"One","__typename":"Track"}}},{"uid":"u2","itemV2":{"data":{"uri":"spotify:track:two","name":"Two","__typename":"Track"}}}]}}}}""",
                ).jsonObject
        val parsed = parsePlaylistContentsPageStrict(valid)
        assertTrue(parsed is StrictPlaylistContentsPage.Complete)
        assertEquals(2, (parsed as StrictPlaylistContentsPage.Complete).tracks.size)
        assertEquals(2, parsed.totalCount)
    }

    @Test
    fun `strict sync snapshot requires complete stable pagination`() =
        runBlocking {
            val requestedOffsets = mutableListOf<Int>()
            val completeClient =
                spotifyClient(
                    playlistResponse = { request ->
                        val (_, offset) = pathfinderRequest(request)
                        requestedOffsets += offset
                        val count = if (offset == 0) 50 else 10
                        respond(strictPlaylistTracks(count = count, total = 60, start = offset))
                    },
                )
            try {
                completeClient.loginWithSession("cookie")
                val snapshot = completeClient.playlistTracksStrictForSync("spotify:playlist:one")
                assertEquals(60, snapshot.totalCount)
                assertEquals(60, snapshot.tracks.size)
                assertEquals(listOf(0, 50), requestedOffsets)
            } finally {
                completeClient.close()
            }

            for (bad in listOf("missing-total", "changed-total", "filtered")) {
                val client =
                    spotifyClient(
                        playlistResponse = { request ->
                            val (_, offset) = pathfinderRequest(request)
                            when {
                                bad == "missing-total" -> {
                                    respond("""{"data":{"playlistV2":{"content":{"items":[]}}}}""")
                                }

                                bad == "changed-total" && offset > 0 -> {
                                    respond(strictPlaylistTracks(50, 61, 50))
                                }

                                bad == "filtered" && offset == 0 -> {
                                    respond(
                                        """{"data":{"playlistV2":{"content":{"totalCount":1,"items":[{"itemV2":{"data":{"uri":"spotify:episode:x","name":"Episode","__typename":"Episode"}}}]}}}}""",
                                    )
                                }

                                else -> {
                                    respond(strictPlaylistTracks(50, 60, offset))
                                }
                            }
                        },
                    )
                try {
                    client.loginWithSession("cookie")
                    assertFailsWith<SpotifyException> {
                        client.playlistTracksStrictForSync("spotify:playlist:one")
                    }
                } finally {
                    client.close()
                }
            }
        }

    @Test
    fun `sync planner maps duplicate occurrences and preserves local rows and order`() {
        val rows =
            listOf(
                LocalPlaylistRow(1, "B", 0),
                LocalPlaylistRow(2, "A", 1),
                LocalPlaylistRow(3, "OWN", 2),
                LocalPlaylistRow(4, "A", 3),
                LocalPlaylistRow(5, "C", 4),
            )
        val matches =
            listOf(
                ImportTrackMatch("LP1", "SPOTIFY", trackKey("B", "B"), "B"),
                ImportTrackMatch("LP1", "SPOTIFY", trackKey("A", "A"), "A"),
                ImportTrackMatch("LP1", "SPOTIFY", trackKey("C", "C"), "C"),
            )
        val remote =
            listOf(
                track("spotify:track:c", "C", "C", "u1"),
                track("spotify:track:a", "A", "A", "u2"),
                track("spotify:track:a", "A", "A", "u3"),
                track("spotify:track:b", "B", "B", "u4"),
            )
        val plan =
            SpotifyPlaylistSync.plan(
                playlistId = "LP1",
                localRows = rows,
                matches = matches,
                baseline = emptyList(),
                remoteTracks = remote,
                manualOverrides = emptyMap(),
            )
        assertTrue(plan.additions.isEmpty())
        assertTrue(plan.removals.isEmpty())
        assertEquals(listOf(3), plan.localOnlyMappingIds)
        val desiredOrder = plan.finalRows.mapNotNull { (it as? SpotifySyncFinalRow.Existing)?.mappingId }
        assertEquals(listOf(5, 2, 3, 4, 1), desiredOrder)
        assertTrue(plan.orderChanges > 0)
        assertTrue(plan.hasChanges)
        val aAssignments =
            plan.matchAssignments
                .filter { it.trackKey == trackKey("A", "A") }
                .map { it.existingMappingId }
        assertEquals(listOf(2, 4), aAssignments)
        assertEquals(2, plan.finalRows.count { row -> row is SpotifySyncFinalRow.Existing && row.songId == "A" })
    }

    @Test
    fun `sync planner rejects ambiguous uris and ambiguous deletions but uses baseline occurrence ids`() {
        val ambiguousUri =
            runCatching {
                val rows =
                    listOf(
                        LocalPlaylistRow(1, "A", 0),
                        LocalPlaylistRow(2, "A", 1),
                    )
                SpotifyPlaylistSync.plan(
                    playlistId = "LP1",
                    localRows = rows,
                    matches = listOf(ImportTrackMatch("LP1", "SPOTIFY", trackKey("A", "A"), "A")),
                    baseline = emptyList(),
                    remoteTracks =
                        listOf(
                            track("spotify:track:a1", "A", "A", "u1"),
                            track("spotify:track:a2", "A", "A", "u2"),
                        ),
                    manualOverrides = emptyMap(),
                )
            }.exceptionOrNull()
        assertTrue(ambiguousUri is SpotifyPlaylistSyncException)
        assertEquals(SpotifySyncErrorKind.AMBIGUOUS, (ambiguousUri as SpotifyPlaylistSyncException).kind)

        val ambiguousDelete =
            runCatching {
                SpotifyPlaylistSync.plan(
                    playlistId = "LP1",
                    localRows =
                        listOf(
                            LocalPlaylistRow(1, "A", 0),
                            LocalPlaylistRow(2, "A", 1),
                        ),
                    matches = listOf(ImportTrackMatch("LP1", "SPOTIFY", trackKey("A", "A"), "A")),
                    baseline = emptyList(),
                    remoteTracks = emptyList(),
                    manualOverrides = emptyMap(),
                )
            }.exceptionOrNull()
        assertTrue(ambiguousDelete is SpotifyPlaylistSyncException)
        assertEquals(SpotifySyncErrorKind.AMBIGUOUS, (ambiguousDelete as SpotifyPlaylistSyncException).kind)

        val baselinePlan =
            SpotifyPlaylistSync.plan(
                playlistId = "LP1",
                localRows =
                    listOf(
                        LocalPlaylistRow(1, "A", 0),
                        LocalPlaylistRow(2, "A", 1),
                    ),
                matches = emptyList(),
                baseline =
                    listOf(
                        SpotifySyncBaselineEntry(
                            uri = "spotify:track:a",
                            trackKey = trackKey("A", "A"),
                            mappingId = 1,
                        ),
                    ),
                remoteTracks = emptyList(),
                manualOverrides = emptyMap(),
            )
        assertEquals(listOf(1), baselinePlan.removals.map { it.mappingId })
        assertEquals(listOf(2), baselinePlan.localOnlyMappingIds)
    }

    @Test
    fun `sync planner respects occurrence uids and does not duplicate preserved local rows`() {
        val rows =
            listOf(
                LocalPlaylistRow(1, "B", 0),
                LocalPlaylistRow(2, "A", 1),
                LocalPlaylistRow(3, "OWN", 2),
                LocalPlaylistRow(4, "A", 3),
                LocalPlaylistRow(5, "C", 4),
            )
        val baseline =
            listOf(
                SpotifySyncBaselineEntry("spotify:track:b", "b", trackKey("B", "B"), 1),
                SpotifySyncBaselineEntry("spotify:track:a", "1a", trackKey("A", "A"), 2),
                SpotifySyncBaselineEntry("spotify:track:a", "2a", trackKey("A", "A"), 4),
                SpotifySyncBaselineEntry("spotify:track:c", "c", trackKey("C", "C"), 5),
            )
        val plan =
            SpotifyPlaylistSync.plan(
                playlistId = "LP1",
                localRows = rows,
                matches = emptyList(),
                baseline = baseline,
                remoteTracks =
                    listOf(
                        track("spotify:track:b", "B", "B", "b"),
                        track("spotify:track:a", "A", "A", "2a"),
                        track("spotify:track:c", "C", "C", "c"),
                    ),
                manualOverrides = emptyMap(),
                importSourceId = "spotify:spotify:playlist:abc",
            )

        assertEquals(listOf(2), plan.removals.map { it.mappingId })
        assertEquals(listOf(1, 3, 4, 5), plan.finalRows.mapNotNull { (it as? SpotifySyncFinalRow.Existing)?.mappingId })
        assertEquals(1, plan.finalRows.count { it is SpotifySyncFinalRow.Existing && it.mappingId == 3 })
        assertEquals(4, plan.finalRows.size)
        assertFalse(plan.needsBaseline)

        val emptyRemote =
            SpotifyPlaylistSync.plan(
                playlistId = "LP2",
                localRows = listOf(LocalPlaylistRow(10, "OWN", 0)),
                matches = emptyList(),
                baseline = emptyList(),
                remoteTracks = emptyList(),
                manualOverrides = emptyMap(),
            )
        assertEquals(1, emptyRemote.finalRows.size)
        assertEquals(10, (emptyRemote.finalRows.single() as SpotifySyncFinalRow.Existing).mappingId)
    }

    @Test
    fun `sync planner protects corrected rows and rejects ambiguous manual matches`() {
        val corrected =
            SpotifyPlaylistSync.plan(
                playlistId = "LP1",
                localRows = listOf(LocalPlaylistRow(1, "NEW", 0)),
                matches = emptyList(),
                baseline =
                    listOf(
                        SpotifySyncBaselineEntry(
                            uri = "spotify:track:a",
                            uid = "a",
                            trackKey = trackKey("A", "A"),
                            mappingId = 1,
                            songId = "OLD",
                        ),
                    ),
                remoteTracks = emptyList(),
                manualOverrides = emptyMap(),
            )
        assertTrue(corrected.removals.isEmpty())
        assertEquals(listOf(1), corrected.localOnlyMappingIds)

        val unrelatedCorrection =
            SpotifyPlaylistSync.plan(
                playlistId = "LP1",
                localRows = listOf(LocalPlaylistRow(7, "OWN", 0)),
                matches = emptyList(),
                baseline = emptyList(),
                remoteTracks = emptyList(),
                manualOverrides = mapOf(trackKey("A", "A") to "OWN"),
            )
        assertTrue(unrelatedCorrection.removals.isEmpty())
        assertEquals(listOf(7), unrelatedCorrection.localOnlyMappingIds)

        val ambiguousOverride =
            runCatching {
                SpotifyPlaylistSync.plan(
                    playlistId = "LP1",
                    localRows =
                        listOf(
                            LocalPlaylistRow(1, "A", 0),
                            LocalPlaylistRow(2, "A", 1),
                        ),
                    matches = emptyList(),
                    baseline = emptyList(),
                    remoteTracks = listOf(track("spotify:track:a", "A", "A", "ua")),
                    manualOverrides = mapOf(trackKey("A", "A") to "A"),
                )
            }.exceptionOrNull()
        assertTrue(ambiguousOverride is SpotifyPlaylistSyncException)
        assertEquals(SpotifySyncErrorKind.AMBIGUOUS, (ambiguousOverride as SpotifyPlaylistSyncException).kind)
    }

    @Test
    fun `strict sync rejects repeated pages and graphql errors`() =
        runBlocking {
            val repeatedClient =
                spotifyClient(
                    playlistResponse = { request ->
                        val (_, offset) = pathfinderRequest(request)
                        if (offset == 0) {
                            respond(strictPlaylistTracks(50, 100, 0))
                        } else {
                            respond(strictPlaylistTracks(50, 100, 0))
                        }
                    },
                )
            try {
                repeatedClient.loginWithSession("cookie")
                assertFailsWith<SpotifyException> { repeatedClient.playlistTracksStrictForSync("spotify:playlist:one") }
            } finally {
                repeatedClient.close()
            }
            val graphqlClient =
                spotifyClient(
                    playlistResponse = {
                        respond(
                            """{"errors":[{"message":"failed"}],"data":{"playlistV2":{"content":{"totalCount":0,"items":[]}}}}""",
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    },
                )
            try {
                graphqlClient.loginWithSession("cookie")
                assertFailsWith<SpotifyException> { graphqlClient.playlistTracksStrictForSync("spotify:playlist:one") }
            } finally {
                graphqlClient.close()
            }
            Unit
        }

    @Test
    fun `sync apply rejects a local edit before deleting the planned row and stores the first baseline`() =
        runBlocking {
            Settings.replaceSharedForTest(Settings(MapSettings()))
            val path = Files.createTempFile("spotify-sync-apply", ".db")
            Files.deleteIfExists(path)
            val database = getDesktopDatabaseBuilder(path.toFile()).build()
            try {
                val dao = database.dao()
                dao.upsertSongEntities(
                    listOf(
                        SongEntity(id = "A", title = "A"),
                        SongEntity(id = "B", title = "B"),
                    ),
                )
                dao.insert(
                    PlaylistEntity(
                        id = "LP1",
                        name = "Imported",
                        isLocal = true,
                        isEditable = true,
                        importSourceId = "spotify:spotify:playlist:abc",
                    ),
                )
                dao.insert(PlaylistSongMap(playlistId = "LP1", songId = "A", position = 0))
                dao.insert(PlaylistSongMap(playlistId = "LP1", songId = "A", position = 1))
                val maps = dao.playlistSongMaps("LP1", Int.MIN_VALUE)
                val firstId = maps.first().id
                val matches =
                    listOf(
                        ImportTrackMatch("LP1", ImportSourceType.SPOTIFY.name, trackKey("A", "A"), "A"),
                    )
                database.importTrackMatchDao().upsert(matches)
                val playlist = dao.playlistEntityById("LP1") ?: error("Missing playlist")
                val firstPlan =
                    SpotifyPlaylistSync.plan(
                        playlistId = "LP1",
                        localRows = SpotifyPlaylistSync.fromMappings(maps),
                        matches = matches,
                        baseline =
                            listOf(
                                SpotifySyncBaselineEntry(
                                    uri = "spotify:track:a",
                                    uid = "ua",
                                    trackKey = trackKey("A", "A"),
                                    mappingId = firstId,
                                    songId = "A",
                                ),
                            ),
                        remoteTracks = emptyList(),
                        manualOverrides = emptyMap(),
                        importSourceId = "spotify:spotify:playlist:abc",
                    )
                assertEquals(listOf(firstId), firstPlan.removals.map { it.mappingId })
                dao.replaceSongInPlaylistMapping(firstId, "B")

                val manager = PlaylistImportManager(database, GlobalYouTubeRepository.instance)
                val result = manager.applySpotifyPlaylistSync(playlist, firstPlan, emptyMap())
                assertTrue(result.isFailure)
                assertEquals(2, dao.playlistSongMaps("LP1", Int.MIN_VALUE).size)
                assertEquals("B", dao.playlistSongMaps("LP1", Int.MIN_VALUE).first { it.id == firstId }.songId)

                dao.replaceSongInPlaylistMapping(firstId, "A")
                val remainingMaps = dao.playlistSongMaps("LP1", Int.MIN_VALUE)
                dao.deletePlaylistMappings("LP1", remainingMaps.map { it.id }.filter { it != firstId })
                val secondPlan =
                    SpotifyPlaylistSync.plan(
                        playlistId = "LP1",
                        localRows = listOf(LocalPlaylistRow(firstId, "A", 0)),
                        matches = matches,
                        baseline = emptyList(),
                        remoteTracks = listOf(track("spotify:track:a", "A", "A", "ua")),
                        manualOverrides = emptyMap(),
                        importSourceId = "spotify:spotify:playlist:abc",
                    )
                assertTrue(secondPlan.needsBaseline)
                assertEquals(listOf(firstId), secondPlan.finalRows.mapNotNull { (it as? SpotifySyncFinalRow.Existing)?.mappingId })
                val secondPlaylist = dao.playlistEntityById("LP1") ?: error("Missing playlist")
                val applied = manager.applySpotifyPlaylistSync(secondPlaylist, secondPlan, emptyMap())
                applied.getOrThrow()
                assertEquals(
                    listOf(
                        SpotifySyncBaselineEntry(
                            uri = "spotify:track:a",
                            uid = "ua",
                            trackKey = trackKey("A", "A"),
                            mappingId = firstId,
                            songId = "A",
                        ),
                    ),
                    SpotifyPlaylistSyncBaselineStore.get("LP1", "spotify:spotify:playlist:abc"),
                )
            } finally {
                database.close()
                Files.deleteIfExists(path)
            }
            Unit
        }

    @Test
    fun `saved albums and followed artists map to bookmark imports`() =
        runBlocking {
            val manager =
                SpotifyImportManager({
                    spotifyClient(webApiResponse = { request ->
                        if (request.url.encodedPath.endsWith("/me/albums")) {
                            respond(
                                """{"items":[{"album":{"uri":"spotify:album:1","name":"Discovery &amp; More","artists":[{"name":"Daft Punk"}],"images":[{"url":"https://img.test/album"}]}}],"total":1,"next":null}""",
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        } else {
                            respond(
                                """{"artists":{"items":[{"uri":"spotify:artist:1","name":"Radiohead","images":[{"url":"https://img.test/artist"}]}],"total":1,"next":null}}""",
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    })
                })
            try {
                manager.authenticate("cookie")
                val albums = manager.loadSavedAlbums()
                val artists = manager.loadFollowedArtists()
                assertEquals(1, albums.size)
                assertEquals("Discovery & More", albums.single().title)
                assertEquals("Daft Punk", albums.single().artist)
                assertEquals("spotify:album:1", albums.single().uri)
                assertEquals(1, artists.size)
                assertEquals("Radiohead", artists.single().name)
                assertEquals("spotify:artist:1", artists.single().uri)
            } finally {
                manager.close()
            }
        }

    private fun playlistTracks(count: Int): String =
        """{"data":{"playlistV2":{"content":{"totalCount":$count,"items":[${List(
            count,
        ) { """{"name":"Track"}""" }.joinToString(",")}]}}}}"""

    private fun strictPlaylistTracks(
        count: Int,
        total: Int,
        start: Int,
    ): String =
        """{"data":{"playlistV2":{"content":{"totalCount":$total,"items":[${List(count) { index ->
            val number = start + index + 1
            """{"uid":"uid-$number","itemV2":{"data":{"uri":"spotify:track:$number","name":"Track $number","__typename":"Track","artists":{"items":[{"profile":{"name":"Artist"}}]}}}}"""
        }.joinToString(",")}]}}}}"""

    private fun track(
        uri: String,
        name: String,
        artist: String,
        uid: String,
    ): TrackItem = TrackItem(uri = uri, name = name, artists = listOf(artist), uid = uid)

    private fun trackKey(
        title: String,
        artist: String,
    ): String = PlaylistImportManager.CsvTrack(title = title, artist = artist, videoId = null).matchKey()

    private suspend fun verifyDelayedRestoreCannotReplace(replacement: String?) =
        coroutineScope {
            var stored =
                SpotifyImportManager.sessionJsonForTest(
                    SpotifySession(
                        cookies = mapOf("sp_dc" to "old-cookie"),
                        accessToken = "expired-access",
                        accessTokenExpiresAtMs = 0,
                        clientToken = "client-token",
                        clientTokenFetchedAtMs = System.currentTimeMillis(),
                    ),
                )
            val restoreStarted = CompletableDeferred<Unit>()
            val releaseRestore = CompletableDeferred<Unit>()
            val clientCount = AtomicInteger()
            val manager =
                SpotifyImportManager(
                    clientFactory = {
                        val clientNumber = clientCount.incrementAndGet()
                        spotifyClient(
                            tokenResponse = {
                                if (clientNumber == 1) {
                                    restoreStarted.complete(Unit)
                                    releaseRestore.await()
                                }
                                respond(
                                    """{"accessToken":"access-$clientNumber","accessTokenExpirationTimestampMs":9223372036854775807,"isAnonymous":false}""",
                                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                                )
                            },
                        )
                    },
                    loadStoredSession = { stored },
                    saveStoredSession = { stored = it },
                )
            try {
                val restore = async { manager.restorePersistedSession() }
                restoreStarted.await()

                if (replacement == null) {
                    manager.logout()
                    assertEquals("", stored)
                } else {
                    manager.authenticate(replacement)
                    assertEquals(replacement, Json.decodeFromString<SpotifySession>(stored).cookies["sp_dc"])
                }

                releaseRestore.complete(Unit)
                assertFalse(restore.await())
                if (replacement == null) {
                    assertFalse(manager.isAuthenticated)
                    assertEquals("", stored)
                } else {
                    assertTrue(manager.isAuthenticated)
                    assertEquals(replacement, Json.decodeFromString<SpotifySession>(stored).cookies["sp_dc"])
                }
            } finally {
                releaseRestore.complete(Unit)
                manager.close()
            }
        }

    private fun spotifyClient(
        tokenCount: AtomicInteger = AtomicInteger(),
        tokenStatus: HttpStatusCode = HttpStatusCode.OK,
        tokenResponse: (suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData)? = null,
        playlistResponse: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { error("Unexpected playlist request") },
        webApiResponse: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { error("Unexpected Web API request") },
    ): SpotifyClient =
        SpotifyClient.create(
            SpotifyConfig(
                engine =
                    MockEngine { request ->
                        when (request.url.host) {
                            "open.spotify.com" -> {
                                tokenResponse?.invoke(this, request)
                                    ?: respond(
                                        """{"accessToken":"access-${tokenCount.incrementAndGet()}","accessTokenExpirationTimestampMs":9223372036854775807,"isAnonymous":false}""",
                                        tokenStatus,
                                        headersOf(HttpHeaders.ContentType, "application/json"),
                                    )
                            }

                            "clienttoken.spotify.com" -> {
                                respond(
                                    """{"granted_token":{"token":"client-token"}}""",
                                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                                )
                            }

                            "api-partner.spotify.com" -> {
                                playlistResponse(request)
                            }

                            "api.spotify.com" -> {
                                webApiResponse(request)
                            }

                            else -> {
                                error("Unexpected host ${request.url.host}")
                            }
                        }
                    },
                logLevel = LogLevel.NONE,
            ),
        )
}
