package com.metrolist.shared.playlistimport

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
) {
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

    val currentConcurrency: Int
        get() = concurrencyState.value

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
            updateConcurrency(INITIAL_CONCURRENCY)
            consecutiveSuccesses = 0
            nextPermitMs = 0L
            openStrikes = 0
            updateCooldown(0L)
            openEpoch++
            rotatedOpenEpoch = -1L
            halfOpenCanaryInFlight = false
            halfOpenCanaryDone?.complete(Unit)
            halfOpenCanaryDone = null
            slotReleasedSignal?.complete(Unit)
            slotReleasedSignal = null
            throttleHitsState.value = 0
        }
    }

    fun isTransientOrThrottleError(error: Throwable): Boolean = Companion.isTransientOrThrottleError(error)

    fun isRateLimitOrBlockError(error: Throwable): Boolean = Companion.isRateLimitOrBlockError(error)

    suspend fun <T> execute(
        onRotateSession: suspend () -> Unit = {},
        onCooldown: (resumeAtEpochMs: Long) -> Unit = {},
        priority: ImportPriority = ImportPriority.MANUAL,
        maxAttempts: Int = maxTransientAttempts,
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
                    val result = block()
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
                    val resumeAt =
                        withContext(NonCancellable) {
                            recordTransientFailure(permit, isBlockError)
                        }
                    outcomeRecorded = true
                    if (resumeAt != null) {
                        onCooldown(resumeAt)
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
                                val effectiveConcurrency =
                                    if (priority == ImportPriority.BACKGROUND) {
                                        BACKGROUND_MAX_CONCURRENCY
                                    } else {
                                        targetConcurrency
                                    }
                                if (activeRequests >= effectiveConcurrency) {
                                    val signal = slotReleasedSignal ?: CompletableDeferred<Unit>().also { slotReleasedSignal = it }
                                    AcquireDecision.WaitSignal(signal)
                                } else {
                                    val now = nowMs()
                                    val remaining = nextPermitMs - now
                                    if (remaining > 0L) {
                                        AcquireDecision.WaitDelay(delayMs = remaining)
                                    } else {
                                        val effectiveRate =
                                            if (priority == ImportPriority.BACKGROUND) {
                                                minOf(currentRatePerSec, BACKGROUND_MAX_RATE_PER_SEC)
                                            } else {
                                                currentRatePerSec
                                            }
                                        val intervalMs = (1000.0 / effectiveRate).toLong().coerceAtLeast(1L)
                                        nextPermitMs = maxOf(now, nextPermitMs) + intervalMs
                                        activeRequests++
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
                openStrikes = 0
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
                if (consecutiveSuccesses >= RAMP_SUCCESS_THRESHOLD) {
                    consecutiveSuccesses = 0
                    updateRate((currentRatePerSec + RATE_RAMP_STEP_PER_SEC).coerceAtMost(MAX_RATE_PER_SEC))
                    if (targetConcurrency < MAX_CONCURRENCY) {
                        updateConcurrency(targetConcurrency + 1)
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
    ): Long? =
        mutex.withLock {
            if (isThrottleError) {
                throttleHitsState.value += 1
            }
            val now = nowMs()
            if (permit.isCanary) {
                halfOpenCanaryInFlight = false
                openStrikes++
                openEpoch++
                if (isThrottleError) {
                    rotatedOpenEpoch = openEpoch
                }
                val cooldownMs = cooldownDurationForStrike(openStrikes)
                updateCooldown(now + cooldownMs)
                updateState(CircuitState.OPEN)
                updateRate((currentRatePerSec * 0.5).coerceAtLeast(MIN_RATE_PER_SEC))
                updateConcurrency(MIN_CONCURRENCY)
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
                return@withLock cooldownUntilMs
            }

            openStrikes = maxOf(1, openStrikes + 1)
            openEpoch++
            if (isThrottleError) {
                rotatedOpenEpoch = openEpoch
            }
            val cooldownMs = cooldownDurationForStrike(openStrikes)
            updateCooldown(now + cooldownMs)
            updateState(CircuitState.OPEN)
            updateRate((currentRatePerSec * 0.5).coerceAtLeast(MIN_RATE_PER_SEC))
            updateConcurrency((targetConcurrency / 2).coerceAtLeast(MIN_CONCURRENCY))
            consecutiveSuccesses = 0
            cooldownUntilMs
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
        val shared: ImportRateLimitController = ImportRateLimitController()

        const val INITIAL_RATE_PER_SEC = 1.5
        const val MIN_RATE_PER_SEC = 0.35
        const val MAX_RATE_PER_SEC = 2.0
        const val RATE_RAMP_STEP_PER_SEC = 0.25
        const val RAMP_SUCCESS_THRESHOLD = 35
        const val HALF_OPEN_RECOVERY_RATE_PER_SEC = 0.5
        const val BACKGROUND_MAX_RATE_PER_SEC = 1.0

        const val INITIAL_CONCURRENCY = 2
        const val MIN_CONCURRENCY = 1
        const val MAX_CONCURRENCY = 2
        const val BACKGROUND_MAX_CONCURRENCY = 1

        const val BASE_COOLDOWN_MS = 15_000L
        const val MAX_COOLDOWN_MS = 300_000L
        const val OPEN_JITTER_MIN_MS = 100L
        const val OPEN_JITTER_MAX_EXCLUSIVE_MS = 601L
        const val NETWORK_WAIT_REPORT_MS = 5_000L
        const val NETWORK_POLL_INTERVAL_MS = 1_000L
        const val DEFAULT_MAX_TRANSIENT_ATTEMPTS = 8

        private const val MAX_CAUSE_DEPTH = 8
        private val HTTP_TRANSIENT_STATUS_REGEX = Regex("""\b(?:302|303|307|308|403|408|429|500|502|503|504)\b""")
        private val HTTP_RATE_LIMIT_STATUS_REGEX = Regex("""\b(?:302|303|307|308|403|429)\b""")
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
            )

        internal fun cooldownDurationForStrike(strikes: Int): Long {
            val step = (strikes - 1).coerceIn(0, 5)
            return (BASE_COOLDOWN_MS shl step).coerceAtMost(MAX_COOLDOWN_MS)
        }

        fun isTransientOrThrottleError(error: Throwable): Boolean {
            if (error is CancellationException) return false
            var current: Throwable? = error
            var depth = 0
            while (current != null && depth <= MAX_CAUSE_DEPTH) {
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
