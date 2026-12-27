package com.metrolist.shared.playlistimport

import com.metrolist.shared.settings.Settings
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds

enum class ImportPriority {
    MANUAL,
    BACKGROUND,
}

class ImportRateLimitController(
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val delayMs: suspend (Long) -> Unit = { delay(it.milliseconds) },
    private val jitterMs: (Long, Long) -> Long = { from, until -> Random.nextLong(from, until) },
    private val isNetworkConnected: (() -> Boolean)? = null,
    private val maxTransientAttempts: Int = DEFAULT_MAX_TRANSIENT_ATTEMPTS,
    private val onRequestCompleted: ((durationMs: Long, error: Throwable?) -> Unit)? = null,
    private val loadPersistedCooldown: (() -> Pair<Long, Int>)? = null,
    private val savePersistedCooldown: ((untilMs: Long, strikes: Int) -> Unit)? = null,
) {
    @Volatile
    var debugBlockLogger: ((String) -> Unit)? = null

    enum class CircuitState {
        CLOSED,
        OPEN,
        HALF_OPEN,
        WAITING_FOR_NETWORK,
    }

    private data class Permit(
        val isCanary: Boolean,
        val needsSessionRotation: Boolean,
        val rotationEpoch: Long,
    )

    private sealed interface AcquireDecision {
        data class Granted(
            val permit: Permit,
        ) : AcquireDecision

        data class WaitDelay(
            val delayMs: Long,
            val cooldownReportAt: Long? = null,
        ) : AcquireDecision

        data class WaitSignal(
            val signal: CompletableDeferred<Unit>,
        ) : AcquireDecision
    }

    private val mutex = Mutex()
    private val concurrencyState = MutableStateFlow(INITIAL_CONCURRENCY)
    private val circuitStateFlow = MutableStateFlow(CircuitState.CLOSED)
    private val throttleHitsState = MutableStateFlow(0)
    private val rateState = MutableStateFlow(INITIAL_RATE_PER_SEC)
    private val cooldownState = MutableStateFlow(0L)
    private val manualActiveState = MutableStateFlow(false)

    private var state: CircuitState = CircuitState.CLOSED
    private var currentRatePerSec: Double = INITIAL_RATE_PER_SEC
    private var adaptiveCeilingRatePerSec: Double = MAX_RATE_PER_SEC
    private var targetConcurrency: Int = INITIAL_CONCURRENCY
    private var activeRequests: Int = 0
    private var consecutiveSuccesses: Int = 0
    private var nextPermitMs: Long = 0L
    private var openStrikes: Int = 0
    private var cooldownUntilMs: Long = 0L
    private var openEpoch: Long = 0L
    private var rotatedOpenEpoch: Long = -1L
    private var halfOpenCanaryInFlight: Boolean = false
    private var halfOpenCanaryDone: CompletableDeferred<Unit>? = null
    private var slotReleasedSignal: CompletableDeferred<Unit>? = null
    private var manualScopeDepth: Int = 0
    private var activeManualRequests: Int = 0
    private var manualReleasedSignal: CompletableDeferred<Unit>? = null
    private var sessionRequestCount: Int = 0

    @Volatile
    private var largeImportMode: Boolean = false

    @Volatile
    private var lockedAfterBlock: Boolean = false
    private var breatherRequestCounter: Int = 0
    private val sessionRequestCountState = MutableStateFlow(0)
    private val openStrikesState = MutableStateFlow(0)

    val isLargeImportMode: Boolean
        get() = largeImportMode

    val isLockedAfterBlock: Boolean
        get() = lockedAfterBlock

    val currentConcurrency: Int
        get() = concurrencyState.value

    val currentSessionRequestCount: Int
        get() = sessionRequestCountState.value

    val currentOpenStrikes: Int
        get() = openStrikesState.value

    val currentState: CircuitState
        get() = circuitStateFlow.value

    val throttleHitCount: Int
        get() = throttleHitsState.value

    val currentRatePerSecond: Double
        get() = rateState.value

    val currentCooldownUntilMs: Long
        get() = cooldownState.value

    val configuredMaxTransientAttempts: Int
        get() = maxTransientAttempts

    fun isManualActive(): Boolean = manualActiveState.value

    fun isUnderThrottlePressure(): Boolean =
        currentState == CircuitState.OPEN ||
            currentState == CircuitState.HALF_OPEN ||
            currentRatePerSecond <= HALF_OPEN_RECOVERY_RATE_PER_SEC ||
            nowMs() < currentCooldownUntilMs

    fun isConnected(): Boolean = isCurrentlyConnected()

    suspend fun <T> withManualPriority(block: suspend () -> T): T {
        mutex.withLock {
            manualScopeDepth++
            updateManualActive()
        }
        try {
            return block()
        } finally {
            withContext(NonCancellable) {
                mutex.withLock {
                    if (manualScopeDepth > 0) {
                        manualScopeDepth--
                    }
                    releaseManualIfIdle()
                }
            }
        }
    }

    suspend fun reset() {
        mutex.withLock {
            updateState(CircuitState.CLOSED)
            updateRate(INITIAL_RATE_PER_SEC)
            adaptiveCeilingRatePerSec = MAX_RATE_PER_SEC
            updateConcurrency(INITIAL_CONCURRENCY)
            consecutiveSuccesses = 0
            nextPermitMs = 0L
            setOpenStrikes(0)
            largeImportMode = false
            lockedAfterBlock = false
            breatherRequestCounter = 0
            sessionRequestCount = 0
            sessionRequestCountState.value = 0
            updateCooldown(0L)
            openEpoch++
            rotatedOpenEpoch = -1L
            halfOpenCanaryInFlight = false
            halfOpenCanaryDone?.complete(Unit)
            halfOpenCanaryDone = null
            slotReleasedSignal?.complete(Unit)
            slotReleasedSignal = null
            throttleHitsState.value = 0
            savePersistedCooldown?.invoke(0L, 0)
        }
    }

    suspend fun beginImportSession(expectedUncachedTracks: Int) {
        mutex.withLock {
            hydratePersistedCooldownLocked()
            val now = nowMs()
            if (expectedUncachedTracks >= LARGE_IMPORT_TRACK_THRESHOLD) {
                largeImportMode = true
                updateRate(minOf(currentRatePerSec, LARGE_IMPORT_RATE_PER_SEC))
                adaptiveCeilingRatePerSec = minOf(adaptiveCeilingRatePerSec, LARGE_IMPORT_RATE_PER_SEC)
                updateConcurrency(LARGE_IMPORT_CONCURRENCY)
            } else if (now >= cooldownUntilMs && openStrikes == 0) {
                largeImportMode = false
                lockedAfterBlock = false
            }
            breatherRequestCounter = 0
        }
    }

    fun isTransientOrThrottleError(error: Throwable): Boolean = Companion.isTransientOrThrottleError(error)

    fun isRateLimitOrBlockError(error: Throwable): Boolean = Companion.isRateLimitOrBlockError(error)

    fun extractRetryAfterMs(error: Throwable): Long? = Companion.extractRetryAfterMs(error)

    suspend fun <T> execute(
        onRotateSession: suspend () -> Unit = {},
        onCooldown: (resumeAtEpochMs: Long) -> Unit = {},
        priority: ImportPriority = ImportPriority.MANUAL,
        maxAttempts: Int = maxTransientAttempts,
        failFastOnBlock: Boolean = false,
        block: suspend () -> T,
    ): T {
        val isManual = priority == ImportPriority.MANUAL
        if (isManual) {
            mutex.withLock {
                activeManualRequests++
                updateManualActive()
            }
        }
        try {
            var transientAttempts = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                val permit = acquirePermit(priority, onCooldown)
                var outcomeRecorded = false
                try {
                    if (permit.needsSessionRotation) {
                        onRotateSession()
                        withContext(NonCancellable) {
                            markSessionRotated(permit.rotationEpoch)
                        }
                    }
                    val requestStartMs = nowMs()
                    val result =
                        try {
                            block().also {
                                onRequestCompleted?.invoke((nowMs() - requestStartMs).coerceAtLeast(0L), null)
                            }
                        } catch (error: Throwable) {
                            if (error !is CancellationException) {
                                onRequestCompleted?.invoke((nowMs() - requestStartMs).coerceAtLeast(0L), error)
                            }
                            throw error
                        }
                    withContext(NonCancellable) {
                        recordSuccess(permit)
                    }
                    outcomeRecorded = true
                    return result
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    if (!isCurrentlyConnected()) {
                        // Offline or Doze drops are never counted against a track's retry budget.
                        withContext(NonCancellable) {
                            recordNetworkDrop(permit)
                        }
                        outcomeRecorded = true
                        onCooldown(nowMs() + NETWORK_WAIT_REPORT_MS)
                        continue
                    }
                    if (!isTransientOrThrottleError(error)) {
                        throw error
                    }
                    val isBlockError = isRateLimitOrBlockError(error)
                    val retryAfterMs = extractRetryAfterMs(error)
                    val resumeAt =
                        withContext(NonCancellable) {
                            recordTransientFailure(permit, isBlockError, retryAfterMs, error)
                        }
                    outcomeRecorded = true
                    if (resumeAt != null) {
                        onCooldown(resumeAt)
                    }
                    if (isBlockError && failFastOnBlock) {
                        throw error
                    }
                    transientAttempts++
                    if (transientAttempts >= maxAttempts) {
                        throw error
                    }
                } finally {
                    withContext(NonCancellable) {
                        releasePermit(permit, outcomeRecorded)
                    }
                }
            }
        } finally {
            if (isManual) {
                withContext(NonCancellable) {
                    mutex.withLock {
                        if (activeManualRequests > 0) {
                            activeManualRequests--
                        }
                        releaseManualIfIdle()
                    }
                }
            }
        }
    }

    private suspend fun acquirePermit(
        priority: ImportPriority,
        onCooldown: (resumeAtEpochMs: Long) -> Unit,
    ): Permit {
        while (true) {
            currentCoroutineContext().ensureActive()
            if (!isCurrentlyConnected()) {
                waitForNetwork(onCooldown)
                continue
            }

            val decision: AcquireDecision =
                mutex.withLock {
                    hydratePersistedCooldownLocked()
                    if (priority == ImportPriority.BACKGROUND && (manualScopeDepth > 0 || activeManualRequests > 0)) {
                        val signal =
                            manualReleasedSignal
                                ?: CompletableDeferred<Unit>().also { manualReleasedSignal = it }
                        AcquireDecision.WaitSignal(signal)
                    } else {
                        if (state == CircuitState.WAITING_FOR_NETWORK) {
                            updateState(
                                if (openStrikes > 0) CircuitState.OPEN else CircuitState.CLOSED,
                            )
                        }

                        when (state) {
                            CircuitState.OPEN -> {
                                val now = nowMs()
                                val remaining = cooldownUntilMs - now
                                if (remaining > 0L) {
                                    AcquireDecision.WaitDelay(
                                        delayMs = remaining + jitterMs(OPEN_JITTER_MIN_MS, OPEN_JITTER_MAX_EXCLUSIVE_MS),
                                        cooldownReportAt = cooldownUntilMs,
                                    )
                                } else {
                                    updateState(CircuitState.HALF_OPEN)
                                    halfOpenCanaryInFlight = true
                                    halfOpenCanaryDone = CompletableDeferred()
                                    activeRequests++
                                    incrementSessionRequests()
                                    AcquireDecision.Granted(
                                        Permit(
                                            isCanary = true,
                                            needsSessionRotation = rotatedOpenEpoch != openEpoch,
                                            rotationEpoch = openEpoch,
                                        ),
                                    )
                                }
                            }

                            CircuitState.HALF_OPEN -> {
                                if (!halfOpenCanaryInFlight) {
                                    halfOpenCanaryInFlight = true
                                    halfOpenCanaryDone = CompletableDeferred()
                                    activeRequests++
                                    incrementSessionRequests()
                                    AcquireDecision.Granted(
                                        Permit(
                                            isCanary = true,
                                            needsSessionRotation = rotatedOpenEpoch != openEpoch,
                                            rotationEpoch = openEpoch,
                                        ),
                                    )
                                } else {
                                    val signal = halfOpenCanaryDone ?: CompletableDeferred<Unit>().also { halfOpenCanaryDone = it }
                                    AcquireDecision.WaitSignal(signal)
                                }
                            }

                            CircuitState.CLOSED -> {
                                val sustained = sessionRequestCount >= SUSTAINED_REQUEST_THRESHOLD
                                val effectiveConcurrency =
                                    if (priority == ImportPriority.BACKGROUND ||
                                        largeImportMode ||
                                        lockedAfterBlock ||
                                        sustained
                                    ) {
                                        1
                                    } else {
                                        targetConcurrency
                                    }
                                if (activeRequests >= effectiveConcurrency) {
                                    val signal = slotReleasedSignal ?: CompletableDeferred<Unit>().also { slotReleasedSignal = it }
                                    AcquireDecision.WaitSignal(signal)
                                } else {
                                    val now = nowMs()
                                    if (
                                        (largeImportMode || sustained) &&
                                        breatherRequestCounter >= BREATHER_EVERY_REQUESTS
                                    ) {
                                        breatherRequestCounter = 0
                                        val breatherMs =
                                            BREATHER_DURATION_MS + jitterMs(0L, BREATHER_JITTER_MAX_MS).coerceAtLeast(0L)
                                        nextPermitMs = maxOf(now, nextPermitMs) + breatherMs
                                        AcquireDecision.WaitDelay(delayMs = (nextPermitMs - now).coerceAtLeast(1L))
                                    } else {
                                        val remaining = nextPermitMs - now
                                        if (remaining > 0L) {
                                            AcquireDecision.WaitDelay(delayMs = remaining)
                                        } else {
                                            var effectiveRate =
                                                if (priority == ImportPriority.BACKGROUND) {
                                                    minOf(currentRatePerSec, BACKGROUND_MAX_RATE_PER_SEC, adaptiveCeilingRatePerSec)
                                                } else {
                                                    minOf(currentRatePerSec, adaptiveCeilingRatePerSec)
                                                }
                                            if (largeImportMode || sustained) {
                                                effectiveRate = minOf(effectiveRate, LARGE_IMPORT_RATE_PER_SEC)
                                            }
                                            if (sustained) {
                                                effectiveRate = minOf(effectiveRate, SUSTAINED_MAX_RATE_PER_SEC)
                                            }
                                            if (lockedAfterBlock) {
                                                effectiveRate = minOf(effectiveRate, POST_BLOCK_MAX_RATE_PER_SEC)
                                            }
                                            val baseIntervalMs = (1000.0 / effectiveRate).toLong().coerceAtLeast(1L)
                                            val organicJitterMs =
                                                if (baseIntervalMs > 10L) {
                                                    jitterMs(0L, maxOf(1L, baseIntervalMs / 5))
                                                } else {
                                                    0L
                                                }
                                            val intervalMs = (baseIntervalMs + organicJitterMs).coerceAtLeast(1L)
                                            nextPermitMs = maxOf(now, nextPermitMs) + intervalMs
                                            activeRequests++
                                            incrementSessionRequests()
                                            breatherRequestCounter++
                                            AcquireDecision.Granted(
                                                Permit(
                                                    isCanary = false,
                                                    needsSessionRotation = false,
                                                    rotationEpoch = openEpoch,
                                                ),
                                            )
                                        }
                                    }
                                }
                            }

                            CircuitState.WAITING_FOR_NETWORK -> {
                                AcquireDecision.WaitDelay(delayMs = NETWORK_POLL_INTERVAL_MS)
                            }
                        }
                    }
                }

            when (decision) {
                is AcquireDecision.Granted -> {
                    return decision.permit
                }

                is AcquireDecision.WaitSignal -> {
                    decision.signal.await()
                }

                is AcquireDecision.WaitDelay -> {
                    decision.cooldownReportAt?.let(onCooldown)
                    if (decision.delayMs > 0L) {
                        delayMs(decision.delayMs)
                    }
                }
            }
        }
    }

    private suspend fun waitForNetwork(onCooldown: (resumeAtEpochMs: Long) -> Unit) {
        mutex.withLock {
            updateState(CircuitState.WAITING_FOR_NETWORK)
        }
        onCooldown(nowMs() + NETWORK_WAIT_REPORT_MS)
        val customProbe = isNetworkConnected
        if (customProbe == null) {
            PlaybackNetworkStateStore.state.first { it.connected }
        } else {
            while (!customProbe()) {
                currentCoroutineContext().ensureActive()
                delayMs(NETWORK_POLL_INTERVAL_MS)
            }
        }
        mutex.withLock {
            if (state == CircuitState.WAITING_FOR_NETWORK) {
                updateState(if (openStrikes > 0) CircuitState.OPEN else CircuitState.CLOSED)
            }
        }
    }

    private suspend fun markSessionRotated(epoch: Long) {
        mutex.withLock {
            if (openEpoch == epoch) {
                rotatedOpenEpoch = epoch
            }
        }
    }

    private suspend fun recordSuccess(permit: Permit) {
        mutex.withLock {
            if (permit.isCanary) {
                // A single clean canary must not erase escalation strikes: if YouTube blocks again,
                // cooldowns keep growing instead of restarting from the base delay.
                consecutiveSuccesses = 0
                halfOpenCanaryInFlight = false
                updateState(CircuitState.CLOSED)
                updateRate(
                    minOf(currentRatePerSec, HALF_OPEN_RECOVERY_RATE_PER_SEC).coerceAtLeast(MIN_RATE_PER_SEC),
                )
                updateConcurrency(MIN_CONCURRENCY)
                nextPermitMs = nowMs()
                halfOpenCanaryDone?.complete(Unit)
                halfOpenCanaryDone = null
            } else if (state == CircuitState.CLOSED) {
                consecutiveSuccesses++
                if (consecutiveSuccesses >= STRIKE_RESET_SUCCESS_THRESHOLD && openStrikes > 0) {
                    setOpenStrikes(0)
                    savePersistedCooldown?.invoke(0L, 0)
                }
                if (consecutiveSuccesses >= RAMP_SUCCESS_THRESHOLD) {
                    consecutiveSuccesses = 0
                    if (!lockedAfterBlock && !largeImportMode) {
                        val maxAllowedRate = minOf(adaptiveCeilingRatePerSec, MAX_RATE_PER_SEC)
                        updateRate(
                            (currentRatePerSec + RATE_RAMP_STEP_PER_SEC)
                                .coerceAtMost(maxAllowedRate)
                                .coerceAtLeast(MIN_RATE_PER_SEC),
                        )
                        val maxAllowedConcurrency =
                            if (adaptiveCeilingRatePerSec < 3.0) 2 else MAX_CONCURRENCY
                        if (targetConcurrency < maxAllowedConcurrency) {
                            updateConcurrency(targetConcurrency + 1)
                        }
                    }
                }
            }
        }
    }

    private suspend fun recordNetworkDrop(permit: Permit) {
        mutex.withLock {
            updateState(CircuitState.WAITING_FOR_NETWORK)
            if (permit.isCanary) {
                halfOpenCanaryInFlight = false
                halfOpenCanaryDone?.complete(Unit)
                halfOpenCanaryDone = null
            }
        }
    }

    private suspend fun recordTransientFailure(
        permit: Permit,
        isThrottleError: Boolean,
        retryAfterMs: Long? = null,
        error: Throwable? = null,
    ): Long? =
        mutex.withLock {
            if (isThrottleError) {
                throttleHitsState.value += 1
                lockedAfterBlock = true
            }
            val now = nowMs()
            if (permit.isCanary) {
                halfOpenCanaryInFlight = false
                openStrikes++
                setOpenStrikes(openStrikes)
                openEpoch++
                if (isThrottleError) {
                    rotatedOpenEpoch = openEpoch
                }
                val baseCooldown =
                    if (isThrottleError) {
                        cooldownDurationForBlockStrike(openStrikes)
                    } else {
                        cooldownDurationForStrike(openStrikes)
                    }
                val cooldownMs = cooldownWithRetryAfter(baseCooldown, retryAfterMs)
                updateCooldown(now + cooldownMs)
                updateState(CircuitState.OPEN)
                if (isThrottleError) {
                    recordThrottleCutLocked()
                    persistBlockLocked()
                    logBlockLocked(error, retryAfterMs, cooldownMs)
                } else {
                    updateRate((currentRatePerSec * 0.5).coerceAtLeast(MIN_RATE_PER_SEC))
                    updateConcurrency(MIN_CONCURRENCY)
                }
                consecutiveSuccesses = 0
                halfOpenCanaryDone?.complete(Unit)
                halfOpenCanaryDone = null
                return@withLock cooldownUntilMs
            }

            // Avoid escalating strikes for sibling in-flight requests from the same pre-OPEN wave.
            if (state == CircuitState.OPEN && now < cooldownUntilMs) {
                if (isThrottleError) {
                    rotatedOpenEpoch = openEpoch
                }
                if (retryAfterMs != null && retryAfterMs > 0L) {
                    val baseCooldown =
                        if (isThrottleError) {
                            cooldownDurationForBlockStrike(openStrikes)
                        } else {
                            cooldownDurationForStrike(openStrikes)
                        }
                    val candidateUntil = now + cooldownWithRetryAfter(baseCooldown, retryAfterMs)
                    if (candidateUntil > cooldownUntilMs) {
                        updateCooldown(candidateUntil)
                    }
                }
                if (isThrottleError) {
                    persistBlockLocked()
                    logBlockLocked(error, retryAfterMs, (cooldownUntilMs - now).coerceAtLeast(0L))
                }
                return@withLock cooldownUntilMs
            }

            openStrikes = maxOf(1, openStrikes + 1)
            setOpenStrikes(openStrikes)
            openEpoch++
            if (isThrottleError) {
                rotatedOpenEpoch = openEpoch
            }
            val baseCooldown =
                if (isThrottleError) {
                    cooldownDurationForBlockStrike(openStrikes)
                } else {
                    cooldownDurationForStrike(openStrikes)
                }
            val cooldownMs = cooldownWithRetryAfter(baseCooldown, retryAfterMs)
            updateCooldown(now + cooldownMs)
            updateState(CircuitState.OPEN)
            if (isThrottleError) {
                recordThrottleCutLocked()
                persistBlockLocked()
                logBlockLocked(error, retryAfterMs, cooldownMs)
            } else {
                updateRate((currentRatePerSec * 0.5).coerceAtLeast(MIN_RATE_PER_SEC))
                updateConcurrency((targetConcurrency / 2).coerceAtLeast(MIN_CONCURRENCY))
            }
            consecutiveSuccesses = 0
            cooldownUntilMs
        }

    private fun cooldownWithRetryAfter(
        baseCooldownMs: Long,
        retryAfterMs: Long?,
    ): Long =
        if (retryAfterMs != null && retryAfterMs > 0L) {
            maxOf(baseCooldownMs, retryAfterMs.coerceIn(BASE_COOLDOWN_MS, MAX_RETRY_AFTER_COOLDOWN_MS))
        } else {
            baseCooldownMs
        }

    private fun recordThrottleCutLocked() {
        adaptiveCeilingRatePerSec =
            minOf(adaptiveCeilingRatePerSec, POST_BLOCK_MAX_RATE_PER_SEC)
        updateRate(
            minOf(currentRatePerSec * 0.65, POST_BLOCK_MAX_RATE_PER_SEC)
                .coerceAtLeast(MIN_RATE_PER_SEC),
        )
        updateConcurrency(MIN_CONCURRENCY)
    }

    private fun hydratePersistedCooldownLocked() {
        val loader = loadPersistedCooldown ?: return
        val (persistedUntil, persistedStrikes) =
            runCatching { loader() }.getOrDefault(0L to 0)
        val now = nowMs()
        if (persistedUntil > now && persistedUntil > cooldownUntilMs) {
            updateCooldown(persistedUntil)
            setOpenStrikes(maxOf(openStrikes, persistedStrikes, 1))
            rotatedOpenEpoch = openEpoch
            lockedAfterBlock = true
            adaptiveCeilingRatePerSec = minOf(adaptiveCeilingRatePerSec, POST_BLOCK_MAX_RATE_PER_SEC)
            updateRate(minOf(currentRatePerSec, POST_BLOCK_MAX_RATE_PER_SEC).coerceAtLeast(MIN_RATE_PER_SEC))
            updateConcurrency(MIN_CONCURRENCY)
            updateState(CircuitState.OPEN)
        } else if (persistedStrikes > 0 && openStrikes < persistedStrikes) {
            setOpenStrikes(persistedStrikes)
            lockedAfterBlock = true
            adaptiveCeilingRatePerSec = minOf(adaptiveCeilingRatePerSec, POST_BLOCK_MAX_RATE_PER_SEC)
            updateRate(minOf(currentRatePerSec, POST_BLOCK_MAX_RATE_PER_SEC).coerceAtLeast(MIN_RATE_PER_SEC))
            updateConcurrency(MIN_CONCURRENCY)
        }
    }

    private fun persistBlockLocked() {
        savePersistedCooldown?.invoke(cooldownUntilMs, openStrikes)
    }

    private fun logBlockLocked(
        error: Throwable?,
        retryAfterMs: Long?,
        cooldownMs: Long,
    ) {
        val logger = debugBlockLogger ?: return
        val httpError = error as? ImportHttpException
        val contentLength =
            httpError
                ?.message
                ?.substringAfter("content-length=", "")
                ?.takeWhile(Char::isDigit)
                ?.takeIf(String::isNotEmpty)
                ?: "unknown"
        val status = httpError?.statusCode?.toString() ?: "unknown"
        logger(
            "Import block: status=$status (HTTP $status) " +
                "contentType=${httpError?.contentType ?: "unknown"} contentLength=$contentLength " +
                "retryAfterMs=${retryAfterMs ?: -1L} sessionRequests=$sessionRequestCount " +
                "rate=${formatTwoDecimals(currentRatePerSec)} strikes=$openStrikes " +
                "cooldownSec=${cooldownMs / 1000L} until=$cooldownUntilMs",
        )
    }

    private fun formatTwoDecimals(value: Double): String {
        val scaled = (value * 100.0).roundToInt()
        val whole = scaled / 100
        val fraction = (scaled % 100).let { if (it < 0) -it else it }
        return "$whole.${fraction.toString().padStart(2, '0')}"
    }

    private fun incrementSessionRequests() {
        sessionRequestCount++
        sessionRequestCountState.value = sessionRequestCount
    }

    private fun setOpenStrikes(value: Int) {
        openStrikes = value
        openStrikesState.value = value
    }

    private suspend fun releasePermit(
        permit: Permit,
        outcomeRecorded: Boolean,
    ) {
        mutex.withLock {
            if (activeRequests > 0) {
                activeRequests--
            }
            if (permit.isCanary && !outcomeRecorded) {
                halfOpenCanaryInFlight = false
                halfOpenCanaryDone?.complete(Unit)
                halfOpenCanaryDone = null
            }
            slotReleasedSignal?.complete(Unit)
            slotReleasedSignal = null
        }
    }

    private fun isCurrentlyConnected(): Boolean = isNetworkConnected?.invoke() ?: PlaybackNetworkStateStore.current.connected

    private fun updateConcurrency(value: Int) {
        val clamped = value.coerceIn(MIN_CONCURRENCY, MAX_CONCURRENCY)
        targetConcurrency = clamped
        concurrencyState.value = clamped
    }

    private fun updateRate(value: Double) {
        currentRatePerSec = value
        rateState.value = value
    }

    private fun updateCooldown(untilMs: Long) {
        cooldownUntilMs = untilMs
        cooldownState.value = untilMs
    }

    private fun updateState(next: CircuitState) {
        state = next
        circuitStateFlow.value = next
    }

    private fun updateManualActive() {
        manualActiveState.value = manualScopeDepth > 0 || activeManualRequests > 0
    }

    private fun releaseManualIfIdle() {
        if (manualScopeDepth == 0 && activeManualRequests == 0) {
            manualReleasedSignal?.complete(Unit)
            manualReleasedSignal = null
        }
        updateManualActive()
    }

    companion object {
        val shared: ImportRateLimitController =
            ImportRateLimitController(
                loadPersistedCooldown = {
                    runCatching {
                        Settings.shared.importRateLimitCooldownUntil to Settings.shared.importRateLimitStrikes
                    }.getOrDefault(0L to 0)
                },
                savePersistedCooldown = { untilMs, strikes ->
                    runCatching {
                        Settings.shared.importRateLimitCooldownUntil = untilMs
                        Settings.shared.importRateLimitStrikes = strikes
                    }
                },
            )

        const val INITIAL_RATE_PER_SEC = 1.5
        const val MIN_RATE_PER_SEC = 0.4
        const val MAX_RATE_PER_SEC = 1.8
        const val LARGE_IMPORT_TRACK_THRESHOLD = 40
        const val LARGE_IMPORT_RATE_PER_SEC = 1.0
        const val LARGE_IMPORT_CONCURRENCY = 1
        const val SUSTAINED_MAX_RATE_PER_SEC = 1.0
        const val SUSTAINED_REQUEST_THRESHOLD = 40
        const val SUSTAINED_MAX_CONCURRENCY = 1
        const val POST_BLOCK_MAX_RATE_PER_SEC = 0.65
        const val HALF_OPEN_RECOVERY_RATE_PER_SEC = 0.65
        const val RATE_RAMP_STEP_PER_SEC = 0.25
        const val RAMP_SUCCESS_THRESHOLD = 30
        const val STRIKE_RESET_SUCCESS_THRESHOLD = 15
        const val BACKGROUND_MAX_RATE_PER_SEC = 1.0

        const val INITIAL_CONCURRENCY = 1
        const val MIN_CONCURRENCY = 1
        const val MAX_CONCURRENCY = 2
        const val BACKGROUND_MAX_CONCURRENCY = 1

        const val BREATHER_EVERY_REQUESTS = 40
        const val BREATHER_DURATION_MS = 10_000L
        const val BREATHER_JITTER_MAX_MS = 3_000L

        const val BASE_COOLDOWN_MS = 30_000L
        const val MAX_COOLDOWN_MS = 300_000L
        const val BLOCK_BASE_COOLDOWN_MS = 300_000L
        const val MAX_BLOCK_COOLDOWN_MS = 1_200_000L
        const val MAX_RETRY_AFTER_COOLDOWN_MS = 1_200_000L
        const val OPEN_JITTER_MIN_MS = 100L
        const val OPEN_JITTER_MAX_EXCLUSIVE_MS = 601L
        const val NETWORK_WAIT_REPORT_MS = 5_000L
        const val NETWORK_POLL_INTERVAL_MS = 1_000L
        const val DEFAULT_MAX_TRANSIENT_ATTEMPTS = 8

        private const val MAX_CAUSE_DEPTH = 8
        private val HTTP_TRANSIENT_STATUS_REGEX = Regex("""\b(?:302|303|307|308|403|408|429|500|502|503|504)\b""")
        private val HTTP_RATE_LIMIT_STATUS_REGEX = Regex("""\b(?:302|303|307|308|403|429)\b""")
        private val RETRY_AFTER_TEXT_REGEX = Regex("""retry-after\s*[=:]\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
        private val RATE_LIMIT_STATUS_CODES = setOf(302, 303, 307, 308, 403, 429)
        private val TRANSIENT_STATUS_CODES = setOf(408, 500, 502, 503, 504)
        private val TRANSIENT_ERROR_MARKERS =
            listOf(
                "rate limit",
                "too many requests",
                "quota",
                "resource_exhausted",
                "network unavailable",
                "timeout",
                "timed out",
                "socket",
                "connection reset",
                "connectexception",
                "unknownhost",
                "eof",
                "broken pipe",
                "serialization",
                "unexpected json",
                "html",
                "sorry",
                "captcha",
                "unusual traffic",
                "forbidden",
                "redirect",
                "content-length mismatch",
                "truncated",
            )
        private val RATE_LIMIT_BLOCK_MARKERS =
            listOf(
                "sorry",
                "captcha",
                "unusual traffic",
                "rate limit",
                "too many requests",
                "quota",
                "resource_exhausted",
                "forbidden",
                "html",
                "content-length mismatch",
            )

        internal fun cooldownDurationForStrike(strikes: Int): Long {
            val step = (strikes - 1).coerceIn(0, 5)
            return (BASE_COOLDOWN_MS shl step).coerceAtMost(MAX_COOLDOWN_MS)
        }

        internal fun cooldownDurationForBlockStrike(strikes: Int): Long =
            (strikes.coerceIn(1, 4) * BLOCK_BASE_COOLDOWN_MS).coerceAtMost(MAX_BLOCK_COOLDOWN_MS)

        fun extractRetryAfterMs(error: Throwable): Long? {
            var current: Throwable? = error
            var depth = 0
            var parsedFromText: Long? = null
            while (current != null && depth <= MAX_CAUSE_DEPTH) {
                if (current is ImportHttpException) {
                    current.retryAfterMs?.takeIf { it > 0L }?.let { return it }
                    parseRetryAfterHeaderValue(current.retryAfterHeader)?.let { return it }
                }
                val text = "${current::class.simpleName.orEmpty()} ${current.message.orEmpty()}"
                if (parsedFromText == null) {
                    parsedFromText = parseRetryAfterFromText(text)
                }
                val next = current.cause
                if (next === current) break
                current = next
                depth++
            }
            return parsedFromText
        }

        private fun parseRetryAfterHeaderValue(value: String?): Long? {
            val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            if (text.all(Char::isDigit)) {
                return text.toLongOrNull()?.coerceAtMost(Long.MAX_VALUE / 1_000L)?.times(1_000L)
            }
            return parseRetryAfterFromText(text)
        }

        private fun parseRetryAfterFromText(text: String): Long? {
            val match = RETRY_AFTER_TEXT_REGEX.find(text) ?: return null
            val seconds = match.groupValues.getOrNull(1)?.toDoubleOrNull() ?: return null
            if (seconds <= 0.0) return null
            return (seconds * 1_000.0).toLong().coerceAtLeast(1L)
        }

        fun isTransientOrThrottleError(error: Throwable): Boolean {
            if (error is CancellationException) return false
            var current: Throwable? = error
            var depth = 0
            while (current != null && depth <= MAX_CAUSE_DEPTH) {
                if (current is ImportHttpException) {
                    if (current.isBlockResponse) return true
                    val status = current.statusCode
                    if (status != null && (status in RATE_LIMIT_STATUS_CODES || status in TRANSIENT_STATUS_CODES)) {
                        return true
                    }
                }
                val text = "${current::class.simpleName.orEmpty()} ${current.message.orEmpty()}".lowercase()
                if (HTTP_TRANSIENT_STATUS_REGEX.containsMatchIn(text)) {
                    return true
                }
                if (TRANSIENT_ERROR_MARKERS.any { it in text }) {
                    return true
                }
                val next = current.cause
                if (next === current) break
                current = next
                depth++
            }
            return false
        }

        fun isRateLimitOrBlockError(error: Throwable): Boolean {
            if (error is CancellationException) return false
            var current: Throwable? = error
            var depth = 0
            while (current != null && depth <= MAX_CAUSE_DEPTH) {
                if (current is ImportHttpException) {
                    if (current.isBlockResponse) return true
                    val status = current.statusCode
                    if (status != null && status in RATE_LIMIT_STATUS_CODES) return true
                }
                val text = "${current::class.simpleName.orEmpty()} ${current.message.orEmpty()}".lowercase()
                if (HTTP_RATE_LIMIT_STATUS_REGEX.containsMatchIn(text)) {
                    return true
                }
                if (RATE_LIMIT_BLOCK_MARKERS.any { it in text }) {
                    return true
                }
                val next = current.cause
                if (next === current) break
                current = next
                depth++
            }
            return false
        }
    }
}
