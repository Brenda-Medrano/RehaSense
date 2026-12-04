package com.rehasense.app.domain.fusion

/** Patient preference, independent of permission, connection and signal quality. */
enum class SessionMode {
    CAMERA_ONLY, CAMERA_AND_IMU;

    val imuRequested: Boolean get() = this == CAMERA_AND_IMU
}

/** Actual contributing sources for an individual result, not a connection state. */
enum class AnalysisSources { NONE, VISION_ONLY, IMU_ONLY, VISION_AND_IMU }

/** Effective session coverage, to be derived from observed contributions at session end.
 * No IMU contribution means CAMERA_ONLY even if the patient requested an IMU.
 * Partial means the IMU contributed during only part of the analysis.
 */
enum class SessionAnalysisMode { CAMERA_ONLY, CAMERA_AND_IMU, CAMERA_WITH_PARTIAL_IMU }
