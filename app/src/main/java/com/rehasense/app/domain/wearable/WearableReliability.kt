package com.rehasense.app.domain.wearable

data class WearableQualitySnapshot(
    val accepted: Long, val missing: Long, val duplicates: Long, val rejected: Long,
    val hz: Double?, val missingPercent: Double?
)

/** Session-local diagnostics. Sequence gaps include acquisition and transport omissions. */
class WearableStreamQuality {
    private var last: WearableSample? = null
    private var firstArrival = 0L
    private var lastArrival = 0L
    private var accepted = 0L
    private var missing = 0L
    private var duplicates = 0L
    private var rejected = 0L

    fun reset() {
        last = null; firstArrival = 0; lastArrival = 0
        accepted = 0; missing = 0; duplicates = 0; rejected = 0
    }
    fun accept(sample: WearableSample, arrivalMs: Long): Boolean {
        val previous = last
        if (arrivalMs < 0 || (previous != null && (sample.node != previous.node || arrivalMs < lastArrival))) {
            rejected++; return false
        }
        if (previous != null) {
            val delta = (sample.sequence - previous.sequence) and 0xffff
            if (delta == 0) { duplicates++; return false }
            val timeDelta = (sample.timestampMs - previous.timestampMs) and 0xffffffffL
            if (delta >= 0x8000 || timeDelta >= 0x80000000L) { rejected++; return false }
            missing += delta - 1L
        } else firstArrival = arrivalMs
        last = sample; lastArrival = arrivalMs; accepted++
        return true
    }
    fun snapshot(): WearableQualitySnapshot {
        val span = lastArrival - firstArrival
        val intervals = accepted - 1
        val hz = if (intervals > 0 && span >= 1000) intervals * 1000.0 / span else null
        val expected = intervals + missing
        val percent = if (expected > 0) missing * 100.0 / expected else null
        return WearableQualitySnapshot(accepted, missing, duplicates, rejected, hz, percent)
    }
}

data class WearableRetry(val attempt: Int, val delayMs: Long)

/** At most three retries until ten seconds of uninterrupted accepted samples. */
class WearableRetryPolicy {
    private var used = 0
    private var stableSince: Long? = null
    private var lastAccepted: Long? = null
    fun reset() { used = 0; newConnection() }
    fun newConnection() { stableSince = null; lastAccepted = null }
    fun next(): WearableRetry? {
        newConnection()
        if (used >= 3) return null
        used++
        return WearableRetry(used, 2000L shl (used - 1))
    }
    fun onAccepted(now: Long) {
        val previous = lastAccepted
        if (previous == null || now < previous || now - previous > 1000) stableSince = now
        lastAccepted = now
        val start = stableSince ?: now
        if (now - start >= 10_000) used = 0
    }
}
