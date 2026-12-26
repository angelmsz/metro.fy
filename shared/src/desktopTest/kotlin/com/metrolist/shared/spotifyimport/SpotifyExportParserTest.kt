package com.metrolist.shared.spotifyimport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyExportParserTest {
    @Test
    fun parsesYourLibraryTracksAlbumsArtistsAndStreamingHistory() {
        val yourLibrary =
            """
            {
              "tracks": [
                {"artist":"Queen","album":"A Night at the Opera","track":"Bohemian Rhapsody","uri":"spotify:track:abc123"}
              ],
              "albums": [
                {"artist":"Daft Punk","album":"Discovery","uri":"spotify:album:def456"}
              ],
              "artists": [
                {"name":"Radiohead","uri":"spotify:artist:ghi789"}
              ]
            }
            """.trimIndent()

        assertTrue(SpotifyExportParser.isSpotifyExport("YourLibrary.json", yourLibrary))
        val data = SpotifyExportParser.parse("YourLibrary.json", yourLibrary)
        assertEquals(1, data.likedTracks.size)
        assertEquals("Bohemian Rhapsody", data.likedTracks.single().title)
        assertEquals("Queen", data.likedTracks.single().artist)
        assertEquals("A Night at the Opera", data.likedTracks.single().album)
        assertEquals("spotify:track:abc123", data.likedTracks.single().uri)
        assertEquals(1, data.albums.size)
        assertEquals("Discovery", data.albums.single().title)
        assertEquals("Daft Punk", data.albums.single().artist)
        assertEquals(1, data.artists.size)
        assertEquals("Radiohead", data.artists.single().name)

        val history =
            """
            [
              {"endTime":"2024-01-01 10:00","artistName":"Artist","trackName":"Song","msPlayed":215000},
              {"endTime":"2024-01-01 10:05","artistName":"Artist","trackName":"Song","msPlayed":200000},
              {"endTime":"2024-01-01 10:10","artistName":"Other","trackName":"Another","msPlayed":180000}
            ]
            """.trimIndent()
        assertTrue(SpotifyExportParser.isSpotifyExport("StreamingHistory_music_0.json", history))
        val parsedHistory = SpotifyExportParser.parse("StreamingHistory_music_0.json", history)
        assertEquals(2, parsedHistory.streamingHistory.size)
        assertEquals("Song", parsedHistory.streamingHistory[0].title)
        assertEquals(215L, parsedHistory.streamingHistory[0].durationSeconds)
    }

    @Test
    fun parsesPlaylistExportWithDescriptionCoverAndTrackObjects() {
        val export =
            """
            {
              "playlists": [
                {
                  "name": "Road trip",
                  "description": "Driving &amp; singing &#39;loud&#39;",
                  "images": [{"url": "https://i.scdn.co/image/cover"}],
                  "items": [
                    {
                      "addedDate": "2024-01-01",
                      "track": {
                        "track": "Highway Song",
                        "artist": "The Band",
                        "album": "Route 66",
                        "uri": "spotify:track:track1"
                      }
                    },
                    {
                      "track": "Unavailable title"
                    }
                  ]
                }
              ]
            }
            """.trimIndent()

        assertTrue(SpotifyExportParser.isSpotifyExport("Playlist1.json", export))
        val playlist = SpotifyExportParser.parse("Playlist1.json", export).playlists.single()
        assertEquals("Road trip", playlist.name)
        assertEquals("Driving & singing 'loud'", playlist.description)
        assertEquals("https://i.scdn.co/image/cover", playlist.coverUrl)
        assertEquals(2, playlist.tracks.size)
        assertEquals("Highway Song", playlist.tracks[0].title)
        assertEquals("The Band", playlist.tracks[0].artist)
        assertEquals("Route 66", playlist.tracks[0].album)
        assertEquals("spotify:track:track1", playlist.tracks[0].uri)
        assertEquals("Unavailable title", playlist.tracks[1].title)
    }

    @Test
    fun parsesExportifyCsvWithDurationAndTrackUri() {
        val csv =
            """
            Track URI,Track Name,Artist URI(s),Artist Name(s),Album URI,Album Name,Track Duration (ms)
            spotify:track:one,First Song,spotify:artist:one,Artist One,spotify:album:one,Album One,245000
            spotify:track:two,Second Song,spotify:artist:two,Artist Two,spotify:album:two,Album Two,180500
            """.trimIndent()

        assertTrue(SpotifyExportParser.isExportifyCsv(csv))
        val tracks = SpotifyExportParser.parseCsv(csv)
        assertEquals(2, tracks.size)
        assertEquals("First Song", tracks[0].title)
        assertEquals("Artist One", tracks[0].artist)
        assertEquals("Album One", tracks[0].album)
        assertEquals("spotify:track:one", tracks[0].directReference)
        assertEquals(245L, tracks[0].durationSeconds)
        assertEquals(180L, tracks[1].durationSeconds)
        assertFalse(SpotifyExportParser.isSpotifyExport("Playlist1.csv", csv))
    }

    @Test
    fun ignoresUnknownOrEmptyExportContent() {
        val data = SpotifyExportParser.parse("YourLibrary.json", """{"tracks":[],"albums":[],"artists":[]}""")
        assertTrue(data.isEmpty)
        assertNull(SpotifyExportParser.parse("YourLibrary.json", """{"tracks":[]}""").likedTracks.firstOrNull())
    }
}
