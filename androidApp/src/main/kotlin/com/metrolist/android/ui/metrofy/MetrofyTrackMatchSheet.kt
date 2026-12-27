package com.metrolist.android.ui.metrofy

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.close
import com.metrolist.shared.generated.resources.error_unknown
import com.metrolist.shared.generated.resources.import_fix_match
import com.metrolist.shared.generated.resources.import_match_alternatives
import com.metrolist.shared.generated.resources.import_match_current
import com.metrolist.shared.generated.resources.import_match_invalid_link
import com.metrolist.shared.generated.resources.import_match_no_results
import com.metrolist.shared.generated.resources.import_match_paste_url_apply
import com.metrolist.shared.generated.resources.import_match_percent
import com.metrolist.shared.generated.resources.import_match_reset_auto
import com.metrolist.shared.generated.resources.import_match_reset_done
import com.metrolist.shared.generated.resources.import_match_reset_not_found
import com.metrolist.shared.generated.resources.import_match_search_failed
import com.metrolist.shared.generated.resources.import_match_search_placeholder
import com.metrolist.shared.generated.resources.import_match_search_rate_limited
import com.metrolist.shared.generated.resources.import_match_updated
import com.metrolist.shared.generated.resources.import_review_all_done
import com.metrolist.shared.generated.resources.import_review_confirm_this
import com.metrolist.shared.generated.resources.import_review_original_label
import com.metrolist.shared.generated.resources.import_review_save_for_later
import com.metrolist.shared.generated.resources.import_review_search_other
import com.metrolist.shared.generated.resources.import_review_skip
import com.metrolist.shared.generated.resources.import_review_status_doubtful
import com.metrolist.shared.generated.resources.import_review_status_not_found
import com.metrolist.shared.generated.resources.import_review_status_other_version
import com.metrolist.shared.generated.resources.import_review_status_pending
import com.metrolist.shared.generated.resources.import_review_step_counter
import com.metrolist.shared.generated.resources.import_review_suggested_label
import com.metrolist.shared.generated.resources.import_review_title
import com.metrolist.shared.generated.resources.search
import com.metrolist.shared.generated.resources.unknown
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.displayThumbnailUrl
import com.metrolist.shared.playlistimport.ImportManualMatchOverrides
import com.metrolist.shared.playlistimport.ImportSourceType
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.playlistimport.SongMatchEngine
import com.metrolist.shared.playlistimport.TrackMatchScorer
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.metrofy.MetrofyColors
import com.metrolist.shared.ui.metrofy.MetrofyIconButton
import com.metrolist.shared.utils.formatDuration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

private val ReviewWarning = Color(0xFFE5A50A)
private const val FAVORITES_IMPORT_ID = "favorites"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetrofyTrackMatchSheet(
    track: PlaylistImportManager.CsvTrack,
    playlistId: String,
    provider: ImportSourceType,
    trackKey: String,
    currentSong: SongItem?,
    mappingId: Int? = null,
    suggestedSong: SongItem? = null,
    onMatched: (SongItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val database: MusicDatabase = koinInject()
    val playlistImportManager =
        remember(database) {
            PlaylistImportManager(database, GlobalYouTubeRepository.instance)
        }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val previewPlayer = rememberMetrofyTrackPreviewPlayer()
    val updatedText = stringResource(Res.string.import_match_updated)
    val resetDoneText = stringResource(Res.string.import_match_reset_done)
    val resetNotFoundText = stringResource(Res.string.import_match_reset_not_found)
    val invalidLinkText = stringResource(Res.string.import_match_invalid_link)
    val errorUnknownText = stringResource(Res.string.error_unknown)
    val unknownArtist = stringResource(Res.string.unknown)

    var query by remember { mutableStateOf("") }
    var candidates by remember { mutableStateOf<List<PlaylistImportManager.MatchCandidateOption>?>(null) }
    var searchLoading by remember { mutableStateOf(true) }
    var searchErrorRes by remember { mutableStateOf<StringResource?>(null) }
    var isSaving by remember { mutableStateOf(false) }
    var searchGeneration by remember { mutableIntStateOf(0) }
    val parsedVideoId = remember(query) { PlaylistImportManager.parseYouTubeVideoId(query) }

    fun requestSearch(customQuery: String?) {
        if (isSaving) return
        val generation = ++searchGeneration
        searchLoading = true
        val trimmedQuery = customQuery?.trim()?.takeIf { it.isNotEmpty() }
        scope.launch {
            val result =
                runImportIo {
                    playlistImportManager.searchMatchCandidatesDetailed(
                        track = track,
                        customQuery = trimmedQuery,
                    )
                }.getOrNull()
            if (generation != searchGeneration) return@launch
            val results = result?.candidates.orEmpty()
            candidates =
                if (trimmedQuery == null) {
                    results.withSuggested(track, suggestedSong)
                } else {
                    results
                }
            searchErrorRes =
                when {
                    result == null -> {
                        Res.string.import_match_search_failed
                    }

                    result.failed -> {
                        if (result.rateLimited) {
                            Res.string.import_match_search_rate_limited
                        } else {
                            Res.string.import_match_search_failed
                        }
                    }

                    else -> {
                        null
                    }
                }
            searchLoading = false
        }
    }

    fun applyMatch(song: SongItem) {
        if (isSaving) return
        previewPlayer.stop()
        isSaving = true
        scope.launch {
            try {
                val applied =
                    runImportIo {
                        playlistImportManager.overrideImportedTrackMatch(
                            playlistId = playlistId,
                            provider = provider,
                            trackKey = trackKey,
                            oldSongId = currentSong?.id,
                            newSong = song,
                            mappingId = mappingId,
                        )
                    }.getOrDefault(false)
                if (applied) {
                    Toast.makeText(context, updatedText, Toast.LENGTH_SHORT).show()
                    searchGeneration++
                    onMatched(song)
                    onDismiss()
                } else {
                    Toast.makeText(context, errorUnknownText, Toast.LENGTH_SHORT).show()
                }
            } finally {
                isSaving = false
            }
        }
    }

    fun applyYouTubeLink() {
        if (isSaving) return
        previewPlayer.stop()
        isSaving = true
        val input = query
        scope.launch {
            try {
                val resolvedSong =
                    runImportIo {
                        playlistImportManager.resolveYouTubeUrlOrId(input)
                    }.getOrNull()
                if (resolvedSong == null) {
                    Toast.makeText(context, invalidLinkText, Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val applied =
                    runImportIo {
                        playlistImportManager.overrideImportedTrackMatch(
                            playlistId = playlistId,
                            provider = provider,
                            trackKey = trackKey,
                            oldSongId = currentSong?.id,
                            newSong = resolvedSong,
                            mappingId = mappingId,
                        )
                    }.getOrDefault(false)
                if (applied) {
                    Toast.makeText(context, updatedText, Toast.LENGTH_SHORT).show()
                    searchGeneration++
                    onMatched(resolvedSong)
                    onDismiss()
                } else {
                    Toast.makeText(context, invalidLinkText, Toast.LENGTH_SHORT).show()
                }
            } finally {
                isSaving = false
            }
        }
    }

    fun resetToAutomatic() {
        if (isSaving) return
        previewPlayer.stop()
        isSaving = true
        scope.launch {
            try {
                val autoSong =
                    runImportIo {
                        playlistImportManager.resetImportedTrackMatch(
                            playlistId = playlistId,
                            provider = provider,
                            track = track,
                            trackKey = trackKey,
                            currentSongId = currentSong?.id,
                            mappingId = mappingId,
                        )
                    }.getOrNull()
                if (autoSong != null) {
                    Toast.makeText(context, resetDoneText, Toast.LENGTH_SHORT).show()
                    searchGeneration++
                    onMatched(autoSong)
                    onDismiss()
                } else {
                    Toast.makeText(context, resetNotFoundText, Toast.LENGTH_SHORT).show()
                }
            } finally {
                isSaving = false
            }
        }
    }

    LaunchedEffect(trackKey, track.title, track.artist) {
        requestSearch(null)
    }

    val hasOverride = ImportManualMatchOverrides.hasOverride(provider.name, trackKey)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = {
            previewPlayer.stop()
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = MetrofyColors.SheetBackground,
        dragHandle = null,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
        ) {
            MetrofySheetHandle()
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(Res.string.import_fix_match),
                        color = MetrofyColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${track.title} • ${track.artist.ifBlank { unknownArtist }}",
                        color = MetrofyColors.TextSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                MetrofyIconButton(
                    icon = MetrofyIcons.Close,
                    contentDescription = stringResource(Res.string.close),
                    onClick = {
                        previewPlayer.stop()
                        onDismiss()
                    },
                )
            }
            Spacer(Modifier.height(12.dp))

            currentSong?.let { song ->
                val previewKey = "match-current:${song.id}"
                Text(
                    text = stringResource(Res.string.import_match_current),
                    color = MetrofyColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MetrofyColors.Elevated)
                            .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        url = song.displayThumbnailUrl,
                        contentDescription = song.title,
                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)),
                        contentScale = ContentScale.Crop,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = song.title,
                            color = MetrofyColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = songSubtitle(song),
                            color = MetrofyColors.TextSecondary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    MetrofyPreviewListenButton(
                        key = previewKey,
                        player = previewPlayer,
                        onClick = { previewPlayer.toggleSongPreview(previewKey, song) },
                    )
                }
                Spacer(Modifier.height(10.dp))
            }

            if (currentSong != null || hasOverride) {
                Surface(
                    onClick = { resetToAutomatic() },
                    enabled = !isSaving,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(50),
                    color = MetrofyColors.Elevated,
                    contentColor = MetrofyColors.TextPrimary,
                    border = BorderStroke(1.dp, MetrofyColors.Divider),
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(Res.string.import_match_reset_auto),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        text = stringResource(Res.string.import_match_search_placeholder),
                        color = MetrofyColors.TextSecondary,
                        fontSize = 14.sp,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = MetrofyIcons.SearchOutline,
                        contentDescription = null,
                        tint = MetrofyColors.TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                },
                trailingIcon =
                    if (query.isNotEmpty()) {
                        {
                            IconButton(
                                onClick = { query = "" },
                            ) {
                                Icon(
                                    imageVector = MetrofyIcons.Close,
                                    contentDescription = stringResource(Res.string.cancel),
                                    tint = MetrofyColors.TextSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    } else {
                        null
                    },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                textStyle = TextStyle(color = MetrofyColors.TextPrimary, fontSize = 15.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions =
                    KeyboardActions(
                        onSearch = {
                            if (parsedVideoId != null) {
                                applyYouTubeLink()
                            } else if (query.isNotBlank()) {
                                requestSearch(query)
                            }
                        },
                    ),
                colors =
                    OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MetrofyColors.Elevated,
                        unfocusedContainerColor = MetrofyColors.Elevated,
                        disabledContainerColor = MetrofyColors.Elevated,
                        focusedBorderColor = MetrofyColors.Accent,
                        unfocusedBorderColor = MetrofyColors.Divider,
                        disabledBorderColor = MetrofyColors.Divider,
                        focusedTextColor = MetrofyColors.TextPrimary,
                        unfocusedTextColor = MetrofyColors.TextPrimary,
                        disabledTextColor = MetrofyColors.TextSecondary,
                        cursorColor = MetrofyColors.Accent,
                        focusedPlaceholderColor = MetrofyColors.TextSecondary,
                        unfocusedPlaceholderColor = MetrofyColors.TextSecondary,
                    ),
            )

            if (parsedVideoId != null) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    onClick = { applyYouTubeLink() },
                    enabled = !isSaving,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(50),
                    color = MetrofyColors.Accent,
                    contentColor = MetrofyColors.OnAccent,
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(Res.string.import_match_paste_url_apply),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            } else if (query.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    onClick = { requestSearch(query) },
                    enabled = !isSaving && !searchLoading,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(50),
                    color = MetrofyColors.Elevated,
                    contentColor = MetrofyColors.TextPrimary,
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = MetrofyIcons.SearchOutline,
                            contentDescription = null,
                            tint = MetrofyColors.TextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(Res.string.search),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(Res.string.import_match_alternatives),
                color = MetrofyColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))

            val visibleCandidates = candidates
            when {
                searchLoading -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            color = MetrofyColors.Accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }

                visibleCandidates.isNullOrEmpty() -> {
                    val errorRes = searchErrorRes
                    Text(
                        text = stringResource(errorRes ?: Res.string.import_match_no_results),
                        color = if (errorRes != null) ReviewWarning else MetrofyColors.TextSecondary,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                    )
                }

                else -> {
                    LazyColumn(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(visibleCandidates) { option ->
                            MetrofyMatchCandidateRow(
                                option = option,
                                isCurrent = option.song.id == currentSong?.id,
                                enabled = !isSaving,
                                previewKey = "match-candidate:${option.song.id}",
                                previewPlayer = previewPlayer,
                                onClick = { applyMatch(option.song) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetrofyImportReviewSheet(
    entries: List<PlaylistImportManager.TrackReviewEntry>,
    fallbackPlaylistId: String?,
    fallbackProvider: ImportSourceType?,
    onDismiss: () -> Unit,
    playlistTitle: String? = null,
    coverUrl: String? = null,
    reviewBatchId: String? = null,
) {
    val database: MusicDatabase = koinInject()
    val playlistImportManager =
        remember(database) {
            PlaylistImportManager(database, GlobalYouTubeRepository.instance)
        }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val previewPlayer = rememberMetrofyTrackPreviewPlayer()
    val updatedText = stringResource(Res.string.import_match_updated)
    val errorUnknownText = stringResource(Res.string.error_unknown)
    val unknownArtist = stringResource(Res.string.unknown)
    val remainingEntries =
        remember(reviewBatchId, entries.size) {
            mutableStateListOf<PlaylistImportManager.TrackReviewEntry>().apply { addAll(entries) }
        }
    var currentIndex by remember { mutableIntStateOf(0) }
    var editingEntry by remember { mutableStateOf<PlaylistImportManager.TrackReviewEntry?>(null) }
    var isApplying by remember { mutableStateOf(false) }
    val batchId = reviewBatchId ?: "review-${fallbackPlaylistId ?: playlistTitle ?: "batch"}"
    val allDone = remainingEntries.isEmpty()

    fun persistRemaining() {
        if (remainingEntries.isEmpty()) {
            MetrofyPendingReviewStore.remove(context, batchId)
            return
        }
        MetrofyPendingReviewStore.save(
            context,
            PendingReviewBatch(
                id = batchId,
                playlistId = fallbackPlaylistId,
                playlistTitle = playlistTitle.orEmpty(),
                provider = fallbackProvider,
                coverUrl = coverUrl,
                entries = remainingEntries.toList(),
            ),
        )
    }

    fun removeEntryAndAdvance(entry: PlaylistImportManager.TrackReviewEntry) {
        val index =
            remainingEntries.indexOfFirst { it === entry }.takeIf { it >= 0 }
                ?: remainingEntries.indexOf(entry)
        if (index >= 0) {
            remainingEntries.removeAt(index)
            currentIndex =
                when {
                    remainingEntries.isEmpty() -> 0
                    index >= remainingEntries.size -> 0
                    else -> index
                }
        }
        persistRemaining()
    }

    fun confirmEntry(entry: PlaylistImportManager.TrackReviewEntry) {
        val suggestedSong = entry.song ?: return
        if (isApplying) return
        previewPlayer.stop()
        if (entry.confidence == SongMatchEngine.Confidence.DOUBTFUL) {
            removeEntryAndAdvance(entry)
            return
        }
        val targetPlaylistId = normalizeReviewPlaylistId(entry.playlistId ?: fallbackPlaylistId)
        if (targetPlaylistId == null) {
            Toast.makeText(context, errorUnknownText, Toast.LENGTH_SHORT).show()
            return
        }
        val targetProvider = entry.provider ?: fallbackProvider ?: ImportSourceType.FILE_OR_TEXT
        val trackKey = entry.track.matchKey()
        isApplying = true
        scope.launch {
            try {
                val applied =
                    runImportIo {
                        playlistImportManager.overrideImportedTrackMatch(
                            playlistId = targetPlaylistId,
                            provider = targetProvider,
                            trackKey = trackKey,
                            oldSongId = null,
                            newSong = suggestedSong,
                        )
                    }.getOrDefault(false)
                if (applied) {
                    Toast.makeText(context, updatedText, Toast.LENGTH_SHORT).show()
                    removeEntryAndAdvance(entry)
                } else {
                    Toast.makeText(context, errorUnknownText, Toast.LENGTH_SHORT).show()
                }
            } finally {
                isApplying = false
            }
        }
    }

    fun openMatchFor(entry: PlaylistImportManager.TrackReviewEntry) {
        if (isApplying) return
        val targetPlaylistId = normalizeReviewPlaylistId(entry.playlistId ?: fallbackPlaylistId)
        if (targetPlaylistId == null) {
            Toast.makeText(context, errorUnknownText, Toast.LENGTH_SHORT).show()
            return
        }
        previewPlayer.stop()
        editingEntry = entry
    }

    fun skipCurrent() {
        if (isApplying || remainingEntries.isEmpty()) return
        previewPlayer.stop()
        val index = currentIndex.coerceIn(0, remainingEntries.lastIndex)
        currentIndex = if (index >= remainingEntries.lastIndex) 0 else index + 1
    }

    fun closeSheet() {
        previewPlayer.stop()
        onDismiss()
    }

    fun saveAndDismiss() {
        previewPlayer.stop()
        persistRemaining()
        onDismiss()
    }

    LaunchedEffect(allDone, reviewBatchId) {
        if (allDone && reviewBatchId != null) {
            MetrofyPendingReviewStore.remove(context, reviewBatchId)
        }
    }

    val editing = editingEntry
    val editingPlaylistId = editing?.let { normalizeReviewPlaylistId(it.playlistId ?: fallbackPlaylistId) }
    if (editing != null && editingPlaylistId != null) {
        val key = editing.track.matchKey()
        val targetProvider = editing.provider ?: fallbackProvider ?: ImportSourceType.FILE_OR_TEXT
        MetrofyTrackMatchSheet(
            track = editing.track,
            playlistId = editingPlaylistId,
            provider = targetProvider,
            trackKey = key,
            currentSong = editing.song.takeIf { editing.confidence == SongMatchEngine.Confidence.DOUBTFUL },
            suggestedSong = editing.song.takeIf { editing.confidence == SongMatchEngine.Confidence.OTHER_VERSION },
            onMatched = { _ -> removeEntryAndAdvance(editing) },
            onDismiss = { editingEntry = null },
        )
    } else {
        val safeIndex = if (allDone) 0 else currentIndex.coerceIn(0, remainingEntries.lastIndex)
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                if (allDone) {
                    closeSheet()
                } else {
                    saveAndDismiss()
                }
            },
            sheetState = sheetState,
            containerColor = MetrofyColors.SheetBackground,
            dragHandle = null,
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
            ) {
                MetrofySheetHandle()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(Res.string.import_review_title),
                            color = MetrofyColors.TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!allDone) {
                            Text(
                                text =
                                    stringResource(
                                        Res.string.import_review_step_counter,
                                        safeIndex + 1,
                                        remainingEntries.size,
                                    ),
                                color = MetrofyColors.TextSecondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    MetrofyIconButton(
                        icon = MetrofyIcons.Close,
                        contentDescription = stringResource(Res.string.close),
                        onClick = {
                            if (allDone) {
                                closeSheet()
                            } else {
                                saveAndDismiss()
                            }
                        },
                    )
                }
                Spacer(Modifier.height(12.dp))

                if (allDone) {
                    Text(
                        text = stringResource(Res.string.import_review_all_done),
                        color = MetrofyColors.TextSecondary,
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        onClick = { closeSheet() },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(50),
                        color = MetrofyColors.TextPrimary,
                        contentColor = MetrofyColors.Background,
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(Res.string.close),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                } else {
                    val entry = remainingEntries[safeIndex]
                    val suggestedSong = entry.song
                    val previewKey = "review:${entry.track.matchKey()}"
                    val statusRes =
                        when {
                            entry.pendingRetry -> {
                                Res.string.import_review_status_pending
                            }

                            entry.confidence == null -> {
                                Res.string.import_review_status_not_found
                            }

                            entry.confidence == SongMatchEngine.Confidence.OTHER_VERSION -> {
                                Res.string.import_review_status_other_version
                            }

                            else -> {
                                Res.string.import_review_status_doubtful
                            }
                        }
                    val statusColor =
                        when {
                            entry.pendingRetry || entry.confidence == SongMatchEngine.Confidence.OTHER_VERSION -> {
                                ReviewWarning
                            }

                            entry.confidence == null -> {
                                MetrofyColors.Negative
                            }

                            else -> {
                                MetrofyColors.TextSecondary
                            }
                        }

                    Text(
                        text = stringResource(Res.string.import_review_original_label),
                        color = MetrofyColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MetrofyColors.Elevated)
                                .padding(12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MetrofyColors.Background),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = MetrolistIcons.Outlined.MusicNote,
                                    contentDescription = null,
                                    tint = MetrofyColors.TextSecondary,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.track.title,
                                    color = MetrofyColors.TextPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = entry.track.artist.ifBlank { unknownArtist },
                                    color = MetrofyColors.TextSecondary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val originalMeta =
                                    listOfNotNull(
                                        entry.track.album.takeIf { it.isNotBlank() },
                                        entry.track.durationSeconds
                                            ?.takeIf { it > 0L }
                                            ?.let { formatDuration(it * 1000L) },
                                    ).joinToString(" • ")
                                if (originalMeta.isNotEmpty()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = originalMeta,
                                        color = MetrofyColors.TextSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text =
                                stringResource(
                                    if (suggestedSong != null) {
                                        Res.string.import_review_suggested_label
                                    } else {
                                        Res.string.import_review_status_not_found
                                    },
                                ),
                            color = MetrofyColors.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        if (suggestedSong != null) {
                            MetrofyStatusBadge(
                                text = stringResource(statusRes),
                                color = statusColor,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MetrofyColors.Elevated)
                                .padding(12.dp),
                    ) {
                        if (suggestedSong != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AsyncImage(
                                    url = suggestedSong.displayThumbnailUrl,
                                    contentDescription = suggestedSong.title,
                                    modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = suggestedSong.title,
                                        color = MetrofyColors.TextPrimary,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = songSubtitle(suggestedSong),
                                        color = MetrofyColors.TextSecondary,
                                        fontSize = 13.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            MetrofyPreviewListenButton(
                                key = previewKey,
                                player = previewPlayer,
                                onClick = { previewPlayer.toggleSongPreview(previewKey, suggestedSong) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier =
                                        Modifier
                                            .size(64.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MetrofyColors.Background),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = MetrofyIcons.SearchOutline,
                                        contentDescription = null,
                                        tint = MetrofyColors.TextSecondary,
                                        modifier = Modifier.size(28.dp),
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = stringResource(Res.string.import_review_status_not_found),
                                    color = MetrofyColors.Negative,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))

                    if (suggestedSong != null) {
                        Surface(
                            onClick = { confirmEntry(entry) },
                            enabled = !isApplying,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(50),
                            color = MetrofyColors.Accent,
                            contentColor = MetrofyColors.OnAccent,
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (isApplying) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = MetrofyColors.OnAccent,
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        imageVector = MetrofyIcons.CheckMark,
                                        contentDescription = null,
                                        tint = MetrofyColors.OnAccent,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(Res.string.import_review_confirm_this),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Surface(
                        onClick = { openMatchFor(entry) },
                        enabled = !isApplying,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(50),
                        color = MetrofyColors.Elevated,
                        contentColor = MetrofyColors.TextPrimary,
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = MetrofyIcons.SearchOutline,
                                contentDescription = null,
                                tint = MetrofyColors.TextPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(Res.string.import_review_search_other),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        onClick = { skipCurrent() },
                        enabled = !isApplying,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(50),
                        color = Color.Transparent,
                        contentColor = MetrofyColors.TextSecondary,
                        border = BorderStroke(1.dp, MetrofyColors.Divider),
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(Res.string.import_review_skip),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Surface(
                        onClick = { saveAndDismiss() },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(50),
                        color = MetrofyColors.Elevated,
                        contentColor = MetrofyColors.TextSecondary,
                        border = BorderStroke(1.dp, MetrofyColors.Divider),
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(Res.string.import_review_save_for_later),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetrofySheetHandle() {
    Box(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp),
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
}

@Composable
private fun MetrofyMatchCandidateRow(
    option: PlaylistImportManager.MatchCandidateOption,
    isCurrent: Boolean,
    enabled: Boolean,
    previewKey: String,
    previewPlayer: MetrofyTrackPreviewPlayer,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            url = option.song.displayThumbnailUrl,
            contentDescription = option.song.title,
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)),
            contentScale = ContentScale.Crop,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = option.song.title,
                color = if (isCurrent) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = songSubtitle(option.song),
                color = MetrofyColors.TextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(4.dp))
        MetrofyPreviewListenButton(
            key = previewKey,
            player = previewPlayer,
            onClick = { previewPlayer.toggleSongPreview(previewKey, option.song) },
        )
        Spacer(Modifier.width(6.dp))
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val confident =
                option.confidence == SongMatchEngine.Confidence.SURE || option.matchPercent >= 80
            Box(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (confident) {
                                MetrofyColors.Accent.copy(alpha = 0.18f)
                            } else {
                                MetrofyColors.Elevated
                            },
                        ).padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = stringResource(Res.string.import_match_percent, option.matchPercent),
                    color = if (confident) MetrofyColors.Accent else MetrofyColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
            if (option.confidence == SongMatchEngine.Confidence.OTHER_VERSION) {
                Text(
                    text = stringResource(Res.string.import_review_status_other_version),
                    color = MetrofyColors.TextSecondary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MetrofyStatusBadge(
    text: String,
    color: Color,
) {
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(50))
                .background(color.copy(alpha = 0.16f))
                .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun normalizeReviewPlaylistId(playlistId: String?): String? =
    if (playlistId == FAVORITES_IMPORT_ID) PlaylistEntity.LIKED_PLAYLIST_ID else playlistId

private fun List<PlaylistImportManager.MatchCandidateOption>.withSuggested(
    track: PlaylistImportManager.CsvTrack,
    suggestedSong: SongItem?,
): List<PlaylistImportManager.MatchCandidateOption> {
    if (suggestedSong == null || any { it.song.id == suggestedSong.id }) return this
    val suggested =
        PlaylistImportManager.MatchCandidateOption(
            song = suggestedSong,
            matchPercent = TrackMatchScorer.scoreCandidate(track, suggestedSong).coerceIn(0, 100),
            confidence = SongMatchEngine.Confidence.OTHER_VERSION,
        )
    return listOf(suggested) + this
}

private fun songSubtitle(song: SongItem): String {
    val artists = song.artists.joinToString(", ") { it.name }
    val duration =
        song.duration
            ?.takeIf { it > 0L }
            ?.let { formatDuration(it * 1000L) }
            .orEmpty()
    return listOf(artists, duration).filter { it.isNotBlank() }.joinToString(" • ")
}

private suspend fun <T> runImportIo(block: suspend () -> T): Result<T> =
    withContext(Dispatchers.IO) {
        try {
            Result.success(block())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
