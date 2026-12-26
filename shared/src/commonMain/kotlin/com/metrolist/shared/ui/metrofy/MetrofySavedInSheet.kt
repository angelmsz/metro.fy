/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package com.metrolist.shared.ui.metrofy

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.db.entities.PlaylistSongMap
import com.metrolist.shared.db.upsertHistorySong
import com.metrolist.shared.db.withDatabaseTransaction
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.add_to_playlist
import com.metrolist.shared.generated.resources.android_auto_no_playlists
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.clear
import com.metrolist.shared.generated.resources.create_playlist
import com.metrolist.shared.generated.resources.done
import com.metrolist.shared.generated.resources.liked_songs
import com.metrolist.shared.generated.resources.new_playlist
import com.metrolist.shared.generated.resources.playlist_name
import com.metrolist.shared.generated.resources.saved_to_library
import com.metrolist.shared.generated.resources.search
import com.metrolist.shared.generated.resources.search_no_results
import com.metrolist.shared.generated.resources.song_count
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playlist.PlaylistChanges
import com.metrolist.shared.state.SongLikeState
import com.metrolist.shared.ui.components.ContainedLoadingIndicator
import com.metrolist.shared.ui.components.ModalBottomSheet
import com.metrolist.shared.ui.icons.MetrofyIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import kotlin.time.Clock

private val SELECTION_OUTLINE = Color(0xFF727272)

private val EXCLUDED_CURATION_PLAYLIST_IDS =
    setOf(
        PlaylistEntity.LIKED_PLAYLIST_ID,
        PlaylistEntity.DOWNLOADED_PLAYLIST_ID,
        PlaylistEntity.WEEKLY_MOST_PLAYLIST_ID,
        PlaylistEntity.MONTHLY_MOST_PLAYLIST_ID,
    )

@Composable
fun rememberIsSongSavedInLibrary(
    songId: String?,
    isLiked: Boolean,
): Boolean {
    val database = remember { KoinPlatform.getKoinOrNull()?.getOrNull<MusicDatabase>() }
    var playlistRevision by remember { mutableIntStateOf(0) }
    var inAnyPlaylist by remember(songId) { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        PlaylistChanges.flow.collect { playlistRevision++ }
    }

    LaunchedEffect(database, songId, playlistRevision) {
        if (database == null || songId.isNullOrBlank()) {
            inAnyPlaylist = false
            return@LaunchedEffect
        }
        inAnyPlaylist =
            try {
                withContext(Dispatchers.IO) {
                    database
                        .dao()
                        .playlistSongMaps(songId)
                        .any { it.playlistId !in EXCLUDED_CURATION_PLAYLIST_IDS }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                false
            }
    }

    return isLiked || inAnyPlaylist
}

@Composable
fun SpotifySavedInSheet(
    song: SongItem,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val database = remember { KoinPlatform.getKoinOrNull()?.getOrNull<MusicDatabase>() }
    val scope = rememberCoroutineScope()

    val allPlaylists by remember(database) {
        database?.dao()?.allPlaylists() ?: flowOf(emptyList())
    }.collectAsState(emptyList())

    val editablePlaylists =
        remember(allPlaylists) {
            allPlaylists
                .filter {
                    it.isEditable &&
                        (it.isLocal || it.browseId == null) &&
                        it.id !in EXCLUDED_CURATION_PLAYLIST_IDS
                }.sortedWith(
                    compareByDescending<PlaylistEntity> { it.lastUpdateTime }
                        .thenByDescending { it.createdAt }
                        .thenBy { it.name.lowercase() },
                )
        }

    val likedSongs by SongLikeState.likedSongsFlow.collectAsState()
    val initialLiked = remember(song.id) { SongLikeState.isLiked(song.id) }
    var likedSelected by remember(song.id) { mutableStateOf(initialLiked) }

    var initialPlaylistIds by remember(song.id) { mutableStateOf<Set<String>>(emptySet()) }
    var selectedPlaylistIds by remember(song.id) { mutableStateOf<Set<String>>(emptySet()) }
    var membershipInitialized by remember(song.id) { mutableStateOf(false) }
    var playlistCounts by remember(song.id) { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var playlistPreviewCovers by remember(song.id) { mutableStateOf<Map<String, String>>(emptyMap()) }

    var searchQuery by remember(song.id) { mutableStateOf("") }
    var showNewPlaylistInput by remember(song.id) { mutableStateOf(false) }
    var newPlaylistName by remember(song.id) { mutableStateOf("") }
    var isSaving by remember(song.id) { mutableStateOf(false) }

    LaunchedEffect(database, editablePlaylists, song.id) {
        val currentDatabase = database ?: return@LaunchedEffect
        try {
            val loaded =
                withContext(Dispatchers.IO) {
                    val dao = currentDatabase.dao()
                    val ids = editablePlaylists.map { it.id }
                    val stats =
                        if (ids.isNotEmpty()) {
                            dao.playlistLibraryStats(ids).associate { it.playlistId to it.songCount }
                        } else {
                            emptyMap()
                        }
                    val missingCoverIds =
                        editablePlaylists
                            .filter { it.customThumbnailUrl.isNullOrBlank() && it.thumbnailUrl.isNullOrBlank() }
                            .map { it.id }
                    val covers =
                        if (missingCoverIds.isNotEmpty()) {
                            dao
                                .playlistPreviewThumbnails(missingCoverIds)
                                .groupBy { it.playlistId }
                                .mapValues { (_, list) -> list.first().thumbnailUrl }
                        } else {
                            emptyMap()
                        }
                    val existing =
                        if (!membershipInitialized) {
                            dao
                                .playlistSongMaps(song.id)
                                .map { it.playlistId }
                                .filterNot { it in EXCLUDED_CURATION_PLAYLIST_IDS }
                                .toSet()
                        } else {
                            null
                        }
                    Triple(stats, covers, existing)
                }
            playlistCounts = loaded.first
            playlistPreviewCovers = loaded.second
            loaded.third?.let { existing ->
                if (!membershipInitialized) {
                    initialPlaylistIds = existing
                    selectedPlaylistIds = existing
                    membershipInitialized = true
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            membershipInitialized = true
        }
    }

    val trimmedQuery = searchQuery.trim()
    val likedTitle = stringResource(Res.string.liked_songs)
    val showLikedRow = trimmedQuery.isEmpty() || likedTitle.contains(trimmedQuery, ignoreCase = true)
    val filteredPlaylists =
        remember(editablePlaylists, trimmedQuery) {
            if (trimmedQuery.isEmpty()) {
                editablePlaylists
            } else {
                editablePlaylists.filter { it.name.contains(trimmedQuery, ignoreCase = true) }
            }
        }

    val alreadySavedAnywhere = initialLiked || initialPlaylistIds.isNotEmpty()
    val headerTitle =
        stringResource(
            if (alreadySavedAnywhere) Res.string.saved_to_library else Res.string.add_to_playlist,
        )
    val emptyPlaylistsLabel =
        stringResource(
            if (trimmedQuery.isNotEmpty()) {
                Res.string.search_no_results
            } else {
                Res.string.android_auto_no_playlists
            },
        )

    ModalBottomSheet(
        onDismissRequest = { if (!isSaving) onDismiss() },
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        containerColor = SpotifyColors.SheetBackground,
        contentColor = SpotifyColors.TextPrimary,
        dragHandle = {
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(width = 36.dp, height = 4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(SpotifyColors.SheetHandle),
                )
            }
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = headerTitle,
                    color = SpotifyColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = { showNewPlaylistInput = !showNewPlaylistInput },
                    shape = RoundedCornerShape(50),
                    color = SpotifyColors.TextPrimary,
                    contentColor = SpotifyColors.OnAccent,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = MetrofyIcons.CreatePlus,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(Res.string.new_playlist),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))

            AnimatedVisibility(visible = showNewPlaylistInput) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = SpotifyColors.Elevated,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(SpotifyColors.Background)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (newPlaylistName.isEmpty()) {
                                Text(
                                    text = stringResource(Res.string.playlist_name),
                                    color = SpotifyColors.TextSecondary,
                                    fontSize = 14.sp,
                                )
                            }
                            BasicTextField(
                                value = newPlaylistName,
                                onValueChange = { newPlaylistName = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                textStyle =
                                    TextStyle(
                                        color = SpotifyColors.TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                cursorBrush = SolidColor(SpotifyColors.Accent),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(
                                onClick = {
                                    newPlaylistName = ""
                                    showNewPlaylistInput = false
                                },
                            ) {
                                Text(
                                    text = stringResource(Res.string.cancel),
                                    color = SpotifyColors.TextSecondary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            val canCreate = newPlaylistName.trim().isNotEmpty() && database != null
                            Surface(
                                onClick = {
                                    val trimmed = newPlaylistName.trim()
                                    val currentDatabase = database
                                    if (trimmed.isNotEmpty() && currentDatabase != null) {
                                        scope.launch {
                                            val created =
                                                withContext(Dispatchers.IO) {
                                                    val entity = PlaylistEntity(name = trimmed, isLocal = true)
                                                    currentDatabase.dao().insert(entity)
                                                    PlaylistChanges.notifyChanged(entity.id)
                                                    entity
                                                }
                                            selectedPlaylistIds = selectedPlaylistIds + created.id
                                            newPlaylistName = ""
                                            showNewPlaylistInput = false
                                        }
                                    }
                                },
                                enabled = canCreate,
                                shape = RoundedCornerShape(50),
                                color = if (canCreate) SpotifyColors.Accent else SpotifyColors.IconSubdued,
                                contentColor = SpotifyColors.OnAccent,
                            ) {
                                Text(
                                    text = stringResource(Res.string.create_playlist),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).height(44.dp),
                shape = RoundedCornerShape(8.dp),
                color = SpotifyColors.Elevated,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = MetrofyIcons.SearchOutline,
                        contentDescription = null,
                        tint = SpotifyColors.TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        textStyle =
                            TextStyle(
                                color = SpotifyColors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                        cursorBrush = SolidColor(SpotifyColors.Accent),
                        decorationBox = { innerTextField ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = stringResource(Res.string.search),
                                        color = SpotifyColors.TextSecondary,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                innerTextField()
                            }
                        },
                    )
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = MetrofyIcons.Close,
                                contentDescription = stringResource(Res.string.clear),
                                tint = SpotifyColors.TextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
            ) {
                if (showLikedRow) {
                    item(key = "saved_in_liked_songs") {
                        SpotifySavedInRow(
                            title = likedTitle,
                            subtitle = pluralStringResource(Res.plurals.song_count, likedSongs.size, likedSongs.size),
                            selected = likedSelected,
                            onClick = { likedSelected = !likedSelected },
                            artwork = { SpotifyLikedSongsCover(size = 48.dp, cornerRadius = 4.dp) },
                        )
                    }
                }

                items(filteredPlaylists, key = { it.id }) { playlist ->
                    val count = playlistCounts[playlist.id] ?: playlist.remoteSongCount ?: 0
                    val coverUrl =
                        playlist.customThumbnailUrl?.takeIf(String::isNotBlank)
                            ?: playlist.thumbnailUrl?.takeIf(String::isNotBlank)
                            ?: playlistPreviewCovers[playlist.id]
                    val isSelected = playlist.id in selectedPlaylistIds
                    SpotifySavedInRow(
                        title = playlist.name,
                        subtitle = pluralStringResource(Res.plurals.song_count, count, count),
                        selected = isSelected,
                        onClick = {
                            selectedPlaylistIds =
                                if (isSelected) {
                                    selectedPlaylistIds - playlist.id
                                } else {
                                    selectedPlaylistIds + playlist.id
                                }
                        },
                        artwork = {
                            if (!coverUrl.isNullOrBlank()) {
                                SpotifyArtwork(
                                    url = coverUrl,
                                    modifier = Modifier.size(48.dp),
                                    shape = RoundedCornerShape(4.dp),
                                    contentDescription = playlist.name,
                                )
                            } else {
                                Box(
                                    modifier =
                                        Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(SpotifyColors.Elevated),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = MetrofyIcons.PlaylistNote,
                                        contentDescription = null,
                                        tint = SpotifyColors.TextSecondary,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        },
                    )
                }

                if (!showLikedRow && filteredPlaylists.isEmpty()) {
                    item(key = "saved_in_empty") {
                        Text(
                            text = emptyPlaylistsLabel,
                            color = SpotifyColors.TextSecondary,
                            fontSize = 14.sp,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = SpotifyColors.Divider)

            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    onClick = {
                        if (isSaving) return@Surface
                        isSaving = true
                        scope.launch {
                            try {
                                val likedChanged = likedSelected != initialLiked
                                if (likedChanged && SongLikeState.isLiked(song.id) != likedSelected) {
                                    SongLikeState.toggleLike(song)
                                }
                                val toAdd = selectedPlaylistIds - initialPlaylistIds
                                val toRemove = initialPlaylistIds - selectedPlaylistIds
                                val currentDatabase = database
                                if (currentDatabase != null && (toAdd.isNotEmpty() || toRemove.isNotEmpty())) {
                                    withContext(Dispatchers.IO) {
                                        applyPlaylistMembershipDiff(
                                            database = currentDatabase,
                                            song = song,
                                            addPlaylistIds = toAdd,
                                            removePlaylistIds = toRemove,
                                        )
                                    }
                                }
                                onSaved()
                                onDismiss()
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                onDismiss()
                            } finally {
                                isSaving = false
                            }
                        }
                    },
                    enabled = !isSaving,
                    shape = RoundedCornerShape(50),
                    color = SpotifyColors.TextPrimary,
                    contentColor = SpotifyColors.OnAccent,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSaving) {
                            ContainedLoadingIndicator(Modifier.size(18.dp))
                        } else {
                            Text(
                                text = stringResource(Res.string.done),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotifySavedInRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    artwork: @Composable () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        artwork()
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = SpotifyColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = SpotifyColors.TextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        SpotifySelectionCheckCircle(selected = selected)
    }
}

@Composable
private fun SpotifySelectionCheckCircle(selected: Boolean) {
    val circleColor by animateColorAsState(
        targetValue = if (selected) SpotifyColors.Accent else Color.Transparent,
        animationSpec = tween(durationMillis = 180),
        label = "selectionCircleColor",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) SpotifyColors.Accent else SELECTION_OUTLINE,
        animationSpec = tween(durationMillis = 180),
        label = "selectionCircleBorder",
    )
    val checkScale by animateFloatAsState(
        targetValue = if (selected) 1f else 0.55f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "selectionCheckScale",
    )
    val checkAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(durationMillis = 140),
        label = "selectionCheckAlpha",
    )
    Box(
        modifier =
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(circleColor)
                .border(1.5.dp, borderColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = MetrofyIcons.CheckMark,
            contentDescription = null,
            tint = SpotifyColors.OnAccent,
            modifier =
                Modifier
                    .size(14.dp)
                    .graphicsLayer {
                        scaleX = checkScale
                        scaleY = checkScale
                        alpha = checkAlpha
                    },
        )
    }
}

private suspend fun applyPlaylistMembershipDiff(
    database: MusicDatabase,
    song: SongItem,
    addPlaylistIds: Set<String>,
    removePlaylistIds: Set<String>,
) {
    val changedIds = mutableSetOf<String>()
    database.withDatabaseTransaction {
        val dao = database.dao()
        val now = Clock.System.now().toLocalDateTime(TimeZone.UTC)
        if (addPlaylistIds.isNotEmpty()) {
            dao.upsertHistorySong(song)
        }
        addPlaylistIds.forEach { playlistId ->
            val entity = dao.findPlaylistEntity(playlistId) ?: return@forEach
            if (!entity.isEditable) return@forEach
            if (dao.checkInPlaylist(entity.id, song.id) == 0) {
                val position = dao.nextPlaylistPosition(entity.id)
                dao.insert(
                    PlaylistSongMap(
                        playlistId = entity.id,
                        songId = song.id,
                        position = position,
                    ),
                )
                val count = dao.localPlaylistSongCount(entity.id)
                dao.update(entity.copy(remoteSongCount = count, lastUpdateTime = now))
                changedIds += entity.id
            }
        }
        removePlaylistIds.forEach { playlistId ->
            val entity = dao.findPlaylistEntity(playlistId) ?: return@forEach
            if (!entity.isEditable) return@forEach
            val allMappings = dao.playlistSongMaps(entity.id, Int.MIN_VALUE)
            val removeIds = allMappings.filter { it.songId == song.id }.map { it.id }.toSet()
            if (removeIds.isNotEmpty()) {
                dao.deletePlaylistMappings(entity.id, removeIds.toList())
                var position = 0
                allMappings.filterNot { it.id in removeIds }.forEach { mapping ->
                    if (mapping.position != position) {
                        dao.updatePlaylistMappingPosition(mapping.id, position)
                    }
                    position++
                }
                val count = dao.localPlaylistSongCount(entity.id)
                dao.update(entity.copy(remoteSongCount = count, lastUpdateTime = now))
                changedIds += entity.id
            }
        }
    }
    changedIds.forEach { PlaylistChanges.notifyChanged(it) }
}
