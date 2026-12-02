package com.rehasense.app.domain.pose

/** Conservative starting policy: unknown confidence does not count as usable. */
class PoseQualityPolicy(
    private val minVisibility: Float = 0.5f,
    private val minPresence: Float = 0.5f
) {
    init {
        require(minVisibility in 0f..1f && minPresence in 0f..1f)
    }
    fun evaluate(frame: PoseFrame): PoseQuality {
        val expected = BodyLandmark.lowerBody
        val usable = expected.filter { body ->
            frame.landmark(body)?.let { point ->
                val visibility = point.visibility
                val presence = point.presence
                point.normalized.x in 0f..1f && point.normalized.y in 0f..1f &&
                    visibility != null && visibility >= minVisibility &&
                    presence != null && presence >= minPresence
            } ?: false
        }.toSet()
        val state = when {
            frame.landmarks.isEmpty() -> PoseQualityState.NO_POSE
            usable.size == expected.size -> PoseQualityState.COMPLETE
            else -> PoseQualityState.PARTIAL
        }
        return PoseQuality(state, usable, expected - usable)
    }
}
