package com.metrolist.shared.playlistimport

import com.metrolist.shared.model.SongItem
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Decides whether a YouTube Music result is the same recording as an imported track. */
object SongMatchEngine {
    enum class Confidence { SURE, DOUBTFUL, OTHER_VERSION }

    data class Source(
        val title: String,
        val artists: List<String>,
        val album: String,
        val durationSeconds: Long?,
        val trackNumber: Int?,
        val explicit: Boolean?,
    )

    data class Candidate(
        val song: SongItem,
        val trackNumber: Int? = null,
        val isFromAlbum: Boolean = false,
    )

    data class Match(
        val candidate: Candidate,
        val score: Int,
        val confidence: Confidence,
        val why: String,
    )

    private enum class Version(
        val pattern: String,
        val isStrong: Boolean = true,
    ) {
        REMIX("""remix|rmx|remezcla|rework|bootleg|mashup|flip|vip mix|(?:club|dub|house|techno|extended|dance) mix"""),
        LIVE(
            """live|en vivo|en directo|ao vivo|en concierto|concierto|in concert|en direct|dal vivo|unplugged|session|sessions|sesion|ライブ|라이브""",
        ),
        ACOUSTIC("""acoustic|acustico|acustica|acoustique|unplugged|stripped"""),
        INSTRUMENTAL("""instrumental|inst|off vocal|karaoke|backing track|minus one"""),
        DEMO("""demo|maqueta"""),
        ALTERNATE(
            """take \d+|(?:alt|alternate|alternative|early|rough|studio|unused|unreleased) (?:take|version|mix|recording)|outtake|work in progress|rehearsal""",
        ),
        SPED_UP("""sped up|speed up|spedup|nightcore|acelerada"""),
        SLOWED("""slowed|reverb|ralentizada"""),
        COVER("""cover|tribute|lullaby|made famous|in the style of|originally performed|tutorial|reaction|8d|8d audio"""),
        ARRANGED("""piano version|orchestral|orchestra version|string quartet|music box|a cappella|acapella|8 bit"""),
        RERECORDED("""taylor s version|taylors version|re recorded|rerecorded|regrabado"""),
        VARIANT("""reprise|version (?:en )?(?:espanol|ingles|francais)|(?:en|in) (?:espanol|english|spanish)"""),
        EDIT("""radio edit|edit|short version|short ver|extended|extended version|mixed|radio mix""", isStrong = false),
        ;

        val regex = Regex("(?<![\\p{L}\\p{N}])(?:$pattern)(?![\\p{L}\\p{N}])")
    }

    private data class Title(
        val core: String,
        val aliases: Set<String>,
        val versions: Set<Version>,
        val qualifier: Set<String>,
    )

    private val BRACKETS = Regex("""\s*[(\[]([^()\[\]]*)[)\]]""")
    private val QUOTED = Regex("[【『「《]([^】』」》]+)[】』」》]")

    // Japanese releases write the version between tight dashes: "SIGNAL -Japanese ver.-".
    private val DASHED = Regex("""\s+[-–—~〜～](?=\S)([^-–—~〜～]+)(?<=\S)[-–—~〜～](?=\s*(?:$|[(\[]))""")
    private val DASH = Regex("""\s+[-–—|]\s+|\s*[|｜]\s*""")
    private val CREDIT = Regex("""^(?:feat|ft|featuring|with|con|prod|produced by|avec|mit)\b.*""")
    private val INLINE_CREDIT = Regex("""\s+(?:feat\.?|ft\.?|featuring|prod\.?(?:\s+by)?)\s+.+$""", RegexOption.IGNORE_CASE)
    private val NOISE =
        Regex(
            """(?:\d{4} )?(?:digital(?:ly)? )?remaster(?:ed|izado|isado)?(?: \d{4})?(?: version| edition| mix)?|""" +
                """remasterizado(?: \d{4})?|""" +
                """(?:super )?deluxe(?: edition| version)?|(?:expanded|special|anniversary|\w+ anniversary) (?:edition|version)|""" +
                """(?:single|album|original|explicit|clean|mono|stereo|full|lp|main|edited|\d+) (?:version|mix|edit|ver)|""" +
                """explicit|clean|mono|stereo|original|""" +
                """(?:the )?(?:official|oficial|video|videoclip|clipe|clip|audio|music|lyrics?|letra|""" +
                """visualizer|visualiser|mv|m v|hd|hq|4k|uhd|full|song|version| )+|""" +
                """(?:from|de|del|tema de|music from|banda sonora) .+|.*(?:soundtrack|motion picture).*|bonus track|bonus|hidden track""",
        )
    private val TRAILING_REMASTER = Regex(""" (?:\d{4} )?(?:digital )?remaster(?:ed|izado|isado)?(?: \d{4})?(?: version)?$""")
    private val LEADING_NUMBER = Regex("""^\d{1,2} """)
    private val GENERIC =
        "remix rmx mix edit version ver live at from in the by en vivo directo de la el session sessions acoustic mixed extended radio original dub club vip take and y feat ft"
            .split(' ')
            .toSet()
    private val SPLIT_ARTISTS =
        Regex("""\s*(?:,|;|&|\+|、|\|)\s*|\s+(?:/|feat\.?|ft\.?|featuring|with|con|vs\.?|x|×|y|and)\s+""", RegexOption.IGNORE_CASE)

    private fun fold(value: String) = TrackMatchScorer.normalizeFold(value)

    fun evaluate(
        source: Source,
        candidates: List<Candidate>,
    ): Match? {
        val sourceTitle = parseTitle(source.title, source.artists)
        val poolTitles =
            candidates
                .map {
                    fold(
                        "${it.song.title} ${it.song.artists.joinToString(" ") { artist -> artist.name }}",
                    )
                }.distinct()
        return candidates
            .distinctBy { it.song.id to it.isFromAlbum }
            .mapNotNull { score(source, sourceTitle, it, poolTitles) }
            .maxWithOrNull(
                compareBy<Match> { it.confidence != Confidence.OTHER_VERSION }
                    .thenBy { it.score }
                    .thenBy { it.confidence == Confidence.SURE }
                    .thenByDescending { durationDifference(source, it.candidate) ?: Long.MAX_VALUE },
            )
    }

    private fun durationDifference(
        source: Source,
        candidate: Candidate,
    ): Long? {
        val wanted = source.durationSeconds?.takeIf { it > 0 } ?: return null
        val found = candidate.song.duration?.takeIf { it > 0 } ?: return null
        return abs(wanted - found)
    }

    private fun score(
        source: Source,
        wanted: Title,
        candidate: Candidate,
        poolTitles: List<String>,
    ): Match? {
        val song = candidate.song
        val found = parseTitle(song.title, source.artists + song.artists.map { it.name })
        val difference = durationDifference(source, candidate)
        val isSameAlbum = sameAlbum(source.album, song.album?.name.orEmpty())
        val isSamePosition =
            candidate.isFromAlbum && isSameAlbum && source.trackNumber != null && source.trackNumber == candidate.trackNumber
        var title = titleSimilarity(wanted, found)
        val namedArtist = artistSimilarity(source.artists, song, poolTitles)
        // The same title, album and length identify an artist whose name is written in another script.
        val isPinnedArtist = namedArtist == ARTIST_IN_OTHER_SCRIPT && title >= 0.95 && isSameAlbum && difference != null && difference <= 2
        val artist = if (isPinnedArtist) 0.75 else namedArtist
        val isOtherScript = title < 0.6 && differentScripts(wanted.core, found.core)
        if (isOtherScript) {
            // The title cannot be compared, so the recording has to be pinned by everything else.
            if (artist < 0.7 && !isSameAlbum) return null
            // Uploads titled in both languages ("Spring Day (봄날)") work as a dictionary.
            val isTranslated = poolTitles.any { containsWords(it, wanted.core) && containsWords(it, found.core) }
            title =
                when {
                    isTranslated && difference != null && difference <= 12 -> 0.95
                    difference == null || difference > 2 -> return null
                    isSamePosition -> 0.95
                    isSameAlbum -> 0.8
                    else -> 0.55
                }
        }
        if (title < 0.6 && !isOtherScript) return null

        var points = title * 40 + artist * 30
        points +=
            when {
                difference == null -> 0
                difference <= 2 -> 20
                difference <= 4 -> 16
                difference <= 7 -> 10
                difference <= 12 -> 3
                difference <= 20 -> -6
                difference <= 40 -> -18
                else -> -35
            }
        if (isSameAlbum) points += 6
        if (isSamePosition) points += 4
        if (fold(source.title) == fold(song.title)) points += 4
        points +=
            when (song.musicVideoType) {
                "MUSIC_VIDEO_TYPE_ATV", null -> 6
                "MUSIC_VIDEO_TYPE_UGC" -> if (artist >= 0.7) -4 else -8
                else -> -2
            }
        if (source.explicit != null && source.explicit != song.isExplicit) points -= if (source.explicit) 5 else 2

        // Versions named only by the album ("MTV Unplugged") are allowed on the other side but never demanded.
        val wantedImplied = versionsIn(fold(source.album)) + versionsNamedByArtists(source.artists)
        val foundImplied = versionsIn(fold(song.album?.name.orEmpty())) + versionsNamedByArtists(song.artists.map { it.name })
        val missing = wanted.versions.filter { it !in found.versions && it !in foundImplied }
        val unrequested = found.versions.filter { it !in wanted.versions && it !in wantedImplied }
        val hidden = foundImplied.filter { it !in wanted.versions && it !in wantedImplied && it !in found.versions && it != Version.EDIT }
        val lost = wantedImplied.filter { it !in wanted.versions && it !in found.versions && it !in foundImplied && it != Version.EDIT }
        val strong = (missing + unrequested).count { it.isStrong }
        // A result with every credited artist and the same length is the same version even if its title omits the word.
        val isPinned = difference != null && difference <= 1 && artist >= 1.0 && source.artists.size > 1
        points -= strong * if (isPinned && unrequested.none { it.isStrong }) 15 else 40
        points -= (missing + unrequested).count { !it.isStrong } * 5
        points -= hidden.size * 25 + lost.size * 12
        val sameQualifier =
            wanted.qualifier.isEmpty() || found.qualifier.isEmpty() || wanted.qualifier.any { a -> found.qualifier.any { similar(a, it) } }
        if (listOf(Version.REMIX, Version.VARIANT, Version.ALTERNATE).any { it in wanted.versions && it in found.versions } &&
            !sameQualifier
        ) {
            points -= 35
        }

        val score = points.toInt()
        if (score < ACCEPT) {
            if (isOtherScript || title < 0.9 || artist < 0.75 || (strong == 0 && hidden.isEmpty() && (difference ?: 0) <= 20)) return null
            return Match(candidate, score, Confidence.OTHER_VERSION, "other version d=$difference")
        }
        val isSure =
            score >= SURE &&
                (artist >= 0.7 || (artist > 0 && isSamePosition && title >= 0.95)) &&
                strong == 0 &&
                hidden.isEmpty() &&
                sameQualifier &&
                (difference?.let { it <= 7 } ?: isSameAlbum)
        val why =
            "title=${(title * 100).toInt()} artist=${(artist * 100).toInt()} difference=$difference " +
                "album=$isSameAlbum position=$isSamePosition"
        return Match(candidate, score, if (isSure) Confidence.SURE else Confidence.DOUBTFUL, why)
    }

    private fun versionsNamedByArtists(names: List<String>) =
        versionsIn(fold(names.joinToString(" "))).filter { it == Version.COVER || it == Version.INSTRUMENTAL || it == Version.SPED_UP }

    private fun versionsIn(folded: String): Set<Version> = Version.entries.filter { it.regex.containsMatchIn(folded) }.toSet()

    private fun parseTitle(
        raw: String,
        artists: List<String>,
    ): Title {
        val versions = mutableSetOf<Version>()
        val aliases = mutableSetOf<String>()
        val qualifier = mutableSetOf<String>()

        fun classify(segment: String) {
            val folded = fold(segment)
            val found = versionsIn(folded)
            when {
                folded.isEmpty() || CREDIT.matches(folded) -> {
                    Unit
                }

                found.isNotEmpty() -> {
                    versions += found
                    qualifier +=
                        folded.split(' ').filter {
                            it !in GENERIC && (Version.ALTERNATE in found || it.toIntOrNull() == null)
                        }
                }

                folded.endsWith(" mix") && !NOISE.matches(folded) -> {
                    versions += Version.REMIX
                    qualifier += folded.split(' ').filter { it !in GENERIC }
                }

                NOISE.matches(folded) -> {
                    Unit
                }

                folded.endsWith(" version") || folded.endsWith(" ver") -> {
                    versions += Version.VARIANT
                    qualifier += folded.split(' ').filter { it !in GENERIC }
                }

                else -> {
                    aliases += folded
                }
            }
        }

        var rest = DASHED.replace(raw) { " (${it.groupValues[1]})" }
        repeat(3) {
            BRACKETS.findAll(rest).forEach { classify(it.groupValues[1]) }
            rest = BRACKETS.replace(rest, " ")
        }
        rest = rest.replace(INLINE_CREDIT, "").trim()
        QUOTED.findAll(rest).forEach { classify(it.groupValues[1]) }
        val names = artists.flatMap { it.split(SPLIT_ARTISTS) + it }.map(::fold).filter(String::isNotEmpty)
        val pieces =
            rest
                .split(DASH)
                .map(String::trim)
                .filter(String::isNotEmpty)
                .toMutableList()
        if (pieces.size > 1) {
            val isArtist = { piece: String ->
                fold(piece).let { p -> names.any { similar(it, p) || (containsWords(p, it) && it.length > 3) } }
            }
            val namesVersion =
                fold(pieces.last()).let {
                    it.endsWith(" mix") || it.endsWith(" version") || it.endsWith(" ver") ||
                        versionsIn(it).isNotEmpty()
                }
            if (isArtist(pieces.first())) {
                val name = pieces.removeAt(0)
                // A song named after its artist: "Ayla - Radio Edit".
                if (namesVersion && pieces.size == 1) aliases += fold(name)
            } else if (isArtist(pieces.last()) && !namesVersion) {
                pieces.removeAt(pieces.lastIndex)
            }
        }
        pieces.drop(1).forEach(::classify)
        var core = fold(pieces.firstOrNull() ?: rest).replace(TRAILING_REMASTER, "")
        if (core.isEmpty()) core = aliases.firstOrNull() ?: fold(raw)
        // "Song remix" or "Song en vivo" without brackets.
        for (version in Version.entries) {
            val trailing =
                Regex("^(.+?) (?:${version.pattern})(?: version)?(?: (?:with|con|feat|ft|by|from|at|desde) .+)?$").find(core) ?: continue
            versions += version
            core = trailing.groupValues[1]
        }
        // Uploads without separators: "06 Liam Gallagher Wonderwall".
        val unnumbered = core.replace(LEADING_NUMBER, "")
        names.firstOrNull { it.length > 3 && unnumbered.startsWith("$it ") }?.let { aliases += unnumbered.removePrefix("$it ") }
        return Title(core, aliases, versions, qualifier)
    }

    private fun titleSimilarity(
        a: Title,
        b: Title,
    ): Double {
        val base = textSimilarity(a.core, b.core)
        if (base >= 0.999) return if (a.aliases.isEmpty() == b.aliases.isEmpty() || (a.aliases + b.aliases).isEmpty()) 1.0 else 0.95
        val viaAlias =
            max(
                a.aliases.maxOfOrNull { textSimilarity(it, b.core) } ?: 0.0,
                b.aliases.maxOfOrNull { textSimilarity(a.core, it) } ?: 0.0,
            )
        val whole = textSimilarity((listOf(a.core) + a.aliases).joinToString(" "), (listOf(b.core) + b.aliases).joinToString(" "))
        return max(max(base, viaAlias * 0.95), whole * 0.97)
    }

    private fun textSimilarity(
        a: String,
        b: String,
    ): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val x = words(a)
        val y = words(b)
        if (x == y || x.joinToString("") == y.joinToString("")) return 1.0
        val shared = x.toSet().intersect(y.toSet()).size
        val dice = 2.0 * shared / (x.toSet().size + y.toSet().size)
        val letters = letterSimilarity(x.joinToString(""), y.joinToString(""))
        val contained = if (min(x.size, y.size) >= 2 && (containsWords(a, b) || containsWords(b, a))) 0.8 else 0.0
        val best = maxOf(dice, letters, contained)
        val numbers = { list: List<String> -> list.filter { it.toIntOrNull() != null }.toSet() }
        return if (numbers(x) != numbers(y)) min(best, 0.55) else best
    }

    private val WORD_FORMS =
        mapOf(
            "pt" to "part",
            "vol" to "volume",
            "ii" to "2",
            "iii" to "3",
            "iv" to "4",
            "vi" to "6",
            "vii" to "7",
            "viii" to "8",
            "ix" to "9",
            "xi" to "11",
            "xii" to "12",
            "parte" to "part",
            "and" to "",
            "y" to "",
            "the" to "",
        )

    private fun words(folded: String): List<String> =
        folded
            .split(' ')
            .map { WORD_FORMS[it] ?: it }
            .filter(String::isNotEmpty)
            .ifEmpty { folded.split(' ') }

    private fun containsWords(
        haystack: String,
        needle: String,
    ) = " $haystack ".contains(" $needle ")

    private fun containsCompact(
        a: String,
        b: String,
    ): Boolean {
        val (short, long) = listOf(a.replace(" ", ""), b.replace(" ", "")).sortedBy { it.length }
        // Two Han or Hangul characters already make a full name.
        return short.length >= (if (short.all { it.code >= 0x2E80 }) 2 else 5) && long.contains(short)
    }

    private fun similar(
        a: String,
        b: String,
    ): Boolean {
        if (a.filter(Char::isDigit) != b.filter(Char::isDigit)) return false
        val x = a.removePrefix("the ").replace(" ", "")
        val y = b.removePrefix("the ").replace(" ", "")
        return x == y || (min(x.length, y.length) >= 5 && letterSimilarity(x, y) >= 0.84)
    }

    private fun letterSimilarity(
        a: String,
        b: String,
    ): Double {
        val longest = max(a.length, b.length)
        if (longest == 0) return 1.0
        if (min(a.length, b.length) * 2 < longest) return 0.0
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            previous = current
        }
        return 1.0 - previous[b.length].toDouble() / longest
    }

    /** 1 = every main artist, 0.9 = the main one, 0.75 = a collaborator, 0.7 = named in the title, 0.35 = another script, 0 = someone else. */
    private fun artistSimilarity(
        wanted: List<String>,
        song: SongItem,
        poolTitles: List<String>,
    ): Double {
        val source =
            wanted
                .flatMap {
                    it.replace('(', ',').replace(')', ' ').split(SPLIT_ARTISTS)
                }.map(::fold)
                .filter(String::isNotEmpty)
                .distinct()
        if (source.isEmpty()) return 0.5
        val wholeNames = wanted.map(::fold)
        val found =
            song.artists
                .flatMap {
                    it.name.split(SPLIT_ARTISTS) + it.name
                }.map {
                    fold(
                        it,
                    ).removeSuffix(" topic").removeSuffix(" official").removeSuffix("vevo").trim()
                }.filter(String::isNotEmpty)
                .distinct()
        val matches = { name: String ->
            found.any {
                similar(it, name) || containsCompact(it, name) ||
                    (min(it.length, name.length) >= 4 && (containsWords(it, name) || containsWords(name, it)))
            }
        }
        val primary = wholeNames.firstOrNull()?.let(matches) == true || matches(source.first())
        val title = fold(song.title)
        val count =
            source.count {
                matches(it) ||
                    (it.length >= 3 && title.contains(" feat ") && containsWords(title.substringAfter(" feat "), it))
            }
        return when {
            count == source.size -> {
                1.0
            }

            primary -> {
                0.75 + 0.25 * count / source.size
            }

            count > 0 -> {
                0.75
            }

            source.any { it.length >= 3 && containsWords(title, it) } -> {
                0.7
            }

            differentScripts(source.joinToString(" "), found.joinToString(" ")) -> {
                if (poolTitles.any { text ->
                        source.any { containsWords(text, it) } && found.any { containsWords(text, it) }
                    }
                ) {
                    0.85
                } else {
                    ARTIST_IN_OTHER_SCRIPT
                }
            }

            found.all { it == "various artists" } -> {
                0.4
            }

            else -> {
                0.0
            }
        }
    }

    private fun sameAlbum(
        wanted: String,
        found: String,
    ): Boolean {
        val a = fold(TrackMatchScorer.cleanSearchTitle(wanted))
        val b = fold(TrackMatchScorer.cleanSearchTitle(found))
        return a.isNotEmpty() && b.isNotEmpty() && (a == b || textSimilarity(a, b) >= 0.8)
    }

    private fun differentScripts(
        a: String,
        b: String,
    ): Boolean {
        val latin = { text: String -> text.any { it.isLetter() && it.code < 0x250 } }
        val other = { text: String -> text.any { it.isLetter() && it.code >= 0x250 } }
        return (other(a) && !other(b) && latin(b)) || (other(b) && !other(a) && latin(a))
    }

    private const val ARTIST_IN_OTHER_SCRIPT = 0.35
    private const val SURE = 84
    private const val ACCEPT = 55
}
