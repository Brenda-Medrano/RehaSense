package com.rehasense.app.domain.wearable

import java.util.ArrayDeque

data class WearableHistoryPoint(
    val sample: WearableSample,
    val arrivalMs: Long,
    val connectToPrevious: Boolean
)

/** Bounded, in-memory history. Confined to the GATT client's main thread. */
class WearableHistory {
    companion object {
        const val WINDOW_MS = 5_000L
        const val MAX_POINTS = 300
        private const val MAX_GAP_MS = 250L
    }

    private val points = ArrayDeque<WearableHistoryPoint>()

    fun add(sample: WearableSample, arrivalMs: Long) {
        require(arrivalMs >= 0)
        if (points.peekLast()?.let { arrivalMs < it.arrivalMs } == true) clear()
        val previous = points.peekLast()
        val continuous = previous != null &&
            sample.node == previous.sample.node &&
            ((sample.sequence - previous.sample.sequence) and 0xffff) == 1 &&
            arrivalMs - previous.arrivalMs <= MAX_GAP_MS
        points.addLast(WearableHistoryPoint(sample, arrivalMs, continuous))
        while (points.size > MAX_POINTS || arrivalMs - points.first.arrivalMs > WINDOW_MS) {
            points.removeFirst()
        }
    }

    fun snapshot(): List<WearableHistoryPoint> = points.toList()
    fun clear() = points.clear()
}
