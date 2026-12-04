package com.rehasense.app.data.biomechanics

import com.rehasense.app.domain.biomechanics.geometry.AnglePoint
import com.rehasense.app.domain.biomechanics.model.MeasurementStatus
import com.rehasense.app.domain.biomechanics.processing.CoordinateObservation

/** Original inference image dimensions and normalized x/y; never preview pixels. */
data class LivePoseInput(val timestampMs: Long, val imageWidth: Int, val imageHeight: Int,
    val observations: Map<Int, CoordinateObservation>)

/** Bind these accessors to the verified Stage 3 models and quality policy at the composition root.
 * Anatomical identifiers must be MediaPipe landmark indices, not mirrored preview indices.
 * Unknown confidence must remain UNKNOWN_CONFIDENCE. An empty pose is a real loss; skipped inference
 * must not be adapted. The source owns classification of confidence; this adapter does not duplicate it.
 */
class PoseInputAdapter<F, L>(private val timestampMs: (F) -> Long, private val imageWidth: (F) -> Int,
    private val imageHeight: (F) -> Int, private val landmarks: (F) -> Iterable<L>,
    private val landmarkId: (L) -> Int, private val normalizedPoint: (L) -> AnglePoint?,
    private val quality: (L) -> MeasurementStatus) {
    fun adapt(frame: F): LivePoseInput {
        val observations = mutableMapOf<Int, CoordinateObservation>()
        for (landmark in landmarks(frame)) {
            val id = landmarkId(landmark)
            require(id in 0..32 && id !in observations) { "Invalid or duplicate anatomical identifier" }
            val status = quality(landmark)
            val point = if (status == MeasurementStatus.VALID) normalizedPoint(landmark) else null
            observations[id] = CoordinateObservation(point, status)
        }
        return LivePoseInput(timestampMs(frame), imageWidth(frame), imageHeight(frame), observations.toMap())
    }
}
