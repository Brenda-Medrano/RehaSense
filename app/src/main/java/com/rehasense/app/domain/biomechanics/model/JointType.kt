package com.rehasense.app.domain.biomechanics.model

/** Anatomical joint identity; left/right refer to the person, not the preview. */
enum class JointType {
    LEFT_HIP, RIGHT_HIP,
    LEFT_KNEE, RIGHT_KNEE,
    LEFT_ANKLE, RIGHT_ANKLE;

    val isKnee: Boolean
        get() = this == LEFT_KNEE || this == RIGHT_KNEE
}

/** Camera-derived estimates, not calibrated clinical measurements. */
enum class MeasurementMethod { IMAGE_2D, WORLD_3D_ESTIMATE }

/** Unsigned angles in degrees; the knee convention is not valid for other joints. */
enum class AngleConvention {
    SEGMENT_ANGLE,
    KNEE_FLEXION_FROM_EXTENSION;

    fun supports(joint: JointType): Boolean =
        this == SEGMENT_ANGLE || joint.isKnee
}
