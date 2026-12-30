package com.vevolei.app.server

/**
 * Simple per-client-IP brute-force guard for the 4-digit PIN.
 * Caller is responsible for synchronization (e.g. via a coroutine Mutex).
 */
class AuthRateLimiter(
    private val maxFailures: Int = DEFAULT_MAX_FAILURES,
    private val lockoutMs: Long = DEFAULT_LOCKOUT_MS,
) {
    private data class Bucket(
        var failedCount: Int = 0,
        var lockedUntilMs: Long = 0L,
    )

    private val buckets = mutableMapOf<String, Bucket>()

    /** Returns remaining lockout seconds if locked, or null if allowed to attempt auth. */
    fun checkLockedOutSeconds(clientKey: String, nowMs: Long): Int? {
        val bucket = buckets[clientKey] ?: return null
        if (bucket.lockedUntilMs <= nowMs) {
            if (bucket.lockedUntilMs > 0L) {
                bucket.lockedUntilMs = 0L
                bucket.failedCount = 0
            }
            return null
        }
        val remainingMs = bucket.lockedUntilMs - nowMs
        return ((remainingMs + 999L) / 1000L).toInt().coerceAtLeast(1)
    }

    fun recordFailure(clientKey: String, nowMs: Long): Int? {
        val bucket = buckets.getOrPut(clientKey) { Bucket() }
        if (bucket.lockedUntilMs > nowMs) {
            return checkLockedOutSeconds(clientKey, nowMs)
        }
        bucket.failedCount += 1
        if (bucket.failedCount >= maxFailures) {
            bucket.lockedUntilMs = nowMs + lockoutMs
            bucket.failedCount = 0
            return ((lockoutMs + 999L) / 1000L).toInt()
        }
        return null
    }

    fun recordSuccess(clientKey: String) {
        buckets.remove(clientKey)
    }

    companion object {
        const val DEFAULT_MAX_FAILURES = 5
        const val DEFAULT_LOCKOUT_MS = 30_000L
    }
}
