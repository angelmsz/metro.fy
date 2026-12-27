package com.metrolist.android.ui.metrofy

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.android.spotifyimport.androidSpotifyImportManager
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.close
import com.metrolist.shared.generated.resources.search
import com.metrolist.shared.generated.resources.spotify_edit_playlist_action
import com.metrolist.shared.generated.resources.spotify_edit_playlist_add_track
import com.metrolist.shared.generated.resources.spotify_edit_playlist_added
import com.metrolist.shared.generated.resources.spotify_edit_playlist_failed
import com.metrolist.shared.generated.resources.spotify_edit_playlist_move_down
import com.metrolist.shared.generated.resources.spotify_edit_playlist_move_up
import com.metrolist.shared.generated.resources.spotify_edit_playlist_moved
import com.metrolist.shared.generated.resources.spotify_edit_playlist_notice
import com.metrolist.shared.generated.resources.spotify_edit_playlist_remove
import com.metrolist.shared.generated.resources.spotify_edit_playlist_removed
import com.metrolist.shared.generated.resources.spotify_edit_playlist_search_placeholder
import com.metrolist.shared.generated.resources.spotify_edit_playlist_sign_in_required
import com.metrolist.shared.ui.icons.MetrofyIcons
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.metrofy.MetrofyColors
import com.metrolist.shared.ui.metrofy.MetrofyIconButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import meow.nyx.spotlib.TrackItem
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetrofySpotifyPlaylistEditorSheet(
    playlistName: String,
    spotifyPlaylistUri: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val titleText = playlistName.takeIf(String::isNotBlank) ?: stringResource(Res.string.spotify_edit_playlist_action)
    val noticeText = stringResource(Res.string.spotify_edit_playlist_notice)
    val searchPlaceholder = stringResource(Res.string.spotify_edit_playlist_search_placeholder)
    val signInRequiredText = stringResource(Res.string.spotify_edit_playlist_sign_in_required)
    val addedText = stringResource(Res.string.spotify_edit_playlist_added)
    val removedText = stringResource(Res.string.spotify_edit_playlist_removed)
    val movedText = stringResource(Res.string.spotify_edit_playlist_moved)
    val searchDescription = stringResource(Res.string.search)

    var tracks by remember { mutableStateOf<List<TrackItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var isMutating by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var signInRequired by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<TrackItem>>(emptyList()) }

    suspend fun showError(error: Exception) {
        val reason = error.message?.takeIf(String::isNotBlank) ?: error::class.simpleName.orEmpty()
        val message = getString(Res.string.spotify_edit_playlist_failed, reason)
        errorMessage = message
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    fun performMutation(
        successText: String,
        onSuccess: () -> Unit = {},
        mutation: suspend () -> Unit,
    ) {
        if (isMutating || isLoading || isSearching) return
        isMutating = true
        errorMessage = null
        scope.launch {
            try {
                mutation()
                onSuccess()
                tracks = androidSpotifyImportManager.loadSpotifyPlaylistTracks(spotifyPlaylistUri)
                Toast.makeText(context, successText, Toast.LENGTH_SHORT).show()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                showError(error)
            } finally {
                isMutating = false
            }
        }
    }

    fun performSearch() {
        val query = searchQuery.trim()
        if (query.isEmpty() || isSearching || isMutating) return
        isSearching = true
        errorMessage = null
        searchResults = emptyList()
        scope.launch {
            try {
                searchResults = androidSpotifyImportManager.searchSpotifyTracks(query)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                showError(error)
            } finally {
                isSearching = false
            }
        }
    }

    fun addTrack(track: TrackItem) {
        val uri = track.uri.takeIf(String::isNotBlank) ?: return
        performMutation(
            successText = addedText,
            onSuccess = {
                searchQuery = ""
                searchResults = emptyList()
            },
        ) {
            androidSpotifyImportManager.addTracksToSpotifyPlaylist(spotifyPlaylistUri, listOf(uri))
        }
    }

    fun moveTrackUp(index: Int) {
        val track = tracks.getOrNull(index) ?: return
        val uid = track.uid ?: return
        val beforeUid = tracks.getOrNull(index - 1)?.uid ?: return
        performMutation(movedText) {
            androidSpotifyImportManager.moveTracksInSpotifyPlaylist(spotifyPlaylistUri, listOf(uid), beforeUid)
        }
    }

    fun moveTrackDown(index: Int) {
        val track = tracks.getOrNull(index) ?: return
        val uid = track.uid ?: return
        if (index >= tracks.lastIndex) return
        val beforeUid = tracks.getOrNull(index + 2)?.uid
        performMutation(movedText) {
            androidSpotifyImportManager.moveTracksInSpotifyPlaylist(spotifyPlaylistUri, listOf(uid), beforeUid)
        }
    }

    fun removeTrack(track: TrackItem) {
        val uid = track.uid ?: return
        performMutation(removedText) {
            androidSpotifyImportManager.removeTracksFromSpotifyPlaylist(spotifyPlaylistUri, listOf(uid))
        }
    }

    LaunchedEffect(spotifyPlaylistUri) {
        isLoading = true
        errorMessage = null
        signInRequired = false
        tracks = emptyList()
        searchResults = emptyList()
        try {
            val authenticated =
                androidSpotifyImportManager.isAuthenticated ||
                    androidSpotifyImportManager.restorePersistedSession()
            if (!authenticated) {
                signInRequired = true
            } else {
                tracks = androidSpotifyImportManager.loadSpotifyPlaylistTracks(spotifyPlaylistUri)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            showError(error)
        } finally {
            isLoading = false
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MetrofyColors.SheetBackground,
        dragHandle = null,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
        ) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(width = 36.dp, height = 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MetrofyColors.SheetHandle),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = titleText,
                    color = MetrofyColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (isLoading || isMutating) {
                    CircularProgressIndicator(
                        color = MetrofyColors.Accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                MetrofyIconButton(
                    icon = MetrofyIcons.Close,
                    contentDescription = stringResource(Res.string.close),
                    onClick = onDismiss,
                )
            }
            Spacer(Modifier.height(12.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = MetrofyColors.Elevated,
            ) {
                Text(
                    text = noticeText,
                    color = MetrofyColors.TextSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
            errorMessage?.let { message ->
                Spacer(Modifier.height(10.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = MetrofyColors.Negative.copy(alpha = 0.18f),
                    border = BorderStroke(1.dp, MetrofyColors.Negative),
                ) {
                    Text(
                        text = message,
                        color = MetrofyColors.Negative,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            if (signInRequired) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = MetrofyColors.Elevated,
                ) {
                    Text(
                        text = signInRequiredText,
                        color = MetrofyColors.TextPrimary,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                    )
                }
            } else {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            text = searchPlaceholder,
                            color = MetrofyColors.TextSecondary,
                            fontSize = 14.sp,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = MetrofyIcons.SearchOutline,
                            contentDescription = null,
                            tint = MetrofyColors.TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    trailingIcon =
                        if (searchQuery.isNotBlank()) {
                            {
                                IconButton(
                                    onClick = { performSearch() },
                                    enabled = !isSearching && !isMutating,
                                ) {
                                    if (isSearching) {
                                        CircularProgressIndicator(
                                            color = MetrofyColors.Accent,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = MetrofyIcons.SearchOutline,
                                            contentDescription = searchDescription,
                                            tint = MetrofyColors.Accent,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        } else {
                            null
                        },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    textStyle = TextStyle(color = MetrofyColors.TextPrimary, fontSize = 15.sp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { performSearch() }),
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MetrofyColors.Elevated,
                            unfocusedContainerColor = MetrofyColors.Elevated,
                            disabledContainerColor = MetrofyColors.Elevated,
                            focusedBorderColor = MetrofyColors.Accent,
                            unfocusedBorderColor = MetrofyColors.Divider,
                            disabledBorderColor = MetrofyColors.Divider,
                            focusedTextColor = MetrofyColors.TextPrimary,
                            unfocusedTextColor = MetrofyColors.TextPrimary,
                            disabledTextColor = MetrofyColors.TextSecondary,
                            cursorColor = MetrofyColors.Accent,
                            focusedPlaceholderColor = MetrofyColors.TextSecondary,
                            unfocusedPlaceholderColor = MetrofyColors.TextSecondary,
                        ),
                )
                Spacer(Modifier.height(12.dp))

                if (isLoading) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            color = MetrofyColors.Accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                } else {
                    LazyColumn(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (searchResults.isNotEmpty()) {
                            items(searchResults) { track ->
                                SpotifySearchTrackRow(
                                    track = track,
                                    enabled = !isMutating && !isSearching,
                                    onAdd = { addTrack(track) },
                                )
                            }
                            if (tracks.isNotEmpty()) {
                                item { Spacer(Modifier.height(6.dp)) }
                            }
                        }
                        val actionsEnabled = !isMutating && !isLoading && !isSearching
                        itemsIndexed(tracks) { index, track ->
                            SpotifyPlaylistTrackRow(
                                index = index,
                                track = track,
                                canMoveUp =
                                    actionsEnabled &&
                                        index > 0 &&
                                        track.uid != null &&
                                        tracks.getOrNull(index - 1)?.uid != null,
                                canMoveDown = actionsEnabled && index < tracks.lastIndex && track.uid != null,
                                canRemove = actionsEnabled && track.uid != null,
                                onMoveUp = { moveTrackUp(index) },
                                onMoveDown = { moveTrackDown(index) },
                                onRemove = { removeTrack(track) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotifySearchTrackRow(
    track: TrackItem,
    enabled: Boolean,
    onAdd: () -> Unit,
) {
    val artists = track.artists.joinToString(", ")
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MetrofyColors.Elevated)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.name,
                color = MetrofyColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (artists.isNotBlank()) {
                Text(
                    text = artists,
                    color = MetrofyColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        MetrofyIconButton(
            icon = MetrofyIcons.CreatePlus,
            contentDescription = stringResource(Res.string.spotify_edit_playlist_add_track),
            onClick = onAdd,
            enabled = enabled,
            tint = MetrofyColors.Accent,
            iconSize = 22.dp,
        )
    }
}

@Composable
private fun SpotifyPlaylistTrackRow(
    index: Int,
    track: TrackItem,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canRemove: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    val artists = track.artists.joinToString(", ")
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MetrofyColors.Elevated)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "${index + 1}",
            color = MetrofyColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(24.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.name,
                color = MetrofyColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (artists.isNotBlank()) {
                Text(
                    text = artists,
                    color = MetrofyColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            MetrofyIconButton(
                icon = MetrolistIcons.Outlined.KeyboardArrowUp,
                contentDescription = stringResource(Res.string.spotify_edit_playlist_move_up),
                onClick = onMoveUp,
                enabled = canMoveUp,
                tint = MetrofyColors.TextSecondary,
                iconSize = 22.dp,
            )
            MetrofyIconButton(
                icon = MetrolistIcons.Outlined.KeyboardArrowDown,
                contentDescription = stringResource(Res.string.spotify_edit_playlist_move_down),
                onClick = onMoveDown,
                enabled = canMoveDown,
                tint = MetrofyColors.TextSecondary,
                iconSize = 22.dp,
            )
            MetrofyIconButton(
                icon = MetrolistIcons.Outlined.Delete,
                contentDescription = stringResource(Res.string.spotify_edit_playlist_remove),
                onClick = onRemove,
                enabled = canRemove,
                tint = MetrofyColors.Negative,
                iconSize = 22.dp,
            )
        }
    }
}
