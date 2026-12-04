package com.rehasense.app.domain.fusion

import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.ceil

/** Explicit, externally verified bounds for the CURRENT camera binding and BLE connection.
 * A BLE arrival is not a capture timestamp. No production defaults are supplied for these
 * bounds: the V1 packet alone cannot establish them. The camera timestamp must be verified
 * as Android elapsed realtime for the actual ImageProxy stream, not inferred from its value.
 */
data class TemporalSyncEvidence(
    val cameraStreamId: String,
    val imuStream: ImuStreamIdentity,
    val cameraTimestampIsElapsedRealtime: Boolean,
    val maxCameraCaptureToIngressMs: Long,
    val maxImuCaptureToArrivalMs: Long,
    val maxRelativeClockDriftPpm: Int,
    val maxSeparationMs: Long = 40
) {
    init {
        require(cameraStreamId.isNotBlank())
        require(maxCameraCaptureToIngressMs in 1..1_000)
        require(maxImuCaptureToArrivalMs in 1..500)
        require(maxRelativeClockDriftPpm in 0..100_000)
        require(maxSeparationMs in 1..200)
    }
}

enum class TemporalDecision {
    NOT_APPLICABLE, SOURCE_UNAVAILABLE, EVIDENCE_REQUIRED, CAMERA_CLOCK_UNKNOWN,
    CAMERA_TIME_INVALID, INSUFFICIENT_HISTORY, CLOCK_INCONSISTENT, OUTSIDE_WINDOW, MATCHED
}

/** A real historical sample, never an interpolated or fabricated sensor measurement. */
data class TimedImuMatch(
    val observation: ImuFusionObservation,
    val earliestCaptureElapsedMs: Long,
    val latestCaptureElapsedMs: Long,
    val worstCaseSeparationMs: Long
)

/** The latest source snapshot is distinct from the historical sample selected for this frame.
 * Consumers may combine only match.observation, never sources.imu just because it is fresh.
 */
data class TemporalFusionSnapshot(
    val sources: FusionSourceSnapshot,
    val alignment: TemporalAlignment,
    val decision: TemporalDecision,
    val match: TimedImuMatch? = null
)

/** Bounded per-connection history. All access is under FusionSources' existing monitor.
 * Unwraps uint32 ticks; uint16 sequence gaps are allowed without filling missing samples.
 */
internal class TemporalSynchronizer {
    private data class Entry(val observation: ImuFusionObservation, val ticks: Long)
    private val history = ArrayDeque<Entry>()

    fun clear() = history.clear()

    fun record(observation: ImuFusionObservation) {
        val previous = history.lastOrNull()
        if (previous != null) {
            val old = previous.observation
            if (old.stream != observation.stream ||
                observation.arrivalElapsedMs - old.arrivalElapsedMs > HISTORY_MS) {
                clear()
            } else {
                val delta = (observation.sample.timestampMs - old.sample.timestampMs) and 0xffff_ffffL
                val sequenceDelta = (observation.sample.sequence - old.sample.sequence) and 0xffff
                if (observation.arrivalElapsedMs < old.arrivalElapsedMs ||
                    delta == 0L || delta >= 0x8000_0000L || sequenceDelta !in 1..0x7fff) {
                    clear()
                    return // Do not use the suspect sample as a new clock anchor.
                }
                if (delta > HISTORY_MS) {
                    clear()
                    return
                }
                history.addLast(Entry(observation, previous.ticks + delta))
            }
        }
        if (history.isEmpty()) history.addLast(Entry(observation, 0L))
        while (history.size > MAX_SAMPLES ||
            observation.arrivalElapsedMs - history.first().observation.arrivalElapsedMs > HISTORY_MS ||
            history.last().ticks - history.first().ticks > HISTORY_MS) history.removeFirst()
    }

    fun evaluate(
        sources: FusionSourceSnapshot,
        now: Long,
        freshness: SourceFreshnessPolicy,
        evidence: TemporalSyncEvidence?
    ): TemporalFusionSnapshot {
        fun result(decision: TemporalDecision, alignment: TemporalAlignment = TemporalAlignment.UNSYNCHRONIZED,
                   match: TimedImuMatch? = null) = TemporalFusionSnapshot(sources, alignment, decision, match)
        if (!sources.requestedMode.imuRequested || !sources.imuConnected)
            return result(TemporalDecision.NOT_APPLICABLE, TemporalAlignment.NOT_APPLICABLE)
        val vision = sources.vision
        val imu = sources.imu
        val ingress = sources.visionIngressElapsedMs
        if (vision == null || imu == null || ingress == null ||
            sources.quality.vision !in setOf(VisionDataQuality.VALID, VisionDataQuality.PARTIAL) ||
            sources.quality.imu != ImuDataQuality.VALID)
            return result(TemporalDecision.SOURCE_UNAVAILABLE)
        if (evidence == null || evidence.cameraStreamId != vision.cameraStreamId || evidence.imuStream != imu.stream)
            return result(TemporalDecision.EVIDENCE_REQUIRED)
        if (!evidence.cameraTimestampIsElapsedRealtime) return result(TemporalDecision.CAMERA_CLOCK_UNKNOWN)
        val capture = vision.frame.timestampMs
        if (capture > ingress || ingress - capture > evidence.maxCameraCaptureToIngressMs ||
            capture > now || now - capture >= freshness.visionMaxAgeMs)
            return result(TemporalDecision.CAMERA_TIME_INVALID)

        // Relative host times avoid overflow and keep all interval calculations near zero.
        // Do not use data outside the current connection or from the future.
        val entries = history.filter { it.observation.stream == imu.stream &&
            it.observation.arrivalElapsedMs <= now && now - it.observation.arrivalElapsedMs <= HISTORY_MS }
        if (entries.size < MIN_SAMPLES || entries.last().observation != imu)
            return result(TemporalDecision.INSUFFICIENT_HISTORY)
        val vLo = capture - now
        val vHi = minOf(0L, vLo + 1L) // camera timestamp was truncated to milliseconds
        var best: TimedImuMatch? = null
        for (candidate in entries) {
            val arrival = candidate.observation.arrivalElapsedMs
            // Each real arrival bounds its own capture. Intersect the translated bounds
            // from all recent packets, allowing oscillator drift and timestamp quantization.
            var lo = arrival - now - evidence.maxImuCaptureToArrivalMs - 1
            var hi = minOf(0L, arrival - now + 1)
            for (anchor in entries) {
                val dt = candidate.ticks - anchor.ticks
                val margin = ceil(abs(dt) * evidence.maxRelativeClockDriftPpm / 1_000_000.0).toLong() + 2
                val host = anchor.observation.arrivalElapsedMs - now
                lo = maxOf(lo, host - evidence.maxImuCaptureToArrivalMs - 1 + dt - margin)
                hi = minOf(hi, host + 1 + dt + margin)
            }
            if (lo > hi) return result(TemporalDecision.CLOCK_INCONSISTENT)
            if (now - arrival >= freshness.imuMaxAgeMs) continue
            if (lo < -now || lo <= -freshness.imuMaxAgeMs) continue
            val separation = maxOf(abs(lo - vHi), abs(hi - vLo))
            if (separation > evidence.maxSeparationMs) continue
            val match = TimedImuMatch(candidate.observation, now + lo, now + hi, separation)
            if (best == null || separation <= best.worstCaseSeparationMs) best = match
        }
        val match = best
        return when {
            match != null -> result(TemporalDecision.MATCHED, TemporalAlignment.SYNCHRONIZED, match)
            else -> result(TemporalDecision.OUTSIDE_WINDOW)
        }
    }

    private companion object {
        const val HISTORY_MS = 2_000L
        const val MAX_SAMPLES = 128
        const val MIN_SAMPLES = 3
    }
}
