/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.metrolist.shared.ui.metrofy

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.artists
import com.metrolist.shared.generated.resources.filter_all
import com.metrolist.shared.generated.resources.keep_listening
import com.metrolist.shared.generated.resources.liked_songs
import com.metrolist.shared.generated.resources.new_badge
import com.metrolist.shared.generated.resources.new_releases
import com.metrolist.shared.generated.resources.pause
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.playlist_update_failed
import com.metrolist.shared.generated.resources.playlists
import com.metrolist.shared.generated.resources.profile
import com.metrolist.shared.generated.resources.recently_played
import com.metrolist.shared.generated.resources.recommended
import com.metrolist.shared.generated.resources.refresh
import com.metrolist.shared.generated.resources.save
import com.metrolist.shared.generated.resources.saved
import com.metrolist.shared.generated.resources.shuffle
import com.metrolist.shared.generated.resources.song_count
import com.metrolist.shared.generated.resources.songs
import com.metrolist.shared.generated.resources.spotify_daily_mix
import com.metrolist.shared.generated.resources.spotify_daylist
import com.metrolist.shared.generated.resources.spotify_discover_weekly
import com.metrolist.shared.generated.resources.spotify_on_repeat
import com.metrolist.shared.generated.resources.spotify_release_radar
import com.metrolist.shared.generated.resources.spotify_repeat_rewind
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.displayThumbnailUrl
import com.metrolist.shared.playback.QUEUE_PLAYLIST_LIKED
import com.metrolist.shared.playlist.PlaylistChanges
import com.metrolist.shared.recommendations.MetrofyDaylistPeriod
import com.metrolist.shared.recommendations.MetrofyMix
import com.metrolist.shared.recommendations.MetrofyMixKind
import com.metrolist.shared.recommendations.MetrofyRecommendationBundle
import com.metrolist.shared.recommendations.MetrofyRecommendationEngine
import com.metrolist.shared.recommendations.saveMetrofyMixAsPlaylist
import com.metrolist.shared.settings.BlockedContent
import com.metrolist.shared.settings.displayNames
import com.metrolist.shared.settings.displayTitle
import com.metrolist.shared.state.SongLikeState
import com.metrolist.shared.state.SongMetadataState
import com.metrolist.shared.ui.components.ContainedLoadingIndicator
import com.metrolist.shared.ui.components.ModalBottomSheet
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.ui.components.rememberModalSheetState
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.playback.LocalPlaybackController
import com.metrolist.shared.ui.screens.HomeContentText
import com.metrolist.shared.viewmodels.HomeViewModel.HomeUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

private val HOME_EXCLUDED_PLAYLIST_IDS =
    listOf(
        PlaylistEntity.LIKED_PLAYLIST_ID,
        PlaylistEntity.DOWNLOADED_PLAYLIST_ID,
        PlaylistEntity.WEEKLY_MOST_PLAYLIST_ID,
        PlaylistEntity.MONTHLY_MOST_PLAYLIST_ID,
    )

private enum class MetrofyHomeFilter {
    ALL,
    MUSIC,
    PLAYLISTS,
}

@Composable
internal fun MetrofyHomeContent(
    uiState: HomeUiState,
    text: HomeContentText,
    onItemClick: (YTItem) -> Unit,
    onItemLongClick: ((YTItem) -> Unit)?,
    onPlaySongs: ((List<SongItem>) -> Unit)?,
    onShuffleSongs: ((List<SongItem>) -> Unit)?,
    currentSongId: State<String?>,
    isPlaying: State<Boolean>,
    modifier: Modifier = Modifier,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onProfileClick: (() -> Unit)?,
    updateBanner: (@Composable () -> Unit)? = null,
) {
    var filter by remember { mutableStateOf(MetrofyHomeFilter.ALL) }
    val allLabel = stringResource(Res.string.filter_all)
    val musicLabel = stringResource(Res.string.songs)
    val playlistsLabel = stringResource(Res.string.playlists)
    val artistsLabel = stringResource(Res.string.artists)
    val likedSongsLabel = stringResource(Res.string.liked_songs)
    val jumpBackInLabel = stringResource(Res.string.keep_listening)
    val yourFavoriteArtistsLabel = stringResource(Res.string.artists)
    val recentlyPlayedLabel = stringResource(Res.string.recently_played)
    val newReleasesLabel = stringResource(Res.string.new_releases)
    val profileLabel = stringResource(Res.string.profile)
    val openProfile = LocalMetrofyOpenProfile.current ?: onProfileClick

    val database = remember { KoinPlatform.getKoinOrNull()?.getOrNull<MusicDatabase>() }
    val recommendationScope = rememberCoroutineScope()
    val playbackController = LocalPlaybackController.current
    val playbackQueueTitle by remember(playbackController) {
        playbackController.state
            .map { it.queueTitle }
            .distinctUntilChanged()
    }.collectAsState(initial = null)
    var recommendationBundle by remember { mutableStateOf<MetrofyRecommendationBundle?>(null) }
    var recommendationsLoading by remember { mutableStateOf(false) }
    var selectedMix by remember { mutableStateOf<MetrofyMix?>(null) }

    var playlistChangeRevision by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        PlaylistChanges.flow.collect { playlistChangeRevision++ }
    }

    val allRoomPlaylists by remember(database) {
        database?.dao()?.allPlaylists() ?: flowOf(emptyList())
    }.collectAsState(emptyList())

    val roomLikedSongsCount by remember(database) {
        database?.dao()?.likedSongsCount() ?: flowOf(0)
    }.collectAsState(0)

    val likedSongsFromState by SongLikeState.likedSongsFlow.collectAsState()
    val likedSongsCount = maxOf(roomLikedSongsCount, likedSongsFromState.size)

    val roomAlbums by remember(database) {
        database?.dao()?.albumsLikedByCreateDateAsc(includeSaved = true) ?: flowOf(emptyList())
    }.collectAsState(emptyList())

    val roomBookmarkedArtists by remember(database) {
        database?.dao()?.artistsBookmarkedByCreateDateAsc() ?: flowOf(emptyList())
    }.collectAsState(emptyList())

    val roomLibraryArtists by remember(database) {
        database?.dao()?.artistsBySongCountAsc() ?: flowOf(emptyList())
    }.collectAsState(emptyList())

    val savedPlaylistArtists by remember(database) {
        database?.dao()?.savedPlaylistFavoriteArtists(HOME_EXCLUDED_PLAYLIST_IDS, limit = 40) ?: flowOf(emptyList())
    }.collectAsState(emptyList())

    val roomHistoryEvents by remember(database) {
        database?.dao()?.recentEvents(limit = 60) ?: flowOf(emptyList())
    }.collectAsState(emptyList())

    val playlistLastPlays = SongMetadataState.playlistLastPlays().orEmpty()
    val albumLastPlays = SongMetadataState.albumLastPlays().orEmpty()

    fun lastPlayedMs(item: YTItem): Long {
        fun playlistTime(vararg ids: String?): Long = ids.mapNotNull { id -> id?.let { playlistLastPlays[it] } }.maxOrNull() ?: 0L

        fun albumTime(vararg ids: String?): Long = ids.mapNotNull { id -> id?.let { albumLastPlays[it] } }.maxOrNull() ?: 0L

        return when (item) {
            is PlaylistItem -> {
                if (item.id == PlaylistEntity.LIKED_PLAYLIST_ID ||
                    item.id == QUEUE_PLAYLIST_LIKED ||
                    item.id.equals("liked", ignoreCase = true)
                ) {
                    playlistTime(QUEUE_PLAYLIST_LIKED, PlaylistEntity.LIKED_PLAYLIST_ID, "liked", item.id)
                } else {
                    val unprefixed = item.id.removePrefix("VL")
                    val prefixed = if (item.id.startsWith("VL")) null else "VL${item.id}"
                    playlistTime(item.id, unprefixed, prefixed)
                }
            }

            is AlbumItem -> {
                albumTime(item.id, item.playlistId)
            }

            else -> {
                0L
            }
        }
    }

    val localPlaylists =
        remember(allRoomPlaylists, playlistLastPlays) {
            allRoomPlaylists
                .filter { (it.isLocal || it.bookmarkedAt != null) && it.id !in HOME_EXCLUDED_PLAYLIST_IDS }
                .sortedWith(
                    compareByDescending<PlaylistEntity> { entity ->
                        val byId = playlistLastPlays[entity.id] ?: 0L
                        val byBrowse =
                            entity.browseId?.let { browse ->
                                maxOf(
                                    playlistLastPlays[browse] ?: 0L,
                                    playlistLastPlays[browse.removePrefix("VL")] ?: 0L,
                                )
                            } ?: 0L
                        maxOf(byId, byBrowse)
                    }.thenByDescending { it.lastUpdateTime ?: it.createdAt }
                        .thenBy { it.name.lowercase() },
                )
        }

    var localPlaylistCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var localPlaylistPreviews by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }

    LaunchedEffect(database, localPlaylists, playlistChangeRevision) {
        val currentDatabase = database ?: return@LaunchedEffect
        val ids = localPlaylists.map { it.id }
        if (ids.isEmpty()) {
            localPlaylistCounts = emptyMap()
            localPlaylistPreviews = emptyMap()
            return@LaunchedEffect
        }
        try {
            val loaded =
                withContext(Dispatchers.IO) {
                    val dao = currentDatabase.dao()
                    val counts = dao.playlistLibraryStats(ids).associate { it.playlistId to it.songCount }
                    val missingCoverIds =
                        localPlaylists
                            .filter { it.customThumbnailUrl.isNullOrBlank() && it.thumbnailUrl.isNullOrBlank() }
                            .map { it.id }
                    val previews =
                        if (missingCoverIds.isNotEmpty()) {
                            dao
                                .playlistPreviewThumbnails(missingCoverIds)
                                .groupBy({ it.playlistId }, { it.thumbnailUrl })
                        } else {
                            emptyMap()
                        }
                    counts to previews
                }
            localPlaylistCounts = loaded.first
            localPlaylistPreviews = loaded.second
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Keep previously loaded counts/previews if query fails.
        }
    }

    val localPlaylistItems =
        remember(localPlaylists, localPlaylistCounts, localPlaylistPreviews) {
            localPlaylists.map { entity ->
                val count =
                    if (entity.isLocal || entity.browseId == null) {
                        localPlaylistCounts[entity.id] ?: entity.remoteSongCount ?: 0
                    } else {
                        entity.remoteSongCount ?: localPlaylistCounts[entity.id] ?: 0
                    }
                val previews = localPlaylistPreviews[entity.id].orEmpty()
                val cover =
                    entity.customThumbnailUrl?.takeIf(String::isNotBlank)
                        ?: entity.thumbnailUrl?.takeIf(String::isNotBlank)
                        ?: previews.firstOrNull()
                PlaylistItem(
                    id = entity.browseId ?: entity.id,
                    title = entity.name,
                    thumbnail = cover,
                    songCount = count.toString(),
                    isEditable = entity.isEditable,
                    description = entity.description,
                    isLocal = entity.isLocal || entity.browseId == null,
                    artworkThumbnails = previews,
                    customThumbnail = entity.customThumbnailUrl,
                )
            }
        }

    val savedAlbumItems =
        remember(roomAlbums) {
            roomAlbums
                .asReversed()
                .map { album ->
                    AlbumItem(
                        id = album.album.id,
                        title = album.album.title,
                        thumbnail = album.album.thumbnailUrl,
                        artists =
                            album.artists.map { artist ->
                                ArtistTiny(artist.id.takeUnless { artist.isLocal }, artist.name, artist.thumbnailUrl)
                            },
                        year = album.album.year?.toString(),
                        playlistId = album.album.playlistId,
                        isExplicit = album.album.explicit,
                        songCount = album.album.songCount.takeIf { it > 0 },
                        duration =
                            album.album.duration
                                .takeIf { it > 0 }
                                ?.toLong(),
                    )
                }.distinctBy { it.id }
                .take(14)
        }

    val recentHistoryAlbumItems =
        remember(roomHistoryEvents, savedAlbumItems) {
            val savedById = savedAlbumItems.associateBy { it.id }
            val seen = mutableSetOf<String>()
            roomHistoryEvents
                .asSequence()
                .filter { it.songs.isNotEmpty() }
                .mapNotNull { event ->
                    val song = event.song
                    val songEntity = song.song
                    val albumId = songEntity.albumId?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    if (!seen.add(albumId)) return@mapNotNull null
                    savedById[albumId] ?: run {
                        val songItem = song.toSongItem()
                        val albumTitle =
                            songEntity.albumName?.takeIf(String::isNotBlank)
                                ?: songItem.album?.name?.takeIf(String::isNotBlank)
                                ?: return@mapNotNull null
                        AlbumItem(
                            id = albumId,
                            title = albumTitle,
                            thumbnail = songItem.thumbnail,
                            artists = songItem.artists,
                            year = songItem.year?.toString(),
                        )
                    }
                }.take(14)
                .toList()
        }

    val recentHistoryPlaylistItems =
        remember(roomHistoryEvents, allRoomPlaylists, localPlaylistItems) {
            val existingById = localPlaylistItems.associateBy { it.id }
            val entitiesById = mutableMapOf<String, PlaylistEntity>()
            allRoomPlaylists.forEach { entity ->
                if (entity.id in HOME_EXCLUDED_PLAYLIST_IDS) return@forEach
                entitiesById[entity.id] = entity
                entity.browseId?.let { browse ->
                    entitiesById.putIfAbsent(browse, entity)
                    entitiesById.putIfAbsent(browse.removePrefix("VL"), entity)
                }
            }
            val seen = mutableSetOf<String>()
            roomHistoryEvents
                .asSequence()
                .mapNotNull { it.event.playlistId?.takeIf(String::isNotBlank) }
                .mapNotNull { playlistId ->
                    val entity =
                        entitiesById[playlistId]
                            ?: entitiesById[playlistId.removePrefix("VL")]
                            ?: return@mapNotNull null
                    val itemId = entity.browseId ?: entity.id
                    if (itemId in HOME_EXCLUDED_PLAYLIST_IDS || !seen.add(itemId)) return@mapNotNull null
                    existingById[itemId] ?: PlaylistItem(
                        id = itemId,
                        title = entity.name,
                        thumbnail =
                            entity.customThumbnailUrl?.takeIf(String::isNotBlank)
                                ?: entity.thumbnailUrl?.takeIf(String::isNotBlank),
                        songCount = entity.remoteSongCount?.toString(),
                        isEditable = entity.isEditable,
                        description = entity.description,
                        isLocal = entity.isLocal || entity.browseId == null,
                        customThumbnail = entity.customThumbnailUrl,
                    )
                }.take(14)
                .toList()
        }

    val favoriteArtists =
        remember(
            roomBookmarkedArtists,
            roomLibraryArtists,
            savedPlaylistArtists,
            likedSongsFromState,
            roomHistoryEvents,
        ) {
            val result = linkedMapOf<String, ArtistItem>()
            val songFallbackThumb = mutableMapOf<String, String>()
            val derivedCounts = mutableMapOf<String, Int>()
            val derivedArtists = mutableMapOf<String, ArtistItem>()

            savedPlaylistArtists.forEach { artist ->
                val thumb = artist.fallbackSongThumbnailUrl?.takeIf(String::isNotBlank)
                if (thumb != null && artist.artistId !in songFallbackThumb) {
                    songFallbackThumb[artist.artistId] = thumb
                }
                derivedCounts[artist.artistId] = (derivedCounts[artist.artistId] ?: 0) + artist.songCount
                if (artist.artistId !in derivedArtists) {
                    derivedArtists[artist.artistId] =
                        ArtistItem(
                            id = artist.artistId,
                            title = artist.artistName,
                            thumbnail = artist.artistThumbnailUrl?.takeIf(String::isNotBlank) ?: thumb,
                            channelId = artist.artistChannelId,
                        )
                }
            }
            likedSongsFromState.forEach { song ->
                val thumb = song.thumbnail?.takeIf(String::isNotBlank)
                song.artists.forEach { artist ->
                    val artistId = artist.id?.takeIf { it.isNotBlank() && !it.startsWith("LH:") && !it.startsWith("LA") }
                    if (artistId != null) {
                        if (thumb != null && artistId !in songFallbackThumb) {
                            songFallbackThumb[artistId] = thumb
                        }
                        derivedCounts[artistId] = (derivedCounts[artistId] ?: 0) + 2
                        if (artistId !in derivedArtists) {
                            derivedArtists[artistId] =
                                ArtistItem(
                                    id = artistId,
                                    title = artist.name,
                                    thumbnail = artist.thumbnail?.takeIf(String::isNotBlank) ?: thumb,
                                )
                        }
                    }
                }
            }

            roomBookmarkedArtists.asReversed().forEach { artist ->
                if (!artist.artist.isLocal && artist.id !in result) {
                    result[artist.id] =
                        ArtistItem(
                            id = artist.id,
                            title = artist.artist.name,
                            thumbnail = artist.thumbnailUrl?.takeIf(String::isNotBlank) ?: songFallbackThumb[artist.id],
                            channelId = artist.artist.channelId,
                            isSubscribed = true,
                            songCount = artist.songCount,
                        )
                }
            }
            roomLibraryArtists.asReversed().forEach { artist ->
                if (!artist.artist.isLocal && artist.id !in result) {
                    result[artist.id] =
                        ArtistItem(
                            id = artist.id,
                            title = artist.artist.name,
                            thumbnail = artist.thumbnailUrl?.takeIf(String::isNotBlank) ?: songFallbackThumb[artist.id],
                            channelId = artist.artist.channelId,
                            songCount = artist.songCount,
                        )
                }
            }
            derivedCounts.entries
                .sortedByDescending { it.value }
                .forEach { (id, _) ->
                    if (id !in result) {
                        derivedArtists[id]?.let { artist ->
                            result[id] = artist.copy(thumbnail = artist.thumbnail ?: songFallbackThumb[id])
                        }
                    }
                }
            val recentHistoryArtists = linkedMapOf<String, ArtistItem>()
            roomHistoryEvents.forEach { history ->
                if (history.songs.isEmpty()) return@forEach
                val song = history.song.toSongItem()
                val songThumb = song.thumbnail?.takeIf(String::isNotBlank)
                song.artists.forEach { artist ->
                    val artistId =
                        artist.id?.takeIf { it.isNotBlank() && !it.startsWith("LH:") && !it.startsWith("LA") }
                    if (artistId != null && artistId !in recentHistoryArtists) {
                        recentHistoryArtists[artistId] =
                            result[artistId] ?: ArtistItem(
                                id = artistId,
                                title = artist.name,
                                thumbnail = artist.thumbnail?.takeIf(String::isNotBlank) ?: songThumb,
                            )
                    }
                }
            }
            val prioritized = linkedMapOf<String, ArtistItem>()
            recentHistoryArtists.entries.take(8).forEach { (id, artist) -> prioritized[id] = artist }
            result.forEach { (id, artist) -> prioritized.putIfAbsent(id, artist) }
            prioritized.values.take(14)
        }

    val recentHistorySongs =
        remember(roomHistoryEvents) {
            roomHistoryEvents
                .asSequence()
                .filter { it.songs.isNotEmpty() }
                .map { it.song.toSongItem() }
                .distinctBy { it.id }
                .take(14)
                .toList()
        }

    val hasUserLibrary = localPlaylists.isNotEmpty() || likedSongsCount >= 4
    val latestHistoryEventId = roomHistoryEvents.firstOrNull()?.event?.id

    var lastLoadedSignature by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(database, localPlaylists.size, likedSongsCount, latestHistoryEventId) {
        val currentDatabase = database ?: return@LaunchedEffect
        val signature = localPlaylists.size to likedSongsCount
        val libraryChangedAfterInitialLoad = lastLoadedSignature != null && lastLoadedSignature != signature
        if (libraryChangedAfterInitialLoad) {
            delay(800L)
        }
        recommendationsLoading = true
        try {
            val shouldForceRefresh =
                libraryChangedAfterInitialLoad ||
                    (recommendationBundle != null && recommendationBundle?.hasEnoughData == false && hasUserLibrary)
            recommendationBundle =
                MetrofyRecommendationEngine.default.load(
                    currentDatabase,
                    forceRefresh = shouldForceRefresh,
                )
            lastLoadedSignature = signature
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            if (recommendationBundle == null) recommendationBundle = null
        } finally {
            recommendationsLoading = false
        }
    }

    val recommendationMixes =
        remember(recommendationBundle) {
            recommendationBundle?.takeIf { it.hasEnoughData }?.mixes.orEmpty()
        }
    val blockedContentVersion by BlockedContent.version.collectAsState()
    val personalizedNewReleases =
        remember(recommendationBundle, blockedContentVersion) {
            recommendationBundle
                ?.takeIf { it.hasEnoughData }
                ?.newReleases
                .orEmpty()
                .filterNot { BlockedContent.isBlocked(it, BlockedContent.feedSnapshot()) }
        }

    val likedSongsPlaylistItem =
        remember(likedSongsLabel, likedSongsCount) {
            PlaylistItem(
                id = PlaylistEntity.LIKED_PLAYLIST_ID,
                title = likedSongsLabel,
                thumbnail = null,
                songCount = likedSongsCount.toString(),
                isLocal = false,
            )
        }

    val personalizedQuickItems =
        remember(
            likedSongsPlaylistItem,
            likedSongsCount,
            localPlaylistItems,
            savedAlbumItems,
            recentHistoryAlbumItems,
            recentHistoryPlaylistItems,
            favoriteArtists,
            recentHistorySongs,
            filter,
            playlistLastPlays,
            albumLastPlays,
        ) {
            val tail: List<YTItem> =
                when (filter) {
                    MetrofyHomeFilter.PLAYLISTS -> {
                        (localPlaylistItems + recentHistoryPlaylistItems).distinctBy { it.id }
                    }

                    MetrofyHomeFilter.MUSIC -> {
                        (
                            recentHistoryAlbumItems + savedAlbumItems + recentHistoryPlaylistItems +
                                localPlaylistItems + recentHistorySongs
                        ).distinctBy { it.id }
                    }

                    MetrofyHomeFilter.ALL -> {
                        (
                            localPlaylistItems + recentHistoryPlaylistItems + recentHistoryAlbumItems +
                                savedAlbumItems + favoriteArtists + recentHistorySongs
                        ).distinctBy { it.id }
                    }
                }
            val liked = if (likedSongsCount > 0) listOf<YTItem>(likedSongsPlaylistItem) else emptyList()
            val candidates = (liked + tail).distinctBy { it.id }
            val ordered =
                if (candidates.any { lastPlayedMs(it) > 0L }) {
                    candidates.sortedByDescending { lastPlayedMs(it) }
                } else {
                    candidates
                }
            ordered.take(8)
        }

    val fallbackQuickItems =
        remember(uiState.recentlyPlayed, uiState.speedDialItems, uiState.quickPicks, filter) {
            (
                uiState.speedDialItems +
                    uiState.recentlyPlayed +
                    uiState.quickPicks
            ).distinctBy { it.id }
                .filter {
                    when (filter) {
                        MetrofyHomeFilter.ALL -> true
                        MetrofyHomeFilter.MUSIC -> it is SongItem || it is AlbumItem
                        MetrofyHomeFilter.PLAYLISTS -> it is PlaylistItem
                    }
                }.take(8)
        }

    val quickItems = if (hasUserLibrary) personalizedQuickItems else fallbackQuickItems

    val jumpBackInItems =
        remember(
            personalizedQuickItems,
            localPlaylistItems,
            recentHistoryPlaylistItems,
            savedAlbumItems,
            recentHistoryAlbumItems,
            recentHistorySongs,
            filter,
            playlistLastPlays,
            albumLastPlays,
        ) {
            val quickIds = personalizedQuickItems.mapTo(mutableSetOf()) { it.id }
            val pool: List<YTItem> =
                when (filter) {
                    MetrofyHomeFilter.PLAYLISTS -> {
                        (localPlaylistItems + recentHistoryPlaylistItems).distinctBy { it.id }
                    }

                    MetrofyHomeFilter.MUSIC -> {
                        (
                            savedAlbumItems + recentHistoryAlbumItems + localPlaylistItems +
                                recentHistoryPlaylistItems + recentHistorySongs
                        ).distinctBy { it.id }
                    }

                    MetrofyHomeFilter.ALL -> {
                        (
                            localPlaylistItems + recentHistoryPlaylistItems + savedAlbumItems +
                                recentHistoryAlbumItems
                        ).distinctBy { it.id }
                    }
                }
            val remaining = pool.filterNot { it.id in quickIds }
            val ordered =
                if (remaining.any { lastPlayedMs(it) > 0L }) {
                    remaining.sortedByDescending { lastPlayedMs(it) }
                } else {
                    remaining
                }
            ordered.take(16)
        }

    val playlists =
        remember(uiState.communityPlaylist, uiState.recapPlaylists, uiState.sections, uiState.data) {
            (
                uiState.communityPlaylist +
                    uiState.recapPlaylists +
                    uiState.sections.flatMap { it.items }.filterIsInstance<PlaylistItem>() +
                    uiState.data
                        .orEmpty()
                        .flatMap { it.items }
                        .filterIsInstance<PlaylistItem>()
            ).distinctBy { it.id }.take(14)
        }
    val artists =
        remember(uiState.similarRecommendations, uiState.sections, uiState.data) {
            (
                uiState.similarRecommendations.map { it.artist } +
                    uiState.sections.flatMap { it.items }.filterIsInstance<ArtistItem>() +
                    uiState.data
                        .orEmpty()
                        .flatMap { it.items }
                        .filterIsInstance<ArtistItem>()
            ).distinctBy { it.id }.take(14)
        }

    val showLoading =
        !hasUserLibrary &&
            uiState.showLoadingPlaceholder &&
            quickItems.isEmpty() &&
            personalizedNewReleases.isEmpty() &&
            playlists.isEmpty()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = listState,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(key = "spotify_home_header") {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 0.dp, top = 10.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    onClick = { openProfile?.invoke() },
                    enabled = openProfile != null,
                    shape = CircleShape,
                    color = MetrofyColors.Elevated,
                    contentColor = MetrofyColors.TextPrimary,
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = MetrofyIcons.ProfilePerson,
                            contentDescription = profileLabel,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Row(
                    modifier =
                        Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MetrofyHomeFilterChip(allLabel, filter == MetrofyHomeFilter.ALL, { filter = MetrofyHomeFilter.ALL })
                    MetrofyHomeFilterChip(musicLabel, filter == MetrofyHomeFilter.MUSIC, { filter = MetrofyHomeFilter.MUSIC })
                    MetrofyHomeFilterChip(
                        playlistsLabel,
                        filter == MetrofyHomeFilter.PLAYLISTS,
                        { filter = MetrofyHomeFilter.PLAYLISTS },
                    )
                    Spacer(Modifier.width(16.dp))
                }
            }
        }

        updateBanner?.let { banner ->
            item(key = "home_update_banner") { banner() }
        }

        if (showLoading) {
            item(key = "spotify_home_loading") {
                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    ContainedLoadingIndicator()
                }
            }
        } else if (!hasUserLibrary && uiState.showLoadError) {
            item(key = "spotify_home_error") {
                Text(
                    text = text.homeUnavailable,
                    color = MetrofyColors.TextSecondary,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )
            }
        } else if (!hasUserLibrary && uiState.hasNoHomeContent() && quickItems.isEmpty()) {
            item(key = "spotify_home_empty") {
                Text(
                    text = text.homeUnavailable,
                    color = MetrofyColors.TextSecondary,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )
            }
        }

        if (quickItems.isNotEmpty()) {
            item(key = "spotify_home_quick") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    quickItems.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowItems.forEach { item ->
                                MetrofyQuickAccessItem(
                                    item = item,
                                    currentSongId = currentSongId.value,
                                    currentPlaylistTitle = playbackQueueTitle,
                                    isPlaying = isPlaying.value,
                                    onClick = { onItemClick(item) },
                                    onLongClick =
                                        if (item.id == PlaylistEntity.LIKED_PLAYLIST_ID) {
                                            null
                                        } else {
                                            onItemLongClick?.let { { it(item) } }
                                        },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (rowItems.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        if (filter != MetrofyHomeFilter.PLAYLISTS && recommendationMixes.isNotEmpty()) {
            item(key = "spotify_home_made_for_you") {
                MetrofyMadeForYouSection(
                    mixes = recommendationMixes,
                    isRefreshing = recommendationsLoading,
                    onRefresh = {
                        val currentDatabase = database
                        if (currentDatabase != null && !recommendationsLoading) {
                            recommendationsLoading = true
                            recommendationScope.launch {
                                try {
                                    recommendationBundle =
                                        MetrofyRecommendationEngine.default.load(
                                            currentDatabase,
                                            forceRefresh = true,
                                        )
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (_: Exception) {
                                    // Keep the previous mixes when a refresh fails.
                                } finally {
                                    recommendationsLoading = false
                                }
                            }
                        }
                    },
                    onMixClick = { selectedMix = it },
                )
            }
        }

        if (filter != MetrofyHomeFilter.PLAYLISTS && personalizedNewReleases.isNotEmpty()) {
            item(key = "spotify_home_new_releases") {
                MetrofyCardSection(
                    title = newReleasesLabel,
                    items = personalizedNewReleases,
                    onItemClick = onItemClick,
                    onItemLongClick = onItemLongClick,
                )
            }
        }

        if (hasUserLibrary) {
            if (jumpBackInItems.isNotEmpty()) {
                item(key = "spotify_home_jump_back_in") {
                    MetrofyCardSection(
                        title = jumpBackInLabel,
                        items = jumpBackInItems,
                        onItemClick = onItemClick,
                        onItemLongClick = onItemLongClick,
                    )
                }
            }
            if (filter != MetrofyHomeFilter.PLAYLISTS && favoriteArtists.isNotEmpty()) {
                item(key = "spotify_home_favorite_artists") {
                    MetrofyArtistSection(
                        title = yourFavoriteArtistsLabel,
                        items = favoriteArtists,
                        currentSongId = currentSongId.value,
                        onItemClick = onItemClick,
                        onItemLongClick = onItemLongClick,
                    )
                }
            }
            if (filter != MetrofyHomeFilter.PLAYLISTS && recentHistorySongs.isNotEmpty()) {
                item(key = "spotify_home_recently_played") {
                    MetrofyCardSection(
                        title = recentlyPlayedLabel,
                        items = recentHistorySongs,
                        onItemClick = onItemClick,
                        onItemLongClick = onItemLongClick,
                    )
                }
            }
        } else {
            if (filter != MetrofyHomeFilter.MUSIC && playlists.isNotEmpty()) {
                item(key = "spotify_home_playlists") {
                    MetrofyCardSection(
                        title = playlistsLabel,
                        items = playlists,
                        onItemClick = onItemClick,
                        onItemLongClick = onItemLongClick,
                    )
                }
            }
            if (filter != MetrofyHomeFilter.PLAYLISTS && artists.isNotEmpty()) {
                item(key = "spotify_home_artists") {
                    MetrofyArtistSection(
                        title = artistsLabel,
                        items = artists,
                        currentSongId = currentSongId.value,
                        onItemClick = onItemClick,
                        onItemLongClick = onItemLongClick,
                    )
                }
            }
        }
    }

    selectedMix?.let { mix ->
        MetrofyMixDetailSheet(
            mix = mix,
            database = database,
            currentSongId = currentSongId.value,
            isPlaying = isPlaying.value,
            onDismiss = { selectedMix = null },
            onPlay = {
                if (onPlaySongs != null) {
                    onPlaySongs(mix.songs)
                } else {
                    mix.songs.firstOrNull()?.let(onItemClick)
                }
            },
            onShuffle = {
                if (onShuffleSongs != null) {
                    onShuffleSongs(mix.songs)
                } else if (onPlaySongs != null) {
                    onPlaySongs(mix.songs)
                } else {
                    mix.songs.firstOrNull()?.let(onItemClick)
                }
            },
            onTrackClick = onItemClick,
        )
    }
}

@Composable
private fun MetrofyQuickAccessItem(
    item: YTItem,
    currentSongId: String?,
    currentPlaylistTitle: String?,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val isCurrentSong = item is SongItem && item.id == currentSongId
    val isCurrentPlaylist =
        item is PlaylistItem &&
            !currentPlaylistTitle.isNullOrBlank() &&
            item.displayTitle.equals(currentPlaylistTitle, ignoreCase = true)
    val isCurrent = isCurrentSong || isCurrentPlaylist
    Row(
        modifier =
            modifier
                .height(44.dp)
                .clip(RoundedCornerShape(4.dp))
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .background(MetrofyColors.ChipUnselected),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item is PlaylistItem && item.id == PlaylistEntity.LIKED_PLAYLIST_ID) {
            Box(
                modifier =
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp)),
            ) {
                MetrofyLikedSongsCover(size = 44.dp, cornerRadius = 0.dp)
            }
        } else {
            val coverUrl = item.displayThumbnailUrl
            if (!coverUrl.isNullOrBlank()) {
                MetrofyArtwork(
                    url = coverUrl,
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp),
                )
            } else {
                Box(
                    modifier =
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp))
                            .background(MetrofyColors.Elevated),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MetrolistIcons.Outlined.MusicNote,
                        contentDescription = null,
                        tint = MetrofyColors.TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        Text(
            text = item.displayTitle,
            color = if (isCurrent) MetrofyColors.Accent else MetrofyColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 16.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        if (isCurrent) {
            MetrofyNowPlayingBars(
                isPlaying = isPlaying,
                color = MetrofyColors.Accent,
                modifier = Modifier.padding(end = 8.dp),
            )
        }
    }
}

@Composable
private fun MetrofyHomeFilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) MetrofyColors.Accent else MetrofyColors.ChipUnselected,
        contentColor = if (selected) MetrofyColors.OnAccent else MetrofyColors.TextPrimary,
        modifier = Modifier.heightIn(min = 30.dp),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                fontSize = 12.5.sp,
                lineHeight = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                letterSpacing = (-0.1).sp,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun MetrofyHomeSectionHeader(title: String) {
    Text(
        text = title,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
        color = MetrofyColors.TextPrimary,
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun MetrofyCardSection(
    title: String,
    items: List<YTItem>,
    onItemClick: (YTItem) -> Unit,
    onItemLongClick: ((YTItem) -> Unit)?,
) {
    Column(Modifier.fillMaxWidth()) {
        MetrofyHomeSectionHeader(title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(items, key = { it.id }) { item ->
                Column(
                    modifier =
                        Modifier
                            .width(144.dp)
                            .combinedClickable(
                                onClick = { onItemClick(item) },
                                onLongClick = onItemLongClick?.let { { it(item) } },
                            ).padding(bottom = 4.dp),
                ) {
                    MetrofyArtwork(
                        url = item.displayThumbnailUrl,
                        modifier = Modifier.size(144.dp),
                        shape = RoundedCornerShape(4.dp),
                        contentDescription = item.displayTitle,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = item.displayTitle,
                        color = MetrofyColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle =
                        when (item) {
                            is AlbumItem -> {
                                item.artists.displayNames()
                            }

                            is PlaylistItem -> {
                                val parsedCount = item.songCount?.trim()?.toIntOrNull()
                                when {
                                    parsedCount != null -> pluralStringResource(Res.plurals.song_count, parsedCount, parsedCount)
                                    !item.author.isNullOrBlank() -> item.author
                                    else -> ""
                                }
                            }

                            is SongItem -> {
                                item.artists.displayNames()
                            }

                            else -> {
                                ""
                            }
                        }
                    if (subtitle.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            color = MetrofyColors.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetrofyArtistSection(
    title: String,
    items: List<ArtistItem>,
    currentSongId: String?,
    onItemClick: (YTItem) -> Unit,
    onItemLongClick: ((YTItem) -> Unit)?,
) {
    Column(Modifier.fillMaxWidth()) {
        MetrofyHomeSectionHeader(title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(items, key = { it.id }) { artist ->
                Column(
                    modifier =
                        Modifier
                            .width(144.dp)
                            .combinedClickable(
                                onClick = { onItemClick(artist) },
                                onLongClick = onItemLongClick?.let { { it(artist) } },
                            ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    MetrofyArtwork(
                        url = artist.displayThumbnailUrl,
                        modifier = Modifier.size(144.dp),
                        shape = CircleShape,
                        contentDescription = artist.displayTitle,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = artist.displayTitle,
                        color = if (artist.id == currentSongId) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun MetrofyMadeForYouSection(
    mixes: List<MetrofyMix>,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onMixClick: (MetrofyMix) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.recommended),
                color = MetrofyColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp,
                modifier = Modifier.weight(1f),
            )
            Surface(
                onClick = onRefresh,
                enabled = !isRefreshing,
                shape = CircleShape,
                color = Color.Transparent,
                contentColor = MetrofyColors.TextSecondary,
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = MetrolistIcons.Filled.Refresh,
                        contentDescription = stringResource(Res.string.refresh),
                        tint = MetrofyColors.TextSecondary.copy(alpha = if (isRefreshing) 0.45f else 1f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(mixes, key = { it.id }) { mix ->
                MetrofyMixCard(mix = mix, onClick = { onMixClick(mix) })
            }
        }
    }
}

@Composable
private fun MetrofyMixCard(
    mix: MetrofyMix,
    onClick: () -> Unit,
) {
    val title = metrofyMixTitle(mix)
    val artistSubtitle =
        mix.topArtistNames
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(3)
            .joinToString(", ")
    val subtitle =
        artistSubtitle.ifBlank {
            pluralStringResource(Res.plurals.song_count, mix.songs.size, mix.songs.size)
        }
    Column(
        modifier =
            Modifier
                .width(144.dp)
                .clickable(onClick = onClick)
                .padding(bottom = 4.dp),
    ) {
        MetrofyMixMosaic(
            mix = mix,
            modifier = Modifier.size(144.dp),
            contentDescription = title,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = subtitle,
            color = MetrofyColors.TextSecondary,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun metrofyMixTitle(mix: MetrofyMix): String =
    when (mix.kind) {
        MetrofyMixKind.DAILY_MIX -> stringResource(Res.string.spotify_daily_mix, mix.index)
        MetrofyMixKind.DISCOVER_WEEKLY -> stringResource(Res.string.spotify_discover_weekly)
        MetrofyMixKind.RELEASE_RADAR -> stringResource(Res.string.spotify_release_radar)
        MetrofyMixKind.ON_REPEAT -> stringResource(Res.string.spotify_on_repeat)
        MetrofyMixKind.REPEAT_REWIND -> stringResource(Res.string.spotify_repeat_rewind)
        MetrofyMixKind.DAYLIST -> stringResource(Res.string.spotify_daylist)
    }

private val dailyMixAccentPalette =
    listOf(
        Color(0xFF1ED760),
        Color(0xFF2D9CDB),
        Color(0xFFF2C94C),
        Color(0xFFEB5757),
        Color(0xFFBB6BD9),
        Color(0xFF56CCF2),
    )

private fun metrofyMixAccentColor(mix: MetrofyMix): Color =
    when (mix.kind) {
        MetrofyMixKind.DAILY_MIX -> dailyMixAccentPalette[((mix.index - 1).coerceAtLeast(0)) % dailyMixAccentPalette.size]
        MetrofyMixKind.DISCOVER_WEEKLY -> Color(0xFF8C67AC)
        MetrofyMixKind.RELEASE_RADAR -> MetrofyColors.Accent
        MetrofyMixKind.ON_REPEAT -> Color(0xFFFF6B6B)
        MetrofyMixKind.REPEAT_REWIND -> Color(0xFF00D2D3)
        MetrofyMixKind.DAYLIST -> Color(0xFFFFFFFF)
    }

private fun metrofyMixGradient(mix: MetrofyMix): List<Color> =
    when (mix.kind) {
        MetrofyMixKind.DAILY_MIX -> {
            val accent = metrofyMixAccentColor(mix)
            listOf(accent.copy(alpha = 0.85f), accent.copy(alpha = 0.35f), Color(0xFF121212))
        }

        MetrofyMixKind.DISCOVER_WEEKLY -> {
            listOf(Color(0xFF3E206D), Color(0xFF1A1B4B), Color(0xFF0D0F24))
        }

        MetrofyMixKind.RELEASE_RADAR -> {
            listOf(Color(0xFF124E2A), Color(0xFF0A2416), Color(0xFF0B0E0C))
        }

        MetrofyMixKind.ON_REPEAT -> {
            listOf(Color(0xFFE84393), Color(0xFFFF7F50), Color(0xFF3D102A))
        }

        MetrofyMixKind.REPEAT_REWIND -> {
            listOf(Color(0xFF00B4D8), Color(0xFF0077B6), Color(0xFF03045E))
        }

        MetrofyMixKind.DAYLIST -> {
            when (mix.daylistPeriod) {
                MetrofyDaylistPeriod.MORNING -> listOf(Color(0xFFF6D365), Color(0xFFFDA085), Color(0xFF8C3B1A))
                MetrofyDaylistPeriod.AFTERNOON -> listOf(Color(0xFF4FACFE), Color(0xFF00B4DB), Color(0xFF1A436B))
                MetrofyDaylistPeriod.EVENING -> listOf(Color(0xFFFF6B6B), Color(0xFFC06C84), Color(0xFF355C7D))
                MetrofyDaylistPeriod.LATE_NIGHT, null -> listOf(Color(0xFF2B1055), Color(0xFF4A235A), Color(0xFF0D1B2A))
            }
        }
    }

@Composable
private fun MetrofyMixMosaic(
    mix: MetrofyMix,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val colors = metrofyMixGradient(mix)
    val accentColor = metrofyMixAccentColor(mix)
    val title = metrofyMixTitle(mix)
    val thumbnails =
        mix.songs
            .mapNotNull { it.thumbnail?.takeIf(String::isNotBlank) }
            .distinct()
            .take(4)
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(4.dp))
                .background(Brush.linearGradient(colors)),
    ) {
        if (thumbnails.isNotEmpty() && mix.kind != MetrofyMixKind.DAYLIST) {
            Column(Modifier.matchParentSize()) {
                thumbnails.chunked(2).forEach { rowThumbnails ->
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        rowThumbnails.forEach { url ->
                            AsyncImage(
                                url = url,
                                contentDescription = contentDescription,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                contentScale = ContentScale.Crop,
                                showPlaceholderBackground = false,
                            )
                        }
                        if (rowThumbnails.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            val overlayColors =
                when (mix.kind) {
                    MetrofyMixKind.DAILY_MIX -> listOf(Color.Black.copy(alpha = 0.15f), Color.Black.copy(alpha = 0.78f))
                    else -> listOf(colors.first().copy(alpha = 0.45f), colors.last().copy(alpha = 0.88f))
                }
            Box(
                Modifier
                    .matchParentSize()
                    .background(Brush.verticalGradient(overlayColors)),
            )
        }

        when (mix.kind) {
            MetrofyMixKind.DAILY_MIX -> {
                val badgeText =
                    mix.index
                        .coerceIn(1, 99)
                        .toString()
                        .padStart(2, '0')
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(26.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(accentColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = badgeText,
                        color = MetrofyColors.OnAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.4).sp,
                    lineHeight = 19.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, end = 10.dp, bottom = 12.dp),
                )
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(5.dp)
                            .background(accentColor),
                )
            }

            MetrofyMixKind.RELEASE_RADAR -> {
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MetrofyColors.Accent)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.new_badge),
                        color = MetrofyColors.OnAccent,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp,
                    )
                }
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.4).sp,
                    lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
                )
            }

            MetrofyMixKind.DAYLIST -> {
                MetrofyMixCornerBadge(
                    icon = MetrofyIcons.HistoryClock,
                    modifier = Modifier.align(Alignment.TopStart),
                    background = Color.White.copy(alpha = 0.18f),
                )
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp,
                    lineHeight = 20.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
                )
            }

            MetrofyMixKind.DISCOVER_WEEKLY,
            MetrofyMixKind.ON_REPEAT,
            MetrofyMixKind.REPEAT_REWIND,
            -> {
                val badgeIcon =
                    when (mix.kind) {
                        MetrofyMixKind.DISCOVER_WEEKLY -> MetrofyIcons.PlaylistNote
                        MetrofyMixKind.ON_REPEAT -> MetrofyIcons.Repeat
                        else -> MetrofyIcons.RepeatOne
                    }
                MetrofyMixCornerBadge(
                    icon = badgeIcon,
                    modifier = Modifier.align(Alignment.TopStart),
                )
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.4).sp,
                    lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
                )
            }
        }
    }
}

@Composable
private fun MetrofyMixCornerBadge(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    background: Color = Color.Black.copy(alpha = 0.30f),
) {
    Box(
        modifier =
            modifier
                .padding(8.dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(background),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(14.dp),
        )
    }
}

@Composable
private fun MetrofyMixDetailSheet(
    mix: MetrofyMix,
    database: MusicDatabase?,
    currentSongId: String?,
    isPlaying: Boolean,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onTrackClick: (SongItem) -> Unit,
) {
    val title = metrofyMixTitle(mix)
    val mixIsPlaying = isPlaying && mix.songs.any { it.id == currentSongId }
    val scope = rememberCoroutineScope()
    val swipeFeedback = rememberMetrofySwipeFeedback()
    var saving by remember(mix.id) { mutableStateOf(false) }
    var saved by remember(mix.id) { mutableStateOf(false) }
    var saveFailed by remember(mix.id) { mutableStateOf(false) }
    val sheetState = rememberModalSheetState(enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    val artistSubtitle =
        mix.topArtistNames
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(3)
            .joinToString(", ")
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        containerColor = MetrofyColors.SheetBackground,
        contentColor = MetrofyColors.TextPrimary,
        dragHandle = { MetrofyMixSheetHandle() },
    ) {
        Box(Modifier.fillMaxWidth()) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(bottom = 24.dp),
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(Brush.verticalGradient(metrofyMixGradient(mix)))
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        MetrofyMixMosaic(
                            mix = mix,
                            modifier = Modifier.size(96.dp),
                            contentDescription = title,
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = title,
                                color = MetrofyColors.TextPrimary,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (artistSubtitle.isNotBlank()) {
                                Text(
                                    text = artistSubtitle,
                                    color = MetrofyColors.TextPrimary.copy(alpha = 0.78f),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = pluralStringResource(Res.plurals.song_count, mix.songs.size, mix.songs.size),
                                color = MetrofyColors.TextPrimary.copy(alpha = 0.72f),
                                fontSize = 12.sp,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MetrofyCircleButton(
                            icon = if (mixIsPlaying) MetrofyIcons.Pause else MetrofyIcons.Play,
                            contentDescription =
                                stringResource(if (mixIsPlaying) Res.string.pause else Res.string.play),
                            onClick = onPlay,
                            size = 56.dp,
                            iconSize = 28.dp,
                        )
                        MetrofyIconButton(
                            icon = MetrofyIcons.Shuffle,
                            contentDescription = stringResource(Res.string.shuffle),
                            onClick = onShuffle,
                            tint = MetrofyColors.TextPrimary,
                            modifier = Modifier.size(44.dp),
                            iconSize = 24.dp,
                        )
                        Spacer(Modifier.weight(1f))
                        Surface(
                            onClick = {
                                val currentDatabase = database
                                if (currentDatabase != null && !saving && !saved) {
                                    saving = true
                                    saveFailed = false
                                    scope.launch {
                                        try {
                                            val result = saveMetrofyMixAsPlaylist(currentDatabase, mix, title)
                                            if (result.isSuccess) saved = true else saveFailed = true
                                        } catch (error: CancellationException) {
                                            throw error
                                        } catch (_: Exception) {
                                            saveFailed = true
                                        } finally {
                                            saving = false
                                        }
                                    }
                                }
                            },
                            enabled = database != null && !saving && !saved,
                            shape = RoundedCornerShape(50),
                            color = if (saved) MetrofyColors.Elevated else MetrofyColors.Accent,
                            contentColor = if (saved) MetrofyColors.Accent else MetrofyColors.OnAccent,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector =
                                        if (saved) {
                                            MetrofyIcons.CheckMark
                                        } else {
                                            MetrofyIcons.AddCircleOutline
                                        },
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text =
                                        stringResource(
                                            if (saved) Res.string.saved else Res.string.save,
                                        ),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                if (saveFailed) {
                    Text(
                        text = stringResource(Res.string.playlist_update_failed),
                        color = MetrofyColors.Negative,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                LazyColumn(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(MetrofyColors.SheetBackground)
                            .heightIn(max = 380.dp),
                ) {
                    itemsIndexed(mix.songs, key = { index, song -> "${mix.id}:${song.id}:$index" }) { index, song ->
                        MetrofySongSwipeRow(
                            song = song,
                            feedbackState = swipeFeedback,
                            contentBackground = MetrofyColors.SheetBackground,
                        ) {
                            MetrofyMixTrackRow(
                                index = index,
                                song = song,
                                isCurrent = song.id == currentSongId,
                                isPlaying = isPlaying,
                                onClick = { onTrackClick(song) },
                            )
                        }
                    }
                }
            }
            MetrofySwipeFeedbackBanner(
                state = swipeFeedback,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 16.dp),
            )
        }
    }
}

@Composable
private fun MetrofyMixSheetHandle() {
    Box(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MetrofyColors.SheetHandle),
        )
    }
}

@Composable
private fun MetrofyMixTrackRow(
    index: Int,
    song: SongItem,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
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
        if (isCurrent) {
            Box(modifier = Modifier.width(22.dp), contentAlignment = Alignment.Center) {
                MetrofyNowPlayingBars(isPlaying = isPlaying)
            }
        } else {
            Text(
                text = (index + 1).toString(),
                color = MetrofyColors.TextSecondary,
                fontSize = 13.sp,
                modifier = Modifier.width(22.dp),
                textAlign = TextAlign.End,
            )
        }
        MetrofyArtwork(
            url = song.displayThumbnailUrl,
            modifier = Modifier.size(44.dp),
            shape = RoundedCornerShape(4.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.displayTitle,
                color = if (isCurrent) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val artistText = song.artists.displayNames()
            if (artistText.isNotBlank()) {
                Text(
                    text = artistText,
                    color = MetrofyColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
