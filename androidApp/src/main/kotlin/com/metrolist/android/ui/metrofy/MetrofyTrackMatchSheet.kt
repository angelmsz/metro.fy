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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.mutableStateMapOf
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
import com.metrolist.shared.generated.resources.import_review_added_as
import com.metrolist.shared.generated.resources.import_review_fixed
import com.metrolist.shared.generated.resources.import_review_status_doubtful
import com.metrolist.shared.generated.resources.import_review_status_not_found
import com.metrolist.shared.generated.resources.import_review_status_other_version
import com.metrolist.shared.generated.resources.import_review_status_pending
import com.metrolist.shared.generated.resources.import_review_subtitle
import com.metrolist.shared.generated.resources.import_review_suggested
import com.metrolist.shared.generated.resources.import_review_title
import com.metrolist.shared.generated.resources.import_review_use_suggestion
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
import com.metrolist.shared.ui.metrofy.SpotifyColors
import com.metrolist.shared.ui.metrofy.SpotifyIconButton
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
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SpotifyColors.SheetBackground,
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
                        color = SpotifyColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${track.title} • ${track.artist.ifBlank { unknownArtist }}",
                        color = SpotifyColors.TextSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                SpotifyIconButton(
                    icon = MetrofyIcons.Close,
                    contentDescription = stringResource(Res.string.close),
                    onClick = onDismiss,
                )
            }
            Spacer(Modifier.height(12.dp))

            currentSong?.let { song ->
                Text(
                    text = stringResource(Res.string.import_match_current),
                    color = SpotifyColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SpotifyColors.Elevated)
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
                            color = SpotifyColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = songSubtitle(song),
                            color = SpotifyColors.TextSecondary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            if (currentSong != null || hasOverride) {
                Surface(
                    onClick = { resetToAutomatic() },
                    enabled = !isSaving,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(50),
                    color = SpotifyColors.Elevated,
                    contentColor = SpotifyColors.TextPrimary,
                    border = BorderStroke(1.dp, SpotifyColors.Divider),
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
                        color = SpotifyColors.TextSecondary,
                        fontSize = 14.sp,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = MetrofyIcons.SearchOutline,
                        contentDescription = null,
                        tint = SpotifyColors.TextSecondary,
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
                                    tint = SpotifyColors.TextSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    } else {
                        null
                    },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                textStyle = TextStyle(color = SpotifyColors.TextPrimary, fontSize = 15.sp),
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
                        focusedContainerColor = SpotifyColors.Elevated,
                        unfocusedContainerColor = SpotifyColors.Elevated,
                        disabledContainerColor = SpotifyColors.Elevated,
                        focusedBorderColor = SpotifyColors.Accent,
                        unfocusedBorderColor = SpotifyColors.Divider,
                        disabledBorderColor = SpotifyColors.Divider,
                        focusedTextColor = SpotifyColors.TextPrimary,
                        unfocusedTextColor = SpotifyColors.TextPrimary,
                        disabledTextColor = SpotifyColors.TextSecondary,
                        cursorColor = SpotifyColors.Accent,
                        focusedPlaceholderColor = SpotifyColors.TextSecondary,
                        unfocusedPlaceholderColor = SpotifyColors.TextSecondary,
                    ),
            )

            if (parsedVideoId != null) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    onClick = { applyYouTubeLink() },
                    enabled = !isSaving,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(50),
                    color = SpotifyColors.Accent,
                    contentColor = SpotifyColors.OnAccent,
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
                    color = SpotifyColors.Elevated,
                    contentColor = SpotifyColors.TextPrimary,
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = MetrofyIcons.SearchOutline,
                            contentDescription = null,
                            tint = SpotifyColors.TextPrimary,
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
                color = SpotifyColors.TextPrimary,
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
                            color = SpotifyColors.Accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }

                visibleCandidates.isNullOrEmpty() -> {
                    val errorRes = searchErrorRes
                    Text(
                        text = stringResource(errorRes ?: Res.string.import_match_no_results),
                        color = if (errorRes != null) ReviewWarning else SpotifyColors.TextSecondary,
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
) {
    val database: MusicDatabase = koinInject()
    val playlistImportManager =
        remember(database) {
            PlaylistImportManager(database, GlobalYouTubeRepository.instance)
        }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val updatedText = stringResource(Res.string.import_match_updated)
    val errorUnknownText = stringResource(Res.string.error_unknown)
    val fixedSongsByKey = remember { mutableStateMapOf<String, SongItem>() }
    var editingEntry by remember { mutableStateOf<PlaylistImportManager.TrackReviewEntry?>(null) }
    var applyingKey by remember { mutableStateOf<String?>(null) }

    val editing = editingEntry
    if (editing != null) {
        val key = editing.track.matchKey()
        val targetPlaylistId = normalizeReviewPlaylistId(editing.playlistId ?: fallbackPlaylistId)
        if (targetPlaylistId != null) {
            val targetProvider = editing.provider ?: fallbackProvider ?: ImportSourceType.FILE_OR_TEXT
            MetrofyTrackMatchSheet(
                track = editing.track,
                playlistId = targetPlaylistId,
                provider = targetProvider,
                trackKey = key,
                currentSong =
                    fixedSongsByKey[key]
                        ?: editing.song.takeIf { editing.confidence == SongMatchEngine.Confidence.DOUBTFUL },
                suggestedSong = editing.song.takeIf { editing.confidence == SongMatchEngine.Confidence.OTHER_VERSION },
                onMatched = { chosen -> fixedSongsByKey[key] = chosen },
                onDismiss = { editingEntry = null },
            )
        }
    } else {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            containerColor = SpotifyColors.SheetBackground,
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
                            text = stringResource(Res.string.import_review_title),
                            color = SpotifyColors.TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(Res.string.import_review_subtitle),
                            color = SpotifyColors.TextSecondary,
                            fontSize = 13.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    SpotifyIconButton(
                        icon = MetrofyIcons.Close,
                        contentDescription = stringResource(Res.string.close),
                        onClick = onDismiss,
                    )
                }
                Spacer(Modifier.height(12.dp))

                LazyColumn(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(max = 440.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(entries) { entry ->
                        val key = entry.track.matchKey()
                        val fixedSong = fixedSongsByKey[key]
                        val targetPlaylistId = normalizeReviewPlaylistId(entry.playlistId ?: fallbackPlaylistId)
                        val targetProvider = entry.provider ?: fallbackProvider ?: ImportSourceType.FILE_OR_TEXT
                        MetrofyReviewEntryRow(
                            entry = entry,
                            fixedSong = fixedSong,
                            targetPlaylistId = targetPlaylistId,
                            applying = applyingKey == key,
                            onEdit = { editingEntry = entry },
                            onUseSuggestion = { suggested ->
                                if (targetPlaylistId != null && applyingKey == null) {
                                    applyingKey = key
                                    scope.launch {
                                        try {
                                            val applied =
                                                runImportIo {
                                                    playlistImportManager.overrideImportedTrackMatch(
                                                        playlistId = targetPlaylistId,
                                                        provider = targetProvider,
                                                        trackKey = key,
                                                        oldSongId = null,
                                                        newSong = suggested,
                                                    )
                                                }.getOrDefault(false)
                                            if (applied) {
                                                fixedSongsByKey[key] = suggested
                                                Toast.makeText(context, updatedText, Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(context, errorUnknownText, Toast.LENGTH_SHORT).show()
                                            }
                                        } finally {
                                            applyingKey = null
                                        }
                                    }
                                }
                            },
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Surface(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(50),
                    color = SpotifyColors.TextPrimary,
                    contentColor = SpotifyColors.Background,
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
                    .background(SpotifyColors.SheetHandle),
        )
    }
}

@Composable
private fun MetrofyMatchCandidateRow(
    option: PlaylistImportManager.MatchCandidateOption,
    isCurrent: Boolean,
    enabled: Boolean,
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
                color = if (isCurrent) SpotifyColors.Accent else SpotifyColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = songSubtitle(option.song),
                color = SpotifyColors.TextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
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
                                SpotifyColors.Accent.copy(alpha = 0.18f)
                            } else {
                                SpotifyColors.Elevated
                            },
                        ).padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = stringResource(Res.string.import_match_percent, option.matchPercent),
                    color = if (confident) SpotifyColors.Accent else SpotifyColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
            if (option.confidence == SongMatchEngine.Confidence.OTHER_VERSION) {
                Text(
                    text = stringResource(Res.string.import_review_status_other_version),
                    color = SpotifyColors.TextSecondary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MetrofyReviewEntryRow(
    entry: PlaylistImportManager.TrackReviewEntry,
    fixedSong: SongItem?,
    targetPlaylistId: String?,
    applying: Boolean,
    onEdit: () -> Unit,
    onUseSuggestion: (SongItem) -> Unit,
) {
    val unknownArtist = stringResource(Res.string.unknown)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(SpotifyColors.Elevated)
                .clickable(enabled = targetPlaylistId != null, onClick = onEdit)
                .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.track.title,
                    color = SpotifyColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = entry.track.artist.ifBlank { unknownArtist },
                    color = SpotifyColors.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            when {
                fixedSong != null -> {
                    MetrofyStatusBadge(
                        text = stringResource(Res.string.import_review_fixed),
                        color = SpotifyColors.Accent,
                    )
                }

                entry.pendingRetry -> {
                    MetrofyStatusBadge(
                        text = stringResource(Res.string.import_review_status_pending),
                        color = ReviewWarning,
                    )
                }

                entry.confidence == null -> {
                    MetrofyStatusBadge(
                        text = stringResource(Res.string.import_review_status_not_found),
                        color = SpotifyColors.Negative,
                    )
                }

                entry.confidence == SongMatchEngine.Confidence.OTHER_VERSION -> {
                    MetrofyStatusBadge(
                        text = stringResource(Res.string.import_review_status_other_version),
                        color = ReviewWarning,
                    )
                }

                else -> {
                    MetrofyStatusBadge(
                        text = stringResource(Res.string.import_review_status_doubtful),
                        color = SpotifyColors.TextSecondary,
                    )
                }
            }
        }

        when {
            fixedSong != null -> {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = fixedSong.title,
                    color = SpotifyColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = songSubtitle(fixedSong),
                    color = SpotifyColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            entry.confidence == SongMatchEngine.Confidence.OTHER_VERSION -> {
                val suggested = entry.song
                if (suggested != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text =
                            stringResource(
                                Res.string.import_review_suggested,
                                "${suggested.title} – ${suggested.artists.joinToString { it.name }}",
                            ),
                        color = SpotifyColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (targetPlaylistId != null) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            onClick = { onUseSuggestion(suggested) },
                            enabled = !applying,
                            shape = RoundedCornerShape(50),
                            color = SpotifyColors.Accent,
                            contentColor = SpotifyColors.OnAccent,
                        ) {
                            Text(
                                text = stringResource(Res.string.import_review_use_suggestion),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            entry.confidence == SongMatchEngine.Confidence.DOUBTFUL -> {
                val addedSong = entry.song
                if (addedSong != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text =
                            stringResource(
                                Res.string.import_review_added_as,
                                "${addedSong.title} – ${addedSong.artists.joinToString { it.name }}",
                            ),
                        color = SpotifyColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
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
            ?.let(::formatDuration)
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
