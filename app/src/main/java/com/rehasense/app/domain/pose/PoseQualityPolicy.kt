package com.rehasense.app.domain.pose

enum class PoseLandmarkQuality { USABLE, MISSING, OUTSIDE_IMAGE, UNKNOWN_CONFIDENCE, LOW_CONFIDENCE }

/** Conservative starting policy: unknown confidence does not count as usable. */
class PoseQualityPolicy(
    private val minVisibility: Float = 0.5f,
    private val minPresence: Float = 0.5f
) {
    init {
        require(minVisibility in 0f..1f && minPresence in 0f..1f)
    }
    /** Same confidence criteria for every anatomical landmark, including auxiliary points. */
    fun classify(point: PoseLandmark?): PoseLandmarkQuality {
        if (point == null) return PoseLandmarkQuality.MISSING
        if (point.normalized.x !in 0f..1f || point.normalized.y !in 0f..1f)
            return PoseLandmarkQuality.OUTSIDE_IMAGE
        val visibility = point.visibility
        val presence = point.presence
        if (visibility == null || presence == null) return PoseLandmarkQuality.UNKNOWN_CONFIDENCE
        if (visibility < minVisibility || presence < minPresence) return PoseLandmarkQuality.LOW_CONFIDENCE
        return PoseLandmarkQuality.USABLE
    }

    fun evaluate(frame: PoseFrame): PoseQuality {
        val expected = BodyLandmark.lowerBody
        val usable = expected.filter { classify(frame.landmark(it)) == PoseLandmarkQuality.USABLE }.toSet()
        val state = when {
            frame.landmarks.isEmpty() -> PoseQualityState.NO_POSE
            usable.size == expected.size -> PoseQualityState.COMPLETE
            else -> PoseQualityState.PARTIAL
        }
        return PoseQuality(state, usable, expected - usable)
    }
}
