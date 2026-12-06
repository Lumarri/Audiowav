package com.audiowav.audiowav

/** Worker-owned timing; ordinary song pauses must not permanently disable DRY. */
class CaptureContinuity(private val started: Long) {
    var receivedSignal = false
        private set
    private var lastSignal = started
    private var mutedAt: Long? = null
    private var mutedSignalConfirmed = false

    fun observe(now: Long, signal: Boolean) {
        if (!signal) return
        receivedSignal = true
        lastSignal = now
        val since = mutedAt
        if (since != null && now - since >= 200) mutedSignalConfirmed = true
    }
    fun recent(now: Long) = receivedSignal && now - lastSignal < 1500
    fun startupTimedOut(now: Long) = !receivedSignal && now - started >= 12000
    fun muted(muted: Boolean, now: Long) {
        if (muted && mutedAt == null) {
            mutedAt = now
            mutedSignalConfirmed = false
        } else if (!muted) {
            mutedAt = null
            mutedSignalConfirmed = false
        }
    }
    fun controlSilencedInput(now: Long): Boolean {
        val since = mutedAt ?: return false
        return !mutedSignalConfirmed && now - since >= 2000 && now - lastSignal >= 1500
    }
    fun holdForVerification(now: Long): Boolean {
        val since = mutedAt ?: return false
        return !mutedSignalConfirmed && now - since < 3000
    }
}
