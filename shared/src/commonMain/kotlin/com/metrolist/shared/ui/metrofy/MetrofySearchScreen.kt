/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)

package com.metrolist.shared.ui.metrofy

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.browse
import com.metrolist.shared.generated.resources.loading
import com.metrolist.shared.generated.resources.more_options
import com.metrolist.shared.generated.resources.profile
import com.metrolist.shared.generated.resources.recognize_music
import com.metrolist.shared.generated.resources.search
import com.metrolist.shared.generated.resources.search_music
import com.metrolist.shared.generated.resources.search_online_failed
import com.metrolist.shared.generated.resources.spotify_genre_chill
import com.metrolist.shared.generated.resources.spotify_genre_dance_electronic
import com.metrolist.shared.generated.resources.spotify_genre_focus
import com.metrolist.shared.generated.resources.spotify_genre_hip_hop
import com.metrolist.shared.generated.resources.spotify_genre_indie
import com.metrolist.shared.generated.resources.spotify_genre_latin
import com.metrolist.shared.generated.resources.spotify_genre_party
import com.metrolist.shared.generated.resources.spotify_genre_pop
import com.metrolist.shared.generated.resources.spotify_genre_rnb
import com.metrolist.shared.generated.resources.spotify_genre_rock
import com.metrolist.shared.generated.resources.spotify_genre_romance
import com.metrolist.shared.generated.resources.spotify_genre_workout
import com.metrolist.shared.generated.resources.try_again
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.displayThumbnailUrl
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.displayNames
import com.metrolist.shared.settings.displayTitle
import com.metrolist.shared.ui.components.ContainedLoadingIndicator
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.screens.SearchContentText
import com.metrolist.shared.viewmodels.SearchPresentation
import com.metrolist.shared.viewmodels.SearchViewModel.SearchUiState
import com.metrolist.shared.viewmodels.searchPresentation
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MetrofySearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    onMicrophoneClick: (() -> Unit)?,
    microphoneContentDescription: String,
    isQuerySubmitted: Boolean,
    focusRequester: FocusRequester,
    placeholder: String,
    backLabel: String,
    clearLabel: String,
    onProfileClick: (() -> Unit)? = null,
    onRecognitionClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val searchTitle = stringResource(Res.string.search)
    val fallbackPlaceholder = stringResource(Res.string.search_music)
    val searchPlaceholder = placeholder.ifBlank { fallbackPlaceholder }
    val openProfile = LocalMetrofyOpenProfile.current ?: onProfileClick
    val profileLabel = stringResource(Res.string.profile)
    Column(modifier = modifier.fillMaxWidth()) {
        if (!isQuerySubmitted && query.isEmpty()) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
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
                Text(
                    modifier = Modifier.weight(1f),
                    text = searchTitle,
                    color = MetrofyColors.TextPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (onRecognitionClick != null) {
                    IconButton(onClick = onRecognitionClick, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = MetrofyIcons.CameraScan,
                            contentDescription = stringResource(Res.string.recognize_music),
                            tint = MetrofyColors.TextPrimary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(8.dp),
            color = MetrofyColors.SearchField,
            contentColor = MetrofyColors.SearchFieldText,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isQuerySubmitted) {
                    IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = MetrofyIcons.BackArrow,
                            contentDescription = backLabel,
                            tint = MetrofyColors.SearchFieldText,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                } else {
                    Icon(
                        imageVector = MetrofyIcons.SearchOutline,
                        contentDescription = null,
                        tint = MetrofyColors.SearchFieldText,
                        modifier = Modifier.size(22.dp),
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.weight(1f).focusRequester(focusRequester),
                    singleLine = true,
                    textStyle =
                        TextStyle(
                            color = MetrofyColors.SearchFieldText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                    cursorBrush = SolidColor(MetrofyColors.Accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch(query) }),
                    decorationBox = { innerTextField ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(
                                    text = searchPlaceholder,
                                    color = MetrofyColors.SearchFieldHint,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                if (query.isNotEmpty()) {
                    IconButton(onClick = onClear, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = MetrofyIcons.Close,
                            contentDescription = clearLabel,
                            tint = MetrofyColors.SearchFieldText,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                } else if (onMicrophoneClick != null) {
                    IconButton(onClick = onMicrophoneClick, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = MetrolistIcons.Rounded.Mic,
                            contentDescription = microphoneContentDescription,
                            tint = MetrofyColors.SearchFieldText,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

private data class MetrofyGenreCardData(
    val labelRes: StringResource,
    val baseColor: Color,
    val accentSquareColor: Color,
    val icon: ImageVector,
)

private val metrofyGenrePalette =
    listOf(
        Color(0xFFDC148C) to Color(0xFF9E0E64),
        Color(0xFF1E3264) to Color(0xFF132042),
        Color(0xFFE8115B) to Color(0xFFA60C41),
        Color(0xFFE13300) to Color(0xFF9C2300),
        Color(0xFF006450) to Color(0xFF004738),
        Color(0xFF8D67AB) to Color(0xFF624678),
        Color(0xFFE91429) to Color(0xFFA30D1C),
        Color(0xFF477D95) to Color(0xFF305666),
        Color(0xFF777777) to Color(0xFF525252),
        Color(0xFFAF2896) to Color(0xFF7A1B68),
        Color(0xFF503750) to Color(0xFF362436),
        Color(0xFF148A08) to Color(0xFF0D5E05),
    )

private fun metrofyGenreCards(): List<MetrofyGenreCardData> =
    listOf(
        Res.string.spotify_genre_pop to MetrolistIcons.Outlined.AutoAwesome,
        Res.string.spotify_genre_hip_hop to MetrolistIcons.Rounded.Mic,
        Res.string.spotify_genre_rock to MetrolistIcons.Outlined.Equalizer,
        Res.string.spotify_genre_latin to MetrolistIcons.Outlined.Radio,
        Res.string.spotify_genre_dance_electronic to MetrolistIcons.Outlined.AudioCapture,
        Res.string.spotify_genre_rnb to MetrolistIcons.Outlined.Album,
        Res.string.spotify_genre_indie to MetrolistIcons.Outlined.Star,
        Res.string.spotify_genre_chill to MetrolistIcons.Outlined.Bedtime,
        Res.string.spotify_genre_workout to MetrolistIcons.Filled.Speed,
        Res.string.spotify_genre_party to MetrolistIcons.Outlined.Group,
        Res.string.spotify_genre_focus to MetrolistIcons.Outlined.Headphones,
        Res.string.spotify_genre_romance to MetrolistIcons.Rounded.Favorite,
    ).mapIndexed { index, (labelRes, icon) ->
        val (base, accent) = metrofyGenrePalette[index % metrofyGenrePalette.size]
        MetrofyGenreCardData(labelRes = labelRes, baseColor = base, accentSquareColor = accent, icon = icon)
    }

@Composable
internal fun MetrofySearchContent(
    uiState: SearchUiState,
    text: SearchContentText,
    onItemClick: (YTItem) -> Unit,
    onVideoItemClick: (YTItem) -> Unit,
    onItemLongClick: (YTItem) -> Unit,
    onPlaylistPlay: (PlaylistItem) -> Unit,
    onSongSave: (SongItem) -> Unit,
    onHistoryItemClick: (String) -> Unit,
    onHistoryItemInsert: (String) -> Unit,
    onClearHistory: () -> Unit,
    onFilterSelected: (SearchFilter?) -> Unit,
    onLoadMore: () -> Unit,
    onRetryLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onRemoveHistoryItem: (String) -> Unit = {},
    onRemoveRecentItem: (YTItem) -> Unit = {},
    onClearRecentItems: () -> Unit = {},
    currentSongId: String? = null,
    isPlaying: Boolean = false,
    onArtistClick: ((String) -> Unit)? = null,
    onAlbumClick: ((String) -> Unit)? = null,
    onShuffleClick: (YTItem) -> Unit = {},
    onMixClick: (YTItem) -> Unit = {},
    itemContainer: @Composable (YTItem, @Composable () -> Unit) -> Unit = { _, content -> content() },
    onAlbumPlay: ((AlbumItem) -> Unit)? = null,
) {
    val presentation = searchPresentation(uiState.query, uiState.isQuerySubmitted)
    when (presentation) {
        SearchPresentation.IDLE -> {
            MetrofySearchIdle(
                uiState = uiState,
                text = text,
                onItemClick = onItemClick,
                onHistoryClick = onHistoryItemClick,
                onRemoveHistoryItem = onRemoveHistoryItem,
                onClearHistory = onClearHistory,
                onRemoveRecentItem = onRemoveRecentItem,
                onClearRecentItems = onClearRecentItems,
                onBrowseClick = onHistoryItemClick,
                modifier = modifier,
                contentPadding = contentPadding,
            )
        }

        SearchPresentation.SUGGESTIONS -> {
            MetrofySearchSuggestions(
                uiState = uiState,
                onSuggestionClick = onHistoryItemClick,
                onSuggestionInsert = onHistoryItemInsert,
                modifier = modifier,
                contentPadding = contentPadding,
            )
        }

        SearchPresentation.RESULTS -> {
            MetrofySearchResults(
                uiState = uiState,
                text = text,
                onItemClick = onItemClick,
                onItemLongClick = onItemLongClick,
                onFilterSelected = onFilterSelected,
                onLoadMore = onLoadMore,
                currentSongId = currentSongId,
                modifier = modifier,
                listState = listState,
                contentPadding = contentPadding,
            )
        }
    }
}

@Composable
private fun MetrofySearchIdle(
    uiState: SearchUiState,
    text: SearchContentText,
    onItemClick: (YTItem) -> Unit,
    onHistoryClick: (String) -> Unit,
    onRemoveHistoryItem: (String) -> Unit,
    onClearHistory: () -> Unit,
    onRemoveRecentItem: (YTItem) -> Unit,
    onClearRecentItems: () -> Unit,
    onBrowseClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val cards = remember { metrofyGenreCards() }
    val searchHistory = uiState.searchHistory
    val recentItems =
        if (Settings.shared.hideRecentSearches) {
            emptyList()
        } else {
            uiState.recentSearchItems
        }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        state = remember { LazyGridState() },
        modifier = modifier.fillMaxSize(),
        contentPadding =
            PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 8.dp,
                bottom = contentPadding.calculateBottomPadding() + 72.dp,
            ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (searchHistory.isNotEmpty()) {
            item(key = "spotify_search_history_title", span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = text.recentSearches,
                        color = MetrofyColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onClearHistory,
                        modifier = Modifier.height(32.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text(
                            text = text.clear,
                            color = MetrofyColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            searchHistory.forEachIndexed { index, query ->
                item(key = "spotify_search_history_${index}_$query", span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable { onHistoryClick(query) }
                                .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(MetrofyColors.Elevated),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = MetrofyIcons.HistoryClock,
                                contentDescription = null,
                                tint = MetrofyColors.TextSecondary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Text(
                            text = query,
                            color = MetrofyColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onRemoveHistoryItem(query) }, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = MetrofyIcons.Close,
                                contentDescription = text.removeRecentSearchAction,
                                tint = MetrofyColors.TextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
        if (recentItems.isNotEmpty()) {
            item(key = "spotify_search_recent_items_title", span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = text.recentFromSearches,
                        color = MetrofyColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onClearRecentItems,
                        modifier = Modifier.height(32.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text(
                            text = text.clear,
                            color = MetrofyColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            recentItems.forEachIndexed { index, item ->
                item(
                    key = "spotify_search_recent_${index}_${item.id}",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable { onItemClick(item) }
                                .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MetrofyArtwork(
                            url = item.displayThumbnailUrl,
                            modifier = Modifier.size(48.dp),
                            shape = if (item is ArtistItem) CircleShape else RoundedCornerShape(4.dp),
                            contentDescription = item.displayTitle,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = item.displayTitle,
                                color = MetrofyColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val subtitle = item.metrofyResultSubtitle(text)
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
                        IconButton(onClick = { onRemoveRecentItem(item) }, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = MetrofyIcons.Close,
                                contentDescription = text.removeRecentSearchItemAction,
                                tint = MetrofyColors.TextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
        item(key = "spotify_search_browse_title", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                text = stringResource(Res.string.browse),
                color = MetrofyColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
            )
        }
        items(cards, key = { it.labelRes.key }) { card ->
            val label = stringResource(card.labelRes)
            MetrofyGenreCard(card = card, label = label, onClick = { onBrowseClick(label) })
        }
    }
}

@Composable
private fun MetrofyGenreCard(
    card: MetrofyGenreCardData,
    label: String,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(68.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Brush.linearGradient(listOf(card.baseColor, card.accentSquareColor)))
                .clickable(onClick = onClick),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val width = size.width
            val height = size.height
            val center = Offset(width * 0.82f, height * 0.78f)
            drawCircle(color = Color.White.copy(alpha = 0.10f), radius = height * 0.58f, center = center)
            drawCircle(color = Color.White.copy(alpha = 0.10f), radius = height * 0.34f, center = center)
            drawCircle(color = Color.White.copy(alpha = 0.22f), radius = height * 0.06f, center = center)
            drawCircle(color = Color.White.copy(alpha = 0.16f), radius = height * 0.05f, center = Offset(width * 0.58f, height * 0.22f))
            drawCircle(color = Color.White.copy(alpha = 0.12f), radius = height * 0.09f, center = Offset(width * 0.47f, height * 0.82f))
        }
        Box(
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 6.dp)
                    .size(42.dp)
                    .graphicsLayer {
                        rotationZ = 16f
                        translationX = 4.dp.toPx()
                        translationY = 4.dp.toPx()
                    }.shadow(4.dp, RoundedCornerShape(6.dp))
                    .clip(RoundedCornerShape(6.dp))
                    .background(card.accentSquareColor.copy(alpha = 0.92f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = card.icon,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.94f),
                modifier = Modifier.size(22.dp),
            )
        }
        Text(
            text = label,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 17.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 8.dp, end = 54.dp),
        )
    }
}

@Composable
private fun MetrofySearchSuggestions(
    uiState: SearchUiState,
    onSuggestionClick: (String) -> Unit,
    onSuggestionInsert: (String) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val queries =
        uiState.searchSuggestions
            ?.queries
            .orEmpty()
            .distinct()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
    ) {
        items(queries, key = { it }) { query ->
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable { onSuggestionClick(query) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = MetrofyIcons.SearchOutline,
                    contentDescription = null,
                    tint = MetrofyColors.TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = query,
                    color = MetrofyColors.TextPrimary,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onSuggestionInsert(query) }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = MetrofyIcons.BackArrow,
                        contentDescription = null,
                        tint = MetrofyColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MetrofySearchResults(
    uiState: SearchUiState,
    text: SearchContentText,
    onItemClick: (YTItem) -> Unit,
    onItemLongClick: (YTItem) -> Unit,
    onFilterSelected: (SearchFilter?) -> Unit,
    onLoadMore: () -> Unit,
    currentSongId: String?,
    modifier: Modifier = Modifier,
    listState: LazyListState,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val selectedFilter = uiState.selectedFilter
    val filteredResults = uiState.filteredResults
    val showingFilteredResults = selectedFilter != null && filteredResults != null
    val summaries = uiState.searchSummary?.summaries.orEmpty()
    val items =
        remember(uiState.searchSummary, uiState.filteredResults, selectedFilter) {
            if (showingFilteredResults) {
                filteredResults?.items.orEmpty()
            } else {
                summaries.flatMap { it.items }.distinctBy { it.id }
            }
        }
    val isSearching = uiState.isSearching
    val showNoResults = uiState.hasSearched && !isSearching && !uiState.searchFailed && items.isEmpty()
    val showTopResult = selectedFilter == null && !isSearching && !uiState.searchFailed && items.isNotEmpty()
    val listItems = if (showTopResult) items.drop(1) else items
    val swipeFeedback = rememberMetrofySwipeFeedback()

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(top = 4.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
        ) {
            item(key = "spotify_search_filters") {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val filterChips =
                        listOf<Pair<SearchFilter?, String>>(
                            null to text.filterAll,
                            SearchFilter.SONG to text.filterSongs,
                            SearchFilter.ARTIST to text.filterArtists,
                            SearchFilter.ALBUM to text.filterAlbums,
                            SearchFilter.FEATURED_PLAYLIST to text.filterPlaylists,
                        )
                    filterChips.forEach { (filter, label) ->
                        val selected =
                            if (filter == SearchFilter.FEATURED_PLAYLIST) {
                                selectedFilter == SearchFilter.FEATURED_PLAYLIST ||
                                    selectedFilter == SearchFilter.COMMUNITY_PLAYLIST
                            } else {
                                selectedFilter == filter
                            }
                        MetrofyFilterChip(
                            text = label,
                            selected = selected,
                            onClick = { onFilterSelected(filter) },
                            modifier = Modifier.height(32.dp),
                        )
                    }
                }
            }

            if (isSearching) {
                item(key = "spotify_search_loading") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        ContainedLoadingIndicator()
                    }
                }
                return@LazyColumn
            }

            if (uiState.searchFailed) {
                item(key = "spotify_search_failed") {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = stringResource(Res.string.search_online_failed),
                            color = MetrofyColors.TextSecondary,
                        )
                        TextButton(onClick = { onFilterSelected(selectedFilter) }) {
                            Text(stringResource(Res.string.try_again), color = MetrofyColors.TextPrimary)
                        }
                    }
                }
            }

            if (items.isEmpty() && showNoResults) {
                item(key = "spotify_search_empty") {
                    Text(
                        text = text.noResultsFound,
                        color = MetrofyColors.TextSecondary,
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                    )
                }
            } else {
                if (showTopResult) {
                    val topItem = items.first()
                    item(key = "spotify_search_top_result") {
                        MetrofySearchTopResultCard(
                            item = topItem,
                            label = text.topResults,
                            subtitle = topItem.metrofyResultSubtitle(text),
                            onClick = { onItemClick(topItem) },
                            onLongClick = { onItemLongClick(topItem) },
                        )
                    }
                }
                items(
                    listItems,
                    key = {
                        it.id +
                            when (it) {
                                is SongItem -> "s"
                                is AlbumItem -> "a"
                                is PlaylistItem -> "p"
                                is ArtistItem -> "r"
                                else -> "o"
                            }
                    },
                ) { item ->
                    val isCurrent = item is SongItem && (item.id == currentSongId)
                    val rowContent: @Composable () -> Unit = {
                        MetrofyListItem(
                            title = item.displayTitle,
                            subtitle = item.metrofyResultSubtitle(text),
                            artworkUrl = item.displayThumbnailUrl,
                            onClick = { onItemClick(item) },
                            onLongClick = { onItemLongClick(item) },
                            circular = item is ArtistItem,
                            isExplicit = item is SongItem && item.isExplicit,
                            titleColor = if (isCurrent) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                            trailing = {
                                IconButton(onClick = { onItemLongClick(item) }, modifier = Modifier.size(40.dp)) {
                                    Icon(
                                        imageVector = MetrofyIcons.MoreVert,
                                        contentDescription = stringResource(Res.string.more_options),
                                        tint = MetrofyColors.TextSecondary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            },
                        )
                    }
                    if (item is SongItem) {
                        MetrofySongSwipeRow(
                            song = item,
                            feedbackState = swipeFeedback,
                        ) {
                            rowContent()
                        }
                    } else {
                        rowContent()
                    }
                }
            }

            if (showingFilteredResults && filteredResults?.continuation != null) {
                item(key = "spotify_search_more") {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        TextButton(onClick = onLoadMore, enabled = !uiState.isLoadingMore) {
                            Text(
                                text =
                                    if (uiState.isLoadingMore) {
                                        stringResource(
                                            Res.string.loading,
                                        )
                                    } else {
                                        stringResource(Res.string.more_options)
                                    },
                                color = MetrofyColors.TextPrimary,
                            )
                        }
                    }
                }
            }
        }
        MetrofySwipeFeedbackBanner(
            state = swipeFeedback,
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = contentPadding.calculateBottomPadding() + 12.dp),
        )
    }
}

@Composable
private fun MetrofySearchTopResultCard(
    item: YTItem,
    label: String,
    subtitle: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            color = MetrofyColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
        )
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF1E1E1E))
                    .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                    .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MetrofyArtwork(
                url = item.displayThumbnailUrl,
                modifier = Modifier.size(56.dp),
                shape = if (item is ArtistItem) CircleShape else RoundedCornerShape(6.dp),
                contentDescription = item.displayTitle,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.displayTitle,
                    color = MetrofyColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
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

private fun YTItem.metrofyResultSubtitle(text: SearchContentText): String =
    when (this) {
        is SongItem -> artists.displayNames()
        is AlbumItem -> artists.displayNames()
        is PlaylistItem -> author.orEmpty().ifBlank { text.playlist }
        is ArtistItem -> text.artist
        else -> ""
    }
