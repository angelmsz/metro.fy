package com.metrolist.shared.playlistimport

import com.metrolist.shared.playback.PlaybackHttpStatusCarrier
import com.metrolist.shared.youtube.playback.retryAfterDelayMs
import io.ktor.client.HttpClient
import io.ktor.client.call.HttpClientCall
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.api.Send
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.request.HttpSendPipeline
import io.ktor.client.statement.HttpReceivePipeline
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.encodedPath
import io.ktor.util.pipeline.PipelinePhase
import io.ktor.utils.io.InternalAPI
import io.ktor.utils.io.cancel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlin.concurrent.Volatile
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.time.Clock

class ImportHttpException(
    val statusCode: Int? = null,
    val retryAfterHeader: String? = null,
    val retryAfterMs: Long? = null,
    val contentType: String? = null,
    val location: String? = null,
    val isBlockResponse: Boolean = false,
    message: String,
    cause: Throwable? = null,
) : IllegalStateException(message, cause),
    PlaybackHttpStatusCarrier {
    override val playbackHttpStatusCode: Int?
        get() = statusCode
}

class ImportHttpAttemptTracker {
    @Volatile
    var lastStatusCode: Int? = null

    @Volatile
    var lastRetryAfterHeader: String? = null

    @Volatile
    var lastRetryAfterMs: Long? = null

    @Volatile
    var lastContentType: String? = null

    @Volatile
    var lastLocation: String? = null

    @Volatile
    var lastContentLength: Long? = null

    @Volatile
    var httpRequestCount: Int = 0

    fun resetAttempt() {
        lastStatusCode = null
        lastRetryAfterHeader = null
        lastRetryAfterMs = null
        lastContentType = null
        lastLocation = null
        lastContentLength = null
    }
}

class ImportHttpAttemptContext(
    val tracker: ImportHttpAttemptTracker,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ImportHttpAttemptContext>
}

private val ImportHttpEarlyGuardPhase = PipelinePhase("ImportHttpEarlyGuard")
private val ImportEngineAfterExecutePhase = PipelinePhase("ImportEngineAfterExecute")

/**
 * Engine-level guard so InnerTube's anonymous/isolated clients (which construct fresh `HttpClient(engine)`
 * instances without copying plugins from `createHttpClient()`) still record real HTTP status / `Retry-After`
 * and abort YouTube HTML/block responses before Ktor's `SaveBodyPlugin` can throw a bare `Content-Length mismatch`.
 */
class ImportGuardedHttpEngine(
    private val delegate: HttpClientEngine,
) : HttpClientEngine by delegate {
    @InternalAPI
    override fun install(client: HttpClient) {
        delegate.install(client)
        client.sendPipeline.intercept(HttpSendPipeline.Before) {
            val tracker = currentCoroutineContext()[ImportHttpAttemptContext]?.tracker ?: return@intercept
            tracker.httpRequestCount++
            tracker.resetAttempt()
        }
        client.sendPipeline.insertPhaseAfter(HttpSendPipeline.Engine, ImportEngineAfterExecutePhase)
        client.sendPipeline.intercept(ImportEngineAfterExecutePhase) { subject ->
            val tracker = currentCoroutineContext()[ImportHttpAttemptContext]?.tracker ?: return@intercept
            val call = subject as? HttpClientCall ?: return@intercept
            val response = call.response
            val status = response.status.value
            val retryAfterHeader = response.headers[HttpHeaders.RetryAfter]
            val contentType = response.headers[HttpHeaders.ContentType]
            val location = response.headers[HttpHeaders.Location]
            val contentLength = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()

            tracker.lastStatusCode = status
            tracker.lastRetryAfterHeader = retryAfterHeader
            tracker.lastRetryAfterMs = retryAfterDelayMs(retryAfterHeader, Clock.System.now().toEpochMilliseconds())
            tracker.lastContentType = contentType
            tracker.lastLocation = location
            tracker.lastContentLength = contentLength

            val url = call.request.url
            val host = url.host
            val isYouTubeRequest =
                host == "music.youtube.com" ||
                    host == "youtube.com" ||
                    host == "www.youtube.com" ||
                    host == "youtubei.googleapis.com" ||
                    url.encodedPath.contains("youtubei/v1/")
            val isHtml = contentType?.contains("text/html", ignoreCase = true) == true
            val isSorryRedirect =
                status in 300..399 && location?.contains("sorry", ignoreCase = true) == true
            val isBlocked = status in setOf(403, 429) || isSorryRedirect || isHtml
            if (isYouTubeRequest && isBlocked) {
                runCatching { response.bodyAsChannel().cancel(null) }
                throw buildImportHttpException(
                    prefix = "YouTube import blocked with",
                    statusCode = status,
                    retryAfterHeader = retryAfterHeader,
                    contentType = contentType,
                    location = location,
                    contentLength = contentLength,
                )
            }
        }
    }
}

internal val ImportHttpGuard =
    createClientPlugin("ImportHttpGuard") {
        // Insert a phase strictly BEFORE HttpReceivePipeline.Before so this runs ahead of Ktor's
        // built-in SaveBodyPlugin (which otherwise validates Content-Length and erases status/Retry-After).
        client.receivePipeline.insertPhaseBefore(HttpReceivePipeline.Before, ImportHttpEarlyGuardPhase)
        client.receivePipeline.intercept(ImportHttpEarlyGuardPhase) { response ->
            val tracker =
                currentCoroutineContext()[ImportHttpAttemptContext]?.tracker
                    ?: return@intercept

            val status = response.status.value
            val retryAfterHeader = response.headers[HttpHeaders.RetryAfter]
            val contentType = response.headers[HttpHeaders.ContentType]
            val location = response.headers[HttpHeaders.Location]
            val contentLength = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()

            tracker.lastStatusCode = status
            tracker.lastRetryAfterHeader = retryAfterHeader
            tracker.lastRetryAfterMs = retryAfterDelayMs(retryAfterHeader, Clock.System.now().toEpochMilliseconds())
            tracker.lastContentType = contentType
            tracker.lastLocation = location
            tracker.lastContentLength = contentLength

            val url = response.call.request.url
            val host = url.host
            val isYouTubeRequest =
                host == "music.youtube.com" ||
                    host == "youtube.com" ||
                    host == "www.youtube.com" ||
                    host == "youtubei.googleapis.com" ||
                    url.encodedPath.contains("youtubei/v1/")
            val isHtml = contentType?.contains("text/html", ignoreCase = true) == true
            val isSorryRedirect =
                status in 300..399 && location?.contains("sorry", ignoreCase = true) == true
            val isBlocked = status in setOf(403, 429) || isSorryRedirect || isHtml
            if (isYouTubeRequest && isBlocked) {
                runCatching { response.bodyAsChannel().cancel(null) }
                throw buildImportHttpException(
                    prefix = "YouTube import blocked with",
                    statusCode = status,
                    retryAfterHeader = retryAfterHeader,
                    contentType = contentType,
                    location = location,
                    contentLength = contentLength,
                )
            }
        }

        on(Send) { request ->
            val tracker =
                currentCoroutineContext()[ImportHttpAttemptContext]?.tracker
                    ?: return@on proceed(request)
            tracker.httpRequestCount++
            tracker.resetAttempt()

            try {
                proceed(request)
            } catch (error: CancellationException) {
                throw error
            } catch (error: ImportHttpException) {
                throw error
            } catch (error: Exception) {
                if (tracker.lastStatusCode != null || tracker.lastContentType != null) {
                    throw enrichImportHttpError(error, tracker)
                }
                throw error
            }
        }
    }

internal fun enrichImportHttpError(
    error: Throwable,
    tracker: ImportHttpAttemptTracker,
): Throwable {
    if (error is ImportHttpException) return error
    val status = tracker.lastStatusCode
    val contentType = tracker.lastContentType
    val errorMessage = error.message.orEmpty()
    val contentLengthMismatch = errorMessage.contains("content-length mismatch", ignoreCase = true)
    if (status != null &&
        (
            status !in 200..299 ||
                contentType?.contains("text/html", ignoreCase = true) == true ||
                contentLengthMismatch
        )
    ) {
        return buildImportHttpException(
            prefix = "Import HTTP request failed with",
            statusCode = status,
            retryAfterHeader = tracker.lastRetryAfterHeader,
            contentType = contentType,
            location = tracker.lastLocation,
            contentLength = tracker.lastContentLength,
            cause = error,
        )
    }
    if (status == null && contentLengthMismatch) {
        return ImportHttpException(
            contentType = contentType,
            isBlockResponse = true,
            message = "Import response truncated (${error.message})",
            cause = error,
        )
    }
    return error
}

internal fun buildImportHttpException(
    prefix: String,
    statusCode: Int,
    retryAfterHeader: String? = null,
    contentType: String? = null,
    location: String? = null,
    contentLength: Long? = null,
    cause: Throwable? = null,
    nowMs: Long = Clock.System.now().toEpochMilliseconds(),
): ImportHttpException {
    val retryAfterMs = retryAfterDelayMs(retryAfterHeader, nowMs)
    val isHtml = contentType?.contains("text/html", ignoreCase = true) == true
    val isSorryRedirect =
        statusCode in 300..399 && location?.contains("sorry", ignoreCase = true) == true
    val isBlockResponse = statusCode in setOf(403, 429) || isSorryRedirect || isHtml
    val message =
        buildString {
            append(prefix)
            append(" HTTP ")
            append(statusCode)
            if (isSorryRedirect) append(" (sorry redirect)")
            contentType?.takeIf { it.isNotBlank() }?.let {
                append(", content-type=")
                append(it)
            }
            retryAfterHeader?.takeIf { it.isNotBlank() }?.let {
                append(", retry-after=")
                append(it)
            }
            contentLength?.let {
                append(", content-length=")
                append(it)
            }
            cause?.message?.trim()?.takeIf { it.isNotEmpty() }?.let {
                append(", ")
                append(it.replace(Regex("\\s+"), " "))
            }
        }
    return ImportHttpException(
        statusCode = statusCode,
        retryAfterHeader = retryAfterHeader,
        retryAfterMs = retryAfterMs,
        contentType = contentType,
        location = location,
        isBlockResponse = isBlockResponse,
        message = message,
        cause = cause,
    )
}
