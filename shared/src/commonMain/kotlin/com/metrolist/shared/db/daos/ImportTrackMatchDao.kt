package com.metrolist.shared.db.daos

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.metrolist.shared.db.entities.ImportTrackMatch
import kotlinx.coroutines.flow.Flow

@Dao
interface ImportTrackMatchDao {
    @Query(
        "SELECT DISTINCT import_track_match.* FROM import_track_match " +
            "LEFT JOIN playlist_song_map ON playlist_song_map.playlistId = import_track_match.playlistId " +
            "AND playlist_song_map.songId = import_track_match.songId " +
            "LEFT JOIN song ON song.id = import_track_match.songId " +
            "WHERE import_track_match.playlistId = :playlistId AND provider = :provider " +
            "AND (playlist_song_map.songId IS NOT NULL OR (import_track_match.playlistId = 'LP_LIKED' AND song.liked = 1))",
    )
    suspend fun importTrackMatches(
        playlistId: String,
        provider: String,
    ): List<ImportTrackMatch>

    @Query("SELECT * FROM import_track_match WHERE provider = :provider")
    suspend fun importTrackMatchesByProvider(provider: String): List<ImportTrackMatch>

    @Query("SELECT DISTINCT songId FROM import_track_match WHERE provider = 'SPOTIFY'")
    suspend fun spotifyMatchedSongIds(): List<String>

    @Query("SELECT * FROM import_track_match WHERE playlistId = :playlistId AND songId = :songId LIMIT 1")
    suspend fun findMatchForSong(
        playlistId: String,
        songId: String,
    ): ImportTrackMatch?

    @Query("SELECT DISTINCT songId FROM import_track_match WHERE playlistId = :playlistId")
    fun matchedSongIdsFlow(playlistId: String): Flow<List<String>>

    @Query("DELETE FROM import_track_match WHERE playlistId = :playlistId AND provider = :provider AND trackKey = :trackKey")
    suspend fun deleteMatch(
        playlistId: String,
        provider: String,
        trackKey: String,
    )

    @Query("DELETE FROM import_track_match WHERE playlistId = :playlistId AND provider = :provider")
    suspend fun deleteMatchesForPlaylist(
        playlistId: String,
        provider: String,
    )

    @Upsert
    suspend fun upsert(matches: List<ImportTrackMatch>)
}
