package com.metrolist.shared.model

private const val HEADER_SECTION = "header"
private const val LATEST_RELEASE_SECTION = "latest_release"
private const val ALBUM_BROWSE_PREFIX = "MPAD"
private const val SINGLE_BROWSE_PREFIX = "MPED"

fun organizeMetrofyArtistSections(
    artistId: String,
    sections: Map<String, List<YTItem>>,
    sectionBrowseIds: Map<String, Pair<String?, String?>>,
): LinkedHashMap<String, List<YTItem>> {
    if (isMetrofyPodcastProfile(artistId, sections)) {
        return linkedMapOf<String, List<YTItem>>().apply {
            sections.forEach { (title, items) ->
                if (title != HEADER_SECTION) put(title, items)
            }
        }
    }

    val page = ArtistPageResult(sections, sectionBrowseIds)
    val topTracksCandidate = page.topTracksSection
    val cleanedSections = cleanMusicArtistSections(sections, sectionBrowseIds, page, topTracksCandidate)
    return orderMusicArtistSections(cleanedSections, sectionBrowseIds, topTracksCandidate)
}

private fun isMetrofyPodcastProfile(
    artistId: String,
    sections: Map<String, List<YTItem>>,
): Boolean {
    if (artistId.isPodcastBrowseId()) return true
    val items = sections.filterKeys { it != HEADER_SECTION }.values.flatten()
    if (items.none { it.isPodcast }) return false
    val hasMusicRelease = items.any { it is AlbumItem }
    val hasAudioSong =
        items.any { item ->
            item is SongItem &&
                !item.isPodcast &&
                !item.isVideoSong &&
                !item.isNonMusicalVideo &&
                !item.isLive
        }
    return !hasMusicRelease && !hasAudioSong
}

private fun cleanMusicArtistSections(
    sections: Map<String, List<YTItem>>,
    sectionBrowseIds: Map<String, Pair<String?, String?>>,
    page: ArtistPageResult,
    topTracksCandidate: String?,
): LinkedHashMap<String, List<YTItem>> {
    val librarySection = page.librarySection
    val videoSections = page.videoSections
    val cleaned = linkedMapOf<String, List<YTItem>>()
    sections.forEach { (title, items) ->
        if (title == HEADER_SECTION || title == librarySection || items.isEmpty()) return@forEach
        if (sectionBrowseIds[title]?.first.isPodcastBrowseId()) return@forEach
        if (items.all { it.isPodcast }) return@forEach
        val isTopTracks = title == topTracksCandidate
        val isBrowseVideoShelf =
            !isTopTracks &&
                sectionBrowseIds[title]?.first?.startsWith("VLOL") == true &&
                items.any { (it as? SongItem)?.isVideoSong == true }
        if (isBrowseVideoShelf) return@forEach
        if (!isTopTracks && items.isVideoShelf(allowUntypedSongs = false)) return@forEach
        val allSongs = items.all { it is SongItem }
        if (allSongs && !isTopTracks) {
            val nonMusicalCount =
                items.count { item ->
                    val song = item as SongItem
                    song.isVideoSong || song.isLive || song.isNonMusicalVideo || song.isPodcast
                }
            if (nonMusicalCount * 2 > items.size) return@forEach
        }
        val filtered =
            items.filterNot { item ->
                item.isPodcast || (item is SongItem && (item.isLive || item.isNonMusicalVideo))
            }
        val finalItems =
            if (allSongs && filtered.any { it is SongItem && !it.isVideoSong }) {
                filtered.filterNot { it is SongItem && it.isVideoSong }
            } else {
                filtered
            }
        if (finalItems.isEmpty()) return@forEach
        if (allSongs && finalItems.all { it is SongItem && it.isVideoSong }) return@forEach
        cleaned[title] = finalItems
    }
    return cleaned
}

private fun orderMusicArtistSections(
    sections: LinkedHashMap<String, List<YTItem>>,
    sectionBrowseIds: Map<String, Pair<String?, String?>>,
    topTracksCandidate: String?,
): LinkedHashMap<String, List<YTItem>> {
    val result = linkedMapOf<String, List<YTItem>>()

    fun append(title: String) {
        if (title in result) return
        sections[title]?.let { result[title] = it }
    }

    val topTracksSection =
        topTracksCandidate?.takeIf { sections[it]?.isNotEmpty() == true }
            ?: sections.entries
                .firstOrNull { (_, items) ->
                    items.all { it is SongItem } && items.any { it is SongItem && !it.isVideoSong }
                }?.key
    topTracksSection?.let(::append)

    val albumShelfKeys =
        sections.keys.filter { title ->
            title != topTracksSection && sections.getValue(title).all { it is AlbumItem }
        }
    val latestReleaseKey =
        LATEST_RELEASE_SECTION.takeIf { title ->
            title != topTracksSection && sections[title]?.any { it is AlbumItem } == true
        }
    latestReleaseKey?.let(::append)
    albumShelfKeys
        .filter { title ->
            title != latestReleaseKey &&
                sectionBrowseIds[title]?.first?.startsWith(ALBUM_BROWSE_PREFIX) == true
        }.forEach(::append)
    albumShelfKeys
        .filter { title ->
            title != latestReleaseKey &&
                sectionBrowseIds[title]?.first?.startsWith(SINGLE_BROWSE_PREFIX) == true
        }.forEach(::append)
    albumShelfKeys
        .filter { title ->
            title != latestReleaseKey &&
                sectionBrowseIds[title]?.first?.startsWith(ALBUM_BROWSE_PREFIX) != true &&
                sectionBrowseIds[title]?.first?.startsWith(SINGLE_BROWSE_PREFIX) != true
        }.forEach(::append)

    sections.keys
        .filter { title ->
            title !in result && sections.getValue(title).all { it is PlaylistItem && !it.isPodcast }
        }.forEach(::append)
    sections.keys
        .filter { title ->
            title !in result && sections.getValue(title).all { it is ArtistItem }
        }.forEach(::append)
    sections.keys.forEach(::append)
    return result
}
