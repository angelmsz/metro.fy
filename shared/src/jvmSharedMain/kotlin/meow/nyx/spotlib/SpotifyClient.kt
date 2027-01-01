package meow.nyx.spotlib

import com.metrolist.shared.network.ExpectedHttpFailureStatusCodes
import com.metrolist.shared.network.TextResponse
import com.metrolist.shared.spotifyimport.SpotifyPathfinderQueries
import com.metrolist.shared.utils.decodeHtmlEntities
import io.ktor.client.HttpClient
import io.ktor.client.request.headers
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.contentType
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private const val PAGE_SIZE = 50
private const val TRANSIENT_RETRIES = 3
private val MAX_RETRY_AFTER = 60.seconds
private val TRANSIENT_STATUS_CODES = setOf(429, 500, 502, 503, 504)
private val OPEN_HOST = Url("https://open.spotify.com/")

private class PersistedQueryNotFoundException(
    message: String,
) : SpotifyException(message)

class SpotifyClient internal constructor(
    private val config: SpotifyConfig,
    private val http: HttpClient,
    internal val jar: SpotifyCookieJar,
    private val auth: AuthHttp,
    internal val api: ApiHttp,
) : AutoCloseable {
    private val json = Json { ignoreUnknownKeys = true }
    private val authMutex = Mutex()
    private val preferredHashByOperation = ConcurrentHashMap<String, String>()
    private var currentSession = SpotifySession()

    companion object {
        fun create(config: SpotifyConfig): SpotifyClient {
            val http = SpotifyHttp.create(config)
            val jar = SpotifyCookieJar()
            val api = ApiHttp(http, jar)
            return SpotifyClient(config, http, jar, AuthHttp(api, config, jar), api)
        }
    }

    val session: SpotifySession get() = currentSession

    fun attachSession(session: SpotifySession): SpotifyClient {
        currentSession = session
        jar.clear()
        for ((name, value) in session.cookies) jar.store(OPEN_HOST, name, value)
        return this
    }

    suspend fun loginWithSession(spDc: String): SpotifySession = loginWithSession(mapOf("sp_dc" to spDc))

    suspend fun loginWithSession(cookies: Map<String, String>): SpotifySession {
        attachSession(SpotifySession(cookies = cookies))
        ensureAuth()
        return currentSession
    }

    suspend fun ensureAuth() {
        authMutex.withLock {
            if (!currentSession.accessTokenValid) {
                val token = auth.fetchAccessToken()
                currentSession =
                    currentSession.copy(
                        accessToken = token.accessToken,
                        accessTokenExpiresAtMs = token.accessTokenExpirationTimestampMs,
                    )
            }
            if (!currentSession.clientTokenValid) {
                currentSession =
                    currentSession.copy(
                        clientToken = auth.fetchClientToken(),
                        clientTokenFetchedAtMs = System.currentTimeMillis(),
                    )
            }
        }
    }

    suspend fun canvasQuery(
        operation: String,
        hash: String,
        variables: JsonObject,
    ): JsonObject =
        try {
            query(operation, hash, variables, 256 * 1024, transientRetries = 0, suppressSessionExpired = true)
        } catch (error: SpotifySessionExpiredException) {
            if (!currentSession.hasLoginCookie && !config.allowAnonymous) throw error
            attachSession(currentSession.copy(accessToken = null, clientToken = null))
            query(operation, hash, variables, 256 * 1024, transientRetries = 0)
        }

    suspend fun query(
        operation: String,
        hash: String,
        variables: JsonObject,
        maxResponseBytes: Int = 2 * 1024 * 1024,
        transientRetries: Int = TRANSIENT_RETRIES,
        suppressSessionExpired: Boolean = false,
    ): JsonObject {
        val body =
            buildJsonObject {
                put("variables", variables)
                put("operationName", operation)
                put(
                    "extensions",
                    buildJsonObject {
                        put(
                            "persistedQuery",
                            buildJsonObject {
                                put("version", 1)
                                put("sha256Hash", hash)
                            },
                        )
                    },
                )
            }

        suspend fun postQuery(
            willRetry: Boolean,
            suppressSessionExpired: Boolean,
        ): TextResponse {
            ensureAuth()
            val accessToken = currentSession.accessToken ?: throw SpotifyAuthException("not logged in (no access token)")
            val clientToken = currentSession.clientToken ?: throw SpotifyAuthException("not logged in (no client token)")
            return api.post(Queries.PATHFINDER_URL, maxResponseBytes) {
                val expectedStatusCodes =
                    buildSet {
                        if (willRetry) addAll(TRANSIENT_STATUS_CODES)
                        if (suppressSessionExpired) add(401)
                    }
                if (expectedStatusCodes.isNotEmpty()) attributes.put(ExpectedHttpFailureStatusCodes, expectedStatusCodes)
                headers {
                    append(HttpHeaders.Accept, "application/json")
                    config.acceptLanguage?.let { append(HttpHeaders.AcceptLanguage, it) }
                    append(HttpHeaders.ContentType, "application/json;charset=UTF-8")
                    append(HttpHeaders.Origin, "https://open.spotify.com")
                    append(HttpHeaders.Referrer, "https://open.spotify.com/")
                    append("app-platform", "WebPlayer")
                    append("spotify-app-version", config.appVersion)
                    append(HttpHeaders.Authorization, "Bearer $accessToken")
                    append("client-token", clientToken)
                }
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(JsonObject.serializer(), body))
            }
        }
        var attempt = 0
        var response: TextResponse
        var failureLogged: Boolean
        while (true) {
            val canRetry = attempt < transientRetries
            val backoff = (2 shl attempt).seconds
            attempt++
            try {
                response = postQuery(willRetry = canRetry, suppressSessionExpired = suppressSessionExpired)
            } catch (error: IOException) {
                if (!canRetry) throw error
                delay(backoff)
                continue
            }
            failureLogged = !canRetry || response.status.value !in TRANSIENT_STATUS_CODES
            if (failureLogged) break
            val wait = response.retryAfter() ?: backoff
            // Spotify can ask for hours. Fail this request instead of stalling the whole import.
            if (wait > MAX_RETRY_AFTER) break
            delay(wait)
        }
        if (response.status.value == 429) {
            throw SpotifyException("$operation: Spotify rate limited", httpFailureLogged = failureLogged)
        }
        if (response.status.value == 401) {
            throw SpotifySessionExpiredException(
                "$operation: Spotify session expired",
                httpFailureLogged = !suppressSessionExpired,
            )
        }
        if (response.status.value >= 400) {
            if (response.status.value == 400) {
                val errorData =
                    response.body?.let { body ->
                        runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                    }
                if (errorData != null && SpotifyPathfinderQueries.isPersistedQueryNotFound(errorData)) {
                    throw PersistedQueryNotFoundException("$operation: Spotify returned GraphQL errors")
                }
            }
            throw SpotifyException("$operation: HTTP ${response.status.value}", httpFailureLogged = failureLogged)
        }
        val data =
            json
                .parseToJsonElement(
                    response.body ?: throw SpotifyException("$operation: response too large"),
                ).jsonObject
        if (data["errors"] != null) {
            if (SpotifyPathfinderQueries.isPersistedQueryNotFound(data)) {
                throw PersistedQueryNotFoundException("$operation: Spotify returned GraphQL errors")
            }
            throw SpotifyException("$operation: Spotify returned GraphQL errors")
        }
        return data
    }

    suspend fun queryWithFallback(
        operation: String,
        hashes: List<String>,
        variables: JsonObject,
        maxResponseBytes: Int = 2 * 1024 * 1024,
        transientRetries: Int = TRANSIENT_RETRIES,
        suppressSessionExpired: Boolean = false,
    ): JsonObject {
        require(hashes.isNotEmpty()) { "No persisted query hashes configured for $operation" }
        val preferred = preferredHashByOperation[operation]?.takeIf { it in hashes }
        val orderedHashes =
            buildList {
                if (preferred != null) add(preferred)
                addAll(hashes.filter { it != preferred })
            }
        var lastError: PersistedQueryNotFoundException? = null
        for (hash in orderedHashes) {
            try {
                val result =
                    query(
                        operation = operation,
                        hash = hash,
                        variables = variables,
                        maxResponseBytes = maxResponseBytes,
                        transientRetries = transientRetries,
                        suppressSessionExpired = suppressSessionExpired,
                    )
                preferredHashByOperation[operation] = hash
                return result
            } catch (error: PersistedQueryNotFoundException) {
                lastError = error
            }
        }
        throw lastError ?: SpotifyException("$operation: Spotify returned GraphQL errors")
    }

    suspend fun listPlaylists(includeLikedSongs: Boolean = true): List<PlaylistMeta> {
        val result = ArrayList<PlaylistMeta>()
        var likedSongs: PlaylistMeta? = null
        val visitedFolders = HashSet<String>()

        suspend fun collect(
            folderUri: String?,
            path: List<String>,
        ) {
            var offset = 0
            while (true) {
                val parsed =
                    parseLibraryPage(
                        queryWithFallback(
                            "libraryV3",
                            Queries.LIBRARY_V3_HASHES,
                            libraryV3Variables(folderUri, offset, PAGE_SIZE),
                        ),
                        path,
                    )
                result.addAll(parsed.playlists)
                for ((uri, name) in parsed.folders) {
                    if (visitedFolders.add(uri)) collect(uri, path + name)
                }
                if (parsed.likedSongs != null) likedSongs = parsed.likedSongs
                offset += PAGE_SIZE
                if (parsed.totalCount <= 0 || offset >= parsed.totalCount) break
            }
        }

        collect(null, emptyList())
        if (includeLikedSongs) likedSongs?.let { result.add(0, it) }
        Log.info("Loaded ${result.size} Spotify playlists")
        return result
    }

    suspend fun playlistTracksStrictForSync(
        uri: String,
        onProgress: ((loaded: Int, total: Int) -> Unit)? = null,
    ): PlaylistSyncSnapshot {
        if (!uri.startsWith("spotify:playlist:") || uri.length <= "spotify:playlist:".length) {
            throw SpotifyException("fetchPlaylistContents: expected a concrete Spotify playlist URI")
        }
        val output = ArrayList<TrackItem>()
        var expectedTotal: Int? = null
        var offset = 0
        var pages = 0
        val seenPages = HashSet<String>()
        val seenUids = HashSet<String>()
        while (true) {
            if (++pages > 10_000) throw SpotifyException("fetchPlaylistContents: playlist pagination is too long")
            val page =
                queryWithFallback(
                    "fetchPlaylistContents",
                    Queries.PLAYLIST_CONTENTS_HASHES,
                    buildJsonObject {
                        put("uri", uri)
                        put("offset", offset)
                        put("limit", PAGE_SIZE)
                        put("includeEpisodeContentRatingsV2", true)
                    },
                )
            val parsed =
                when (val strict = parsePlaylistContentsPageStrict(page, uri)) {
                    is StrictPlaylistContentsPage.Rejected -> throw SpotifyException("fetchPlaylistContents: ${strict.reason}")
                    is StrictPlaylistContentsPage.Complete -> strict
                }
            val total = expectedTotal ?: parsed.totalCount.also { expectedTotal = it }
            if (parsed.totalCount != total) {
                throw SpotifyException("fetchPlaylistContents: totalCount changed during pagination")
            }
            val remaining = total - output.size
            val expectedPageSize = minOf(PAGE_SIZE, remaining)
            if (parsed.tracks.size != expectedPageSize) {
                throw SpotifyException("fetchPlaylistContents: unexpected page size")
            }
            for (track in parsed.tracks) {
                val uid = track.uid?.takeIf { it.isNotBlank() } ?: continue
                if (!seenUids.add(uid)) throw SpotifyException("fetchPlaylistContents: repeated occurrence")
            }
            val pageSignature =
                parsed.tracks.joinToString("\u0001") { track ->
                    listOf(
                        track.uri,
                        track.uid.orEmpty(),
                        track.name,
                        track.artists.joinToString("\u0002"),
                        track.album.orEmpty(),
                        track.durationMs?.toString().orEmpty(),
                    ).joinToString("\u0003")
                }
            if (expectedPageSize > 0 && !seenPages.add(pageSignature)) {
                throw SpotifyException("fetchPlaylistContents: repeated playlist page")
            }
            output.addAll(parsed.tracks)
            onProgress?.invoke(output.size, total)
            if (output.size == total) break
            offset += parsed.tracks.size
        }
        return PlaylistSyncSnapshot(totalCount = expectedTotal ?: 0, tracks = reindex(output))
    }

    suspend fun playlistTracks(
        uri: String,
        maxTracks: Int = Int.MAX_VALUE,
        onProgress: ((loaded: Int, total: Int) -> Unit)? = null,
    ): List<TrackItem> {
        require(maxTracks >= 0) { "maxTracks must not be negative" }
        if (maxTracks == 0) return emptyList()
        val output = ArrayList<TrackItem>()
        var offset = 0
        while (true) {
            val page =
                queryWithFallback(
                    "fetchPlaylistContents",
                    Queries.PLAYLIST_CONTENTS_HASHES,
                    buildJsonObject {
                        put("uri", uri)
                        put("offset", offset)
                        put("limit", PAGE_SIZE)
                        put("includeEpisodeContentRatingsV2", true)
                    },
                )
            val (items, total) = parsePlaylistContentsPage(page)
            output.addAll(items)
            onProgress?.invoke(output.size.coerceAtMost(maxTracks), total)
            offset += PAGE_SIZE
            if (items.isEmpty() || total <= 0 || output.size >= total || output.size >= maxTracks) break
        }
        return reindex(output.take(maxTracks))
    }

    suspend fun likedSongs(
        maxTracks: Int = Int.MAX_VALUE,
        onProgress: ((loaded: Int, total: Int) -> Unit)? = null,
    ): List<TrackItem> {
        require(maxTracks >= 0) { "maxTracks must not be negative" }
        if (maxTracks == 0) return emptyList()
        val output = ArrayList<TrackItem>()
        var offset = 0
        while (true) {
            val page =
                queryWithFallback(
                    "fetchLibraryTracks",
                    Queries.LIBRARY_TRACKS_HASHES,
                    buildJsonObject {
                        put("offset", offset)
                        put("limit", PAGE_SIZE)
                    },
                )
            val (items, total) = parseLikedSongsPage(page)
            output.addAll(items)
            onProgress?.invoke(output.size.coerceAtMost(maxTracks), total)
            offset += PAGE_SIZE
            if (items.isEmpty() || total <= 0 || output.size >= total || output.size >= maxTracks) break
        }
        return reindex(output.take(maxTracks))
    }

    suspend fun profile(): AccountProfile =
        parseProfile(queryWithFallback("profileAttributes", Queries.PROFILE_ATTRIBUTES_HASHES, buildJsonObject {}))

    suspend fun savedAlbums(onProgress: ((loaded: Int, total: Int) -> Unit)? = null): List<SavedAlbum> {
        ensureAuth()
        val albums = ArrayList<SavedAlbum>()
        var url = "https://api.spotify.com/v1/me/albums?limit=$PAGE_SIZE&offset=0"
        val visited = hashSetOf<String>()
        while (url.isNotBlank() && visited.add(url)) {
            val root = webApiGet(url, "savedAlbums")
            val items = root["items"] as? JsonArray ?: break
            items.forEach { item ->
                ((item as? JsonObject)?.get("album") as? JsonObject)?.let(::parseSavedAlbum)?.let(albums::add)
            }
            val total = (root["total"] as? JsonPrimitive)?.content?.toIntOrNull() ?: albums.size
            onProgress?.invoke(albums.size, total)
            url = (root["next"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (url.isBlank() || albums.size >= total) break
        }
        Log.info("Loaded ${albums.size} Spotify saved albums")
        return albums
    }

    suspend fun followedArtists(onProgress: ((loaded: Int, total: Int) -> Unit)? = null): List<FollowedArtist> {
        ensureAuth()
        val artists = ArrayList<FollowedArtist>()
        var url = "https://api.spotify.com/v1/me/following?type=artist&limit=$PAGE_SIZE"
        val visited = hashSetOf<String>()
        while (url.isNotBlank() && visited.add(url)) {
            val root = webApiGet(url, "followedArtists")
            val page = root["artists"] as? JsonObject ?: break
            val items = page["items"] as? JsonArray ?: break
            items.forEach { item ->
                (item as? JsonObject)?.let(::parseFollowedArtist)?.let(artists::add)
            }
            val total = (page["total"] as? JsonPrimitive)?.content?.toIntOrNull() ?: artists.size
            onProgress?.invoke(artists.size, total)
            url = (page["next"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (url.isBlank() || artists.size >= total) break
        }
        Log.info("Loaded ${artists.size} followed Spotify artists")
        return artists
    }

    private suspend fun webApiGet(
        url: String,
        operation: String,
    ): JsonObject {
        var attempt = 0
        var lastStatus = 0
        var lastBody: String? = null
        while (attempt < TRANSIENT_RETRIES) {
            val accessToken = currentSession.accessToken ?: throw SpotifyAuthException("not logged in (no access token)")
            val retry = attempt > 0
            val response =
                api.get(url, 4 * 1024 * 1024) {
                    val expected =
                        buildSet {
                            if (retry) addAll(TRANSIENT_STATUS_CODES)
                            add(401)
                        }
                    attributes.put(ExpectedHttpFailureStatusCodes, expected)
                    headers {
                        append(HttpHeaders.Accept, "application/json")
                        append(HttpHeaders.Authorization, "Bearer $accessToken")
                    }
                }
            lastStatus = response.status.value
            lastBody = response.body
            if (lastStatus == 401) {
                throw SpotifySessionExpiredException("$operation: Spotify session expired", httpFailureLogged = true)
            }
            if (lastStatus in TRANSIENT_STATUS_CODES && attempt + 1 < TRANSIENT_RETRIES) {
                val wait = response.retryAfter() ?: (2L shl attempt).seconds
                if (wait <= MAX_RETRY_AFTER) delay(wait)
                attempt++
                continue
            }
            if (lastStatus >= 400) {
                throw SpotifyException("$operation: HTTP $lastStatus", httpFailureLogged = true)
            }
            val body = lastBody ?: throw SpotifyException("$operation: response too large")
            return json.parseToJsonElement(body).jsonObject
        }
        throw SpotifyException("$operation: HTTP $lastStatus", httpFailureLogged = true)
    }

    private fun parseSavedAlbum(album: JsonObject): SavedAlbum? {
        val name = (album["name"] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) ?: return null
        return SavedAlbum(
            uri = (album["uri"] as? JsonPrimitive)?.contentOrNull,
            name = decodeHtmlEntities(name),
            artists =
                (album["artists"] as? JsonArray)
                    .orEmpty()
                    .mapNotNull { artist ->
                        ((artist as? JsonObject)?.get("name") as? JsonPrimitive)
                            ?.contentOrNull
                            ?.let(::decodeHtmlEntities)
                    },
            image =
                ((album["images"] as? JsonArray)?.firstOrNull() as? JsonObject)
                    ?.let { (it["url"] as? JsonPrimitive)?.contentOrNull },
        )
    }

    private fun parseFollowedArtist(artist: JsonObject): FollowedArtist? {
        val name = (artist["name"] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) ?: return null
        return FollowedArtist(
            uri = (artist["uri"] as? JsonPrimitive)?.contentOrNull,
            name = decodeHtmlEntities(name),
            image =
                ((artist["images"] as? JsonArray)?.firstOrNull() as? JsonObject)
                    ?.let { (it["url"] as? JsonPrimitive)?.contentOrNull },
        )
    }

    suspend fun export(includeLikedSongs: Boolean = true): LibraryExport {
        ensureAuth()
        val exported =
            listPlaylists(includeLikedSongs).map { playlist ->
                val tracks =
                    when (playlist.source) {
                        PlaylistSource.LIKED_SONGS -> likedSongs()
                        PlaylistSource.PLAYLIST -> playlistTracks(playlist.uri)
                    }
                Log.info("Loaded ${tracks.size} tracks for an export playlist")
                ExportedPlaylist(
                    uri = playlist.uri,
                    name = playlist.name,
                    owner = playlist.owner,
                    description = playlist.description,
                    image = playlist.image,
                    folderPath = playlist.folderPath,
                    source = playlist.source,
                    tracks = tracks,
                )
            }
        return LibraryExport(
            generatedAt = Instant.now().toString(),
            account = runCatching { profile() }.getOrElse { AccountProfile() },
            totalPlaylists = exported.size,
            totalTracks = exported.sumOf { it.tracks.size },
            playlists = exported,
        )
    }

    override fun close() {
        http.close()
    }

    private fun libraryV3Variables(
        folderUri: String?,
        offset: Int,
        limit: Int,
    ): JsonObject =
        buildJsonObject {
            put("filters", buildJsonArray {})
            put("order", JsonNull)
            put("textFilter", "")
            put("features", buildJsonArray { Queries.LIBRARY_FEATURES.forEach(::add) })
            put("limit", limit)
            put("offset", offset)
            put("flatten", false)
            put("expandedFolders", buildJsonArray {})
            put("folderUri", folderUri?.let(::JsonPrimitive) ?: JsonNull)
            put("includeFoldersWhenFlattening", true)
        }

    private fun TextResponse.retryAfter(): Duration? = headers[HttpHeaders.RetryAfter]?.toLongOrNull()?.takeIf { it >= 0 }?.seconds

    private fun reindex(tracks: List<TrackItem>): List<TrackItem> = tracks.mapIndexed { index, track -> track.copy(position = index + 1) }
}
