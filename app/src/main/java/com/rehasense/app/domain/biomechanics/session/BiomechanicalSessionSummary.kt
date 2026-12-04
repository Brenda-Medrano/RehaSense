package com.rehasense.app.domain.biomechanics.session

import com.rehasense.app.domain.biomechanics.engine.BiomechanicalEngineResult
import com.rehasense.app.domain.biomechanics.metrics.*
import com.rehasense.app.domain.biomechanics.model.*
import java.util.UUID

/** Aggregates only. No image, pose, coordinates, absolute capture timestamp or account identity.
 * An observed analysis is not a completed rehabilitation program session. */
class BiomechanicalSessionSummary internal constructor(
    val analysisId: String,
    val exerciseId: String,
    val method: MeasurementMethod,
    val observedDurationMs: Long,
    val acceptedFrames: Long,
    val validFrames: Long,
    val partialFrames: Long,
    val unavailableFrames: Long,
    val completedRepetitions: Int,
    ranges: Map<JointType, JointRangeOfMotion>,
    velocities: Map<JointType, JointVelocitySummary>,
    bilateral: Map<BilateralJoint, BilateralSummary>,
    val fusion: StoredFusionSummary? = null
) {
    val ranges = ranges.toMap()
    val velocities = velocities.toMap()
    val bilateral = bilateral.toMap()
    val schemaVersion get() = if (fusion == null) 1 else 2

    /** Same analysis identity and visual metrics. A mismatched aggregate is never attached. */
    fun withFusion(summary: com.rehasense.app.domain.fusion.FusionSessionSummary): BiomechanicalSessionSummary? {
        val metadata = StoredFusionSummary.from(summary, acceptedFrames, completedRepetitions) ?: return null
        return BiomechanicalSessionSummary(analysisId, exerciseId, method, observedDurationMs, acceptedFrames,
            validFrames, partialFrames, unavailableFrames, completedRepetitions, ranges, velocities, bilateral, metadata)
    }
}

/** Owned by one inference worker, observes accepted results before UI conflation.
 * Retains only coverage counters; final extrema and velocity summaries are supplied by P10. */
internal class SessionSummaryAccumulator {
    private val id = UUID.randomUUID().toString()
    private var first: Long? = null
    private var last: Long? = null
    private var valid = 0L
    private var partial = 0L
    private var unavailable = 0L

    fun observe(result: BiomechanicalEngineResult) {
        val frame = result.processed.frame
        val time = frame.timestampMs
        check(last?.let { time > it } ?: true) { "Expected strictly increasing accepted frames" }
        if (first == null) first = time
        last = time
        when (frame.quality) {
            FrameMeasurementQuality.VALID -> valid++
            FrameMeasurementQuality.PARTIAL -> partial++
            FrameMeasurementQuality.UNAVAILABLE -> unavailable++
        }
    }

    fun finish(result: BiomechanicalEngineResult?): BiomechanicalSessionSummary? {
        if (result == null || valid + partial == 0L) return null
        val frame = result.processed.frame
        check(frame.timestampMs == last)
        return BiomechanicalSessionSummary(id, result.phase.exerciseId, frame.method,
            last!! - first!!, valid + partial + unavailable, valid, partial, unavailable,
            result.repetition.completedRepetitions, result.rom.sessionRanges,
            result.velocity.sessionSummaries, result.symmetry.pairs.mapValues { it.value.summary })
    }
}

/** Versioned, explicit field whitelist. No Firestore write is performed here.
 * Unavailable metrics stay null. The repository and rules enforce the storage contract. */
fun BiomechanicalSessionSummary.toStorageFields(): Map<String, Any?> = mapOf(
    "schemaVersion" to schemaVersion,
    "analysisId" to analysisId,
    "exerciseId" to exerciseId,
    "method" to method.name,
    "observedDurationMs" to observedDurationMs,
    "acceptedFrames" to acceptedFrames,
    "validFrames" to validFrames,
    "partialFrames" to partialFrames,
    "unavailableFrames" to unavailableFrames,
    "completedRepetitions" to completedRepetitions,
    "joints" to ranges.entries.associate { (joint, rom) ->
        val speed = velocities.getValue(joint)
        joint.name to mapOf(
            "convention" to rom.convention.name,
            "minimumDegrees" to rom.minimumDegrees,
            "maximumDegrees" to rom.maximumDegrees,
            "romDegrees" to rom.observedRomDegrees,
            "validSamples" to rom.validSamples,
            "invalidSamples" to rom.invalidSamples,
            "discontinuitySamples" to rom.discontinuitySamples,
            "validIntervals" to speed.validIntervals,
            "coveredDurationMs" to speed.coveredDurationMs,
            "meanSpeedDegreesPerSecond" to speed.meanAbsoluteDegreesPerSecond,
            "peakSpeedDegreesPerSecond" to speed.peakAbsoluteDegreesPerSecond
        )
    },
    "bilateral" to bilateral.entries.associate { (pair, value) ->
        pair.name to mapOf(
            "convention" to value.convention.name,
            "pairedAngleSamples" to value.pairedAngleSamples,
            "unpairedAngleSamples" to value.unpairedAngleSamples,
            "leftRomDegrees" to value.leftRomDegrees,
            "rightRomDegrees" to value.rightRomDegrees,
            "romDifferenceDegrees" to value.romDifferenceDegrees,
            "pairedIntervals" to value.pairedIntervals,
            "pairedDurationMs" to value.pairedDurationMs,
            "meanSpeedDifferenceDegreesPerSecond" to value.meanSpeedDifferenceDegreesPerSecond,
            "activeDurationDifferenceMs" to value.activeDurationDifferenceMs
        )
    }
) + (fusion?.let { mapOf("fusion" to it.toFields()) } ?: emptyMap())
