package com.metrolist.shared.playlistimport

import com.metrolist.shared.model.AlbumTiny
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.MUSIC_VIDEO_TYPE_LIVE
import com.metrolist.shared.model.MUSIC_VIDEO_TYPE_OMV
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playlistimport.PlaylistImportManager.CsvTrack
import com.metrolist.shared.youtube.playback.PlaybackNetworkState
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class TrackMatchScorerTest {
    private fun song(
        id: String,
        title: String,
        artists: List<String>,
        album: String? = null,
        duration: Long? = null,
        isExplicit: Boolean = false,
        musicVideoType: String? = null,
        trackNumber: Int? = null,
    ): SongItem =
        SongItem(
            id = id,
            title = title,
            thumbnail = null,
            artists = artists.mapIndexed { index, name -> ArtistTiny("ar-$index", name) },
            album = album?.let { AlbumTiny("al-$id", it) },
            duration = duration,
            isExplicit = isExplicit,
            musicVideoType = musicVideoType,
            trackNumber = trackNumber,
        )

    @Test
    fun normalizeFoldHandlesSpanishEuropeanDiacriticsNfdVsNfcAndFullwidthCjk() {
        assertEquals("cancion", TrackMatchScorer.normalizeFold("Canción"))
        assertEquals("rosalia", TrackMatchScorer.normalizeFold("Rosalía"))
        assertEquals("jose jose", TrackMatchScorer.normalizeFold("José José"))
        assertEquals("maneskin", TrackMatchScorer.normalizeFold("Måneskin"))
        assertEquals("beyonce", TrackMatchScorer.normalizeFold("Beyoncé"))
        assertEquals("weiss", TrackMatchScorer.normalizeFold("Weiß"))
        assertEquals("lodz", TrackMatchScorer.normalizeFold("Łódź"))
        assertEquals("oresund", TrackMatchScorer.normalizeFold("Øresund"))

        val nfc = "Beyonc\u00E9"
        val nfd = "Beyonce\u0301"
        assertEquals(TrackMatchScorer.normalizeFold(nfc), TrackMatchScorer.normalizeFold(nfd))

        val spanishNfc = "Canci\u00F3n Rosal\u00EDa"
        val spanishNfd = "Cancio\u0301n Rosali\u0301a"
        assertEquals(TrackMatchScorer.normalizeFold(spanishNfc), TrackMatchScorer.normalizeFold(spanishNfd))

        assertEquals("abc123", TrackMatchScorer.normalizeFold("ＡＢＣ１２３"))
        assertEquals("新時代", TrackMatchScorer.cleanSearchTitle("新時代（feat. Ado）【Official Video】"))
        assertEquals("Despacito", TrackMatchScorer.cleanSearchTitle("Despacito (con Daddy Yankee) [Official Music Video]"))
        assertEquals("Bohemian Rhapsody", TrackMatchScorer.cleanSearchTitle("Bohemian Rhapsody - 2011 Remaster (Deluxe Edition)"))
        assertEquals("Hotel California (Live on MTV)", TrackMatchScorer.cleanSearchTitle("Hotel California (Live on MTV)"))
        assertEquals("Creep - Acoustic", TrackMatchScorer.cleanSearchTitle("Creep - Acoustic"))
    }

    @Test
    fun matchesSpanishAndEuropeanDiacriticTracksAcrossNfdAndNfc() {
        val candidate =
            song(
                id = "yt-rosalia",
                title = "SAOKO",
                artists = listOf("ROSALÍA"),
                album = "MOTOMAMI",
                duration = 137L,
            )
        val score =
            TrackMatchScorer.scoreCandidate(
                title = "Saoko",
                artist = "Rosali\u0301a",
                album = "Motomami",
                durationSeconds = 137L,
                trackNumber = null,
                explicit = null,
                candidate = candidate,
            )
        assertTrue("Expected high confidence score, got $score", score >= TrackMatchScorer.HIGH_CONFIDENCE_THRESHOLD)

        val joseCandidate =
            song(
                id = "yt-jose",
                title = "El Triste",
                artists = listOf("José José"),
                duration = 255L,
            )
        val joseMatch =
            TrackMatchScorer.bestScoredMatch(
                track = CsvTrack("El Triste - 2011 Remaster", "Jose Jose", null, durationSeconds = 256L),
                candidates = listOf(joseCandidate),
            )
        assertEquals("yt-jose", joseMatch?.first?.id)
    }

    @Test
    fun handlesShortCjkTitlesCyrillicTransliteratedArtistsAndSpecialArtistNames() {
        val homuraCandidate = song("yt-homura", "炎", listOf("LiSA"), duration = 275L)
        val homuraMatch =
            TrackMatchScorer.bestScoredMatch(
                track = CsvTrack("炎", "LiSA", null, durationSeconds = 275L),
                candidates = listOf(homuraCandidate),
            )
        assertEquals("yt-homura", homuraMatch?.first?.id)

        val gurengeCandidate = song("yt-gurenge", "紅蓮華", listOf("LiSA"), duration = 237L)
        val gurengeMatch =
            TrackMatchScorer.bestScoredMatch(
                track = CsvTrack("紅蓮華 (Gurenge)", "LiSA", null, durationSeconds = 238L),
                candidates = listOf(gurengeCandidate),
            )
        assertEquals("yt-gurenge", gurengeMatch?.first?.id)

        val kenshiCandidate = song("yt-lemon", "Lemon", listOf("米津玄師"), duration = 255L)
        val kenshiMatch =
            TrackMatchScorer.bestScoredMatch(
                track = CsvTrack("Lemon", "Kenshi Yonezu", null, durationSeconds = 256L),
                candidates = listOf(kenshiCandidate),
            )
        assertEquals("yt-lemon", kenshiMatch?.first?.id)

        val kinoCandidate = song("yt-kino", "Группа крови", listOf("Кино"), duration = 285L)
        val kinoMatch =
            TrackMatchScorer.bestScoredMatch(
                track = CsvTrack("Группа крови", "Kino", null, durationSeconds = 284L),
                candidates = listOf(kinoCandidate),
            )
        assertEquals("yt-kino", kinoMatch?.first?.id)

        assertEquals("Lil Nas X", TrackMatchScorer.primaryArtist("Lil Nas X, Jack Harlow"))
        assertEquals("Static-X", TrackMatchScorer.primaryArtist("Static-X"))
        assertEquals("AC/DC", TrackMatchScorer.primaryArtist("AC/DC"))
        assertEquals("BTS", TrackMatchScorer.primaryArtist("BTS - Topic"))
        assertEquals("Ado", TrackMatchScorer.primaryArtist("Ado Official"))
        assertEquals("U2", TrackMatchScorer.primaryArtist("U2VEVO"))

        val lilNasCandidate = song("yt-lilnas", "INDUSTRY BABY", listOf("Lil Nas X", "Jack Harlow"), duration = 212L)
        val lilNasMatch =
            TrackMatchScorer.bestScoredMatch(
                track = CsvTrack("INDUSTRY BABY (feat. Jack Harlow)", "Lil Nas X", null, durationSeconds = 212L),
                candidates = listOf(lilNasCandidate),
            )
        assertEquals("yt-lilnas", lilNasMatch?.first?.id)

        val beatlesCandidate = song("yt-beatles", "Hey Jude", listOf("Beatles"), duration = 431L)
        val beatlesMatch =
            TrackMatchScorer.bestScoredMatch(
                track = CsvTrack("Hey Jude", "The Beatles", null, durationSeconds = 430L),
                candidates = listOf(beatlesCandidate),
            )
        assertEquals("yt-beatles", beatlesMatch?.first?.id)
    }

    @Test
    fun penalizesKaraokeSpedUpCoverLiveAndPrefersAtvOverOfficialVideo() {
        val track =
            CsvTrack(
                title = "Bohemian Rhapsody",
                artist = "Queen",
                videoId = null,
                album = "A Night at the Opera",
                durationSeconds = 354L,
            )
        val studioAtv = song("yt-atv", "Bohemian Rhapsody", listOf("Queen"), album = "A Night at the Opera", duration = 354L)
        val officialVideo =
            song(
                id = "yt-omv",
                title = "Queen - Bohemian Rhapsody (Official Video)",
                artists = listOf("Queen"),
                duration = 359L,
                musicVideoType = MUSIC_VIDEO_TYPE_OMV,
            )
        val karaoke = song("yt-karaoke", "Bohemian Rhapsody (Karaoke Version)", listOf("Queen"), duration = 354L)
        val spedUp = song("yt-sped", "Bohemian Rhapsody (Sped Up)", listOf("Queen"), duration = 290L)
        val cover = song("yt-cover", "Bohemian Rhapsody (Piano Cover)", listOf("Cover Band"), duration = 354L)
        val live =
            song(
                id = "yt-live",
                title = "Bohemian Rhapsody (Live at Wembley)",
                artists = listOf("Queen"),
                duration = 365L,
                musicVideoType = MUSIC_VIDEO_TYPE_LIVE,
            )

        val atvScore = TrackMatchScorer.scoreCandidate(track, studioAtv)
        val videoScore = TrackMatchScorer.scoreCandidate(track, officialVideo)
        val karaokeScore = TrackMatchScorer.scoreCandidate(track, karaoke)
        val spedUpScore = TrackMatchScorer.scoreCandidate(track, spedUp)
        val coverScore = TrackMatchScorer.scoreCandidate(track, cover)
        val liveScore = TrackMatchScorer.scoreCandidate(track, live)

        assertTrue("ATV ($atvScore) must beat Official Video ($videoScore)", atvScore > videoScore)
        assertTrue("Karaoke ($karaokeScore) should be below accept threshold", karaokeScore < TrackMatchScorer.ACCEPT_THRESHOLD)
        assertTrue("Sped up ($spedUpScore) should be below accept threshold", spedUpScore < TrackMatchScorer.ACCEPT_THRESHOLD)
        assertTrue("Cover ($coverScore) should be below accept threshold", coverScore < TrackMatchScorer.ACCEPT_THRESHOLD)
        assertTrue("Live ($liveScore) should be heavily penalized below studio ($atvScore)", liveScore < atvScore - 20)

        val winner =
            TrackMatchScorer.bestScoredMatch(
                track = track,
                candidates = listOf(karaoke, spedUp, cover, live, officialVideo, studioAtv),
            )
        assertEquals("yt-atv", winner?.first?.id)

        // Word-boundary check: "Alive" and "Undercover" must not trigger live/cover penalties.
        val aliveCandidate = song("yt-alive", "Alive", listOf("Pearl Jam"), duration = 341L)
        val aliveScore =
            TrackMatchScorer.scoreCandidate(
                track = CsvTrack("Alive", "Pearl Jam", null, durationSeconds = 341L),
                candidate = aliveCandidate,
            )
        assertTrue("Word 'Alive' must not incur live penalty, got $aliveScore", aliveScore >= 90)
    }

    @Test
    fun symbolOnlyTitlesNeverMatchViaEmptyContainsBug() {
        assertEquals("", TrackMatchScorer.normalizeFold("!!! --- ???"))
        val normalCandidate = song("yt-any", "Normal Song", listOf("Any Artist"), duration = 200L)
        val symbolTrack = CsvTrack("!!!", "Any Artist", null, durationSeconds = 200L)

        assertEquals(0, TrackMatchScorer.scoreCandidate(symbolTrack, normalCandidate))
        assertNull(TrackMatchScorer.bestScoredMatch(symbolTrack, listOf(normalCandidate)))

        val symbolCandidate = song("yt-sym", "---", listOf("Any Artist"), duration = 200L)
        val normalTrack = CsvTrack("Normal Song", "Any Artist", null, durationSeconds = 200L)
        assertEquals(0, TrackMatchScorer.scoreCandidate(normalTrack, symbolCandidate))
    }

    @Test
    fun buildSearchQueriesIncludesSecondArtistForShortTitlesAndAlbumFallback() {
        val shortQueries =
            TrackMatchScorer.buildSearchQueries(
                title = "Stay (Explicit)",
                artist = "The Kid LAROI, Justin Bieber",
                album = "F*CK LOVE 3 (Deluxe Edition)",
            )
        assertEquals(
            listOf(
                "Stay The Kid LAROI Justin Bieber",
                "Stay The Kid LAROI F*CK LOVE 3",
            ),
            shortQueries,
        )

        val sameAlbumQueries =
            TrackMatchScorer.buildSearchQueries(
                title = "Bad Guy",
                artist = "Billie Eilish",
                album = "Bad Guy",
            )
        assertEquals(listOf("Bad Guy Billie Eilish"), sameAlbumQueries)
    }

    @Test
    fun rateLimitControllerWaitsForNetworkWithoutFailing() =
        runBlocking {
            val clock = AtomicLong(1_000L)
            val connected = AtomicBoolean(false)
            val cooldownReports = mutableListOf<Long>()
            val pollCount = AtomicInteger(0)

            val controller =
                ImportRateLimitController(
                    nowMs = { clock.get() },
                    delayMs = { ms ->
                        clock.addAndGet(ms)
                        if (pollCount.incrementAndGet() >= 2) {
                            connected.set(true)
                        }
                    },
                    isNetworkConnected = { connected.get() },
                )

            val result =
                controller.execute(
                    onCooldown = { resumeAt -> cooldownReports += resumeAt },
                ) {
                    "resolved-after-network-restored"
                }

            assertEquals("resolved-after-network-restored", result)
            assertTrue("Expected cooldown report while offline", cooldownReports.isNotEmpty())
            assertEquals(ImportRateLimitController.CircuitState.CLOSED, controller.currentState)
        }

    @Test
    fun rateLimitControllerWaitsOnPlaybackNetworkStateStoreUntilConnected() =
        runBlocking {
            PlaybackNetworkStateStore.publish(PlaybackNetworkState(scope = "test", connected = false))
            try {
                val controller = ImportRateLimitController(delayMs = {})
                val restoreJob =
                    launch {
                        delay(40)
                        PlaybackNetworkStateStore.publish(PlaybackNetworkState(scope = "test", connected = true))
                    }
                val result =
                    withTimeout(2_000) {
                        controller.execute { "online-ok" }
                    }
                restoreJob.join()
                assertEquals("online-ok", result)
            } finally {
                PlaybackNetworkStateStore.publish(PlaybackNetworkState(scope = "", connected = true))
            }
        }

    @Test
    fun rateLimitControllerReleasesSlotsAndCanaryUnderNonCancellableOnCancellation() =
        runBlocking {
            val clock = AtomicLong(10_000L)
            val controller =
                ImportRateLimitController(
                    nowMs = { clock.get() },
                    delayMs = { ms -> clock.addAndGet(ms) },
                    jitterMs = { from, _ -> from },
                    isNetworkConnected = { true },
                )

            // Saturate all initial concurrency slots and cancel all coroutines mid-flight.
            val initialSlots = ImportRateLimitController.INITIAL_CONCURRENCY
            val entered = List(initialSlots) { CompletableDeferred<Unit>() }
            val jobs =
                List(initialSlots) { index ->
                    launch {
                        controller.execute {
                            entered[index].complete(Unit)
                            CompletableDeferred<Unit>().await()
                        }
                    }
                }
            withTimeout(2_000) {
                entered.awaitAll()
            }
            jobs.forEach { it.cancelAndJoin() }

            // All slots must be released; a new batch of concurrent requests must complete without livelock.
            val results =
                withTimeout(2_000) {
                    List(initialSlots) { index ->
                        async {
                            controller.execute { "ok-$index" }
                        }
                    }.awaitAll()
                }
            assertEquals(List(initialSlots) { "ok-$it" }, results)

            // Trigger OPEN, cancel the HALF_OPEN canary mid-flight, and verify the next request recovers cleanly.
            val canaryEntered = CompletableDeferred<Unit>()
            val rotations = AtomicInteger(0)
            val failingJob =
                launch {
                    val attempts = AtomicInteger(0)
                    controller.execute(
                        onRotateSession = { rotations.incrementAndGet() },
                    ) {
                        if (attempts.incrementAndGet() == 1) {
                            throw IOException("HTTP 429 Too Many Requests")
                        }
                        canaryEntered.complete(Unit)
                        CompletableDeferred<Unit>().await()
                    }
                }
            withTimeout(2_000) {
                canaryEntered.await()
            }
            failingJob.cancelAndJoin()

            val recovered =
                withTimeout(2_000) {
                    controller.execute(
                        onRotateSession = { rotations.incrementAndGet() },
                    ) {
                        "canary-recovered"
                    }
                }
            assertEquals("canary-recovered", recovered)
            assertEquals(0, rotations.get())
            assertEquals(ImportRateLimitController.MIN_CONCURRENCY, controller.currentConcurrency)
            assertEquals(ImportRateLimitController.CircuitState.CLOSED, controller.currentState)
        }

    @Test
    fun rateLimitControllerCutsRateOnBlockAndStaysCappedInSameSession() =
        runBlocking {
            val clock = AtomicLong(1_000_000L)
            val controller =
                ImportRateLimitController(
                    nowMs = { clock.get() },
                    delayMs = { ms -> clock.addAndGet(ms) },
                    jitterMs = { _, _ -> 0L },
                    isNetworkConnected = { true },
                )

            val initialRate = controller.currentRatePerSecond
            val failure =
                runCatching {
                    controller.execute(priority = ImportPriority.MANUAL, maxAttempts = 1) {
                        throw IllegalStateException("HTTP 403 Forbidden")
                    }
                }.exceptionOrNull()
            assertTrue(failure != null)
            assertTrue("Rate should drop immediately on 403", controller.currentRatePerSecond < initialRate)
            assertEquals(ImportRateLimitController.MIN_CONCURRENCY, controller.currentConcurrency)
            assertEquals(ImportRateLimitController.CircuitState.OPEN, controller.currentState)
            assertTrue(controller.isLockedAfterBlock)

            assertEquals("recovered", controller.execute { "recovered" })
            assertEquals(ImportRateLimitController.CircuitState.CLOSED, controller.currentState)
            assertTrue(
                controller.currentRatePerSecond <= ImportRateLimitController.POST_BLOCK_MAX_RATE_PER_SEC + 1e-9,
            )

            repeat(ImportRateLimitController.RAMP_SUCCESS_THRESHOLD * 3) {
                assertEquals("ok", controller.execute { "ok" })
            }
            assertTrue(
                "Rate must stay capped after a block in the same session, got ${controller.currentRatePerSecond}",
                controller.currentRatePerSecond <= ImportRateLimitController.POST_BLOCK_MAX_RATE_PER_SEC + 1e-9,
            )
            assertEquals(ImportRateLimitController.MIN_CONCURRENCY, controller.currentConcurrency)
        }

    @Test
    fun transientErrorClassifierDetectsHttpCodesNetworkUnavailableAndNestedCauses() {
        val controller = ImportRateLimitController()

        assertTrue(controller.isTransientOrThrottleError(RuntimeException("HTTP 429 Too Many Requests")))
        assertTrue(controller.isTransientOrThrottleError(RuntimeException("403 Forbidden")))
        assertTrue(controller.isTransientOrThrottleError(RuntimeException("503 Service Unavailable")))
        assertTrue(controller.isTransientOrThrottleError(RuntimeException("502 Bad Gateway")))
        assertTrue(controller.isTransientOrThrottleError(RuntimeException("500 Internal Server Error")))
        assertTrue(controller.isTransientOrThrottleError(RuntimeException("504 Gateway Timeout")))
        assertTrue(controller.isTransientOrThrottleError(RuntimeException("408 Request Timeout")))
        assertTrue(controller.isTransientOrThrottleError(RuntimeException("Network unavailable")))
        assertTrue(controller.isTransientOrThrottleError(RuntimeException("RESOURCE_EXHAUSTED quota exceeded")))
        assertTrue(controller.isTransientOrThrottleError(RuntimeException("Unexpected JSON token, got HTML page")))

        // Deeply nested cause chain (depth 6) must still be detected.
        var nested: Throwable = IOException("Connection reset by peer")
        repeat(6) { level ->
            nested = IllegalStateException("Wrapper $level", nested)
        }
        assertTrue(controller.isTransientOrThrottleError(nested))

        assertFalse(controller.isTransientOrThrottleError(IllegalArgumentException("Malformed track entry")))
        assertFalse(controller.isTransientOrThrottleError(CancellationException("User cancelled")))
    }

    @Test
    fun songMatchEnginePrefersRequestedRemixOverOriginalAndFlagsOriginalAlone() {
        val track =
            CsvTrack(
                title = "Despacito - Remix",
                artist = "Luis Fonsi, Daddy Yankee, Justin Bieber",
                videoId = null,
                durationSeconds = 228L,
            )
        val remix =
            song(
                id = "FdMG84qN_98",
                title = "Despacito - Remix",
                artists = listOf("Luis Fonsi", "Daddy Yankee", "Justin Bieber"),
                duration = 231L,
            )
        val original =
            song(
                id = "FXovf5dsRTw",
                title = "Despacito",
                artists = listOf("Luis Fonsi", "Daddy Yankee"),
                duration = 282L,
            )
        val both =
            SongMatchEngine.evaluate(
                track.toMatchSource(),
                listOf(remix, original).map { SongMatchEngine.Candidate(it) },
            )
        assertEquals(SongMatchEngine.Confidence.SURE, both?.confidence)
        assertEquals("FdMG84qN_98", both?.candidate?.song?.id)

        val onlyOriginal =
            SongMatchEngine.evaluate(
                track.toMatchSource(),
                listOf(SongMatchEngine.Candidate(original)),
            )
        assertEquals(SongMatchEngine.Confidence.OTHER_VERSION, onlyOriginal?.confidence)
        assertEquals("FXovf5dsRTw", onlyOriginal?.candidate?.song?.id)
    }

    @Test
    fun songMatchEngineDistinguishesTwiceJapaneseVersionFromKoreanSignal() {
        val track =
            CsvTrack(
                title = "SIGNAL (Japanese ver.)",
                artist = "TWICE",
                videoId = null,
                durationSeconds = 194L,
            )
        val korean = song("yt-signal-kr", "SIGNAL", listOf("TWICE"), duration = 190L)
        val japanese = song("yt-signal-jp", "SIGNAL (Japanese ver.)", listOf("TWICE"), duration = 194L)

        val onlyKorean =
            SongMatchEngine.evaluate(
                track.toMatchSource(),
                listOf(SongMatchEngine.Candidate(korean)),
            )
        assertEquals(SongMatchEngine.Confidence.OTHER_VERSION, onlyKorean?.confidence)
        assertEquals("yt-signal-kr", onlyKorean?.candidate?.song?.id)

        val withJapanese =
            SongMatchEngine.evaluate(
                track.toMatchSource(),
                listOf(korean, japanese).map { SongMatchEngine.Candidate(it) },
            )
        assertEquals(SongMatchEngine.Confidence.SURE, withJapanese?.confidence)
        assertEquals("yt-signal-jp", withJapanese?.candidate?.song?.id)
    }

    @Test
    fun songMatchEngineUsesPooledTranslatedTitleToResolveSpringDay() {
        val track = CsvTrack("봄날", "BTS", null, durationSeconds = 274L)
        val plain = song("yt-spring-day", "Spring Day", listOf("BTS"), duration = 266L)
        val translated = song("yt-spring-day-bomnal", "Spring Day (봄날)", listOf("BTS"), duration = 274L)

        val plainOnly =
            SongMatchEngine.evaluate(
                track.toMatchSource(),
                listOf(SongMatchEngine.Candidate(plain)),
            )
        assertNull(plainOnly)

        val pooled =
            SongMatchEngine.evaluate(
                track.toMatchSource(),
                listOf(plain, translated).map { SongMatchEngine.Candidate(it) },
            )
        assertEquals(SongMatchEngine.Confidence.SURE, pooled?.confidence)
        assertEquals("yt-spring-day-bomnal", pooled?.candidate?.song?.id)
    }

    @Test
    fun songMatchEngineRejectsLiveWhenStudioRequestedAndAcceptsLiveRequest() {
        val studioRequest = CsvTrack("Bohemian Rhapsody", "Queen", null, durationSeconds = 354L)
        val live =
            song(
                id = "yt-live",
                title = "Bohemian Rhapsody (Live at Wembley)",
                artists = listOf("Queen"),
                duration = 365L,
            )
        val studio = song("yt-studio", "Bohemian Rhapsody", listOf("Queen"), duration = 354L)

        val onlyLive =
            SongMatchEngine.evaluate(
                studioRequest.toMatchSource(),
                listOf(SongMatchEngine.Candidate(live)),
            )
        assertEquals(SongMatchEngine.Confidence.OTHER_VERSION, onlyLive?.confidence)
        assertEquals("yt-live", onlyLive?.candidate?.song?.id)

        val liveRequest = CsvTrack("Bohemian Rhapsody (Live at Wembley)", "Queen", null, durationSeconds = 365L)
        val liveResolved =
            SongMatchEngine.evaluate(
                liveRequest.toMatchSource(),
                listOf(studio, live).map { SongMatchEngine.Candidate(it) },
            )
        assertEquals(SongMatchEngine.Confidence.SURE, liveResolved?.confidence)
        assertEquals("yt-live", liveResolved?.candidate?.song?.id)
    }

    @Test
    fun songMatchEnginePrefersOfficialLevitatingRemixOverCoverArtist() {
        val track =
            CsvTrack(
                title = "Levitating [The Blessed Madonna Remix] [Mixed]",
                artist = "Dua Lipa, Madonna, Missy Elliott, The Blessed Madonna",
                videoId = null,
                durationSeconds = 235L,
            )
        val official =
            song(
                id = "yt-levitating-official",
                title = "Levitating [The Blessed Madonna Remix] [Mixed]",
                artists = listOf("Dua Lipa", "Madonna", "Missy Elliott", "The Blessed Madonna"),
                duration = 235L,
            )
        val cover =
            song(
                id = "yt-levitating-cover",
                title = "Levitating [The Blessed Madonna Remix] [Mixed]",
                artists = listOf("CHVRT H!TS"),
                duration = 235L,
            )
        val match =
            SongMatchEngine.evaluate(
                track.toMatchSource(),
                listOf(official, cover).map { SongMatchEngine.Candidate(it) },
            )
        assertEquals(SongMatchEngine.Confidence.SURE, match?.confidence)
        assertEquals("yt-levitating-official", match?.candidate?.song?.id)
    }
}
