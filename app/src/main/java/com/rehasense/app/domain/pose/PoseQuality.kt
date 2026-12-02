package com.rehasense.app.domain.pose

enum class PoseQualityState { NO_POSE, PARTIAL, COMPLETE }

/** Completeness of observation, not accuracy or clinical quality. */
class PoseQuality internal constructor(
    val state: PoseQualityState,
    usable: Set<BodyLandmark>,
    unusable: Set<BodyLandmark>
) {
    private val usableSnapshot = usable.toSet()
    private val unusableSnapshot = unusable.toSet()
    val usableLandmarks: Set<BodyLandmark> get() = usableSnapshot.toSet()
    val unusableLandmarks: Set<BodyLandmark> get() = unusableSnapshot.toSet()
    val usableCount: Int get() = usableSnapshot.size
    val expectedCount: Int get() = usableSnapshot.size + unusableSnapshot.size
}
