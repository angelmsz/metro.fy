/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:Suppress("ktlint:standard:filename")

package com.metrolist.shared.recommendations

import com.metrolist.shared.settings.Settings

object SpotifyTasteExclusions {
    private const val SEPARATOR = ","

    fun excludedSongIds(): Set<String> = parse(Settings.shared.spotifyExcludedTasteSongIds)

    fun excludedPlaylistIds(): Set<String> = parse(Settings.shared.spotifyExcludedTastePlaylistIds)

    fun isSongExcluded(songId: String): Boolean {
        val id = normalizeId(songId) ?: return false
        return id in excludedSongIds()
    }

    fun isPlaylistExcluded(playlistId: String): Boolean {
        val id = normalizeId(playlistId) ?: return false
        return id in excludedPlaylistIds()
    }

    fun setSongExcluded(
        songId: String,
        excluded: Boolean,
    ) {
        val id = normalizeId(songId) ?: return
        Settings.shared.spotifyExcludedTasteSongIds =
            update(Settings.shared.spotifyExcludedTasteSongIds, id, excluded)
    }

    fun toggleSongExcluded(songId: String): Boolean {
        val id = normalizeId(songId) ?: return false
        val excluded = id !in excludedSongIds()
        Settings.shared.spotifyExcludedTasteSongIds =
            update(Settings.shared.spotifyExcludedTasteSongIds, id, excluded)
        return excluded
    }

    fun setPlaylistExcluded(
        playlistId: String,
        excluded: Boolean,
    ) {
        val id = normalizeId(playlistId) ?: return
        Settings.shared.spotifyExcludedTastePlaylistIds =
            update(Settings.shared.spotifyExcludedTastePlaylistIds, id, excluded)
    }

    fun togglePlaylistExcluded(playlistId: String): Boolean {
        val id = normalizeId(playlistId) ?: return false
        val excluded = id !in excludedPlaylistIds()
        Settings.shared.spotifyExcludedTastePlaylistIds =
            update(Settings.shared.spotifyExcludedTastePlaylistIds, id, excluded)
        return excluded
    }

    private fun parse(raw: String): Set<String> =
        raw
            .split(SEPARATOR)
            .mapNotNull(::normalizeId)
            .toSet()

    private fun update(
        raw: String,
        id: String,
        excluded: Boolean,
    ): String {
        val ids = parse(raw).toMutableSet()
        if (excluded) ids.add(id) else ids.remove(id)
        return ids.sorted().joinToString(SEPARATOR)
    }

    private fun normalizeId(value: String): String? =
        value
            .trim()
            .takeIf(String::isNotEmpty)
}
