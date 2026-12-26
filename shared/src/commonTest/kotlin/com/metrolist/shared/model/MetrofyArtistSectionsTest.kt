package com.metrolist.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val AUDIO_TYPE = "MUSIC_VIDEO_TYPE_ATV"
private const val PODCAST_EPISODE_TYPE = "MUSIC_VIDEO_TYPE_PODCAST_EPISODE"

private fun song(
    id: String,
    musicVideoType: String? = AUDIO_TYPE,
    podcastId: String? = null,
): SongItem =
    SongItem(
        id = id,
        title = id,
        thumbnail = null,
        artists = emptyList(),
        album = null,
        musicVideoType = musicVideoType,
        podcastId = podcastId,
    )

private fun album(
    id: String,
    title: String,
): AlbumItem =
    AlbumItem(
        id = id,
        title = title,
        thumbnail = null,
        artists = emptyList(),
    )

class MetrofyArtistSectionsTest {
    @Test
    fun ordersMusicSectionsByTypeAndEndpointRegardlessOfLanguage() {
        val sections =
            linkedMapOf(
                "似ているアーティスト" to listOf(ArtistItem("similar", "Similar", null)),
                "Sencillos" to listOf(album("single", "Single")),
                "Mit dem Künstler" to listOf(PlaylistItem("playlist", "Playlist", null)),
                "アルバム" to listOf(album("album", "Album")),
                "latest_release" to listOf(album("release", "Release")),
                "トップ曲" to listOf(song("top-1"), song("top-2")),
                "Weitere" to listOf(BrowseItem("browse", "Browse")),
            )
        val sectionBrowseIds =
            mapOf(
                "トップ曲" to ("VLOLtop" to null),
                "アルバム" to ("MPADalbums" to null),
                "Sencillos" to ("MPEDsingles" to null),
                "Mit dem Künstler" to ("VLplaylists" to null),
                "似ているアーティスト" to ("VLrelated" to null),
            )

        val organized = organizeMetrofyArtistSections("UCartist", sections, sectionBrowseIds)

        assertEquals(
            listOf(
                "トップ曲",
                "latest_release",
                "アルバム",
                "Sencillos",
                "Mit dem Künstler",
                "似ているアーティスト",
                "Weitere",
            ),
            organized.keys.toList(),
        )
    }

    @Test
    fun removesVideosLivesAndPodcastsButKeepsLiveAlbums() {
        val sections =
            linkedMapOf(
                "header" to listOf(song("header-song")),
                "Top" to listOf(song("top-1"), song("top-2")),
                "Live videos" to listOf(song("live", musicVideoType = MUSIC_VIDEO_TYPE_LIVE)),
                "Videos" to
                    listOf(
                        song("omv", musicVideoType = MUSIC_VIDEO_TYPE_OMV),
                        song("ugc", musicVideoType = "MUSIC_VIDEO_TYPE_UGC"),
                        song("video", musicVideoType = MUSIC_VIDEO_TYPE_VIDEO),
                    ),
                "Podcast shelf" to
                    listOf(
                        PodcastItem("podcast", "Podcast", null),
                        EpisodeItem("episode", "Episode", null),
                    ),
                "Podcast channel" to listOf(album("hidden", "Hidden")),
                "Canciones" to
                    listOf(
                        song("audio-1"),
                        song("audio-2"),
                        song("audio-3"),
                        song("audio-4"),
                        song("podcast-audio", podcastId = "pod-1"),
                        song("podcast-episode", musicVideoType = PODCAST_EPISODE_TYPE),
                        song("live-song", musicVideoType = MUSIC_VIDEO_TYPE_LIVE),
                        song("omv-track", musicVideoType = MUSIC_VIDEO_TYPE_OMV),
                    ),
                "Discos" to listOf(album("live-album", "Live at Wembley"), album("studio-album", "Studio Album")),
            )
        val sectionBrowseIds =
            mapOf(
                "Top" to ("VLOLtop" to null),
                "Podcast channel" to ("MPSPpodcast" to null),
                "Discos" to ("MPADalbums" to null),
            )

        val organized = organizeMetrofyArtistSections("UCartist", sections, sectionBrowseIds)

        assertEquals(listOf("Top", "Discos", "Canciones"), organized.keys.toList())
        assertFalse("header" in organized)
        assertFalse("Podcast shelf" in organized)
        assertFalse("Podcast channel" in organized)
        assertFalse("Live videos" in organized)
        assertFalse("Videos" in organized)
        assertEquals(listOf("top-1", "top-2"), organized.getValue("Top").map { it.id })
        assertEquals(listOf("audio-1", "audio-2", "audio-3", "audio-4"), organized.getValue("Canciones").map { it.id })
        assertEquals(
            listOf("live-album", "studio-album"),
            organized.getValue("Discos").map { it.id },
        )
    }

    @Test
    fun filtersPodcastsFromTopTracksInsteadOfDroppingTheShelf() {
        val sections =
            linkedMapOf(
                "Top" to listOf(song("audio"), song("pod-1", podcastId = "pod"), song("pod-2", podcastId = "pod")),
                "Discos" to listOf(album("album", "Album")),
            )

        val organized =
            organizeMetrofyArtistSections(
                artistId = "UCartist",
                sections = sections,
                sectionBrowseIds = mapOf("Top" to ("VLOLtop" to null)),
            )

        assertEquals(listOf("Top", "Discos"), organized.keys.toList())
        assertEquals(listOf("audio"), organized.getValue("Top").map { it.id })
    }

    @Test
    fun preservesRealPodcastProfilesIntact() {
        val podcastSections =
            linkedMapOf(
                "header" to listOf(PodcastItem("header-podcast", "Header", null)),
                "Episodios" to
                    listOf(
                        EpisodeItem("episode-1", "Episode 1", null),
                        EpisodeItem("episode-2", "Episode 2", null),
                    ),
                "Podcasts" to listOf(PodcastItem("podcast-1", "Podcast", null)),
                "Otros" to emptyList(),
            )

        val byId = organizeMetrofyArtistSections("MPSPchannel", podcastSections, emptyMap())

        assertFalse("header" in byId)
        assertEquals(listOf("Episodios", "Podcasts", "Otros"), byId.keys.toList())
        assertEquals(listOf("episode-1", "episode-2"), byId.getValue("Episodios").map { it.id })
        assertEquals(listOf("podcast-1"), byId.getValue("Podcasts").map { it.id })
        assertTrue(byId.getValue("Otros").isEmpty())

        val channelSections =
            linkedMapOf(
                "header" to listOf(song("header-song")),
                "Episodes" to
                    listOf(
                        EpisodeItem("episode-1", "Episode 1", null),
                        song("podcast-song", podcastId = "pod"),
                    ),
            )

        val byContent = organizeMetrofyArtistSections("UCpodcastChannel", channelSections, emptyMap())

        assertEquals(listOf("Episodes"), byContent.keys.toList())
        assertEquals(listOf("episode-1", "podcast-song"), byContent.getValue("Episodes").map { it.id })
    }
}
