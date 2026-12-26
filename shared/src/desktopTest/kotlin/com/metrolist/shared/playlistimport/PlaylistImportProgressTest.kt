package com.metrolist.shared.playlistimport

import com.metrolist.innertubex.InnerTube
import com.metrolist.shared.api.YouTubeRepository
import com.metrolist.shared.db.entities.ArtistEntity
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.db.entities.SongArtistMap
import com.metrolist.shared.db.entities.SongEntity
import com.metrolist.shared.db.getDatabaseBuilder
import com.metrolist.shared.model.AlbumTiny
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.russhwolf.settings.MapSettings
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class PlaylistImportProgressTest {
    @Test
    fun localImportCommitsInChunksAndPersistsCoverDescriptionAndMatchCache() =
        runBlocking {
            val path = Files.createTempFile("playlist-progress", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val client = HttpClient(MockEngine { error("Local import must not use the network") })
            val tube = InnerTube(client, retryDelay = {})
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                val manager = PlaylistImportManager(database, YouTubeRepository(tube))
                val tracks =
                    (1..220).map { index ->
                        PlaylistImportManager.CsvTrack(
                            title = "Local $index",
                            artist = "Artist",
                            videoId = null,
                            directReference = "file:///music/$index.mp3",
                            isResolvedLocalReference = true,
                        )
                    }
                val savedCounts = mutableListOf<Int>()
                val resolvedCounts = mutableListOf<Int>()
                val result =
                    manager
                        .importTracksProgressively(
                            name = "Long playlist",
                            tracks = tracks,
                            destination = PlaylistImportManager.Destination.NewLocal,
                            provider = ImportSourceType.FILE_OR_TEXT,
                            coverUrl = "https://example.invalid/cover.jpg",
                            description = "Imported description",
                            onResolving = { resolved, _, _ -> resolvedCounts += resolved },
                            onSaving = { imported, _, _ -> savedCounts += imported },
                        ).getOrThrow()
                assertEquals(220, result.result.importedSongCount)
                assertEquals(220, result.resolvedSongCount)
                assertEquals(220, database.dao().playlistSongMaps(result.result.playlist.id, 0).size)
                val stored = database.dao().findPlaylistEntity(result.result.playlist.id)
                assertNotNull(stored)
                assertEquals("https://example.invalid/cover.jpg", stored?.thumbnailUrl)
                assertEquals("https://example.invalid/cover.jpg", stored?.customThumbnailUrl)
                assertEquals("Imported description", stored?.description)
                assertEquals(
                    220,
                    database.importTrackMatchDao().importTrackMatches(result.result.playlist.id, ImportSourceType.FILE_OR_TEXT.name).size,
                )
                assertTrue(savedCounts.size >= 3)
                assertEquals(220, savedCounts.last())
                assertTrue(resolvedCounts.any { it == PlaylistImportManager.LOCAL_IMPORT_CHUNK_SIZE })
                assertTrue(savedCounts.distinct().size >= 3)
            } finally {
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun resumedImportReusesCachedMatchWithoutSearchingAgain() =
        runBlocking {
            val path = Files.createTempFile("playlist-resume", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val client = HttpClient(MockEngine { error("Cached match must avoid the network") })
            val tube = InnerTube(client, retryDelay = {})
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                val manager = PlaylistImportManager(database, YouTubeRepository(tube))
                val provider = ImportSourceType.SPOTIFY
                val originalTrack =
                    PlaylistImportManager.CsvTrack(
                        title = "Cached Song",
                        artist = "Artist",
                        videoId = null,
                        directReference = "file:///music/cached.mp3",
                        isResolvedLocalReference = true,
                        album = "Album",
                    )
                val first =
                    manager
                        .importTracksProgressively(
                            name = "Resumed",
                            tracks = listOf(originalTrack),
                            destination = PlaylistImportManager.Destination.NewLocal,
                            provider = provider,
                        ).getOrThrow()
                val replayTrack = originalTrack.copy(isResolvedLocalReference = false)
                val resumed =
                    manager
                        .importTracksProgressively(
                            name = first.result.playlist.name,
                            tracks = listOf(replayTrack),
                            destination = PlaylistImportManager.Destination.EXISTING(first.result.playlist),
                            provider = provider,
                            coverUrl = "https://example.invalid/new-cover.jpg",
                            description = "Updated description",
                        ).getOrThrow()
                assertEquals(1, resumed.resolvedSongCount)
                assertEquals(0, resumed.result.importedSongCount)
                assertEquals(1, database.dao().playlistSongMaps(first.result.playlist.id, 0).size)
                val updated = database.dao().findPlaylistEntity(first.result.playlist.id)
                assertEquals("https://example.invalid/new-cover.jpg", updated?.thumbnailUrl)
                assertEquals("https://example.invalid/new-cover.jpg", updated?.customThumbnailUrl)
                assertEquals("Updated description", updated?.description)
            } finally {
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun favoritesImportMarksSongsLikedAndInLibraryDirectlyInRoom() =
        runBlocking {
            val path = Files.createTempFile("playlist-favorites", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val client = HttpClient(MockEngine { error("Local favorites must not use the network") })
            val tube = InnerTube(client, retryDelay = {})
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                val manager = PlaylistImportManager(database, YouTubeRepository(tube))
                val tracks =
                    listOf(
                        PlaylistImportManager.CsvTrack(
                            title = "Liked One",
                            artist = "Artist",
                            videoId = null,
                            directReference = "file:///music/liked-1.mp3",
                            isResolvedLocalReference = true,
                        ),
                        PlaylistImportManager.CsvTrack(
                            title = "Liked Two",
                            artist = "Artist",
                            videoId = null,
                            directReference = "file:///music/liked-2.mp3",
                            isResolvedLocalReference = true,
                        ),
                    )
                val result =
                    manager
                        .importTracksProgressively(
                            name = "Liked songs",
                            tracks = tracks,
                            destination = PlaylistImportManager.Destination.Favorites,
                            provider = ImportSourceType.SPOTIFY,
                        ).getOrThrow()
                assertEquals(2, result.result.importedSongCount)
                val stored = database.dao().songEntitiesByIds(listOf("file:///music/liked-1.mp3", "file:///music/liked-2.mp3"))
                assertEquals(2, stored.size)
                assertTrue(stored.all { it.liked && it.inLibrary != null })
            } finally {
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun localImportAllowsMoreThanRemoteTrackLimitButRemoteStillRejects() =
        runBlocking {
            val path = Files.createTempFile("playlist-limit", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val client = HttpClient(MockEngine { error("Resolution should not start") })
            val tube = InnerTube(client, retryDelay = {})
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                val manager = PlaylistImportManager(database, YouTubeRepository(tube))
                val tracks =
                    List(PlaylistImportManager.MAX_PLAYLIST_TRACKS + 1) {
                        PlaylistImportManager.CsvTrack("Song $it", "Artist", null)
                    }
                val remote =
                    runCatching {
                        manager.resolveImportTracks(
                            tracks,
                            PlaylistImportManager.Destination.NewSynced,
                            provider = ImportSourceType.SPOTIFY,
                        )
                    }.exceptionOrNull()
                assertEquals(ImportErrorKey.TooManyTracks, (remote as? ImportException)?.errorKey)
            } finally {
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun crossPlaylistGlobalCacheReusesProviderMatchWithoutNetwork() =
        runBlocking {
            val path = Files.createTempFile("playlist-global-cache", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val client = HttpClient(MockEngine { error("Global cross-playlist cache must avoid the network") })
            val tube = InnerTube(client, retryDelay = {})
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                PlaylistImportManager.clearSessionMatchCache()
                val manager = PlaylistImportManager(database, YouTubeRepository(tube))
                val provider = ImportSourceType.SPOTIFY
                val originalTrack =
                    PlaylistImportManager.CsvTrack(
                        title = "Shared Track",
                        artist = "Shared Artist",
                        videoId = null,
                        directReference = "file:///music/shared.mp3",
                        isResolvedLocalReference = true,
                        album = "Shared Album",
                    )
                manager
                    .importTracksProgressively(
                        name = "Playlist A",
                        tracks = listOf(originalTrack),
                        destination = PlaylistImportManager.Destination.NewLocal,
                        provider = provider,
                    ).getOrThrow()

                PlaylistImportManager.clearSessionMatchCache()
                val secondPlaylist =
                    manager
                        .importTracksProgressively(
                            name = "Playlist B",
                            tracks = listOf(originalTrack.copy(isResolvedLocalReference = false)),
                            destination = PlaylistImportManager.Destination.NewLocal,
                            provider = provider,
                        ).getOrThrow()

                assertEquals(1, secondPlaylist.resolvedSongCount)
                assertEquals(1, secondPlaylist.result.importedSongCount)
                assertEquals(1, database.dao().playlistSongMaps(secondPlaylist.result.playlist.id, 0).size)
            } finally {
                PlaylistImportManager.clearSessionMatchCache()
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun localLibraryFastPathResolvesExistingRoomSongWithoutNetwork() =
        runBlocking {
            val path = Files.createTempFile("playlist-local-fastpath", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val client = HttpClient(MockEngine { error("Local Room library fast-path must avoid the network") })
            val tube = InnerTube(client, retryDelay = {})
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                PlaylistImportManager.clearSessionMatchCache()
                val dao = database.dao()
                dao.upsert(SongEntity(id = "yt-bohemian", title = "Bohemian Rhapsody", duration = 354))
                dao.upsert(ArtistEntity(id = "ar-queen", name = "Queen"))
                dao.upsert(SongArtistMap("yt-bohemian", "ar-queen", 0))

                val manager = PlaylistImportManager(database, YouTubeRepository(tube))
                val track =
                    PlaylistImportManager.CsvTrack(
                        title = "Bohemian Rhapsody - 2011 Remaster",
                        artist = "Queen",
                        videoId = null,
                        durationSeconds = 361L,
                    )
                val result =
                    manager
                        .importTracksProgressively(
                            name = "Classic Rock",
                            tracks = listOf(track),
                            destination = PlaylistImportManager.Destination.NewLocal,
                            provider = ImportSourceType.SPOTIFY,
                        ).getOrThrow()

                assertEquals(1, result.resolvedSongCount)
                assertEquals(1, result.result.importedSongCount)
                val maps = database.dao().playlistSongMaps(result.result.playlist.id, 0)
                assertEquals(listOf("yt-bohemian"), maps.map { it.songId })
            } finally {
                PlaylistImportManager.clearSessionMatchCache()
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun batchDeduplicationIssuesSingleNetworkSearchForDuplicateTracks() =
        runBlocking {
            val path = Files.createTempFile("playlist-dedup", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val requests = AtomicInteger(0)
            val client =
                HttpClient(
                    MockEngine {
                        requests.incrementAndGet()
                        respond("{}", headers = headersOf(HttpHeaders.ContentType, "application/json"))
                    },
                ) {
                    install(ContentNegotiation) {
                        json(Json { ignoreUnknownKeys = true })
                    }
                }
            val tube = InnerTube(client, retryDelay = {})
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                PlaylistImportManager.clearSessionMatchCache()
                val manager = PlaylistImportManager(database, YouTubeRepository(tube))
                val duplicateTrack =
                    PlaylistImportManager.CsvTrack(
                        title = "Nonexistent Duplicate Track",
                        artist = "Unknown Artist",
                        videoId = null,
                    )
                val singleResolved =
                    manager.resolveImportTracks(
                        tracks = listOf(duplicateTrack),
                        destination = PlaylistImportManager.Destination.NewLocal,
                        provider = ImportSourceType.SPOTIFY,
                    )
                val singleTrackRequests = requests.getAndSet(0)
                val resolved =
                    manager.resolveImportTracks(
                        tracks = List(5) { duplicateTrack },
                        destination = PlaylistImportManager.Destination.NewLocal,
                        provider = ImportSourceType.SPOTIFY,
                    )
                assertTrue(singleResolved.isEmpty())
                assertTrue(resolved.isEmpty())
                assertTrue(singleTrackRequests >= 1)
                assertEquals(singleTrackRequests, requests.get())
            } finally {
                PlaylistImportManager.clearSessionMatchCache()
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun bestTrackMatchStripsSpotifyEditionSuffixesAndAllowsEightSecondTolerance() {
        val candidate =
            SongItem(
                id = "yt-1",
                title = "Time",
                thumbnail = null,
                artists = listOf(ArtistTiny("ar-1", "Pink Floyd")),
                album = null,
                duration = 413L,
            )
        val suffixVariants =
            listOf(
                "Time - 2011 Remaster",
                "Time (Remastered 2020)",
                "Time (Deluxe)",
                "Time (Radio Edit)",
                "Time - Single Version",
                "Time (Explicit)",
            )
        suffixVariants.forEach { variantTitle ->
            val match =
                PlaylistImportManager.bestTrackMatch(
                    PlaylistImportManager.CsvTrack(
                        title = variantTitle,
                        artist = "Pink Floyd",
                        videoId = null,
                        durationSeconds = 421L,
                    ),
                    listOf(candidate),
                )
            assertEquals("Expected match for $variantTitle", "yt-1", match?.id)
        }
        val closerDuration =
            candidate.copy(id = "yt-close", duration = 419L)
        val fartherDuration =
            candidate.copy(id = "yt-far", duration = 450L)
        val preferred =
            PlaylistImportManager.bestTrackMatch(
                PlaylistImportManager.CsvTrack(
                    title = "Time - 2011 Remaster",
                    artist = "Pink Floyd",
                    videoId = null,
                    durationSeconds = 421L,
                ),
                listOf(fartherDuration, closerDuration),
            )
        assertEquals("yt-close", preferred?.id)

        val wrongArtist =
            PlaylistImportManager.bestTrackMatch(
                PlaylistImportManager.CsvTrack(
                    title = "Time - 2011 Remaster",
                    artist = "Pink Floyd",
                    videoId = null,
                    durationSeconds = 413L,
                ),
                listOf(candidate.copy(id = "yt-other", artists = listOf(ArtistTiny("ar-2", "Unrelated Tribute Band")))),
            )
        assertNull(wrongArtist)
    }

    @Test
    fun resolutionSearchQueriesPrefersTitleAndArtistBeforeAlbum() {
        val track =
            PlaylistImportManager.CsvTrack(
                title = "Bohemian Rhapsody",
                artist = "Queen",
                videoId = null,
                album = "A Night at the Opera (Deluxe Edition)",
            )
        val queries = PlaylistImportManager.resolutionSearchQueries(track, ImportSourceType.SPOTIFY)
        assertTrue(queries.size >= 2)
        assertEquals("Bohemian Rhapsody Queen", queries[0])
        assertTrue(queries[1].startsWith("Bohemian Rhapsody Queen A Night at the Opera"))
    }

    @Test
    fun albumBatchPreResolutionResolvesAlbumClusterWithTwoAlbumRequests() =
        runBlocking {
            val path = Files.createTempFile("playlist-album-batch", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val albumSearchRequests = AtomicInteger(0)
            val albumBrowseRequests = AtomicInteger(0)
            val trackSearchRequests = AtomicInteger(0)
            val apiRequests = AtomicInteger(0)
            val albumBrowseId = "MPREb_darkside"
            val albumSearchJson =
                """
                {
                  "contents": {
                    "sectionListRenderer": {
                      "contents": [
                        {
                          "musicShelfRenderer": {
                            "contents": [
                              {
                                "musicResponsiveListItemRenderer": {
                                  "navigationEndpoint": {
                                    "browseEndpoint": {
                                      "browseId": "$albumBrowseId",
                                      "browseEndpointContextSupportedConfigs": {
                                        "browseEndpointContextMusicConfig": {
                                          "pageType": "MUSIC_PAGE_TYPE_ALBUM"
                                        }
                                      }
                                    }
                                  },
                                  "flexColumns": [
                                    {
                                      "musicResponsiveListItemFlexColumnRenderer": {
                                        "text": { "runs": [ { "text": "The Dark Side of the Moon" } ] }
                                      }
                                    },
                                    {
                                      "musicResponsiveListItemFlexColumnRenderer": {
                                        "text": {
                                          "runs": [
                                            { "text": "Album" },
                                            { "text": " • " },
                                            {
                                              "text": "Pink Floyd",
                                              "navigationEndpoint": {
                                                "browseEndpoint": { "browseId": "UCpinkfloyd" }
                                              }
                                            },
                                            { "text": " • " },
                                            { "text": "1973" }
                                          ]
                                        }
                                      }
                                    }
                                  ]
                                }
                              }
                            ]
                          }
                        }
                      ]
                    }
                  }
                }
                """.trimIndent()

            fun albumTrackRow(
                videoId: String,
                title: String,
                durationText: String,
            ): String =
                """
                {
                  "musicResponsiveListItemRenderer": {
                    "playlistItemData": { "videoId": "$videoId" },
                    "flexColumns": [
                      {
                        "musicResponsiveListItemFlexColumnRenderer": {
                          "text": { "runs": [ { "text": "$title" } ] }
                        }
                      },
                      {
                        "musicResponsiveListItemFlexColumnRenderer": {
                          "text": {
                            "runs": [
                              {
                                "text": "Pink Floyd",
                                "navigationEndpoint": { "browseEndpoint": { "browseId": "UCpinkfloyd" } }
                              },
                              { "text": " • " },
                              {
                                "text": "The Dark Side of the Moon",
                                "navigationEndpoint": { "browseEndpoint": { "browseId": "$albumBrowseId" } }
                              },
                              { "text": " • " },
                              { "text": "$durationText" }
                            ]
                          }
                        }
                      }
                    ],
                    "fixedColumns": [
                      {
                        "musicResponsiveListItemFixedColumnRenderer": {
                          "text": { "runs": [ { "text": "$durationText" } ] }
                        }
                      }
                    ]
                  }
                }
                """.trimIndent()

            val albumBrowseJson =
                """
                {
                  "contents": {
                    "twoColumnBrowseResultsRenderer": {
                      "tabs": [
                        {
                          "tabRenderer": {
                            "content": {
                              "sectionListRenderer": {
                                "contents": [
                                  {
                                    "musicResponsiveHeaderRenderer": {
                                      "title": { "runs": [ { "text": "The Dark Side of the Moon" } ] },
                                      "straplineTextOne": {
                                        "runs": [
                                          {
                                            "text": "Pink Floyd",
                                            "navigationEndpoint": { "browseEndpoint": { "browseId": "UCpinkfloyd" } }
                                          }
                                        ]
                                      },
                                      "subtitle": { "runs": [ { "text": "Album" }, { "text": " • " }, { "text": "1973" } ] }
                                    }
                                  }
                                ]
                              }
                            }
                          }
                        }
                      ],
                      "secondaryContents": {
                        "sectionListRenderer": {
                          "contents": [
                            {
                              "musicShelfRenderer": {
                                "contents": [
                                  ${albumTrackRow("yt-speak", "Speak to Me", "1:30")},
                                  ${albumTrackRow("yt-breathe", "Breathe (In the Air)", "2:49")},
                                  ${albumTrackRow("yt-time", "Time", "6:53")},
                                  ${albumTrackRow("yt-money", "Money", "6:22")}
                                ]
                              }
                            }
                          ]
                        }
                      }
                    }
                  }
                }
                """.trimIndent()

            val client =
                HttpClient(
                    MockEngine { request ->
                        val pathName = request.url.encodedPath
                        if (!pathName.contains("/youtubei/")) {
                            return@MockEngine respond("{}", headers = headersOf(HttpHeaders.ContentType, "application/json"))
                        }
                        apiRequests.incrementAndGet()
                        val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                        val responseJson =
                            when {
                                pathName.endsWith("/search") && body["params"]?.jsonPrimitive?.content == SearchFilter.ALBUM.value -> {
                                    albumSearchRequests.incrementAndGet()
                                    albumSearchJson
                                }

                                pathName.endsWith("/browse") && body["browseId"]?.jsonPrimitive?.content == albumBrowseId -> {
                                    albumBrowseRequests.incrementAndGet()
                                    albumBrowseJson
                                }

                                pathName.endsWith("/search") -> {
                                    trackSearchRequests.incrementAndGet()
                                    error("Album batch pre-resolution should not issue individual track search: path=$pathName body=$body")
                                }

                                else -> {
                                    error("Album batch pre-resolution should not issue extra request: path=$pathName body=$body")
                                }
                            }
                        respond(responseJson, headers = headersOf(HttpHeaders.ContentType, "application/json"))
                    },
                ) {
                    install(ContentNegotiation) {
                        json(Json { ignoreUnknownKeys = true })
                    }
                }
            val tube = InnerTube(client, retryDelay = {})
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                PlaylistImportManager.clearSessionMatchCache()
                val manager = PlaylistImportManager(database, YouTubeRepository(tube))
                val tracks =
                    listOf(
                        PlaylistImportManager.CsvTrack(
                            title = "Speak to Me",
                            artist = "Pink Floyd",
                            videoId = null,
                            album = "The Dark Side of the Moon",
                            durationSeconds = 90L,
                            albumUri = "spotify:album:darkside",
                            albumArtist = "Pink Floyd",
                            trackNumber = 1,
                        ),
                        PlaylistImportManager.CsvTrack(
                            title = "Breathe (In the Air)",
                            artist = "Pink Floyd",
                            videoId = null,
                            album = "The Dark Side of the Moon",
                            durationSeconds = 169L,
                            albumUri = "spotify:album:darkside",
                            albumArtist = "Pink Floyd",
                            trackNumber = 2,
                        ),
                        PlaylistImportManager.CsvTrack(
                            title = "Time",
                            artist = "Pink Floyd",
                            videoId = null,
                            album = "The Dark Side of the Moon",
                            durationSeconds = 413L,
                            albumUri = "spotify:album:darkside",
                            albumArtist = "Pink Floyd",
                            trackNumber = 4,
                        ),
                        PlaylistImportManager.CsvTrack(
                            title = "Money",
                            artist = "Pink Floyd",
                            videoId = null,
                            album = "The Dark Side of the Moon",
                            durationSeconds = 382L,
                            albumUri = "spotify:album:darkside",
                            albumArtist = "Pink Floyd",
                            trackNumber = 6,
                        ),
                    )
                val result =
                    manager
                        .importTracksProgressively(
                            name = "Dark Side Batch",
                            tracks = tracks,
                            destination = PlaylistImportManager.Destination.NewLocal,
                            provider = ImportSourceType.SPOTIFY,
                        ).getOrThrow()

                assertEquals(4, result.resolvedSongCount)
                assertEquals(4, result.result.importedSongCount)
                assertTrue(result.unresolvedTracks.isEmpty())
                assertEquals(1, albumSearchRequests.get())
                assertEquals(1, albumBrowseRequests.get())
                assertEquals(0, trackSearchRequests.get())
                assertEquals(2, apiRequests.get())
                val persistedIds = database.dao().playlistSongMaps(result.result.playlist.id, 0).map { it.songId }
                assertEquals(listOf("yt-speak", "yt-breathe", "yt-time", "yt-money"), persistedIds)
            } finally {
                PlaylistImportManager.clearSessionMatchCache()
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun singleTrackNetworkErrorSkipsUnresolvedTrackWithoutFailingPlaylist() =
        runBlocking {
            val path = Files.createTempFile("playlist-resilient", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val client =
                HttpClient(
                    MockEngine {
                        throw IllegalStateException("Transient parse error")
                    },
                )
            val tube = InnerTube(client, retryDelay = {})
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                PlaylistImportManager.clearSessionMatchCache()
                val manager = PlaylistImportManager(database, YouTubeRepository(tube))
                val tracks =
                    listOf(
                        PlaylistImportManager.CsvTrack(
                            title = "Local Good Track",
                            artist = "Good Artist",
                            videoId = null,
                            directReference = "file:///music/good.mp3",
                            isResolvedLocalReference = true,
                        ),
                        PlaylistImportManager.CsvTrack(
                            title = "Transient Failing Track",
                            artist = "Bad Artist",
                            videoId = null,
                        ),
                    )
                val result =
                    manager
                        .importTracksProgressively(
                            name = "Resilient Playlist",
                            tracks = tracks,
                            destination = PlaylistImportManager.Destination.NewLocal,
                            provider = ImportSourceType.SPOTIFY,
                            importSourceId = "spotify:spotify:playlist:resilient1",
                        ).getOrThrow()
                assertEquals(1, result.resolvedSongCount)
                assertEquals(1, result.result.importedSongCount)
                assertEquals(1, result.pendingTracks.size)
                assertEquals("Transient Failing Track", result.pendingTracks.single().title)
                assertTrue(result.unresolvedTracks.isEmpty())
                assertEquals(PendingImportPauseReason.YOUTUBE_UNAVAILABLE, result.pauseReason)
                val existing = manager.findExistingLocalPlaylist("Resilient Playlist", "spotify:spotify:playlist:resilient1")
                assertNotNull(existing)
                assertEquals("spotify:spotify:playlist:resilient1", existing?.importSourceId)
            } finally {
                PlaylistImportManager.clearSessionMatchCache()
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun localLibraryRemixIsIgnoredWhenResolvingOriginalSong() =
        runBlocking {
            val path = Files.createTempFile("playlist-local-remix", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val searchRequests = AtomicInteger(0)
            val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
            val client =
                HttpClient(
                    MockEngine { request ->
                        val pathName = request.url.encodedPath
                        if (!pathName.contains("/youtubei/")) {
                            return@MockEngine respond("{}", headers = jsonHeaders)
                        }
                        if (pathName.endsWith("/search")) {
                            searchRequests.incrementAndGet()
                            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                            val query = body["query"]?.jsonPrimitive?.content.orEmpty()
                            val response =
                                if (query.contains("Bohemian Rhapsody")) {
                                    songSearchResponse(
                                        listOf(
                                            songSearchRow(
                                                videoId = "yt-original",
                                                title = "Bohemian Rhapsody",
                                                artist = "Queen",
                                                durationText = "5:54",
                                                album = "A Night at the Opera",
                                            ),
                                        ),
                                    )
                                } else {
                                    "{}"
                                }
                            respond(response, headers = jsonHeaders)
                        } else {
                            error("Unexpected request: $pathName")
                        }
                    },
                ) {
                    install(ContentNegotiation) {
                        json(Json { ignoreUnknownKeys = true })
                    }
                }
            val tube = InnerTube(client, retryDelay = {})
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                PlaylistImportManager.clearSessionMatchCache()
                val dao = database.dao()
                dao.upsert(
                    SongEntity(
                        id = "yt-local-remix",
                        title = "Bohemian Rhapsody",
                        duration = 360,
                        albumName = "Remix",
                    ),
                )
                dao.upsert(ArtistEntity(id = "ar-queen", name = "Queen"))
                dao.upsert(SongArtistMap("yt-local-remix", "ar-queen", 0))
                val manager = PlaylistImportManager(database, YouTubeRepository(tube))
                val result =
                    manager
                        .importTracksProgressively(
                            name = "Original Only",
                            tracks =
                                listOf(
                                    PlaylistImportManager.CsvTrack(
                                        title = "Bohemian Rhapsody",
                                        artist = "Queen",
                                        videoId = null,
                                        durationSeconds = 354L,
                                    ),
                                ),
                            destination = PlaylistImportManager.Destination.NewLocal,
                            provider = ImportSourceType.SPOTIFY,
                        ).getOrThrow()

                assertEquals(1, result.resolvedSongCount)
                assertEquals(1, result.result.importedSongCount)
                assertEquals(1, searchRequests.get())
                assertEquals(
                    listOf("yt-original"),
                    dao.playlistSongMaps(result.result.playlist.id, 0).map { it.songId },
                )
                assertTrue(result.reviewTracks.isEmpty())
            } finally {
                PlaylistImportManager.clearSessionMatchCache()
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun ladderUsesSharedAlbumCacheForOtherVersionAndAcceptsDoubtful() =
        runBlocking {
            val path = Files.createTempFile("playlist-ladder-review", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val albumSearchRequests = AtomicInteger(0)
            val albumBrowseRequests = AtomicInteger(0)
            val albumBrowseId = "MPREb_shared"
            val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
            val client =
                HttpClient(
                    MockEngine { request ->
                        val pathName = request.url.encodedPath
                        if (!pathName.contains("/youtubei/")) {
                            return@MockEngine respond("{}", headers = jsonHeaders)
                        }
                        val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                        val response =
                            when {
                                pathName.endsWith("/search") -> {
                                    val params = body["params"]?.jsonPrimitive?.content
                                    val query = body["query"]?.jsonPrimitive?.content.orEmpty()
                                    when {
                                        params == SearchFilter.ALBUM.value -> {
                                            albumSearchRequests.incrementAndGet()
                                            albumSearchResponse(albumBrowseId)
                                        }

                                        query.contains("Song Gamma") -> {
                                            songSearchResponse(
                                                listOf(
                                                    songSearchRow(
                                                        videoId = "yt-gamma-live",
                                                        title = "Song Gamma (Live)",
                                                        artist = "Test Artist",
                                                        durationText = "3:20",
                                                    ),
                                                ),
                                            )
                                        }

                                        else -> {
                                            "{}"
                                        }
                                    }
                                }

                                pathName.endsWith("/browse") &&
                                    body["browseId"]?.jsonPrimitive?.content == albumBrowseId -> {
                                    albumBrowseRequests.incrementAndGet()
                                    albumBrowseResponse(
                                        albumBrowseId,
                                        listOf(
                                            songSearchRow(
                                                videoId = "yt-alpha-live",
                                                title = "Song Alpha (Live)",
                                                artist = "Test Artist",
                                                durationText = "3:31",
                                                album = "Shared Album",
                                            ),
                                            songSearchRow(
                                                videoId = "yt-beta-live",
                                                title = "Song Beta (Live)",
                                                artist = "Test Artist",
                                                durationText = "3:41",
                                                album = "Shared Album",
                                            ),
                                        ),
                                    )
                                }

                                else -> {
                                    error("Unexpected request: $pathName body=$body")
                                }
                            }
                        respond(response, headers = jsonHeaders)
                    },
                ) {
                    install(ContentNegotiation) {
                        json(Json { ignoreUnknownKeys = true })
                    }
                }
            val tube = InnerTube(client, retryDelay = {})
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                PlaylistImportManager.clearSessionMatchCache()
                val manager = PlaylistImportManager(database, YouTubeRepository(tube))
                val tracks =
                    listOf(
                        PlaylistImportManager.CsvTrack(
                            title = "Song Alpha",
                            artist = "Test Artist",
                            videoId = null,
                            album = "Shared Album",
                            durationSeconds = 200L,
                            trackNumber = 1,
                        ),
                        PlaylistImportManager.CsvTrack(
                            title = "Song Beta",
                            artist = "Test Artist",
                            videoId = null,
                            album = "Shared Album",
                            durationSeconds = 210L,
                            trackNumber = 2,
                        ),
                        PlaylistImportManager.CsvTrack(
                            title = "Song Gamma",
                            artist = "Test Artist",
                            videoId = null,
                            durationSeconds = 200L,
                        ),
                    )
                val result =
                    manager
                        .importTracksProgressively(
                            name = "Review Ladder",
                            tracks = tracks,
                            destination = PlaylistImportManager.Destination.NewLocal,
                            provider = ImportSourceType.SPOTIFY,
                        ).getOrThrow()

                assertEquals(1, result.resolvedSongCount)
                assertEquals(1, result.result.importedSongCount)
                assertEquals(setOf("Song Alpha", "Song Beta"), result.unresolvedTracks.map { it.title }.toSet())
                val reviews = result.reviewTracks.associateBy { it.track.title }
                assertEquals(3, result.reviewTracks.size)
                val alphaReview = reviews["Song Alpha"]
                assertNotNull(alphaReview)
                assertEquals(SongMatchEngine.Confidence.OTHER_VERSION, alphaReview?.confidence)
                assertEquals("yt-alpha-live", alphaReview?.song?.id)
                assertTrue((alphaReview?.score ?: 0) > 0)
                val betaReview = reviews["Song Beta"]
                assertNotNull(betaReview)
                assertEquals(SongMatchEngine.Confidence.OTHER_VERSION, betaReview?.confidence)
                assertEquals("yt-beta-live", betaReview?.song?.id)
                val gammaReview = reviews["Song Gamma"]
                assertNotNull(gammaReview)
                assertEquals(SongMatchEngine.Confidence.DOUBTFUL, gammaReview?.confidence)
                assertEquals("yt-gamma-live", gammaReview?.song?.id)
                assertTrue((gammaReview?.score ?: 0) >= 55)

                assertEquals(
                    listOf("yt-gamma-live"),
                    database.dao().playlistSongMaps(result.result.playlist.id, 0).map { it.songId },
                )
                val cachedMatches =
                    database.importTrackMatchDao().importTrackMatches(result.result.playlist.id, ImportSourceType.SPOTIFY.name)
                assertEquals(1, cachedMatches.size)
                assertEquals("yt-gamma-live", cachedMatches.single().songId)
                assertEquals(1, albumSearchRequests.get())
                assertEquals(1, albumBrowseRequests.get())
            } finally {
                PlaylistImportManager.clearSessionMatchCache()
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun manualMatchOverrideSurvivesPlaylistDeletionAndReimportWithoutNetwork() =
        runBlocking {
            val path = Files.createTempFile("playlist-manual-override", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val requests = AtomicInteger(0)
            val client =
                HttpClient(
                    MockEngine {
                        requests.incrementAndGet()
                        error("Manual match override must not use the network")
                    },
                )
            val tube = InnerTube(client, retryDelay = {})
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                ImportManualMatchOverrides.clearAll()
                PlaylistImportManager.clearSessionMatchCache()
                val manager = PlaylistImportManager(database, YouTubeRepository(tube))
                val provider = ImportSourceType.SPOTIFY
                val tracks =
                    (1..3).map { index ->
                        PlaylistImportManager.CsvTrack(
                            title = "Track $index",
                            artist = "Artist",
                            videoId = null,
                            directReference = "file:///music/override-$index.mp3",
                            isResolvedLocalReference = true,
                        )
                    }
                val imported =
                    manager
                        .importTracksProgressively(
                            name = "Manual override playlist",
                            tracks = tracks,
                            destination = PlaylistImportManager.Destination.NewLocal,
                            provider = provider,
                        ).getOrThrow()
                val playlistId = imported.result.playlist.id
                val middleTrack = tracks[1]
                val trackKey = middleTrack.matchKey()
                val oldSongId = "file:///music/override-2.mp3"
                val dao = database.dao()
                assertEquals(
                    listOf("file:///music/override-1.mp3", oldSongId, "file:///music/override-3.mp3"),
                    dao.playlistSongMaps(playlistId, 0).map { it.songId },
                )
                val newSong =
                    SongItem(
                        id = "yt-manual-fix",
                        title = "Track 2",
                        thumbnail = null,
                        artists = listOf(ArtistTiny("ar-manual-fix", "Artist")),
                        album = null,
                        duration = 180L,
                    )
                assertTrue(
                    manager.overrideImportedTrackMatch(
                        playlistId = playlistId,
                        provider = provider,
                        trackKey = trackKey,
                        oldSongId = oldSongId,
                        newSong = newSong,
                    ),
                )
                val updatedMaps = dao.playlistSongMaps(playlistId, 0)
                assertEquals(3, updatedMaps.size)
                assertEquals(listOf(0, 1, 2), updatedMaps.map { it.position })
                assertEquals("yt-manual-fix", updatedMaps[1].songId)
                val storedSong = dao.getSongById("yt-manual-fix")
                assertNotNull(storedSong)
                assertEquals(listOf("ar-manual-fix"), storedSong?.artists?.map { it.id })
                assertEquals("Artist", dao.getArtistById("ar-manual-fix")?.name)
                val matchesAfterOverride =
                    database.importTrackMatchDao().importTrackMatches(playlistId, provider.name)
                assertEquals("yt-manual-fix", matchesAfterOverride.first { it.trackKey == trackKey }.songId)
                assertEquals("yt-manual-fix", ImportManualMatchOverrides.getSongId(provider.name, trackKey))

                dao.deletePlaylistById(playlistId)
                assertNull(dao.findPlaylistEntity(playlistId))
                assertTrue(
                    database
                        .importTrackMatchDao()
                        .importTrackMatchesByProvider(provider.name)
                        .none { it.playlistId == playlistId },
                )
                PlaylistImportManager.clearSessionMatchCache()
                val reimported =
                    manager
                        .importTracksProgressively(
                            name = "Manual override playlist",
                            tracks = tracks,
                            destination = PlaylistImportManager.Destination.NewLocal,
                            provider = provider,
                        ).getOrThrow()
                assertEquals(3, reimported.resolvedSongCount)
                assertEquals(0, requests.get())
                val reimportedMaps = dao.playlistSongMaps(reimported.result.playlist.id, 0)
                assertEquals(listOf(0, 1, 2), reimportedMaps.map { it.position })
                assertEquals(
                    listOf("file:///music/override-1.mp3", "yt-manual-fix", "file:///music/override-3.mp3"),
                    reimportedMaps.map { it.songId },
                )
                val reimportedMatches =
                    database.importTrackMatchDao().importTrackMatches(reimported.result.playlist.id, provider.name)
                assertEquals("yt-manual-fix", reimportedMatches.first { it.trackKey == trackKey }.songId)
            } finally {
                ImportManualMatchOverrides.clearAll()
                PlaylistImportManager.clearSessionMatchCache()
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun resetImportedTrackMatchRestoresAutomaticMatchAtSamePosition() =
        runBlocking {
            val path = Files.createTempFile("playlist-manual-reset", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
            val autoSongs =
                mapOf(
                    "Track One" to Triple("yt-reset-one", "Track One", "Artist"),
                    "Track Two" to Triple("yt-reset-two", "Track Two", "Artist"),
                    "Track Three" to Triple("yt-reset-three", "Track Three", "Artist"),
                )
            val client =
                HttpClient(
                    MockEngine { request ->
                        val pathName = request.url.encodedPath
                        if (!pathName.contains("/youtubei/")) {
                            return@MockEngine respond("{}", headers = jsonHeaders)
                        }
                        if (pathName.endsWith("/search")) {
                            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                            val query = body["query"]?.jsonPrimitive?.content.orEmpty()
                            val match = autoSongs.entries.firstOrNull { query.contains(it.key) }
                            val response =
                                if (match != null) {
                                    songSearchResponse(
                                        listOf(
                                            songSearchRow(
                                                videoId = match.value.first,
                                                title = match.value.second,
                                                artist = match.value.third,
                                                durationText = "3:00",
                                            ),
                                        ),
                                    )
                                } else {
                                    "{}"
                                }
                            respond(response, headers = jsonHeaders)
                        } else {
                            error("Unexpected request: $pathName")
                        }
                    },
                ) {
                    install(ContentNegotiation) {
                        json(Json { ignoreUnknownKeys = true })
                    }
                }
            val tube = InnerTube(client, retryDelay = {})
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                ImportManualMatchOverrides.clearAll()
                PlaylistImportManager.clearSessionMatchCache()
                val manager = PlaylistImportManager(database, YouTubeRepository(tube))
                val provider = ImportSourceType.SPOTIFY
                val tracks =
                    listOf("Track One", "Track Two", "Track Three").map { title ->
                        PlaylistImportManager.CsvTrack(
                            title = title,
                            artist = "Artist",
                            videoId = null,
                            durationSeconds = 180L,
                        )
                    }
                val imported =
                    manager
                        .importTracksProgressively(
                            name = "Reset playlist",
                            tracks = tracks,
                            destination = PlaylistImportManager.Destination.NewLocal,
                            provider = provider,
                        ).getOrThrow()
                val playlistId = imported.result.playlist.id
                val middleTrack = tracks[1]
                val trackKey = middleTrack.matchKey()
                val dao = database.dao()
                assertEquals(
                    listOf("yt-reset-one", "yt-reset-two", "yt-reset-three"),
                    dao.playlistSongMaps(playlistId, 0).map { it.songId },
                )
                val manualSong =
                    SongItem(
                        id = "yt-manual",
                        title = "Track Two (Manual)",
                        thumbnail = null,
                        artists = listOf(ArtistTiny("ar-manual", "Artist")),
                        album = null,
                        duration = 180L,
                    )
                manager.overrideImportedTrackMatch(
                    playlistId = playlistId,
                    provider = provider,
                    trackKey = trackKey,
                    oldSongId = "yt-reset-two",
                    newSong = manualSong,
                )
                assertEquals("yt-manual", dao.playlistSongMaps(playlistId, 0)[1].songId)
                val fallbackSong =
                    SongItem(
                        id = "yt-manual",
                        title = "Track Two",
                        thumbnail = null,
                        artists = listOf(ArtistTiny("ar-manual", "Artist")),
                        album = null,
                    )
                val restored =
                    manager.resetImportedTrackMatch(
                        playlistId = playlistId,
                        provider = provider,
                        track = PlaylistImportManager.extractTrackFromMatchKey(trackKey, fallbackSong),
                        trackKey = trackKey,
                        currentSongId = "yt-manual",
                    )
                assertEquals("yt-reset-two", restored?.id)
                val mapsAfterReset = dao.playlistSongMaps(playlistId, 0)
                assertEquals(listOf(0, 1, 2), mapsAfterReset.map { it.position })
                assertEquals("yt-reset-two", mapsAfterReset[1].songId)
                val matchesAfterReset =
                    database.importTrackMatchDao().importTrackMatches(playlistId, provider.name)
                assertEquals("yt-reset-two", matchesAfterReset.first { it.trackKey == trackKey }.songId)
                assertFalse(ImportManualMatchOverrides.hasOverride(provider.name, trackKey))
            } finally {
                ImportManualMatchOverrides.clearAll()
                PlaylistImportManager.clearSessionMatchCache()
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun parseYouTubeVideoIdAcceptsWatchShortLinkShortsEmbedAndBareId() {
        assertEquals("dQw4w9WgXcQ", PlaylistImportManager.parseYouTubeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals(
            "FdMG84qN_98",
            PlaylistImportManager.parseYouTubeVideoId("https://music.youtube.com/watch?v=FdMG84qN_98&list=PL123"),
        )
        assertEquals("UuADYIYRmA8", PlaylistImportManager.parseYouTubeVideoId("https://youtu.be/UuADYIYRmA8"))
        assertEquals("UuADYIYRmA8", PlaylistImportManager.parseYouTubeVideoId("https://www.youtube.com/shorts/UuADYIYRmA8"))
        assertEquals("dQw4w9WgXcQ", PlaylistImportManager.parseYouTubeVideoId("https://www.youtube.com/embed/dQw4w9WgXcQ"))
        assertEquals("xjsbAm1NfnA", PlaylistImportManager.parseYouTubeVideoId("xjsbAm1NfnA"))
        assertNull(PlaylistImportManager.parseYouTubeVideoId(""))
        assertNull(PlaylistImportManager.parseYouTubeVideoId("not a video"))
        assertNull(PlaylistImportManager.parseYouTubeVideoId("dQw4w9WgXc"))
        assertNull(PlaylistImportManager.parseYouTubeVideoId("dQw4w9WgXcQQ"))
        assertNull(PlaylistImportManager.parseYouTubeVideoId("https://www.youtube.com/watch?v=short"))
        assertNull(PlaylistImportManager.parseYouTubeVideoId("https://example.com/watch?v=dQw4w9WgXcQ"))
        assertNull(PlaylistImportManager.parseYouTubeVideoId("https://www.youtube.com/playlist?list=PL123"))
    }

    @Test
    fun http403And302BackOffAndKeepReducedRateAfterRecovery() =
        runBlocking {
            val clock = AtomicLong(1_000_000L)
            val delays = mutableListOf<Long>()
            val rotations = AtomicInteger(0)
            val controller =
                ImportRateLimitController(
                    nowMs = { clock.get() },
                    delayMs = { ms ->
                        delays += ms
                        clock.addAndGet(ms)
                    },
                    jitterMs = { _, _ -> 0L },
                    isNetworkConnected = { true },
                )

            val firstFailure =
                runCatching {
                    controller.execute<String>(
                        onRotateSession = { rotations.incrementAndGet() },
                        priority = ImportPriority.MANUAL,
                        maxAttempts = 1,
                    ) {
                        throw IllegalStateException("Search failed with HTTP 403")
                    }
                }.exceptionOrNull()
            assertNotNull(firstFailure)
            assertEquals(1, controller.throttleHitCount)
            assertEquals(ImportRateLimitController.CircuitState.OPEN, controller.currentState)
            assertEquals(0, rotations.get())
            val firstCooldown = controller.currentCooldownUntilMs
            assertTrue(firstCooldown > clock.get())

            val secondFailure =
                runCatching {
                    controller.execute<String>(
                        onRotateSession = { rotations.incrementAndGet() },
                        priority = ImportPriority.MANUAL,
                        maxAttempts = 1,
                    ) {
                        throw IllegalStateException("Search failed with HTTP 302 (sorry redirect)")
                    }
                }.exceptionOrNull()
            assertNotNull(secondFailure)
            assertEquals(2, controller.throttleHitCount)
            assertTrue(controller.currentCooldownUntilMs > firstCooldown)
            assertEquals(0, rotations.get())

            val recovered =
                controller.execute(
                    onRotateSession = { rotations.incrementAndGet() },
                    priority = ImportPriority.MANUAL,
                ) { "recovered" }
            assertEquals("recovered", recovered)
            assertEquals(listOf(15_000L, 30_000L), delays)
            assertEquals(0, rotations.get())
            assertEquals(ImportRateLimitController.MIN_CONCURRENCY, controller.currentConcurrency)
            assertTrue(controller.currentRatePerSecond <= 1.0)
            assertEquals(ImportRateLimitController.CircuitState.CLOSED, controller.currentState)
        }

    @Test
    fun manualPriorityPreemptsBackgroundRequests() =
        runBlocking {
            val clock = AtomicLong(5_000_000L)
            val controller =
                ImportRateLimitController(
                    nowMs = { clock.get() },
                    delayMs = { ms -> clock.addAndGet(ms) },
                    jitterMs = { _, _ -> 0L },
                    isNetworkConnected = { true },
                )

            val scopeEntered = CompletableDeferred<Unit>()
            val releaseScope = CompletableDeferred<Unit>()
            val manualScopeJob =
                launch {
                    controller.withManualPriority {
                        scopeEntered.complete(Unit)
                        releaseScope.await()
                    }
                }
            scopeEntered.await()
            val backgroundStarted = CompletableDeferred<Unit>()
            val backgroundJob =
                async {
                    controller.execute(priority = ImportPriority.BACKGROUND) {
                        backgroundStarted.complete(Unit)
                        "background-ok"
                    }
                }
            assertNull(withTimeoutOrNull(100) { backgroundStarted.await() })
            releaseScope.complete(Unit)
            manualScopeJob.join()
            assertEquals("background-ok", withTimeout(2_000) { backgroundJob.await() })

            val manualRequestEntered = CompletableDeferred<Unit>()
            val releaseManualRequest = CompletableDeferred<Unit>()
            val manualRequestJob =
                launch {
                    controller.execute(priority = ImportPriority.MANUAL) {
                        manualRequestEntered.complete(Unit)
                        releaseManualRequest.await()
                        "manual-ok"
                    }
                }
            manualRequestEntered.await()
            val secondBackgroundStarted = CompletableDeferred<Unit>()
            val secondBackgroundJob =
                async {
                    controller.execute(priority = ImportPriority.BACKGROUND) {
                        secondBackgroundStarted.complete(Unit)
                        "background-2-ok"
                    }
                }
            assertNull(withTimeoutOrNull(100) { secondBackgroundStarted.await() })
            releaseManualRequest.complete(Unit)
            manualRequestJob.join()
            assertEquals("background-2-ok", withTimeout(2_000) { secondBackgroundJob.await() })
        }

    @Test
    fun searchFailureStaysPendingAndNeverMarkedNotFoundOrCached() =
        runBlocking {
            val path = Files.createTempFile("playlist-search-fail", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
            val mode = AtomicInteger(0)
            val searchRequests = AtomicInteger(0)
            val client =
                HttpClient(
                    MockEngine { request ->
                        val pathName = request.url.encodedPath
                        if (!pathName.contains("/youtubei/") || !pathName.endsWith("/search")) {
                            return@MockEngine respond("{}", headers = jsonHeaders)
                        }
                        searchRequests.incrementAndGet()
                        when (mode.get()) {
                            0 -> {
                                respond("", HttpStatusCode.Forbidden, jsonHeaders)
                            }

                            1 -> {
                                respond(
                                    "",
                                    HttpStatusCode.Found,
                                    headersOf(
                                        HttpHeaders.Location,
                                        "https://www.youtube.com/sorry/index?continue=1",
                                    ),
                                )
                            }

                            else -> {
                                respond("{}", headers = jsonHeaders)
                            }
                        }
                    },
                ) {
                    followRedirects = false
                    install(ContentNegotiation) {
                        json(Json { ignoreUnknownKeys = true })
                    }
                }
            val tube = InnerTube(client, retryDelay = {})
            val controller = instantResolvingRateLimitController()
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                PendingImportStore.clearAll()
                PlaylistImportManager.clearSessionMatchCache()
                val manager =
                    PlaylistImportManager(
                        database = database,
                        repository = YouTubeRepository(tube),
                        rateLimitController = controller,
                    )
                val provider = ImportSourceType.SPOTIFY

                suspend fun assertPendingFailure(
                    searchMode: Int,
                    title: String,
                ) {
                    mode.set(searchMode)
                    controller.reset()
                    PlaylistImportManager.clearSessionMatchCache()
                    val requestsBefore = searchRequests.get()
                    val track = PlaylistImportManager.CsvTrack(title = title, artist = "Artist", videoId = null)
                    val result =
                        manager
                            .importTracksProgressively(
                                name = "Paused $title",
                                tracks = listOf(track),
                                destination = PlaylistImportManager.Destination.NewLocal,
                                provider = provider,
                            ).getOrThrow()
                    assertEquals(0, result.resolvedSongCount)
                    assertEquals(listOf(title), result.pendingTracks.map { it.title })
                    assertTrue(result.unresolvedTracks.isEmpty())
                    assertTrue(result.reviewTracks.none { it.track.title == title })
                    assertTrue(result.pausedForRateLimit)
                    assertEquals(PendingImportPauseReason.RATE_LIMITED, result.pauseReason)
                    assertEquals(
                        6,
                        searchRequests.get() - requestsBefore,
                    )
                    assertTrue(
                        database
                            .importTrackMatchDao()
                            .importTrackMatchesByProvider(provider.name)
                            .none { it.trackKey == track.matchKey() },
                    )
                    val repeatBefore = searchRequests.get()
                    val repeated =
                        manager
                            .importTracksProgressively(
                                name = "Retry $title",
                                tracks = listOf(track),
                                destination = PlaylistImportManager.Destination.NewLocal,
                                provider = provider,
                            ).getOrThrow()
                    assertEquals(listOf(title), repeated.pendingTracks.map { it.title })
                    assertTrue(searchRequests.get() > repeatBefore)
                }

                assertPendingFailure(0, "Blocked 403 Track")
                assertPendingFailure(1, "Blocked 302 Track")

                mode.set(2)
                controller.reset()
                PlaylistImportManager.clearSessionMatchCache()
                val emptyBefore = searchRequests.get()
                val emptyTrack =
                    PlaylistImportManager.CsvTrack(
                        title = "Genuinely Missing Track",
                        artist = "Artist",
                        videoId = null,
                    )
                val emptyBatch =
                    manager.resolveImportTracksDetailed(
                        tracks = listOf(emptyTrack),
                        destination = PlaylistImportManager.Destination.NewLocal,
                        provider = provider,
                    )
                assertTrue(emptyBatch.matches.isEmpty())
                assertTrue(emptyBatch.pendingTracks.isEmpty())
                assertEquals(listOf("Genuinely Missing Track"), emptyBatch.unresolvedTracks.map { it.title })
                assertFalse(emptyBatch.pausedForRateLimit)
                assertNull(emptyBatch.pauseReason)
                val emptyImportResult =
                    manager.importTracksProgressively(
                        name = "Not found track",
                        tracks = listOf(emptyTrack),
                        destination = PlaylistImportManager.Destination.NewLocal,
                        provider = provider,
                    )
                val emptyError = emptyImportResult.exceptionOrNull() as? ImportException
                assertNotNull(emptyError)
                assertEquals(ImportErrorKey.NoLibraryMatches, emptyError!!.errorKey)
                assertTrue(searchRequests.get() > emptyBefore)
                assertTrue(
                    database
                        .importTrackMatchDao()
                        .importTrackMatchesByProvider(provider.name)
                        .none { it.trackKey == emptyTrack.matchKey() },
                )
            } finally {
                controller.reset()
                PendingImportStore.clearAll()
                PlaylistImportManager.clearSessionMatchCache()
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun sustained403PausesPreservesCommittedTracksAndResumesCleanly() =
        runBlocking {
            val path = Files.createTempFile("playlist-sustained-403", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
            val blocked = AtomicBoolean(true)
            val songTitles = listOf("Good One", "Good Two", "Blocked Three", "Blocked Four")
            val videoIds =
                mapOf(
                    "Good One" to "yt-good-1",
                    "Good Two" to "yt-good-2",
                    "Blocked Three" to "yt-blocked-3",
                    "Blocked Four" to "yt-blocked-4",
                )
            val client =
                HttpClient(
                    MockEngine { request ->
                        val pathName = request.url.encodedPath
                        if (!pathName.contains("/youtubei/") || !pathName.endsWith("/search")) {
                            return@MockEngine respond("{}", headers = jsonHeaders)
                        }
                        val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                        val query = body["query"]?.jsonPrimitive?.content.orEmpty()
                        if (blocked.get() && query.contains("Blocked")) {
                            return@MockEngine respond("", HttpStatusCode.Forbidden, jsonHeaders)
                        }
                        val matchedTitle = songTitles.firstOrNull { query.contains(it) }
                        val response =
                            if (matchedTitle != null) {
                                songSearchResponse(
                                    listOf(
                                        songSearchRow(
                                            videoId = videoIds.getValue(matchedTitle),
                                            title = matchedTitle,
                                            artist = "Artist",
                                            durationText = "3:00",
                                        ),
                                    ),
                                )
                            } else {
                                "{}"
                            }
                        respond(response, headers = jsonHeaders)
                    },
                ) {
                    followRedirects = false
                    install(ContentNegotiation) {
                        json(Json { ignoreUnknownKeys = true })
                    }
                }
            val tube = InnerTube(client, retryDelay = {})
            val controller = instantResolvingRateLimitController()
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                PendingImportStore.clearAll()
                PlaylistImportManager.clearSessionMatchCache()
                val manager =
                    PlaylistImportManager(
                        database = database,
                        repository = YouTubeRepository(tube),
                        rateLimitController = controller,
                    )
                val provider = ImportSourceType.SPOTIFY
                val tracks =
                    songTitles.mapIndexed { index, title ->
                        PlaylistImportManager.CsvTrack(
                            title = title,
                            artist = "Artist",
                            videoId = null,
                            durationSeconds = 180L + index,
                        )
                    }
                val states = mutableListOf<ImportProgressState>()
                val pausedCompleted =
                    UnifiedPlaylistImporter
                        .executeImport(
                            manager = manager,
                            title = "Sustained Pause",
                            tracks = tracks,
                            destination = PlaylistImportManager.Destination.NewLocal,
                            provider = provider,
                            source = "Spotify",
                            onStateUpdate = { states += it },
                        ).getOrThrow()
                val pausedState = states.filterIsInstance<ImportProgressState.Paused>().single()
                assertEquals(PendingImportPauseReason.RATE_LIMITED, pausedState.reason)
                assertEquals(2, pausedState.importedTracks)
                assertEquals(2, pausedState.pendingTracksCount)
                assertTrue(states.none { it is ImportProgressState.Completed })
                assertEquals(setOf("Blocked Three", "Blocked Four"), pausedCompleted.pendingTracks.map { it.title }.toSet())
                assertEquals(PendingImportPauseReason.RATE_LIMITED, pausedCompleted.pausedReason)
                val pendingImportId = pausedCompleted.pendingImportId!!
                assertNotNull(pendingImportId)
                val playlistId = pausedCompleted.playlistId!!
                assertNotNull(playlistId)
                assertEquals(
                    listOf("yt-good-1", "yt-good-2"),
                    database.dao().playlistSongMaps(playlistId, 0).map { it.songId },
                )

                val snapshot = PendingImportStore.get(pendingImportId)!!
                assertNotNull(snapshot)
                assertEquals(playlistId, snapshot.playlistId)
                assertEquals(4, snapshot.totalSourceTracks)
                assertEquals(2, snapshot.importedSoFar)
                assertEquals(2, snapshot.resolvedSoFar)
                assertEquals(setOf("Blocked Three", "Blocked Four"), snapshot.remainingTracks.map { it.title }.toSet())
                assertEquals(PendingImportDestinationKind.LOCAL, snapshot.destinationKind)
                assertEquals(PendingImportPauseReason.RATE_LIMITED, snapshot.pauseReason)

                blocked.set(false)
                PlaylistImportManager.clearSessionMatchCache()
                val existingPlaylist = database.dao().findPlaylistEntity(playlistId)!!
                assertNotNull(existingPlaylist)
                val resumeStates = mutableListOf<ImportProgressState>()
                val resumed =
                    UnifiedPlaylistImporter
                        .executeImport(
                            manager = manager,
                            title = snapshot.playlistTitle,
                            tracks = snapshot.remainingTracks.map { it.toCsvTrack() },
                            destination = PlaylistImportManager.Destination.EXISTING(existingPlaylist),
                            provider = provider,
                            source = snapshot.source,
                            existingPendingImportId = snapshot.id,
                            priorTotalSourceTracks = snapshot.totalSourceTracks,
                            priorImportedTracks = snapshot.importedSoFar,
                            priorResolvedTracks = snapshot.resolvedSoFar,
                            onStateUpdate = { resumeStates += it },
                        ).getOrThrow()
                assertEquals(4, resumed.totalSourceTracks)
                assertEquals(4, resumed.resolvedTracks)
                assertEquals(4, resumed.importedTracks)
                assertTrue(resumed.pendingTracks.isEmpty())
                assertTrue(resumeStates.none { it is ImportProgressState.Paused })
                assertTrue(PendingImportStore.list().none { it.id == snapshot.id })
                val finalIds = database.dao().playlistSongMaps(playlistId, 0).map { it.songId }
                assertEquals(4, finalIds.size)
                assertEquals(finalIds.distinct().size, finalIds.size)
                assertEquals(setOf("yt-good-1", "yt-good-2", "yt-blocked-3", "yt-blocked-4"), finalIds.toSet())
            } finally {
                controller.reset()
                PendingImportStore.clearAll()
                PlaylistImportManager.clearSessionMatchCache()
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun pendingImportStoreKeepsDistinctSnapshotsForSamePlaylist() =
        runBlocking {
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                PendingImportStore.clearAll()
                val first =
                    PendingImportSnapshot(
                        id = PendingImportStore.nextSnapshotId(),
                        playlistId = PlaylistEntity.LIKED_PLAYLIST_ID,
                        playlistTitle = "Favorites A",
                        source = "Spotify",
                        destinationKind = PendingImportDestinationKind.FAVORITES,
                        totalSourceTracks = 2,
                        importedSoFar = 1,
                        resolvedSoFar = 1,
                        remainingTracks =
                            listOf(
                                PendingImportTrack(
                                    title = "Pending A",
                                    artist = "Artist",
                                    videoId = null,
                                ),
                            ),
                        pausedAtEpochMs = 1_000L,
                        resumeAfterEpochMs = 61_000L,
                        pauseReason = PendingImportPauseReason.RATE_LIMITED,
                    )
                val second =
                    first.copy(
                        id = PendingImportStore.nextSnapshotId(),
                        playlistTitle = "Favorites B",
                        remainingTracks =
                            listOf(
                                PendingImportTrack(
                                    title = "Pending B",
                                    artist = "Artist",
                                    videoId = null,
                                ),
                            ),
                    )
                assertTrue(first.id != second.id)
                PendingImportStore.save(first)
                PendingImportStore.save(second)
                val stored = PendingImportStore.list()
                assertEquals(setOf(first.id, second.id), stored.map { it.id }.toSet())
                assertEquals(setOf("Favorites A", "Favorites B"), stored.map { it.playlistTitle }.toSet())
            } finally {
                PendingImportStore.clearAll()
                Settings.replaceSharedForTest(null)
            }
        }

    @Test
    fun pauseReasonDistinguishesNetworkYoutubeUnavailableAndRateLimited() =
        runBlocking {
            val path = Files.createTempFile("playlist-pause-reasons", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
            var failureMode = "timeout"
            val requests = AtomicInteger(0)
            val videoRequests = AtomicInteger(0)
            val client =
                HttpClient(
                    MockEngine { request ->
                        val pathName = request.url.encodedPath
                        if (!pathName.contains("/youtubei/") || !pathName.endsWith("/search")) {
                            return@MockEngine respond("{}", headers = jsonHeaders)
                        }
                        requests.incrementAndGet()
                        val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                        if (body["params"]?.jsonPrimitive?.content == SearchFilter.VIDEO.value) {
                            videoRequests.incrementAndGet()
                        }
                        when (failureMode) {
                            "timeout" -> {
                                throw IllegalStateException("Request timed out")
                            }

                            "503" -> {
                                respond("", HttpStatusCode.ServiceUnavailable, jsonHeaders)
                            }

                            "403" -> {
                                respond("", HttpStatusCode.Forbidden, jsonHeaders)
                            }

                            "429" -> {
                                respond("", HttpStatusCode.TooManyRequests, jsonHeaders)
                            }

                            else -> {
                                respond("{}", headers = jsonHeaders)
                            }
                        }
                    },
                ) {
                    followRedirects = false
                    install(ContentNegotiation) {
                        json(Json { ignoreUnknownKeys = true })
                    }
                }
            val tube = InnerTube(client, retryDelay = {})
            Settings.replaceSharedForTest(Settings(MapSettings()))
            val clock = AtomicLong(10_000_000L)
            val connected = AtomicBoolean(true)
            val controller =
                ImportRateLimitController(
                    nowMs = { clock.get() },
                    delayMs = { ms -> clock.addAndGet(ms) },
                    jitterMs = { _, _ -> 0L },
                    isNetworkConnected = { connected.get() },
                )
            try {
                PlaylistImportManager.clearSessionMatchCache()
                val manager = PlaylistImportManager(database, YouTubeRepository(tube), controller)

                suspend fun pausedReasonFor(
                    mode: String,
                    offlineAtEnd: Boolean = false,
                ): PendingImportPauseReason? {
                    failureMode = mode
                    requests.set(0)
                    videoRequests.set(0)
                    connected.set(true)
                    controller.reset()
                    PlaylistImportManager.clearSessionMatchCache()
                    val result =
                        manager
                            .importTracksProgressively(
                                name = "Pause Reason $mode $offlineAtEnd",
                                tracks =
                                    listOf(
                                        PlaylistImportManager.CsvTrack(
                                            title = "Reason Track",
                                            artist = "Artist",
                                            videoId = null,
                                        ),
                                    ),
                                destination = PlaylistImportManager.Destination.NewLocal,
                                provider = ImportSourceType.SPOTIFY,
                                onCoolingDown = { _, _, _ ->
                                    if (offlineAtEnd && videoRequests.get() >= 6) {
                                        connected.set(false)
                                    }
                                },
                            ).getOrThrow()
                    assertEquals(1, result.pendingTracks.size)
                    return result.pauseReason
                }
                assertEquals(PendingImportPauseReason.NETWORK, pausedReasonFor("timeout", offlineAtEnd = true))
                assertEquals(PendingImportPauseReason.YOUTUBE_UNAVAILABLE, pausedReasonFor("timeout"))
                assertEquals(PendingImportPauseReason.YOUTUBE_UNAVAILABLE, pausedReasonFor("503"))
                assertEquals(PendingImportPauseReason.RATE_LIMITED, pausedReasonFor("403"))
                assertEquals(PendingImportPauseReason.RATE_LIMITED, pausedReasonFor("429"))
            } finally {
                controller.reset()
                PendingImportStore.clearAll()
                PlaylistImportManager.clearSessionMatchCache()
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun pausedImportPreservesOriginalOrderAndCachesParallelMatches() =
        runBlocking {
            val path = Files.createTempFile("playlist-order", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
            val titles = listOf("Track A", "Track B", "Track C", "Track D", "Track E", "Track F")
            val videoIds =
                mapOf(
                    "Track A" to "yt-a",
                    "Track B" to "yt-b",
                    "Track C" to "yt-c",
                    "Track D" to "yt-d",
                    "Track E" to "yt-e",
                    "Track F" to "yt-f",
                )
            val bBlocked = AtomicBoolean(true)
            val requestsByTitle = ConcurrentHashMap<String, AtomicInteger>()
            val aResolved = CompletableDeferred<Unit>()
            val cResolved = CompletableDeferred<Unit>()
            val client =
                HttpClient(
                    MockEngine { request ->
                        val pathName = request.url.encodedPath
                        if (!pathName.contains("/youtubei/") || !pathName.endsWith("/search")) {
                            return@MockEngine respond("{}", headers = jsonHeaders)
                        }
                        val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                        val query = body["query"]?.jsonPrimitive?.content.orEmpty()
                        val matchedTitle =
                            titles.firstOrNull { query.contains(it) }
                                ?: return@MockEngine respond("{}", headers = jsonHeaders)
                        requestsByTitle.computeIfAbsent(matchedTitle) { AtomicInteger(0) }.incrementAndGet()
                        if (matchedTitle == "Track B" && bBlocked.get()) {
                            aResolved.await()
                            cResolved.await()
                            return@MockEngine respond("", HttpStatusCode.Forbidden, jsonHeaders)
                        }
                        val response =
                            songSearchResponse(
                                listOf(
                                    songSearchRow(
                                        videoId = videoIds.getValue(matchedTitle),
                                        title = matchedTitle,
                                        artist = "Artist",
                                        durationText = "3:00",
                                    ),
                                ),
                            )
                        respond(response, headers = jsonHeaders)
                    },
                ) {
                    followRedirects = false
                    install(ContentNegotiation) {
                        json(Json { ignoreUnknownKeys = true })
                    }
                }
            val tube = InnerTube(client, retryDelay = {})
            val controller = instantResolvingRateLimitController()
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                PendingImportStore.clearAll()
                PlaylistImportManager.clearSessionMatchCache()
                val manager =
                    PlaylistImportManager(
                        database = database,
                        repository = YouTubeRepository(tube),
                        rateLimitController = controller,
                    )
                val provider = ImportSourceType.SPOTIFY
                val tracks =
                    titles.map { title ->
                        PlaylistImportManager.CsvTrack(
                            title = title,
                            artist = "Artist",
                            videoId = null,
                            durationSeconds = 180L,
                        )
                    }
                val paused =
                    manager
                        .importTracksProgressively(
                            name = "Ordered Pause",
                            tracks = tracks,
                            destination = PlaylistImportManager.Destination.NewLocal,
                            provider = provider,
                            onResolving = { _, _, track ->
                                when (track?.title) {
                                    "Track A" -> aResolved.complete(Unit)
                                    "Track C" -> cResolved.complete(Unit)
                                    else -> Unit
                                }
                            },
                        ).getOrThrow()
                assertEquals(1, paused.resolvedSongCount)
                assertEquals(
                    listOf("Track B", "Track C", "Track D", "Track E", "Track F"),
                    paused.pendingTracks.map { it.title },
                )
                assertTrue(paused.unresolvedTracks.isEmpty())
                assertEquals(
                    listOf("yt-a"),
                    database.dao().playlistSongMaps(paused.result.playlist.id, 0).map { it.songId },
                )
                val cRequestsBeforeResume = requestsByTitle.getValue("Track C").get()
                bBlocked.set(false)
                val existing = database.dao().findPlaylistEntity(paused.result.playlist.id)
                assertNotNull(existing)
                val existingPlaylist = existing!!
                val resumed =
                    manager
                        .importTracksProgressively(
                            name = existingPlaylist.name,
                            tracks = paused.pendingTracks,
                            destination = PlaylistImportManager.Destination.EXISTING(existingPlaylist),
                            provider = provider,
                        ).getOrThrow()
                assertEquals(5, resumed.resolvedSongCount)
                assertTrue(resumed.pendingTracks.isEmpty())
                assertNull(resumed.pauseReason)
                assertEquals(cRequestsBeforeResume, requestsByTitle.getValue("Track C").get())
                assertEquals(
                    listOf("yt-a", "yt-b", "yt-c", "yt-d", "yt-e", "yt-f"),
                    database.dao().playlistSongMaps(existingPlaylist.id, 0).map { it.songId },
                )
            } finally {
                controller.reset()
                PendingImportStore.clearAll()
                PlaylistImportManager.clearSessionMatchCache()
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun transient403RetriesContinueWithinAttemptBudget() =
        runBlocking {
            val path = Files.createTempFile("playlist-retry-budget", ".db")
            Files.deleteIfExists(path)
            val database = getDatabaseBuilder(path.toFile()).build()
            val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
            val searchRequests = AtomicInteger(0)
            val client =
                HttpClient(
                    MockEngine { request ->
                        val pathName = request.url.encodedPath
                        if (!pathName.contains("/youtubei/") || !pathName.endsWith("/search")) {
                            return@MockEngine respond("{}", headers = jsonHeaders)
                        }
                        val attempt = searchRequests.incrementAndGet()
                        if (attempt <= 3) {
                            return@MockEngine respond("", HttpStatusCode.Forbidden, jsonHeaders)
                        }
                        val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                        val query = body["query"]?.jsonPrimitive?.content.orEmpty()
                        val response =
                            if (query.contains("Patient Track")) {
                                songSearchResponse(
                                    listOf(
                                        songSearchRow(
                                            videoId = "yt-patient",
                                            title = "Patient Track",
                                            artist = "Artist",
                                            durationText = "3:00",
                                        ),
                                    ),
                                )
                            } else {
                                "{}"
                            }
                        respond(response, headers = jsonHeaders)
                    },
                ) {
                    followRedirects = false
                    install(ContentNegotiation) {
                        json(Json { ignoreUnknownKeys = true })
                    }
                }
            val tube = InnerTube(client, retryDelay = {})
            val controller = instantResolvingRateLimitController()
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                PendingImportStore.clearAll()
                PlaylistImportManager.clearSessionMatchCache()
                val manager =
                    PlaylistImportManager(
                        database = database,
                        repository = YouTubeRepository(tube),
                        rateLimitController = controller,
                    )
                val result =
                    manager
                        .importTracksProgressively(
                            name = "Patient List",
                            tracks =
                                listOf(
                                    PlaylistImportManager.CsvTrack(
                                        title = "Patient Track",
                                        artist = "Artist",
                                        videoId = null,
                                        durationSeconds = 180L,
                                    ),
                                ),
                            destination = PlaylistImportManager.Destination.NewLocal,
                            provider = ImportSourceType.SPOTIFY,
                        ).getOrThrow()
                assertEquals(1, result.resolvedSongCount)
                assertEquals(1, result.result.importedSongCount)
                assertTrue(result.pendingTracks.isEmpty())
                assertFalse(result.pausedForRateLimit)
                assertNull(result.pauseReason)
                assertEquals(4, searchRequests.get())
                assertEquals(
                    listOf("yt-patient"),
                    database.dao().playlistSongMaps(result.result.playlist.id, 0).map { it.songId },
                )
            } finally {
                controller.reset()
                PendingImportStore.clearAll()
                PlaylistImportManager.clearSessionMatchCache()
                Settings.replaceSharedForTest(null)
                tube.close()
                client.close()
                database.close()
                Files.deleteIfExists(path)
            }
        }

    @Test
    fun alternateTakeIsNeverSureWhileStandardRecordingsStaySure() {
        val source =
            SongMatchEngine.Source(
                title = "Wish You Were Here",
                artists = listOf("Pink Floyd"),
                album = "Wish You Were Here",
                durationSeconds = 334L,
                trackNumber = null,
                explicit = null,
            )

        fun pinkFloydSong(
            id: String,
            title: String,
            duration: Long = 334L,
        ) = SongItem(
            id = id,
            title = title,
            thumbnail = null,
            artists = listOf(ArtistTiny("ar-pink-floyd", "Pink Floyd")),
            album = AlbumTiny("al-wish-you-were-here", "Wish You Were Here"),
            duration = duration,
        )
        val takeOne = pinkFloydSong("yt-take-1", "Wish You Were Here (Take 1)", duration = -1L)
        val takeOneMatch = SongMatchEngine.evaluate(source, listOf(SongMatchEngine.Candidate(takeOne)))
        assertNotNull(takeOneMatch)
        assertTrue(takeOneMatch?.confidence != SongMatchEngine.Confidence.SURE)
        assertEquals(SongMatchEngine.Confidence.OTHER_VERSION, takeOneMatch?.confidence)
        val takeTwoAgainstTakeOne =
            SongMatchEngine.evaluate(
                source.copy(title = "Wish You Were Here (Take 2)"),
                listOf(SongMatchEngine.Candidate(pinkFloydSong("yt-take-1-std", "Wish You Were Here (Take 1)"))),
            )
        assertNotNull(takeTwoAgainstTakeOne)
        assertTrue(takeTwoAgainstTakeOne?.confidence != SongMatchEngine.Confidence.SURE)
        val preferred =
            SongMatchEngine.evaluate(
                source,
                listOf(
                    SongMatchEngine.Candidate(takeOne),
                    SongMatchEngine.Candidate(pinkFloydSong("yt-original", "Wish You Were Here")),
                ),
            )
        assertEquals("yt-original", preferred?.candidate?.song?.id)
        assertEquals(SongMatchEngine.Confidence.SURE, preferred?.confidence)
        val remaster =
            SongMatchEngine.evaluate(
                source,
                listOf(
                    SongMatchEngine.Candidate(
                        pinkFloydSong("yt-remaster", "Wish You Were Here (2011 Remaster)"),
                    ),
                ),
            )
        assertEquals(SongMatchEngine.Confidence.SURE, remaster?.confidence)
        val explicitTakeOne =
            SongMatchEngine.evaluate(
                source.copy(title = "Wish You Were Here (Take 1)"),
                listOf(SongMatchEngine.Candidate(takeOne)),
            )
        assertEquals(SongMatchEngine.Confidence.SURE, explicitTakeOne?.confidence)

        val takeOnMeSource =
            SongMatchEngine.Source(
                title = "Take On Me",
                artists = listOf("a-ha"),
                album = "",
                durationSeconds = 225L,
                trackNumber = null,
                explicit = null,
            )
        val takeOnMe =
            SongMatchEngine.evaluate(
                takeOnMeSource,
                listOf(
                    SongMatchEngine.Candidate(
                        SongItem(
                            id = "yt-take-on-me",
                            title = "Take On Me",
                            thumbnail = null,
                            artists = listOf(ArtistTiny("ar-aha", "a-ha")),
                            album = null,
                            duration = 225L,
                        ),
                    ),
                ),
            )
        assertEquals(SongMatchEngine.Confidence.SURE, takeOnMe?.confidence)

        val takeFiveSource =
            SongMatchEngine.Source(
                title = "Take Five",
                artists = listOf("Dave Brubeck"),
                album = "",
                durationSeconds = 324L,
                trackNumber = null,
                explicit = null,
            )
        val takeFive =
            SongMatchEngine.evaluate(
                takeFiveSource,
                listOf(
                    SongMatchEngine.Candidate(
                        SongItem(
                            id = "yt-take-five",
                            title = "Take Five",
                            thumbnail = null,
                            artists = listOf(ArtistTiny("ar-brubeck", "Dave Brubeck")),
                            album = null,
                            duration = 324L,
                        ),
                    ),
                ),
            )
        assertEquals(SongMatchEngine.Confidence.SURE, takeFive?.confidence)
    }

    private fun instantResolvingRateLimitController(): ImportRateLimitController {
        val clock = AtomicLong(10_000_000L)
        return ImportRateLimitController(
            nowMs = { clock.get() },
            delayMs = { ms -> clock.addAndGet(ms) },
            jitterMs = { _, _ -> 0L },
            isNetworkConnected = { true },
        )
    }

    private fun songSearchResponse(rows: List<String>): String =
        """{"contents":{"sectionListRenderer":{"contents":[{"musicShelfRenderer":{"contents":[${rows.joinToString(",")}]}}]}}}"""

    private fun songSearchRow(
        videoId: String,
        title: String,
        artist: String,
        durationText: String,
        album: String? = null,
    ): String {
        val albumRun =
            if (album != null) {
                """,
                { "text": " • " },
                {
                  "text": "$album",
                  "navigationEndpoint": { "browseEndpoint": { "browseId": "MPREb_testalbum" } }
                }"""
            } else {
                ""
            }
        return """
            {
              "musicResponsiveListItemRenderer": {
                "playlistItemData": { "videoId": "$videoId" },
                "flexColumns": [
                  {
                    "musicResponsiveListItemFlexColumnRenderer": {
                      "text": { "runs": [ { "text": "$title" } ] }
                    }
                  },
                  {
                    "musicResponsiveListItemFlexColumnRenderer": {
                      "text": {
                        "runs": [
                          {
                            "text": "$artist",
                            "navigationEndpoint": { "browseEndpoint": { "browseId": "UCtestartist" } }
                          },
                          { "text": " • " },
                          { "text": "Song" }$albumRun,
                          { "text": " • " },
                          { "text": "$durationText" }
                        ]
                      }
                    }
                  }
                ],
                "fixedColumns": [
                  {
                    "musicResponsiveListItemFixedColumnRenderer": {
                      "text": { "runs": [ { "text": "$durationText" } ] }
                    }
                  }
                ]
              }
            }
            """.trimIndent()
    }

    private fun albumSearchResponse(albumBrowseId: String): String =
        """
        {
          "contents": {
            "sectionListRenderer": {
              "contents": [
                {
                  "musicShelfRenderer": {
                    "contents": [
                      {
                        "musicResponsiveListItemRenderer": {
                          "navigationEndpoint": {
                            "browseEndpoint": {
                              "browseId": "$albumBrowseId",
                              "browseEndpointContextSupportedConfigs": {
                                "browseEndpointContextMusicConfig": {
                                  "pageType": "MUSIC_PAGE_TYPE_ALBUM"
                                }
                              }
                            }
                          },
                          "flexColumns": [
                            {
                              "musicResponsiveListItemFlexColumnRenderer": {
                                "text": { "runs": [ { "text": "Shared Album" } ] }
                              }
                            },
                            {
                              "musicResponsiveListItemFlexColumnRenderer": {
                                "text": {
                                  "runs": [
                                    { "text": "Album" },
                                    { "text": " • " },
                                    {
                                      "text": "Test Artist",
                                      "navigationEndpoint": { "browseEndpoint": { "browseId": "UCtestartist" } }
                                    },
                                    { "text": " • " },
                                    { "text": "2020" }
                                  ]
                                }
                              }
                            }
                          ]
                        }
                      }
                    ]
                  }
                }
              ]
            }
          }
        }
        """.trimIndent()

    private fun albumBrowseResponse(
        albumBrowseId: String,
        rows: List<String>,
    ): String =
        """
        {
          "contents": {
            "twoColumnBrowseResultsRenderer": {
              "tabs": [
                {
                  "tabRenderer": {
                    "content": {
                      "sectionListRenderer": {
                        "contents": [
                          {
                            "musicResponsiveHeaderRenderer": {
                              "title": { "runs": [ { "text": "Shared Album" } ] },
                              "straplineTextOne": {
                                "runs": [
                                  {
                                    "text": "Test Artist",
                                    "navigationEndpoint": { "browseEndpoint": { "browseId": "UCtestartist" } }
                                  }
                                ]
                              },
                              "subtitle": { "runs": [ { "text": "Album" }, { "text": " • " }, { "text": "2020" } ] }
                            }
                          }
                        ]
                      }
                    }
                  }
                }
              ],
              "secondaryContents": {
                "sectionListRenderer": {
                  "contents": [
                    {
                      "musicShelfRenderer": {
                        "contents": [${rows.joinToString(",")}]
                      }
                    }
                  ]
                }
              }
            }
          }
        }
        """.trimIndent()
}
