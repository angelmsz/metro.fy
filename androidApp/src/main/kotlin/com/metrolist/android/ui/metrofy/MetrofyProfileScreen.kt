/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.metrolist.android.ui.metrofy

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.android.LocalMiniPlayerBottomInset
import com.metrolist.shared.auth.AuthManager
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.action_login
import com.metrolist.shared.generated.resources.android_auto_no_playlists
import com.metrolist.shared.generated.resources.back
import com.metrolist.shared.generated.resources.edit
import com.metrolist.shared.generated.resources.history_empty
import com.metrolist.shared.generated.resources.liked_songs
import com.metrolist.shared.generated.resources.more_options
import com.metrolist.shared.generated.resources.n_song
import com.metrolist.shared.generated.resources.playlists
import com.metrolist.shared.generated.resources.profile
import com.metrolist.shared.generated.resources.recently_played
import com.metrolist.shared.generated.resources.see_all
import com.metrolist.shared.generated.resources.settings
import com.metrolist.shared.generated.resources.spotify_playlist_count
import com.metrolist.shared.generated.resources.statistics_plays
import com.metrolist.shared.settings.ArtistNameAliases
import com.metrolist.shared.ui.components.DropdownMenu
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.metrofy.SpotifyArtwork
import com.metrolist.shared.ui.metrofy.SpotifyColors
import com.metrolist.shared.ui.metrofy.SpotifyIconButton
import com.metrolist.shared.ui.metrofy.SpotifyLikedSongsCover
import com.metrolist.shared.ui.metrofy.SpotifySectionHeader
import com.metrolist.shared.ui.metrofy.rememberSpotifyHeaderColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private val SpotifyPillBorder = Color(0xFF727272)

private val PROFILE_EXCLUDED_PLAYLIST_IDS =
    listOf(
        PlaylistEntity.LIKED_PLAYLIST_ID,
        PlaylistEntity.DOWNLOADED_PLAYLIST_ID,
        PlaylistEntity.WEEKLY_MOST_PLAYLIST_ID,
        PlaylistEntity.MONTHLY_MOST_PLAYLIST_ID,
    )

internal data class SpotifyProfilePlaylist(
    val id: String,
    val title: String?,
    val artworkUrl: String?,
    val songCount: Int?,
    val isLikedSongs: Boolean,
)

internal data class SpotifyProfileArtist(
    val id: String,
    val name: String,
    val thumbnailUrl: String?,
    val playCount: Int = 0,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpotifyProfileScreen(
    authManager: AuthManager,
    database: MusicDatabase,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAllPlaylists: () -> Unit,
    onOpenAllArtists: () -> Unit,
    onOpenPlaylist: (SpotifyProfilePlaylist) -> Unit,
    onOpenArtist: (SpotifyProfileArtist) -> Unit,
) {
    val isLoggedIn = authManager.isLoggedIn
    val accountName = authManager.accountName
    val displayName =
        if (isLoggedIn && accountName.isNotBlank()) {
            accountName
        } else {
            stringResource(Res.string.profile)
        }
    val avatarUrl = authManager.accountThumbnail.takeIf { isLoggedIn && it.isNotBlank() }
    val headerColors = rememberSpotifyHeaderColors(avatarUrl)
    val playlists = rememberSpotifyProfilePlaylists(database)
    val artists = rememberSpotifyRecentArtists(database, limit = 6)
    val scrollState = rememberScrollState()
    var showMoreMenu by remember { mutableStateOf(false) }

    val playlistCount = playlists.count { !it.isLikedSongs }
    val likedSongsCount = playlists.firstOrNull { it.isLikedSongs }?.songCount ?: 0
    val playlistStat =
        pluralStringResource(
            Res.plurals.spotify_playlist_count,
            playlistCount,
            playlistCount,
        )
    val songsStat =
        pluralStringResource(
            Res.plurals.n_song,
            likedSongsCount,
            likedSongsCount,
        )
    val statsLine =
        remember(playlistStat, songsStat) {
            buildAnnotatedString {
                fun appendCount(text: String) {
                    val split = text.indexOfFirst { it.isWhitespace() }
                    if (split > 0) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                            append(text.substring(0, split))
                        }
                        append(text.substring(split))
                    } else {
                        append(text)
                    }
                }
                appendCount(playlistStat)
                append(" • ")
                appendCount(songsStat)
            }
        }

    Box(modifier = Modifier.fillMaxSize().background(SpotifyColors.Background)) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(headerColors))
                        .statusBarsPadding()
                        .padding(bottom = 8.dp),
            ) {
                Spacer(Modifier.height(48.dp))
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SpotifyProfileAvatar(
                        url = avatarUrl,
                        size = 112.dp,
                        contentDescription = displayName,
                    )
                    Spacer(Modifier.width(20.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayName,
                            color = SpotifyColors.TextPrimary,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.5).sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = statsLine,
                            color = SpotifyColors.TextPrimary,
                            fontSize = 14.sp,
                            lineHeight = 18.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Surface(
                        onClick = if (isLoggedIn) onOpenSettings else onLogin,
                        modifier = Modifier.height(34.dp),
                        shape = RoundedCornerShape(50),
                        color = Color.Transparent,
                        contentColor = SpotifyColors.TextPrimary,
                        border = BorderStroke(1.dp, SpotifyPillBorder),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(if (isLoggedIn) Res.string.edit else Res.string.action_login),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                    SpotifyIconButton(
                        icon = MetrofyIcons.SettingsGear,
                        contentDescription = stringResource(Res.string.settings),
                        onClick = onOpenSettings,
                    )
                    Box {
                        SpotifyIconButton(
                            icon = MetrofyIcons.MoreVert,
                            contentDescription = stringResource(Res.string.more_options),
                            onClick = { showMoreMenu = true },
                        )
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false },
                            shape = RoundedCornerShape(12.dp),
                            containerColor = SpotifyColors.Elevated,
                            tonalElevation = 0.dp,
                        ) {
                            SpotifyProfileMenuItem(
                                label = stringResource(Res.string.settings),
                                onClick = {
                                    showMoreMenu = false
                                    onOpenSettings()
                                },
                            )
                            SpotifyProfileMenuItem(
                                label = stringResource(Res.string.see_all),
                                onClick = {
                                    showMoreMenu = false
                                    onOpenAllPlaylists()
                                },
                            )
                            SpotifyProfileMenuItem(
                                label = stringResource(Res.string.see_all),
                                onClick = {
                                    showMoreMenu = false
                                    onOpenAllArtists()
                                },
                            )
                            if (!isLoggedIn) {
                                SpotifyProfileMenuItem(
                                    label = stringResource(Res.string.action_login),
                                    onClick = {
                                        showMoreMenu = false
                                        onLogin()
                                    },
                                )
                            }
                        }
                    }
                }
            }

            SpotifySectionHeader(title = stringResource(Res.string.playlists))
            if (playlists.isEmpty()) {
                SpotifyProfileEmptyState(stringResource(Res.string.android_auto_no_playlists))
            } else {
                playlists.take(3).forEach { playlist ->
                    SpotifyProfilePlaylistRow(
                        playlist = playlist,
                        onClick = { onOpenPlaylist(playlist) },
                        onOpenAllPlaylists = onOpenAllPlaylists,
                    )
                }
            }
            if (playlists.size > 3) {
                SpotifyProfileSeeAllButton(
                    text = stringResource(Res.string.see_all),
                    onClick = onOpenAllPlaylists,
                )
            }

            SpotifySectionHeader(title = stringResource(Res.string.recently_played))
            if (artists.isEmpty()) {
                SpotifyProfileEmptyState(stringResource(Res.string.history_empty))
            } else {
                artists.take(3).forEach { artist ->
                    SpotifyProfileArtistRow(
                        artist = artist,
                        onClick = { onOpenArtist(artist) },
                    )
                }
            }
            if (artists.size > 3) {
                SpotifyProfileSeeAllButton(
                    text = stringResource(Res.string.see_all),
                    onClick = onOpenAllArtists,
                )
            }

            Spacer(Modifier.navigationBarsPadding().height(LocalMiniPlayerBottomInset.current + 24.dp))
        }

        Box(
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
        ) {
            Box(
                modifier =
                    Modifier
                        .matchParentSize()
                        .graphicsLayer { alpha = (scrollState.value / 96f).coerceIn(0f, 1f) }
                        .background(
                            Brush.verticalGradient(
                                listOf(headerColors.first(), SpotifyColors.Background),
                            ),
                        ),
            )
            Box(
                modifier = Modifier.fillMaxWidth().statusBarsPadding().height(48.dp),
            ) {
                SpotifyIconButton(
                    icon = MetrofyIcons.BackArrow,
                    contentDescription = stringResource(Res.string.back),
                    onClick = onBack,
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 4.dp),
                )
                Text(
                    text = displayName,
                    color = SpotifyColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier =
                        Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 64.dp)
                            .graphicsLayer { alpha = ((scrollState.value - 64) / 96f).coerceIn(0f, 1f) },
                )
            }
        }
    }
}

@Composable
internal fun SpotifyProfileAvatar(
    url: String?,
    size: Dp,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.size(size).clip(CircleShape).background(SpotifyColors.Elevated),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNullOrBlank()) {
            Icon(
                imageVector = MetrofyIcons.ProfilePerson,
                contentDescription = contentDescription,
                tint = SpotifyColors.TextSecondary,
                modifier = Modifier.size(size * 0.56f),
            )
        } else {
            Icon(
                imageVector = MetrofyIcons.ProfilePerson,
                contentDescription = null,
                tint = SpotifyColors.TextSecondary,
                modifier = Modifier.size(size * 0.56f),
            )
            AsyncImage(
                url = url,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
private fun SpotifyProfileMenuItem(
    label: String,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                color = SpotifyColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        onClick = onClick,
    )
}

@Composable
private fun SpotifyProfilePlaylistRow(
    playlist: SpotifyProfilePlaylist,
    onClick: () -> Unit,
    onOpenAllPlaylists: () -> Unit,
) {
    val title = playlist.title ?: stringResource(Res.string.liked_songs)
    val songCount = playlist.songCount
    val subtitle =
        if (songCount != null) {
            pluralStringResource(Res.plurals.n_song, songCount, songCount)
        } else {
            ""
        }
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (playlist.isLikedSongs) {
            SpotifyLikedSongsCover(size = 52.dp, cornerRadius = 4.dp)
        } else {
            SpotifyArtwork(
                url = playlist.artworkUrl,
                modifier = Modifier.size(52.dp),
                shape = RoundedCornerShape(4.dp),
                contentDescription = title,
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = SpotifyColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = SpotifyColors.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box {
            SpotifyIconButton(
                icon = MetrofyIcons.MoreVert,
                contentDescription = stringResource(Res.string.more_options),
                onClick = { menuExpanded = true },
                tint = SpotifyColors.TextSecondary,
                iconSize = 22.dp,
            )
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                shape = RoundedCornerShape(12.dp),
                containerColor = SpotifyColors.Elevated,
                tonalElevation = 0.dp,
            ) {
                SpotifyProfileMenuItem(
                    label = stringResource(Res.string.see_all),
                    onClick = {
                        menuExpanded = false
                        onOpenAllPlaylists()
                    },
                )
            }
        }
    }
}

@Composable
private fun SpotifyProfileArtistRow(
    artist: SpotifyProfileArtist,
    onClick: () -> Unit,
) {
    val subtitle =
        if (artist.playCount > 0) {
            pluralStringResource(Res.plurals.statistics_plays, artist.playCount, artist.playCount)
        } else {
            ""
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SpotifyProfileAvatar(
            url = artist.thumbnailUrl,
            size = 52.dp,
            contentDescription = artist.name,
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artist.name,
                color = SpotifyColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = SpotifyColors.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SpotifyProfileSeeAllButton(
    text: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            onClick = onClick,
            modifier = Modifier.height(34.dp),
            shape = RoundedCornerShape(50),
            color = Color.Transparent,
            contentColor = SpotifyColors.TextPrimary,
            border = BorderStroke(1.dp, SpotifyPillBorder),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SpotifyProfileEmptyState(text: String) {
    Text(
        text = text,
        color = SpotifyColors.TextSecondary,
        fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
    )
}

@Composable
private fun rememberSpotifyProfilePlaylists(database: MusicDatabase): List<SpotifyProfilePlaylist> {
    val roomPlaylists by
        remember(database) {
            database.dao().allPlaylists()
        }.collectAsState(initial = emptyList())
    val likedSongsCount by
        remember(database) {
            database.dao().likedSongsCount()
        }.collectAsState(initial = 0)
    val localPlaylists =
        remember(roomPlaylists) {
            roomPlaylists
                .filter { it.isLocal && it.id !in PROFILE_EXCLUDED_PLAYLIST_IDS }
                .sortedWith(
                    compareByDescending<PlaylistEntity> { it.lastUpdateTime }
                        .thenByDescending { it.createdAt }
                        .thenBy { it.name.lowercase() },
                )
        }
    var counts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var previews by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }

    LaunchedEffect(database, localPlaylists) {
        if (localPlaylists.isEmpty()) {
            counts = emptyMap()
            previews = emptyMap()
            return@LaunchedEffect
        }
        try {
            val loaded =
                withContext(Dispatchers.IO) {
                    val dao = database.dao()
                    val ids = localPlaylists.map { it.id }
                    val stats = dao.playlistLibraryStats(ids).associate { it.playlistId to it.songCount }
                    val missingCoverIds =
                        localPlaylists
                            .filter { it.customThumbnailUrl.isNullOrBlank() && it.thumbnailUrl.isNullOrBlank() }
                            .map { it.id }
                    val previewMap =
                        if (missingCoverIds.isNotEmpty()) {
                            dao
                                .playlistPreviewThumbnails(missingCoverIds)
                                .groupBy({ it.playlistId }, { it.thumbnailUrl })
                        } else {
                            emptyMap()
                        }
                    stats to previewMap
                }
            counts = loaded.first
            previews = loaded.second
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Keep previously loaded counts and artwork previews when the local query fails.
        }
    }

    return remember(localPlaylists, counts, previews, likedSongsCount) {
        buildList {
            if (likedSongsCount > 0) {
                add(
                    SpotifyProfilePlaylist(
                        id = PlaylistEntity.LIKED_PLAYLIST_ID,
                        title = null,
                        artworkUrl = null,
                        songCount = likedSongsCount,
                        isLikedSongs = true,
                    ),
                )
            }
            localPlaylists.forEach { entity ->
                val previewUrls = previews[entity.id].orEmpty()
                val artworkUrl =
                    entity.customThumbnailUrl?.takeIf(String::isNotBlank)
                        ?: entity.thumbnailUrl?.takeIf(String::isNotBlank)
                        ?: previewUrls.firstOrNull()
                add(
                    SpotifyProfilePlaylist(
                        id = entity.id,
                        title = entity.name,
                        artworkUrl = artworkUrl,
                        songCount = counts[entity.id] ?: entity.remoteSongCount ?: 0,
                        isLikedSongs = false,
                    ),
                )
            }
        }
    }
}

@Composable
private fun rememberSpotifyRecentArtists(
    database: MusicDatabase,
    limit: Int,
): List<SpotifyProfileArtist> {
    val events by
        remember(database) {
            database.dao().recentEvents(limit = 300)
        }.collectAsState(initial = emptyList())
    return remember(events, limit) {
        val playCounts = linkedMapOf<String, Int>()
        val artists = linkedMapOf<String, SpotifyProfileArtist>()
        for (event in events) {
            val song = event.songs.lastOrNull() ?: continue
            val fallbackThumbnail = song.thumbnailUrl?.takeIf(String::isNotBlank)
            for (artist in song.orderedArtists) {
                if (artist.isLocal || artist.id.startsWith("LA") || artist.id.startsWith("LH:")) continue
                val playCount = (playCounts[artist.id] ?: 0) + 1
                playCounts[artist.id] = playCount
                if (artist.id !in artists && artists.size < limit) {
                    artists[artist.id] =
                        SpotifyProfileArtist(
                            id = artist.id,
                            name = ArtistNameAliases.resolve(artist.id, artist.name),
                            thumbnailUrl = artist.thumbnailUrl?.takeIf(String::isNotBlank) ?: fallbackThumbnail,
                            playCount = playCount,
                        )
                }
            }
        }
        artists.values.map { artist -> artist.copy(playCount = playCounts[artist.id] ?: artist.playCount) }.toList()
    }
}
