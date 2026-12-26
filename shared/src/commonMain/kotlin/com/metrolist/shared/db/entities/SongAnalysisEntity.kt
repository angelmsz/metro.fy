/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.db.entities

import androidx.room3.Entity
import androidx.room3.PrimaryKey

// The ByteArray compares by identity in equals(); nothing compares analyses.

/** BeatWeave's analysis of a song. A null [bpm] means the song was analyzed but has no usable pulse. */
@Suppress("ArrayInDataClass")
@Entity(tableName = "song_analysis")
data class SongAnalysisEntity(
    @PrimaryKey val songId: String,
    val bpm: Double?,
    val tempoConfidence: Double,
    /** "A minor", "C# major"; null when no key was found. */
    val keyName: String?,
    val keyConfidence: Double,
    /** JSON arrays of seconds on the song's own clock. */
    val beatsJson: String,
    val downbeatsJson: String,
    val detectorId: String,
    val analyzedAt: Long,
    /** Loudness envelope for the transition editor, 0–255 per sample. */
    val waveform: ByteArray? = null,
)
