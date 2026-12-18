package dev.dotsuite.ghostboard.core.crypto

/** Everything stored about how to unlock. It is non-secret: keys inside are wrapped. */
data class KeySlots(
    val salt: ByteArray,
    val password: WrappedKey,
    val recovery: WrappedKey?,
    val biometric: BiometricSlot? = null,
    val recoveryConfirmed: Boolean = false,
    val lastFullUnlockAtMs: Long = 0,
    val lastFullUnlockBootCount: Int = -1,
    val failedAttempts: Int = 0,
    val retryNotBeforeMs: Long = 0,
    /** Lets the locked app seal new items. Null until the first unlock on this version. */
    val capturePublicKey: ByteArray? = null,
)

/** A RootKey wrapped by a Keystore cipher, which supplies its own IV. */
data class BiometricSlot(val iv: ByteArray, val wrapped: ByteArray)

/**
 * Rules for when each unlock method is allowed.
 *
 * These are policy, not cryptography: someone able to edit the app's private files could
 * reset them. They protect the normal app from guessing and from stale biometric sessions.
 */
object UnlockPolicy {
    const val FULL_UNLOCK_INTERVAL_MS = 7L * 24 * 60 * 60 * 1000

    private const val FREE_ATTEMPTS = 3
    private const val BASE_DELAY_MS = 5_000L
    private const val MAX_DELAY_MS = 15L * 60 * 1000

    fun biometricAllowed(slots: KeySlots, nowMs: Long, bootCount: Int): Boolean {
        val age = nowMs - slots.lastFullUnlockAtMs
        return slots.biometric != null &&
            slots.lastFullUnlockBootCount == bootCount &&
            age in 0 until FULL_UNLOCK_INTERVAL_MS
    }

    /** Milliseconds the user must still wait before another password attempt. */
    fun retryDelayMs(slots: KeySlots, nowMs: Long): Long = (slots.retryNotBeforeMs - nowMs).coerceAtLeast(0)

    fun afterFailure(slots: KeySlots, nowMs: Long): KeySlots {
        val attempts = slots.failedAttempts + 1
        val delay = if (attempts <= FREE_ATTEMPTS) {
            0
        } else {
            val doublings = (attempts - FREE_ATTEMPTS - 1).coerceAtMost(MAX_DOUBLINGS)
            (BASE_DELAY_MS shl doublings).coerceAtMost(MAX_DELAY_MS)
        }
        return slots.copy(failedAttempts = attempts, retryNotBeforeMs = nowMs + delay)
    }

    fun afterFullUnlock(slots: KeySlots, nowMs: Long, bootCount: Int): KeySlots = slots.copy(
        failedAttempts = 0,
        retryNotBeforeMs = 0,
        lastFullUnlockAtMs = nowMs,
        lastFullUnlockBootCount = bootCount,
    )

    private const val MAX_DOUBLINGS = 10
}
