/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.metrofy

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.add_to_library
import com.metrolist.shared.generated.resources.add_to_playlist
import com.metrolist.shared.generated.resources.explicit
import com.metrolist.shared.generated.resources.spotify_explicit_badge
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.displayThumbnailUrl
import com.metrolist.shared.settings.displayName
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.theme.rememberArtworkSeedColor
import org.jetbrains.compose.resources.stringResource

object MetrofyColors {
    val Background = Color(0xFF121212)
    val Surface = Color(0xFF1F1F1F)
    val SheetBackground = Color(0xFF1F1F1F)
    val SheetHandle = Color(0xFF535353)
    val Elevated = Color(0xFF2A2A2A)
    val Pressed = Color(0xFF191919)
    val TintedBase = Color(0x1AFFFFFF)
    val ChipUnselected = Color(0xFF2A2A2A)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFB3B3B3)
    val ExplicitBadge = Color(0xFFB3B3B3)
    val Accent = Color(0xFF1ED760)
    val OnAccent = Color(0xFF000000)
    val Divider = Color(0xFF292929)
    val IconSubdued = Color(0xFF7C7C7C)
    val Negative = Color(0xFFED2C3F)
    val BottomBarTop = Color(0xE6121212)
    val BottomBarBottom = Color(0xFF000000)
    val SearchField = Color(0xFFFFFFFF)
    val SearchFieldText = Color(0xFF121212)
    val SearchFieldHint = Color(0xFF5A5A5A)
}

val MetrofyDarkColorScheme =
    darkColorScheme(
        primary = MetrofyColors.Accent,
        onPrimary = MetrofyColors.OnAccent,
        primaryContainer = Color(0xFF193524),
        onPrimaryContainer = MetrofyColors.Accent,
        secondary = MetrofyColors.Accent,
        onSecondary = MetrofyColors.OnAccent,
        secondaryContainer = MetrofyColors.Elevated,
        onSecondaryContainer = MetrofyColors.TextPrimary,
        tertiary = MetrofyColors.TextSecondary,
        onTertiary = MetrofyColors.Background,
        background = MetrofyColors.Background,
        onBackground = MetrofyColors.TextPrimary,
        surface = MetrofyColors.Background,
        onSurface = MetrofyColors.TextPrimary,
        surfaceVariant = MetrofyColors.Surface,
        onSurfaceVariant = MetrofyColors.TextSecondary,
        surfaceDim = MetrofyColors.Background,
        surfaceBright = MetrofyColors.Elevated,
        surfaceContainerLowest = MetrofyColors.Background,
        surfaceContainerLow = MetrofyColors.SheetBackground,
        surfaceContainer = Color(0xFF181818),
        surfaceContainerHigh = MetrofyColors.Surface,
        surfaceContainerHighest = MetrofyColors.Elevated,
        outline = MetrofyColors.IconSubdued,
        outlineVariant = MetrofyColors.Divider,
        error = MetrofyColors.Negative,
        onError = Color.White,
    )

@Composable
fun rememberMetrofyHeaderColors(url: String?): List<Color> {
    val seed = rememberArtworkSeedColor(url) ?: MetrofyColors.Elevated
    return remember(seed) {
        listOf(
            lerp(seed, Color.Black, 0.25f),
            lerp(seed, MetrofyColors.Background, 0.72f),
            MetrofyColors.Background,
        )
    }
}

@Composable
fun rememberMetrofyHeaderBrush(url: String?): Brush = Brush.verticalGradient(rememberMetrofyHeaderColors(url))

@Composable
fun MetrofySheetDragHandle(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp),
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
fun MetrofyArtwork(
    url: String?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(6.dp),
    contentDescription: String? = null,
) {
    Box(
        modifier = modifier.clip(shape).background(MetrofyColors.Elevated),
    ) {
        if (!url.isNullOrBlank()) {
            AsyncImage(
                url = url,
                contentDescription = contentDescription,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
fun MetrofyIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MetrofyColors.TextPrimary,
    iconSize: Dp = 24.dp,
    enabled: Boolean = true,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(contentColor = tint, disabledContentColor = tint.copy(alpha = 0.38f)),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(iconSize),
            tint = tint,
        )
    }
}

@Composable
fun MetrofyCircleButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    background: Color = MetrofyColors.Accent,
    tint: Color = MetrofyColors.OnAccent,
    size: Dp = 56.dp,
    iconSize: Dp = 28.dp,
    enabled: Boolean = true,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(size),
        enabled = enabled,
        shape = CircleShape,
        color = background,
        contentColor = tint,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(iconSize),
                tint = tint,
            )
        }
    }
}

@Composable
fun MetrofySaveToggleButton(
    isSaved: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    circleSize: Dp = 24.dp,
    iconSize: Dp = 16.dp,
    touchTargetSize: Dp = 40.dp,
    enabled: Boolean = true,
) {
    val description =
        stringResource(
            if (isSaved) Res.string.add_to_playlist else Res.string.add_to_library,
        )
    Box(
        modifier =
            modifier
                .size(touchTargetSize)
                .clip(CircleShape)
                .clickable(enabled = enabled, onClick = onClick)
                .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.size(circleSize),
            shape = CircleShape,
            color = if (isSaved) MetrofyColors.Accent else Color.Transparent,
            contentColor = if (isSaved) MetrofyColors.OnAccent else MetrofyColors.TextSecondary,
            border = if (isSaved) null else BorderStroke(1.5.dp, MetrofyColors.TextSecondary),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isSaved) MetrofyIcons.CheckMark else MetrofyIcons.CreatePlus,
                    contentDescription = null,
                    modifier = Modifier.size(iconSize),
                )
            }
        }
    }
}

@Composable
fun MetrofyFilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val background = if (selected) MetrofyColors.Accent else MetrofyColors.ChipUnselected
    val content = if (selected) MetrofyColors.OnAccent else MetrofyColors.TextPrimary
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 32.dp),
        shape = RoundedCornerShape(50),
        color = background,
        contentColor = content,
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
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun MetrofyExplicitBadge(modifier: Modifier = Modifier) {
    val description = stringResource(Res.string.explicit)
    Box(
        modifier =
            modifier
                .size(14.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MetrofyColors.ExplicitBadge)
                .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(Res.string.spotify_explicit_badge),
            color = MetrofyColors.Background,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 9.sp,
            maxLines = 1,
        )
    }
}

@Composable
fun MetrofyActiveDot(
    visible: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(if (visible) MetrofyColors.Accent else Color.Transparent),
    )
}

@Composable
fun MetrofyNowPlayingBars(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    color: Color = MetrofyColors.Accent,
) {
    val barHeights =
        if (isPlaying) {
            val transition = rememberInfiniteTransition(label = "spotifyNowPlayingBars")
            val bar1 by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec =
                    infiniteRepeatable(
                        animation = tween(durationMillis = 420, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                label = "bar1",
            )
            val bar2 by transition.animateFloat(
                initialValue = 0.9f,
                targetValue = 0.3f,
                animationSpec =
                    infiniteRepeatable(
                        animation = tween(durationMillis = 520, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                label = "bar2",
            )
            val bar3 by transition.animateFloat(
                initialValue = 0.4f,
                targetValue = 0.95f,
                animationSpec =
                    infiniteRepeatable(
                        animation = tween(durationMillis = 360, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                label = "bar3",
            )
            listOf(bar1, bar2, bar3)
        } else {
            listOf(0.42f, 0.72f, 0.34f)
        }
    Row(
        modifier = modifier.height(14.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        barHeights.forEach { fraction ->
            Box(
                modifier =
                    Modifier
                        .width(2.5.dp)
                        .height((14f * fraction).dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(color),
            )
        }
    }
}

@Composable
fun MetrofyLikedSongsCover(
    size: Dp,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 4.dp,
) {
    Box(
        modifier =
            modifier
                .size(size)
                .clip(RoundedCornerShape(cornerRadius))
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(0xFF450AF5),
                            Color(0xFF8E8EE5),
                            Color(0xFFC4EFD9),
                        ),
                    ),
                ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = MetrofyIcons.HeartFilled,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(size * 0.44f),
        )
    }
}

@Composable
fun MetrofySearchFieldContainer(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = MetrofyColors.SearchField,
        contentColor = MetrofyColors.SearchFieldText,
    ) {
        Box(contentAlignment = Alignment.CenterStart) { content() }
    }
}

fun YTItem.metrofySubtitle(): String =
    when (this) {
        is SongItem -> artists.joinToString(", ") { it.displayName }
        is AlbumItem -> artists.joinToString(", ") { it.displayName }
        is PlaylistItem -> author.orEmpty()
        is ArtistItem -> ""
        else -> ""
    }

fun YTItem.metrofyArtworkShape(): Shape = if (this is ArtistItem) CircleShape else RoundedCornerShape(6.dp)

fun YTItem.metrofyArtworkUrl(): String? = displayThumbnailUrl

@Composable
fun MetrofySectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        modifier = modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 10.dp),
        color = MetrofyColors.TextPrimary,
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MetrofyListItem(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    circular: Boolean = false,
    isExplicit: Boolean = false,
    titleColor: Color = MetrofyColors.TextPrimary,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MetrofyArtwork(
            url = artworkUrl,
            modifier = Modifier.size(48.dp),
            shape = if (circular) CircleShape else RoundedCornerShape(4.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = titleColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isExplicit || subtitle.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (isExplicit) {
                        MetrofyExplicitBadge()
                    }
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
        trailing?.invoke()
    }
}

@Composable
fun MetrofyHorizontalSectionTitle(title: String) {
    MetrofySectionHeader(title = title)
}
