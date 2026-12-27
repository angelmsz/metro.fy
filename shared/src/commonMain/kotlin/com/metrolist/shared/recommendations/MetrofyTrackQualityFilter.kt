/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.recommendations

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.isLiveType
import com.metrolist.shared.model.isPodcast
import com.metrolist.shared.playlistimport.TrackMatchScorer

enum class MetrofyMoodBucket(
    val tag: String,
    val periods: Set<MetrofyDaylistPeriod>,
) {
    MORNING("morning", setOf(MetrofyDaylistPeriod.MORNING)),
    AFTERNOON("afternoon", setOf(MetrofyDaylistPeriod.AFTERNOON, MetrofyDaylistPeriod.EVENING)),
    LATE_NIGHT("late-night", setOf(MetrofyDaylistPeriod.LATE_NIGHT, MetrofyDaylistPeriod.EVENING)),
    CHILL("chill", setOf(MetrofyDaylistPeriod.LATE_NIGHT, MetrofyDaylistPeriod.EVENING)),
    SLEEP("sleep", setOf(MetrofyDaylistPeriod.LATE_NIGHT, MetrofyDaylistPeriod.EVENING)),
    REFLECTIVE("reflective", setOf(MetrofyDaylistPeriod.LATE_NIGHT, MetrofyDaylistPeriod.EVENING)),
    FOCUS("focus", setOf(MetrofyDaylistPeriod.LATE_NIGHT, MetrofyDaylistPeriod.EVENING)),
    WINTER("winter", setOf(MetrofyDaylistPeriod.LATE_NIGHT, MetrofyDaylistPeriod.EVENING)),
    WORKOUT("workout", setOf(MetrofyDaylistPeriod.AFTERNOON, MetrofyDaylistPeriod.EVENING)),
    DRIVE("drive", setOf(MetrofyDaylistPeriod.AFTERNOON, MetrofyDaylistPeriod.EVENING)),
    PARTY("party", setOf(MetrofyDaylistPeriod.AFTERNOON, MetrofyDaylistPeriod.EVENING)),
    SUMMER("summer", setOf(MetrofyDaylistPeriod.AFTERNOON, MetrofyDaylistPeriod.EVENING)),
}

object MetrofyTrackQualityFilter {
    const val MIN_MUSICAL_DURATION_SECONDS = 45L
    const val MAX_MUSICAL_DURATION_SECONDS = 900L

    private val TRAILING_SEPARATORS_REGEX = Regex("""[\s\-–—/|]+$""")

    private val EXTRA_NOISE_SUFFIX_REGEX =
        Regex(
            """(?:\s+[-–—]\s*|[\s]*[(\[]\s*)(?:""" +
                """single|ep|album|deluxe(?:\s+(?:edition|version))?|explicit|clean|audio|""" +
                """lyric\s+video|official\s+(?:music\s+)?video|official\s+audio|""" +
                """remaster(?:ed)?(?:\s+\d{4})?|radio\s+edit""" +
                """)\s*[)\]]?\s*$""",
            RegexOption.IGNORE_CASE,
        )

    private val LOW_QUALITY_NOISE_REGEXES =
        listOf(
            Regex("""\bkaraoke\b"""),
            Regex("""\binstrumental\b"""),
            Regex("""\bcover\b"""),
            Regex("""\b8d(?:\s+audio)?\b"""),
            Regex("""\bsped\s+up\b"""),
            Regex("""\bslowed\b"""),
            Regex("""\breverb\b"""),
            Regex("""\bnight\s*core\b|\bnightcore\b"""),
            Regex("""\bchipmunks?\b"""),
            Regex("""\bbass\s+boost(?:ed)?\b"""),
            Regex("""\b(?:1|2|3|4|5|6|7|8|9|10|one|two|three|four|five|ten)\s+hours?\b"""),
            Regex("""\bloop\b"""),
            Regex("""\brain\s+sounds?\b"""),
            Regex("""\bwhite\s+noise\b"""),
            Regex("""\bringtone\b"""),
            Regex("""\btribute\b"""),
            Regex("""\bmash\s*up\b"""),
            Regex("""\breaction\b|\breacts?\s+to\b"""),
            Regex("""\binterview\b"""),
            Regex("""\bcommentary\b"""),
            Regex("""\bbehind\s+the\s+scenes\b"""),
        )

    private val LIVE_NOISE_REGEX =
        Regex("""\b(?:live\s+at|live\s+from|concert|en\s+vivo|en\s+directo|fan\s*cam|bootleg)\b""")

    private val NON_WORD_WHITESPACE_REGEX = Regex("""\s+""")

    private val MOOD_BUCKET_CUES: Map<MetrofyMoodBucket, List<String>> =
        mapOf(
            MetrofyMoodBucket.LATE_NIGHT to
                listOf(
                    "1 a m",
                    "2 a m",
                    "3 a m",
                    "4 a m",
                    "1 am",
                    "2 am",
                    "3 am",
                    "4 am",
                    "1am",
                    "2am",
                    "3am",
                    "4am",
                    "12 a m",
                    "12 am",
                    "12am",
                    "madrugada",
                    "medianoche",
                    "midnight",
                    "noche",
                    "night",
                    "late",
                    "insomnia",
                    "desvelo",
                ),
            MetrofyMoodBucket.MORNING to
                listOf(
                    "morning",
                    "manana",
                    "cafe",
                    "desayuno",
                    "despertar",
                    "sunny",
                    "sunrise",
                    "amanecer",
                    "breakfast",
                    "coffee",
                ),
            MetrofyMoodBucket.CHILL to listOf("chill", "chillout", "ambient", "relax", "calm", "calma", "lofi", "lo fi"),
            MetrofyMoodBucket.SLEEP to listOf("sleep", "dormir", "sleepy", "dream", "sueno", "siesta"),
            MetrofyMoodBucket.REFLECTIVE to
                listOf(
                    "reflexionar",
                    "reflexion",
                    "triste",
                    "sad",
                    "melancholy",
                    "melancolia",
                    "llorar",
                    "nostalgia",
                ),
            MetrofyMoodBucket.FOCUS to
                listOf(
                    "study",
                    "reading",
                    "leer",
                    "lectura",
                    "focus",
                    "concentracion",
                    "trabajo",
                    "work",
                    "coding",
                    "programming",
                ),
            MetrofyMoodBucket.WINTER to listOf("invierno", "winter", "frio", "navidad", "christmas"),
            MetrofyMoodBucket.AFTERNOON to listOf("tarde", "tardes", "afternoon", "merienda"),
            MetrofyMoodBucket.WORKOUT to
                listOf(
                    "gym",
                    "workout",
                    "entreno",
                    "entrenamiento",
                    "correr",
                    "running",
                    "cardio",
                    "basic",
                    "brum",
                    "ejercicio",
                    "training",
                ),
            MetrofyMoodBucket.DRIVE to listOf("drive", "coche", "car", "road trip", "viaje", "conducir", "ruta"),
            MetrofyMoodBucket.PARTY to
                listOf("fiesta", "party", "pre", "previa", "pregame", "discoteca", "club", "baile", "dance"),
            MetrofyMoodBucket.SUMMER to listOf("verano", "summer", "playa", "beach", "sol"),
        )

    fun normalizedTrackSignature(song: SongItem): String {
        val primaryArtist =
            song.artists.firstOrNull { it.name.isNotBlank() }?.name
                ?: song.artists
                    .firstOrNull()
                    ?.name
                    .orEmpty()
        return normalizedTrackSignature(song.title, primaryArtist)
    }

    fun normalizedTrackSignature(
        title: String,
        primaryArtist: String,
    ): String {
        val normalizedTitle = normalizeSignatureTitle(title)
        val normalizedArtist = normalizeSignatureArtist(primaryArtist)
        return when {
            normalizedTitle.isEmpty() -> normalizedArtist
            normalizedArtist.isEmpty() -> normalizedTitle
            else -> "$normalizedTitle|$normalizedArtist"
        }
    }

    fun isLowQualityRecommendationNoise(
        song: SongItem,
        userPrefersLiveOrRemix: Boolean = false,
    ): Boolean {
        if (song.isPodcast) return true

        val duration = song.duration
        if (
            duration != null &&
            duration != 0L &&
            (duration < MIN_MUSICAL_DURATION_SECONDS || duration > MAX_MUSICAL_DURATION_SECONDS)
        ) {
            return true
        }

        val foldedNoiseText = searchableNoiseText(song)
        if (foldedNoiseText.isNotEmpty()) {
            if (LOW_QUALITY_NOISE_REGEXES.any { it.containsMatchIn(foldedNoiseText) }) return true
            if (!userPrefersLiveOrRemix && LIVE_NOISE_REGEX.containsMatchIn(foldedNoiseText)) return true
        }
        if (!userPrefersLiveOrRemix && isLiveType(song.musicVideoType)) return true
        return false
    }

    fun inferPlaylistMoodBuckets(playlistName: String): Set<MetrofyMoodBucket> {
        val folded = normalizePlaylistName(playlistName)
        if (folded.isEmpty()) return emptySet()
        val padded = " $folded "
        val matched = mutableSetOf<MetrofyMoodBucket>()
        MOOD_BUCKET_CUES.forEach { (bucket, cues) ->
            if (cues.any { cue -> padded.contains(" $cue ") }) matched += bucket
        }
        return matched
    }

    fun inferPlaylistMoodPeriods(playlistName: String): Set<MetrofyDaylistPeriod> =
        inferPlaylistMoodBuckets(playlistName)
            .flatMapTo(mutableSetOf()) { it.periods }

    fun extractPlaylistVibeTags(playlistName: String): Set<String> {
        val folded = normalizePlaylistName(playlistName)
        if (folded.isEmpty()) return emptySet()
        val padded = " $folded "
        val tags = mutableSetOf<String>()
        inferPlaylistMoodBuckets(playlistName).forEach { tags += it.tag }
        if (padded.contains(" lofi ") || padded.contains(" lo fi ")) tags += "lofi"
        if (padded.contains(" cafe ") || padded.contains(" coffee ") || padded.contains(" desayuno ")) tags += "coffee"
        if (padded.contains(" triste ") || padded.contains(" sad ")) tags += "sad"
        if (padded.contains(" study ") || padded.contains(" reading ") || padded.contains(" leer ")) tags += "study"
        return tags
    }

    private fun normalizeSignatureTitle(title: String): String {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return ""
        var current = trimmed
        repeat(6) {
            val previous = current
            current = TrackMatchScorer.cleanSearchTitle(current)
            current = stripExtraNoiseSuffix(current)
            current = current.replace(TRAILING_SEPARATORS_REGEX, "").replace(NON_WORD_WHITESPACE_REGEX, " ").trim()
            if (current == previous) return@repeat
        }
        val cleaned = current.ifBlank { trimmed }
        return TrackMatchScorer.normalizeFold(cleaned).ifEmpty { TrackMatchScorer.normalizeFold(trimmed) }
    }

    private fun stripExtraNoiseSuffix(value: String): String {
        val match = EXTRA_NOISE_SUFFIX_REGEX.find(value) ?: return value
        val stripped = value.removeRange(match.range)
        return stripped.ifBlank { value }
    }

    private fun normalizeSignatureArtist(artist: String): String {
        val trimmed = artist.trim()
        if (trimmed.isEmpty()) return ""
        return TrackMatchScorer.normalizeFold(TrackMatchScorer.primaryArtist(trimmed))
    }

    private fun searchableNoiseText(song: SongItem): String {
        val parts =
            buildList {
                if (song.title.isNotBlank()) add(song.title)
                val albumName = song.album?.name
                if (!albumName.isNullOrBlank()) add(albumName)
                song.artists.forEach { artist ->
                    if (artist.name.isNotBlank()) add(artist.name)
                }
            }
        if (parts.isEmpty()) return ""
        return TrackMatchScorer.normalizeFold(parts.joinToString(" "))
    }

    private fun normalizePlaylistName(playlistName: String): String {
        val folded = TrackMatchScorer.normalizeFold(playlistName)
        if (folded.isEmpty()) return ""
        return folded.replace(NON_WORD_WHITESPACE_REGEX, " ").trim()
    }
}

fun normalizedTrackSignature(song: SongItem): String = MetrofyTrackQualityFilter.normalizedTrackSignature(song)

fun normalizedTrackSignature(
    title: String,
    primaryArtist: String,
): String = MetrofyTrackQualityFilter.normalizedTrackSignature(title, primaryArtist)

fun isLowQualityRecommendationNoise(
    song: SongItem,
    userPrefersLiveOrRemix: Boolean = false,
): Boolean =
    MetrofyTrackQualityFilter.isLowQualityRecommendationNoise(
        song = song,
        userPrefersLiveOrRemix = userPrefersLiveOrRemix,
    )

fun inferPlaylistMoodBuckets(playlistName: String): Set<MetrofyMoodBucket> =
    MetrofyTrackQualityFilter.inferPlaylistMoodBuckets(playlistName)

fun inferPlaylistMoodPeriods(playlistName: String): Set<MetrofyDaylistPeriod> =
    MetrofyTrackQualityFilter.inferPlaylistMoodPeriods(playlistName)

fun extractPlaylistVibeTags(playlistName: String): Set<String> = MetrofyTrackQualityFilter.extractPlaylistVibeTags(playlistName)
