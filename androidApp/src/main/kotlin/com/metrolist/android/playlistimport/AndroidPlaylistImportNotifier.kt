package com.metrolist.android.playlistimport

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.metrolist.android.MainActivity
import com.metrolist.android.R
import com.metrolist.shared.playlistimport.ImportProgressState
import com.metrolist.shared.playlistimport.PendingImportPauseReason
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.playlistimport.formatImportCountdown

object AndroidPlaylistImportNotifier {
    const val CHANNEL_ID = "playlist_import_progress"
    const val RESULT_CHANNEL_ID = "playlist_import"
    const val PROGRESS_NOTIFICATION_ID = 4101
    private const val RESULT_NOTIFICATION_ID = 4102

    private var lastProgressNotificationTime = 0L
    private const val NOTIFICATION_THROTTLE_MS = 300L

    fun ensureChannel(context: Context) {
        val nm = NotificationManagerCompat.from(context)
        nm.createNotificationChannel(
            NotificationChannelCompat
                .Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.import_notification_progress_channel_name))
                .setDescription(context.getString(R.string.import_notification_channel_desc))
                .build(),
        )
        nm.createNotificationChannel(
            NotificationChannelCompat
                .Builder(RESULT_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.import_notification_channel_name))
                .setDescription(context.getString(R.string.import_notification_channel_desc))
                .build(),
        )
    }

    fun showProgress(
        context: Context,
        requestId: String,
        playlistTitle: String,
        state: ImportProgressState,
    ) {
        val (current, total) = progressCounts(state)
        showProgress(
            context = context,
            requestId = requestId,
            playlistTitle = playlistTitle,
            statusText = progressText(context, state),
            current = current,
            total = total,
            force = state is ImportProgressState.CoolingDown,
        )
    }

    fun showProgress(
        context: Context,
        requestId: String,
        playlistTitle: String,
        statusText: String,
        current: Int,
        total: Int?,
        force: Boolean = false,
    ) {
        val now = System.currentTimeMillis()
        if (!force && now - lastProgressNotificationTime < NOTIFICATION_THROTTLE_MS && current < (total ?: 0)) return
        lastProgressNotificationTime = now
        context.getSystemService(NotificationManager::class.java)?.notify(
            PROGRESS_NOTIFICATION_ID,
            progressNotification(context, requestId, playlistTitle, statusText, current, total),
        )
    }

    fun progressCounts(state: ImportProgressState): Pair<Int, Int?> =
        when (state) {
            is ImportProgressState.LoadingTracks -> state.loaded to state.total
            is ImportProgressState.ResolvingTracks -> state.resolved to state.total
            is ImportProgressState.CoolingDown -> state.resolved to state.total
            is ImportProgressState.Paused -> state.importedTracks to state.totalSourceTracks
            is ImportProgressState.SavingToLibrary -> state.saved to state.total
            else -> 0 to null
        }

    fun progressText(
        context: Context,
        state: ImportProgressState,
    ): String =
        when (state) {
            is ImportProgressState.FetchingMetadata -> {
                context.getString(R.string.import_status_fetching_metadata)
            }

            is ImportProgressState.LoadingTracks -> {
                context.getString(
                    R.string.import_status_fetching_tracks,
                    state.loaded,
                    state.total?.toString() ?: context.getString(R.string.unknown),
                )
            }

            is ImportProgressState.ResolvingTracks -> {
                val etaSeconds = state.estimatedRemainingSeconds
                val eta =
                    if (etaSeconds != null && etaSeconds > 0) {
                        if (etaSeconds >= 60) {
                            context.getString(R.string.import_eta_minutes, ((etaSeconds + 30) / 60).coerceAtLeast(1))
                        } else {
                            context.getString(R.string.import_eta_seconds, etaSeconds)
                        }
                    } else {
                        null
                    }
                when {
                    state.savedCount > 0 && eta != null -> {
                        context.getString(R.string.import_status_saved_progress_eta, state.savedCount, state.total, eta)
                    }

                    state.savedCount > 0 -> {
                        context.getString(R.string.import_status_saved_progress, state.savedCount, state.total)
                    }

                    eta != null -> {
                        context.getString(R.string.import_status_matching_tracks_eta, state.resolved, state.total, eta)
                    }

                    else -> {
                        context.getString(R.string.import_status_matching_tracks_short, state.resolved, state.total)
                    }
                }
            }

            is ImportProgressState.CoolingDown -> {
                val remainingSeconds =
                    (((state.resumeAtEpochMs - System.currentTimeMillis()).coerceAtLeast(0L) + 999L) / 1_000L)
                        .toInt()
                        .coerceAtLeast(1)
                val countdown = formatImportCountdown(remainingSeconds)
                if (state.savedCount > 0) {
                    context.getString(R.string.import_status_cooling_down_saved, state.savedCount, countdown)
                } else {
                    context.getString(R.string.import_status_cooling_down_countdown, countdown)
                }
            }

            is ImportProgressState.SavingToLibrary -> {
                context.getString(R.string.import_status_saving_tracks, state.saved, state.total)
            }

            is ImportProgressState.Paused -> {
                val nowEpochMs = System.currentTimeMillis()
                val retryMinutes =
                    if (state.resumeAtEpochMs > nowEpochMs + 30_000L) {
                        (((state.resumeAtEpochMs - nowEpochMs) + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
                    } else {
                        0
                    }
                when (state.reason) {
                    PendingImportPauseReason.RATE_LIMITED -> {
                        if (retryMinutes > 0) {
                            context.getString(
                                R.string.import_status_paused_rate_limit_in,
                                state.importedTracks,
                                state.totalSourceTracks,
                                state.pendingTracksCount,
                                retryMinutes,
                            )
                        } else {
                            context.getString(
                                R.string.import_status_paused_rate_limit,
                                state.importedTracks,
                                state.totalSourceTracks,
                                state.pendingTracksCount,
                            )
                        }
                    }

                    PendingImportPauseReason.YOUTUBE_UNAVAILABLE -> {
                        if (retryMinutes > 0) {
                            context.getString(
                                R.string.import_status_paused_youtube_unavailable_in,
                                state.importedTracks,
                                state.totalSourceTracks,
                                state.pendingTracksCount,
                                retryMinutes,
                            )
                        } else {
                            context.getString(
                                R.string.import_status_paused_youtube_unavailable,
                                state.importedTracks,
                                state.totalSourceTracks,
                                state.pendingTracksCount,
                            )
                        }
                    }

                    PendingImportPauseReason.NETWORK -> {
                        context.getString(
                            R.string.import_status_paused_network,
                            state.importedTracks,
                            state.totalSourceTracks,
                            state.pendingTracksCount,
                        )
                    }
                }
            }

            is ImportProgressState.Completed -> {
                context.getString(R.string.import_status_completed)
            }

            is ImportProgressState.Failed -> {
                state.message
            }

            else -> {
                context.getString(R.string.import_notifier_title)
            }
        }

    fun progressNotification(
        context: Context,
        requestId: String,
        playlistTitle: String,
        statusText: String,
        current: Int,
        total: Int?,
    ): Notification {
        ensureChannel(context)
        val pendingIntent =
            PendingIntent.getActivity(
                context,
                PROGRESS_NOTIFICATION_ID,
                Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_PLAYLIST_IMPORT),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val cancelIntent =
            Intent(context, AndroidPlaylistImportService::class.java).apply {
                action = AndroidPlaylistImportTransfer.ACTION_CANCEL
                putExtra(AndroidPlaylistImportTransfer.EXTRA_REQUEST_ID, requestId)
            }
        val cancelPendingIntent =
            PendingIntent.getService(
                context,
                requestId.hashCode(),
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val builder =
            NotificationCompat
                .Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_metrofy)
                .setContentTitle(context.getString(R.string.import_notification_in_progress, playlistTitle))
                .setContentText(statusText)
                .setStyle(NotificationCompat.BigTextStyle().bigText(statusText))
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .addAction(0, context.getString(R.string.import_cancel), cancelPendingIntent)
        if (total != null && total > 0) builder.setProgress(total, current, false) else builder.setProgress(0, 0, true)
        return builder.build()
    }

    fun showPaused(
        context: Context,
        paused: ImportProgressState.Paused,
    ) {
        ensureChannel(context)
        context.getSystemService(NotificationManager::class.java)?.cancel(PROGRESS_NOTIFICATION_ID)

        val text =
            context.getString(
                when (paused.reason) {
                    PendingImportPauseReason.RATE_LIMITED -> R.string.import_notification_paused_rate_limit
                    PendingImportPauseReason.YOUTUBE_UNAVAILABLE -> R.string.import_notification_paused_youtube_unavailable
                    PendingImportPauseReason.NETWORK -> R.string.import_notification_paused_network
                },
                paused.importedTracks,
                paused.destinationName,
                paused.pendingTracksCount,
            )
        val resumeIntent =
            Intent(context, AndroidPlaylistImportService::class.java).apply {
                action = AndroidPlaylistImportTransfer.ACTION_RESUME
                putExtra(AndroidPlaylistImportTransfer.EXTRA_PENDING_IMPORT_ID, paused.pendingImportId)
            }
        val resumePendingIntent =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(
                    context,
                    RESULT_NOTIFICATION_ID,
                    resumeIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            } else {
                PendingIntent.getService(
                    context,
                    RESULT_NOTIFICATION_ID,
                    resumeIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }

        val builder =
            NotificationCompat
                .Builder(context, RESULT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_metrofy)
                .setContentTitle(context.getString(R.string.import_notification_paused_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(resultPendingIntent(context, text))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        if (!paused.pendingImportId.isNullOrBlank()) {
            builder.addAction(0, context.getString(R.string.import_pending_resume), resumePendingIntent)
        }

        context.getSystemService(NotificationManager::class.java)?.notify(RESULT_NOTIFICATION_ID, builder.build())
    }

    fun showSuccess(
        context: Context,
        playlistTitle: String,
        importedCount: Int,
        unimportedTracks: List<PlaylistImportManager.CsvTrack>,
    ) {
        ensureChannel(context)
        context.getSystemService(NotificationManager::class.java)?.cancel(PROGRESS_NOTIFICATION_ID)

        val text =
            if (unimportedTracks.isEmpty()) {
                context.getString(R.string.import_notification_success, importedCount, playlistTitle)
            } else {
                context.getString(R.string.import_notification_partial, importedCount, playlistTitle, unimportedTracks.size)
            }

        val builder =
            NotificationCompat
                .Builder(context, RESULT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_metrofy)
                .setContentTitle(context.getString(R.string.import_status_completed))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(resultPendingIntent(context, text))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        context.getSystemService(NotificationManager::class.java)?.notify(RESULT_NOTIFICATION_ID, builder.build())
    }

    fun showFailure(
        context: Context,
        playlistTitle: String,
        errorMessage: String,
    ) {
        ensureChannel(context)
        context.getSystemService(NotificationManager::class.java)?.cancel(PROGRESS_NOTIFICATION_ID)

        val text = context.getString(R.string.import_notification_failed, playlistTitle, errorMessage)

        val builder =
            NotificationCompat
                .Builder(context, RESULT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_metrofy)
                .setContentTitle(context.getString(R.string.import_status_failed))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(resultPendingIntent(context, text))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)

        context.getSystemService(NotificationManager::class.java)?.notify(RESULT_NOTIFICATION_ID, builder.build())
    }

    fun showResumeFailed(
        context: Context,
        playlistTitle: String?,
        message: String,
    ) {
        ensureChannel(context)
        context.getSystemService(NotificationManager::class.java)?.cancel(PROGRESS_NOTIFICATION_ID)
        val builder =
            NotificationCompat
                .Builder(context, RESULT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_metrofy)
                .setContentTitle(
                    playlistTitle?.takeIf(String::isNotBlank)
                        ?: context.getString(R.string.import_status_failed),
                ).setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setContentIntent(resultPendingIntent(context, message))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
        context.getSystemService(NotificationManager::class.java)?.notify(RESULT_NOTIFICATION_ID, builder.build())
    }

    fun showCancelled(
        context: Context,
        cancelled: ImportProgressState.Cancelled,
    ) {
        ensureChannel(context)
        cancelProgress(context)
        val message = context.getString(R.string.import_cancelled_partial, cancelled.saved, cancelled.destinationName)
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_metrofy)
                .setContentTitle(cancelled.destinationName)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setContentIntent(resultPendingIntent(context, message))
                .setAutoCancel(true)
                .build()
        context.getSystemService(NotificationManager::class.java)?.notify(RESULT_NOTIFICATION_ID, notification)
    }

    private fun resultPendingIntent(
        context: Context,
        message: String,
    ): PendingIntent =
        PendingIntent.getActivity(
            context,
            RESULT_NOTIFICATION_ID,
            Intent(context, MainActivity::class.java)
                .setAction(MainActivity.ACTION_PLAYLIST_IMPORT)
                .putExtra(MainActivity.EXTRA_IMPORT_RESULT_MESSAGE, message),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    fun cancelProgress(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(PROGRESS_NOTIFICATION_ID)
    }

    fun cancelResult(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(RESULT_NOTIFICATION_ID)
    }
}
