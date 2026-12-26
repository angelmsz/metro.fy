package com.metrolist.shared.spotifyimport

import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.youtube.playback.PlaybackEventLog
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
import meow.nyx.spotlib.TrackItem
import meow.nyx.spotlib.addTracksToPlaylist
import meow.nyx.spotlib.moveItemsInPlaylist
import meow.nyx.spotlib.parseLibraryPage
import meow.nyx.spotlib.parsePlaylistContentsPage
import meow.nyx.spotlib.removeTracksFromPlaylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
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
