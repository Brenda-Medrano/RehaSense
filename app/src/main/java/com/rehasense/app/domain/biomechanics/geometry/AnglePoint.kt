package com.rehasense.app.domain.biomechanics.geometry

/** Geometry-only input, not a pose landmark. Pixels in 2D, estimated meters in 3D. */
data class AnglePoint(val x: Double, val y: Double, val z: Double? = null)
