/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.recommendations

import com.metrolist.shared.model.SongItem

/**
 * High-level mood inferred for the Metrofy Daylist mix.
 *
 * UI layers map each value to localized labels/resources; no user-facing text is embedded here.
 */
enum class MetrofyDaylistMood {
    CHILL_AMBIENT,
    INTROSPECTIVE,
    UPBEAT_ENERGY,
    URBAN_GROOVE,
    INDIE_ALTERNATIVE,
    ELECTRONIC_PULSE,
    CINEMATIC_FOCUS,
    ECLECTIC_MIX,
}

/**
 * Inferred Daylist descriptor for a given listening period.
 *
 * [primaryMood] and [secondaryMood] are typed signals so callers can resolve labels from resources.
 * [matchedPlaylistHint] is a sanitized, truncated playlist name that strongly matched the period, if any.
 */
data class MetrofyDaylistContext(
    val period: MetrofyDaylistPeriod,
    val isWeekend: Boolean,
    val primaryMood: MetrofyDaylistMood,
    val secondaryMood: MetrofyDaylistMood? = null,
    val matchedPlaylistHint: String? = null,
)

private class MoodKeyword(
    phrase: String,
    val weight: Double,
) {
    val paddedNormalizedPhrase: String = " ${normalizeDaylistText(phrase)} "
}

private data class TimeOfDayCues(
    val morning: Boolean = false,
    val afternoon: Boolean = false,
    val evening: Boolean = false,
    val lateNight: Boolean = false,
) {
    val hasAny: Boolean
        get() = morning || afternoon || evening || lateNight

    fun matches(period: MetrofyDaylistPeriod): Boolean =
        when (period) {
            MetrofyDaylistPeriod.MORNING -> morning
            MetrofyDaylistPeriod.AFTERNOON -> afternoon
            MetrofyDaylistPeriod.EVENING -> evening
            MetrofyDaylistPeriod.LATE_NIGHT -> lateNight
        }

    fun moodBonus(mood: MetrofyDaylistMood): Double {
        var bonus = 0.0
        if (morning) {
            bonus +=
                when (mood) {
                    MetrofyDaylistMood.CHILL_AMBIENT -> 0.5
                    MetrofyDaylistMood.UPBEAT_ENERGY -> 1.0
                    MetrofyDaylistMood.CINEMATIC_FOCUS -> 0.4
                    else -> 0.0
                }
        }
        if (afternoon) {
            bonus +=
                when (mood) {
                    MetrofyDaylistMood.UPBEAT_ENERGY -> 1.2
                    MetrofyDaylistMood.URBAN_GROOVE -> 0.6
                    MetrofyDaylistMood.INDIE_ALTERNATIVE -> 0.6
                    MetrofyDaylistMood.ELECTRONIC_PULSE -> 0.3
                    else -> 0.0
                }
        }
        if (evening) {
            bonus +=
                when (mood) {
                    MetrofyDaylistMood.UPBEAT_ENERGY -> 0.9
                    MetrofyDaylistMood.URBAN_GROOVE -> 1.0
                    MetrofyDaylistMood.INDIE_ALTERNATIVE -> 1.0
                    MetrofyDaylistMood.ELECTRONIC_PULSE -> 0.6
                    MetrofyDaylistMood.INTROSPECTIVE -> 0.4
                    MetrofyDaylistMood.CHILL_AMBIENT -> 0.2
                    else -> 0.0
                }
        }
        if (lateNight) {
            bonus +=
                when (mood) {
                    MetrofyDaylistMood.CHILL_AMBIENT -> 2.4
                    MetrofyDaylistMood.INTROSPECTIVE -> 1.2
                    MetrofyDaylistMood.CINEMATIC_FOCUS -> 0.5
                    MetrofyDaylistMood.ELECTRONIC_PULSE -> 0.4
                    else -> 0.0
                }
        }
        return bonus
    }
}

private data class PlaylistSignal(
    val sanitizedName: String?,
    val moodScores: Map<MetrofyDaylistMood, Double>,
    val cues: TimeOfDayCues,
)

private data class HintCandidate(
    val quality: Double,
    val name: String,
)

private const val MAX_PLAYLIST_HINT_LENGTH = 40

private val morningCuePhrases =
    listOf(
        "morning",
        "mornings",
        "mañana",
        "mañanas",
        "amanecer",
        "sunrise",
        "dawn",
        "desayuno",
        "breakfast",
        "brunch",
        "wake up",
        "waking up",
        "early",
        "temprano",
        "temprana",
        "buenos días",
        "good morning",
    ).map(::paddedNormalizedPhrase)

private val afternoonCuePhrases =
    listOf(
        "afternoon",
        "afternoons",
        "tarde",
        "tardes",
        "mediodía",
        "midday",
        "siesta",
        "almuerzo",
        "lunch",
        "sobremesa",
        "buenas tardes",
        "good afternoon",
    ).map(::paddedNormalizedPhrase)

private val eveningCuePhrases =
    listOf(
        "evening",
        "evenings",
        "atardecer",
        "sunset",
        "dusk",
        "anochecer",
        "twilight",
        "crepúsculo",
        "cena",
        "dinner",
        "after work",
        "después del trabajo",
        "tarde noche",
        "good evening",
    ).map(::paddedNormalizedPhrase)

private val lateNightCuePhrases =
    listOf(
        "late night",
        "late nights",
        "latenight",
        "midnight",
        "medianoche",
        "madrugada",
        "madrugadas",
        "insomnia",
        "insomnio",
        "nocturno",
        "nocturna",
        "nocturnos",
        "nocturnas",
        "nocturnal",
        "after hours",
        "afterhours",
        "night owl",
        "night",
        "nights",
        "noche",
        "noches",
        "moon",
        "luna",
        "moonlight",
        "luz de luna",
        "starry",
        "starlight",
        "estrellas",
        "stars",
        "desvelado",
        "desvelada",
        "desvelo",
        "overthinking",
        "good night",
        "buenas noches",
        "all night",
        "toda la noche",
    ).map(::paddedNormalizedPhrase)

private val instrumentalCuePhrases =
    listOf(
        "instrumental",
        "instrumentals",
        "instrumentales",
        "ambient",
        "ambiental",
        "score",
        "ost",
        "soundtrack",
        "banda sonora",
        "piano",
        "classical",
        "clasica",
        "orchestra",
        "orquesta",
        "symphony",
        "sinfonia",
        "acoustic",
        "acustico",
        "acustica",
        "lo fi",
        "lofi",
        "cinematic",
        "cinematografico",
        "meditation",
        "meditacion",
    ).map(::paddedNormalizedPhrase)

private fun paddedNormalizedPhrase(phrase: String): String = " ${normalizeDaylistText(phrase)} "

private fun normalizeDaylistText(value: String): String {
    if (value.isEmpty()) return ""
    val builder = StringBuilder(value.length)
    var pendingSpace = false
    value.forEach { rawChar ->
        when {
            rawChar == '&' -> {
                if (builder.isNotEmpty()) pendingSpace = true
                appendNormalizedWord(builder, "and")
                pendingSpace = true
            }

            rawChar.isLetterOrDigit() -> {
                if (pendingSpace && builder.isNotEmpty()) builder.append(' ')
                pendingSpace = false
                builder.append(foldDaylistChar(rawChar.lowercaseChar()))
            }

            else -> {
                pendingSpace = builder.isNotEmpty()
            }
        }
    }
    return builder.toString()
}

private fun appendNormalizedWord(
    builder: StringBuilder,
    word: String,
) {
    if (builder.isNotEmpty() && builder.last() != ' ') builder.append(' ')
    builder.append(word)
}

private fun foldDaylistChar(char: Char): Char =
    when (char) {
        'á', 'à', 'ä', 'â', 'ã', 'å' -> 'a'
        'é', 'è', 'ë', 'ê' -> 'e'
        'í', 'ì', 'ï', 'î' -> 'i'
        'ó', 'ò', 'ö', 'ô', 'õ' -> 'o'
        'ú', 'ù', 'ü', 'û' -> 'u'
        'ñ' -> 'n'
        'ç' -> 'c'
        'ý', 'ÿ' -> 'y'
        else -> char
    }

private fun timeOfDayCues(normalizedText: String): TimeOfDayCues {
    if (normalizedText.isEmpty()) return TimeOfDayCues()
    val padded = " $normalizedText "
    var morning = morningCuePhrases.any { padded.contains(it) }
    var afternoon = afternoonCuePhrases.any { padded.contains(it) }
    var evening = eveningCuePhrases.any { padded.contains(it) }
    var lateNight = lateNightCuePhrases.any { padded.contains(it) }

    val tokens = normalizedText.split(' ')
    tokens.forEachIndexed { index, token ->
        if (token.isEmpty()) return@forEachIndexed

        val compactClock = parseCompactClockToken(token)
        if (compactClock != null) {
            when (classifyClockHour(compactClock.first, compactClock.second)) {
                MetrofyDaylistPeriod.MORNING -> morning = true
                MetrofyDaylistPeriod.AFTERNOON -> afternoon = true
                MetrofyDaylistPeriod.EVENING -> evening = true
                MetrofyDaylistPeriod.LATE_NIGHT -> lateNight = true
                null -> Unit
            }
            return@forEachIndexed
        }

        val letterClock = parseLetterClockToken(token)
        if (letterClock != null && tokens.getOrNull(index + 1) == "m") {
            when (classifyClockHour(letterClock.first, letterClock.second)) {
                MetrofyDaylistPeriod.MORNING -> morning = true
                MetrofyDaylistPeriod.AFTERNOON -> afternoon = true
                MetrofyDaylistPeriod.EVENING -> evening = true
                MetrofyDaylistPeriod.LATE_NIGHT -> lateNight = true
                null -> Unit
            }
            return@forEachIndexed
        }

        if (token.length in 1..2 && token.all { it.isDigit() }) {
            val hour = token.toIntOrNull() ?: return@forEachIndexed
            if (hour !in 0..23) return@forEachIndexed
            val isPm = findMeridiem(tokens, index + 1) ?: return@forEachIndexed
            when (classifyClockHour(hour, isPm)) {
                MetrofyDaylistPeriod.MORNING -> morning = true
                MetrofyDaylistPeriod.AFTERNOON -> afternoon = true
                MetrofyDaylistPeriod.EVENING -> evening = true
                MetrofyDaylistPeriod.LATE_NIGHT -> lateNight = true
                null -> Unit
            }
        }
    }
    return TimeOfDayCues(
        morning = morning,
        afternoon = afternoon,
        evening = evening,
        lateNight = lateNight,
    )
}

private fun parseCompactClockToken(token: String): Pair<Int, Boolean>? {
    val isAm = token.endsWith("am") && token.length >= 3
    val isPm = !isAm && token.endsWith("pm") && token.length >= 3
    if (!isAm && !isPm) return null
    val hourPart = token.substring(0, token.length - 2)
    if (hourPart.length !in 1..2 || hourPart.any { !it.isDigit() }) return null
    val hour = hourPart.toIntOrNull() ?: return null
    if (hour !in 0..23) return null
    return hour to isPm
}

private fun parseLetterClockToken(token: String): Pair<Int, Boolean>? {
    if (token.length !in 2..3) return null
    val suffix = token.last()
    if (suffix != 'a' && suffix != 'p') return null
    val hourPart = token.dropLast(1)
    if (hourPart.isEmpty() || hourPart.length > 2 || hourPart.any { !it.isDigit() }) return null
    val hour = hourPart.toIntOrNull() ?: return null
    if (hour !in 0..23) return null
    return hour to (suffix == 'p')
}

private fun findMeridiem(
    tokens: List<String>,
    startIndex: Int,
): Boolean? {
    val end = minOf(tokens.size, startIndex + 3)
    var index = startIndex
    while (index < end) {
        val token = tokens[index]
        when {
            token == "am" -> return false
            token == "pm" -> return true
            token == "a" && tokens.getOrNull(index + 1) == "m" -> return false
            token == "p" && tokens.getOrNull(index + 1) == "m" -> return true
            token.length in 1..2 && token.all { it.isDigit() } -> index += 1
            else -> return null
        }
    }
    return null
}

private fun classifyClockHour(
    hour: Int,
    isPm: Boolean,
): MetrofyDaylistPeriod? =
    if (!isPm) {
        when (hour) {
            0, 1, 2, 3, 4, 12 -> MetrofyDaylistPeriod.LATE_NIGHT
            in 5..11 -> MetrofyDaylistPeriod.MORNING
            else -> null
        }
    } else {
        when (hour) {
            in 1..5, 12, in 13..17 -> MetrofyDaylistPeriod.AFTERNOON
            in 6..11, in 18..23 -> MetrofyDaylistPeriod.EVENING
            else -> null
        }
    }

private fun SongItem.daylistMetadataText(): String =
    buildString {
        append(title)
        customTitle?.takeIf { it.isNotBlank() }?.let {
            append(' ')
            append(it)
        }
        canonicalTitle?.takeIf { it.isNotBlank() }?.let {
            append(' ')
            append(it)
        }
        artists.forEach { artist ->
            if (artist.name.isNotBlank()) {
                append(' ')
                append(artist.name)
            }
        }
        canonicalArtists.orEmpty().forEach { artist ->
            if (artist.name.isNotBlank()) {
                append(' ')
                append(artist.name)
            }
        }
        customArtist?.takeIf { it.isNotBlank() }?.let {
            append(' ')
            append(it)
        }
        album?.name?.takeIf { it.isNotBlank() }?.let {
            append(' ')
            append(it)
        }
    }

private fun sanitizePlaylistHint(rawName: String): String? {
    val cleaned =
        buildString(rawName.length) {
            var pendingSpace = false
            rawName.forEach { char ->
                val code = char.code
                val isInvisibleControl =
                    code < 0x20 ||
                        code == 0x7F ||
                        code in 0x200B..0x200F ||
                        code in 0x202A..0x202E ||
                        code in 0x2060..0x2069 ||
                        code == 0xFEFF
                when {
                    isInvisibleControl -> {
                        Unit
                    }

                    char.isWhitespace() -> {
                        if (isNotEmpty()) pendingSpace = true
                    }

                    else -> {
                        if (pendingSpace && isNotEmpty()) append(' ')
                        pendingSpace = false
                        append(char)
                    }
                }
            }
        }
    if (cleaned.isEmpty()) return null
    if (cleaned.length <= MAX_PLAYLIST_HINT_LENGTH) return cleaned

    var cutIndex = MAX_PLAYLIST_HINT_LENGTH
    if (cleaned[cutIndex - 1].isHighSurrogate()) cutIndex -= 1
    val truncated = cleaned.substring(0, cutIndex).trimEnd()
    val lastSpace = truncated.lastIndexOf(' ')
    val trimmed =
        if (lastSpace >= MAX_PLAYLIST_HINT_LENGTH / 2) {
            truncated.substring(0, lastSpace).trimEnd()
        } else {
            truncated
        }
    return trimmed.takeIf { it.isNotBlank() }
}

object MetrofyDaylistDescriptor {
    private const val PRIOR_LEVEL_STEP = 0.05
    private const val PRIOR_SCORE_WEIGHT = 2.5

    private const val MAX_PLAYLIST_MOOD_SCORE = 5.0
    private const val MAX_PLAYLIST_MOOD_TOTAL = 7.0

    private const val SONG_TEXT_KEYWORD_SCALE = 0.26
    private const val SONG_GENRE_KEYWORD_SCALE = 0.55
    private const val SONG_TIME_CUE_SCALE = 0.16
    private const val MAX_SONG_RAW_SCORE = 1.6
    private const val SONG_AGGREGATE_SCALE = 2.8
    private const val MAX_SONG_TEXT_SIGNAL = 3.0
    private const val MAX_SONG_SIGNAL = 4.5

    private const val LONG_TRACK_SECONDS = 300L
    private const val VERY_LONG_TRACK_SECONDS = 420L
    private const val SHORT_TRACK_SECONDS = 180L
    private const val VERY_SHORT_TRACK_SECONDS = 120L

    private const val ECLECTIC_MIN_RAW = 1.2
    private const val MIXED_MIN_TOP_SCORE = 2.0
    private const val MIXED_MIN_SECOND_SCORE = 1.5
    private const val MIXED_MAX_GAP = 0.85
    private const val SECONDARY_MIN_SCORE = 1.6
    private const val SECONDARY_MIN_RAW = 1.2
    private const val SECONDARY_MIN_RATIO = 0.45

    private const val HINT_MIN_MOOD_SCORE = 1.8
    private const val HINT_PERIOD_MIN_MOOD_SCORE = 1.0
    private const val HINT_PERIOD_BONUS = 1.4
    private const val HINT_PRIMARY_BONUS = 0.2

    private val specificMoods =
        MetrofyDaylistMood.entries.filter { it != MetrofyDaylistMood.ECLECTIC_MIX }

    private val moodKeywordWeights: Map<MetrofyDaylistMood, Map<String, Double>> =
        mapOf(
            MetrofyDaylistMood.CHILL_AMBIENT to
                mapOf(
                    "chill" to 2.8,
                    "chillout" to 2.8,
                    "chill out" to 2.8,
                    "ambient" to 3.2,
                    "ambiental" to 2.6,
                    "ambience" to 2.4,
                    "atmospheric" to 2.6,
                    "atmosférico" to 2.6,
                    "atmosférica" to 2.6,
                    "atmósfera" to 2.0,
                    "lo fi" to 3.0,
                    "lofi" to 3.0,
                    "chillhop" to 2.8,
                    "relax" to 2.4,
                    "relaxing" to 2.4,
                    "relajar" to 2.2,
                    "relajarse" to 2.4,
                    "relajación" to 2.2,
                    "relajante" to 2.4,
                    "calm" to 2.2,
                    "calma" to 2.2,
                    "calmado" to 2.2,
                    "calmada" to 2.2,
                    "peaceful" to 2.2,
                    "tranquilo" to 2.2,
                    "tranquila" to 2.2,
                    "tranquilidad" to 2.2,
                    "sereno" to 2.0,
                    "serena" to 2.0,
                    "soothing" to 2.4,
                    "calmante" to 2.2,
                    "cozy" to 2.2,
                    "acogedor" to 2.2,
                    "acogedora" to 2.2,
                    "comfy" to 2.0,
                    "soft" to 1.5,
                    "suave" to 1.4,
                    "gentle" to 1.8,
                    "sleep" to 2.8,
                    "sleepy" to 2.8,
                    "dormir" to 2.6,
                    "sueño" to 2.6,
                    "soñoliento" to 2.4,
                    "reading" to 2.4,
                    "lectura" to 2.4,
                    "leer" to 2.0,
                    "dune" to 2.8,
                    "duna" to 2.4,
                    "space" to 1.8,
                    "espacio" to 1.6,
                    "cosmic" to 1.6,
                    "cosmos" to 1.6,
                    "galaxy" to 1.4,
                    "galaxia" to 1.4,
                    "celestial" to 1.8,
                    "rain" to 2.0,
                    "rainy" to 2.0,
                    "lluvia" to 2.0,
                    "lluvioso" to 2.0,
                    "lluviosa" to 2.0,
                    "brum" to 2.8,
                    "bruma" to 2.8,
                    "brumas" to 2.8,
                    "mist" to 2.4,
                    "misty" to 2.4,
                    "fog" to 2.2,
                    "foggy" to 2.4,
                    "neblina" to 2.4,
                    "niebla" to 2.4,
                    "haze" to 1.8,
                    "hazy" to 2.0,
                    "winter" to 2.0,
                    "invierno" to 2.0,
                    "invernal" to 2.0,
                    "snow" to 1.8,
                    "nieve" to 1.8,
                    "breeze" to 2.0,
                    "brisa" to 2.0,
                    "ocean" to 1.6,
                    "océano" to 1.6,
                    "waves" to 1.8,
                    "olas" to 1.6,
                    "spa" to 2.0,
                    "meditation" to 2.0,
                    "meditación" to 2.0,
                    "mindfulness" to 2.0,
                    "yoga" to 1.8,
                    "breathe" to 1.6,
                    "downtempo" to 2.0,
                    "trip hop" to 2.0,
                    "dreamy" to 2.0,
                    "ethereal" to 2.0,
                    "etéreo" to 2.0,
                    "etérea" to 2.0,
                    "coffee" to 1.6,
                    "café" to 1.4,
                    "sunset" to 1.6,
                    "atardecer" to 1.4,
                    "background" to 1.6,
                ),
            MetrofyDaylistMood.INTROSPECTIVE to
                mapOf(
                    "sad" to 3.0,
                    "sadness" to 2.8,
                    "triste" to 3.0,
                    "tristeza" to 3.0,
                    "tristes" to 2.8,
                    "melancholy" to 3.0,
                    "melancholic" to 3.0,
                    "melancolía" to 3.0,
                    "melancólico" to 3.0,
                    "melancólica" to 3.0,
                    "nostalgia" to 2.8,
                    "nostalgic" to 2.8,
                    "nostálgico" to 2.8,
                    "nostálgica" to 2.8,
                    "recuerdos" to 2.4,
                    "memories" to 2.4,
                    "reflective" to 2.8,
                    "reflexionar" to 3.0,
                    "reflexión" to 2.8,
                    "reflection" to 2.6,
                    "introspective" to 3.0,
                    "introspección" to 3.0,
                    "introspection" to 3.0,
                    "overthinking" to 2.4,
                    "thoughtful" to 2.4,
                    "pensar" to 2.0,
                    "acoustic" to 2.4,
                    "acústico" to 2.4,
                    "acústica" to 2.4,
                    "unplugged" to 2.2,
                    "ballad" to 2.4,
                    "ballads" to 2.4,
                    "balada" to 2.4,
                    "baladas" to 2.4,
                    "slow" to 1.4,
                    "heartbreak" to 3.0,
                    "heartbroken" to 3.0,
                    "desamor" to 3.0,
                    "corazón roto" to 3.0,
                    "llorar" to 2.8,
                    "cry" to 2.4,
                    "crying" to 2.8,
                    "tears" to 2.4,
                    "lágrimas" to 2.4,
                    "lonely" to 2.8,
                    "loneliness" to 2.8,
                    "soledad" to 2.8,
                    "alone" to 2.0,
                    "solitude" to 2.8,
                    "feelings" to 2.0,
                    "sentimientos" to 2.0,
                    "sentimental" to 2.0,
                    "emotional" to 2.2,
                    "emocional" to 2.2,
                    "emotivo" to 2.0,
                    "emotiva" to 2.0,
                    "vulnerable" to 2.0,
                    "soul" to 1.6,
                    "alma" to 1.4,
                    "broken" to 1.4,
                    "piano" to 1.6,
                    "folk" to 1.8,
                    "singer songwriter" to 2.2,
                    "cantautor" to 2.4,
                    "cantautora" to 2.4,
                    "cantautores" to 2.4,
                    "lost" to 1.4,
                    "perdido" to 1.6,
                    "perdida" to 1.6,
                    "regret" to 2.4,
                    "arrepentimiento" to 2.4,
                    "goodbye" to 1.6,
                    "adiós" to 1.4,
                    "wistful" to 2.8,
                    "yearning" to 2.6,
                    "longing" to 2.6,
                    "anhelo" to 2.4,
                ),
            MetrofyDaylistMood.UPBEAT_ENERGY to
                mapOf(
                    "workout" to 3.2,
                    "work out" to 2.8,
                    "gym" to 3.2,
                    "gimnasio" to 3.0,
                    "entrenamiento" to 3.0,
                    "entrenar" to 2.8,
                    "ejercicio" to 2.8,
                    "cardio" to 3.0,
                    "running" to 2.8,
                    "correr" to 2.6,
                    "sprint" to 2.6,
                    "crossfit" to 3.0,
                    "hiit" to 2.8,
                    "fitness" to 2.8,
                    "power" to 1.8,
                    "pump" to 1.8,
                    "motivation" to 2.4,
                    "motivación" to 2.4,
                    "motivational" to 2.4,
                    "motivador" to 2.4,
                    "motivadora" to 2.4,
                    "energía" to 2.4,
                    "energy" to 2.2,
                    "energetic" to 2.4,
                    "enérgico" to 2.4,
                    "enérgica" to 2.4,
                    "intenso" to 2.0,
                    "intensa" to 2.0,
                    "intense" to 2.0,
                    "upbeat" to 2.8,
                    "alegre" to 2.2,
                    "feliz" to 2.0,
                    "happy" to 2.0,
                    "happiness" to 2.0,
                    "buen rollo" to 2.4,
                    "good vibes" to 2.2,
                    "buenas vibras" to 2.2,
                    "positive" to 1.8,
                    "positivo" to 1.8,
                    "positiva" to 1.8,
                    "party" to 2.8,
                    "fiesta" to 2.6,
                    "fiestas" to 2.4,
                    "celebration" to 2.4,
                    "celebración" to 2.4,
                    "celebrate" to 2.2,
                    "celebrar" to 2.2,
                    "dance" to 2.0,
                    "dancing" to 2.0,
                    "bailar" to 2.2,
                    "baile" to 2.0,
                    "bailable" to 2.4,
                    "discoteca" to 2.4,
                    "karaoke" to 1.8,
                    "drive" to 2.4,
                    "driving" to 2.6,
                    "coche" to 2.6,
                    "car" to 2.0,
                    "carretera" to 2.2,
                    "road trip" to 2.2,
                    "conducir" to 2.4,
                    "viaje" to 1.6,
                    "summer" to 2.2,
                    "verano" to 2.2,
                    "sun" to 1.6,
                    "sunny" to 2.0,
                    "soleado" to 2.0,
                    "soleada" to 2.0,
                    "beach" to 2.0,
                    "playa" to 2.0,
                    "pool" to 1.6,
                    "piscina" to 1.6,
                    "vacation" to 2.0,
                    "vacaciones" to 2.0,
                    "holiday" to 1.8,
                    "hype" to 2.8,
                    "fast" to 1.8,
                    "rápido" to 1.8,
                    "rápida" to 1.8,
                    "speed" to 1.8,
                    "adrenaline" to 2.2,
                    "adrenalina" to 2.2,
                    "rush" to 2.0,
                    "turbo" to 2.0,
                    "banger" to 2.4,
                    "anthem" to 2.0,
                    "himno" to 2.0,
                    "punk" to 1.6,
                    "friday" to 1.6,
                    "viernes" to 1.6,
                    "salsa" to 1.4,
                    "cumbia" to 1.4,
                ),
            MetrofyDaylistMood.URBAN_GROOVE to
                mapOf(
                    "hip hop" to 3.2,
                    "rap" to 3.2,
                    "rapero" to 2.6,
                    "rapera" to 2.6,
                    "rapper" to 2.4,
                    "trap" to 3.2,
                    "trapero" to 2.8,
                    "trapera" to 2.8,
                    "drill" to 2.8,
                    "grime" to 2.4,
                    "boom bap" to 3.0,
                    "boombap" to 3.0,
                    "old school" to 2.4,
                    "oldschool" to 2.4,
                    "freestyle" to 2.2,
                    "flow" to 1.8,
                    "reggaetón" to 3.2,
                    "reguetón" to 3.2,
                    "regeton" to 3.2,
                    "perreo" to 3.0,
                    "perrear" to 2.8,
                    "dembow" to 3.0,
                    "r&b" to 3.0,
                    "rnb" to 3.0,
                    "rhythm and blues" to 3.0,
                    "ritmo y blues" to 2.8,
                    "soul" to 1.6,
                    "urban" to 2.8,
                    "urbano" to 2.8,
                    "urbana" to 2.8,
                    "street" to 1.8,
                    "calle" to 1.8,
                    "callejero" to 2.0,
                    "callejera" to 2.0,
                    "barrio" to 2.0,
                    "latin" to 1.6,
                    "latino" to 1.6,
                    "latina" to 1.6,
                    "salsa" to 1.6,
                    "cumbia" to 1.8,
                    "reggae" to 2.0,
                    "dancehall" to 2.4,
                    "afrobeat" to 2.0,
                    "afrobeats" to 2.2,
                    "moombahton" to 2.4,
                    "groove" to 2.4,
                    "funky" to 2.2,
                    "funk" to 2.4,
                    "bass" to 1.8,
                    "808" to 2.0,
                    "fiesta" to 1.6,
                    "party" to 1.2,
                    "club" to 1.4,
                    "coche" to 1.2,
                    "swag" to 2.0,
                    "hustle" to 2.0,
                    "phonk" to 2.4,
                    "memphis" to 2.4,
                ),
            MetrofyDaylistMood.INDIE_ALTERNATIVE to
                mapOf(
                    "indie" to 3.2,
                    "alternative" to 2.8,
                    "alternativo" to 2.8,
                    "alternativa" to 2.8,
                    "rock" to 2.6,
                    "rockero" to 2.2,
                    "rockera" to 2.2,
                    "punk" to 2.0,
                    "garage" to 2.2,
                    "garaje" to 2.0,
                    "grunge" to 2.8,
                    "shoegaze" to 3.0,
                    "post punk" to 2.8,
                    "new wave" to 2.6,
                    "nueva ola" to 2.4,
                    "synthpop" to 2.8,
                    "synth pop" to 2.8,
                    "electropop" to 2.2,
                    "dream pop" to 2.8,
                    "dreampop" to 2.8,
                    "bedroom pop" to 2.8,
                    "twee" to 2.4,
                    "jangle" to 2.8,
                    "power pop" to 2.2,
                    "psychedelic" to 2.8,
                    "psicodélico" to 2.8,
                    "psicodélica" to 2.8,
                    "psicodelia" to 2.8,
                    "psychedelia" to 2.8,
                    "stoner" to 2.4,
                    "folk" to 2.0,
                    "americana" to 2.0,
                    "alt country" to 2.2,
                    "guitar" to 1.6,
                    "guitars" to 1.6,
                    "guitarra" to 1.6,
                    "guitarras" to 1.6,
                    "hipster" to 2.4,
                    "boho" to 2.0,
                    "bohemio" to 2.0,
                    "bohemia" to 1.8,
                    "cassette" to 2.0,
                    "vinyl" to 2.0,
                    "vinilo" to 2.0,
                ),
            MetrofyDaylistMood.ELECTRONIC_PULSE to
                mapOf(
                    "electronic" to 3.2,
                    "electronica" to 3.0,
                    "electrónico" to 3.0,
                    "electro" to 2.8,
                    "electropop" to 2.6,
                    "edm" to 3.2,
                    "house" to 3.0,
                    "techno" to 3.2,
                    "trance" to 3.0,
                    "hardstyle" to 3.0,
                    "dubstep" to 3.0,
                    "drum and bass" to 3.2,
                    "dnb" to 3.0,
                    "d&b" to 3.0,
                    "jungle" to 2.4,
                    "breakbeat" to 2.8,
                    "uk garage" to 2.8,
                    "future bass" to 2.8,
                    "synthwave" to 3.2,
                    "retrowave" to 3.0,
                    "vaporwave" to 3.0,
                    "cyberpunk" to 2.6,
                    "darkwave" to 2.6,
                    "idm" to 2.8,
                    "glitch" to 2.6,
                    "club" to 2.2,
                    "rave" to 2.8,
                    "nightclub" to 2.6,
                    "discoteca" to 2.0,
                    "afterparty" to 2.2,
                    "after party" to 2.2,
                    "dj" to 2.2,
                    "remix" to 1.8,
                    "mashup" to 2.0,
                    "pulse" to 1.8,
                    "bass" to 2.0,
                    "beats" to 1.8,
                    "synth" to 2.2,
                    "synthesizer" to 2.2,
                    "sintetizador" to 2.2,
                    "neon" to 2.2,
                    "digital" to 1.2,
                    "modular" to 1.8,
                    "downtempo" to 1.8,
                    "trip hop" to 2.2,
                    "cyber" to 1.8,
                    "fiesta" to 1.4,
                    "party" to 1.2,
                    "dance" to 1.6,
                ),
            MetrofyDaylistMood.CINEMATIC_FOCUS to
                mapOf(
                    "cinematic" to 3.2,
                    "cinematográfico" to 3.0,
                    "cinematográfica" to 3.0,
                    "cine" to 2.6,
                    "movie" to 2.4,
                    "movies" to 2.4,
                    "película" to 2.6,
                    "películas" to 2.6,
                    "film" to 2.4,
                    "films" to 2.4,
                    "soundtrack" to 3.2,
                    "soundtracks" to 3.2,
                    "banda sonora" to 3.2,
                    "bandas sonoras" to 3.2,
                    "ost" to 3.2,
                    "score" to 2.6,
                    "orchestra" to 2.8,
                    "orchestral" to 3.0,
                    "orquesta" to 2.8,
                    "sinfónica" to 2.8,
                    "sinfónico" to 2.8,
                    "symphony" to 2.8,
                    "sinfonía" to 2.8,
                    "philharmonic" to 2.6,
                    "filarmónica" to 2.6,
                    "strings" to 2.2,
                    "cuerdas" to 2.2,
                    "violin" to 2.4,
                    "violines" to 2.4,
                    "cello" to 2.4,
                    "chelo" to 2.4,
                    "violonchelo" to 2.6,
                    "harp" to 2.0,
                    "arpa" to 2.0,
                    "brass" to 1.8,
                    "classical" to 3.0,
                    "clásica" to 2.6,
                    "clásico" to 2.2,
                    "clásicas" to 2.6,
                    "baroque" to 2.8,
                    "barroco" to 2.8,
                    "concerto" to 2.6,
                    "sonata" to 2.8,
                    "opera" to 2.4,
                    "ballet" to 2.4,
                    "piano" to 3.0,
                    "pianoforte" to 3.0,
                    "instrumental" to 2.8,
                    "instrumentales" to 2.8,
                    "instrumentals" to 2.8,
                    "focus" to 2.8,
                    "focused" to 2.4,
                    "concentración" to 2.8,
                    "concentrarse" to 2.8,
                    "concentrar" to 2.6,
                    "study" to 3.0,
                    "studying" to 3.0,
                    "estudiar" to 3.0,
                    "estudio" to 2.4,
                    "estudios" to 2.2,
                    "homework" to 2.6,
                    "deberes" to 2.4,
                    "tarea" to 2.0,
                    "tareas" to 2.0,
                    "productivity" to 2.4,
                    "productive" to 2.2,
                    "productivo" to 2.2,
                    "productiva" to 2.2,
                    "deep work" to 2.4,
                    "flow state" to 2.4,
                    "epic" to 2.4,
                    "épico" to 2.2,
                    "épica" to 2.2,
                    "trailer" to 2.6,
                    "saga" to 2.4,
                    "fantasy" to 2.2,
                    "fantasía" to 2.0,
                    "anime" to 1.8,
                    "video game" to 2.2,
                    "videogame" to 2.2,
                    "videojuegos" to 2.2,
                    "gaming" to 1.8,
                    "gamer" to 1.8,
                    "medieval" to 2.0,
                    "dune" to 1.2,
                ),
            MetrofyDaylistMood.ECLECTIC_MIX to
                mapOf(
                    "eclectic" to 3.0,
                    "ecléctico" to 3.0,
                    "ecléctica" to 3.0,
                    "eclecticismo" to 2.6,
                    "mixtape" to 2.6,
                    "mix" to 2.2,
                    "mixes" to 2.0,
                    "mixed" to 2.0,
                    "random" to 2.2,
                    "aleatorio" to 2.2,
                    "aleatoria" to 2.2,
                    "variado" to 2.2,
                    "variada" to 2.2,
                    "variety" to 2.0,
                    "diverse" to 2.0,
                    "diverso" to 2.0,
                    "diversa" to 2.0,
                    "everything" to 1.8,
                    "de todo" to 2.0,
                    "multigénero" to 2.4,
                    "multi género" to 2.4,
                    "fusión" to 2.0,
                    "assorted" to 2.0,
                    "potpourri" to 1.8,
                    "hodgepodge" to 2.0,
                    "basic" to 2.2,
                    "básico" to 2.0,
                    "básica" to 2.0,
                    "basics" to 2.0,
                    "for you" to 2.0,
                    "para ti" to 2.0,
                    "discover" to 1.6,
                    "descubrir" to 1.6,
                    "daily" to 1.4,
                    "diario" to 1.2,
                    "everyday" to 1.4,
                    "throwback" to 1.8,
                    "throwbacks" to 1.8,
                ),
        )

    private val moodKeywords: Map<MetrofyDaylistMood, List<MoodKeyword>> =
        moodKeywordWeights.mapValues { (_, weights) ->
            weights.map { (phrase, weight) -> MoodKeyword(phrase, weight) }
        }

    /**
     * Infers a typed Daylist mood, optional strong secondary mood, and a sanitized playlist hint.
     *
     * Playlist names and song metadata are matched against English and Spanish vibe keywords.
     * Song duration cues gently favor long tracks for cinematic/chill moods and short tracks for
     * upbeat/urban moods. The time-of-day prior only shifts close scores, while conflicting strong
     * signals fall back to [MetrofyDaylistMood.ECLECTIC_MIX].
     */
    fun inferMood(
        period: MetrofyDaylistPeriod,
        isWeekend: Boolean,
        playlistNames: Collection<String>,
        songs: List<SongItem>,
    ): MetrofyDaylistContext {
        val playlistSignals = analyzePlaylists(playlistNames)
        val rawScores = MetrofyDaylistMood.entries.associateWith { 0.0 }.toMutableMap()

        playlistSignals.values.forEach { signal ->
            MetrofyDaylistMood.entries.forEach { mood ->
                rawScores[mood] = (rawScores[mood] ?: 0.0) + (signal.moodScores[mood] ?: 0.0)
            }
        }
        MetrofyDaylistMood.entries.forEach { mood ->
            rawScores[mood] = minOf(rawScores.getValue(mood), MAX_PLAYLIST_MOOD_TOTAL)
        }

        songSignalScores(songs).forEach { (mood, score) ->
            rawScores[mood] = (rawScores[mood] ?: 0.0) + score
        }

        val adjustedScores = rawScores.toMutableMap()
        MetrofyDaylistMood.entries.forEach { mood ->
            val prior = computeTimeOfDayPrior(mood, period, isWeekend)
            adjustedScores[mood] = adjustedScores.getValue(mood) + (prior - 1.0) * PRIOR_SCORE_WEIGHT
        }

        val specificRanking =
            specificMoods.sortedWith(
                compareByDescending<MetrofyDaylistMood> { adjustedScores.getValue(it) }
                    .thenBy { it.ordinal },
            )
        val topSpecific = specificRanking.first()
        val secondSpecific = specificRanking[1]
        val topSpecificScore = adjustedScores.getValue(topSpecific)
        val secondSpecificScore = adjustedScores.getValue(secondSpecific)
        val eclecticRaw = rawScores.getValue(MetrofyDaylistMood.ECLECTIC_MIX)
        val eclecticScore = adjustedScores.getValue(MetrofyDaylistMood.ECLECTIC_MIX)

        val mixedSignals =
            topSpecificScore >= MIXED_MIN_TOP_SCORE &&
                secondSpecificScore >= MIXED_MIN_SECOND_SCORE &&
                topSpecificScore - secondSpecificScore < MIXED_MAX_GAP
        val explicitEclectic =
            eclecticRaw >= ECLECTIC_MIN_RAW && eclecticScore >= topSpecificScore

        val primaryMood =
            if (mixedSignals || explicitEclectic) {
                MetrofyDaylistMood.ECLECTIC_MIX
            } else {
                topSpecific
            }

        val secondaryMood =
            selectSecondaryMood(
                primaryMood = primaryMood,
                topSpecific = topSpecific,
                secondSpecific = secondSpecific,
                rawScores = rawScores,
                adjustedScores = adjustedScores,
            )

        val matchedPlaylistHint =
            selectMatchedPlaylistHint(
                signals = playlistSignals.values,
                primaryMood = primaryMood,
                secondaryMood = secondaryMood,
                period = period,
                isWeekend = isWeekend,
            )

        return MetrofyDaylistContext(
            period = period,
            isWeekend = isWeekend,
            primaryMood = primaryMood,
            secondaryMood = secondaryMood,
            matchedPlaylistHint = matchedPlaylistHint,
        )
    }

    /**
     * Returns a gentle multiplicative time-of-day/weekend prior centered at 1.0.
     *
     * Values stay close to 1.0 (roughly 0.92 to 1.10). Callers can multiply candidate scores by it
     * or use `(prior - 1.0)` as a small additive tie-break that matches [inferMood].
     */
    fun computeTimeOfDayPrior(
        mood: MetrofyDaylistMood,
        period: MetrofyDaylistPeriod,
        isWeekend: Boolean,
    ): Double {
        val level =
            when (period) {
                MetrofyDaylistPeriod.MORNING -> {
                    if (isWeekend) {
                        when (mood) {
                            MetrofyDaylistMood.CHILL_AMBIENT -> 2.0
                            MetrofyDaylistMood.INTROSPECTIVE -> 0.5
                            MetrofyDaylistMood.UPBEAT_ENERGY -> 1.2
                            MetrofyDaylistMood.URBAN_GROOVE -> -0.5
                            MetrofyDaylistMood.INDIE_ALTERNATIVE -> 1.0
                            MetrofyDaylistMood.ELECTRONIC_PULSE -> -0.5
                            MetrofyDaylistMood.CINEMATIC_FOCUS -> 0.0
                            MetrofyDaylistMood.ECLECTIC_MIX -> 0.0
                        }
                    } else {
                        when (mood) {
                            MetrofyDaylistMood.CHILL_AMBIENT -> -0.5
                            MetrofyDaylistMood.INTROSPECTIVE -> -1.0
                            MetrofyDaylistMood.UPBEAT_ENERGY -> 2.0
                            MetrofyDaylistMood.URBAN_GROOVE -> 0.5
                            MetrofyDaylistMood.INDIE_ALTERNATIVE -> 0.0
                            MetrofyDaylistMood.ELECTRONIC_PULSE -> 0.0
                            MetrofyDaylistMood.CINEMATIC_FOCUS -> 1.0
                            MetrofyDaylistMood.ECLECTIC_MIX -> 0.0
                        }
                    }
                }

                MetrofyDaylistPeriod.AFTERNOON -> {
                    if (isWeekend) {
                        when (mood) {
                            MetrofyDaylistMood.CHILL_AMBIENT -> 0.0
                            MetrofyDaylistMood.INTROSPECTIVE -> 0.0
                            MetrofyDaylistMood.UPBEAT_ENERGY -> 2.0
                            MetrofyDaylistMood.URBAN_GROOVE -> 1.2
                            MetrofyDaylistMood.INDIE_ALTERNATIVE -> 1.5
                            MetrofyDaylistMood.ELECTRONIC_PULSE -> 1.0
                            MetrofyDaylistMood.CINEMATIC_FOCUS -> 0.0
                            MetrofyDaylistMood.ECLECTIC_MIX -> 0.0
                        }
                    } else {
                        when (mood) {
                            MetrofyDaylistMood.CHILL_AMBIENT -> -1.0
                            MetrofyDaylistMood.INTROSPECTIVE -> -1.0
                            MetrofyDaylistMood.UPBEAT_ENERGY -> 2.0
                            MetrofyDaylistMood.URBAN_GROOVE -> 1.2
                            MetrofyDaylistMood.INDIE_ALTERNATIVE -> 1.0
                            MetrofyDaylistMood.ELECTRONIC_PULSE -> 0.5
                            MetrofyDaylistMood.CINEMATIC_FOCUS -> 0.0
                            MetrofyDaylistMood.ECLECTIC_MIX -> 0.0
                        }
                    }
                }

                MetrofyDaylistPeriod.EVENING -> {
                    if (isWeekend) {
                        when (mood) {
                            MetrofyDaylistMood.CHILL_AMBIENT -> 0.0
                            MetrofyDaylistMood.INTROSPECTIVE -> 0.0
                            MetrofyDaylistMood.UPBEAT_ENERGY -> 2.0
                            MetrofyDaylistMood.URBAN_GROOVE -> 1.5
                            MetrofyDaylistMood.INDIE_ALTERNATIVE -> 1.2
                            MetrofyDaylistMood.ELECTRONIC_PULSE -> 1.2
                            MetrofyDaylistMood.CINEMATIC_FOCUS -> 0.0
                            MetrofyDaylistMood.ECLECTIC_MIX -> 0.0
                        }
                    } else {
                        when (mood) {
                            MetrofyDaylistMood.CHILL_AMBIENT -> 0.0
                            MetrofyDaylistMood.INTROSPECTIVE -> 0.0
                            MetrofyDaylistMood.UPBEAT_ENERGY -> 1.0
                            MetrofyDaylistMood.URBAN_GROOVE -> 1.5
                            MetrofyDaylistMood.INDIE_ALTERNATIVE -> 2.0
                            MetrofyDaylistMood.ELECTRONIC_PULSE -> 1.0
                            MetrofyDaylistMood.CINEMATIC_FOCUS -> 0.0
                            MetrofyDaylistMood.ECLECTIC_MIX -> 0.0
                        }
                    }
                }

                MetrofyDaylistPeriod.LATE_NIGHT -> {
                    if (isWeekend) {
                        when (mood) {
                            MetrofyDaylistMood.CHILL_AMBIENT -> 1.8
                            MetrofyDaylistMood.INTROSPECTIVE -> 1.5
                            MetrofyDaylistMood.UPBEAT_ENERGY -> -0.5
                            MetrofyDaylistMood.URBAN_GROOVE -> 0.0
                            MetrofyDaylistMood.INDIE_ALTERNATIVE -> 0.2
                            MetrofyDaylistMood.ELECTRONIC_PULSE -> 1.0
                            MetrofyDaylistMood.CINEMATIC_FOCUS -> 0.6
                            MetrofyDaylistMood.ECLECTIC_MIX -> 0.0
                        }
                    } else {
                        when (mood) {
                            MetrofyDaylistMood.CHILL_AMBIENT -> 2.0
                            MetrofyDaylistMood.INTROSPECTIVE -> 1.6
                            MetrofyDaylistMood.UPBEAT_ENERGY -> -1.5
                            MetrofyDaylistMood.URBAN_GROOVE -> -1.5
                            MetrofyDaylistMood.INDIE_ALTERNATIVE -> 0.0
                            MetrofyDaylistMood.ELECTRONIC_PULSE -> 0.2
                            MetrofyDaylistMood.CINEMATIC_FOCUS -> 0.8
                            MetrofyDaylistMood.ECLECTIC_MIX -> 0.0
                        }
                    }
                }
            }
        return 1.0 + level * PRIOR_LEVEL_STEP
    }

    private fun analyzePlaylists(playlistNames: Collection<String>): Map<String, PlaylistSignal> {
        val signals = LinkedHashMap<String, PlaylistSignal>()
        playlistNames.forEach { rawName ->
            val normalizedName = normalizeDaylistText(rawName)
            if (normalizedName.isEmpty() || normalizedName in signals) return@forEach
            val paddedName = " $normalizedName "
            val cues = timeOfDayCues(normalizedName)
            val moodScores =
                MetrofyDaylistMood.entries.associateWith { mood ->
                    val keywordScore = keywordScoreForMood(mood, paddedName)
                    val cueScore = cues.moodBonus(mood)
                    minOf(MAX_PLAYLIST_MOOD_SCORE, keywordScore + cueScore)
                }
            signals[normalizedName] =
                PlaylistSignal(
                    sanitizedName = sanitizePlaylistHint(rawName),
                    moodScores = moodScores,
                    cues = cues,
                )
        }
        return signals
    }

    private fun keywordScoreForMood(
        mood: MetrofyDaylistMood,
        paddedNormalizedText: String,
    ): Double =
        moodKeywords[mood].orEmpty().sumOf { keyword ->
            if (paddedNormalizedText.contains(keyword.paddedNormalizedPhrase)) keyword.weight else 0.0
        }

    private fun songSignalScores(songs: List<SongItem>): Map<MetrofyDaylistMood, Double> {
        val result = MetrofyDaylistMood.entries.associateWith { 0.0 }.toMutableMap()
        if (songs.isEmpty()) return result

        val metadataTotals = MetrofyDaylistMood.entries.associateWith { 0.0 }.toMutableMap()
        var timedCount = 0
        var longCount = 0
        var veryLongCount = 0
        var longInstrumentalCount = 0
        var shortCount = 0
        var veryShortCount = 0

        songs.forEach { song ->
            val metadataNormalized = normalizeDaylistText(song.daylistMetadataText())
            val metadataPadded = " $metadataNormalized "
            val genreNormalized = normalizeDaylistText(song.genre.orEmpty())
            val genrePadded = " $genreNormalized "
            val cues = timeOfDayCues(metadataNormalized)

            specificMoods.forEach { mood ->
                val textScore = keywordScoreForMood(mood, metadataPadded) * SONG_TEXT_KEYWORD_SCALE
                val genreScore =
                    if (genreNormalized.isNotEmpty()) {
                        keywordScoreForMood(mood, genrePadded) * SONG_GENRE_KEYWORD_SCALE
                    } else {
                        0.0
                    }
                val cueScore = cues.moodBonus(mood) * SONG_TIME_CUE_SCALE
                metadataTotals[mood] =
                    metadataTotals.getValue(mood) +
                    minOf(MAX_SONG_RAW_SCORE, textScore + genreScore + cueScore)
            }

            // SongItem.duration is stored in seconds.
            val durationSeconds = song.duration?.takeIf { it > 0L } ?: return@forEach
            timedCount += 1
            if (durationSeconds >= LONG_TRACK_SECONDS) {
                longCount += 1
                if (durationSeconds >= VERY_LONG_TRACK_SECONDS) {
                    veryLongCount += 1
                }
                val instrumentalText = " $metadataNormalized $genreNormalized "
                if (instrumentalCuePhrases.any { instrumentalText.contains(it) }) {
                    longInstrumentalCount += 1
                }
            }
            if (durationSeconds <= SHORT_TRACK_SECONDS) {
                shortCount += 1
                if (durationSeconds <= VERY_SHORT_TRACK_SECONDS) {
                    veryShortCount += 1
                }
            }
        }

        val songCount = songs.size.toDouble()
        specificMoods.forEach { mood ->
            result[mood] =
                minOf(
                    MAX_SONG_TEXT_SIGNAL,
                    metadataTotals.getValue(mood) / songCount * SONG_AGGREGATE_SCALE,
                )
        }

        if (timedCount > 0) {
            val total = timedCount.toDouble()
            val confidence = minOf(1.0, timedCount / 2.0)
            val longRatio = longCount / total
            val veryLongRatio = veryLongCount / total
            val longInstrumentalRatio = longInstrumentalCount / total
            val shortRatio = shortCount / total
            val veryShortRatio = veryShortCount / total

            result[MetrofyDaylistMood.CINEMATIC_FOCUS] =
                result.getValue(MetrofyDaylistMood.CINEMATIC_FOCUS) +
                (longRatio * 1.8 + veryLongRatio * 0.4 + longInstrumentalRatio * 0.8) * confidence
            result[MetrofyDaylistMood.CHILL_AMBIENT] =
                result.getValue(MetrofyDaylistMood.CHILL_AMBIENT) +
                (longRatio * 1.0 + longInstrumentalRatio * 0.4) * confidence
            result[MetrofyDaylistMood.INTROSPECTIVE] =
                result.getValue(MetrofyDaylistMood.INTROSPECTIVE) +
                longRatio * 0.45 * confidence
            result[MetrofyDaylistMood.URBAN_GROOVE] =
                result.getValue(MetrofyDaylistMood.URBAN_GROOVE) +
                (shortRatio * 1.25 + veryShortRatio * 0.35) * confidence
            result[MetrofyDaylistMood.UPBEAT_ENERGY] =
                result.getValue(MetrofyDaylistMood.UPBEAT_ENERGY) +
                (shortRatio * 1.15 + veryShortRatio * 0.25) * confidence
            result[MetrofyDaylistMood.ELECTRONIC_PULSE] =
                result.getValue(MetrofyDaylistMood.ELECTRONIC_PULSE) +
                shortRatio * 0.35 * confidence
        }

        specificMoods.forEach { mood ->
            result[mood] = minOf(MAX_SONG_SIGNAL, result.getValue(mood))
        }
        return result
    }

    private fun selectSecondaryMood(
        primaryMood: MetrofyDaylistMood,
        topSpecific: MetrofyDaylistMood,
        secondSpecific: MetrofyDaylistMood,
        rawScores: Map<MetrofyDaylistMood, Double>,
        adjustedScores: Map<MetrofyDaylistMood, Double>,
    ): MetrofyDaylistMood? {
        if (primaryMood == MetrofyDaylistMood.ECLECTIC_MIX) {
            val candidateAdjusted = adjustedScores.getValue(topSpecific)
            val candidateRaw = rawScores.getValue(topSpecific)
            return topSpecific.takeIf { candidateAdjusted >= SECONDARY_MIN_SCORE && candidateRaw >= SECONDARY_MIN_RAW }
        }

        val candidate = if (topSpecific == primaryMood) secondSpecific else topSpecific
        val candidateAdjusted = adjustedScores.getValue(candidate)
        val candidateRaw = rawScores.getValue(candidate)
        val primaryAdjusted = adjustedScores.getValue(primaryMood)
        val isStrong = candidateAdjusted >= SECONDARY_MIN_SCORE && candidateRaw >= SECONDARY_MIN_RAW
        val isComparable = candidateAdjusted >= primaryAdjusted * SECONDARY_MIN_RATIO
        return candidate.takeIf { isStrong && isComparable }
    }

    private fun selectMatchedPlaylistHint(
        signals: Collection<PlaylistSignal>,
        primaryMood: MetrofyDaylistMood,
        secondaryMood: MetrofyDaylistMood?,
        period: MetrofyDaylistPeriod,
        isWeekend: Boolean,
    ): String? {
        if (signals.isEmpty()) return null
        val alignedMoods = listOfNotNull(primaryMood, secondaryMood)
        val candidates = mutableListOf<HintCandidate>()

        signals.forEach { signal ->
            val sanitized = signal.sanitizedName ?: return@forEach
            val cues = signal.cues
            val periodMatched = cues.matches(period)
            if (cues.hasAny && !periodMatched) return@forEach

            val alignedMood =
                alignedMoods.maxByOrNull { mood -> signal.moodScores[mood] ?: 0.0 }
                    ?: return@forEach
            val alignedScore = signal.moodScores[alignedMood] ?: 0.0
            val topMoodScore = signal.moodScores.values.maxOrNull() ?: 0.0
            if (alignedScore + 0.25 < topMoodScore) return@forEach

            val strongMoodMatch = alignedScore >= HINT_MIN_MOOD_SCORE
            val periodMatch = periodMatched && alignedScore >= HINT_PERIOD_MIN_MOOD_SCORE
            if (!strongMoodMatch && !periodMatch) return@forEach

            val prior = computeTimeOfDayPrior(alignedMood, period, isWeekend)
            val quality =
                alignedScore * 1.25 +
                    (if (periodMatched) HINT_PERIOD_BONUS else 0.0) +
                    (prior - 1.0) * 3.0 +
                    (if (alignedMood == primaryMood) HINT_PRIMARY_BONUS else 0.0) -
                    sanitized.length * 0.004
            candidates += HintCandidate(quality = quality, name = sanitized)
        }

        return candidates
            .sortedWith(
                compareByDescending<HintCandidate> { it.quality }
                    .thenBy { it.name.length }
                    .thenBy { it.name },
            ).firstOrNull()
            ?.name
    }
}

/**
 * Convenience entry point mirroring [MetrofyDaylistDescriptor.computeTimeOfDayPrior].
 */
fun computeTimeOfDayPrior(
    mood: MetrofyDaylistMood,
    period: MetrofyDaylistPeriod,
    isWeekend: Boolean,
): Double = MetrofyDaylistDescriptor.computeTimeOfDayPrior(mood, period, isWeekend)
