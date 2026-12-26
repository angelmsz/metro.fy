package com.metrolist.shared.playlistimport

import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.import_error_empty_input
import com.metrolist.shared.generated.resources.import_error_empty_playlist
import com.metrolist.shared.generated.resources.import_error_file_read_failed
import com.metrolist.shared.generated.resources.import_error_generic
import com.metrolist.shared.generated.resources.import_error_incomplete_source
import com.metrolist.shared.generated.resources.import_error_local_files_require_local_playlist
import com.metrolist.shared.generated.resources.import_error_no_library_matches
import com.metrolist.shared.generated.resources.import_error_no_tracks_recognized
import com.metrolist.shared.generated.resources.import_error_no_tracks_to_import
import com.metrolist.shared.generated.resources.import_error_resolution_failed
import com.metrolist.shared.generated.resources.import_error_track_limit
import com.metrolist.shared.generated.resources.import_error_unsupported_link
import com.metrolist.shared.generated.resources.import_error_unsupported_playlist_entries
import com.metrolist.shared.generated.resources.import_error_youtube_dedicated_flow
import com.metrolist.shared.playlistimport.PlaylistImportManager.IncompleteImportException
import org.jetbrains.compose.resources.getString

/** Walks past [IncompleteImportException] and [ImportException] wrappers to format the underlying root cause. */
fun formatImportRootCause(throwable: Throwable?): String? {
    var current = throwable ?: return null
    var depth = 0
    while (depth < 6 && (current is IncompleteImportException || current is ImportException)) {
        val next = current.cause ?: break
        if (next === current) break
        current = next
        depth++
    }
    if (current is IncompleteImportException || current is ImportException) return null
    val typeName = current::class.simpleName?.takeIf(String::isNotBlank) ?: "Error"
    val message = current.message?.trim()?.takeIf(String::isNotBlank)
    return if (message != null) "$typeName: $message" else typeName
}

/** Message for a failed import in the Android and desktop backup settings. */
suspend fun importErrorMessage(throwable: Throwable?): String {
    var key: ImportErrorKey? = null
    var current = throwable
    var depth = 0
    while (current != null && depth <= 3) {
        if (current is ImportException) {
            key = current.errorKey
            break
        }
        val next = current.cause
        if (next === current) break
        current = next
        depth++
    }
    val base =
        when (key) {
            ImportErrorKey.EmptyInput -> {
                getString(Res.string.import_error_empty_input)
            }

            ImportErrorKey.YouTubeDedicatedFlow -> {
                getString(Res.string.import_error_youtube_dedicated_flow)
            }

            ImportErrorKey.InvalidYouTubeUrl -> {
                getString(Res.string.import_error_empty_playlist)
            }

            ImportErrorKey.NoTracksRecognized -> {
                getString(Res.string.import_error_no_tracks_recognized)
            }

            ImportErrorKey.NoTracksToImport -> {
                getString(Res.string.import_error_no_tracks_to_import)
            }

            ImportErrorKey.ResolutionFailed -> {
                getString(Res.string.import_error_resolution_failed)
            }

            ImportErrorKey.IncompleteSource -> {
                getString(Res.string.import_error_incomplete_source)
            }

            ImportErrorKey.NoLibraryMatches -> {
                getString(Res.string.import_error_no_library_matches)
            }

            ImportErrorKey.UnsupportedPlaylistEntries -> {
                getString(Res.string.import_error_unsupported_playlist_entries)
            }

            ImportErrorKey.LocalFilesRequireLocalPlaylist -> {
                getString(Res.string.import_error_local_files_require_local_playlist)
            }

            ImportErrorKey.FileReadFailed -> {
                getString(Res.string.import_error_file_read_failed)
            }

            ImportErrorKey.TooManyTracks -> {
                getString(Res.string.import_error_track_limit, PlaylistImportManager.MAX_PLAYLIST_TRACKS)
            }

            ImportErrorKey.Generic -> {
                getString(Res.string.import_error_generic)
            }

            null -> {
                return throwable?.message?.takeIf(String::isNotBlank)
                    ?: formatImportRootCause(throwable)
                    ?: getString(Res.string.import_error_unsupported_link)
            }
        }
    if (key == ImportErrorKey.ResolutionFailed || key == ImportErrorKey.Generic) {
        val rootCause = formatImportRootCause(throwable)
        if (!rootCause.isNullOrBlank()) {
            return "$base ($rootCause)"
        }
    }
    return base
}
