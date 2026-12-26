/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.android.ui.metrofy

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.zIndex
import com.metrolist.android.utils.buildAndroidIssueReportUrl
import com.metrolist.shared.auth.AuthManager
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.settings.LibraryFilterType
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.metrofy.LocalSpotifyOpenProfile
import com.metrolist.shared.ui.navigation.Screen

@Composable
internal fun AndroidSpotifyProfileHost(
    enabled: Boolean,
    authManager: AuthManager,
    database: MusicDatabase,
    onNavigate: (Screen) -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    var panelVisible by rememberSaveable { mutableStateOf(false) }
    var profileVisible by rememberSaveable { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current

    LaunchedEffect(enabled) {
        if (!enabled) {
            panelVisible = false
            profileVisible = false
        }
    }

    val openProfile: (() -> Unit)? =
        remember(enabled) {
            if (enabled) {
                val open: () -> Unit = { panelVisible = true }
                open
            } else {
                null
            }
        }

    fun closeAndNavigate(screen: Screen) {
        panelVisible = false
        profileVisible = false
        onNavigate(screen)
    }

    fun openLibrary(filter: LibraryFilterType) {
        Settings.shared.libraryFilter = filter
        closeAndNavigate(Screen.Library)
    }

    Box(Modifier.fillMaxSize()) {
        val boxScope = this
        CompositionLocalProvider(LocalSpotifyOpenProfile provides openProfile) {
            boxScope.content()
        }

        if (enabled) {
            BackHandler(enabled = profileVisible || panelVisible) {
                if (profileVisible) {
                    profileVisible = false
                } else if (panelVisible) {
                    panelVisible = false
                }
            }

            AnimatedVisibility(
                visible = panelVisible && !profileVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.matchParentSize().zIndex(40f),
            ) {
                val interactionSource = remember { MutableInteractionSource() }
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.55f))
                            .clickable(
                                interactionSource = interactionSource,
                                indication = null,
                                onClick = { panelVisible = false },
                            ),
                )
            }

            AnimatedVisibility(
                visible = panelVisible && !profileVisible,
                enter = slideInHorizontally { -it } + fadeIn(),
                exit = slideOutHorizontally { -it } + fadeOut(),
                modifier = Modifier.align(Alignment.CenterStart).zIndex(41f),
            ) {
                SpotifyProfileSidePanel(
                    isLoggedIn = authManager.isLoggedIn,
                    accountName = authManager.accountName,
                    accountThumbnail = authManager.accountThumbnail,
                    onOpenProfile = { profileVisible = true },
                    onOpenStatistics = { closeAndNavigate(Screen.Statistics) },
                    onOpenRecents = { closeAndNavigate(Screen.History) },
                    onOpenSettings = { closeAndNavigate(Screen.Settings) },
                    onReportProblem = {
                        panelVisible = false
                        profileVisible = false
                        val _ = runCatching { uriHandler.openUri(buildAndroidIssueReportUrl()) }
                    },
                )
            }

            AnimatedVisibility(
                visible = profileVisible,
                enter = fadeIn() + slideInHorizontally { it / 3 },
                exit = fadeOut() + slideOutHorizontally { it / 3 },
                modifier = Modifier.matchParentSize().zIndex(42f),
            ) {
                SpotifyProfileScreen(
                    authManager = authManager,
                    database = database,
                    onBack = { profileVisible = false },
                    onLogin = { closeAndNavigate(Screen.Login) },
                    onOpenSettings = { closeAndNavigate(Screen.Settings) },
                    onOpenAllPlaylists = { openLibrary(LibraryFilterType.PLAYLISTS) },
                    onOpenAllArtists = { openLibrary(LibraryFilterType.ARTISTS) },
                    onOpenPlaylist = { playlist ->
                        closeAndNavigate(
                            if (playlist.isLikedSongs) {
                                Screen.AutoPlaylist("liked")
                            } else {
                                Screen.Playlist(id = playlist.id, thumbnailHint = playlist.artworkUrl)
                            },
                        )
                    },
                    onOpenArtist = { artist ->
                        closeAndNavigate(Screen.Artist(artist.id))
                    },
                )
            }
        }
    }
}
