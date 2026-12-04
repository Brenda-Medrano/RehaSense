package com.rehasense.app.data.camera

/** CameraX resolution preferences, not guarantees. Interval limits inference, not preview FPS. */
enum class VisionCaptureMode(val width: Int, val height: Int, val minIntervalMs: Long) {
    STANDARD(640, 480, 100L),
    LOW_LOAD(480, 360, 200L)
}
