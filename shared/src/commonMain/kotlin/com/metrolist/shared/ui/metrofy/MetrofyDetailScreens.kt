/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)

package com.metrolist.shared.ui.metrofy

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.about
import com.metrolist.shared.generated.resources.add
import com.metrolist.shared.generated.resources.add_to_library
import com.metrolist.shared.generated.resources.add_to_playlist
import com.metrolist.shared.generated.resources.album
import com.metrolist.shared.generated.resources.album_order_original
import com.metrolist.shared.generated.resources.artist
import com.metrolist.shared.generated.resources.artist_latest_release
import com.metrolist.shared.generated.resources.back
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.clear
import com.metrolist.shared.generated.resources.credits_collaborators_section
import com.metrolist.shared.generated.resources.credits_creator_section
import com.metrolist.shared.generated.resources.edit
import com.metrolist.shared.generated.resources.more_options
import com.metrolist.shared.generated.resources.pause
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.playlist_order_original
import com.metrolist.shared.generated.resources.remove_from_library
import com.metrolist.shared.generated.resources.retry
import com.metrolist.shared.generated.resources.saved
import com.metrolist.shared.generated.resources.search
import com.metrolist.shared.generated.resources.search_no_results
import com.metrolist.shared.generated.resources.see_all
import com.metrolist.shared.generated.resources.share
import com.metrolist.shared.generated.resources.show_less
import com.metrolist.shared.generated.resources.show_more
import com.metrolist.shared.generated.resources.shuffle
import com.metrolist.shared.generated.resources.song_count
import com.metrolist.shared.generated.resources.sort_options
import com.metrolist.shared.generated.resources.spotify_duration_hours
import com.metrolist.shared.generated.resources.spotify_duration_hours_minutes
import com.metrolist.shared.generated.resources.spotify_duration_minutes
import com.metrolist.shared.generated.resources.spotify_duration_seconds
import com.metrolist.shared.generated.resources.subscribe
import com.metrolist.shared.generated.resources.subscribed
import com.metrolist.shared.generated.resources.title
import com.metrolist.shared.generated.resources.top_tracks
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistPageResult
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.canEdit
import com.metrolist.shared.model.displayThumbnailUrl
import com.metrolist.shared.model.filterForPlaylistSearch
import com.metrolist.shared.model.matchesNormalizedSongQuery
import com.metrolist.shared.model.organizeMetrofyArtistSections
import com.metrolist.shared.model.playlistLazyItemKeys
import com.metrolist.shared.model.playlistOccurrenceIdentity
import com.metrolist.shared.model.playlistSearchIndices
import com.metrolist.shared.settings.displayNames
import com.metrolist.shared.settings.displayTitle
import com.metrolist.shared.state.SongLikeState
import com.metrolist.shared.state.SongMetadataState
import com.metrolist.shared.ui.components.ContainedLoadingIndicator
import com.metrolist.shared.ui.components.LocalDownloadedSongIds
import com.metrolist.shared.ui.components.ModalBottomSheet
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.ui.components.rememberItemPlayback
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.navigation.NavigationBackHandler
import com.metrolist.shared.ui.screens.AlbumContentText
import com.metrolist.shared.ui.screens.PlaylistContentText
import com.metrolist.shared.utils.formatDuration
import com.metrolist.shared.utils.normalizeForSearch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
private fun MetrofyScrimIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 22.dp,
) {
    Box(
        modifier = modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.48f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MetrofyColors.TextPrimary,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
private fun MetrofyDetailHeader(
    seedUrl: String?,
    title: String,
    subtitle: String?,
    description: String?,
    artworkUrl: String?,
    circular: Boolean,
    fallbackIcon: ImageVector?,
    onBackClick: (() -> Unit)?,
    onMoreOptions: (() -> Unit)?,
    onSubtitleClick: (() -> Unit)? = null,
    isPlaying: Boolean,
    isShuffleEnabled: Boolean = false,
    onShuffle: (() -> Unit)? = null,
    isFavorite: Boolean = false,
    onFavorite: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    downloadState: CollectionDownloadState? = null,
    onDownloadClick: (() -> Unit)? = null,
    onPlay: () -> Unit,
    authorName: String? = null,
    authorThumbnail: String? = null,
    onAuthorClick: (() -> Unit)? = null,
    topContent: (@Composable () -> Unit)? = null,
    extraActions: (@Composable () -> Unit)? = null,
    bottomContent: (@Composable () -> Unit)? = null,
    topPadding: Dp = 0.dp,
    isLikedSongs: Boolean = false,
) {
    val defaultHeaderColors = rememberMetrofyHeaderColors(seedUrl)
    val headerColors =
        if (isLikedSongs && artworkUrl.isNullOrBlank()) {
            listOf(Color(0xFF450AF5), Color(0xFF282268), MetrofyColors.Background)
        } else {
            defaultHeaderColors
        }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(headerColors))
                .padding(top = topPadding)
                .padding(bottom = 12.dp),
    ) {
        // Hosts with their own top bar pass a null back callback; keep the
        // header navigation and overflow out of that bar's way.
        if (onBackClick != null) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MetrofyScrimIconButton(
                    icon = MetrofyIcons.BackArrow,
                    contentDescription = stringResource(Res.string.back),
                    onClick = onBackClick,
                )
                Spacer(Modifier.weight(1f))
                if (onMoreOptions != null) {
                    MetrofyScrimIconButton(
                        icon = MetrofyIcons.MoreVert,
                        contentDescription = stringResource(Res.string.more_options),
                        onClick = onMoreOptions,
                    )
                }
            }
        }
        topContent?.invoke()
        val artworkSize = if (circular) 180.dp else 228.dp
        val artworkShape = if (circular) CircleShape else RoundedCornerShape(4.dp)
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (!artworkUrl.isNullOrBlank()) {
                MetrofyArtwork(
                    url = artworkUrl,
                    modifier =
                        Modifier
                            .padding(top = 4.dp)
                            .size(artworkSize)
                            .shadow(16.dp, artworkShape),
                    shape = artworkShape,
                    contentDescription = title,
                )
            } else if (isLikedSongs) {
                MetrofyLikedSongsCover(
                    size = 216.dp,
                    modifier =
                        Modifier
                            .padding(top = 4.dp)
                            .shadow(16.dp, RoundedCornerShape(8.dp)),
                    cornerRadius = 8.dp,
                )
            } else {
                Box(
                    modifier =
                        Modifier
                            .padding(top = 4.dp)
                            .size(artworkSize)
                            .shadow(16.dp, artworkShape)
                            .clip(artworkShape)
                            .background(MetrofyColors.Elevated),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = fallbackIcon ?: MetrofyIcons.PlaylistNote,
                        contentDescription = null,
                        tint = MetrofyColors.TextSecondary,
                        modifier = Modifier.size(64.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = title,
            color = MetrofyColors.TextPrimary,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.5).sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (!description.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = description,
                color = MetrofyColors.TextSecondary,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
        }
        if (!authorName.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .then(
                            if (onAuthorClick != null) {
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(onClick = onAuthorClick)
                            } else {
                                Modifier
                            },
                        ).padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!authorThumbnail.isNullOrBlank()) {
                    MetrofyArtwork(
                        url = authorThumbnail,
                        modifier = Modifier.size(28.dp),
                        shape = CircleShape,
                        contentDescription = authorName,
                    )
                } else {
                    Box(
                        modifier =
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(MetrofyColors.Elevated),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MetrofyIcons.ProfilePerson,
                            contentDescription = null,
                            tint = MetrofyColors.TextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Text(
                    text = authorName,
                    color = MetrofyColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (onAuthorClick != null) {
                    Icon(
                        imageVector = MetrolistIcons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = MetrofyColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                color = MetrofyColors.TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .then(if (onSubtitleClick != null) Modifier.clickable(onClick = onSubtitleClick) else Modifier),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (onFavorite != null) {
                MetrofyIconButton(
                    icon = if (isFavorite) MetrofyIcons.CheckCircleFilled else MetrofyIcons.AddCircleOutline,
                    contentDescription = stringResource(if (isFavorite) Res.string.remove_from_library else Res.string.add_to_library),
                    onClick = onFavorite,
                    tint = if (isFavorite) MetrofyColors.Accent else MetrofyColors.TextSecondary,
                    modifier = Modifier.size(44.dp),
                    iconSize = 24.dp,
                )
            }
            if (downloadState != null && onDownloadClick != null && downloadState.status != CollectionDownloadStatus.EMPTY) {
                MetrofyCollectionDownloadButton(state = downloadState, onClick = onDownloadClick)
            }
            if (onShare != null) {
                MetrofyIconButton(
                    icon = MetrofyIcons.Share,
                    contentDescription = stringResource(Res.string.share),
                    onClick = onShare,
                    tint = MetrofyColors.TextSecondary,
                    modifier = Modifier.size(44.dp),
                    iconSize = 24.dp,
                )
            }
            extraActions?.invoke()
            Spacer(Modifier.weight(1f))
            if (onShuffle != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    MetrofyIconButton(
                        icon = MetrofyIcons.Shuffle,
                        contentDescription = stringResource(Res.string.shuffle),
                        onClick = onShuffle,
                        tint = if (isShuffleEnabled) MetrofyColors.Accent else MetrofyColors.TextSecondary,
                        modifier = Modifier.size(44.dp),
                        iconSize = 24.dp,
                    )
                    MetrofyActiveDot(visible = isShuffleEnabled)
                }
            }
            Spacer(Modifier.width(4.dp))
            MetrofyCircleButton(
                icon = if (isPlaying) MetrofyIcons.Pause else MetrofyIcons.Play,
                contentDescription = stringResource(if (isPlaying) Res.string.pause else Res.string.play),
                onClick = onPlay,
                size = 56.dp,
                iconSize = 30.dp,
            )
        }
        bottomContent?.invoke()
    }
}

@Composable
private fun MetrofyHeaderShortcutPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = MetrofyColors.TintedBase,
        contentColor = MetrofyColors.TextPrimary,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MetrofyPeopleSheet(
    authorName: String,
    authorThumbnail: String?,
    songCount: Int,
    onDismiss: () -> Unit,
    onOpenAuthor: (() -> Unit)? = null,
) {
    val role = stringResource(Res.string.credits_creator_section)
    val countLabel =
        if (songCount > 0) {
            pluralStringResource(Res.plurals.song_count, songCount, songCount)
        } else {
            null
        }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        containerColor = MetrofyColors.SheetBackground,
        contentColor = MetrofyColors.TextPrimary,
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
                            .background(MetrofyColors.SheetHandle),
                )
            }
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 24.dp)) {
            Text(
                text = stringResource(Res.string.credits_collaborators_section),
                color = MetrofyColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            )
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MetrofyColors.Divider,
            )
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .then(if (onOpenAuthor != null) Modifier.clickable(onClick = onOpenAuthor) else Modifier)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!authorThumbnail.isNullOrBlank()) {
                    MetrofyArtwork(
                        url = authorThumbnail,
                        modifier = Modifier.size(48.dp),
                        shape = CircleShape,
                        contentDescription = authorName,
                    )
                } else {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(MetrofyColors.Elevated),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MetrofyIcons.ProfilePerson,
                            contentDescription = null,
                            tint = MetrofyColors.TextSecondary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = authorName,
                        color = MetrofyColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = listOfNotNull(role, countLabel).joinToString(" • "),
                        color = MetrofyColors.TextSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onOpenAuthor != null) {
                    Icon(
                        imageVector = MetrolistIcons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = MetrofyColors.TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun formatMetrofyCollectionDuration(totalSeconds: Long): String? {
    if (totalSeconds <= 0L) return null
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return when {
        hours > 0L && minutes > 0L -> stringResource(Res.string.spotify_duration_hours_minutes, hours.toInt(), minutes.toInt())
        hours > 0L -> stringResource(Res.string.spotify_duration_hours, hours.toInt())
        minutes > 0L -> stringResource(Res.string.spotify_duration_minutes, minutes.toInt())
        else -> stringResource(Res.string.spotify_duration_seconds, seconds.toInt())
    }
}

@Composable
private fun MetrofyPlayingEqualizer(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    MetrofyNowPlayingBars(
        isPlaying = isPlaying,
        color = MetrofyColors.Accent,
        modifier = modifier,
    )
}

@Composable
private fun MetrofyTrackRow(
    index: Int,
    song: SongItem,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onMenuClick: (() -> Unit)?,
    onLongClick: (() -> Unit)? = null,
    onSaveClick: (() -> Unit)? = null,
    showArtwork: Boolean = false,
    showIndex: Boolean = true,
    dragHandleModifier: Modifier? = null,
    isSelected: Boolean = false,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val isLiked = song.id in SongLikeState.likedSongIdsState
    val downloadedIds = LocalDownloadedSongIds.current
    val trackDownloadStates = LocalTrackDownloadStates.current
    val downloadState = resolveTrackDownloadState(song.id, downloadedIds, trackDownloadStates)
    val interactionModifier =
        if (onLongClick != null) {
            Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
        } else {
            Modifier.clickable(onClick = onClick)
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .then(interactionModifier)
                .background(if (isSelected) MetrofyColors.Accent.copy(alpha = 0.12f) else Color.Transparent)
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (dragHandleModifier != null) {
            Box(
                modifier = Modifier.size(32.dp).then(dragHandleModifier),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MetrolistIcons.Outlined.DragHandle,
                    contentDescription = stringResource(Res.string.sort_options),
                    tint = MetrofyColors.TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (showIndex) {
            Text(
                text = (index + 1).toString(),
                color = if (isCurrent) MetrofyColors.Accent else MetrofyColors.TextSecondary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal,
                modifier = Modifier.width(20.dp),
                textAlign = TextAlign.Center,
            )
        }
        if (showArtwork) {
            MetrofyArtwork(
                url = song.displayThumbnailUrl,
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(4.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isCurrent) {
                    MetrofyPlayingEqualizer(isPlaying = isPlaying)
                }
                Text(
                    text = song.displayTitle,
                    color = if (isCurrent) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val artistText = song.artists.displayNames()
            if (downloadState.status != TrackDownloadStatus.NOT_DOWNLOADED || song.isExplicit || artistText.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    MetrofyTrackDownloadIndicator(state = downloadState)
                    if (song.isExplicit) {
                        MetrofyExplicitBadge()
                    }
                    if (artistText.isNotBlank()) {
                        Text(
                            text = artistText,
                            color = MetrofyColors.TextSecondary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        val duration = song.duration
        if (duration != null && duration > 0 && !showArtwork) {
            Text(
                text = formatDuration(duration * 1000L),
                color = MetrofyColors.TextSecondary,
                fontSize = 12.sp,
            )
        }
        if (onSaveClick != null) {
            MetrofySaveToggleButton(
                isSaved = isLiked,
                onClick = onSaveClick,
                circleSize = 20.dp,
                iconSize = 14.dp,
                touchTargetSize = 32.dp,
            )
        }
        trailingContent?.invoke()
        if (onMenuClick != null) {
            IconButton(onClick = onMenuClick, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = MetrofyIcons.MoreVert,
                    contentDescription = stringResource(Res.string.more_options),
                    tint = MetrofyColors.TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

private enum class MetrofyCollectionSort {
    DEFAULT,
    TITLE,
    ARTIST,
}

private fun sortMetrofySongs(
    songs: List<SongItem>,
    sort: MetrofyCollectionSort,
): List<SongItem> =
    when (sort) {
        MetrofyCollectionSort.DEFAULT -> {
            songs
        }

        MetrofyCollectionSort.TITLE -> {
            songs.sortedBy { it.displayTitle.lowercase() }
        }

        MetrofyCollectionSort.ARTIST -> {
            songs.sortedWith(
                compareBy<SongItem> { it.artists.displayNames().lowercase() }
                    .thenBy { it.displayTitle.lowercase() },
            )
        }
    }

@Composable
private fun MetrofySortPickerSheet(
    selected: MetrofyCollectionSort,
    defaultLabel: String,
    onSelect: (MetrofyCollectionSort) -> Unit,
    onDismiss: () -> Unit,
) {
    val options =
        listOf(
            MetrofyCollectionSort.DEFAULT to defaultLabel,
            MetrofyCollectionSort.TITLE to stringResource(Res.string.title),
            MetrofyCollectionSort.ARTIST to stringResource(Res.string.artist),
        )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        containerColor = MetrofyColors.SheetBackground,
        contentColor = MetrofyColors.TextPrimary,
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
                            .background(MetrofyColors.SheetHandle),
                )
            }
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            Text(
                text = stringResource(Res.string.sort_options),
                color = MetrofyColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            )
            HorizontalDivider(thickness = 0.5.dp, color = MetrofyColors.Divider)
            options.forEach { (option, label) ->
                val isSelected = option == selected
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clickable {
                                onSelect(option)
                                onDismiss()
                            }.padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = label,
                        color = if (isSelected) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = MetrofyIcons.CheckMark,
                            contentDescription = null,
                            tint = MetrofyColors.Accent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun MetrofyFindAndSortBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    sort: MetrofyCollectionSort,
    onSortClick: () -> Unit,
    modifier: Modifier = Modifier,
    showSearch: Boolean = true,
    showSort: Boolean = true,
    sortContent: (@Composable () -> Unit)? = null,
    collapsibleSearch: Boolean = false,
    searchExpanded: Boolean = false,
    onSearchExpandedChange: ((Boolean) -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val isExpanded = !collapsibleSearch || searchExpanded
    LaunchedEffect(collapsibleSearch, searchExpanded) {
        if (collapsibleSearch && searchExpanded) {
            focusRequester.requestFocus()
        }
    }
    val sortLabel =
        when (sort) {
            MetrofyCollectionSort.DEFAULT -> stringResource(Res.string.sort_options)
            MetrofyCollectionSort.TITLE -> stringResource(Res.string.title)
            MetrofyCollectionSort.ARTIST -> stringResource(Res.string.artist)
        }
    val isSortActive = sort != MetrofyCollectionSort.DEFAULT
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (showSearch) {
            if (collapsibleSearch && !isExpanded) {
                Surface(
                    onClick = { onSearchExpandedChange?.invoke(true) },
                    modifier = Modifier.weight(1f).height(40.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = MetrofyColors.TintedBase,
                    contentColor = MetrofyColors.TextPrimary,
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = MetrofyIcons.SearchOutline,
                            contentDescription = null,
                            tint = MetrofyColors.TextPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = placeholder,
                            color = MetrofyColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                Surface(
                    modifier = Modifier.weight(1f).height(40.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = MetrofyColors.TintedBase,
                    contentColor = MetrofyColors.TextPrimary,
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = MetrofyIcons.SearchOutline,
                            contentDescription = null,
                            tint = MetrofyColors.TextPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                        BasicTextField(
                            value = query,
                            onValueChange = onQueryChange,
                            modifier = Modifier.weight(1f).focusRequester(focusRequester),
                            singleLine = true,
                            textStyle =
                                TextStyle(
                                    color = MetrofyColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                            cursorBrush = SolidColor(MetrofyColors.Accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                            decorationBox = { innerTextField ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (query.isEmpty()) {
                                        Text(
                                            text = placeholder,
                                            color = MetrofyColors.TextPrimary.copy(alpha = 0.72f),
                                            fontSize = 14.sp,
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
                            IconButton(
                                onClick = {
                                    onQueryChange("")
                                    focusRequester.requestFocus()
                                },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = MetrofyIcons.Close,
                                    contentDescription = stringResource(Res.string.clear),
                                    tint = MetrofyColors.TextPrimary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        } else if (showSort || sortContent != null) {
            Spacer(Modifier.weight(1f))
        }
        if (collapsibleSearch && isExpanded) {
            Text(
                text = stringResource(Res.string.cancel),
                color = MetrofyColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            onQueryChange("")
                            onSearchExpandedChange?.invoke(false)
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        }.padding(horizontal = 8.dp, vertical = 10.dp),
            )
        } else if (sortContent != null) {
            sortContent()
        } else if (showSort) {
            Surface(
                onClick = onSortClick,
                modifier = Modifier.height(40.dp),
                shape = RoundedCornerShape(8.dp),
                color = MetrofyColors.TintedBase,
                contentColor = if (isSortActive) MetrofyColors.Accent else MetrofyColors.TextPrimary,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = MetrofyIcons.SortArrows,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = sortLabel,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun MetrofyAlbumContent(
    album: AlbumItem,
    songs: List<SongItem>,
    text: AlbumContentText,
    paginationContent: (@Composable () -> Unit)?,
    onPlayAll: (List<SongItem>) -> Unit,
    onShuffle: (List<SongItem>) -> Unit,
    onMoreOptions: (() -> Unit)?,
    isFavorite: Boolean,
    onFavorite: (() -> Unit)?,
    onArtistClick: (String) -> Unit,
    onTrackClick: (SongItem, List<SongItem>, Int) -> Unit,
    onTrackMenuClick: (SongItem) -> Unit,
    onBackClick: (() -> Unit)?,
    modifier: Modifier,
    listState: LazyListState,
    contentPadding: PaddingValues,
    currentSongId: String?,
    isPlaying: Boolean,
    description: String?,
    otherVersions: List<AlbumItem>,
    onAlbumClick: (String) -> Unit,
    @Suppress("UNUSED_PARAMETER")
    trackContainer: @Composable (SongItem, @Composable () -> Unit) -> Unit,
    searchQuery: String = "",
    onSearchQueryChange: ((String) -> Unit)? = null,
    searchAvailable: Boolean = true,
    sortAvailable: Boolean = true,
    onTrackLongClick: ((SongItem, List<SongItem>) -> Unit)? = null,
    downloadState: CollectionDownloadState? = null,
    onDownloadClick: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
) {
    val seedUrl = album.thumbnail ?: songs.firstOrNull()?.thumbnail
    val isAlbumPlaying = isPlaying && songs.any { it.id == currentSongId }
    val swipeFeedback = rememberMetrofySwipeFeedback()
    var savedInSheetSong by remember { mutableStateOf<SongItem?>(null) }
    var showSortPicker by remember(album.id) { mutableStateOf(false) }
    val changesSavedLabel = stringResource(Res.string.saved)
    val albumLabel = stringResource(Res.string.album)
    val defaultSortLabel = stringResource(Res.string.album_order_original)
    val albumArtistName = album.artists.displayNames().takeIf { it.isNotBlank() }
    val albumArtistThumbnail = album.artists.firstOrNull()?.thumbnail
    val albumArtistId = album.artists.firstOrNull { !it.id.isNullOrBlank() }?.id
    val albumMetadataText =
        listOfNotNull(
            albumLabel,
            album.year?.takeIf { it.isNotBlank() },
        ).joinToString(separator = " • ")
    val metadataRevision by SongMetadataState.revision.collectAsState()
    var internalQuery by remember(album.id) { mutableStateOf("") }
    val externalSearch = onSearchQueryChange
    val rawQuery = if (externalSearch != null) searchQuery else internalQuery
    val activeQuery = if (searchAvailable) rawQuery.trim() else ""
    val updateQuery: (String) -> Unit = { next ->
        if (externalSearch != null) externalSearch(next) else internalQuery = next
    }
    var albumSort by remember(album.id) { mutableStateOf(MetrofyCollectionSort.DEFAULT) }
    val displayedSongs =
        remember(songs, activeQuery, albumSort, metadataRevision) {
            sortMetrofySongs(songs.filterForPlaylistSearch(activeQuery), albumSort)
        }
    val findPlaceholder = stringResource(Res.string.search)
    val totalDurationSeconds =
        remember(songs, album.duration) {
            val summed = songs.sumOf { it.duration?.takeIf { d -> d > 0L } ?: 0L }
            if (summed > 0L) summed else album.duration?.takeIf { it > 0L } ?: 0L
        }
    val formattedDuration = formatMetrofyCollectionDuration(totalDurationSeconds)
    val albumSongCountText =
        if (songs.isNotEmpty()) pluralStringResource(Res.plurals.song_count, songs.size, songs.size) else null
    val albumFooterText =
        listOfNotNull(
            albumSongCountText,
            formattedDuration,
        ).joinToString(separator = " • ")
    Box(modifier = modifier.fillMaxSize().background(MetrofyColors.Background)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(top = 0.dp, bottom = contentPadding.calculateBottomPadding()),
        ) {
            item(key = "spotify_album_header") {
                MetrofyDetailHeader(
                    seedUrl = seedUrl,
                    title = album.title,
                    subtitle = albumMetadataText,
                    description = description,
                    artworkUrl = album.thumbnail,
                    circular = false,
                    fallbackIcon = MetrolistIcons.Outlined.Album,
                    onBackClick = onBackClick,
                    onMoreOptions = onMoreOptions,
                    isPlaying = isAlbumPlaying,
                    onShuffle = { onShuffle(displayedSongs) },
                    isFavorite = isFavorite,
                    onFavorite = onFavorite,
                    downloadState = downloadState,
                    onDownloadClick = onDownloadClick,
                    onShare = onShare,
                    onPlay = { onPlayAll(displayedSongs) },
                    topPadding = contentPadding.calculateTopPadding(),
                    authorName = albumArtistName,
                    authorThumbnail = albumArtistThumbnail,
                    onAuthorClick = albumArtistId?.let { artistId -> { onArtistClick(artistId) } },
                    topContent =
                        if (searchAvailable || sortAvailable) {
                            {
                                MetrofyFindAndSortBar(
                                    query = rawQuery,
                                    onQueryChange = updateQuery,
                                    placeholder = findPlaceholder,
                                    sort = albumSort,
                                    onSortClick = { showSortPicker = true },
                                    showSearch = searchAvailable,
                                    showSort = sortAvailable,
                                )
                            }
                        } else {
                            null
                        },
                )
            }
            if (activeQuery.isNotBlank() && displayedSongs.isEmpty()) {
                item(key = "spotify_album_search_empty") {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(Res.string.search_no_results),
                            color = MetrofyColors.TextSecondary,
                            fontSize = 14.sp,
                        )
                    }
                }
            }
            itemsIndexed(displayedSongs, key = { index, song -> "${song.id}:$index" }) { index, song ->
                MetrofySongSwipeRow(
                    song = song,
                    feedbackState = swipeFeedback,
                    onChangeClick = { savedInSheetSong = it },
                ) {
                    MetrofyTrackRow(
                        index = index,
                        song = song,
                        isCurrent = song.id == currentSongId,
                        isPlaying = isPlaying,
                        onClick = { onTrackClick(song, displayedSongs, index) },
                        onMenuClick = { onTrackMenuClick(song) },
                        onLongClick = onTrackLongClick?.let { callback -> { callback(song, displayedSongs) } },
                        onSaveClick = { savedInSheetSong = song },
                    )
                }
            }
            if (activeQuery.isBlank() && albumFooterText.isNotBlank()) {
                item(key = "spotify_album_footer") {
                    Text(
                        text = albumFooterText,
                        color = MetrofyColors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
                    )
                }
            }
            if (otherVersions.isNotEmpty() && activeQuery.isBlank()) {
                item(key = "spotify_album_other_versions_title") {
                    Text(
                        text = text.otherVersions,
                        color = MetrofyColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
                items(otherVersions, key = { "other_${it.id}" }) { other ->
                    MetrofyListItem(
                        title = other.title,
                        subtitle = other.artists.displayNames(),
                        artworkUrl = other.thumbnail,
                        onClick = { onAlbumClick(other.id) },
                    )
                }
            }
            if (paginationContent != null) {
                item(key = "spotify_album_pagination") { paginationContent() }
            }
        }
        MetrofySwipeFeedbackBanner(
            state = swipeFeedback,
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = contentPadding.calculateBottomPadding() + 12.dp),
        )
        savedInSheetSong?.let { sheetSong ->
            MetrofySavedInSheet(
                song = sheetSong,
                onDismiss = { savedInSheetSong = null },
                onSaved = { swipeFeedback.show(changesSavedLabel) },
            )
        }
        if (showSortPicker) {
            MetrofySortPickerSheet(
                selected = albumSort,
                defaultLabel = defaultSortLabel,
                onSelect = { albumSort = it },
                onDismiss = { showSortPicker = false },
            )
        }
    }
}

private fun PlaylistItem?.isLikedSongsPlaylist(): Boolean {
    val id = this?.id?.trim()?.lowercase() ?: return false
    return id == "liked" ||
        id == "auto:liked" ||
        id == "local:liked" ||
        id == "lm" ||
        id == "vllm" ||
        id.startsWith("lm:")
}

@Composable
internal fun MetrofyPlaylistContent(
    playlist: PlaylistItem?,
    songs: List<SongItem>,
    artworkSongs: List<SongItem>,
    previewThumbnail: String?,
    loadingHeader: (@Composable () -> Unit)?,
    paginationContent: (@Composable () -> Unit)?,
    text: PlaylistContentText,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onTrackClick: (SongItem, Int) -> Unit,
    onTrackMenuClick: (SongItem, Int) -> Unit,
    onBackClick: (() -> Unit)?,
    fallbackIcon: ImageVector?,
    isFavorite: Boolean,
    onFavorite: (() -> Unit)?,
    onMoreOptions: (() -> Unit)?,
    onArtistClick: ((String) -> Unit)?,
    modifier: Modifier,
    listState: LazyListState,
    contentPadding: PaddingValues,
    currentSongId: String?,
    currentQueueItemId: String? = null,
    currentSongOccurrenceKey: String? = null,
    isPlaying: Boolean,
    suggestions: List<SongItem>,
    emptyContent: (@Composable () -> Unit)?,
    onAddSong: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    searchQuery: String = "",
    onSearchQueryChange: ((String) -> Unit)? = null,
    searchEnabled: Boolean = true,
    onTrackLongClick: ((SongItem) -> Unit)? = null,
    scrollToSongId: String? = null,
    downloadState: CollectionDownloadState? = null,
    onDownloadClick: (() -> Unit)? = null,
    songCountLabel: String,
    preparedSongKeys: List<String>? = null,
    selectionActive: Boolean = false,
    selectionControls: (@Composable () -> Unit)? = null,
    isTrackSelected: (SongItem) -> Boolean = { false },
    trackTrailingContent: (@Composable (SongItem, Int) -> Unit)? = null,
    orderControls: (@Composable () -> Unit)? = null,
    inlineOrderControls: Boolean = false,
    aboveOrderControls: (@Composable () -> Unit)? = null,
    reorderMode: Boolean = false,
    onReorder: (fromIndex: Int, toIndex: Int) -> Unit = { _, _ -> },
    onReorderDragStarted: () -> Unit = {},
    onReorderFinished: () -> Unit = {},
    onAddSuggestion: ((SongItem) -> Unit)? = null,
    isAddingSuggestion: Boolean = false,
    suggestionFooter: (@Composable () -> Unit)? = null,
) {
    if (playlist == null && songs.isEmpty()) {
        Box(modifier = modifier.fillMaxSize().background(MetrofyColors.Background), contentAlignment = Alignment.Center) {
            if (loadingHeader != null) {
                loadingHeader()
            } else if (emptyContent != null) {
                emptyContent()
            } else {
                ContainedLoadingIndicator()
            }
        }
        return
    }
    val seedUrl = previewThumbnail ?: playlist?.thumbnail ?: artworkSongs.firstOrNull()?.thumbnail
    val artworkUrl = previewThumbnail ?: playlist?.thumbnail
    val isLikedSongs = remember(playlist?.id) { playlist.isLikedSongsPlaylist() }
    val isPlaylistPlaying = isPlaying && songs.any { it.id == currentSongId }
    val swipeFeedback = rememberMetrofySwipeFeedback()
    var savedInSheetSong by remember { mutableStateOf<SongItem?>(null) }
    var showPeopleSheet by remember(playlist?.id) { mutableStateOf(false) }
    var isPlaylistSearchOpen by remember(playlist?.id) { mutableStateOf(searchQuery.isNotBlank()) }
    val changesSavedLabel = stringResource(Res.string.saved)
    val metadataRevision by SongMetadataState.revision.collectAsState()
    val currentSongIdState = rememberUpdatedState(currentSongId)
    val currentQueueItemIdState = rememberUpdatedState(currentQueueItemId)
    val currentSongOccurrenceKeyState = rememberUpdatedState(currentSongOccurrenceKey)
    val isPlayingState = rememberUpdatedState(isPlaying)
    val preferQueueItemId =
        rememberUpdatedState(
            currentQueueItemId != null &&
                (songs.any { it.id == currentQueueItemId } || suggestions.any { it.id == currentQueueItemId }),
        )
    var internalQuery by remember(playlist?.id) { mutableStateOf("") }
    val externalSearch = onSearchQueryChange
    val rawQuery = if (externalSearch != null) searchQuery else internalQuery
    val playlistQuery = rawQuery.trim()
    val updateQuery: (String) -> Unit = { next ->
        if (externalSearch != null) externalSearch(next) else internalQuery = next
    }
    val playlistSearchExpanded = isPlaylistSearchOpen || rawQuery.isNotEmpty()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    NavigationBackHandler(enabled = playlistSearchExpanded) {
        isPlaylistSearchOpen = false
        updateQuery("")
        focusManager.clearFocus()
        keyboardController?.hide()
    }
    LaunchedEffect(reorderMode) {
        if (reorderMode && rawQuery.isNotEmpty()) {
            updateQuery("")
            isPlaylistSearchOpen = false
        }
    }
    val displayedIndices =
        remember(songs, playlistQuery, externalSearch == null) {
            if (externalSearch == null && playlistQuery.isNotEmpty()) {
                songs.playlistSearchIndices(playlistQuery)
            } else {
                null
            }
        }
    val displayedSongs = remember(songs, displayedIndices) { displayedIndices?.map(songs::get) ?: songs }
    val songKeys =
        if (preparedSongKeys != null && preparedSongKeys.size == songs.size &&
            (externalSearch != null || displayedIndices == null)
        ) {
            preparedSongKeys
        } else {
            remember(displayedSongs) { displayedSongs.playlistLazyItemKeys() }
        }
    val songIndexByKey by rememberUpdatedState(
        remember(songKeys, reorderMode) {
            if (reorderMode) songKeys.withIndex().associate { (index, key) -> key to index } else emptyMap()
        },
    )
    val moveSong by rememberUpdatedState(onReorder)
    var dragWasActive by remember { mutableStateOf(false) }
    val reorderableState =
        if (reorderMode) {
            rememberReorderableLazyListState(listState) { from, to ->
                val fromIndex = songIndexByKey[from.key]
                val toIndex = songIndexByKey[to.key]
                if (fromIndex != null && toIndex != null && fromIndex != toIndex) {
                    listState.requestScrollToItem(
                        listState.firstVisibleItemIndex,
                        listState.firstVisibleItemScrollOffset,
                    )
                    moveSong(fromIndex, toIndex)
                }
            }
        } else {
            null
        }
    LaunchedEffect(reorderableState?.isAnyItemDragging == true) {
        if (reorderableState?.isAnyItemDragging == true) {
            dragWasActive = true
        } else if (dragWasActive) {
            dragWasActive = false
            onReorderFinished()
        }
    }
    var pendingScrollSongId by rememberSaveable(scrollToSongId) { mutableStateOf(scrollToSongId) }
    LaunchedEffect(pendingScrollSongId, displayedSongs, playlistQuery) {
        val songId = pendingScrollSongId ?: return@LaunchedEffect
        if (playlistQuery.isNotEmpty()) return@LaunchedEffect
        val songIndex = displayedSongs.indexOfFirst { song -> song.id == songId }
        if (songIndex < 0) return@LaunchedEffect
        listState.scrollToItem(songIndex + 1)
        pendingScrollSongId = null
    }
    val authorName = playlist?.author?.takeIf { it.isNotBlank() }
    val authorThumbnail = playlist?.authorThumbnail?.takeIf { it.isNotBlank() }
    val canEditPlaylist = playlist?.canEdit == true
    val addSongAction = onAddSong.takeIf { canEditPlaylist }
    val editAction = onEdit.takeIf { canEditPlaylist }
    val findInPlaylistPlaceholder = stringResource(Res.string.search)
    val addLabel = stringResource(Res.string.add)
    val editLabel = stringResource(Res.string.edit)
    Box(modifier = modifier.fillMaxSize().background(MetrofyColors.Background)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(top = 0.dp, bottom = contentPadding.calculateBottomPadding()),
        ) {
            item(key = "spotify_playlist_header") {
                MetrofyDetailHeader(
                    seedUrl = seedUrl,
                    title = playlist?.title.orEmpty(),
                    subtitle = songCountLabel,
                    description = playlist?.description,
                    artworkUrl = artworkUrl,
                    circular = false,
                    fallbackIcon = fallbackIcon,
                    onBackClick = onBackClick,
                    onMoreOptions = onMoreOptions,
                    isPlaying = isPlaylistPlaying,
                    onShuffle = onShuffle,
                    isFavorite = isFavorite,
                    onFavorite = onFavorite,
                    onShare = onShare,
                    downloadState = downloadState,
                    onDownloadClick = onDownloadClick,
                    onPlay = onPlayAll,
                    authorName = authorName,
                    authorThumbnail = authorThumbnail,
                    onAuthorClick = authorName?.let { { showPeopleSheet = true } },
                    topPadding = contentPadding.calculateTopPadding(),
                    isLikedSongs = isLikedSongs,
                    topContent = {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            val showSearch = searchEnabled && !reorderMode
                            if (!selectionActive && (showSearch || inlineOrderControls)) {
                                MetrofyFindAndSortBar(
                                    query = rawQuery,
                                    onQueryChange = updateQuery,
                                    placeholder = findInPlaylistPlaceholder,
                                    sort = MetrofyCollectionSort.DEFAULT,
                                    onSortClick = {},
                                    showSearch = showSearch,
                                    sortContent = orderControls.takeIf { inlineOrderControls },
                                    showSort = false,
                                    collapsibleSearch = true,
                                    searchExpanded = playlistSearchExpanded,
                                    onSearchExpandedChange = { expanded -> isPlaylistSearchOpen = expanded },
                                )
                            }
                            aboveOrderControls?.let { controls ->
                                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
                                    controls()
                                }
                            }
                            orderControls?.takeUnless { inlineOrderControls }?.let { controls ->
                                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                                    controls()
                                }
                            }
                        }
                    },
                    bottomContent =
                        if (addSongAction != null || editAction != null) {
                            {
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                            .padding(horizontal = 16.dp, vertical = 2.dp)
                                            .padding(top = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (addSongAction != null) {
                                        MetrofyHeaderShortcutPill(
                                            icon = MetrofyIcons.CreatePlus,
                                            label = addLabel,
                                            onClick = addSongAction,
                                        )
                                    }
                                    if (editAction != null) {
                                        MetrofyHeaderShortcutPill(
                                            icon = MetrofyIcons.EditPencil,
                                            label = editLabel,
                                            onClick = editAction,
                                        )
                                    }
                                }
                            }
                        } else {
                            null
                        },
                )
            }
            if (playlistQuery.isNotEmpty() && displayedSongs.isEmpty()) {
                item(key = "spotify_playlist_search_empty") {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(Res.string.search_no_results),
                            color = MetrofyColors.TextSecondary,
                            fontSize = 14.sp,
                        )
                    }
                }
            } else if (displayedSongs.isEmpty() && emptyContent != null) {
                item(key = "spotify_playlist_empty") { emptyContent() }
            }
            itemsIndexed(
                displayedSongs,
                key = { index, _ -> songKeys[index] },
            ) { index, song ->
                val sourceIndex = displayedIndices?.getOrNull(index) ?: index
                val itemKey = songKeys[index]
                val playback by rememberItemPlayback(
                    itemId = song.id,
                    currentSongId = currentSongIdState,
                    isPlaying = isPlayingState,
                    currentQueueItemId = currentQueueItemIdState,
                    preferQueueItemId = preferQueueItemId,
                    occurrenceKey = song.playlistOccurrenceIdentity(),
                    currentOccurrenceKey = currentSongOccurrenceKeyState,
                )
                val rowContent: @Composable (Modifier) -> Unit = { dragModifier ->
                    MetrofySongSwipeRow(
                        song = song,
                        feedbackState = swipeFeedback,
                        onChangeClick = { savedInSheetSong = it },
                        enabled = !selectionActive,
                    ) {
                        MetrofyTrackRow(
                            index = index,
                            song = song,
                            isCurrent = playback.isCurrent,
                            isPlaying = playback.isPlaying,
                            onClick = { onTrackClick(song, sourceIndex) },
                            onMenuClick = if (trackTrailingContent == null) ({ onTrackMenuClick(song, sourceIndex) }) else null,
                            onLongClick = onTrackLongClick?.let { callback -> { callback(song) } },
                            onSaveClick = if (selectionActive) null else ({ savedInSheetSong = song }),
                            showArtwork = true,
                            showIndex = false,
                            dragHandleModifier = dragModifier.takeIf { reorderMode },
                            isSelected = selectionActive && isTrackSelected(song),
                            trailingContent = trackTrailingContent?.let { trailing -> { trailing(song, sourceIndex) } },
                        )
                    }
                }
                if (reorderMode && reorderableState != null) {
                    ReorderableItem(state = reorderableState, key = itemKey) {
                        val dragModifier =
                            Modifier.draggableHandle(
                                onDragStarted = { onReorderDragStarted() },
                            )
                        rowContent(dragModifier)
                    }
                } else {
                    rowContent(Modifier)
                }
            }
            if (suggestions.isNotEmpty() && playlistQuery.isEmpty() && !selectionActive && !reorderMode) {
                item(key = "spotify_playlist_suggestions_title") {
                    Text(
                        text = text.suggestions,
                        color = MetrofyColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
                itemsIndexed(suggestions, key = { index, song -> "suggestion:${song.id}:$index" }) { index, song ->
                    val actualIndex = songs.size + index
                    val suggestionTrailing: (@Composable () -> Unit)? =
                        onAddSuggestion?.let { add ->
                            {
                                IconButton(
                                    onClick = { add(song) },
                                    enabled = !isAddingSuggestion && !song.isUnavailable,
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        imageVector = MetrolistIcons.AutoMirrored.Outlined.PlaylistAdd,
                                        contentDescription = stringResource(Res.string.add_to_playlist),
                                        tint = MetrofyColors.TextSecondary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    MetrofySongSwipeRow(
                        song = song,
                        feedbackState = swipeFeedback,
                        onChangeClick = { savedInSheetSong = it },
                    ) {
                        MetrofyTrackRow(
                            index = actualIndex,
                            song = song,
                            isCurrent = song.id == currentSongId,
                            isPlaying = isPlaying,
                            onClick = { onTrackClick(song, actualIndex) },
                            onMenuClick = { onTrackMenuClick(song, actualIndex) },
                            onSaveClick = { savedInSheetSong = song },
                            trailingContent = suggestionTrailing,
                        )
                    }
                }
                if (suggestionFooter != null) {
                    item(key = "spotify_playlist_suggestions_footer") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { suggestionFooter() }
                    }
                }
            }
            if (paginationContent != null) {
                item(key = "spotify_playlist_pagination") { paginationContent() }
            }
        }
        if (selectionActive && selectionControls != null) {
            Box(modifier = Modifier.align(Alignment.TopCenter)) { selectionControls() }
        }
        MetrofySwipeFeedbackBanner(
            state = swipeFeedback,
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = contentPadding.calculateBottomPadding() + 12.dp),
        )
        savedInSheetSong?.let { sheetSong ->
            MetrofySavedInSheet(
                song = sheetSong,
                onDismiss = { savedInSheetSong = null },
                onSaved = { swipeFeedback.show(changesSavedLabel) },
            )
        }
        val peopleName = authorName
        if (showPeopleSheet && peopleName != null) {
            val authorId = playlist?.authorId?.takeIf { it.isNotBlank() }
            MetrofyPeopleSheet(
                authorName = peopleName,
                authorThumbnail = authorThumbnail,
                songCount = songs.size,
                onDismiss = { showPeopleSheet = false },
                onOpenAuthor =
                    authorId?.let { id ->
                        onArtistClick?.let { openArtist ->
                            {
                                showPeopleSheet = false
                                openArtist(id)
                            }
                        }
                    },
            )
        }
    }
}

@Composable
private fun MetrofyArtistSectionHeader(
    title: String,
    onSeeAllClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 20.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            color = MetrofyColors.TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.5).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (onSeeAllClick != null) {
            Box(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onSeeAllClick)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = stringResource(Res.string.see_all),
                    color = MetrofyColors.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun MetrofyArtistScreen(
    artist: ArtistItem,
    isPlaceholder: Boolean,
    initialArtistName: String?,
    currentSongId: String?,
    isPlaying: Boolean,
    sections: Map<String, List<YTItem>>,
    sectionBrowseIds: Map<String, Pair<String?, String?>>,
    loadableSections: Set<String>,
    sectionContinuation: (@Composable (String) -> Unit)?,
    isLoading: Boolean,
    errorMessage: String?,
    onRefresh: () -> Unit,
    onItemClick: (String, YTItem) -> Unit,
    onItemLongClick: (YTItem) -> Unit,
    onBackClick: (() -> Unit)?,
    onMenuClick: (() -> Unit)?,
    onPlayAllClick: () -> Unit,
    onShuffleClick: () -> Unit,
    description: String?,
    aboutImageUrl: String?,
    isSubscribed: Boolean,
    showSubscribe: Boolean,
    onSubscribeClick: () -> Unit,
    modifier: Modifier,
    listState: LazyListState,
    contentPadding: PaddingValues,
    initialArtistNameFallback: String?,
    onSectionClick: ((String, String?, String) -> Unit)? = null,
    onAboutClick: (() -> Unit)? = null,
) {
    val displayName = artist.displayTitle.ifBlank { initialArtistName.orEmpty().ifBlank { initialArtistNameFallback.orEmpty() } }
    val artworkUrl = artist.thumbnail ?: aboutImageUrl
    val topTracksSection =
        remember(sections, sectionBrowseIds) {
            ArtistPageResult(sections, sectionBrowseIds).topTracksSection
        }
    val organizedSections =
        remember(artist.id, sections, sectionBrowseIds) {
            organizeMetrofyArtistSections(artist.id, sections, sectionBrowseIds)
        }
    if (isLoading && isPlaceholder && sections.isEmpty()) {
        Box(modifier = modifier.fillMaxSize().background(MetrofyColors.Background), contentAlignment = Alignment.Center) {
            ContainedLoadingIndicator()
        }
        return
    }
    if (errorMessage != null && isPlaceholder && sections.isEmpty()) {
        Column(
            modifier = modifier.fillMaxSize().background(MetrofyColors.Background).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(text = errorMessage, color = MetrofyColors.TextSecondary, textAlign = TextAlign.Center)
            TextButton(onClick = onRefresh) {
                Text(stringResource(Res.string.retry), color = MetrofyColors.TextPrimary)
            }
        }
        return
    }
    val swipeFeedback = rememberMetrofySwipeFeedback()
    var savedInSheetSong by remember { mutableStateOf<SongItem?>(null) }
    var expandedSongSections by remember { mutableStateOf(setOf<String>()) }
    val changesSavedLabel = stringResource(Res.string.saved)
    val bio = description?.takeIf { it.isNotBlank() }
    val showAboutCard = bio != null || onAboutClick != null
    Box(modifier = modifier.fillMaxSize().background(MetrofyColors.Background)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(top = 0.dp, bottom = contentPadding.calculateBottomPadding()),
        ) {
            item(key = "spotify_artist_header") {
                val heroUrl = aboutImageUrl ?: artworkUrl
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(280.dp)
                                .background(MetrofyColors.Elevated),
                    ) {
                        if (!heroUrl.isNullOrBlank()) {
                            AsyncImage(
                                url = heroUrl,
                                contentDescription = displayName,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        } else {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = MetrofyIcons.ProfilePerson,
                                    contentDescription = null,
                                    tint = MetrofyColors.TextSecondary,
                                    modifier = Modifier.size(72.dp),
                                )
                            }
                        }
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                Color.Black.copy(alpha = 0.25f),
                                                Color.Transparent,
                                                MetrofyColors.Background.copy(alpha = 0.85f),
                                                MetrofyColors.Background,
                                            ),
                                        ),
                                    ),
                        )
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .windowInsetsPadding(WindowInsets.statusBars)
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (onBackClick != null) {
                                MetrofyScrimIconButton(
                                    icon = MetrofyIcons.BackArrow,
                                    contentDescription = stringResource(Res.string.back),
                                    onClick = onBackClick,
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            if (onMenuClick != null) {
                                MetrofyScrimIconButton(
                                    icon = MetrofyIcons.MoreVert,
                                    contentDescription = stringResource(Res.string.more_options),
                                    onClick = onMenuClick,
                                )
                            }
                        }
                        Text(
                            text = displayName,
                            color = MetrofyColors.TextPrimary,
                            fontSize = 36.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-1).sp,
                            lineHeight = 40.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier =
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }

                    val subscribersText = artist.subscribers?.takeIf { it.isNotBlank() }
                    if (subscribersText != null) {
                        Text(
                            text = subscribersText,
                            color = MetrofyColors.TextSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (showSubscribe) {
                            Surface(
                                onClick = onSubscribeClick,
                                shape = RoundedCornerShape(50),
                                color = Color.Transparent,
                                contentColor = if (isSubscribed) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                                border =
                                    BorderStroke(
                                        1.dp,
                                        if (isSubscribed) MetrofyColors.Accent else MetrofyColors.TextPrimary,
                                    ),
                            ) {
                                Text(
                                    text =
                                        stringResource(
                                            if (isSubscribed) Res.string.subscribed else Res.string.subscribe,
                                        ),
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 7.dp),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        MetrofyIconButton(
                            icon = MetrofyIcons.Shuffle,
                            contentDescription = stringResource(Res.string.shuffle),
                            onClick = onShuffleClick,
                            tint = MetrofyColors.TextSecondary,
                            modifier = Modifier.size(44.dp),
                            iconSize = 24.dp,
                        )
                        MetrofyCircleButton(
                            icon = if (isPlaying) MetrofyIcons.Pause else MetrofyIcons.Play,
                            contentDescription = stringResource(if (isPlaying) Res.string.pause else Res.string.play),
                            onClick = onPlayAllClick,
                            size = 56.dp,
                            iconSize = 30.dp,
                        )
                    }
                }
            }
            organizedSections.forEach { (sectionTitle, sectionItems) ->
                if (sectionItems.isNotEmpty() && sectionTitle != "header") {
                    val browseInfo = sectionBrowseIds[sectionTitle]
                    val browseId = browseInfo?.first?.takeIf { it.isNotBlank() }
                    val seeAllAction: (() -> Unit)? =
                        if (onSectionClick != null && browseId != null) {
                            { onSectionClick(browseId, browseInfo?.second, sectionTitle) }
                        } else {
                            null
                        }
                    item(key = "spotify_artist_section_$sectionTitle") {
                        val displayTitle =
                            when (sectionTitle) {
                                "latest_release" -> stringResource(Res.string.artist_latest_release)
                                topTracksSection -> stringResource(Res.string.top_tracks)
                                else -> sectionTitle
                            }
                        MetrofyArtistSectionHeader(
                            title = displayTitle,
                            onSeeAllClick = seeAllAction,
                        )
                    }
                    val allSongs = sectionItems.all { it is SongItem }
                    val allArtists = sectionItems.all { it is ArtistItem }
                    val allCards = sectionItems.all { it is AlbumItem || it is PlaylistItem }
                    if (allSongs) {
                        val allSectionSongs = sectionItems.filterIsInstance<SongItem>()
                        val sectionExpanded = sectionTitle in expandedSongSections
                        val songs = if (sectionExpanded) allSectionSongs else allSectionSongs.take(5)
                        itemsIndexed(songs, key = { idx, item -> "$sectionTitle:${item.id}:$idx" }) { index, song ->
                            MetrofySongSwipeRow(
                                song = song,
                                feedbackState = swipeFeedback,
                                onChangeClick = { savedInSheetSong = it },
                            ) {
                                MetrofyTrackRow(
                                    index = index,
                                    song = song,
                                    isCurrent = song.id == currentSongId,
                                    isPlaying = isPlaying,
                                    onClick = { onItemClick(sectionTitle, song) },
                                    onMenuClick = { onItemLongClick(song) },
                                    onLongClick = { onItemLongClick(song) },
                                    onSaveClick = { savedInSheetSong = song },
                                    showArtwork = true,
                                    showIndex = true,
                                )
                            }
                        }
                        if (allSectionSongs.size > 5) {
                            item(key = "spotify_artist_section_toggle_$sectionTitle") {
                                Text(
                                    text = stringResource(if (sectionExpanded) Res.string.show_less else Res.string.show_more),
                                    color = MetrofyColors.TextSecondary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                expandedSongSections =
                                                    if (sectionExpanded) {
                                                        expandedSongSections - sectionTitle
                                                    } else {
                                                        expandedSongSections + sectionTitle
                                                    }
                                            }.padding(horizontal = 16.dp, vertical = 12.dp),
                                )
                            }
                        }
                    } else if (allArtists) {
                        item(key = "spotify_artist_related_$sectionTitle") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                items(sectionItems.filterIsInstance<ArtistItem>(), key = { "$sectionTitle:${it.id}" }) { related ->
                                    Column(
                                        modifier =
                                            Modifier
                                                .width(120.dp)
                                                .combinedClickable(
                                                    onClick = { onItemClick(sectionTitle, related) },
                                                    onLongClick = { onItemLongClick(related) },
                                                ),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        MetrofyArtwork(
                                            url = related.displayThumbnailUrl,
                                            modifier = Modifier.size(120.dp),
                                            shape = CircleShape,
                                            contentDescription = related.displayTitle,
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            text = related.displayTitle,
                                            color = MetrofyColors.TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            lineHeight = 16.sp,
                                            textAlign = TextAlign.Center,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    } else if (allCards) {
                        item(key = "spotify_artist_releases_$sectionTitle") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                items(sectionItems, key = { "$sectionTitle:${it.id}" }) { item ->
                                    Column(
                                        modifier =
                                            Modifier
                                                .width(144.dp)
                                                .combinedClickable(
                                                    onClick = { onItemClick(sectionTitle, item) },
                                                    onLongClick = { onItemLongClick(item) },
                                                ),
                                    ) {
                                        MetrofyArtwork(
                                            url = item.displayThumbnailUrl,
                                            modifier = Modifier.size(144.dp),
                                            shape = RoundedCornerShape(6.dp),
                                            contentDescription = item.displayTitle,
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            text = item.displayTitle,
                                            color = MetrofyColors.TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val sub = item.metrofyArtistItemSubtitle()
                                        if (sub.isNotBlank()) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = sub,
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
                    } else {
                        items(sectionItems, key = { "$sectionTitle:${it.id}" }) { item ->
                            if (item is SongItem) {
                                MetrofySongSwipeRow(
                                    song = item,
                                    feedbackState = swipeFeedback,
                                    onChangeClick = { savedInSheetSong = it },
                                ) {
                                    MetrofyTrackRow(
                                        index = sectionItems.indexOf(item),
                                        song = item,
                                        isCurrent = item.id == currentSongId,
                                        isPlaying = isPlaying,
                                        onClick = { onItemClick(sectionTitle, item) },
                                        onMenuClick = { onItemLongClick(item) },
                                        onLongClick = { onItemLongClick(item) },
                                        onSaveClick = { savedInSheetSong = item },
                                        showArtwork = true,
                                        showIndex = true,
                                    )
                                }
                            } else {
                                MetrofyListItem(
                                    title = item.displayTitle,
                                    subtitle = item.metrofyArtistItemSubtitle(),
                                    artworkUrl = item.displayThumbnailUrl,
                                    onClick = { onItemClick(sectionTitle, item) },
                                    onLongClick = { onItemLongClick(item) },
                                    circular = item is ArtistItem,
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
                        }
                    }
                    if (sectionTitle in loadableSections && sectionContinuation != null) {
                        item(key = "spotify_artist_section_more_$sectionTitle") {
                            Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                                sectionContinuation(sectionTitle)
                            }
                        }
                    }
                }
            }
            if (showAboutCard) {
                item(key = "spotify_artist_about") {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF1E1E1E),
                    ) {
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .then(if (onAboutClick != null) Modifier.clickable(onClick = onAboutClick) else Modifier)
                                    .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(Res.string.about),
                                    color = MetrofyColors.TextPrimary,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                if (onAboutClick != null) {
                                    Text(
                                        text = stringResource(Res.string.see_all),
                                        color = MetrofyColors.TextSecondary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            if (bio != null) {
                                Text(
                                    text = bio,
                                    color = MetrofyColors.TextSecondary,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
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
        savedInSheetSong?.let { sheetSong ->
            MetrofySavedInSheet(
                song = sheetSong,
                onDismiss = { savedInSheetSong = null },
                onSaved = { swipeFeedback.show(changesSavedLabel) },
            )
        }
    }
}

private fun YTItem.metrofyArtistItemSubtitle(): String =
    when (this) {
        is AlbumItem -> artists.displayNames().ifBlank { year.orEmpty() }
        is PlaylistItem -> author.orEmpty()
        is ArtistItem -> ""
        else -> ""
    }
