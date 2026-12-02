package com.rehasense.app.domain.pose

data class PoseLandmark(
    val body: BodyLandmark,
    val normalized: NormalizedPosition,
    val world: WorldPosition?,
    val visibility: Float?,
    val presence: Float?
) {
    init {
        require(visibility == null || visibility in 0f..1f)
        require(presence == null || presence in 0f..1f)
    }
}
