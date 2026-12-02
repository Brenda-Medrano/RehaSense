package com.rehasense.app.data.camera
/** Raw buffer metadata, not oriented pose coordinates. No image is retained. */
data class CameraFrame(val width: Int, val height: Int, val rotationDegrees: Int, val timestampNs: Long) {
    init {
        require(width > 0 && height > 0)
        require(rotationDegrees in setOf(0, 90, 180, 270))
        require(timestampNs >= 0)
    }
    val timestampMs: Long get() = timestampNs / 1_000_000L
}
