package com.rehasense.app.data.biomechanics

import com.rehasense.app.domain.biomechanics.geometry.AnglePoint
import com.rehasense.app.domain.biomechanics.model.MeasurementStatus
import com.rehasense.app.domain.pose.PoseFrame
import com.rehasense.app.domain.pose.PoseLandmark
import com.rehasense.app.domain.pose.PoseLandmarkQuality
import com.rehasense.app.domain.pose.PoseQualityPolicy

/** Bridge from the actual Stage 3 inference coordinates, never from preview/mirrored pixels. */
class Stage3PoseInputAdapter(policy: PoseQualityPolicy = PoseQualityPolicy()) {
    private val delegate = PoseInputAdapter<PoseFrame, PoseLandmark>(
        timestampMs = { it.timestampMs }, imageWidth = { it.imageWidth }, imageHeight = { it.imageHeight },
        landmarks = { it.landmarks }, landmarkId = { it.body.id },
        normalizedPoint = { AnglePoint(it.normalized.x.toDouble(), it.normalized.y.toDouble()) },
        quality = { point ->
            when (policy.classify(point)) {
                PoseLandmarkQuality.USABLE -> MeasurementStatus.VALID
                PoseLandmarkQuality.MISSING -> MeasurementStatus.MISSING_LANDMARK
                PoseLandmarkQuality.OUTSIDE_IMAGE -> MeasurementStatus.INVALID_COORDINATES
                PoseLandmarkQuality.UNKNOWN_CONFIDENCE -> MeasurementStatus.UNKNOWN_CONFIDENCE
                PoseLandmarkQuality.LOW_CONFIDENCE -> MeasurementStatus.LOW_CONFIDENCE
            }
        }
    )
    fun adapt(frame: PoseFrame): LivePoseInput = delegate.adapt(frame)
}
