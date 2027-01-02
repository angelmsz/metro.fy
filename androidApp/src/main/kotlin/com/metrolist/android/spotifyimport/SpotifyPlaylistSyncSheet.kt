package com.metrolist.android.spotifyimport

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.spotify_edit_playlist_sign_in_required
import com.metrolist.shared.generated.resources.spotify_sync_added_label
import com.metrolist.shared.generated.resources.spotify_sync_ambiguous
import com.metrolist.shared.generated.resources.spotify_sync_applied
import com.metrolist.shared.generated.resources.spotify_sync_apply
import com.metrolist.shared.generated.resources.spotify_sync_conflict_local_order
import com.metrolist.shared.generated.resources.spotify_sync_conflict_local_removed
import com.metrolist.shared.generated.resources.spotify_sync_conflicts
import com.metrolist.shared.generated.resources.spotify_sync_conflicts_label
import com.metrolist.shared.generated.resources.spotify_sync_failed
import com.metrolist.shared.generated.resources.spotify_sync_keep
import com.metrolist.shared.generated.resources.spotify_sync_loading
import com.metrolist.shared.generated.resources.spotify_sync_local_label
import com.metrolist.shared.generated.resources.spotify_sync_no_changes
import com.metrolist.shared.generated.resources.spotify_sync_playlist_title
import com.metrolist.shared.generated.resources.spotify_sync_reference_saved
import com.metrolist.shared.generated.resources.spotify_sync_removed_label
import com.metrolist.shared.generated.resources.spotify_sync_reorder_count
import com.metrolist.shared.generated.resources.spotify_sync_reordered_label
import com.metrolist.shared.generated.resources.spotify_sync_save_reference
import com.metrolist.shared.generated.resources.spotify_sync_stale
import com.metrolist.shared.generated.resources.spotify_sync_summary
import com.metrolist.shared.generated.resources.spotify_sync_unresolved_tracks
import com.metrolist.shared.generated.resources.try_again
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playlistimport.ImportPriority
import com.metrolist.shared.playlistimport.ImportSourceType
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.spotifyimport.SpotifyPlaylistSync
import com.metrolist.shared.spotifyimport.SpotifyPlaylistSyncBaselineStore
import com.metrolist.shared.spotifyimport.SpotifyPlaylistSyncException
import com.metrolist.shared.spotifyimport.SpotifySyncConflictKind
import com.metrolist.shared.spotifyimport.SpotifySyncErrorKind
import com.metrolist.shared.spotifyimport.SpotifySyncPlan
import com.metrolist.shared.spotifyimport.isConcreteSpotifyImportSource
import com.metrolist.shared.spotifyimport.isConcreteSpotifyPlaylistUri
import com.metrolist.shared.spotifyimport.isEligibleLocalSpotifySyncPlaylist
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.metrofy.MetrofyColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotifyPlaylistSyncSheet(
    playlistId: String,
    playlistName: String,
    spotifyPlaylistUri: String,
    database: MusicDatabase,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = androidSpotifyImportManager
    val importManager =
        remember(database) {
            PlaylistImportManager(database, GlobalYouTubeRepository.instance, priority = ImportPriority.BACKGROUND)
        }
    var loading by remember { mutableStateOf(true) }
    var applying by remember { mutableStateOf(false) }
    var plan by remember { mutableStateOf<SpotifySyncPlan?>(null) }
    var removalTitles by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    val ambiguousText = stringResource(Res.string.spotify_sync_ambiguous)
    val staleText = stringResource(Res.string.spotify_sync_stale)
    val failedText = stringResource(Res.string.spotify_sync_failed)
    val signInText = stringResource(Res.string.spotify_edit_playlist_sign_in_required)
    val appliedText = stringResource(Res.string.spotify_sync_applied)
    val referenceSavedText = stringResource(Res.string.spotify_sync_reference_saved)
    val incompleteText = stringResource(Res.string.spotify_sync_unresolved_tracks)
    val expectedImportSourceId = "spotify:$spotifyPlaylistUri"

    suspend fun loadPreview() {
        loading = true
        errorText = null
        plan = null
        try {
            if (!spotifyPlaylistUri.isConcreteSpotifyPlaylistUri() ||
                !expectedImportSourceId.isConcreteSpotifyImportSource()
            ) {
                errorText = failedText
                return
            }
            val entity = withContext(Dispatchers.IO) { database.dao().playlistEntityById(playlistId) }
            if (entity == null ||
                !entity.isEligibleLocalSpotifySyncPlaylist(playlistId, expectedImportSourceId)
            ) {
                errorText = failedText
                return
            }
            val restored =
                withContext(Dispatchers.IO) {
                    manager.isAuthenticated || manager.restorePersistedSession()
                }
            if (!restored) {
                errorText = signInText
                return
            }
            val snapshot = withContext(Dispatchers.IO) { manager.loadPlaylistSyncSnapshot(spotifyPlaylistUri) }
            val maps = withContext(Dispatchers.IO) { database.dao().playlistSongMaps(playlistId, Int.MIN_VALUE) }
            val matches =
                withContext(Dispatchers.IO) {
                    database.importTrackMatchDao().importTrackMatches(playlistId, ImportSourceType.SPOTIFY.name)
                }
            val baseline = SpotifyPlaylistSyncBaselineStore.get(playlistId, expectedImportSourceId)
            val computed =
                withContext(Dispatchers.Default) {
                    SpotifyPlaylistSync.plan(
                        playlistId = playlistId,
                        localRows = SpotifyPlaylistSync.fromMappings(maps),
                        matches = matches,
                        baseline = baseline,
                        remoteTracks = snapshot.tracks,
                        importSourceId = expectedImportSourceId,
                    )
                }
            val titles =
                withContext(Dispatchers.IO) {
                    val ids = computed.removals.map { it.songId }.distinct()
                    if (ids.isEmpty()) {
                        emptyMap()
                    } else {
                        database.dao().getSongsByIds(ids).associate { it.song.id to it.song.title }
                    }
                }
            plan = computed
            removalTitles = titles
        } catch (error: CancellationException) {
            throw error
        } catch (error: SpotifyPlaylistSyncException) {
            errorText = if (error.kind == SpotifySyncErrorKind.AMBIGUOUS) ambiguousText else failedText
        } catch (_: Exception) {
            errorText = failedText
        } finally {
            loading = false
        }
    }

    LaunchedEffect(playlistId, spotifyPlaylistUri, reloadKey) { loadPreview() }

    fun applyPlan() {
        val currentPlan = plan ?: return
        if (applying || loading || errorText != null || (!currentPlan.hasChanges && !currentPlan.needsBaseline)) return
        applying = true
        errorText = null
        scope.launch {
            try {
                if (!spotifyPlaylistUri.isConcreteSpotifyPlaylistUri() ||
                    !expectedImportSourceId.isConcreteSpotifyImportSource()
                ) {
                    errorText = failedText
                    return@launch
                }
                val restored =
                    withContext(Dispatchers.IO) {
                        manager.isAuthenticated || manager.restorePersistedSession()
                    }
                if (!restored) {
                    errorText = signInText
                    return@launch
                }
                val entity = withContext(Dispatchers.IO) { database.dao().playlistEntityById(playlistId) }
                if (entity == null ||
                    !entity.isEligibleLocalSpotifySyncPlaylist(playlistId, expectedImportSourceId)
                ) {
                    errorText = failedText
                    return@launch
                }
                if (currentPlan.additions.isNotEmpty()) {
                    val early = withContext(Dispatchers.IO) { manager.loadPlaylistSyncSnapshot(spotifyPlaylistUri) }
                    if (SpotifyPlaylistSync.fingerprint(early.tracks) != currentPlan.fingerprint) {
                        errorText = staleText
                        return@launch
                    }
                }
                val resolved: Map<Int, SongItem> =
                    if (currentPlan.additions.isEmpty()) {
                        emptyMap()
                    } else {
                        val batch =
                            withContext(Dispatchers.IO) {
                                importManager.resolveImportTracksDetailed(
                                    tracks = currentPlan.additions.map { it.toCsvTrack() },
                                    destination = PlaylistImportManager.Destination.EXISTING(entity),
                                    provider = ImportSourceType.SPOTIFY,
                                )
                            }
                        if (batch.pendingTracks.isNotEmpty() || batch.matches.size != currentPlan.additions.size) {
                            errorText = incompleteText
                            return@launch
                        }
                        currentPlan.additions
                            .mapIndexed { index, addition ->
                                addition.occurrenceIndex to batch.matches[index].second
                            }.toMap()
                    }
                val fresh = withContext(Dispatchers.IO) { manager.loadPlaylistSyncSnapshot(spotifyPlaylistUri) }
                if (SpotifyPlaylistSync.fingerprint(fresh.tracks) != currentPlan.fingerprint) {
                    errorText = staleText
                    return@launch
                }
                val entityBeforeWrite = withContext(Dispatchers.IO) { database.dao().playlistEntityById(playlistId) }
                if (entityBeforeWrite == null ||
                    !entityBeforeWrite.isEligibleLocalSpotifySyncPlaylist(playlistId, expectedImportSourceId)
                ) {
                    errorText = failedText
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    importManager.applySpotifyPlaylistSync(entityBeforeWrite, currentPlan, resolved).getOrThrow()
                }
                Toast.makeText(context, if (currentPlan.hasChanges) appliedText else referenceSavedText, Toast.LENGTH_SHORT).show()
                onDismiss()
            } catch (error: CancellationException) {
                throw error
            } catch (error: SpotifyPlaylistSyncException) {
                errorText =
                    when (error.kind) {
                        SpotifySyncErrorKind.AMBIGUOUS -> ambiguousText
                        SpotifySyncErrorKind.STALE_REMOTE, SpotifySyncErrorKind.STALE_LOCAL -> staleText
                        SpotifySyncErrorKind.RESOLUTION_INCOMPLETE -> incompleteText
                        else -> failedText
                    }
            } catch (_: Exception) {
                errorText = failedText
            } finally {
                applying = false
            }
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { if (!applying) onDismiss() },
        sheetState = sheetState,
        containerColor = MetrofyColors.SheetBackground,
        dragHandle = null,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 640.dp)
                    .navigationBarsPadding()
                    .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
        ) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(width = 36.dp, height = 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MetrofyColors.SheetHandle),
                )
            }
            Text(
                text = stringResource(Res.string.spotify_sync_playlist_title),
                color = MetrofyColors.TextPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (playlistName.isNotBlank()) {
                Text(
                    text = playlistName,
                    color = MetrofyColors.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            val currentPlan = plan
            if (loading) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(color = MetrofyColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.size(10.dp))
                    Text(stringResource(Res.string.spotify_sync_loading), color = MetrofyColors.TextSecondary, fontSize = 14.sp)
                }
            } else if (errorText != null) {
                Text(errorText.orEmpty(), color = MetrofyColors.TextSecondary, fontSize = 14.sp)
                TextButton(onClick = { reloadKey++ }) {
                    Text(stringResource(Res.string.try_again), color = MetrofyColors.Accent)
                }
            } else if (currentPlan != null) {
                val conflictsText =
                    if (currentPlan.hasConflicts) {
                        stringResource(Res.string.spotify_sync_conflicts, currentPlan.conflicts.size)
                    } else {
                        null
                    }
                Text(
                    text =
                        stringResource(
                            Res.string.spotify_sync_summary,
                            currentPlan.additions.size,
                            currentPlan.removals.size,
                            currentPlan.orderChanges,
                            currentPlan.localOnlyMappingIds.size,
                        ),
                    color = MetrofyColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
                if (conflictsText != null) {
                    Text(
                        text = conflictsText,
                        color = MetrofyColors.Accent,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                if (!currentPlan.hasChanges && !currentPlan.hasConflicts) {
                    Text(
                        text = stringResource(Res.string.spotify_sync_no_changes),
                        color = MetrofyColors.TextSecondary,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                } else {
                    LazyColumn(modifier = Modifier.weight(1f, fill = false).padding(top = 10.dp)) {
                        if (currentPlan.conflicts.isNotEmpty()) {
                            item(key = "conflicts-label") {
                                SyncSectionTitle(stringResource(Res.string.spotify_sync_conflicts_label))
                            }
                            items(currentPlan.conflicts) { conflict ->
                                SyncRowText(
                                    when (conflict.kind) {
                                        SpotifySyncConflictKind.LOCAL_ORDER_CHANGED -> {
                                            stringResource(
                                                Res.string.spotify_sync_conflict_local_order,
                                            )
                                        }

                                        SpotifySyncConflictKind.LOCAL_ROW_REMOVED -> {
                                            stringResource(
                                                Res.string.spotify_sync_conflict_local_removed,
                                            )
                                        }
                                    },
                                )
                            }
                        }
                        if (currentPlan.additions.isNotEmpty()) {
                            item(key = "additions-label") {
                                SyncSectionTitle(stringResource(Res.string.spotify_sync_added_label))
                            }
                            items(currentPlan.additions, key = { "add:${it.occurrenceIndex}" }) { addition ->
                                SyncRowText(
                                    if (addition.artist.isBlank()) addition.title else "${addition.title} — ${addition.artist}",
                                )
                            }
                        }
                        if (currentPlan.removals.isNotEmpty()) {
                            item(key = "removals-label") {
                                SyncSectionTitle(stringResource(Res.string.spotify_sync_removed_label))
                            }
                            items(currentPlan.removals, key = { "rm:${it.mappingId}" }) { removal ->
                                SyncRowText(removalTitles[removal.songId] ?: removal.songId)
                            }
                        }
                        if (currentPlan.orderChanges > 0) {
                            item(key = "order-label") {
                                SyncSectionTitle(stringResource(Res.string.spotify_sync_reordered_label))
                            }
                            item(key = "order-value") {
                                SyncRowText(stringResource(Res.string.spotify_sync_reorder_count, currentPlan.orderChanges))
                            }
                        }
                        if (currentPlan.localOnlyMappingIds.isNotEmpty()) {
                            item(key = "local-label") {
                                SyncSectionTitle(stringResource(Res.string.spotify_sync_local_label))
                            }
                            item(key = "local-count") {
                                SyncRowText(currentPlan.localOnlyMappingIds.size.toString())
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss, enabled = !applying) {
                    Text(stringResource(Res.string.spotify_sync_keep), color = MetrofyColors.TextSecondary)
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = ::applyPlan,
                    enabled =
                        !loading && !applying && errorText == null &&
                            plan?.let { it.hasChanges || it.needsBaseline } == true,
                ) {
                    val label =
                        if (currentPlan != null && !currentPlan.hasChanges && currentPlan.needsBaseline) {
                            Res.string.spotify_sync_save_reference
                        } else {
                            Res.string.spotify_sync_apply
                        }
                    Text(stringResource(label), color = MetrofyColors.Accent)
                }
            }
        }
    }
}

@Composable
private fun SyncSectionTitle(text: String) {
    Text(
        text = text,
        color = MetrofyColors.TextSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
    )
}

@Composable
private fun SyncRowText(text: String) {
    Text(
        text = text,
        color = MetrofyColors.TextPrimary,
        fontSize = 14.sp,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(vertical = 3.dp),
    )
}
