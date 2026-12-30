package com.vevolei.shared.domain

/**
 * Tracks recently processed idempotency keys within a rolling TTL window.
 * Caller is responsible for synchronization (e.g. via a coroutine Mutex).
 */
class IdempotencyCache(
    private val ttlMs: Long = DEFAULT_TTL_MS,
) {
    private val entries = LinkedHashMap<String, Long>()

    fun isValidKey(key: String): Boolean {
        val trimmed = key.trim()
        return trimmed.length in MIN_KEY_LENGTH..MAX_KEY_LENGTH
    }

    /**
     * Returns true if [key] was already seen within [ttlMs].
     * Otherwise records [key] at [nowMs] and returns false.
     */
    fun isDuplicateAndRecord(key: String, nowMs: Long): Boolean {
        pruneExpired(nowMs)
        val normalized = key.trim()
        if (entries.containsKey(normalized)) {
            return true
        }
        entries[normalized] = nowMs
        return false
    }

    fun clear() {
        entries.clear()
    }

    private fun pruneExpired(nowMs: Long) {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (nowMs - entry.value >= ttlMs) {
                iterator.remove()
            } else {
                // LinkedHashMap preserves insertion order; timestamps are monotonic per caller.
                break
            }
        }
    }

    companion object {
        const val DEFAULT_TTL_MS = 10_000L
        private const val MIN_KEY_LENGTH = 8
        private const val MAX_KEY_LENGTH = 128
    }
}
