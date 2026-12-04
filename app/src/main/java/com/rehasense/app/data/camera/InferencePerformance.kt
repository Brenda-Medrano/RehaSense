package com.rehasense.app.data.camera

import java.util.ArrayDeque

/** Session counters cover frames delivered to ImageAnalysis, not frames dropped by CameraX. */
data class InferencePerformance(
    val analyzed: Long,
    val completed: Long,
    val skipped: Long,
    val meanPipelineMs: Double,
    val meanModelMs: Double,
    val resultsPerSecond: Double?,
    val completedAtNs: Long
)

/** Owned by a single analysis thread. Keeps only recent timing samples, never images. */
internal class InferencePerformanceTracker {
    private data class Sample(val end: Long, val pipeline: Long, val model: Long)
    private val samples = ArrayDeque<Sample>()
    private var analyzed = 0L
    private var completed = 0L
    private var skipped = 0L
    private var lastEnd = -1L

    /** Null model duration means a frame intentionally skipped by the detector. */
    fun record(startNs: Long, endNs: Long, modelNs: Long?): InferencePerformance? {
        require(startNs >= 0 && endNs >= startNs && startNs >= lastEnd)
        require(modelNs == null || modelNs in 0..(endNs - startNs))
        lastEnd = endNs
        analyzed++
        if (modelNs == null) {
            skipped++
            return null
        }
        completed++
        samples.addLast(Sample(endNs, endNs - startNs, modelNs))
        while (samples.size > 32 || endNs - samples.first().end > 2_000_000_000L) {
            samples.removeFirst()
        }
        val span = endNs - samples.first().end
        val rate = if (samples.size >= 2 && span > 0) (samples.size - 1) * 1e9 / span else null
        return InferencePerformance(analyzed, completed, skipped,
            samples.map { it.pipeline }.average() / 1e6,
            samples.map { it.model }.average() / 1e6, rate, endNs)
    }
}

internal object PoseResultFreshness {
    const val MAX_AGE_NS = 1_000_000_000L
    fun isFresh(completedAtNs: Long, nowNs: Long): Boolean =
        completedAtNs >= 0 && nowNs >= completedAtNs && nowNs - completedAtNs < MAX_AGE_NS
}
