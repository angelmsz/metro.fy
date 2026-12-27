package com.metrolist.shared.ui.metrofy

import com.metrolist.shared.model.SongItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

private fun song(
    id: String,
    isUnavailable: Boolean = false,
    isLocal: Boolean = false,
): SongItem =
    SongItem(
        id = id,
        title = id,
        thumbnail = null,
        artists = emptyList(),
        album = null,
        isUnavailable = isUnavailable,
        isLocal = isLocal,
    )

private fun songState(
    status: TrackDownloadStatus,
    progress: Float? = null,
): TrackDownloadState = TrackDownloadState(status = status, progress = progress)

class MetrofyDownloadStateTest {
    @Test
    fun emptyCollectionIsEmpty() {
        val state =
            computeCollectionDownloadState(
                songs = emptyList(),
                downloadedSongIds = emptySet(),
                activeStates = emptyMap(),
            )

        assertEquals(CollectionDownloadStatus.EMPTY, state.status)
        assertEquals(0, state.totalCount)
        assertEquals(0, state.downloadedCount)
        assertEquals(0f, state.progress)
    }

    @Test
    fun ineligibleSongsOnlyProduceEmptyCollection() {
        val state =
            computeCollectionDownloadState(
                songs =
                    listOf(
                        song("unavailable", isUnavailable = true),
                        song("local", isLocal = true),
                        song(""),
                    ),
                downloadedSongIds = setOf("unavailable", "local"),
                activeStates =
                    mapOf(
                        "unavailable" to songState(TrackDownloadStatus.DOWNLOADING, 0.5f),
                        "local" to songState(TrackDownloadStatus.QUEUED),
                    ),
            )

        assertEquals(CollectionDownloadStatus.EMPTY, state.status)
        assertEquals(0, state.totalCount)
        assertEquals(0, state.downloadedCount)
    }

    @Test
    fun duplicateSongIdsAreCountedOnce() {
        val state =
            computeCollectionDownloadState(
                songs = listOf(song("a"), song("b"), song("a"), song("a")),
                downloadedSongIds = setOf("a"),
                activeStates = emptyMap(),
            )

        assertEquals(CollectionDownloadStatus.PARTIAL, state.status)
        assertEquals(2, state.totalCount)
        assertEquals(1, state.downloadedCount)
    }

    @Test
    fun nothingDownloadedIsNotDownloaded() {
        val state =
            computeCollectionDownloadState(
                songs = listOf(song("a"), song("b"), song("c")),
                downloadedSongIds = emptySet(),
                activeStates = emptyMap(),
            )

        assertEquals(CollectionDownloadStatus.NOT_DOWNLOADED, state.status)
        assertEquals(3, state.totalCount)
        assertEquals(0, state.downloadedCount)
    }

    @Test
    fun partialDownloadIsNotDownloaded() {
        val state =
            computeCollectionDownloadState(
                songs = listOf(song("a"), song("b"), song("c")),
                downloadedSongIds = setOf("a"),
                activeStates = emptyMap(),
            )

        assertEquals(CollectionDownloadStatus.PARTIAL, state.status)
        assertEquals(3, state.totalCount)
        assertEquals(1, state.downloadedCount)
        assertNotEquals(CollectionDownloadStatus.DOWNLOADED, state.status)
    }

    @Test
    fun queuedAndDownloadingTracksReportDownloading() {
        val state =
            computeCollectionDownloadState(
                songs = listOf(song("a"), song("b"), song("c")),
                downloadedSongIds = setOf("a"),
                activeStates =
                    mapOf(
                        "b" to songState(TrackDownloadStatus.QUEUED),
                        "c" to songState(TrackDownloadStatus.DOWNLOADING, 0.4f),
                    ),
            )

        assertEquals(CollectionDownloadStatus.DOWNLOADING, state.status)
        assertEquals(2, state.activeCount)
        assertEquals(0, state.pausedCount)
        assertEquals(0, state.failedCount)
        assertEquals(3, state.totalCount)
        assertEquals(1, state.downloadedCount)
        assertEquals(1f / 3f, state.progress)
    }

    @Test
    fun allDownloadedReportsDownloadedWithFullProgress() {
        val state =
            computeCollectionDownloadState(
                songs = listOf(song("a"), song("b"), song("c")),
                downloadedSongIds = setOf("a", "b", "c"),
                activeStates = emptyMap(),
            )

        assertEquals(CollectionDownloadStatus.DOWNLOADED, state.status)
        assertEquals(3, state.totalCount)
        assertEquals(3, state.downloadedCount)
        assertEquals(1f, state.progress)
    }

    @Test
    fun pausedTracksReportPaused() {
        val state =
            computeCollectionDownloadState(
                songs = listOf(song("a"), song("b"), song("c")),
                downloadedSongIds = setOf("a"),
                activeStates = mapOf("b" to songState(TrackDownloadStatus.PAUSED, 0.2f)),
            )

        assertEquals(CollectionDownloadStatus.PAUSED, state.status)
        assertEquals(1, state.pausedCount)
        assertEquals(0, state.activeCount)
        assertEquals(1, state.downloadedCount)
    }

    @Test
    fun failedTracksReportFailed() {
        val state =
            computeCollectionDownloadState(
                songs = listOf(song("a"), song("b"), song("c")),
                downloadedSongIds = setOf("a"),
                activeStates = mapOf("b" to songState(TrackDownloadStatus.FAILED), "c" to songState(TrackDownloadStatus.FAILED)),
            )

        assertEquals(CollectionDownloadStatus.FAILED, state.status)
        assertEquals(2, state.failedCount)
        assertEquals(0, state.activeCount)
        assertEquals(0, state.pausedCount)
    }

    @Test
    fun downloadingTakesPriorityOverPausedAndFailed() {
        val state =
            computeCollectionDownloadState(
                songs = listOf(song("a"), song("b"), song("c"), song("d")),
                downloadedSongIds = emptySet(),
                activeStates =
                    mapOf(
                        "a" to songState(TrackDownloadStatus.DOWNLOADING, 0.5f),
                        "b" to songState(TrackDownloadStatus.PAUSED),
                        "c" to songState(TrackDownloadStatus.FAILED),
                    ),
            )

        assertEquals(CollectionDownloadStatus.DOWNLOADING, state.status)
        assertEquals(1, state.activeCount)
        assertEquals(1, state.pausedCount)
        assertEquals(1, state.failedCount)
    }

    @Test
    fun pausedTakesPriorityOverFailed() {
        val state =
            computeCollectionDownloadState(
                songs = listOf(song("a"), song("b"), song("c")),
                downloadedSongIds = emptySet(),
                activeStates =
                    mapOf(
                        "a" to songState(TrackDownloadStatus.PAUSED),
                        "b" to songState(TrackDownloadStatus.FAILED),
                    ),
            )

        assertEquals(CollectionDownloadStatus.PAUSED, state.status)
        assertEquals(1, state.pausedCount)
        assertEquals(1, state.failedCount)
    }

    @Test
    fun downloadedIdsOverrideStaleActiveStates() {
        val complete =
            computeCollectionDownloadState(
                songs = listOf(song("a"), song("b")),
                downloadedSongIds = setOf("a", "b"),
                activeStates = mapOf("a" to songState(TrackDownloadStatus.FAILED)),
            )

        assertEquals(CollectionDownloadStatus.DOWNLOADED, complete.status)
        assertEquals(2, complete.downloadedCount)
        assertEquals(0, complete.failedCount)

        val partial =
            computeCollectionDownloadState(
                songs = listOf(song("a"), song("b")),
                downloadedSongIds = setOf("a"),
                activeStates =
                    mapOf(
                        "a" to songState(TrackDownloadStatus.PAUSED),
                        "b" to songState(TrackDownloadStatus.FAILED),
                    ),
            )

        assertEquals(CollectionDownloadStatus.FAILED, partial.status)
        assertEquals(1, partial.downloadedCount)
        assertEquals(0, partial.pausedCount)
        assertEquals(1, partial.failedCount)
    }

    @Test
    fun resolveTrackDownloadStateCoversAllStatuses() {
        val activeStates =
            mapOf(
                "queued" to songState(TrackDownloadStatus.QUEUED),
                "downloading" to songState(TrackDownloadStatus.DOWNLOADING, 0.6f),
                "paused" to songState(TrackDownloadStatus.PAUSED, 0.25f),
                "failed" to songState(TrackDownloadStatus.FAILED),
            )

        assertEquals(
            TrackDownloadState(TrackDownloadStatus.DOWNLOADED, 1f),
            resolveTrackDownloadState("downloaded", setOf("downloaded"), mapOf("downloaded" to songState(TrackDownloadStatus.FAILED))),
        )
        assertEquals(
            TrackDownloadState(TrackDownloadStatus.QUEUED),
            resolveTrackDownloadState("queued", emptySet(), activeStates),
        )
        assertEquals(
            TrackDownloadState(TrackDownloadStatus.DOWNLOADING, 0.6f),
            resolveTrackDownloadState("downloading", emptySet(), activeStates),
        )
        assertEquals(
            TrackDownloadState(TrackDownloadStatus.PAUSED, 0.25f),
            resolveTrackDownloadState("paused", emptySet(), activeStates),
        )
        assertEquals(
            TrackDownloadState(TrackDownloadStatus.FAILED),
            resolveTrackDownloadState("failed", emptySet(), activeStates),
        )
        assertEquals(
            TrackDownloadState(TrackDownloadStatus.NOT_DOWNLOADED),
            resolveTrackDownloadState("missing", emptySet(), activeStates),
        )
        assertEquals(
            TrackDownloadState(TrackDownloadStatus.NOT_DOWNLOADED),
            resolveTrackDownloadState("", setOf(""), activeStates),
        )
    }
}
