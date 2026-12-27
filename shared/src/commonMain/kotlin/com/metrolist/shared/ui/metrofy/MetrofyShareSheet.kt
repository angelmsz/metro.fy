/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package com.metrolist.shared.ui.metrofy

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.app_name
import com.metrolist.shared.generated.resources.background_color
import com.metrolist.shared.generated.resources.clipboard_copy_failed
import com.metrolist.shared.generated.resources.close
import com.metrolist.shared.generated.resources.copied
import com.metrolist.shared.generated.resources.lyrics
import com.metrolist.shared.generated.resources.lyrics_share_color
import com.metrolist.shared.generated.resources.lyrics_share_text
import com.metrolist.shared.generated.resources.menu_copy_link
import com.metrolist.shared.generated.resources.metrofy_icon
import com.metrolist.shared.generated.resources.share
import com.metrolist.shared.generated.resources.share_lyrics
import com.metrolist.shared.generated.resources.song
import com.metrolist.shared.generated.resources.spotify_share_song_text
import com.metrolist.shared.generated.resources.unknown_artist
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.previewThumbnailUrl
import com.metrolist.shared.settings.displayNames
import com.metrolist.shared.ui.components.ModalBottomSheet
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.theme.rememberArtworkSeedColor
import com.metrolist.shared.utils.ShareUrls
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private enum class MetrofyShareTab {
    Song,
    Lyrics,
}

private data class CopyNotice(
    val success: Boolean,
    val token: Int,
)

private const val MAX_SHARE_LYRIC_LINES = 5
private const val DEFAULT_SHARE_LYRIC_LINES = 4
private const val SHARE_LYRIC_WINDOW_LINES = 7

@Composable
fun MetrofyShareSheet(
    song: SongItem,
    onDismiss: () -> Unit,
    onCopyLink: () -> Boolean,
    onShareText: (String) -> Unit,
    modifier: Modifier = Modifier,
    lyrics: List<LyricsEntry> = emptyList(),
) {
    val lyricLines = remember(lyrics) { lyrics.map { it.text.trim() }.filter { it.isNotEmpty() } }
    val hasLyrics = lyricLines.isNotEmpty()
    var lyricSelection by remember(song.id, lyricLines.size) {
        mutableStateOf<IntRange?>(
            if (lyricLines.isEmpty()) {
                null
            } else {
                0 until minOf(DEFAULT_SHARE_LYRIC_LINES, lyricLines.size)
            },
        )
    }
    val selectedLyricRange =
        remember(lyricLines.size, lyricSelection) {
            lyricSelection?.let { normalizeLyricRange(it, lyricLines.size) }
        }
    val selectedLyricBody =
        remember(lyricLines, selectedLyricRange) {
            selectedLyricRange
                ?.let { range -> lyricLines.subList(range.first, range.last + 1).joinToString("\n") }
                ?: lyricLines.joinToString("\n")
        }
    val title = song.title
    val artist = song.artists.displayNames().ifBlank { stringResource(Res.string.unknown_artist) }
    val link = remember(song.id) { ShareUrls.song(song.id) }
    val songShareText = stringResource(Res.string.spotify_share_song_text, title, artist, link)
    val lyricsShareText =
        if (hasLyrics) {
            stringResource(Res.string.lyrics_share_text, selectedLyricBody, title, artist, link)
        } else {
            songShareText
        }

    var selectedTab by remember(song.id) { mutableStateOf(MetrofyShareTab.Song) }
    val activeTab = if (hasLyrics) selectedTab else MetrofyShareTab.Song

    val seedColor = rememberArtworkSeedColor(song.previewThumbnailUrl)
    val baseColor = seedColor ?: MetrofyColors.Elevated
    val palette =
        remember(baseColor) {
            listOf(
                baseColor,
                lerp(baseColor, Color.Black, 0.35f),
                lerp(baseColor, Color.White, 0.22f),
                MetrofyColors.Background,
            )
        }
    var selectedColorIndex by remember(song.id) { mutableIntStateOf(0) }
    val selectedColor = palette[selectedColorIndex.coerceIn(palette.indices)]

    var copyNotice by remember { mutableStateOf<CopyNotice?>(null) }
    var noticeToken by remember { mutableIntStateOf(0) }
    LaunchedEffect(copyNotice) {
        if (copyNotice != null) {
            delay(2_000)
            copyNotice = null
        }
    }

    val copyLabel = stringResource(Res.string.menu_copy_link)
    val shareLabel =
        stringResource(
            if (activeTab == MetrofyShareTab.Lyrics) Res.string.share_lyrics else Res.string.share,
        )
    val songTabLabel = stringResource(Res.string.song)
    val lyricsTabLabel = stringResource(Res.string.lyrics)
    val copiedLabel = stringResource(Res.string.copied)
    val copyFailedLabel = stringResource(Res.string.clipboard_copy_failed)
    val colorLabel = stringResource(Res.string.background_color)
    val closeLabel = stringResource(Res.string.close)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        containerColor = MetrofyColors.SheetBackground,
        contentColor = MetrofyColors.TextPrimary,
        dragHandle = {
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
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
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier.fillMaxWidth(0.66f).widthIn(max = 264.dp).aspectRatio(0.66f),
                ) {
                    MetrofyShareCard(
                        song = song,
                        title = title,
                        artist = artist,
                        selectedColor = selectedColor,
                        lyricLines = lyricLines,
                        selectedLyricRange = selectedLyricRange,
                        onLyricLineClick = { index ->
                            lyricSelection = toggleLyricSelection(index, selectedLyricRange, lyricLines.size)
                        },
                        showLyrics = activeTab == MetrofyShareTab.Lyrics,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.height(18.dp))
                if (hasLyrics) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth(0.72f)
                                .widthIn(max = 280.dp)
                                .clip(RoundedCornerShape(50))
                                .background(MetrofyColors.Elevated)
                                .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        MetrofyShareTabButton(
                            label = songTabLabel,
                            selected = activeTab == MetrofyShareTab.Song,
                            onClick = { selectedTab = MetrofyShareTab.Song },
                            modifier = Modifier.weight(1f),
                        )
                        MetrofyShareTabButton(
                            label = lyricsTabLabel,
                            selected = activeTab == MetrofyShareTab.Lyrics,
                            onClick = { selectedTab = MetrofyShareTab.Lyrics },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    palette.forEachIndexed { index, color ->
                        val hex = color.toHexRgb()
                        val description = stringResource(Res.string.lyrics_share_color, colorLabel, hex)
                        MetrofyShareColorSwatch(
                            color = color,
                            selected = index == selectedColorIndex.coerceIn(palette.indices),
                            contentDescription = description,
                            onClick = { selectedColorIndex = index },
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                HorizontalDivider(
                    modifier = Modifier.fillMaxWidth(),
                    thickness = 1.dp,
                    color = MetrofyColors.Elevated,
                )
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.Top,
                ) {
                    MetrofyShareActionButton(
                        icon = if (copyNotice?.success == true) MetrofyIcons.CheckMark else MetrolistIcons.Outlined.Link,
                        label = copyLabel,
                        onClick = {
                            val success = onCopyLink()
                            noticeToken += 1
                            copyNotice = CopyNotice(success = success, token = noticeToken)
                        },
                    )
                    MetrofyShareActionButton(
                        icon = MetrofyIcons.Share,
                        label = shareLabel,
                        onClick = {
                            onShareText(if (activeTab == MetrofyShareTab.Lyrics) lyricsShareText else songShareText)
                            onDismiss()
                        },
                    )
                }
                copyNotice?.let { notice ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (notice.success) copiedLabel else copyFailedLabel,
                        color = if (notice.success) MetrofyColors.Accent else MetrofyColors.Negative,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
                Spacer(Modifier.height(20.dp))
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 8.dp),
            ) {
                Icon(
                    imageVector = MetrofyIcons.Close,
                    contentDescription = closeLabel,
                    tint = MetrofyColors.TextSecondary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun MetrofyShareCard(
    song: SongItem,
    title: String,
    artist: String,
    selectedColor: Color,
    lyricLines: List<String>,
    selectedLyricRange: IntRange?,
    onLyricLineClick: (Int) -> Unit,
    showLyrics: Boolean,
    modifier: Modifier = Modifier,
) {
    val panelColor = remember(selectedColor) { lerp(selectedColor, Color.Black, 0.72f) }
    val cardBrush =
        remember(selectedColor) {
            Brush.verticalGradient(
                listOf(selectedColor, lerp(selectedColor, Color.Black, 0.18f)),
            )
        }
    Box(
        modifier =
            modifier
                .shadow(elevation = 14.dp, shape = RoundedCornerShape(16.dp), clip = false)
                .clip(RoundedCornerShape(16.dp))
                .background(cardBrush)
                .padding(12.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = RoundedCornerShape(12.dp),
            color = panelColor,
            contentColor = Color.White,
        ) {
            if (showLyrics) {
                Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MetrofyArtwork(
                            url = song.previewThumbnailUrl,
                            modifier = Modifier.size(44.dp),
                            shape = RoundedCornerShape(6.dp),
                            contentDescription = song.title,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = artist,
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    val lyricWindow =
                        remember(lyricLines, selectedLyricRange) {
                            lyricWindowRange(selectedLyricRange, lyricLines.size)
                        }
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        lyricWindow.forEach { index ->
                            MetrofyShareLyricLine(
                                text = lyricLines[index],
                                selected = selectedLyricRange?.contains(index) == true,
                                onClick = { onLyricLineClick(index) },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    MetrofyShareBrand()
                }
            } else {
                Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                    MetrofyArtwork(
                        url = song.previewThumbnailUrl,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                        shape = RoundedCornerShape(6.dp),
                        contentDescription = song.title,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 22.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (song.isExplicit) {
                            MetrofyExplicitBadge()
                        }
                        Text(
                            text = artist,
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    MetrofyShareBrand()
                }
            }
        }
    }
}

@Composable
private fun MetrofyShareBrand() {
    val brand = stringResource(Res.string.app_name)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Image(
            painter = painterResource(Res.drawable.metrofy_icon),
            contentDescription = null,
            modifier = Modifier.size(18.dp).clip(RoundedCornerShape(4.dp)),
        )
        Text(
            text = brand,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun MetrofyShareTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(38.dp),
        shape = RoundedCornerShape(50),
        color = if (selected) Color.White else Color.Transparent,
        contentColor = if (selected) Color.Black else MetrofyColors.TextPrimary,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MetrofyShareColorSwatch(
    color: Color,
    selected: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(36.dp)
                    .then(
                        if (selected) {
                            Modifier.border(BorderStroke(2.dp, Color.White), CircleShape)
                        } else {
                            Modifier
                        },
                    ).padding(4.dp)
                    .clip(CircleShape)
                    .background(color)
                    .then(
                        if (selected) {
                            Modifier
                        } else {
                            Modifier.border(BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)), CircleShape)
                        },
                    ),
        )
    }
}

@Composable
private fun MetrofyShareActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .widthIn(min = 84.dp, max = 112.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable(role = Role.Button, onClick = onClick)
                .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MetrofyColors.Elevated),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MetrofyColors.TextPrimary,
                modifier = Modifier.size(24.dp),
            )
        }
        Text(
            text = label,
            color = MetrofyColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 15.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MetrofyShareLyricLine(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val alpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0.42f,
        animationSpec = tween(durationMillis = 180),
        label = "shareLyricAlpha",
    )
    Text(
        text = text,
        color = Color.White.copy(alpha = alpha),
        fontSize = 16.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 21.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable(role = Role.Button, onClick = onClick)
                .padding(vertical = 1.dp),
    )
}

private fun normalizeLyricRange(
    range: IntRange,
    lineCount: Int,
): IntRange? {
    if (lineCount <= 0 || range.isEmpty()) return null
    val start = range.first.coerceIn(0, lineCount - 1)
    val end = range.last.coerceIn(start, lineCount - 1)
    return start..minOf(end, start + MAX_SHARE_LYRIC_LINES - 1)
}

private fun lyricWindowRange(
    selected: IntRange?,
    lineCount: Int,
): IntRange {
    if (lineCount <= 0) return IntRange.EMPTY
    val visibleCount = minOf(SHARE_LYRIC_WINDOW_LINES, lineCount)
    val selectedStart = selected?.first ?: 0
    val selectedEnd = selected?.last ?: (visibleCount - 1)
    val selectedLength = (selectedEnd - selectedStart + 1).coerceIn(1, visibleCount)
    val extra = visibleCount - selectedLength
    var start = (selectedStart - extra / 2).coerceAtLeast(0)
    if (start + visibleCount > lineCount) {
        start = (lineCount - visibleCount).coerceAtLeast(0)
    }
    return start until (start + visibleCount)
}

private fun toggleLyricSelection(
    index: Int,
    current: IntRange?,
    lineCount: Int,
): IntRange? {
    if (lineCount <= 0) return null
    val tapped = index.coerceIn(0, lineCount - 1)
    if (current == null || current.isEmpty()) return tapped..tapped
    val normalized = normalizeLyricRange(current, lineCount) ?: return tapped..tapped
    val start = normalized.first
    val end = normalized.last
    return when {
        tapped in normalized -> {
            when {
                start == end -> start..end
                tapped == start -> (start + 1)..end
                tapped == end -> start..(end - 1)
                tapped - start <= end - tapped -> (tapped + 1)..end
                else -> start..(tapped - 1)
            }
        }

        tapped < start -> {
            if (end - tapped + 1 <= MAX_SHARE_LYRIC_LINES) {
                tapped..end
            } else {
                tapped..(tapped + MAX_SHARE_LYRIC_LINES - 1)
            }
        }

        else -> {
            if (tapped - start + 1 <= MAX_SHARE_LYRIC_LINES) {
                start..tapped
            } else {
                (tapped - MAX_SHARE_LYRIC_LINES + 1)..tapped
            }
        }
    }
}

val LocalMetrofyShareSong = staticCompositionLocalOf<(() -> Unit)?> { null }

private fun Color.toHexRgb(): String = (toArgb() and 0xFFFFFF).toString(16).uppercase().padStart(6, '0')
