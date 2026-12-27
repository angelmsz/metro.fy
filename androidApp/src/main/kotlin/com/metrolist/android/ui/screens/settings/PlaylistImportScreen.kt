package com.metrolist.android.ui.screens.settings

import androidx.compose.runtime.Composable

@Composable
fun PlaylistImportScreen(
    onNavigateBack: () -> Unit,
    autoOpenSpotify: Boolean = false,
    onAutoOpenSpotifyConsumed: () -> Unit = {},
) {
    BackupRestoreScreen(
        onNavigateBack = onNavigateBack,
        autoOpenSpotify = autoOpenSpotify,
        onAutoOpenSpotifyConsumed = onAutoOpenSpotifyConsumed,
    )
}
