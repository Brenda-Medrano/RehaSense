package com.rehasense.app.domain.biomechanics.session

import com.rehasense.app.domain.fusion.FusionSessionSummary

/** Descriptive, frame-based aggregate. No device identifiers, timestamps, or raw signals. */
class StoredFusionSummary private constructor(private val fields: Map<String, Any?>) {
    fun toFields(): Map<String, Any?> = fields.toMap()

    companion object {
        private val keys = setOf("requestedMode", "analysisMode", "visionOnlyFrames", "complementedFrames",
            "imuOnlyFrames", "unavailableFrames", "usableImuFrames", "endedImuSubscriptions",
            "peakAssociatedAccelerationIncludingGravity", "peakAssociatedSegmentSpeedDegreesPerSecond")
        internal fun from(summary: FusionSessionSummary, total: Long, repetitions: Int): StoredFusionSummary? {
            if (summary.coverage.total != total || summary.completedRepetitions != repetitions) return null
            val c = summary.coverage
            val fields = mapOf("requestedMode" to summary.requestedMode.name, "analysisMode" to summary.analysisMode.name,
                "visionOnlyFrames" to c.visionOnly, "complementedFrames" to c.complemented,
                "imuOnlyFrames" to c.imuOnly, "unavailableFrames" to c.unavailable,
                "usableImuFrames" to summary.usableImuFrames, "endedImuSubscriptions" to summary.endedImuSubscriptions,
                "peakAssociatedAccelerationIncludingGravity" to summary.peakAssociatedAcceleration,
                "peakAssociatedSegmentSpeedDegreesPerSecond" to summary.peakAssociatedSegmentSpeed)
            return if (valid(fields, total)) StoredFusionSummary(fields) else null
        }
        internal fun valid(data: Any?, total: Long): Boolean {
            val f = data as? Map<*, *> ?: return false
            if (f.keys != keys || total !in 1..AnalysisStoragePolicy.MAX_FRAMES) return false
            fun count(key: String, max: Long = total): Long? = when(val v = f[key]) {
                is Int -> v.toLong().takeIf { it in 0..max }
                is Long -> v.takeIf { it in 0..max }
                else -> null
            }
            fun number(key: String, max: Double) = (f[key] as? Number)?.toDouble()?.let { it.isFinite() && it in 0.0..max } == true
            val vision = count("visionOnlyFrames") ?: return false
            val combined = count("complementedFrames") ?: return false
            val imu = count("imuOnlyFrames") ?: return false
            val missing = count("unavailableFrames") ?: return false
            val usable = count("usableImuFrames") ?: return false
            val ended = count("endedImuSubscriptions", AnalysisStoragePolicy.MAX_FRAMES) ?: return false
            if (vision + combined + imu + missing != total || usable < combined + imu) return false
            val requested = f["requestedMode"]
            if (requested != "CAMERA_ONLY" && requested != "CAMERA_AND_IMU") return false
            if (requested == "CAMERA_ONLY" && (usable != 0L || ended != 0L)) return false
            val mode = when { combined == 0L -> "CAMERA_ONLY"; combined == total -> "CAMERA_AND_IMU"; else -> "CAMERA_WITH_PARTIAL_IMU" }
            if (f["analysisMode"] != mode) return false
            // Conservative bounds from the three V1 wire axes, not clinical limits.
            return if (combined == 0L) f["peakAssociatedAccelerationIncludingGravity"] == null &&
                f["peakAssociatedSegmentSpeedDegreesPerSecond"] == null
            else number("peakAssociatedAccelerationIncludingGravity", 57.0) &&
                number("peakAssociatedSegmentSpeedDegreesPerSecond", 568.0)
        }
    }
}
