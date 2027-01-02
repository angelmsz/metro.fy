package com.metrolist.android.playlistimport

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.metrolist.android.App
import com.metrolist.android.R
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.playlist.PlaylistFolderStore
import com.metrolist.shared.playlistimport.CsvColumnMapping
import com.metrolist.shared.playlistimport.ImportException
import com.metrolist.shared.playlistimport.ImportProgressState
import com.metrolist.shared.playlistimport.ImportSourceType
import com.metrolist.shared.playlistimport.ImportedPlaylistData
import com.metrolist.shared.playlistimport.PendingImportDestinationKind
import com.metrolist.shared.playlistimport.PendingImportPauseReason
import com.metrolist.shared.playlistimport.PendingImportSnapshot
import com.metrolist.shared.playlistimport.PendingImportStore
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.playlistimport.PlaylistImportStatusManager
import com.metrolist.shared.playlistimport.UnifiedPlaylistImporter
import com.metrolist.shared.playlistimport.formatImportRootCause
import com.metrolist.shared.playlistimport.toPendingTrack
import com.metrolist.shared.state.GlobalYouTubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.context.GlobalContext
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.milliseconds

internal enum class PlaylistImportPreparationType {
    IMPORT_DATA,
    ACCOUNT_PLAYLISTS,
    SPOTIFY_PLAYLISTS,
    SPOTIFY_TRACKS,
    APPLE_PLAYLISTS,
    APPLE_TRACKS,
}

internal data class PlaylistImportPreparationResult(
    val requestId: String,
    val type: PlaylistImportPreparationType,
    val result: Result<Any?>,
    val previous: PlaylistImportPreparationResult? = null,
    val csvMapping: CsvColumnMapping? = null,
) {
    fun close() {
        try {
            (result.getOrNull() as? AutoCloseable)?.close()
        } finally {
            previous?.close()
        }
    }
}

internal class PlaylistImportPreparationStore {
    private val _result = MutableStateFlow<PlaylistImportPreparationResult?>(null)
    val result: StateFlow<PlaylistImportPreparationResult?> = _result.asStateFlow()

    @Synchronized
    fun publish(result: PlaylistImportPreparationResult) {
        check(_result.value == null) { "A playlist import result is already waiting" }
        _result.value = result
    }

    fun current(requestId: String): PlaylistImportPreparationResult? = _result.value?.takeIf { it.requestId == requestId }

    @Synchronized
    fun clear(requestId: String? = null) {
        if (requestId == null || _result.value?.requestId == requestId) take()?.close()
    }

    @Synchronized
    fun take(): PlaylistImportPreparationResult? = _result.value.also { _result.value = null }

    @Synchronized
    fun restorePrevious(): Boolean {
        val previous = _result.value?.previous ?: return false
        _result.value = previous
        return true
    }

    @Synchronized
    fun replaceImportData(
        data: ImportedPlaylistData,
        csvMapping: CsvColumnMapping? = null,
    ) {
        val current = checkNotNull(_result.value) { "No playlist import result is waiting" }
        _result.value =
            current.copy(
                type = PlaylistImportPreparationType.IMPORT_DATA,
                result = Result.success(data),
                previous = if (csvMapping == null) current else current.copy(csvMapping = csvMapping),
                csvMapping = null,
            )
    }

    fun hasResult(): Boolean = _result.value != null
}

object AndroidPlaylistImportTransfer {
    private val requestCounter = AtomicLong()
    private val preparationStore = PlaylistImportPreparationStore()
    private var pending: PendingRequest? = null
    private var runningId: String? = null

    internal val preparationResult: StateFlow<PlaylistImportPreparationResult?> = preparationStore.result

    @Synchronized
    fun isRunning(): Boolean = runningId != null || pending != null

    suspend fun <T> runForeground(
        context: Context,
        playlistTitle: String,
        source: String,
        completed: ((T) -> ImportProgressState.Completed)? = null,
        replaceRetainedResult: Boolean = false,
        block: suspend ((ImportProgressState) -> Unit) -> T,
    ): Result<T> {
        val request =
            createRequest(
                context = context,
                playlistTitle = playlistTitle,
                source = source,
                preparationType = null,
                completed = completed,
                replaceRetainedResult = replaceRetainedResult,
                block = block,
            ).getOrElse { return Result.failure(it) }
        startService(context, request)
        @Suppress("UNCHECKED_CAST")
        return request.result.await().map { it as T }
    }

    internal fun <T> prepareForeground(
        context: Context,
        playlistTitle: String,
        source: String,
        type: PlaylistImportPreparationType,
        replaceRetainedResult: Boolean = false,
        block: suspend ((ImportProgressState) -> Unit) -> T,
    ): Result<String> {
        val request =
            createRequest(
                context,
                playlistTitle,
                source,
                type,
                completed = null,
                replaceRetainedResult = replaceRetainedResult,
                block = block,
            ).getOrElse { return Result.failure(it) }
        return startService(context, request).map { request.requestId }
    }

    suspend fun start(
        context: Context,
        manager: PlaylistImportManager,
        data: ImportedPlaylistData,
        title: String,
        destination: PlaylistImportManager.Destination,
    ): Result<ImportProgressState.Completed> =
        runForeground(
            context = context,
            playlistTitle = title,
            source = data.source,
            completed = { it },
        ) { update ->
            UnifiedPlaylistImporter
                .executeImport(
                    manager = manager,
                    title = title,
                    tracks = data.tracks,
                    destination = destination,
                    onStateUpdate = update,
                    provider = data.provider,
                    sourceYouTubePlaylistId = data.sourceYouTubePlaylistId,
                    coverUrl = data.coverUrl,
                    description = data.description,
                    sourceImportId = data.sourceImportId,
                    sourceFolderPath = data.sourceFolderPath,
                    savedAlbums = data.savedAlbums,
                    followedArtists = data.followedArtists,
                    source = data.source,
                ).getOrThrow()
                .also { completed ->
                    completed.playlistId?.let { playlistId ->
                        PlaylistFolderStore.applyImportedFolderPath(playlistId, data.sourceFolderPath)
                    }
                }
        }

    suspend fun resumePending(
        context: Context,
        database: MusicDatabase,
        manager: PlaylistImportManager,
        snapshot: PendingImportSnapshot,
    ): Result<ImportProgressState.Completed> {
        val destination = resolvePendingDestination(database, snapshot)
        val provider =
            snapshot.providerName?.let { name ->
                runCatching { ImportSourceType.valueOf(name) }.getOrNull()
            }
        return runForeground(
            context = context,
            playlistTitle = snapshot.playlistTitle,
            source = snapshot.source,
            completed = { it },
            replaceRetainedResult = true,
        ) { update ->
            UnifiedPlaylistImporter
                .executeImport(
                    manager = manager,
                    title = snapshot.playlistTitle,
                    tracks = snapshot.remainingTracks.map { it.toCsvTrack() },
                    destination = destination,
                    provider = provider,
                    coverUrl = snapshot.coverUrl,
                    description = snapshot.description,
                    sourceImportId = snapshot.sourceImportId,
                    sourceFolderPath = snapshot.sourceFolderPath,
                    source = snapshot.source,
                    existingPendingImportId = snapshot.id,
                    priorTotalSourceTracks = snapshot.totalSourceTracks,
                    priorImportedTracks = snapshot.importedSoFar,
                    priorResolvedTracks = snapshot.resolvedSoFar,
                    onStateUpdate = update,
                ).getOrThrow()
                .also { completed ->
                    if (completed.pendingTracks.isEmpty()) {
                        completed.playlistId?.let { playlistId ->
                            PlaylistFolderStore.applyImportedFolderPath(playlistId, snapshot.sourceFolderPath)
                        }
                    }
                }
        }
    }

    private suspend fun resolvePendingDestination(
        database: MusicDatabase,
        snapshot: PendingImportSnapshot,
    ): PlaylistImportManager.Destination =
        when {
            snapshot.destinationKind == PendingImportDestinationKind.FAVORITES -> {
                PlaylistImportManager.Destination.Favorites
            }

            snapshot.destinationKind == PendingImportDestinationKind.EXISTING ||
                snapshot.destinationKind == PendingImportDestinationKind.LOCAL -> {
                val existing =
                    snapshot.playlistId
                        ?.let { playlistId ->
                            withContext(Dispatchers.IO) {
                                database.dao().findPlaylistEntity(playlistId)
                            }
                        }?.takeIf { it.isEditable }
                existing?.let { PlaylistImportManager.Destination.EXISTING(it) }
                    ?: PlaylistImportManager.Destination.NewLocal
            }

            snapshot.destinationKind == PendingImportDestinationKind.SYNCED -> {
                val existing =
                    snapshot.playlistId
                        ?.let { playlistId ->
                            withContext(Dispatchers.IO) {
                                database.dao().findPlaylistEntity(playlistId)
                            }
                        }?.takeIf { it.isEditable }
                existing?.let { PlaylistImportManager.Destination.EXISTING(it) }
                    ?: PlaylistImportManager.Destination.NewSynced
            }

            else -> {
                PlaylistImportManager.Destination.NewLocal
            }
        }

    internal suspend fun startBatch(
        context: Context,
        manager: PlaylistImportManager,
        playlists: List<ImportedPlaylistData>,
        forceLocal: Boolean = false,
    ): Result<ImportProgressState.Completed> {
        val title = context.resources.getQuantityString(R.plurals.import_playlists, playlists.size)
        return runForeground(context, title, playlists.first().source, completed = { it }) { update ->
            val targetDestination =
                if (!forceLocal && GlobalYouTubeRepository.instance.canManagePlaylists()) {
                    PlaylistImportManager.Destination.NewSynced
                } else {
                    PlaylistImportManager.Destination.NewLocal
                }
            var batchPaused = false
            var batchPauseReason: PendingImportPauseReason? = null
            var batchResumeAtEpochMs = 0L
            val result =
                executePlaylistBatch(playlists, title, update) { data, onStateUpdate ->
                    val resolvedDestination =
                        when {
                            data.isLikedSongs -> {
                                PlaylistImportManager.Destination.Favorites
                            }

                            targetDestination == PlaylistImportManager.Destination.NewLocal -> {
                                manager
                                    .findExistingLocalPlaylist(data.title, data.sourceImportId)
                                    ?.let { PlaylistImportManager.Destination.EXISTING(it) }
                                    ?: PlaylistImportManager.Destination.NewLocal
                            }

                            else -> {
                                targetDestination
                            }
                        }
                    if (batchPaused) {
                        queuePendingPlaylist(
                            data = data,
                            destination = resolvedDestination,
                            pauseReason = batchPauseReason ?: PendingImportPauseReason.RATE_LIMITED,
                            resumeAtEpochMs = batchResumeAtEpochMs,
                        )
                    } else {
                        val importResult =
                            UnifiedPlaylistImporter.executeImport(
                                manager = manager,
                                title = data.title,
                                tracks = data.tracks,
                                destination = resolvedDestination,
                                provider = data.provider,
                                coverUrl = data.coverUrl,
                                description = data.description,
                                sourceImportId = data.sourceImportId,
                                sourceFolderPath = data.sourceFolderPath,
                                savedAlbums = data.savedAlbums,
                                followedArtists = data.followedArtists,
                                onStateUpdate = onStateUpdate,
                            )
                        val completed = importResult.getOrNull()
                        if (completed != null && completed.pendingTracks.isEmpty()) {
                            completed.playlistId?.let { playlistId ->
                                PlaylistFolderStore.applyImportedFolderPath(playlistId, data.sourceFolderPath)
                            }
                        }
                        if (completed != null && completed.pendingTracks.isNotEmpty()) {
                            batchPaused = true
                            batchPauseReason = completed.pausedReason ?: PendingImportPauseReason.RATE_LIMITED
                            batchResumeAtEpochMs = completed.resumeAtEpochMs
                        }
                        importResult
                    }
                }
            if (result.failures.isNotEmpty()) {
                result.failures.forEach { (name, error) ->
                    Timber.e(error, "Playlist import failed for %s", name)
                }
                val summary =
                    context.getString(
                        R.string.spotify_import_imported_partial,
                        result.completed.size,
                        playlists.size,
                        result.importedTracks,
                        result.failures.size,
                    )
                val details =
                    result.failures.joinToString("\n") { (name, error) ->
                        val reason =
                            formatImportRootCause(error)
                                ?: error.message
                                ?: context.getString(R.string.import_error_generic)
                        "$name: $reason"
                    }
                val firstCause = result.failures.first().second
                throw IllegalStateException("$summary\n\n$details", firstCause)
            }
            ImportProgressState.Completed(
                playlistTitle = title,
                totalSourceTracks = playlists.sumOf { it.tracks.size },
                resolvedTracks = result.completed.sumOf { it.resolvedTracks },
                importedTracks = result.importedTracks,
                destinationName = title,
                unresolvedTracks = result.completed.flatMap { it.unresolvedTracks },
                reviewTracks = result.completed.flatMap { it.reviewTracks },
                playlistId = result.completed.singleOrNull()?.playlistId,
                provider = result.completed.firstOrNull()?.provider,
                pendingTracks = result.completed.flatMap { it.pendingTracks },
                pendingImportId = result.completed.lastOrNull { it.pendingImportId != null }?.pendingImportId,
                pausedReason = result.completed.lastOrNull { it.pausedReason != null }?.pausedReason,
                resumeAtEpochMs = result.completed.maxOfOrNull { it.resumeAtEpochMs } ?: 0L,
            )
        }
    }

    private fun queuePendingPlaylist(
        data: ImportedPlaylistData,
        destination: PlaylistImportManager.Destination,
        pauseReason: PendingImportPauseReason,
        resumeAtEpochMs: Long,
    ): Result<ImportProgressState.Completed> {
        val destinationName =
            when (destination) {
                is PlaylistImportManager.Destination.EXISTING -> destination.playlist.name
                else -> data.title
            }
        if (data.tracks.isEmpty() || destination.isRemote) {
            return Result.success(
                ImportProgressState.Completed(
                    playlistTitle = data.title,
                    totalSourceTracks = data.tracks.size,
                    resolvedTracks = 0,
                    importedTracks = 0,
                    destinationName = destinationName,
                    playlistId = null,
                    provider = data.provider,
                ),
            )
        }
        val nowEpochMs = System.currentTimeMillis()
        val destinationKind =
            when (destination) {
                PlaylistImportManager.Destination.Favorites -> PendingImportDestinationKind.FAVORITES
                is PlaylistImportManager.Destination.EXISTING -> PendingImportDestinationKind.EXISTING
                else -> PendingImportDestinationKind.LOCAL
            }
        val playlistId =
            when (destination) {
                PlaylistImportManager.Destination.Favorites -> PlaylistEntity.LIKED_PLAYLIST_ID
                is PlaylistImportManager.Destination.EXISTING -> destination.playlist.id
                else -> null
            }
        val resumeAfterEpochMs = maxOf(nowEpochMs + 60_000L, resumeAtEpochMs)
        val snapshot =
            PendingImportSnapshot(
                id = PendingImportStore.nextSnapshotId(),
                playlistId = playlistId,
                playlistTitle = data.title,
                source = data.source,
                providerName = data.provider?.name,
                destinationKind = destinationKind,
                coverUrl = data.coverUrl,
                description = data.description,
                sourceImportId = data.sourceImportId,
                sourceFolderPath = data.sourceFolderPath,
                totalSourceTracks = data.tracks.size,
                importedSoFar = 0,
                resolvedSoFar = 0,
                remainingTracks = data.tracks.map { it.toPendingTrack() },
                pausedAtEpochMs = nowEpochMs,
                resumeAfterEpochMs = resumeAfterEpochMs,
                pauseReason = pauseReason,
            )
        PendingImportStore.save(snapshot)
        return Result.success(
            ImportProgressState.Completed(
                playlistTitle = data.title,
                totalSourceTracks = snapshot.totalSourceTracks,
                resolvedTracks = 0,
                importedTracks = 0,
                destinationName = destinationName,
                playlistId = playlistId,
                provider = data.provider,
                pendingTracks = data.tracks,
                pendingImportId = snapshot.id,
                pausedReason = snapshot.pauseReason,
                resumeAtEpochMs = snapshot.resumeAfterEpochMs,
            ),
        )
    }

    private fun <T> createRequest(
        context: Context,
        playlistTitle: String,
        source: String,
        preparationType: PlaylistImportPreparationType?,
        completed: ((T) -> ImportProgressState.Completed)?,
        replaceRetainedResult: Boolean = false,
        block: suspend ((ImportProgressState) -> Unit) -> T,
    ): Result<PendingRequest> =
        synchronized(this) {
            if (
                pending != null ||
                runningId != null ||
                PlaylistImportStatusManager.activeImport.value?.isRunning == true ||
                (preparationStore.hasResult() && !replaceRetainedResult)
            ) {
                return@synchronized Result.failure(IllegalStateException(context.getString(R.string.backup_restore_busy)))
            }
            val previous = if (replaceRetainedResult) preparationStore.take() else null
            val statusId = PlaylistImportStatusManager.startImport(playlistTitle, source)
            Result.success(
                PendingRequest(
                    requestId = requestCounter.incrementAndGet().toString(),
                    statusId = statusId,
                    playlistTitle = playlistTitle,
                    source = source,
                    preparationType = preparationType,
                    previousPreparation = previous,
                    result = CompletableDeferred(),
                    work = { update ->
                        val value = block(update)
                        TaskOutcome(value, completed?.invoke(value))
                    },
                ).also { pending = it },
            )
        }

    private fun startService(
        context: Context,
        request: PendingRequest,
    ): Result<Unit> {
        val intent =
            Intent(context, AndroidPlaylistImportService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_REQUEST_ID, request.requestId)
            }
        return try {
            ContextCompat.startForegroundService(context, intent)
            Result.success(Unit)
        } catch (error: Exception) {
            abandon(request.requestId, error)
            Result.failure(error)
        }
    }

    @Synchronized
    internal fun take(requestId: String): PendingRequest? {
        val request = pending?.takeIf { it.requestId == requestId } ?: return null
        pending = null
        runningId = requestId
        return request
    }

    @Synchronized
    internal fun complete(
        request: PendingRequest,
        result: Result<Any?>,
        replayPreparation: Boolean = true,
    ) {
        if (replayPreparation && request.preparationType != null) request.preparationResult = result
        request.result.complete(result)
    }

    @Synchronized
    internal fun finish(request: PendingRequest) {
        if (runningId == request.requestId) runningId = null
        if (pending?.requestId == request.requestId) pending = null
        val type = request.preparationType
        val result = request.preparationResult
        if (type != null && result != null) {
            preparationStore.publish(PlaylistImportPreparationResult(request.requestId, type, result, request.previousPreparation))
        } else {
            request.previousPreparation?.close()
        }
    }

    internal fun currentPreparationResult(requestId: String): PlaylistImportPreparationResult? = preparationStore.current(requestId)

    internal fun clearPreparationResult(requestId: String) = preparationStore.clear(requestId)

    internal fun replacePreparationResult(
        data: ImportedPlaylistData,
        csvMapping: CsvColumnMapping? = null,
    ) = preparationStore.replaceImportData(data, csvMapping)

    internal fun restorePreviousPreparation(): Boolean = preparationStore.restorePrevious()

    @Synchronized
    internal fun cancel(requestId: String): Boolean {
        val request = pending?.takeIf { it.requestId == requestId } ?: return false
        pending = null
        PlaylistImportStatusManager.cancel(request.statusId)
        complete(request, Result.failure(CancellationException()), replayPreparation = false)
        request.previousPreparation?.close()
        return true
    }

    @Synchronized
    private fun abandon(
        requestId: String,
        error: Throwable,
    ) {
        val request = pending?.takeIf { it.requestId == requestId } ?: return
        pending = null
        Timber.e(error, "Playlist import failed for %s", request.playlistTitle)
        PlaylistImportStatusManager.fail(request.statusId, ImportProgressState.Failed(error.message.orEmpty(), error))
        request.result.complete(Result.failure(error))
        request.preparationType?.let { type ->
            preparationStore.publish(PlaylistImportPreparationResult(requestId, type, Result.failure(error), request.previousPreparation))
        }
    }

    internal data class PendingRequest(
        val requestId: String,
        val statusId: String,
        val playlistTitle: String,
        val source: String,
        val preparationType: PlaylistImportPreparationType?,
        val result: CompletableDeferred<Result<Any?>>,
        val work: suspend ((ImportProgressState) -> Unit) -> TaskOutcome,
        var preparationResult: Result<Any?>? = null,
        val previousPreparation: PlaylistImportPreparationResult? = null,
    )

    internal data class TaskOutcome(
        val value: Any?,
        val completed: ImportProgressState.Completed?,
    )

    const val ACTION_START = "com.metrolist.android.playlistimport.START"
    const val ACTION_CANCEL = "com.metrolist.android.playlistimport.CANCEL"
    const val ACTION_RESUME = "com.metrolist.android.playlistimport.ACTION_RESUME"
    const val EXTRA_REQUEST_ID = "request_id"
    const val EXTRA_PENDING_IMPORT_ID = "pending_import_id"
}

class AndroidPlaylistImportService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lockGuard = Any()
    private val resumeInProgress = AtomicBoolean(false)
    private var importWakeLock: PowerManager.WakeLock? = null
    private var importWifiLock: WifiManager.WifiLock? = null

    @Volatile
    private var latestStartId = 0

    @Volatile
    private var runningRequestId: String? = null

    @Volatile
    private var runningStatusId: String? = null

    @Volatile
    private var runningJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        AndroidPlaylistImportNotifier.ensureChannel(this)
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == AndroidPlaylistImportTransfer.ACTION_RESUME) {
            AndroidPlaylistImportNotifier.cancelResult(this)
            if (runningJob?.isActive == true || AndroidPlaylistImportTransfer.isRunning()) {
                return START_NOT_STICKY
            }
            val foregroundType =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                } else {
                    0
                }
            val foregroundStarted =
                runCatching {
                    ServiceCompat.startForeground(
                        this,
                        AndroidPlaylistImportNotifier.PROGRESS_NOTIFICATION_ID,
                        AndroidPlaylistImportNotifier.progressNotification(
                            context = this,
                            requestId = "resume",
                            playlistTitle = getString(R.string.import_notifier_title),
                            statusText = getString(R.string.import_status_fetching_metadata),
                            current = 0,
                            total = null,
                        ),
                        foregroundType,
                    )
                }.onFailure { error ->
                    Timber.w(error, "Foreground playlist import resume unavailable")
                }.isSuccess
            if (!foregroundStarted) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelfResult(startId)
                return START_NOT_STICKY
            }
            if (!resumeInProgress.compareAndSet(false, true)) {
                return START_NOT_STICKY
            }
            val pendingId =
                intent.getStringExtra(AndroidPlaylistImportTransfer.EXTRA_PENDING_IMPORT_ID)?.takeIf(String::isNotBlank)
            serviceScope.launch {
                try {
                    withTimeoutOrNull(10_000L) {
                        (application as? App)?.startup?.await()
                    }
                    val snapshot =
                        if (pendingId != null) {
                            PendingImportStore.get(pendingId)
                        } else {
                            PendingImportStore.list().firstOrNull()
                        }
                    val database = GlobalContext.getOrNull()?.get<MusicDatabase>()
                    if (snapshot == null || database == null) {
                        AndroidPlaylistImportNotifier.showResumeFailed(
                            this@AndroidPlaylistImportService,
                            null,
                            this@AndroidPlaylistImportService.getString(R.string.import_resume_failed),
                        )
                        return@launch
                    }
                    val result =
                        AndroidPlaylistImportTransfer.resumePending(
                            applicationContext,
                            database,
                            PlaylistImportManager(database, GlobalYouTubeRepository.instance),
                            snapshot,
                        )
                    if (result.isFailure) {
                        val error = result.exceptionOrNull()
                        if (error !is CancellationException) {
                            Timber.w(error, "Notification resume failed")
                            AndroidPlaylistImportNotifier.showResumeFailed(
                                this@AndroidPlaylistImportService,
                                snapshot.playlistTitle,
                                error?.message?.takeIf(String::isNotBlank)
                                    ?: this@AndroidPlaylistImportService.getString(R.string.import_resume_failed),
                            )
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    Timber.w(error, "Notification resume threw")
                    AndroidPlaylistImportNotifier.showResumeFailed(
                        this@AndroidPlaylistImportService,
                        null,
                        error.message?.takeIf(String::isNotBlank)
                            ?: this@AndroidPlaylistImportService.getString(R.string.import_resume_failed),
                    )
                } finally {
                    resumeInProgress.set(false)
                    if (runningJob?.isActive != true && !AndroidPlaylistImportTransfer.isRunning()) {
                        ServiceCompat.stopForeground(
                            this@AndroidPlaylistImportService,
                            ServiceCompat.STOP_FOREGROUND_REMOVE,
                        )
                        stopSelfResult(startId)
                    }
                }
            }
            return START_NOT_STICKY
        }
        latestStartId = startId
        val requestId = intent?.getStringExtra(AndroidPlaylistImportTransfer.EXTRA_REQUEST_ID)
        if (intent?.action == AndroidPlaylistImportTransfer.ACTION_CANCEL) {
            val cancelledRunning = requestId != null && requestId == runningRequestId
            if (cancelledRunning) {
                runningStatusId?.let(PlaylistImportStatusManager::cancel)
                runningJob?.cancel()
            }
            val cancelledPending = requestId != null && AndroidPlaylistImportTransfer.cancel(requestId)
            if (cancelledRunning || cancelledPending || runningRequestId == null) {
                runCatching {
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                }.onFailure { error ->
                    Timber.w(error, "Failed to stop foreground on cancel")
                }
                stopSelfResult(startId)
            }
            return START_NOT_STICKY
        }
        if (intent?.action != AndroidPlaylistImportTransfer.ACTION_START || requestId == null) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        val request = AndroidPlaylistImportTransfer.take(requestId)
        if (request == null) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        runningRequestId = request.requestId
        runningStatusId = request.statusId
        val foregroundType =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
        try {
            ServiceCompat.startForeground(
                this,
                AndroidPlaylistImportNotifier.PROGRESS_NOTIFICATION_ID,
                AndroidPlaylistImportNotifier.progressNotification(
                    context = this,
                    requestId = request.requestId,
                    playlistTitle = request.playlistTitle,
                    statusText = getString(R.string.import_status_fetching_metadata),
                    current = 0,
                    total = null,
                ),
                foregroundType,
            )
        } catch (error: RuntimeException) {
            Timber.w(error, "Foreground playlist import start unavailable")
            failRequest(request, error)
            finishRequest(request)
            return START_NOT_STICKY
        }
        if (PlaylistImportStatusManager.activeImport.value?.id != request.statusId) {
            AndroidPlaylistImportTransfer.complete(
                request,
                Result.failure(CancellationException()),
                replayPreparation = false,
            )
            finishRequest(request)
            return START_NOT_STICKY
        }

        val job =
            serviceScope.launch(start = CoroutineStart.LAZY) {
                acquireImportLocks()
                var cooldownTickerJob: Job? = null
                try {
                    val outcome =
                        try {
                            withTimeout(IMPORT_TIMEOUT_MILLIS.milliseconds) {
                                request.work { state ->
                                    PlaylistImportStatusManager.updateProgress(request.statusId, state)
                                    showProgress(request, state)
                                    if (state is ImportProgressState.CoolingDown) {
                                        cooldownTickerJob?.cancel()
                                        cooldownTickerJob =
                                            serviceScope.launch {
                                                while (isActive && System.currentTimeMillis() < state.resumeAtEpochMs) {
                                                    delay(1_000.milliseconds)
                                                    showProgress(request, state)
                                                }
                                            }
                                    } else {
                                        cooldownTickerJob?.cancel()
                                        cooldownTickerJob = null
                                    }
                                }
                            }
                        } catch (_: TimeoutCancellationException) {
                            throw ImportTimeoutException()
                        }
                    cooldownTickerJob?.cancel()
                    cooldownTickerJob = null
                    outcome.completed?.let { completed ->
                        if (completed.pendingTracks.isNotEmpty()) {
                            val paused =
                                ImportProgressState.Paused(
                                    playlistTitle = completed.playlistTitle,
                                    totalSourceTracks = completed.totalSourceTracks,
                                    resolvedTracks = completed.resolvedTracks,
                                    importedTracks = completed.importedTracks,
                                    pendingTracksCount = completed.pendingTracks.size,
                                    destinationName = completed.destinationName,
                                    resumeAtEpochMs = completed.resumeAtEpochMs,
                                    reason = completed.pausedReason ?: PendingImportPauseReason.RATE_LIMITED,
                                    playlistId = completed.playlistId,
                                    pendingImportId = completed.pendingImportId,
                                )
                            PlaylistImportStatusManager.pause(request.statusId, paused)
                            AndroidPlaylistImportNotifier.showPaused(this@AndroidPlaylistImportService, paused)
                        } else {
                            PlaylistImportStatusManager.complete(request.statusId, completed)
                            AndroidPlaylistImportNotifier.showSuccess(
                                this@AndroidPlaylistImportService,
                                completed.playlistTitle,
                                completed.importedTracks,
                                completed.unresolvedTracks,
                            )
                        }
                    } ?: run {
                        PlaylistImportStatusManager.clear(request.statusId)
                        AndroidPlaylistImportNotifier.cancelProgress(this@AndroidPlaylistImportService)
                    }
                    AndroidPlaylistImportTransfer.complete(request, Result.success(outcome.value))
                } catch (error: ImportTimeoutException) {
                    failRequest(request, error)
                } catch (error: CancellationException) {
                    PlaylistImportStatusManager.finishCancellation(request.statusId, error)
                    val cancelled =
                        PlaylistImportStatusManager.activeImport.value
                            ?.takeIf { it.id == request.statusId }
                            ?.state
                    if (cancelled is ImportProgressState.Cancelled) {
                        AndroidPlaylistImportNotifier.showCancelled(this@AndroidPlaylistImportService, cancelled)
                    } else {
                        AndroidPlaylistImportNotifier.cancelProgress(this@AndroidPlaylistImportService)
                    }
                    AndroidPlaylistImportTransfer.complete(
                        request,
                        Result.failure(error),
                        replayPreparation = false,
                    )
                } catch (error: Throwable) {
                    failRequest(request, error)
                } finally {
                    cooldownTickerJob?.cancel()
                    cooldownTickerJob = null
                    releaseImportLocks()
                }
            }
        runningJob = job
        job.invokeOnCompletion { cause ->
            try {
                if (cause != null && !request.result.isCompleted) {
                    if (cause is CancellationException && cause !is ImportTimeoutException) {
                        PlaylistImportStatusManager.finishCancellation(request.statusId, cause)
                        AndroidPlaylistImportTransfer.complete(request, Result.failure(cause), replayPreparation = false)
                    } else {
                        failRequest(request, cause)
                    }
                }
            } finally {
                finishRequest(request)
            }
        }
        PlaylistImportStatusManager.attachJob(request.statusId, job)
        job.start()
        return START_NOT_STICKY
    }

    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) {
        Timber.w("Playlist import foreground service timed out (startId=%d, fgsType=%d)", startId, fgsType)
        runningJob?.cancel(ImportTimeoutException())
        releaseImportLocks()
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }.onFailure { error ->
            Timber.w(error, "Failed to stop foreground on timeout")
        }
        stopSelf(startId)
        super.onTimeout(startId, fgsType)
    }

    override fun onDestroy() {
        runningJob?.cancel()
        releaseImportLocks()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("Wakelock")
    private fun acquireImportLocks() {
        synchronized(lockGuard) {
            runCatching {
                val wakeLock =
                    importWakeLock
                        ?: getSystemService(PowerManager::class.java)
                            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
                            ?.apply { setReferenceCounted(false) }
                            ?.also { importWakeLock = it }
                if (wakeLock != null && !wakeLock.isHeld) {
                    wakeLock.acquire(IMPORT_TIMEOUT_MILLIS)
                }
            }.onFailure { error ->
                Timber.w(error, "Failed to acquire playlist import wake lock")
            }
            runCatching {
                val wifiLock =
                    importWifiLock
                        ?: applicationContext
                            .getSystemService(WifiManager::class.java)
                            ?.createWifiLock(
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                                } else {
                                    @Suppress("DEPRECATION")
                                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                                },
                                WIFI_LOCK_TAG,
                            )?.apply { setReferenceCounted(false) }
                            ?.also { importWifiLock = it }
                if (wifiLock != null && !wifiLock.isHeld) {
                    wifiLock.acquire()
                }
            }.onFailure { error ->
                Timber.w(error, "Failed to acquire playlist import wifi lock")
            }
        }
    }

    private fun releaseImportLocks() {
        synchronized(lockGuard) {
            runCatching {
                importWakeLock?.takeIf { it.isHeld }?.release()
            }.onFailure { error ->
                Timber.w(error, "Failed to release playlist import wake lock")
            }
            runCatching {
                importWifiLock?.takeIf { it.isHeld }?.release()
            }.onFailure { error ->
                Timber.w(error, "Failed to release playlist import wifi lock")
            }
        }
    }

    private fun failRequest(
        request: AndroidPlaylistImportTransfer.PendingRequest,
        error: Throwable,
    ) {
        Timber.e(error, "Playlist import failed for %s", request.playlistTitle)
        val message =
            if (error is ImportException) {
                formatImportRootCause(error) ?: error.message ?: getString(R.string.import_error_generic)
            } else {
                error.message?.takeIf { it.isNotBlank() }
                    ?: formatImportRootCause(error)
                    ?: getString(R.string.import_error_generic)
            }
        val failed =
            ImportProgressState.Failed(
                message = message,
                cause = error,
                errorKey = (error as? ImportException)?.errorKey,
            )
        PlaylistImportStatusManager.fail(request.statusId, failed)
        AndroidPlaylistImportNotifier.showFailure(this, request.playlistTitle, message)
        AndroidPlaylistImportTransfer.complete(request, Result.failure(error))
    }

    private fun finishRequest(request: AndroidPlaylistImportTransfer.PendingRequest) {
        if (runningRequestId == request.requestId) {
            runningRequestId = null
            runningStatusId = null
            runningJob = null
            releaseImportLocks()
            runCatching {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            }.onFailure { error ->
                Timber.w(error, "Failed to stop foreground after playlist import")
            }
            stopSelfResult(latestStartId)
        }
        AndroidPlaylistImportTransfer.finish(request)
    }

    private fun showProgress(
        request: AndroidPlaylistImportTransfer.PendingRequest,
        state: ImportProgressState,
    ) {
        AndroidPlaylistImportNotifier.showProgress(
            context = this,
            requestId = request.requestId,
            playlistTitle = request.playlistTitle,
            state = state,
        )
    }

    private class ImportTimeoutException : CancellationException()

    companion object {
        private const val IMPORT_TIMEOUT_MILLIS = 6L * 60L * 60L * 1000L
        private const val WAKE_LOCK_TAG = "Metrolist::PlaylistImportWakeLock"
        private const val WIFI_LOCK_TAG = "Metrolist::PlaylistImportWifiLock"
    }
}
