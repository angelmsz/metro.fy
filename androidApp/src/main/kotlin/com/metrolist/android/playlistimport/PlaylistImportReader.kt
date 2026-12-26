package com.metrolist.android.playlistimport

import android.content.Context
import android.net.Uri
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.import_provider_spotify
import com.metrolist.shared.generated.resources.liked_songs
import com.metrolist.shared.generated.resources.spotify_export_streaming_history_title
import com.metrolist.shared.playlistimport.ImportErrorKey
import com.metrolist.shared.playlistimport.ImportException
import com.metrolist.shared.playlistimport.ImportSourceType
import com.metrolist.shared.playlistimport.ImportedAlbum
import com.metrolist.shared.playlistimport.ImportedArtist
import com.metrolist.shared.playlistimport.ImportedPlaylistData
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.playlistimport.UniversalPlaylistParser
import com.metrolist.shared.playlistimport.readPlaylistText
import com.metrolist.shared.spotifyimport.SpotifyExportParser
import com.metrolist.shared.spotifyimport.SpotifyExportPlaylist
import com.metrolist.shared.spotifyimport.SpotifyExportTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString

internal sealed interface PlaylistFileReadResult {
    data class Generic(
        val data: ImportedPlaylistData,
    ) : PlaylistFileReadResult

    data class SpotifyExport(
        val preparation: SpotifyExportPreparation,
    ) : PlaylistFileReadResult
}

internal data class SpotifyExportPreparation(
    val fallbackTitle: String,
    val playlists: List<ImportedPlaylistData>,
    val savedAlbums: List<ImportedAlbum> = emptyList(),
    val followedArtists: List<ImportedArtist> = emptyList(),
)

internal fun containsAndroidInaccessibleReference(tracks: List<PlaylistImportManager.CsvTrack>): Boolean =
    tracks.any {
        it.directReference?.let(PlaylistImportManager::isLocalReference) == true ||
            (it.directReference != null && (it.title.isBlank() || it.artist.isBlank()))
    }

internal suspend fun readPlaylistFile(
    context: Context,
    uri: Uri,
    fileName: String,
    title: String,
    source: String,
): Result<PlaylistFileReadResult> =
    withContext(Dispatchers.IO) {
        try {
            val text =
                context.contentResolver.openInputStream(uri)?.use(::readPlaylistText)
                    ?: throw ImportException(ImportErrorKey.FileReadFailed)
            if (SpotifyExportParser.isSpotifyExport(fileName, text)) {
                val export = SpotifyExportParser.parse(fileName, text)
                if (export.isEmpty) throw ImportException(ImportErrorKey.NoTracksRecognized)
                val spotifySource = getString(Res.string.import_provider_spotify)
                val likedTitle = getString(Res.string.liked_songs)
                val historyTitle = getString(Res.string.spotify_export_streaming_history_title)
                val playlists =
                    buildList {
                        if (export.likedTracks.isNotEmpty()) {
                            add(
                                ImportedPlaylistData(
                                    title = likedTitle,
                                    tracks = export.likedTracks.map(SpotifyExportTrack::toCsvTrack),
                                    source = spotifySource,
                                    provider = ImportSourceType.SPOTIFY,
                                    isLikedSongs = true,
                                ),
                            )
                        }
                        export.playlists.forEach { playlist ->
                            add(playlist.toImportedPlaylistData(spotifySource))
                        }
                        if (
                            export.streamingHistory.isNotEmpty() &&
                            export.likedTracks.isEmpty() &&
                            export.playlists.isEmpty()
                        ) {
                            add(
                                ImportedPlaylistData(
                                    title = historyTitle,
                                    tracks = export.streamingHistory.map(SpotifyExportTrack::toCsvTrack),
                                    source = spotifySource,
                                    provider = ImportSourceType.SPOTIFY,
                                ),
                            )
                        }
                    }
                if (playlists.any { containsAndroidInaccessibleReference(it.tracks) }) {
                    throw ImportException(ImportErrorKey.UnsupportedPlaylistEntries)
                }
                Result.success(
                    PlaylistFileReadResult.SpotifyExport(
                        SpotifyExportPreparation(
                            fallbackTitle = title,
                            playlists = playlists,
                            savedAlbums =
                                export.albums.map { album ->
                                    ImportedAlbum(
                                        title = album.title,
                                        artist = album.artist,
                                        uri = album.uri,
                                    )
                                },
                            followedArtists =
                                export.artists.map { artist ->
                                    ImportedArtist(name = artist.name, uri = artist.uri)
                                },
                        ),
                    ),
                )
            } else if (fileName.endsWith(".csv", ignoreCase = true) && SpotifyExportParser.isExportifyCsv(text)) {
                val spotifySource = getString(Res.string.import_provider_spotify)
                val tracks = SpotifyExportParser.parseCsv(text)
                if (tracks.isEmpty()) throw ImportException(ImportErrorKey.NoTracksRecognized)
                if (containsAndroidInaccessibleReference(tracks)) {
                    throw ImportException(ImportErrorKey.UnsupportedPlaylistEntries)
                }
                Result.success(
                    PlaylistFileReadResult.Generic(
                        ImportedPlaylistData(
                            title = title,
                            tracks = tracks,
                            source = spotifySource,
                            provider = ImportSourceType.SPOTIFY,
                        ),
                    ),
                )
            } else {
                val data = UniversalPlaylistParser.prepareFile(text, fileName, title, source)
                if (containsAndroidInaccessibleReference(data.tracks)) {
                    throw ImportException(ImportErrorKey.UnsupportedPlaylistEntries)
                }
                Result.success(PlaylistFileReadResult.Generic(data))
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: ImportException) {
            Result.failure(error)
        } catch (_: Exception) {
            Result.failure(ImportException(ImportErrorKey.FileReadFailed))
        }
    }

private fun SpotifyExportPlaylist.toImportedPlaylistData(source: String): ImportedPlaylistData =
    ImportedPlaylistData(
        title = name,
        tracks = tracks.map(SpotifyExportTrack::toCsvTrack),
        description = description.takeIf(String::isNotBlank),
        source = source,
        provider = ImportSourceType.SPOTIFY,
        coverUrl = coverUrl,
    )
