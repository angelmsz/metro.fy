package com.metrolist.shared.playlistimport

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.isLiveType
import com.metrolist.shared.model.isVideoSong
import com.metrolist.shared.playlistimport.PlaylistImportManager.CsvTrack
import com.metrolist.shared.utils.normalizeForSearch
import kotlin.math.abs

object TrackMatchScorer {
    const val HIGH_CONFIDENCE_THRESHOLD = 78
    const val ACCEPT_THRESHOLD = 60

    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val BRACKETED_SEGMENT_REGEX = Regex("""\s*[(\[]([^)\]]+)[)\]]""")
    private val TRAILING_SEPARATORS_REGEX = Regex("""[\s\-–—/|]+$""")
    private val LEADING_ARTIST_SEPARATOR_REGEX = Regex("""\s*(?:[-–—]|:)\s+""")

    private val PRESERVED_VERSION_REGEX =
        Regex("""\b(?:live|acoustic|unplugged|remix|instrumental|demo)\b""", RegexOption.IGNORE_CASE)

    private val BRACKETED_NOISE_CONTENT_REGEX =
        Regex(
            """^(?:""" +
                """(?:(?:feat|ft|prod)\.?|featuring|with|con|prod\.?\s+by|produced\s+by)\s+.+|""" +
                """(?:\d{4}\s+)?remaster(?:ed)?(?:\s+\d{4})?(?:\s+(?:version|edition|mix|hd))?|""" +
                """(?:super\s+)?deluxe(?:\s+(?:edition|version))?|""" +
                """(?:expanded|special|anniversary|collector'?s?)\s+(?:edition|version)|""" +
                """radio\s+edit|single\s+version|album\s+version|original\s+(?:version|mix)|""" +
                """explicit(?:\s+(?:version|edit))?|clean(?:\s+(?:version|edit))?|""" +
                """mono(?:\s+(?:version|mix))?|stereo(?:\s+(?:version|mix))?|""" +
                """official\s+(?:music\s+)?video|official\s+audio|official\s+lyric\s+video|""" +
                """official\s+visualizer|official\s+m/?v|music\s+video|lyric\s+video|lyrics?|""" +
                """audio|visualizer|m/?v|hd|hq|4k|uhd|high\s+quality|""" +
                """from\s+["'].*["']|from\s+the\s+.*|""" +
                """(?:intl\.?\s+)?bonus\s+track|hidden\s+track""" +
                """)$""",
            RegexOption.IGNORE_CASE,
        )

    private val TRAILING_DASH_NOISE_REGEX =
        Regex(
            """\s+[-–—]\s*(?:""" +
                """(?:\d{4}\s+)?remaster(?:ed)?(?:\s+\d{4})?(?:\s+(?:version|edition|mix))?|""" +
                """(?:super\s+)?deluxe(?:\s+(?:edition|version))?|""" +
                """radio\s+edit|single\s+version|album\s+version|original\s+(?:version|mix)|""" +
                """explicit(?:\s+(?:version|edit))?|clean(?:\s+(?:version|edit))?|""" +
                """official\s+(?:music\s+)?video|official\s+audio|official\s+lyric\s+video|""" +
                """lyric\s+video|music\s+video|bonus\s+track|""" +
                """from\s+["'].*["']|mono|stereo""" +
                """)\s*$""",
            RegexOption.IGNORE_CASE,
        )

    private val TRAILING_INLINE_CREDIT_REGEX =
        Regex("""\s+(?:feat\.?|ft\.?|featuring|prod\.?)\s+.+$""", RegexOption.IGNORE_CASE)

    private val ARTIST_PRIMARY_SPLIT_REGEX =
        Regex("""\s*(?:,|;|&|\+)\s*|\s+(?:/|feat\.?|ft\.?|featuring|with|con|vs\.?)\s+""", RegexOption.IGNORE_CASE)

    // Lowercase 'x' or multiplication sign '×' between names splits collaborations without breaking "Lil Nas X" or "Static-X".
    private val ARTIST_COLLAB_X_SPLIT_REGEX = Regex("""\s+[x×]\s+""")

    private val ARTIST_TOPIC_SUFFIX_REGEX = Regex("""\s*[-–—]\s*topic\s*$""", RegexOption.IGNORE_CASE)
    private val ARTIST_VEVO_SUFFIX_REGEX = Regex("""\s*vevo\s*$""", RegexOption.IGNORE_CASE)
    private val ARTIST_OFFICIAL_SUFFIX_REGEX =
        Regex("""\s*(?:[-–—]\s*)?official(?:\s+(?:channel|music|artist))?\s*$""", RegexOption.IGNORE_CASE)

    private val STRONG_UNWANTED_MARKERS =
        listOf(
            "karaoke" to Regex("""\bkaraoke\b"""),
            "8d" to Regex("""\b8d\b"""),
            "nightcore" to Regex("""\bnightcore\b"""),
            "sped up" to Regex("""\bsped\s+up\b"""),
            "slowed" to Regex("""\bslowed\b"""),
            "reverb" to Regex("""\breverb\b"""),
            "cover" to Regex("""\bcover\b"""),
            "tribute" to Regex("""\btribute\b"""),
            "lullaby" to Regex("""\blullaby\b"""),
            "tutorial" to Regex("""\btutorial\b"""),
            "reaction" to Regex("""\breaction\b"""),
            "piano version" to Regex("""\bpiano\s+version\b"""),
        )

    private val SOFT_UNWANTED_MARKERS =
        listOf(
            "live" to Regex("""\blive\b"""),
            "acoustic" to Regex("""\bacoustic\b"""),
            "unplugged" to Regex("""\bunplugged\b"""),
            "remix" to Regex("""\bremix\b"""),
            "instrumental" to Regex("""\binstrumental\b"""),
            "demo" to Regex("""\bdemo\b"""),
        )

    private val DIACRITIC_FOLD_MAP: Map<Char, String> =
        mapOf(
            'á' to "a",
            'à' to "a",
            'â' to "a",
            'ä' to "a",
            'ã' to "a",
            'å' to "a",
            'ā' to "a",
            'ă' to "a",
            'ą' to "a",
            'ǎ' to "a",
            'æ' to "ae",
            'é' to "e",
            'è' to "e",
            'ê' to "e",
            'ë' to "e",
            'ē' to "e",
            'ĕ' to "e",
            'ė' to "e",
            'ę' to "e",
            'ě' to "e",
            'í' to "i",
            'ì' to "i",
            'î' to "i",
            'ï' to "i",
            'ĩ' to "i",
            'ī' to "i",
            'ĭ' to "i",
            'į' to "i",
            'ı' to "i",
            'ǐ' to "i",
            'ó' to "o",
            'ò' to "o",
            'ô' to "o",
            'ö' to "o",
            'õ' to "o",
            'ø' to "o",
            'ō' to "o",
            'ŏ' to "o",
            'ő' to "o",
            'ǒ' to "o",
            'œ' to "oe",
            'ú' to "u",
            'ù' to "u",
            'û' to "u",
            'ü' to "u",
            'ũ' to "u",
            'ū' to "u",
            'ŭ' to "u",
            'ů' to "u",
            'ű' to "u",
            'ų' to "u",
            'ǔ' to "u",
            'ñ' to "n",
            'ń' to "n",
            'ņ' to "n",
            'ň' to "n",
            'ç' to "c",
            'ć' to "c",
            'ĉ' to "c",
            'ċ' to "c",
            'č' to "c",
            'ý' to "y",
            'ÿ' to "y",
            'ŷ' to "y",
            'ž' to "z",
            'ź' to "z",
            'ż' to "z",
            'š' to "s",
            'ś' to "s",
            'ŝ' to "s",
            'ş' to "s",
            'ș' to "s",
            'ß' to "ss",
            'đ' to "d",
            'ð' to "d",
            'ď' to "d",
            'ł' to "l",
            'ĺ' to "l",
            'ļ' to "l",
            'ľ' to "l",
            'ŀ' to "l",
            'ğ' to "g",
            'ĝ' to "g",
            'ġ' to "g",
            'ģ' to "g",
            'ĥ' to "h",
            'ħ' to "h",
            'ĵ' to "j",
            'ķ' to "k",
            'ŕ' to "r",
            'ŗ' to "r",
            'ř' to "r",
            'ţ' to "t",
            'ť' to "t",
            'ŧ' to "t",
            'ț' to "t",
            'þ' to "th",
            'ŵ' to "w",
        )

    fun normalizeFold(value: String): String {
        if (value.isBlank()) return ""
        val halfwidth = toHalfwidth(value)
        val decomposedAndFolded = halfwidth.normalizeForSearch()
        val builder = StringBuilder(decomposedAndFolded.length)
        var lastWasSpace = true
        for (ch in decomposedAndFolded) {
            if (ch.category == CharCategory.NON_SPACING_MARK) continue
            if (ch == '\'' || ch == '’' || ch == '`' || ch == 'ʼ') continue
            val lower = ch.lowercaseChar()
            val mapped = DIACRITIC_FOLD_MAP[lower]
            if (mapped != null) {
                builder.append(mapped)
                lastWasSpace = false
            } else if (lower.isLetterOrDigit()) {
                builder.append(lower)
                lastWasSpace = false
            } else if (!lastWasSpace) {
                builder.append(' ')
                lastWasSpace = true
            }
        }
        return builder.toString().trim()
    }

    fun cleanSearchTitle(value: String): String {
        val originalHalfwidth = toHalfwidth(value).replace(WHITESPACE_REGEX, " ").trim()
        if (originalHalfwidth.isEmpty()) return ""

        var current = originalHalfwidth
        repeat(6) {
            val previous = current
            current = stripNoiseBrackets(current)
            current = stripNoiseDashSuffix(current)
            current = stripInlineCredit(current)
            current = current.replace(TRAILING_SEPARATORS_REGEX, "").replace(WHITESPACE_REGEX, " ").trim()
            if (current == previous) return@repeat
        }
        return current.ifBlank { originalHalfwidth }
    }

    fun primaryArtist(value: String): String {
        val artists = splitArtists(value)
        return artists.firstOrNull() ?: cleanArtistName(value)
    }

    fun buildSearchQueries(
        title: String,
        artist: String,
        album: String,
    ): List<String> {
        val cleanedTitle = cleanSearchTitle(title)
        if (cleanedTitle.isBlank()) return emptyList()
        val artists = splitArtists(artist)
        val firstArtist = artists.firstOrNull().orEmpty()
        val secondArtist = artists.getOrNull(1).orEmpty()

        val primaryQuery =
            if (cleanedTitle.length < 6 && secondArtist.isNotBlank()) {
                listOf(cleanedTitle, firstArtist, secondArtist).filter(String::isNotBlank).joinToString(" ")
            } else {
                listOf(cleanedTitle, firstArtist).filter(String::isNotBlank).joinToString(" ")
            }

        val queries = mutableListOf(primaryQuery)
        if (album.isNotBlank()) {
            val cleanedAlbum = cleanSearchTitle(album)
            if (cleanedAlbum.isNotBlank() && normalizeFold(cleanedAlbum) != normalizeFold(cleanedTitle)) {
                val albumQuery =
                    listOf(cleanedTitle, firstArtist, cleanedAlbum).filter(String::isNotBlank).joinToString(" ")
                if (albumQuery.isNotBlank()) {
                    queries += albumQuery
                }
            }
        }
        return queries.filter(String::isNotBlank).distinct()
    }

    fun scoreCandidate(
        track: CsvTrack,
        candidate: SongItem,
        isAlbumContext: Boolean = false,
        trackNumber: Int? = null,
        explicit: Boolean? = null,
    ): Int =
        scoreCandidate(
            title = track.title,
            artist = track.artist,
            album = track.album,
            durationSeconds = track.durationSeconds,
            trackNumber = trackNumber,
            explicit = explicit,
            candidate = candidate,
            isAlbumContext = isAlbumContext,
        )

    fun scoreCandidate(
        title: String,
        artist: String,
        album: String,
        durationSeconds: Long?,
        trackNumber: Int?,
        explicit: Boolean?,
        candidate: SongItem,
        isAlbumContext: Boolean = false,
    ): Int {
        val targetClean = cleanSearchTitle(title)
        val targetFold = normalizeFold(targetClean)
        if (targetFold.isEmpty()) return 0

        val candidateRawTitle = candidate.title
        val candidateClean = cleanSearchTitle(candidateRawTitle)
        val candidateFold = normalizeFold(candidateClean)
        if (candidateFold.isEmpty()) return 0

        val sourceArtistsRaw = splitArtists(artist)
        val candidateArtistsRaw = candidate.artists.flatMap { splitArtists(it.name) }
        val sourceArtistsNorm = sourceArtistsRaw.map(::normalizeArtistForComparison).filter(String::isNotEmpty)
        val candidateArtistsNorm =
            (candidateArtistsRaw + candidate.artists.map { cleanArtistName(it.name) })
                .map(::normalizeArtistForComparison)
                .filter(String::isNotEmpty)
                .distinct()

        val strippedVideoTitle = stripLeadingArtistPrefix(candidateClean, sourceArtistsNorm, candidateArtistsNorm)
        val titleScore =
            scoreTitle(
                targetClean = targetClean,
                targetFold = targetFold,
                candidateClean = candidateClean,
                candidateFold = candidateFold,
                strippedVideoTitleFold = strippedVideoTitle?.first,
            )
        if (titleScore == 0) return 0

        val durationDiff =
            if (durationSeconds != null && candidate.duration != null && durationSeconds > 0L && candidate.duration > 0L) {
                abs(durationSeconds - candidate.duration)
            } else {
                null
            }

        val artistScore =
            scoreArtist(
                sourceRaw = artist,
                sourceArtistsRaw = sourceArtistsRaw,
                sourceArtistsNorm = sourceArtistsNorm,
                candidateArtistsRaw = candidateArtistsRaw,
                candidateArtistsNorm = candidateArtistsNorm,
                candidateRawTitle = candidateRawTitle,
                artistMatchedInPrefix = strippedVideoTitle?.second == true,
                titleScore = titleScore,
                durationDiff = durationDiff,
                isAlbumContext = isAlbumContext,
            )

        val durationScore = scoreDuration(durationDiff)
        var metadataScore = 0
        if (!candidate.isVideoSong) metadataScore += 8
        if (albumMatches(album, candidate.album?.name.orEmpty())) metadataScore += 7
        val candidateExplicit = candidate.isExplicit || candidate.explicitness == true
        if (explicit != null && explicit == candidateExplicit) metadataScore += 3
        if (isAlbumContext) {
            metadataScore += 8
            if (trackNumber != null && candidate.trackNumber != null && trackNumber == candidate.trackNumber) {
                metadataScore += 2
            }
        }

        val penalty = scoreUnwantedVersionPenalty(title, album, candidate)
        return (titleScore + artistScore + durationScore + metadataScore + penalty).coerceAtLeast(0)
    }

    fun bestScoredMatch(
        track: CsvTrack,
        candidates: List<SongItem>,
        isAlbumContext: Boolean = false,
        minScore: Int = ACCEPT_THRESHOLD,
        trackNumber: Int? = null,
        explicit: Boolean? = null,
    ): Pair<SongItem, Int>? =
        bestScoredMatch(
            title = track.title,
            artist = track.artist,
            album = track.album,
            durationSeconds = track.durationSeconds,
            trackNumber = trackNumber,
            explicit = explicit,
            candidates = candidates,
            isAlbumContext = isAlbumContext,
            minScore = minScore,
        )

    fun bestScoredMatch(
        title: String,
        artist: String,
        album: String,
        durationSeconds: Long?,
        trackNumber: Int?,
        explicit: Boolean?,
        candidates: List<SongItem>,
        isAlbumContext: Boolean = false,
        minScore: Int = ACCEPT_THRESHOLD,
    ): Pair<SongItem, Int>? {
        if (candidates.isEmpty()) return null
        return candidates
            .map { candidate ->
                candidate to
                    scoreCandidate(
                        title = title,
                        artist = artist,
                        album = album,
                        durationSeconds = durationSeconds,
                        trackNumber = trackNumber,
                        explicit = explicit,
                        candidate = candidate,
                        isAlbumContext = isAlbumContext,
                    )
            }.filter { (_, score) -> score >= minScore }
            .sortedWith(
                compareByDescending<Pair<SongItem, Int>> { it.second }
                    .thenByDescending { !it.first.isVideoSong }
                    .thenBy { (song, _) ->
                        durationSeconds?.let { target -> song.duration?.let { abs(target - it) } } ?: Long.MAX_VALUE
                    },
            ).firstOrNull()
    }

    private fun scoreTitle(
        targetClean: String,
        targetFold: String,
        candidateClean: String,
        candidateFold: String,
        strippedVideoTitleFold: String?,
    ): Int {
        val targetCompact = targetFold.replace(" ", "")
        val candidateCompact = candidateFold.replace(" ", "")
        if (targetFold == candidateFold || (targetCompact.isNotEmpty() && targetCompact == candidateCompact)) {
            return 45
        }

        val targetCore = normalizeFold(stripAllParentheticalsAndSubtitle(targetClean))
        val candidateCore = normalizeFold(stripAllParentheticalsAndSubtitle(candidateClean))
        val targetAliases = extractParentheticalAliases(targetClean)
        val candidateAliases = extractParentheticalAliases(candidateClean)

        if (
            (targetCore.isNotEmpty() && targetCore == candidateCore) ||
            (strippedVideoTitleFold != null && (strippedVideoTitleFold == targetFold || strippedVideoTitleFold == targetCore)) ||
            (candidateCore.isNotEmpty() && candidateCore in targetAliases) ||
            (targetCore.isNotEmpty() && targetCore in candidateAliases) ||
            (targetFold in candidateAliases) ||
            (candidateFold in targetAliases)
        ) {
            return 38
        }

        val targetTokens = targetFold.split(' ').filter(String::isNotEmpty).toSet()
        val candidateTokens = (strippedVideoTitleFold ?: candidateFold).split(' ').filter(String::isNotEmpty).toSet()
        if (targetTokens.isNotEmpty() && candidateTokens.isNotEmpty()) {
            val intersection = targetTokens.count { it in candidateTokens }
            val union = targetTokens.size + candidateTokens.size - intersection
            if (union > 0 && intersection.toDouble() / union.toDouble() >= 0.75) {
                return 32
            }
        }

        if (
            safeContains(targetFold, candidateFold) ||
            (strippedVideoTitleFold != null && safeContains(targetFold, strippedVideoTitleFold))
        ) {
            return 24
        }

        return 0
    }

    private fun scoreArtist(
        sourceRaw: String,
        sourceArtistsRaw: List<String>,
        sourceArtistsNorm: List<String>,
        candidateArtistsRaw: List<String>,
        candidateArtistsNorm: List<String>,
        candidateRawTitle: String,
        artistMatchedInPrefix: Boolean,
        titleScore: Int,
        durationDiff: Long?,
        isAlbumContext: Boolean,
    ): Int {
        if (sourceArtistsNorm.isEmpty()) return 15

        val fullSourceNorm = normalizeArtistForComparison(sourceRaw)
        val fullCandidateNorm = normalizeArtistForComparison(candidateArtistsRaw.joinToString(" "))
        if (fullSourceNorm.isNotEmpty() && fullSourceNorm == fullCandidateNorm) {
            return 30
        }

        val matchedCount =
            sourceArtistsNorm.count { source ->
                candidateArtistsNorm.any { candidate -> artistsMatch(source, candidate) }
            }
        val primaryMatched =
            sourceArtistsNorm.firstOrNull()?.let { primary ->
                candidateArtistsNorm.any { candidate -> artistsMatch(primary, candidate) }
            } == true

        if (matchedCount == sourceArtistsNorm.size) return 30
        if (primaryMatched || matchedCount * 2 >= sourceArtistsNorm.size) return 26
        if (matchedCount > 0) return 20

        if (artistMatchedInPrefix || artistAppearsInTitle(sourceArtistsNorm, candidateRawTitle)) {
            return 22
        }

        val isCrossScript =
            hasCrossScript(sourceArtistsRaw.joinToString(" "), candidateArtistsRaw.joinToString(" ")) ||
                (hasNonLatinScript(candidateRawTitle) && titleScore == 45)
        if (isCrossScript && titleScore >= 38 && (isAlbumContext || (durationDiff != null && durationDiff <= 3L))) {
            return 14
        }

        if (candidateArtistsNorm.isNotEmpty() && !isAlbumContext) {
            return -25
        }
        return 0
    }

    private fun scoreDuration(durationDiff: Long?): Int {
        if (durationDiff == null) return 0
        return when {
            durationDiff <= 3L -> 15
            durationDiff <= 8L -> 10
            durationDiff <= 15L -> 5
            durationDiff <= 25L -> 0
            durationDiff <= 40L -> -10
            durationDiff <= 45L -> -20
            else -> -35
        }
    }

    private fun scoreUnwantedVersionPenalty(
        sourceTitle: String,
        sourceAlbum: String,
        candidate: SongItem,
    ): Int {
        val sourceFolded = "${normalizeFold(sourceTitle)} ${normalizeFold(sourceAlbum)}".trim()
        val candidateTitleFolded = normalizeFold(candidate.title)
        val candidateExtendedFolded =
            listOf(
                candidateTitleFolded,
                normalizeFold(candidate.album?.name.orEmpty()),
                normalizeFold(candidate.artists.joinToString(" ") { it.name }),
            ).filter(String::isNotEmpty).joinToString(" ")

        var penalty = 0
        val hasUnrequestedStrong =
            STRONG_UNWANTED_MARKERS.any { (_, regex) ->
                regex.containsMatchIn(candidateExtendedFolded) && !regex.containsMatchIn(sourceFolded)
            }
        if (hasUnrequestedStrong) {
            penalty -= 35
        }

        val hasUnrequestedSoft =
            SOFT_UNWANTED_MARKERS.any { (_, regex) ->
                regex.containsMatchIn(candidateTitleFolded) && !regex.containsMatchIn(sourceFolded)
            } ||
                (isLiveType(candidate.musicVideoType) && !SOFT_UNWANTED_MARKERS.first().second.containsMatchIn(sourceFolded))
        if (hasUnrequestedSoft) {
            penalty -= 20
        }
        return penalty
    }

    private fun albumMatches(
        sourceAlbum: String,
        candidateAlbum: String,
    ): Boolean {
        val target = normalizeFold(cleanSearchTitle(sourceAlbum))
        val candidate = normalizeFold(cleanSearchTitle(candidateAlbum))
        if (target.isEmpty() || candidate.isEmpty()) return false
        return target == candidate || safeContains(target, candidate)
    }

    private fun artistsMatch(
        source: String,
        candidate: String,
    ): Boolean {
        if (source.isEmpty() || candidate.isEmpty()) return false
        if (source == candidate) return true
        val compactSource = source.replace(" ", "")
        val compactCandidate = candidate.replace(" ", "")
        if (compactSource.isNotEmpty() && compactSource == compactCandidate) return true
        return safeContains(source, candidate)
    }

    private fun artistAppearsInTitle(
        sourceArtistsNorm: List<String>,
        candidateRawTitle: String,
    ): Boolean {
        val foldedTitle = normalizeFold(candidateRawTitle)
        if (foldedTitle.isEmpty()) return false
        return sourceArtistsNorm.any { artist ->
            if (artist.isEmpty()) return@any false
            val minLen = if (containsCjk(artist)) 2 else 3
            artist.length >= minLen && containsWholeTokenSequence(foldedTitle, artist)
        }
    }

    private fun stripLeadingArtistPrefix(
        candidateClean: String,
        sourceArtistsNorm: List<String>,
        candidateArtistsNorm: List<String>,
    ): Pair<String, Boolean>? {
        val match = LEADING_ARTIST_SEPARATOR_REGEX.find(candidateClean) ?: return null
        val prefix = candidateClean.substring(0, match.range.first).trim()
        val remainder = candidateClean.substring(match.range.last + 1).trim()
        if (prefix.isEmpty() || remainder.isEmpty()) return null
        val prefixNorm = normalizeArtistForComparison(prefix)
        if (prefixNorm.isEmpty()) return null
        val matchedSource = sourceArtistsNorm.any { artistsMatch(it, prefixNorm) }
        val matchedCandidate = candidateArtistsNorm.any { artistsMatch(it, prefixNorm) }
        if (!matchedSource && !matchedCandidate) return null
        val remainderFold = normalizeFold(cleanSearchTitle(remainder))
        if (remainderFold.isEmpty()) return null
        return remainderFold to matchedSource
    }

    internal fun splitArtists(value: String): List<String> {
        val halfwidth = toHalfwidth(value).replace(WHITESPACE_REGEX, " ").trim()
        if (halfwidth.isEmpty()) return emptyList()
        return halfwidth
            .split(ARTIST_PRIMARY_SPLIT_REGEX)
            .flatMap { segment -> segment.split(ARTIST_COLLAB_X_SPLIT_REGEX) }
            .map(::cleanArtistName)
            .filter(String::isNotBlank)
            .distinctBy(::normalizeArtistForComparison)
    }

    private fun cleanArtistName(value: String): String {
        val base = toHalfwidth(value).replace(WHITESPACE_REGEX, " ").trim()
        if (base.isEmpty()) return ""
        var cleaned = base.replace(ARTIST_TOPIC_SUFFIX_REGEX, "").trim()
        val withoutOfficial = cleaned.replace(ARTIST_OFFICIAL_SUFFIX_REGEX, "").trim()
        if (withoutOfficial.isNotEmpty()) cleaned = withoutOfficial
        val withoutVevo = cleaned.replace(ARTIST_VEVO_SUFFIX_REGEX, "").trim()
        if (withoutVevo.length >= 2) cleaned = withoutVevo
        return cleaned.ifBlank { base }
    }

    private fun normalizeArtistForComparison(value: String): String {
        val folded = normalizeFold(cleanArtistName(value))
        if (folded.startsWith("the ") && folded.length > 4) {
            return folded.removePrefix("the ").trim()
        }
        return folded
    }

    private fun stripNoiseBrackets(value: String): String =
        BRACKETED_SEGMENT_REGEX.replace(value) { match ->
            val inner = match.groupValues[1].trim()
            if (inner.isEmpty() || PRESERVED_VERSION_REGEX.containsMatchIn(inner)) {
                match.value
            } else if (BRACKETED_NOISE_CONTENT_REGEX.matches(inner)) {
                ""
            } else {
                match.value
            }
        }

    private fun stripNoiseDashSuffix(value: String): String {
        val match = TRAILING_DASH_NOISE_REGEX.find(value) ?: return value
        if (PRESERVED_VERSION_REGEX.containsMatchIn(match.value)) return value
        return value.removeRange(match.range)
    }

    private fun stripInlineCredit(value: String): String {
        val match = TRAILING_INLINE_CREDIT_REGEX.find(value) ?: return value
        if (PRESERVED_VERSION_REGEX.containsMatchIn(match.value)) return value
        return value.removeRange(match.range)
    }

    private fun stripAllParentheticalsAndSubtitle(value: String): String {
        var stripped = BRACKETED_SEGMENT_REGEX.replace(value, " ").trim()
        val dashIndex = stripped.indexOf(" - ")
        if (dashIndex > 0) {
            stripped = stripped.substring(0, dashIndex).trim()
        }
        return stripped
    }

    private fun extractParentheticalAliases(value: String): Set<String> =
        BRACKETED_SEGMENT_REGEX
            .findAll(value)
            .map { normalizeFold(it.groupValues[1]) }
            .filter(String::isNotEmpty)
            .toSet()

    private fun safeContains(
        a: String,
        b: String,
    ): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length <= b.length) b else a
        val isCjk = containsCjk(shorter)
        val minLength = if (isCjk) 2 else 4
        if (shorter.length < minLength) return false
        return if (isCjk) {
            longer.contains(shorter)
        } else {
            containsWholeTokenSequence(longer, shorter)
        }
    }

    private fun containsWholeTokenSequence(
        haystack: String,
        needle: String,
    ): Boolean {
        if (haystack.isEmpty() || needle.isEmpty()) return false
        var index = haystack.indexOf(needle)
        while (index >= 0) {
            val startOk = index == 0 || haystack[index - 1] == ' '
            val endIndex = index + needle.length
            val endOk = endIndex == haystack.length || haystack[endIndex] == ' '
            if (startOk && endOk) return true
            index = haystack.indexOf(needle, index + 1)
        }
        return false
    }

    private fun containsCjk(text: String): Boolean =
        text.any { ch ->
            val code = ch.code
            code in 0x3040..0x30FF ||
                code in 0x3400..0x4DBF ||
                code in 0x4E00..0x9FFF ||
                code in 0xAC00..0xD7AF ||
                code in 0xF900..0xFAFF
        }

    private fun hasNonLatinScript(text: String): Boolean =
        text.any { ch ->
            ch.isLetter() && ch.code !in 0x0041..0x024F && ch.code !in 0x1E00..0x1EFF
        }

    private fun hasLatinScript(text: String): Boolean =
        text.any { ch ->
            ch.isLetter() && (ch.code in 0x0041..0x024F || ch.code in 0x1E00..0x1EFF)
        }

    private fun hasCrossScript(
        a: String,
        b: String,
    ): Boolean {
        val aNonLatin = hasNonLatinScript(a)
        val bNonLatin = hasNonLatinScript(b)
        val aLatin = hasLatinScript(a)
        val bLatin = hasLatinScript(b)
        return (aNonLatin && !aLatin && bLatin && !bNonLatin) ||
            (bNonLatin && !bLatin && aLatin && !aNonLatin)
    }

    private fun toHalfwidth(value: String): String {
        val builder = StringBuilder(value.length)
        for (ch in value) {
            when (val code = ch.code) {
                in 0xFF01..0xFF5E -> builder.append((code - 0xFEE0).toChar())
                0x3000 -> builder.append(' ')
                0x3010 -> builder.append('[')
                0x3011 -> builder.append(']')
                0x300C, 0x300D, 0x300E, 0x300F, 0x201C, 0x201D -> builder.append('"')
                0x2018, 0x2019 -> builder.append('\'')
                else -> builder.append(ch)
            }
        }
        return builder.toString()
    }
}
