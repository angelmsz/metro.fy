/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.metrolist.shared.ui.metrofy

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.album
import com.metrolist.shared.generated.resources.albums
import com.metrolist.shared.generated.resources.artist
import com.metrolist.shared.generated.resources.artists
import com.metrolist.shared.generated.resources.back
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.clear
import com.metrolist.shared.generated.resources.create_playlist
import com.metrolist.shared.generated.resources.delete
import com.metrolist.shared.generated.resources.delete_folder_description
import com.metrolist.shared.generated.resources.delete_folder_question
import com.metrolist.shared.generated.resources.dismiss
import com.metrolist.shared.generated.resources.filter_downloaded
import com.metrolist.shared.generated.resources.filter_library
import com.metrolist.shared.generated.resources.folder_empty
import com.metrolist.shared.generated.resources.folder_name
import com.metrolist.shared.generated.resources.folder_playlist_count
import com.metrolist.shared.generated.resources.import_playlist
import com.metrolist.shared.generated.resources.library_empty_import_description
import com.metrolist.shared.generated.resources.library_load_failed
import com.metrolist.shared.generated.resources.liked_songs
import com.metrolist.shared.generated.resources.more_options
import com.metrolist.shared.generated.resources.new_folder
import com.metrolist.shared.generated.resources.onboarding_import_other_platforms
import com.metrolist.shared.generated.resources.onboarding_import_spotify
import com.metrolist.shared.generated.resources.onboarding_import_title
import com.metrolist.shared.generated.resources.open_folder
import com.metrolist.shared.generated.resources.playlist
import com.metrolist.shared.generated.resources.playlists
import com.metrolist.shared.generated.resources.profile
import com.metrolist.shared.generated.resources.rename_folder
import com.metrolist.shared.generated.resources.save
import com.metrolist.shared.generated.resources.search
import com.metrolist.shared.generated.resources.song_count
import com.metrolist.shared.generated.resources.spotify_choose_playlists_supporting
import com.metrolist.shared.generated.resources.try_again
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.PlaylistSongSort
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.SortDirection
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.displayThumbnailUrl
import com.metrolist.shared.playlist.PlaylistFolder
import com.metrolist.shared.playlist.PlaylistFolderStore
import com.metrolist.shared.settings.ArtistNameAliases
import com.metrolist.shared.settings.HiddenLibraryItem
import com.metrolist.shared.settings.LibraryContentSort
import com.metrolist.shared.settings.LibraryFilterType
import com.metrolist.shared.settings.LibrarySorting
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.displayNames
import com.metrolist.shared.settings.displayTitle
import com.metrolist.shared.state.SongMetadataState
import com.metrolist.shared.ui.components.ContainedLoadingIndicator
import com.metrolist.shared.ui.components.ModalBottomSheet
import com.metrolist.shared.ui.components.rememberModalSheetState
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.navigation.NavigationBackHandler
import com.metrolist.shared.ui.screens.LibraryAutoPlaylist
import com.metrolist.shared.ui.screens.LibraryContentText
import com.metrolist.shared.ui.screens.LibraryFilter
import com.metrolist.shared.ui.screens.LibrarySortType
import com.metrolist.shared.ui.screens.defaultDirection
import com.metrolist.shared.ui.screens.dispatchLibraryItemClick
import com.metrolist.shared.ui.screens.mergeLastPlayMaps
import com.metrolist.shared.ui.screens.sortLibraryItems
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MetrofyLibraryContent(
    text: LibraryContentText,
    items: List<YTItem>,
    autoPlaylists: List<LibraryAutoPlaylist>,
    isLoading: Boolean,
    error: Boolean,
    onRetry: (() -> Unit)?,
    isGridView: Boolean,
    selectedFilter: LibraryFilter?,
    topPadding: Dp,
    onFilterChange: (LibraryFilter?) -> Unit,
    onGridViewChange: (Boolean) -> Unit,
    onItemClick: (YTItem) -> Unit,
    onPlaySongs: (List<SongItem>, Int) -> Unit,
    manualOrder: String,
    onAutoPlaylistClick: (String) -> Unit,
    itemContainer: @Composable (HiddenLibraryItem, YTItem?, Boolean, () -> Unit, @Composable () -> Unit) -> Unit,
    bottomPadding: Dp,
    extraBottomPadding: Dp,
    scrollState: LazyGridState,
    searchQuery: String,
    isSearchOpen: Boolean,
    onSearchQueryChange: ((String) -> Unit)?,
    onSearchToggle: () -> Unit,
    contentMatchedSongs: List<SongItem>,
    contentSearchHasMore: Boolean,
    onLoadMoreContentMatches: () -> Unit,
    onPlayAlbum: ((AlbumItem) -> Unit)?,
    albumItems: List<AlbumItem>?,
    downloadedItems: List<SongItem>,
    downloadedAlbums: List<AlbumItem>,
    onCreatePlaylist: (() -> Unit)?,
    onImportFromSpotify: (() -> Unit)?,
    onImportOtherPlatforms: (() -> Unit)? = null,
    onProfileClick: (() -> Unit)? = null,
) {
    var showCreateSheet by remember { mutableStateOf(false) }
    var showSortSheet by remember { mutableStateOf(false) }
    var importCardDismissed by remember { mutableStateOf(Settings.shared.dismissedEmptyLibraryImportCard) }
    val folderState by PlaylistFolderStore.state.collectAsState()
    val supportsFolders = selectedFilter == null || selectedFilter == LibraryFilter.PLAYLISTS
    var currentFolderId by rememberSaveable(supportsFolders) { mutableStateOf<String?>(null) }
    var folderNameDialog by remember { mutableStateOf<FolderNameDialogState?>(null) }
    var folderNameInput by remember { mutableStateOf("") }
    var deleteFolderTarget by remember { mutableStateOf<PlaylistFolder?>(null) }
    val currentFolder = folderState.folder(currentFolderId)
    val childFolders =
        remember(folderState, currentFolderId) {
            if (currentFolderId == null || currentFolder != null) folderState.childFolders(currentFolderId) else emptyList()
        }
    LaunchedEffect(currentFolderId, folderState) {
        if (currentFolderId != null && folderState.folder(currentFolderId) == null) {
            currentFolderId = null
        }
    }
    NavigationBackHandler(enabled = currentFolderId != null) {
        currentFolderId = currentFolder?.parentId
    }
    val showFolders = searchQuery.isBlank() && supportsFolders
    val folderCounts =
        remember(items, folderState) {
            items
                .filterIsInstance<PlaylistItem>()
                .mapNotNull { folderState.folderOf(it.id) }
                .groupingBy { it }
                .eachCount()
        }

    val displayedItems =
        remember(
            items,
            selectedFilter,
            albumItems,
            downloadedItems,
            downloadedAlbums,
            searchQuery,
            contentMatchedSongs,
            folderState,
            currentFolderId,
            showFolders,
        ) {
            val base =
                when (selectedFilter) {
                    LibraryFilter.ALBUMS -> {
                        albumItems ?: items.filterIsInstance<AlbumItem>()
                    }

                    LibraryFilter.ARTISTS -> {
                        items.filterIsInstance<ArtistItem>()
                    }

                    LibraryFilter.PLAYLISTS -> {
                        items.filterIsInstance<PlaylistItem>()
                    }

                    LibraryFilter.DOWNLOADED -> {
                        downloadedAlbums +
                            items.filter { (it is AlbumItem && it.isDownloaded) || (it is PlaylistItem && it.isDownloaded) } +
                            downloadedItems
                    }

                    LibraryFilter.TRACKS, LibraryFilter.LIKED -> {
                        items.filterIsInstance<SongItem>()
                    }

                    else -> {
                        items
                    }
                }
            val scoped =
                when {
                    currentFolderId != null -> {
                        base.filter { item -> item is PlaylistItem && folderState.folderOf(item.id) == currentFolderId }
                    }

                    showFolders -> {
                        base.filterNot { item -> item is PlaylistItem && folderState.folderOf(item.id) != null }
                    }

                    else -> {
                        base
                    }
                }
            if (searchQuery.isBlank()) {
                scoped
            } else {
                val query = searchQuery.trim()
                (scoped + contentMatchedSongs)
                    .distinctBy { it.id }
                    .filter {
                        it.displayTitle.contains(query, ignoreCase = true) ||
                            (it is SongItem && it.artists.displayNames().contains(query, ignoreCase = true))
                    }
            }
        }

    val sortingFilter = selectedFilter?.let { LibraryFilterType.valueOf(it.name) } ?: LibraryFilterType.ALL
    val sorting = Settings.shared.librarySorting(sortingFilter)
    val sortType = LibrarySortType.valueOf(sorting.sort.name)
    val effectiveSortType =
        sortType.takeIf { it.metrofySortAvailable(selectedFilter) } ?: LibrarySortType.RECENTLY_ADDED
    val sortDirection = sorting.direction
    val availableSortTypes =
        remember(selectedFilter) {
            LibrarySortType.entries.filter { it.metrofySortAvailable(selectedFilter) }
        }
    val artistAliases =
        if (effectiveSortType == LibrarySortType.NAME &&
            (selectedFilter == null || selectedFilter == LibraryFilter.ARTISTS)
        ) {
            ArtistNameAliases.aliases
        } else {
            emptyMap()
        }
    val playbackValues =
        when (effectiveSortType) {
            LibrarySortType.RECENTLY_PLAYED -> {
                val playlistLastPlays = SongMetadataState.playlistLastPlays().orEmpty()
                val albumLastPlays = SongMetadataState.albumLastPlays().orEmpty()
                mergeLastPlayMaps(playlistLastPlays, albumLastPlays).orEmpty()
            }

            LibrarySortType.MOST_PLAYED -> {
                SongMetadataState.playbackValues(PlaylistSongSort.MOST_PLAYED).orEmpty()
            }

            LibrarySortType.PLAYTIME -> {
                SongMetadataState
                    .playbackValues(
                        PlaylistSongSort.LISTENING_TIME.takeIf { selectedFilter == LibraryFilter.TRACKS },
                    ).orEmpty()
            }

            LibrarySortType.LAST_USED -> {
                SongMetadataState.playbackValues(PlaylistSongSort.LAST_USED).orEmpty()
            }

            else -> {
                emptyMap()
            }
        }
    val sortedDisplayedItems =
        remember(displayedItems, effectiveSortType, sortDirection, artistAliases, playbackValues, manualOrder) {
            sortLibraryItems(
                items = displayedItems,
                sort = effectiveSortType,
                manualOrder = manualOrder,
                direction = sortDirection,
                artistAliases = artistAliases,
                playbackValues = playbackValues,
            )
        }

    LazyVerticalGrid(
        columns = if (isGridView) GridCells.Fixed(2) else GridCells.Fixed(1),
        state = scrollState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding + extraBottomPadding + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(key = "spotify_library_header", span = { GridItemSpan(maxLineSpan) }) {
            val openProfile = LocalMetrofyOpenProfile.current ?: onProfileClick
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (currentFolder != null) {
                    IconButton(
                        onClick = { currentFolderId = currentFolder.parentId },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = MetrofyIcons.BackArrow,
                            contentDescription = stringResource(Res.string.back),
                            tint = MetrofyColors.TextPrimary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                } else {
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
                                contentDescription = stringResource(Res.string.profile),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                Text(
                    text = currentFolder?.name ?: stringResource(Res.string.filter_library),
                    color = MetrofyColors.TextPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onSearchToggle, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = if (isSearchOpen) MetrofyIcons.Close else MetrofyIcons.SearchOutline,
                        contentDescription = stringResource(Res.string.search),
                        tint = MetrofyColors.TextPrimary,
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(
                    onClick = {
                        folderNameDialog = FolderNameDialogState(folderId = null, parentId = currentFolderId)
                        folderNameInput = ""
                    },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = MetrofyIcons.PlaylistNote,
                        contentDescription = stringResource(Res.string.new_folder),
                        tint = MetrofyColors.TextPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                if (onCreatePlaylist != null || onImportFromSpotify != null) {
                    IconButton(onClick = { showCreateSheet = true }, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = MetrofyIcons.CreatePlus,
                            contentDescription = stringResource(Res.string.create_playlist),
                            tint = MetrofyColors.TextPrimary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }

        if (isSearchOpen && onSearchQueryChange != null) {
            item(key = "spotify_library_search", span = { GridItemSpan(maxLineSpan) }) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = MetrofyColors.SearchField,
                    contentColor = MetrofyColors.SearchFieldText,
                ) {
                    Row(
                        modifier = Modifier.height(44.dp).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = MetrofyIcons.SearchOutline,
                            contentDescription = null,
                            tint = MetrofyColors.SearchFieldText,
                            modifier = Modifier.size(20.dp),
                        )
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = text.searchPlaceholder,
                                    color = MetrofyColors.SearchFieldHint,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = onSearchQueryChange,
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                textStyle = TextStyle(color = MetrofyColors.SearchFieldText, fontSize = 14.sp),
                                cursorBrush = SolidColor(MetrofyColors.Accent),
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { onSearchQueryChange("") },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = MetrofyIcons.Close,
                                    contentDescription = stringResource(Res.string.clear),
                                    tint = MetrofyColors.SearchFieldText,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "spotify_library_filters", span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val filters =
                    listOf(
                        LibraryFilter.PLAYLISTS to stringResource(Res.string.playlists),
                        LibraryFilter.ARTISTS to stringResource(Res.string.artists),
                        LibraryFilter.ALBUMS to stringResource(Res.string.albums),
                        LibraryFilter.DOWNLOADED to stringResource(Res.string.filter_downloaded),
                    )
                filters.forEach { (filter, label) ->
                    if (selectedFilter == filter) {
                        Box(
                            modifier =
                                Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(MetrofyColors.ChipUnselected)
                                    .clickable { onFilterChange(null) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = MetrofyIcons.Close,
                                contentDescription = stringResource(Res.string.clear),
                                tint = MetrofyColors.TextPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    MetrofyLibraryFilterChip(
                        text = label,
                        selected = selectedFilter == filter,
                        onClick = {
                            onFilterChange(if (selectedFilter == filter) null else filter)
                        },
                    )
                }
            }
        }

        item(key = "spotify_library_sort", span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { showSortSheet = true }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = MetrofyIcons.SortArrows,
                        contentDescription = null,
                        tint = MetrofyColors.TextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = text.sortLabels[effectiveSortType].orEmpty(),
                        color = MetrofyColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.weight(1f))
                MetrofyIconButton(
                    icon = if (isGridView) MetrofyIcons.ListView else MetrofyIcons.GridView,
                    contentDescription = if (isGridView) text.list else text.grid,
                    onClick = { onGridViewChange(!isGridView) },
                    modifier = Modifier.size(40.dp),
                    tint = MetrofyColors.TextPrimary,
                    iconSize = 20.dp,
                )
            }
        }

        val likedAutoPlaylist = autoPlaylists.firstOrNull { it.type == "liked" }
        val showLikedSongsRow =
            currentFolder == null && searchQuery.isBlank() &&
                (
                    selectedFilter == null ||
                        selectedFilter == LibraryFilter.PLAYLISTS ||
                        selectedFilter == LibraryFilter.LIKED
                )
        if (showLikedSongsRow) {
            item(key = "spotify_library_liked", span = { GridItemSpan(maxLineSpan) }) {
                val likedSubtitle =
                    likedAutoPlaylist?.subtitle?.takeIf { it.isNotBlank() }
                        ?: stringResource(Res.string.playlist)
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { onAutoPlaylistClick("liked") }
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MetrofyLikedSongsCover(size = 64.dp, cornerRadius = 4.dp)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = stringResource(Res.string.liked_songs),
                            color = MetrofyColors.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = MetrofyIcons.PinFilled,
                                contentDescription = null,
                                tint = MetrofyColors.Accent,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = likedSubtitle,
                                color = MetrofyColors.TextSecondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        if (showFolders && childFolders.isNotEmpty()) {
            items(
                items = childFolders,
                key = { folder -> "folder_${folder.id}" },
                span = { GridItemSpan(maxLineSpan) },
            ) { folder ->
                val directPlaylistCount = folderCounts[folder.id] ?: 0
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier =
                            Modifier
                                .weight(1f)
                                .clickable(onClick = { currentFolderId = folder.id })
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MetrofyColors.Elevated),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = MetrofyIcons.PlaylistNote,
                                contentDescription = stringResource(Res.string.open_folder),
                                tint = MetrofyColors.TextPrimary,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = folder.name,
                                color = MetrofyColors.TextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text =
                                    pluralStringResource(
                                        Res.plurals.folder_playlist_count,
                                        directPlaylistCount,
                                        directPlaylistCount,
                                    ),
                                color = MetrofyColors.TextSecondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            folderNameDialog =
                                FolderNameDialogState(folderId = folder.id, parentId = folder.parentId)
                            folderNameInput = folder.name
                        },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = MetrofyIcons.EditPencil,
                            contentDescription = stringResource(Res.string.rename_folder),
                            tint = MetrofyColors.TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = { deleteFolderTarget = folder },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = MetrolistIcons.Outlined.Delete,
                            contentDescription = stringResource(Res.string.delete_folder_question),
                            tint = MetrofyColors.TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        if (isLoading && displayedItems.isEmpty()) {
            item(key = "spotify_library_loading", span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    ContainedLoadingIndicator()
                }
            }
        } else if (error) {
            item(key = "spotify_library_error", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(Res.string.library_load_failed), color = MetrofyColors.TextSecondary)
                    onRetry?.let { retry ->
                        TextButton(onClick = retry) {
                            Text(stringResource(Res.string.try_again), color = MetrofyColors.TextPrimary)
                        }
                    }
                }
            }
        } else if (displayedItems.isEmpty() && (!showFolders || childFolders.isEmpty()) && !isLoading) {
            item(key = "spotify_library_empty", span = { GridItemSpan(maxLineSpan) }) {
                val spotifyImport = onImportFromSpotify
                val showImportCard =
                    currentFolder == null &&
                        items.isEmpty() &&
                        selectedFilter == null &&
                        searchQuery.isBlank() &&
                        !importCardDismissed &&
                        spotifyImport != null
                if (currentFolder != null) {
                    Text(
                        text = stringResource(Res.string.folder_empty),
                        color = MetrofyColors.TextSecondary,
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                    )
                } else if (showImportCard && spotifyImport != null) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF1F1F1F),
                        contentColor = MetrofyColors.TextPrimary,
                        border = BorderStroke(1.dp, MetrofyColors.Divider),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(Res.string.onboarding_import_title),
                                    color = MetrofyColors.TextPrimary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                MetrofyIconButton(
                                    icon = MetrofyIcons.Close,
                                    contentDescription = stringResource(Res.string.dismiss),
                                    onClick = {
                                        importCardDismissed = true
                                        Settings.shared.dismissedEmptyLibraryImportCard = true
                                    },
                                    tint = MetrofyColors.TextSecondary,
                                    iconSize = 20.dp,
                                    modifier = Modifier.size(36.dp),
                                )
                            }
                            Text(
                                text = stringResource(Res.string.library_empty_import_description),
                                color = MetrofyColors.TextSecondary,
                                fontSize = 14.sp,
                            )
                            Surface(
                                onClick = spotifyImport,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                                shape = CircleShape,
                                color = MetrofyColors.Accent,
                                contentColor = MetrofyColors.OnAccent,
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = stringResource(Res.string.onboarding_import_spotify),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                            val otherPlatformsImport = onImportOtherPlatforms
                            if (otherPlatformsImport != null) {
                                Surface(
                                    onClick = otherPlatformsImport,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                    shape = CircleShape,
                                    color = MetrofyColors.Elevated,
                                    contentColor = MetrofyColors.TextPrimary,
                                ) {
                                    Box(
                                        modifier =
                                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = stringResource(Res.string.onboarding_import_other_platforms),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        text = text.empty,
                        color = MetrofyColors.TextSecondary,
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                    )
                }
            }
        }

        itemsIndexed(sortedDisplayedItems) { index, item ->
            itemContainer(
                HiddenLibraryItem.from(item),
                item,
                isGridView,
                { dispatchLibraryItemClick(sortedDisplayedItems, index, onPlaySongs, onItemClick) },
            ) {
                if (isGridView) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                    ) {
                        MetrofyArtwork(
                            url = item.displayThumbnailUrl,
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                            shape = if (item is ArtistItem) CircleShape else RoundedCornerShape(4.dp),
                            contentDescription = item.displayTitle,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = item.displayTitle,
                            color = MetrofyColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val subtitle = item.metrofyLibrarySubtitle()
                        if (subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                color = MetrofyColors.TextSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MetrofyArtwork(
                            url = item.displayThumbnailUrl,
                            modifier = Modifier.size(64.dp),
                            shape = if (item is ArtistItem) CircleShape else RoundedCornerShape(4.dp),
                            contentDescription = item.displayTitle,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = item.displayTitle,
                                color = MetrofyColors.TextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val subtitle = item.metrofyLibrarySubtitle()
                            if (subtitle.isNotBlank()) {
                                Text(
                                    text = subtitle,
                                    color = MetrofyColors.TextSecondary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (searchQuery.isNotBlank() && contentSearchHasMore) {
            item(key = "spotify_library_load_more", span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    TextButton(onClick = onLoadMoreContentMatches) {
                        Text(stringResource(Res.string.more_options), color = MetrofyColors.TextPrimary)
                    }
                }
            }
        }
    }

    if (showCreateSheet) {
        val createSheetState = rememberModalSheetState(enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
        ModalBottomSheet(
            onDismissRequest = { showCreateSheet = false },
            sheetState = createSheetState,
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
            containerColor = MetrofyColors.SheetBackground,
            contentColor = MetrofyColors.TextPrimary,
            dragHandle = { MetrofyLibrarySheetHandle() },
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding()
                        .padding(bottom = 28.dp),
            ) {
                MetrofyCreateSheetOption(
                    icon = MetrofyIcons.PlaylistNote,
                    title = stringResource(Res.string.new_folder),
                    subtitle = null,
                    onClick = {
                        showCreateSheet = false
                        folderNameDialog = FolderNameDialogState(folderId = null, parentId = currentFolderId)
                        folderNameInput = ""
                    },
                )
                if (onCreatePlaylist != null) {
                    MetrofyCreateSheetOption(
                        icon = MetrofyIcons.CreatePlus,
                        title = stringResource(Res.string.create_playlist),
                        subtitle = null,
                        onClick = {
                            showCreateSheet = false
                            onCreatePlaylist()
                        },
                    )
                }
                if (onImportFromSpotify != null) {
                    MetrofyCreateSheetOption(
                        icon = MetrofyIcons.DownloadCircleOutline,
                        title = stringResource(Res.string.import_playlist),
                        subtitle = stringResource(Res.string.spotify_choose_playlists_supporting),
                        onClick = {
                            showCreateSheet = false
                            onImportFromSpotify()
                        },
                    )
                }
            }
        }
    }

    if (showSortSheet) {
        val sortSheetState = rememberModalSheetState(enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
        ModalBottomSheet(
            onDismissRequest = { showSortSheet = false },
            sheetState = sortSheetState,
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
            containerColor = MetrofyColors.SheetBackground,
            contentColor = MetrofyColors.TextPrimary,
            dragHandle = { MetrofyLibrarySheetHandle() },
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding()
                        .padding(bottom = 40.dp),
            ) {
                Text(
                    text = text.sortOptions,
                    color = MetrofyColors.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp),
                )
                availableSortTypes.forEach { option ->
                    val selected = option == effectiveSortType
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clickable {
                                    showSortSheet = false
                                    if (selected) {
                                        val toggledDirection =
                                            if (sorting.direction == SortDirection.ASCENDING) {
                                                SortDirection.DESCENDING
                                            } else {
                                                SortDirection.ASCENDING
                                            }
                                        Settings.shared.setLibrarySorting(
                                            sortingFilter,
                                            sorting.copy(direction = toggledDirection),
                                        )
                                    } else {
                                        Settings.shared.setLibrarySorting(
                                            sortingFilter,
                                            LibrarySorting(
                                                LibraryContentSort.valueOf(option.name),
                                                option.defaultDirection,
                                            ),
                                        )
                                    }
                                }.padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = text.sortLabels[option].orEmpty(),
                            color = if (selected) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            Icon(
                                imageVector = MetrofyIcons.CheckMark,
                                contentDescription = null,
                                tint = MetrofyColors.Accent,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    folderNameDialog?.let { dialog ->
        AlertDialog(
            onDismissRequest = { folderNameDialog = null },
            title = {
                Text(stringResource(if (dialog.folderId == null) Res.string.new_folder else Res.string.rename_folder))
            },
            text = {
                OutlinedTextField(
                    value = folderNameInput,
                    onValueChange = { folderNameInput = it },
                    label = { Text(stringResource(Res.string.folder_name)) },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = folderNameInput.isNotBlank(),
                    onClick = {
                        val name = folderNameInput.trim()
                        val saved =
                            if (dialog.folderId == null) {
                                PlaylistFolderStore.createFolder(name, dialog.parentId) != null
                            } else {
                                PlaylistFolderStore.renameFolder(dialog.folderId, name)
                            }
                        if (saved) folderNameDialog = null
                    },
                ) {
                    Text(stringResource(Res.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { folderNameDialog = null }) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }

    deleteFolderTarget?.let { folder ->
        AlertDialog(
            onDismissRequest = { deleteFolderTarget = null },
            title = { Text(stringResource(Res.string.delete_folder_question)) },
            text = { Text(stringResource(Res.string.delete_folder_description)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        PlaylistFolderStore.deleteFolder(folder.id)
                        if (currentFolderId == folder.id) currentFolderId = folder.parentId
                        deleteFolderTarget = null
                    },
                ) {
                    Text(stringResource(Res.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteFolderTarget = null }) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }
}

private data class FolderNameDialogState(
    val folderId: String?,
    val parentId: String?,
)

@Composable
private fun MetrofyLibraryFilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) MetrofyColors.Accent else MetrofyColors.ChipUnselected,
        contentColor = if (selected) MetrofyColors.OnAccent else MetrofyColors.TextPrimary,
        modifier = Modifier.heightIn(min = 32.dp),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun MetrofyLibrarySheetHandle() {
    Box(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MetrofyColors.SheetHandle),
        )
    }
}

@Composable
private fun MetrofyCreateSheetOption(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MetrofyColors.ChipUnselected),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MetrofyColors.TextPrimary,
                modifier = Modifier.size(24.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = MetrofyColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = MetrofyColors.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun LibrarySortType.metrofySortAvailable(filter: LibraryFilter?): Boolean =
    when (this) {
        LibrarySortType.DOWNLOADED -> {
            filter?.isSongFilter == true
        }

        LibrarySortType.LENGTH -> {
            filter == LibraryFilter.ALBUMS || filter == LibraryFilter.DOWNLOADED
        }

        LibrarySortType.ARTIST, LibrarySortType.YEAR -> {
            filter == LibraryFilter.ALBUMS
        }

        LibrarySortType.SONG_COUNT -> {
            filter in setOf(LibraryFilter.ARTISTS, LibraryFilter.ALBUMS, LibraryFilter.PLAYLISTS, null)
        }

        LibrarySortType.PLAYTIME -> {
            filter in
                setOf(LibraryFilter.ARTISTS, LibraryFilter.ALBUMS, LibraryFilter.PLAYLISTS, LibraryFilter.TRACKS, null)
        }

        LibrarySortType.MOST_PLAYED -> {
            filter == LibraryFilter.TRACKS || filter == LibraryFilter.LIKED
        }

        LibrarySortType.LAST_USED -> {
            filter == LibraryFilter.LIKED
        }

        LibrarySortType.RECENTLY_PLAYED -> {
            filter == null || filter == LibraryFilter.PLAYLISTS || filter == LibraryFilter.ALBUMS
        }

        else -> {
            true
        }
    }

@Composable
private fun YTItem.metrofyLibrarySubtitle(): String =
    when (this) {
        is PlaylistItem -> {
            val playlistLabel = stringResource(Res.string.playlist)
            val parsedCount = songCount?.trim()?.toIntOrNull()
            val detail =
                when {
                    parsedCount != null -> pluralStringResource(Res.plurals.song_count, parsedCount, parsedCount)
                    !songCount.isNullOrBlank() -> songCount
                    !author.isNullOrBlank() -> author
                    else -> null
                }
            listOfNotNull(playlistLabel, detail).joinToString(" • ")
        }

        is AlbumItem -> {
            listOfNotNull(
                stringResource(Res.string.album),
                artists.displayNames().takeIf { it.isNotBlank() },
            ).joinToString(" • ")
        }

        is ArtistItem -> {
            stringResource(Res.string.artist)
        }

        is SongItem -> {
            artists.displayNames()
        }

        else -> {
            ""
        }
    }
