package com.rehasense.app.domain.pose

/** Coordinates relative to the oriented inference image; values may lie outside it. */
data class NormalizedPosition(val x: Float, val y: Float, val z: Float?) {
    init { require(x.isFinite() && y.isFinite() && (z == null || z.isFinite())) }
    fun toImage(width: Int, height: Int): ImagePosition {
        require(width > 0 && height > 0)
        return ImagePosition(x * width, y * height)
    }
}

/** Pixels in the inference image, not the preview surface. */
data class ImagePosition(val x: Float, val y: Float) {
    init { require(x.isFinite() && y.isFinite()) }
}

/** Model-estimated meters, not calibrated clinical measurements. */
data class WorldPosition(val x: Float, val y: Float, val z: Float) {
    init { require(x.isFinite() && y.isFinite() && z.isFinite()) }
}
