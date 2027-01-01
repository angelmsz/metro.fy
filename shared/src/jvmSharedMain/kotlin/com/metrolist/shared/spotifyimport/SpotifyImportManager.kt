package com.metrolist.shared.spotifyimport

import com.metrolist.shared.network.hasHttpTransportFailureInCauseChain
import com.metrolist.shared.playlistimport.ImportedAlbum
import com.metrolist.shared.playlistimport.ImportedArtist
import com.metrolist.shared.playlistimport.ImportedPlaylistData
import com.metrolist.shared.youtube.playback.PlaybackEventKind
import com.metrolist.shared.youtube.playback.PlaybackEventLog
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import meow.nyx.spotlib.PlaylistMeta
import meow.nyx.spotlib.PlaylistSource
import meow.nyx.spotlib.PlaylistSyncSnapshot
import meow.nyx.spotlib.SpotifyAuthException
import meow.nyx.spotlib.SpotifyClient
import meow.nyx.spotlib.SpotifyException
import meow.nyx.spotlib.SpotifySession
import meow.nyx.spotlib.SpotifySessionExpiredException
import meow.nyx.spotlib.TrackItem
import meow.nyx.spotlib.addTracksToPlaylist
import meow.nyx.spotlib.isNonImportablePlaylist
import meow.nyx.spotlib.moveItemsInPlaylist
import meow.nyx.spotlib.removeTracksFromPlaylist
import meow.nyx.spotlib.searchTracks
import java.util.concurrent.atomic.AtomicBoolean

class SpotifyImportManager(
    private val clientFactory: () -> SpotifyClient,
    private val loadStoredSession: () -> String? = { null },
    private val saveStoredSession: (String) -> Unit = {},
) : AutoCloseable {
    @Volatile
    private var client: SpotifyClient? = null

    @Volatile
    private var closed = false

    private var sessionGeneration = 0L

    val isAuthenticated: Boolean get() = client != null

    suspend fun authenticate(spDc: String) {
        require(spDc.isNotBlank()) { "Spotify login did not return a session cookie" }
        val generation =
            synchronized(this) {
                check(!closed) { "Spotify import is closed" }
                ++sessionGeneration
            }
        val candidate = clientFactory()
        try {
            candidate.loginWithSession(spDc)
            var installed = false
            val previous =
                synchronized(this) {
                    check(!closed) { "Spotify import is closed" }
                    if (generation != sessionGeneration) {
                        null
                    } else {
                        installed = true
                        client.also {
                            saveStoredSession(sessionJson.encodeToString(candidate.session))
                            client = candidate
                        }
                    }
                }
            if (!installed) {
                throw CancellationException("Spotify authentication was superseded")
            }
            previous?.close()
        } catch (error: CancellationException) {
            candidate.close()
            throw error
        } catch (error: Exception) {
            logFailure("Authentication failed", error)
            candidate.close()
            throw error
        }
    }

    suspend fun loadPlaylists(): List<PlaylistMeta> =
        withAuthenticatedClient("Loading playlists failed") { active ->
            playlistsForImport(active.listPlaylists()).also { persistSessionIfCurrent(active) }
        }

    suspend fun loadPlaylist(
        playlist: PlaylistMeta,
        onTrackProgress: ((loaded: Int, total: Int) -> Unit)? = null,
    ): LoadedPlaylist =
        loadPlaylistOrNull(playlist, onTrackProgress)
            ?: error("The Spotify playlist has no importable tracks")

    private suspend fun loadPlaylistOrNull(
        playlist: PlaylistMeta,
        onTrackProgress: ((loaded: Int, total: Int) -> Unit)? = null,
    ): LoadedPlaylist? =
        withAuthenticatedClient("Loading playlist failed") { active ->
            val tracks =
                when (playlist.source) {
                    PlaylistSource.LIKED_SONGS -> {
                        active.likedSongs(onProgress = onTrackProgress)
                    }

                    PlaylistSource.PLAYLIST -> {
                        active.playlistTracks(
                            playlist.uri,
                            onProgress = onTrackProgress,
                        )
                    }
                }
            persistSessionIfCurrent(active)
            val importTracks = tracksForImport(tracks)
            if (importTracks.isEmpty()) return@withAuthenticatedClient null
            LoadedPlaylist(
                uri = playlist.uri,
                name = playlist.name,
                image = playlist.image,
                description = playlist.description.takeIf(String::isNotBlank),
                isLikedSongs = playlist.source == PlaylistSource.LIKED_SONGS,
                tracks = importTracks,
                reachedTrackLimit = false,
                folderPath = playlist.folderPath,
            )
        }

    suspend fun loadSavedAlbums(): List<ImportedAlbum> =
        withAuthenticatedClient("Loading saved albums failed") { active ->
            active.savedAlbums().also { persistSessionIfCurrent(active) }.map { album ->
                ImportedAlbum(
                    title = album.name,
                    artist = album.artists.joinToString(", "),
                    uri = album.uri,
                )
            }
        }

    suspend fun loadFollowedArtists(): List<ImportedArtist> =
        withAuthenticatedClient("Loading followed artists failed") { active ->
            active.followedArtists().also { persistSessionIfCurrent(active) }.map { artist ->
                ImportedArtist(name = artist.name, uri = artist.uri)
            }
        }

    suspend fun loadSpotifyPlaylistTracks(playlistUri: String): List<TrackItem> =
        withAuthenticatedClient("Loading Spotify playlist tracks failed") { active ->
            active.playlistTracks(playlistUri).also { persistSessionIfCurrent(active) }
        }

    suspend fun loadPlaylistSyncSnapshot(playlistUri: String): PlaylistSyncSnapshot =
        withAuthenticatedClient("Loading Spotify playlist sync snapshot failed") { active ->
            active.playlistTracksStrictForSync(playlistUri).also { persistSessionIfCurrent(active) }
        }

    suspend fun searchSpotifyTracks(
        query: String,
        limit: Int = 10,
    ): List<TrackItem> =
        withAuthenticatedClient("Searching Spotify tracks failed") { active ->
            active.searchTracks(query, limit).also { persistSessionIfCurrent(active) }
        }

    suspend fun addTracksToSpotifyPlaylist(
        playlistUri: String,
        trackUris: List<String>,
    ) {
        withAuthenticatedClient("Adding tracks to Spotify playlist failed") { active ->
            active.addTracksToPlaylist(playlistUri, trackUris)
            persistSessionIfCurrent(active)
        }
    }

    suspend fun removeTracksFromSpotifyPlaylist(
        playlistUri: String,
        uids: List<String>,
    ) {
        withAuthenticatedClient("Removing tracks from Spotify playlist failed") { active ->
            active.removeTracksFromPlaylist(playlistUri, uids)
            persistSessionIfCurrent(active)
        }
    }

    suspend fun moveTracksInSpotifyPlaylist(
        playlistUri: String,
        uids: List<String>,
        beforeUid: String?,
    ) {
        withAuthenticatedClient("Moving tracks in Spotify playlist failed") { active ->
            active.moveItemsInPlaylist(playlistUri, uids, beforeUid)
            persistSessionIfCurrent(active)
        }
    }

    suspend fun loadPlaylistsForImport(
        playlists: List<PlaylistMeta>,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> },
        onTrackProgress: ((playlistIndex: Int, totalPlaylists: Int, loaded: Int, total: Int) -> Unit)? = null,
        onError: ((playlist: PlaylistMeta, error: Exception) -> Unit)? = null,
    ): LoadedPlaylists {
        val selectedPlaylists = playlistsForImport(playlists)
        require(selectedPlaylists.isNotEmpty()) { "Choose at least one Spotify playlist" }
        val loadedPlaylists = mutableListOf<LoadedPlaylist>()
        var failedCount = 0
        val failures = mutableListOf<PlaylistFailure>()
        selectedPlaylists.forEachIndexed { index, playlist ->
            onProgress(index + 1, selectedPlaylists.size)
            try {
                loadPlaylistOrNull(playlist) { loaded, total ->
                    onTrackProgress?.invoke(index + 1, selectedPlaylists.size, loaded, total)
                }?.let { loadedPlaylists += it }
            } catch (error: CancellationException) {
                throw error
            } catch (error: SpotifyAuthException) {
                throw error
            } catch (error: Exception) {
                failedCount++
                failures += PlaylistFailure(playlist.name, error.message ?: error::class.simpleName.orEmpty())
                onError?.invoke(playlist, error)
            }
        }
        check(loadedPlaylists.isNotEmpty()) { "The selected Spotify playlists have no importable tracks" }
        return LoadedPlaylists(loadedPlaylists, failedCount, failures)
    }

    suspend fun restorePersistedSession(): Boolean {
        val generation =
            synchronized(this) {
                check(!closed) { "Spotify import is closed" }
                if (client != null) return true
                sessionGeneration
            }
        val stored = loadStoredSession()?.takeIf(String::isNotBlank) ?: return false
        val session =
            runCatching { sessionJson.decodeFromString<SpotifySession>(stored) }
                .getOrElse {
                    clearStoredSessionIfCurrent(generation)
                    return false
                }
        if (!session.hasLoginCookie) {
            clearStoredSessionIfCurrent(generation)
            return false
        }
        val candidate = clientFactory()
        try {
            candidate.attachSession(session)
            candidate.ensureAuth()
            var installed = false
            val previous =
                synchronized(this) {
                    check(!closed) { "Spotify import is closed" }
                    if (generation != sessionGeneration || client != null) {
                        null
                    } else {
                        installed = true
                        client.also {
                            saveStoredSession(sessionJson.encodeToString(candidate.session))
                            client = candidate
                        }
                    }
                }
            if (!installed) {
                candidate.close()
                return false
            }
            previous?.close()
            return true
        } catch (error: CancellationException) {
            candidate.close()
            throw error
        } catch (error: SpotifySessionExpiredException) {
            candidate.close()
            clearStoredSessionIfCurrent(generation)
            return false
        } catch (error: Exception) {
            candidate.close()
            return false
        }
    }

    fun logout() {
        val previous =
            synchronized(this) {
                sessionGeneration++
                client.also {
                    client = null
                    saveStoredSession("")
                }
            }
        previous?.close()
    }

    override fun close() {
        val closingClient =
            synchronized(this) {
                closed = true
                sessionGeneration++
                client.also { client = null }
            }
        closingClient?.close()
    }

    private suspend fun authenticatedClient(): SpotifyClient =
        client ?: restorePersistedSession().let { client } ?: error("Sign in to Spotify first")

    private suspend fun <T> withAuthenticatedClient(
        failureMessage: String,
        operation: suspend (SpotifyClient) -> T,
    ): T {
        val active = authenticatedClient()
        return try {
            operation(active)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            logFailure(failureMessage, error)
            invalidateExpiredSession(error, active)
            throw error
        }
    }

    private fun invalidateExpiredSession(
        error: Throwable,
        active: SpotifyClient,
    ) {
        if (error is SpotifySessionExpiredException) {
            val expiredClient =
                synchronized(this) {
                    client.takeIf { it === active }?.also {
                        sessionGeneration++
                        client = null
                        saveStoredSession("")
                    }
                }
            expiredClient?.close()
        }
    }

    private fun logFailure(
        message: String,
        error: Exception,
    ) {
        if (
            (error is SpotifyException && error.httpFailureLogged) ||
            error.hasHttpTransportFailureInCauseChain()
        ) {
            return
        }
        PlaybackEventLog.error(PlaybackEventKind.IMPORT, "SpotifyImport", message, error)
    }

    private fun persistSessionIfCurrent(active: SpotifyClient) {
        synchronized(this) {
            if (!closed && client === active) {
                saveStoredSession(sessionJson.encodeToString(active.session))
            }
        }
    }

    private fun clearStoredSessionIfCurrent(generation: Long) {
        synchronized(this) {
            if (!closed && generation == sessionGeneration && client == null) saveStoredSession("")
        }
    }

    data class LoadedPlaylist(
        val uri: String,
        val name: String,
        val image: String?,
        val description: String? = null,
        val isLikedSongs: Boolean = false,
        val tracks: List<ImportTrack>,
        val reachedTrackLimit: Boolean,
        val folderPath: List<String> = emptyList(),
    )

    data class LoadedPlaylists(
        val playlists: List<LoadedPlaylist>,
        val failedCount: Int,
        val failures: List<PlaylistFailure> = emptyList(),
    )

    data class PlaylistFailure(
        val playlistName: String,
        val reason: String,
    )

    data class ImportTrack(
        val title: String,
        val artist: String,
        val album: String = "",
        val durationSeconds: Long? = null,
        val albumUri: String? = null,
        val albumArtist: String = "",
        val trackNumber: Int? = null,
        val explicit: Boolean? = null,
    )

    companion object {
        private val sessionJson = Json { ignoreUnknownKeys = true }

        internal fun tracksForImport(tracks: List<TrackItem>): List<ImportTrack> =
            tracks
                .filter { track ->
                    track.type.equals("Track", ignoreCase = true) && !track.isLocal
                }.mapNotNull { track ->
                    track.name.trim().takeIf(String::isNotBlank)?.let { title ->
                        ImportTrack(
                            title = title,
                            artist = track.artists.joinToString(", ").trim(),
                            album = track.album.orEmpty(),
                            durationSeconds = track.durationMs?.div(1000),
                            albumUri = track.albumUri,
                            albumArtist = track.albumArtists.joinToString(", ").trim(),
                            trackNumber = track.trackNumber,
                            explicit = track.explicit,
                        )
                    }
                }

        internal fun playlistsForImport(playlists: List<PlaylistMeta>): List<PlaylistMeta> =
            playlists
                .distinctBy(PlaylistMeta::uri)
                .filter { playlist ->
                    playlist.source == PlaylistSource.LIKED_SONGS ||
                        !isNonImportablePlaylist(playlist.uri, playlist.name)
                }

        internal fun sessionJsonForTest(session: SpotifySession): String = sessionJson.encodeToString(session)
    }
}

object SpotifyImportOperationGate {
    private val active = AtomicBoolean()

    fun tryStart(): Boolean = active.compareAndSet(false, true)

    fun finish() {
        active.set(false)
    }
}

/** Adapts an account playlist from another service to the preview and import steps the Spotify import uses. */
fun ImportedPlaylistData.toLoadedPlaylist(
    uri: String,
    name: String,
    image: String?,
    description: String? = this.description,
    isLikedSongs: Boolean = this.isLikedSongs,
) = SpotifyImportManager.LoadedPlaylist(
    uri = uri,
    name = name,
    image = image,
    description = description,
    isLikedSongs = isLikedSongs,
    tracks = tracks.map { SpotifyImportManager.ImportTrack(it.title, it.artist, it.album, it.durationSeconds) },
    reachedTrackLimit = false,
)
