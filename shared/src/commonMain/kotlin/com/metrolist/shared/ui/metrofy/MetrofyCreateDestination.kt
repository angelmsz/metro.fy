/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package com.metrolist.shared.ui.metrofy

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.android_auto_youtube_playlist
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.close
import com.metrolist.shared.generated.resources.create_playlist
import com.metrolist.shared.generated.resources.dismiss
import com.metrolist.shared.generated.resources.error_occurred
import com.metrolist.shared.generated.resources.loading
import com.metrolist.shared.generated.resources.local_playlist
import com.metrolist.shared.generated.resources.playlist
import com.metrolist.shared.generated.resources.playlist_create_action
import com.metrolist.shared.generated.resources.playlist_name
import com.metrolist.shared.playlist.PlaylistChanges
import com.metrolist.shared.playlist.createStoredLocalPlaylist
import com.metrolist.shared.playlist.createStoredPlaylist
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.navigation.NavigationBackHandler
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Opens a created playlist from the global Metrofy create destination.
 * Null when the host does not provide global navigation, such as previews or iOS.
 */
val LocalMetrofyOpenPlaylist = staticCompositionLocalOf<((String) -> Unit)?> { null }

/** Opens the real device and integrations sheet from the Metrofy mini player. */
val LocalMetrofyOpenIntegrations = staticCompositionLocalOf<(() -> Unit)?> { null }

/** Whether a Metrofy create panel is open, so the host lets the panel consume Back. */
val LocalMetrofyCreateVisible = compositionLocalOf { mutableStateOf(false) }

@Composable
fun MetrofyCreateDestinationOverlay(
    navItemCount: Int,
    onDismiss: () -> Unit,
    onPlaylistCreated: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dismissLabel = stringResource(Res.string.dismiss)
    val closeLabel = stringResource(Res.string.close)
    var showPlaylistDialog by remember { mutableStateOf(false) }
    var entered by remember { mutableStateOf(false) }
    val slideOffsetPx = with(LocalDensity.current) { 16.dp.roundToPx() }

    LaunchedEffect(Unit) {
        entered = true
    }

    NavigationBackHandler(enabled = !showPlaylistDialog) {
        onDismiss()
    }

    Box(modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = entered,
            enter = fadeIn(animationSpec = tween(durationMillis = 180)),
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.58f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClickLabel = dismissLabel,
                            onClick = onDismiss,
                        ),
            )
        }
        AnimatedVisibility(
            visible = entered,
            modifier = Modifier.fillMaxSize(),
            enter =
                fadeIn(animationSpec = tween(durationMillis = 200)) +
                    slideInVertically(
                        animationSpec = tween(durationMillis = 240),
                        initialOffsetY = { slideOffsetPx },
                    ),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                MetrofyCreateDestinationPanel(
                    onSelectPlaylist = { showPlaylistDialog = true },
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(start = 10.dp, end = 10.dp, bottom = 64.dp),
                )
                Row(
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .height(56.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(navItemCount) {
                        Spacer(Modifier.weight(1f))
                    }
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            onClick = onDismiss,
                            modifier = Modifier.size(48.dp),
                            shape = CircleShape,
                            color = Color.White,
                            contentColor = Color.Black,
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = MetrofyIcons.Close,
                                    contentDescription = closeLabel,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPlaylistDialog) {
        MetrofyCreatePlaylistDialog(
            onDismiss = { showPlaylistDialog = false },
            onCreated = { playlistId ->
                showPlaylistDialog = false
                onPlaylistCreated(playlistId)
            },
        )
    }
}

@Composable
private fun MetrofyCreateDestinationPanel(
    onSelectPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MetrofyColors.SheetBackground,
        contentColor = MetrofyColors.TextPrimary,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        ) {
            MetrofyCreateDestinationRow(
                icon = MetrofyIcons.PlaylistNote,
                title = stringResource(Res.string.playlist),
                subtitle = stringResource(Res.string.create_playlist),
                onClick = onSelectPlaylist,
            )
        }
    }
}

@Composable
private fun MetrofyCreateDestinationRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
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
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                color = MetrofyColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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

@Composable
private fun MetrofyCreatePlaylistDialog(
    onDismiss: () -> Unit,
    onCreated: (String) -> Unit,
) {
    val database = remember { KoinPlatform.getKoinOrNull()?.getOrNull<MusicDatabase>() }
    val scope = rememberCoroutineScope()
    val canCreateRemote =
        remember {
            runCatching { GlobalYouTubeRepository.instance.canManagePlaylists() }.getOrDefault(false)
        }
    var playlistName by remember { mutableStateOf("") }
    var createLocally by remember { mutableStateOf(!canCreateRemote) }
    var isCreating by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val errorText = stringResource(Res.string.error_occurred)
    val focusRequester = remember { FocusRequester() }
    val fieldInteractionSource = remember { MutableInteractionSource() }
    val fieldFocused by fieldInteractionSource.collectIsFocusedAsState()
    val fieldBorderColor by animateColorAsState(
        targetValue = if (fieldFocused) MetrofyColors.Accent else MetrofyColors.Divider,
        animationSpec = tween(durationMillis = 140),
        label = "playlistNameBorder",
    )
    val keyboardController = LocalSoftwareKeyboardController.current
    val hasValidName = playlistName.trim().isNotEmpty() && database != null
    val canSubmit = hasValidName && !isCreating

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { focusRequester.requestFocus() }
        keyboardController?.show()
    }

    fun submit() {
        val trimmed = playlistName.trim()
        val currentDatabase = database
        if (trimmed.isEmpty() || currentDatabase == null || isCreating) return
        val local = createLocally
        isCreating = true
        errorMessage = null
        scope.launch {
            val result =
                if (local) {
                    createStoredLocalPlaylist(currentDatabase, trimmed).map { it.id }
                } else {
                    createStoredPlaylist(currentDatabase, GlobalYouTubeRepository.instance, trimmed)
                }
            result
                .onSuccess { playlistId ->
                    PlaylistChanges.notifyChanged(playlistId)
                    isCreating = false
                    onCreated(playlistId)
                }.onFailure {
                    isCreating = false
                    errorMessage = errorText
                }
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (!isCreating) onDismiss()
        },
        shape = RoundedCornerShape(16.dp),
        containerColor = MetrofyColors.SheetBackground,
        titleContentColor = MetrofyColors.TextPrimary,
        textContentColor = MetrofyColors.TextSecondary,
        title = {
            Text(
                text = stringResource(Res.string.create_playlist),
                color = MetrofyColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MetrofyColors.Elevated)
                            .border(1.dp, fieldBorderColor, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 13.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (playlistName.isEmpty()) {
                        Text(
                            text = stringResource(Res.string.playlist_name),
                            color = MetrofyColors.TextSecondary,
                            fontSize = 15.sp,
                        )
                    }
                    BasicTextField(
                        value = playlistName,
                        onValueChange = {
                            playlistName = it
                            errorMessage = null
                        },
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                        enabled = !isCreating,
                        singleLine = true,
                        interactionSource = fieldInteractionSource,
                        textStyle =
                            TextStyle(
                                color = MetrofyColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                        cursorBrush = SolidColor(MetrofyColors.Accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions =
                            KeyboardActions(
                                onDone = {
                                    if (canSubmit) submit()
                                },
                            ),
                    )
                }
                if (canCreateRemote) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .toggleable(
                                    value = createLocally,
                                    enabled = !isCreating,
                                    role = Role.Checkbox,
                                    onValueChange = { createLocally = it },
                                ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Checkbox(
                            checked = createLocally,
                            onCheckedChange = null,
                            enabled = !isCreating,
                        )
                        Text(
                            text = stringResource(Res.string.local_playlist),
                            color = MetrofyColors.TextPrimary,
                            fontSize = 14.sp,
                        )
                    }
                }
                if (!canCreateRemote || !createLocally) {
                    val destinationLabel =
                        stringResource(
                            if (createLocally) {
                                Res.string.local_playlist
                            } else {
                                Res.string.android_auto_youtube_playlist
                            },
                        )
                    Text(
                        text = destinationLabel,
                        color = MetrofyColors.TextSecondary,
                        fontSize = 12.sp,
                    )
                }
                errorMessage?.let { message ->
                    Text(
                        text = message,
                        color = MetrofyColors.Negative,
                        fontSize = 12.sp,
                    )
                }
            }
        },
        confirmButton = {
            Surface(
                onClick = { submit() },
                enabled = canSubmit,
                shape = RoundedCornerShape(50),
                color = if (hasValidName) MetrofyColors.TextPrimary else MetrofyColors.Elevated,
                contentColor = if (hasValidName) MetrofyColors.OnAccent else MetrofyColors.TextSecondary,
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val actionLabel = stringResource(if (isCreating) Res.string.loading else Res.string.playlist_create_action)
                    Text(
                        text = actionLabel,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        },
        dismissButton = {
            Surface(
                onClick = onDismiss,
                enabled = !isCreating,
                shape = RoundedCornerShape(50),
                color = Color.Transparent,
                contentColor = MetrofyColors.TextSecondary,
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(Res.string.cancel),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        },
    )
}
