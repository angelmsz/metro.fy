package com.metrolist.shared.recommendations

import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.ArtistEntity
import com.metrolist.shared.db.entities.SongArtistMap
import com.metrolist.shared.db.entities.SongEntity
import com.metrolist.shared.db.getDesktopDatabaseBuilder
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.BlockedContent
import com.metrolist.shared.settings.Settings
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MetrofyRecommendationEngineTest {
    private val hourMs = 60L * 60L * 1000L
    private val dayMs = 24L * hourMs

    // Aligned to midnight UTC (divisible by dayMs) for deterministic hour-of-day tests.
    private val nowMs = 20_833L * dayMs

    private fun song(
        id: String,
        artistId: String,
        artistName: String = artistId,
        durationSeconds: Long = 200L,
        title: String = "Title $id",
    ): SongItem =
        SongItem(
            id = id,
            title = title,
            thumbnail = null,
            artists = listOf(ArtistTiny(id = artistId, name = artistName)),
            album = null,
            duration = durationSeconds,
        )

    @Test
    fun skipIsPenalizedAndFullPlayRewarded() {
        val complete = song("complete", "artist-complete")
        val skipped = song("skipped", "artist-skipped")
        val partial = song("partial", "artist-partial")
        val tracks =
            listOf(
                SpotifyTasteTrack(complete, liked = true),
                SpotifyTasteTrack(skipped),
                SpotifyTasteTrack(partial, inLibrary = true),
            )
        val events =
            listOf(
                SpotifyTasteEvent("complete", nowMs - dayMs, 195_000L),
                SpotifyTasteEvent("skipped", nowMs - dayMs, 8_000L),
                SpotifyTasteEvent("partial", nowMs - dayMs, 65_000L),
            )

        val profile = SpotifyTasteProfiler.profile(tracks, events = events, nowMs = nowMs, timeZone = TimeZone.UTC)

        assertTrue(profile.songScore("complete") > profile.songScore("partial"))
        assertTrue(profile.songScore("partial") > profile.songScore("skipped"))
        assertTrue(profile.songScore("skipped") < 0.0)
        assertTrue(profile.repetitionScores.getValue("complete") > 0.0)
        assertTrue(profile.repetitionScores.getValue("skipped") < 0.0)

        val onRepeat = SpotifyRecommendationPlanner.buildOnRepeat(profile, tracks.associate { it.song.id to it.song })
        assertTrue(onRepeat.any { it.id == "complete" })
        assertFalse(onRepeat.any { it.id == "skipped" })
    }

    @Test
    fun eventScoreDecaysWithRecency() {
        val recent = song("recent", "artist-a")
        val old = song("old", "artist-a")
        val tracks = listOf(SpotifyTasteTrack(recent), SpotifyTasteTrack(old))
        val events =
            listOf(
                SpotifyTasteEvent("recent", nowMs - dayMs, 200_000L),
                SpotifyTasteEvent("old", nowMs - 60 * dayMs, 200_000L),
            )

        val profile = SpotifyTasteProfiler.profile(tracks, events = events, nowMs = nowMs, timeZone = TimeZone.UTC)

        assertTrue(profile.songScore("recent") > profile.songScore("old"))
        assertTrue(profile.songScore("old") > 0.0)
        assertTrue(SpotifyTasteProfiler.recencyDecay(0L) > SpotifyTasteProfiler.recencyDecay(21 * dayMs))
    }

    @Test
    fun discoverWeeklyExcludesKnownSongsAndLimitsArtists() {
        val liked = song("liked", "artist-liked")
        val library = song("library", "artist-library")
        val recentlyPlayed = song("recent", "artist-recent")
        val tracks =
            listOf(
                SpotifyTasteTrack(liked, liked = true),
                SpotifyTasteTrack(library, inLibrary = true),
                SpotifyTasteTrack(recentlyPlayed, liked = true),
            )
        val events = listOf(SpotifyTasteEvent("recent", nowMs - dayMs, 200_000L))
        val profile = SpotifyTasteProfiler.profile(tracks, events = events, nowMs = nowMs, timeZone = TimeZone.UTC)

        val artistA1 = song("cand-a1", "artist-a")
        val artistA2 = song("cand-a2", "artist-a")
        val artistA3 = song("cand-a3", "artist-a")
        val artistB1 = song("cand-b1", "artist-b")
        val artistB2 = song("cand-b2", "artist-b")
        val artistC1 = song("cand-c1", "artist-c")
        val related =
            mapOf(
                "liked" to
                    listOf(
                        liked,
                        library,
                        recentlyPlayed,
                        artistA1,
                        artistA2,
                        artistA3,
                        artistB1,
                        artistB2,
                        artistC1,
                    ),
            )

        val discover = SpotifyRecommendationPlanner.buildDiscoverWeekly(profile, related)

        assertTrue(discover.none { it.id == "liked" || it.id == "library" || it.id == "recent" })
        assertEquals(5, discover.size)
        assertEquals(2, discover.count { it.id.startsWith("cand-a") })
        assertEquals(2, discover.count { it.id.startsWith("cand-b") })
        assertEquals(1, discover.count { it.id.startsWith("cand-c") })
        assertTrue(discover.none { it.id == "cand-a3" })
    }

    @Test
    fun discoverWeeklyRotatesDeterministicallyByWeek() {
        val seeds = (0 until 6).map { index -> song("seed-$index", "seed-artist-$index") }
        val tracks = seeds.map { SpotifyTasteTrack(it, liked = true) }
        val profile = SpotifyTasteProfiler.profile(tracks, nowMs = nowMs, timeZone = TimeZone.UTC)
        val relatedBySeed =
            seeds.associate { seed ->
                seed.id to
                    (0 until 12).map { idx ->
                        song("cand-${seed.id}-$idx", "cand-artist-${seed.id}-${idx / 2}")
                    }
            }

        val weekOneDayOne =
            SpotifyRecommendationPlanner.buildDiscoverWeekly(
                profile = profile,
                relatedBySeedId = relatedBySeed,
                limit = 20,
                nowMs = nowMs,
            )
        val weekOneDayTwo =
            SpotifyRecommendationPlanner.buildDiscoverWeekly(
                profile = profile,
                relatedBySeedId = relatedBySeed,
                limit = 20,
                nowMs = nowMs + dayMs,
            )
        val weekTwo =
            SpotifyRecommendationPlanner.buildDiscoverWeekly(
                profile = profile,
                relatedBySeedId = relatedBySeed,
                limit = 20,
                nowMs = nowMs + 7 * dayMs,
            )

        assertEquals(20, weekOneDayOne.size)
        assertEquals(weekOneDayOne.map { it.id }, weekOneDayTwo.map { it.id })
        assertNotEquals(weekOneDayOne.map { it.id }, weekTwo.map { it.id })
        assertTrue(weekTwo.groupBy { it.artists.first().id }.values.all { it.size <= SPOTIFY_DISCOVER_WEEKLY_MAX_PER_ARTIST })
    }

    @Test
    fun onRepeatFollowsRecentRepeatsAndFallsBackToLibrary() {
        val first = song("song-a", "artist-a")
        val second = song("song-b", "artist-b")
        val skipped = song("song-skip", "artist-c")
        val liked = song("song-liked", "artist-d")
        val library = song("song-library", "artist-e")
        val tracks =
            listOf(
                SpotifyTasteTrack(first, inLibrary = true),
                SpotifyTasteTrack(second, inLibrary = true),
                SpotifyTasteTrack(skipped),
                SpotifyTasteTrack(liked, liked = true),
                SpotifyTasteTrack(library, inLibrary = true),
            )
        val events =
            listOf(
                SpotifyTasteEvent("song-a", nowMs - dayMs, 200_000L),
                SpotifyTasteEvent("song-a", nowMs - 2 * dayMs, 200_000L),
                SpotifyTasteEvent("song-b", nowMs - dayMs, 200_000L),
                SpotifyTasteEvent("song-skip", nowMs - dayMs, 5_000L),
            )
        val profile = SpotifyTasteProfiler.profile(tracks, events = events, nowMs = nowMs, timeZone = TimeZone.UTC)

        val onRepeat =
            SpotifyRecommendationPlanner.buildOnRepeat(profile, tracks.associate { it.song.id to it.song })

        assertEquals("song-a", onRepeat.first().id)
        assertTrue(onRepeat.any { it.id == "song-b" })
        assertTrue(onRepeat.any { it.id == "song-liked" })
        assertTrue(onRepeat.any { it.id == "song-library" })
        assertFalse(onRepeat.any { it.id == "song-skip" })
        assertTrue(onRepeat.size <= SPOTIFY_ON_REPEAT_LIMIT)
    }

    @Test
    fun repeatRewindSurfacesOldFavoritesAndExcludesRecentlyPlayed() {
        val oldFavorite = song("old-fav", "artist-old")
        val oldLiked = song("old-liked", "artist-liked")
        val recentFavorite = song("recent-fav", "artist-recent")
        val oldSkipped = song("old-skip", "artist-skip")
        val tracks =
            listOf(
                SpotifyTasteTrack(oldFavorite, inLibrary = true),
                SpotifyTasteTrack(oldLiked, liked = true, likedAtMs = nowMs - 45 * dayMs),
                SpotifyTasteTrack(recentFavorite, liked = true, likedAtMs = nowMs - 45 * dayMs),
                SpotifyTasteTrack(oldSkipped),
            )
        val events =
            listOf(
                SpotifyTasteEvent("old-fav", nowMs - 40 * dayMs, 200_000L),
                SpotifyTasteEvent("old-fav", nowMs - 35 * dayMs, 200_000L),
                SpotifyTasteEvent("recent-fav", nowMs - 5 * dayMs, 200_000L),
                SpotifyTasteEvent("old-skip", nowMs - 40 * dayMs, 5_000L),
            )
        val profile = SpotifyTasteProfiler.profile(tracks, events = events, nowMs = nowMs, timeZone = TimeZone.UTC)

        val rewind =
            SpotifyRecommendationPlanner.buildRepeatRewind(profile, tracks.associate { it.song.id to it.song })

        assertEquals(listOf("old-fav", "old-liked"), rewind.map { it.id })
        assertFalse(rewind.any { it.id == "recent-fav" })
        assertFalse(rewind.any { it.id == "old-skip" })
    }

    @Test
    fun playlistCooccurrenceClustersRelatedArtistsTogether() {
        val rockArtists = listOf("rock-1", "rock-2", "rock-3")
        val synthArtists = listOf("synth-1", "synth-2", "synth-3")
        val allSongs = mutableListOf<SongItem>()
        val tracks = mutableListOf<SpotifyTasteTrack>()
        val rockPlaylistIds = mutableListOf<String>()
        val synthPlaylistIds = mutableListOf<String>()

        rockArtists.forEach { artist ->
            repeat(5) { idx ->
                val item = song("$artist-s$idx", artist, artistName = artist)
                allSongs += item
                tracks += SpotifyTasteTrack(item, inPlaylist = true, importedFromSpotify = true)
                rockPlaylistIds += item.id
            }
        }
        synthArtists.forEach { artist ->
            repeat(5) { idx ->
                val item = song("$artist-s$idx", artist, artistName = artist)
                allSongs += item
                tracks += SpotifyTasteTrack(item, inPlaylist = true, importedFromSpotify = true)
                synthPlaylistIds += item.id
            }
        }

        val profile =
            SpotifyTasteProfiler.profile(
                tracks = tracks,
                nowMs = nowMs,
                playlistSongGroups =
                    mapOf(
                        "pl-rock-1" to rockPlaylistIds,
                        "pl-rock-2" to rockPlaylistIds,
                        "pl-synth-1" to synthPlaylistIds,
                        "pl-synth-2" to synthPlaylistIds,
                    ),
                timeZone = TimeZone.UTC,
            )

        assertTrue(profile.cooccurrence("rock-1", "rock-2") > 0.0)
        assertTrue(profile.cooccurrence("synth-1", "synth-2") > 0.0)
        assertEquals(0.0, profile.cooccurrence("rock-1", "synth-1"))

        val relatedBySeed =
            allSongs.associate { seed ->
                val prefix = if (seed.id.startsWith("rock")) "rock" else "synth"
                seed.id to (0 until 5).map { idx -> song("rel-${seed.id}-$idx", "$prefix-rel-$idx") }
            }

        val mixes =
            SpotifyRecommendationPlanner.buildDailyMixes(
                profile = profile,
                tracksById = allSongs.associateBy { it.id },
                relatedBySeedId = relatedBySeed,
            )

        assertEquals(2, mixes.size)
        val mixArtistSets = mixes.map { mix -> mix.topArtistNames.toSet() }
        assertTrue(mixArtistSets.any { names -> names.all { it.startsWith("rock-") } })
        assertTrue(mixArtistSets.any { names -> names.all { it.startsWith("synth-") } })
    }

    @Test
    fun dailyMixesScaleUpToSixForDiverseLibrary() {
        val knownSongs = mutableListOf<SongItem>()
        val tracks = mutableListOf<SpotifyTasteTrack>()
        repeat(20) { artistIndex ->
            repeat(5) { songIndex ->
                val knownSong = song("known-$artistIndex-$songIndex", "artist-$artistIndex")
                knownSongs += knownSong
                tracks += SpotifyTasteTrack(knownSong, inLibrary = true)
            }
        }
        val profile = SpotifyTasteProfiler.profile(tracks, nowMs = nowMs, timeZone = TimeZone.UTC)
        val relatedBySeed =
            knownSongs.associate { seed ->
                seed.id to
                    (0 until 10).map { candidateIndex ->
                        song("candidate-${seed.id}-$candidateIndex", "candidate-artist-${seed.id}-$candidateIndex")
                    }
            }
        val songsById = knownSongs.associateBy { it.id }

        val mixes =
            SpotifyRecommendationPlanner.buildDailyMixes(
                profile = profile,
                tracksById = songsById,
                relatedBySeedId = relatedBySeed,
            )

        assertEquals(6, mixes.size)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), mixes.map { it.index })
        assertTrue(mixes.all { it.kind == SpotifyMixKind.DAILY_MIX })
        val knownIds = knownSongs.mapTo(mutableSetOf()) { it.id }
        mixes.forEach { mix ->
            assertEquals(SPOTIFY_DAILY_MIX_LIMIT, mix.songs.size)
            assertEquals(15, mix.songs.count { it.id in knownIds })
            assertEquals(10, mix.songs.count { it.id.startsWith("candidate-") })
            assertTrue(mix.topArtistNames.isNotEmpty())
        }
        val allMixSongIds = mixes.flatMap { mix -> mix.songs.map { it.id } }
        assertEquals(allMixSongIds.size, allMixSongIds.distinct().size)
    }

    @Test
    fun daylistAdaptsToTimeOfDayPeriodAndFallsBackWhenSparse() {
        val morningSongs = (0 until 4).map { idx -> song("m-$idx", "morning-artist", "Morning Artist") }
        val nightSongs = (0 until 4).map { idx -> song("n-$idx", "night-artist", "Night Artist") }
        val allSongs = morningSongs + nightSongs
        val tracks = allSongs.map { SpotifyTasteTrack(it, liked = true) }

        val yesterdayStart = nowMs - dayMs
        val events =
            morningSongs.mapIndexed { idx, item ->
                SpotifyTasteEvent(item.id, yesterdayStart + (8 + idx % 2) * hourMs, 195_000L)
            } +
                nightSongs.mapIndexed { idx, item ->
                    SpotifyTasteEvent(item.id, yesterdayStart + (1 + idx % 2) * hourMs, 195_000L)
                }

        val profile = SpotifyTasteProfiler.profile(tracks, events = events, nowMs = nowMs, timeZone = TimeZone.UTC)
        val songsById = allSongs.associateBy { it.id }

        val morningMix =
            SpotifyRecommendationPlanner.buildDaylist(
                profile = profile,
                songsById = songsById,
                relatedBySeedId = emptyMap(),
                period = SpotifyDaylistPeriod.MORNING,
                limit = 4,
            )
        val nightMix =
            SpotifyRecommendationPlanner.buildDaylist(
                profile = profile,
                songsById = songsById,
                relatedBySeedId = emptyMap(),
                period = SpotifyDaylistPeriod.LATE_NIGHT,
                limit = 4,
            )
        val afternoonFallback =
            SpotifyRecommendationPlanner.buildDaylist(
                profile = profile,
                songsById = songsById,
                relatedBySeedId = emptyMap(),
                period = SpotifyDaylistPeriod.AFTERNOON,
                limit = 4,
            )

        assertNotNull(morningMix)
        assertEquals(SpotifyDaylistPeriod.MORNING, morningMix.daylistPeriod)
        assertTrue(morningMix.songs.all { it.id.startsWith("m-") })

        assertNotNull(nightMix)
        assertEquals(SpotifyDaylistPeriod.LATE_NIGHT, nightMix.daylistPeriod)
        assertTrue(nightMix.songs.all { it.id.startsWith("n-") })

        assertNotNull(afternoonFallback)
        assertEquals(SpotifyDaylistPeriod.AFTERNOON, afternoonFallback.daylistPeriod)
        assertTrue(afternoonFallback.songs.isNotEmpty())
    }

    @Test
    fun releaseRadarPrioritizesNewReleasesFromFollowedArtists() {
        val knownByFollowed = song("known-f", "UCfollowed001", "Followed Artist")
        val tracks = listOf(SpotifyTasteTrack(knownByFollowed, liked = true))
        val followed = listOf(SpotifyFollowedArtist("UCfollowed001", "Followed Artist"))
        val profile = SpotifyTasteProfiler.profile(tracks, followedArtists = followed, nowMs = nowMs, timeZone = TimeZone.UTC)

        val newSingleFollowed = song("new-f-1", "UCfollowed001", "Followed Artist")
        val newSingleOther = song("new-o-1", "UCother000002", "Other Artist")
        val radar =
            SpotifyRecommendationPlanner.buildReleaseRadar(
                profile = profile,
                releasesByArtistId =
                    mapOf(
                        "UCfollowed001" to listOf(newSingleFollowed, knownByFollowed),
                        "UCother000002" to listOf(newSingleOther),
                    ),
            )

        assertEquals("new-f-1", radar.first().id)
        assertTrue(radar.indexOfFirst { it.id == "new-f-1" } < radar.indexOfFirst { it.id == "known-f" })
    }

    @Test
    fun skipIsPenalizedWhenDurationIsMissing() {
        assertEquals(
            SpotifyTasteProfiler.SKIP_WEIGHT,
            SpotifyTasteProfiler.eventWeight(playTimeMs = 0L, durationSeconds = null),
        )
        assertEquals(
            SpotifyTasteProfiler.SKIP_WEIGHT,
            SpotifyTasteProfiler.eventWeight(playTimeMs = -1_000L, durationSeconds = 0L),
        )
        assertEquals(
            SpotifyTasteProfiler.UNKNOWN_PLAY_WEIGHT,
            SpotifyTasteProfiler.eventWeight(playTimeMs = 30_000L, durationSeconds = null),
        )
    }

    @Test
    fun discoverWeeklyBoostsMultiSeedConsensusCandidates() {
        val seed0 = song("seed-0", "seed-artist-0")
        val seed1 = song("seed-1", "seed-artist-1")
        val seed2 = song("seed-2", "seed-artist-2")
        val tracks = listOf(seed0, seed1, seed2).map { SpotifyTasteTrack(it, liked = true) }
        val profile = SpotifyTasteProfiler.profile(tracks, nowMs = nowMs, timeZone = TimeZone.UTC)

        val consensus = song("consensus-track", "new-artist-x", title = "Consensus Track")
        val singleSeed = song("single-seed-track", "seed-artist-0", title = "Single Seed")
        val relatedBySeed =
            mapOf(
                "seed-0" to (listOf(singleSeed) + List(30) { seed0 } + listOf(consensus)),
                "seed-1" to (List(30) { seed1 } + listOf(consensus)),
                "seed-2" to (List(30) { seed2 } + listOf(consensus)),
            )

        val discover =
            SpotifyRecommendationPlanner.buildDiscoverWeekly(
                profile = profile,
                relatedBySeedId = relatedBySeed,
                limit = 2,
                nowMs = 0L,
            )

        assertEquals(listOf("consensus-track", "single-seed-track"), discover.map { it.id })
    }

    @Test
    fun alternateTrackSignaturesAreExcludedFromDiscoverWeeklyAndReleaseRadar() {
        val liked = song("liked-original", "artist-liked", "Artist Name", title = "Song Name")
        val profile =
            SpotifyTasteProfiler.profile(
                tracks = listOf(SpotifyTasteTrack(liked, liked = true)),
                followedArtists = listOf(SpotifyFollowedArtist("UCartist00009", "Fresh Artist")),
                nowMs = nowMs,
                timeZone = TimeZone.UTC,
            )
        val alternate =
            song("alternate-id", "artist-liked", "Artist Name", title = "Song Name (Remastered 2020)")
        val discoverCandidate =
            song("discover-fresh", "artist-other", "Other Artist", title = "Different Song")
        val releaseCandidate =
            song("release-fresh", "UCartist00009", "Fresh Artist", title = "Brand New Release")

        val discover =
            SpotifyRecommendationPlanner.buildDiscoverWeekly(
                profile = profile,
                relatedBySeedId = mapOf("liked-original" to listOf(alternate, discoverCandidate)),
                limit = 10,
                nowMs = 0L,
            )
        val releaseRadar =
            SpotifyRecommendationPlanner.buildReleaseRadar(
                profile = profile,
                releasesByArtistId =
                    mapOf(
                        "artist-liked" to listOf(alternate),
                        "UCartist00009" to listOf(releaseCandidate),
                    ),
                limit = 10,
            )

        assertEquals(listOf("discover-fresh"), discover.map { it.id })
        assertTrue(releaseRadar.none { it.id == "alternate-id" })
        assertTrue(releaseRadar.any { it.id == "release-fresh" })
    }

    @Test
    fun discoverWeeklyFiltersKaraokeSpedUpSlowedAndHourLoopNoise() {
        val seed = song("seed", "seed-artist")
        val profile =
            SpotifyTasteProfiler.profile(
                tracks = listOf(SpotifyTasteTrack(seed, liked = true)),
                nowMs = nowMs,
                timeZone = TimeZone.UTC,
            )
        val noiseTitles =
            listOf(
                "Karaoke Version",
                "Sped Up",
                "Slowed + Reverb",
                "1 Hour Loop",
            )
        val noiseSongs =
            noiseTitles.mapIndexed { index, title ->
                song("noise-$index", "noise-artist-$index", title = title)
            }
        val clean = song("clean-candidate", "clean-artist", title = "Clean Track")
        val discover =
            SpotifyRecommendationPlanner.buildDiscoverWeekly(
                profile = profile,
                relatedBySeedId = mapOf("seed" to noiseSongs + clean),
                limit = 10,
                nowMs = 0L,
            )

        assertTrue(discover.none { it.id.startsWith("noise-") })
        assertTrue(discover.any { it.id == "clean-candidate" })
    }

    @Test
    fun rankReleaseRadarPrioritizesRecentReleasesAndSpacesArtists() {
        val currentYear = 2026
        val profile =
            SpotifyTasteProfiler.profile(
                tracks = emptyList(),
                followedArtists =
                    listOf(
                        SpotifyFollowedArtist("UCartistA0001", "Artist A"),
                        SpotifyFollowedArtist("UCartistB0002", "Artist B"),
                    ),
                nowMs = nowMs,
                timeZone = TimeZone.UTC,
            )

        fun candidate(
            id: String,
            artistId: String,
            artistName: String,
            releaseYear: Int?,
            isExplicitlyNew: Boolean = false,
        ): SpotifyReleaseCandidate =
            SpotifyReleaseCandidate(
                song = song(id, artistId, artistName),
                artistId = artistId,
                releaseYear = releaseYear,
                isExplicitlyNew = isExplicitlyNew,
                isSingleOrEp = false,
                trackOrderInRelease = 0,
            )

        val releases =
            mapOf(
                "UCartistA0001" to
                    listOf(
                        candidate("a-explicit", "UCartistA0001", "Artist A", currentYear, isExplicitlyNew = true),
                        candidate("a-current", "UCartistA0001", "Artist A", currentYear),
                        candidate("a-prev", "UCartistA0001", "Artist A", currentYear - 1),
                        candidate("a-old", "UCartistA0001", "Artist A", 2015),
                    ),
                "UCartistB0002" to
                    listOf(
                        candidate("b-explicit", "UCartistB0002", "Artist B", currentYear, isExplicitlyNew = true),
                        candidate("b-current", "UCartistB0002", "Artist B", currentYear),
                    ),
            )
        val ranked =
            rankReleaseRadarTracks(
                profile = profile,
                releasesByArtistId = releases,
                knownSignatures = emptySet(),
                currentYear = currentYear,
                limit = 6,
                maxSongsPerArtist = 2,
            )

        assertEquals(4, ranked.size)
        assertTrue(ranked.take(2).all { it.id.endsWith("explicit") })
        assertTrue(ranked.none { it.id == "a-old" || it.id == "a-prev" })
        assertEquals(2, ranked.count { it.artists.first().id == "UCartistA0001" })
        assertTrue(
            ranked.zipWithNext().none { (first, second) ->
                first.artists.first().id == second.artists.first().id
            },
        )
    }

    @Test
    fun daylistUsesTimeOfDayAndPlaylistMoodHints() {
        val nightSongs =
            (0 until 4).map { index ->
                song("night-$index", "night-artist", "Night Artist", title = "Night Song $index")
            }
        val morningSongs =
            (0 until 4).map { index ->
                song("morning-$index", "morning-artist", "Morning Artist", title = "Morning Song $index")
            }
        val tracks = (nightSongs + morningSongs).map { SpotifyTasteTrack(it, liked = true) }
        val yesterdayStart = nowMs - dayMs
        val events =
            nightSongs.mapIndexed { index, item ->
                SpotifyTasteEvent(item.id, yesterdayStart + (1 + index % 2) * hourMs, 200_000L)
            } +
                morningSongs.mapIndexed { index, item ->
                    SpotifyTasteEvent(item.id, yesterdayStart + (8 + index % 2) * hourMs, 200_000L)
                }
        val playlistNames = listOf("1 A.M", "ambient")
        val nightSongIds = nightSongs.map { it.id }
        val profile =
            SpotifyTasteProfiler.profile(
                tracks = tracks,
                events = events,
                nowMs = nowMs,
                playlistSongGroups =
                    mapOf(
                        "pl-night" to nightSongIds,
                        "pl-ambient" to nightSongIds,
                    ),
                timeZone = TimeZone.UTC,
                playlistNamesById =
                    mapOf(
                        "pl-night" to "1 A.M",
                        "pl-ambient" to "ambient",
                    ),
            )
        val daylist =
            SpotifyRecommendationPlanner.buildDaylist(
                profile = profile,
                songsById = (nightSongs + morningSongs).associateBy { it.id },
                relatedBySeedId = emptyMap(),
                period = SpotifyDaylistPeriod.LATE_NIGHT,
                limit = 4,
                nowMs = nowMs,
                isWeekend = false,
                playlistNames = playlistNames,
            )

        assertNotNull(daylist)
        assertTrue(daylist.songs.all { it.id.startsWith("night-") })
        val context = daylist.daylistContext
        assertNotNull(context)
        assertEquals(SpotifyDaylistPeriod.LATE_NIGHT, context.period)
        assertEquals(SpotifyDaylistMood.CHILL_AMBIENT, context.primaryMood)
        val hint = context.matchedPlaylistHint
        assertNotNull(hint)
        assertTrue(hint in playlistNames)
    }

    @Test
    fun daylistAvoidsCloningDailyMixOne() {
        val allSongs =
            (0 until 5).flatMap { artistIndex ->
                (0 until 6).map { songIndex ->
                    song("track-$artistIndex-$songIndex", "artist-$artistIndex", "Artist $artistIndex")
                }
            }
        val tracks = allSongs.map { SpotifyTasteTrack(it, liked = true) }
        val yesterdayStart = nowMs - dayMs
        val events =
            allSongs.mapIndexed { index, item ->
                SpotifyTasteEvent(
                    songId = item.id,
                    timestampMs = yesterdayStart + (1 + index % 2) * hourMs,
                    playTimeMs = 200_000L,
                )
            }
        val profile =
            SpotifyTasteProfiler.profile(
                tracks = tracks,
                events = events,
                nowMs = nowMs,
                timeZone = TimeZone.UTC,
            )
        val songsById = allSongs.associateBy { it.id }
        val dailyMixes =
            SpotifyRecommendationPlanner.buildDailyMixes(
                profile = profile,
                tracksById = songsById,
                relatedBySeedId = emptyMap(),
                limitPerMix = 8,
                maxMixes = 2,
            )
        assertTrue(dailyMixes.isNotEmpty())
        val firstMixIds = dailyMixes.first().songs.mapTo(mutableSetOf()) { it.id }
        val daylist =
            SpotifyRecommendationPlanner.buildDaylist(
                profile = profile,
                songsById = songsById,
                relatedBySeedId = emptyMap(),
                period = SpotifyDaylistPeriod.LATE_NIGHT,
                limit = 10,
                nowMs = nowMs,
                isWeekend = false,
                avoidSongIds = firstMixIds,
            )

        assertNotNull(daylist)
        assertTrue(daylist.songs.isNotEmpty())
        assertTrue(daylist.songs.none { it.id in firstMixIds })
    }

    @Test
    fun tasteProfilePmiClusteringSeparatesPlaylistCommunities() {
        val communities =
            mapOf(
                "rock" to listOf("rock-1", "rock-2", "rock-3"),
                "jazz" to listOf("jazz-1", "jazz-2", "jazz-3"),
                "electro" to listOf("electro-1", "electro-2", "electro-3"),
            )
        val artistToCommunity = mutableMapOf<String, String>()
        val tracks = mutableListOf<SpotifyTasteTrack>()
        val playlistGroups = mutableMapOf<String, List<String>>()
        communities.forEach { (community, artists) ->
            val songIds = mutableListOf<String>()
            artists.forEach { artist ->
                repeat(4) { index ->
                    val item = song("$artist-song-$index", artist, artist)
                    artistToCommunity[artist] = community
                    tracks += SpotifyTasteTrack(item, inPlaylist = true, importedFromSpotify = true)
                    songIds += item.id
                }
            }
            playlistGroups["pl-$community"] = songIds
        }
        val profile =
            SpotifyTasteProfiler.profile(
                tracks = tracks,
                nowMs = nowMs,
                playlistSongGroups = playlistGroups,
                timeZone = TimeZone.UTC,
            )
        val clusters =
            SpotifyRecommendationPlanner.clusterArtists(
                profile = profile,
                artists = profile.topArtists.filter { it.score > 0.0 },
                mixCount = 3,
            )

        assertEquals(3, clusters.size)
        assertTrue(clusters.all { cluster -> cluster.size == 3 })
        clusters.forEach { cluster ->
            val community = artistToCommunity.getValue(cluster.first().artistId)
            assertTrue(cluster.all { artistToCommunity[it.artistId] == community })
        }
    }

    private fun runWithTestSettings(block: suspend () -> Unit) =
        runBlocking {
            val previous = Settings.sharedOverrideForTest()
            Settings.replaceSharedForTest(Settings(MapSettings()))
            try {
                block()
            } finally {
                Settings.replaceSharedForTest(previous)
            }
        }

    private fun album(
        id: String,
        title: String,
        artistId: String,
        artistName: String,
        year: String? = "2026",
        isNew: Boolean = false,
    ): AlbumItem =
        AlbumItem(
            id = id,
            title = title,
            thumbnail = null,
            artists = listOf(ArtistTiny(id = artistId, name = artistName)),
            year = year,
            isNew = isNew,
        )

    private fun albumRelease(
        album: AlbumItem,
        artistId: String,
        releaseYear: Int?,
        isExplicitlyNew: Boolean = false,
        isFromSimilarArtist: Boolean = false,
    ): SpotifyAlbumReleaseCandidate =
        SpotifyAlbumReleaseCandidate(
            album = album,
            artistId = artistId,
            releaseYear = releaseYear,
            isExplicitlyNew = isExplicitlyNew,
            isSingleOrEp = false,
            isFromSimilarArtist = isFromSimilarArtist,
        )

    private suspend fun seedLikedSongs(
        database: MusicDatabase,
        artistId: String,
        count: Int,
    ) {
        val dao = database.dao()
        dao.upsertArtistEntities(listOf(ArtistEntity(id = artistId, name = "Seed Artist", channelId = artistId)))
        val songs =
            (0 until count).map { index ->
                SongEntity(id = "seed-$index", title = "Seed $index", duration = 200, liked = true)
            }
        dao.upsertSongEntities(songs)
        dao.upsertSongArtists(songs.map { SongArtistMap(songId = it.id, artistId = artistId, position = 0) })
    }

    private suspend fun withTestDatabase(block: suspend (MusicDatabase) -> Unit) {
        val path = Files.createTempFile("metrofy-recommendations", ".db")
        Files.deleteIfExists(path)
        val database = getDesktopDatabaseBuilder(path.toFile()).build()
        try {
            block(database)
        } finally {
            database.close()
            Files.deleteIfExists(path)
        }
    }

    private fun recommendationNowMs(): Long = LocalDateTime(2026, 6, 1, 12, 0).toInstant(TimeZone.UTC).toEpochMilliseconds()

    @Test
    fun rankPersonalizedNewReleasesPrioritizesOwnArtistsAndDropsOldReleases() =
        runWithTestSettings {
            val followedId = "UCfollowed0001"
            val listenedId = "UClistened0002"
            val libraryId = "UClibrary00003"
            val similarId = "UCsimilar0004"
            val followedSong = song("followed-track", followedId, "Followed Artist")
            val listenedSongs = (0 until 4).map { song("listened-$it", listenedId, "Listened Artist") }
            val librarySong = song("library-track", libraryId, "Library Artist")
            val profile =
                SpotifyTasteProfiler.profile(
                    tracks =
                        listOf(SpotifyTasteTrack(followedSong, liked = true)) +
                            listenedSongs.map { SpotifyTasteTrack(it, inLibrary = true) } +
                            listOf(SpotifyTasteTrack(librarySong, inLibrary = true)),
                    events =
                        listenedSongs.flatMapIndexed { index, item ->
                            List(3) { repeatIndex ->
                                SpotifyTasteEvent(
                                    songId = item.id,
                                    timestampMs = nowMs - (index + repeatIndex + 1) * hourMs,
                                    playTimeMs = 200_000L,
                                )
                            }
                        },
                    followedArtists = listOf(SpotifyFollowedArtist(followedId, "Followed Artist")),
                    nowMs = nowMs,
                    timeZone = TimeZone.UTC,
                )
            val currentYear = 2026
            val releases =
                mapOf(
                    followedId to
                        listOf(
                            albumRelease(
                                album("followed-new", "Followed New", followedId, "Followed Artist", isNew = true),
                                followedId,
                                currentYear,
                                isExplicitlyNew = true,
                            ),
                            albumRelease(
                                album("followed-second", "Followed Second", followedId, "Followed Artist"),
                                followedId,
                                currentYear - 1,
                            ),
                            albumRelease(
                                album("followed-third", "Followed Third", followedId, "Followed Artist"),
                                followedId,
                                currentYear,
                            ),
                        ),
                    listenedId to
                        listOf(
                            albumRelease(
                                album("listened-new", "Listened New", listenedId, "Listened Artist", isNew = true),
                                listenedId,
                                currentYear,
                                isExplicitlyNew = true,
                            ),
                        ),
                    libraryId to
                        listOf(
                            albumRelease(
                                album("library-prev", "Library Prev", libraryId, "Library Artist", year = "2025"),
                                libraryId,
                                currentYear - 1,
                            ),
                            albumRelease(
                                album("old-release", "Old Release", libraryId, "Library Artist", year = "2014"),
                                libraryId,
                                2014,
                            ),
                        ),
                    similarId to
                        listOf(
                            albumRelease(
                                album("similar-new", "Similar New", similarId, "Similar Artist", isNew = true),
                                similarId,
                                currentYear,
                                isExplicitlyNew = true,
                                isFromSimilarArtist = true,
                            ),
                        ),
                )

            val ranked =
                rankPersonalizedNewReleases(
                    profile = profile,
                    releasesByArtistId = releases,
                    currentYear = currentYear,
                    limit = 14,
                    maxReleasesPerArtist = 2,
                )

            val rankedIds = ranked.map { it.id }
            assertTrue("followed-new" in rankedIds)
            assertTrue("listened-new" in rankedIds)
            assertTrue("similar-new" in rankedIds)
            assertTrue(rankedIds.indexOf("similar-new") > rankedIds.indexOf("followed-new"))
            assertTrue(rankedIds.indexOf("similar-new") > rankedIds.indexOf("listened-new"))
            assertFalse("old-release" in rankedIds)
            assertEquals(2, ranked.count { it.artists.first().id == followedId })
            assertTrue("followed-third" in rankedIds)
            assertFalse("followed-second" in rankedIds)
        }

    @Test
    fun rankPersonalizedNewReleasesRespectsBlocksAndDeduplicates() =
        runWithTestSettings {
            val blockedId = "UCblocked0001"
            val ownId = "UCown00000002"
            BlockedContent.blockArtist(id = blockedId, name = "Blocked Artist")
            val profile =
                SpotifyTasteProfiler.profile(
                    tracks = listOf(SpotifyTasteTrack(song("own-song", ownId, "Own Artist"), liked = true)),
                    followedArtists = listOf(SpotifyFollowedArtist(ownId, "Own Artist")),
                    nowMs = nowMs,
                    timeZone = TimeZone.UTC,
                )
            val releases =
                mapOf(
                    ownId to
                        listOf(
                            albumRelease(
                                album("dup-album", "Same Release", ownId, "Own Artist"),
                                ownId,
                                2026,
                                isExplicitlyNew = true,
                            ),
                            albumRelease(
                                album("dup-album", "Same Release Copy", ownId, "Own Artist"),
                                ownId,
                                2026,
                                isExplicitlyNew = true,
                            ),
                            albumRelease(
                                album("same-signature", "Same Release", ownId, "Own Artist"),
                                ownId,
                                2026,
                                isExplicitlyNew = true,
                            ),
                            albumRelease(
                                album("unique-release", "Unique Release", ownId, "Own Artist"),
                                ownId,
                                2026,
                            ),
                        ),
                    blockedId to
                        listOf(
                            albumRelease(
                                album("blocked-album", "Blocked Release", blockedId, "Blocked Artist"),
                                blockedId,
                                2026,
                                isExplicitlyNew = true,
                            ),
                        ),
                )

            val ranked =
                rankPersonalizedNewReleases(
                    profile = profile,
                    releasesByArtistId = releases,
                    currentYear = 2026,
                )

            assertEquals(listOf("dup-album", "unique-release"), ranked.map { it.id })
        }

    @Test
    fun rankPersonalizedNewReleasesReturnsEmptyWithoutValidCandidates() =
        runWithTestSettings {
            val profile = SpotifyTasteProfiler.profile(tracks = emptyList(), nowMs = nowMs, timeZone = TimeZone.UTC)
            assertTrue(rankPersonalizedNewReleases(profile, emptyMap(), currentYear = 2026).isEmpty())
            val oldReleases =
                mapOf(
                    "UCartist0001" to
                        listOf(
                            albumRelease(
                                album("old-album", "Old Album", "UCartist0001", "Artist", year = "2010"),
                                "UCartist0001",
                                2010,
                            ),
                        ),
                )
            assertTrue(rankPersonalizedNewReleases(profile, oldReleases, currentYear = 2026).isEmpty())
        }

    @Test
    fun recommendationEngineReturnsNoNewReleasesWithoutEnoughData() =
        runWithTestSettings {
            withTestDatabase { database ->
                var albumLoaderCalls = 0
                val engine =
                    SpotifyRecommendationEngine(
                        radioLoader = { emptyList() },
                        artistReleaseLoader = { emptyList() },
                        nowMs = { recommendationNowMs() },
                        timeZone = { TimeZone.UTC },
                        albumReleaseLoader = { _, _ ->
                            albumLoaderCalls++
                            listOf(
                                albumRelease(
                                    album("should-not-load", "Should Not Load", "UCseed0000000001", "Seed Artist"),
                                    "UCseed0000000001",
                                    2026,
                                    isExplicitlyNew = true,
                                ),
                            )
                        },
                    )

                val bundle = engine.load(database)

                assertFalse(bundle.hasEnoughData)
                assertTrue(bundle.newReleases.isEmpty())
                assertEquals(0, albumLoaderCalls)
            }
        }

    @Test
    fun recommendationEngineReturnsPersonalizedNewReleasesWhenEnoughData() =
        runWithTestSettings {
            withTestDatabase { database ->
                val artistId = "UCseedartist0000001"
                seedLikedSongs(database, artistId, count = 4)
                val now = recommendationNowMs()
                val engine =
                    SpotifyRecommendationEngine(
                        radioLoader = { emptyList() },
                        artistReleaseLoader = { emptyList() },
                        nowMs = { now },
                        timeZone = { TimeZone.UTC },
                        albumReleaseLoader = { requestedArtistId, year ->
                            if (requestedArtistId == artistId && year == 2026) {
                                listOf(
                                    albumRelease(
                                        album(
                                            id = "personalized-album",
                                            title = "Personalized Album",
                                            artistId = artistId,
                                            artistName = "Seed Artist",
                                            isNew = true,
                                        ),
                                        artistId = artistId,
                                        releaseYear = 2026,
                                        isExplicitlyNew = true,
                                    ),
                                )
                            } else {
                                emptyList()
                            }
                        },
                    )

                val bundle = engine.load(database)

                assertTrue(bundle.hasEnoughData)
                assertEquals(listOf("personalized-album"), bundle.newReleases.map { it.id })
                assertEquals(bundle.newReleases, engine.loadNewReleases(database))
            }
        }
}
