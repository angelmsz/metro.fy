package com.metrolist.android.ui.metrofy

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.metrolist.android.playback.LocalPlayerConnection
import com.metrolist.android.playback.PlayerConnection
import com.metrolist.android.playback.buildMediaSource
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.import_preview_listen
import com.metrolist.shared.generated.resources.import_preview_play
import com.metrolist.shared.generated.resources.import_preview_stop
import com.metrolist.shared.generated.resources.import_preview_stop_short
import com.metrolist.shared.generated.resources.import_preview_unavailable
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.SeekableMediaSource
import com.metrolist.shared.playback.ffmpeg.SabrInputStream
import com.metrolist.shared.state.GlobalYouTube
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.metrofy.MetrofyColors
import com.metrolist.shared.youtube.playback.PlaybackResource
import com.metrolist.shared.youtube.playback.StreamResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

internal const val PREVIEW_DURATION_MS = 25_000L
private const val PROGRESS_UPDATE_INTERVAL_MS = 150L
private const val PREVIEW_START_PERCENT = 38L
private const val PREVIEW_START_MIN_SONG_MS = PREVIEW_DURATION_MS + 10_000L

internal fun computePreviewStartMs(durationMs: Long?): Long {
    if (durationMs == null || durationMs <= PREVIEW_START_MIN_SONG_MS) return 0L
    val target = (durationMs * PREVIEW_START_PERCENT) / 100L
    val maxStart = (durationMs - PREVIEW_DURATION_MS).coerceAtLeast(0L)
    return target.coerceIn(0L, maxStart)
}

@Composable
fun rememberMetrofyTrackPreviewPlayer(): MetrofyTrackPreviewPlayer {
    val appContext = LocalContext.current.applicationContext
    val streamResolver = koinInject<StreamResolver>()
    val connectionState = rememberUpdatedState(LocalPlayerConnection.current)
    val unavailableText = rememberUpdatedState(stringResource(Res.string.import_preview_unavailable))
    val controller =
        remember(appContext, streamResolver) {
            MetrofyTrackPreviewPlayer(
                appContext = appContext,
                streamResolver = streamResolver,
                currentPlayerConnection = { connectionState.value },
                showUnavailableMessage = {
                    Toast.makeText(appContext, unavailableText.value, Toast.LENGTH_SHORT).show()
                },
            )
        }
    DisposableEffect(controller) {
        onDispose { controller.release() }
    }
    return controller
}

class MetrofyTrackPreviewPlayer internal constructor(
    private val appContext: Context,
    private val streamResolver: StreamResolver,
    private val currentPlayerConnection: () -> PlayerConnection?,
    private val showUnavailableMessage: () -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioSourceLock = Any()
    private var exoPlayer: ExoPlayer? = null
    private var pendingJob: Job? = null
    private var progressJob: Job? = null
    private var activeAudioSource: SeekableMediaSource? = null
    private var previewStartMs: Long = 0L
    private var pendingDeferredStartSeek: Boolean = false
    private var seekFallbackToZeroApplied: Boolean = false
    private var playbackStartedAtSeekPosition: Boolean = false

    @Volatile
    private var playbackGeneration: Long = 0L

    @Volatile
    private var released = false

    var activeKey by mutableStateOf<String?>(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var progress by mutableStateOf(0f)
        private set

    fun toggleSongPreview(
        key: String,
        song: SongItem,
    ) {
        if (released) return
        if (activeKey == key) {
            stop()
            return
        }
        stop()
        activeKey = key
        isLoading = true
        pendingJob =
            scope.launch {
                val resource = resolvePreviewResource(song)
                if (released || activeKey != key) return@launch
                if (resource == null) {
                    failPreview()
                    return@launch
                }
                playResolvedPreview(
                    key = key,
                    resource = resource,
                    knownDurationMs = song.duration?.takeIf { it > 0L }?.times(1000L),
                )
            }
    }

    fun toggleTrackPreview(
        key: String,
        resolveSong: suspend () -> SongItem?,
    ) {
        if (released) return
        if (activeKey == key) {
            stop()
            return
        }
        stop()
        activeKey = key
        isLoading = true
        pendingJob =
            scope.launch {
                val song =
                    try {
                        withContext(Dispatchers.IO) { resolveSong() }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    }
                if (released || activeKey != key) return@launch
                if (song == null) {
                    failPreview()
                    return@launch
                }
                val resource = resolvePreviewResource(song)
                if (released || activeKey != key) return@launch
                if (resource == null) {
                    failPreview()
                    return@launch
                }
                playResolvedPreview(
                    key = key,
                    resource = resource,
                    knownDurationMs = song.duration?.takeIf { it > 0L }?.times(1000L),
                )
            }
    }

    fun stop() {
        synchronized(audioSourceLock) { playbackGeneration += 1 }
        pendingJob?.cancel()
        pendingJob = null
        progressJob?.cancel()
        progressJob = null
        stopPlayerAndCloseSource()
        activeKey = null
        isLoading = false
        isPlaying = false
        progress = 0f
        previewStartMs = 0L
        pendingDeferredStartSeek = false
        seekFallbackToZeroApplied = false
        playbackStartedAtSeekPosition = false
    }

    fun release() {
        if (released) return
        released = true
        synchronized(audioSourceLock) { playbackGeneration += 1 }
        stop()
        exoPlayer?.release()
        exoPlayer = null
        scope.cancel()
    }

    private suspend fun resolvePreviewResource(song: SongItem): PlaybackResource? =
        try {
            withContext(Dispatchers.IO) {
                streamResolver.resolve(
                    videoId = song.id,
                    audioQuality = AudioQuality.LOW,
                    sourceSong = song,
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }

    private fun playResolvedPreview(
        key: String,
        resource: PlaybackResource,
        knownDurationMs: Long?,
    ) {
        if (released || activeKey != key) return
        try {
            val player = ensurePlayer()
            val expectedGeneration =
                synchronized(audioSourceLock) {
                    playbackGeneration += 1
                    playbackGeneration
                }
            stopPlayerAndCloseSource()
            val audioOnlyResource = resource.copy(videoUrl = null, sabrVideoBootstrap = null)
            val mediaSource =
                buildMediaSource(
                    context = appContext,
                    resource = audioOnlyResource,
                    httpClient = GlobalYouTube.client,
                    onAudioSourceOpened = { source ->
                        var closeIncoming = false
                        var previousSource: SeekableMediaSource? = null
                        synchronized(audioSourceLock) {
                            if (released || playbackGeneration != expectedGeneration) {
                                closeIncoming = true
                            } else if (activeAudioSource !== source) {
                                previousSource = activeAudioSource
                                activeAudioSource = source
                            }
                        }
                        if (closeIncoming) {
                            runCatching { source.closePlaybackSource() }
                        } else {
                            previousSource?.let { previous ->
                                runCatching { previous.closePlaybackSource() }
                            }
                        }
                    },
                )
            val isCurrent =
                synchronized(audioSourceLock) {
                    !released && playbackGeneration == expectedGeneration
                }
            if (!isCurrent || activeKey != key) return
            pauseMainPlayerIfNeeded()
            seekFallbackToZeroApplied = false
            playbackStartedAtSeekPosition = false
            val startMs = computePreviewStartMs(knownDurationMs)
            previewStartMs = startMs
            pendingDeferredStartSeek = knownDurationMs == null || knownDurationMs <= 0L
            player.setMediaSource(mediaSource)
            if (startMs > 0L) {
                runCatching { player.seekTo(startMs) }.onFailure { previewStartMs = 0L }
            }
            player.prepare()
            player.playWhenReady = true
            isLoading = false
            isPlaying = true
            progress = 0f
            startProgressUpdates(key)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failPreview()
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }
        val player =
            ExoPlayer
                .Builder(appContext)
                .setAudioAttributes(
                    AudioAttributes
                        .Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    // handleAudioFocus =
                    true,
                ).build()
        player.addListener(
            object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    if (released || activeKey == null) return
                    if (previewStartMs > 0L && !seekFallbackToZeroApplied && !playbackStartedAtSeekPosition) {
                        seekFallbackToZeroApplied = true
                        previewStartMs = 0L
                        pendingDeferredStartSeek = false
                        runCatching {
                            player.seekTo(0L)
                            player.prepare()
                            player.playWhenReady = true
                        }.onFailure { failPreview() }
                    } else {
                        failPreview()
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        if (pendingDeferredStartSeek && previewStartMs == 0L) {
                            val realDuration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                            pendingDeferredStartSeek = false
                            val startMs = computePreviewStartMs(realDuration)
                            if (startMs > 0L) {
                                previewStartMs = startMs
                                runCatching { player.seekTo(startMs) }.onFailure { previewStartMs = 0L }
                            } else {
                                playbackStartedAtSeekPosition = true
                            }
                        } else if (previewStartMs == 0L || player.currentPosition >= previewStartMs - 1_500L) {
                            playbackStartedAtSeekPosition = true
                        }
                    }
                    if (playbackState == Player.STATE_ENDED && !released && activeKey != null) {
                        stop()
                    }
                }
            },
        )
        exoPlayer = player
        return player
    }

    private fun pauseMainPlayerIfNeeded() {
        val connection = currentPlayerConnection()
        if (connection?.isPlaying?.value == true) {
            connection.pausePlayback()
        }
    }

    private fun startProgressUpdates(key: String) {
        progressJob?.cancel()
        progressJob =
            scope.launch {
                while (isActive && activeKey == key) {
                    val player = exoPlayer ?: break
                    val elapsedMs = (player.currentPosition - previewStartMs).coerceAtLeast(0L)
                    progress = (elapsedMs.toFloat() / PREVIEW_DURATION_MS.toFloat()).coerceIn(0f, 1f)
                    if (player.playbackState == Player.STATE_ENDED || elapsedMs >= PREVIEW_DURATION_MS) {
                        stop()
                        break
                    }
                    delay(PROGRESS_UPDATE_INTERVAL_MS)
                }
            }
    }

    private fun stopPlayerAndCloseSource() {
        exoPlayer?.let { player ->
            player.stop()
            player.clearMediaItems()
        }
        closeActiveAudioSource()
    }

    private fun closeActiveAudioSource() {
        val source =
            synchronized(audioSourceLock) {
                val current = activeAudioSource
                activeAudioSource = null
                current
            }
        source?.let { runCatching { it.closePlaybackSource() } }
    }

    private fun failPreview() {
        stop()
        showUnavailableMessage()
    }
}

@Composable
fun MetrofyPreviewPlayButton(
    key: String,
    player: MetrofyTrackPreviewPlayer,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconTint: Color = MetrofyColors.TextPrimary,
    accentColor: Color = MetrofyColors.Accent,
    containerColor: Color = MetrofyColors.Elevated,
) {
    val isActive = player.activeKey == key
    val isLoading = isActive && player.isLoading
    val isPlaying = isActive && player.isPlaying
    val description =
        stringResource(
            if (isActive) Res.string.import_preview_stop else Res.string.import_preview_play,
        )
    Box(
        modifier =
            modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(containerColor),
            contentAlignment = Alignment.Center,
        ) {
            when {
                isLoading -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = accentColor,
                        strokeWidth = 2.dp,
                    )
                }

                isPlaying -> {
                    CircularProgressIndicator(
                        progress = { player.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.size(30.dp),
                        color = accentColor,
                        trackColor = iconTint.copy(alpha = 0.2f),
                        strokeWidth = 2.dp,
                    )
                    Icon(
                        imageVector = MetrofyIcons.Pause,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp),
                    )
                }

                else -> {
                    Icon(
                        imageVector = MetrofyIcons.Play,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun MetrofyPreviewListenButton(
    key: String,
    player: MetrofyTrackPreviewPlayer,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isActive = player.activeKey == key
    val isLoading = isActive && player.isLoading
    val isPlaying = isActive && player.isPlaying
    val label =
        stringResource(
            if (isActive) Res.string.import_preview_stop_short else Res.string.import_preview_listen,
        )
    val description =
        stringResource(
            if (isActive) Res.string.import_preview_stop else Res.string.import_preview_play,
        )
    val highlighted = isLoading || isPlaying
    val containerColor = if (highlighted) MetrofyColors.Accent else MetrofyColors.Elevated
    val contentColor = if (highlighted) MetrofyColors.OnAccent else MetrofyColors.TextPrimary
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(50))
                .background(containerColor)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            when {
                isLoading -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = contentColor,
                        strokeWidth = 2.dp,
                    )
                }

                isPlaying -> {
                    Icon(
                        imageVector = MetrofyIcons.Pause,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(16.dp),
                    )
                }

                else -> {
                    Icon(
                        imageVector = MetrofyIcons.Play,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                color = contentColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
        if (isPlaying) {
            Box(modifier = Modifier.matchParentSize()) {
                LinearProgressIndicator(
                    progress = { player.progress.coerceIn(0f, 1f) },
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(2.dp),
                    color = MetrofyColors.OnAccent,
                    trackColor = MetrofyColors.OnAccent.copy(alpha = 0.2f),
                )
            }
        }
    }
}

private fun SeekableMediaSource.closePlaybackSource() {
    if (this is SabrInputStream) closeAsync() else close()
}
