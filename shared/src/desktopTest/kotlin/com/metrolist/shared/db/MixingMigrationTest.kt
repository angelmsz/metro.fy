package com.metrolist.shared.db

import androidx.sqlite.execSQL
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MixingMigrationTest {
    @Test
    fun migrationCreatesTheAnalysisAndTransitionTables() =
        runBlocking<Unit> {
            val connection = JdbcSQLiteDriver().open(":memory:")
            try {
                MIGRATION_72_73.migrate(connection)
                connection
                    .prepare("INSERT INTO song_analysis VALUES ('s', 120.0, 1.0, NULL, 0.0, '[]', '[]', 'test', 1, NULL)")
                    .use { it.step() }
                connection
                    .prepare(
                        "INSERT INTO mixing_transition (playlistId, fromSongId, toSongId, outgoingStartMs, incomingStartMs, bars, " +
                            "presetId, updatedAt) VALUES ('p', 's', 'n', 1, 2, 8, 'smooth', 3)",
                    ).use { it.step() }
                connection.prepare("SELECT beatMatch, volumeStyle, customCurves FROM mixing_transition").use {
                    assertTrue(it.step())
                    assertEquals(1L, it.getLong(0))
                    assertTrue(it.isNull(1))
                    assertTrue(it.isNull(2))
                }
            } finally {
                connection.close()
            }
        }

    @Test
    fun version72DatabaseMigratesWithoutLosingData() =
        runBlocking<Unit> {
            val directory = Files.createTempDirectory("mixing-migration").toFile()
            try {
                val file = File(directory, "library-72.db")
                createHistoricalLibrary(file.absolutePath, 72, JdbcSQLiteDriver())
                val database = getDesktopDatabaseBuilder(file).build()
                try {
                    val dao = database.dao()
                    assertEquals(
                        "Keep my music",
                        dao
                            .song("song")
                            .first()
                            ?.song
                            ?.title,
                    )
                    assertEquals(listOf("song"), dao.playlistSongs("playlist").first().map { it.song.id })
                    assertEquals(1, dao.eventCount().first())
                } finally {
                    database.close()
                }
                JdbcSQLiteDriver().open(file.absolutePath).use { connection ->
                    connection.prepare("PRAGMA user_version").use {
                        assertTrue(it.step())
                        assertEquals(73L, it.getLong(0))
                    }
                    connection.prepare("PRAGMA foreign_key_check").use { assertFalse(it.step()) }
                    connection.execSQL(
                        "INSERT INTO song_analysis VALUES ('song', 120.0, 1.0, 'A minor', 0.9, '[]', '[]', 'test', 1, NULL)",
                    )
                    connection.execSQL(
                        "INSERT INTO mixing_transition (playlistId, fromSongId, toSongId, outgoingStartMs, " +
                            "incomingStartMs, bars, presetId, updatedAt) VALUES " +
                            "('playlist', 'song', 'other', 1, 2, 8, 'smooth', 3)",
                    )
                    connection.prepare("SELECT COUNT(*) FROM song_analysis").use {
                        assertTrue(it.step())
                        assertEquals(1L, it.getLong(0))
                    }
                    connection.prepare("SELECT COUNT(*) FROM mixing_transition").use {
                        assertTrue(it.step())
                        assertEquals(1L, it.getLong(0))
                    }
                }
            } finally {
                directory.deleteRecursively()
            }
        }
}
