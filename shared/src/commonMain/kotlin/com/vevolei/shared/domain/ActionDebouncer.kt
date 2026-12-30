package com.vevolei.shared.domain

/**
 * Per-action cooldown gate to suppress rapid duplicate taps or hardware switch bounce.
 * Caller is responsible for synchronization (e.g. via a coroutine Mutex).
 */
class ActionDebouncer(
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
) {
    private val lastAllowedAt = mutableMapOf<String, Long>()

    fun shouldAllow(actionKey: String, nowMs: Long): Boolean {
        val last = lastAllowedAt[actionKey]
        if (last != null && nowMs - last < cooldownMs) {
            return false
        }
        lastAllowedAt[actionKey] = nowMs
        return true
    }

    fun clear() {
        lastAllowedAt.clear()
    }

    companion object {
        const val DEFAULT_COOLDOWN_MS = 250L
        const val KEY_SCORE_RED = "score:red"
        const val KEY_SCORE_BLUE = "score:blue"
        const val KEY_RESET = "reset"
        const val KEY_CLIP_SAVE = "clip_save"
    }
}
