package com.rehasense.app.domain.biomechanics.session

import com.rehasense.app.domain.programs.RehabProgram
import org.junit.Test

class AnalysisStoragePolicyTest {
    private val id = "12345678-1234-1234-1234-123456789abc"
    private val program = RehabProgram("plan-1", "patient-123", "physio-123", "Plan demo", listOf("squat_demo"), 3)
    private fun payload(): Map<String, Any?> {
        fun joint(knee: Boolean) = mapOf("convention" to if (knee) "KNEE_FLEXION_FROM_EXTENSION" else "SEGMENT_ANGLE",
            "minimumDegrees" to 10.0, "maximumDegrees" to 10.0, "romDegrees" to null,
            "validSamples" to 1L, "invalidSamples" to 0L, "discontinuitySamples" to 0L,
            "validIntervals" to 0L, "coveredDurationMs" to 0L,
            "meanSpeedDegreesPerSecond" to null, "peakSpeedDegreesPerSecond" to null)
        fun pair(knee: Boolean) = mapOf("convention" to if (knee) "KNEE_FLEXION_FROM_EXTENSION" else "SEGMENT_ANGLE",
            "pairedAngleSamples" to 1L, "unpairedAngleSamples" to 0L,
            "leftRomDegrees" to null, "rightRomDegrees" to null, "romDifferenceDegrees" to null,
            "pairedIntervals" to 0L, "pairedDurationMs" to 0L,
            "meanSpeedDifferenceDegreesPerSecond" to null, "activeDurationDifferenceMs" to null)
        return mapOf("schemaVersion" to 1, "analysisId" to id, "exerciseId" to "squat_demo", "method" to "IMAGE_2D",
            "observedDurationMs" to 0L, "acceptedFrames" to 1L, "validFrames" to 1L, "partialFrames" to 0L,
            "unavailableFrames" to 0L, "completedRepetitions" to 0,
            "joints" to listOf("LEFT_HIP", "RIGHT_HIP", "LEFT_KNEE", "RIGHT_KNEE", "LEFT_ANKLE", "RIGHT_ANKLE")
                .associateWith { joint(it.endsWith("KNEE")) },
            "bilateral" to listOf("HIP", "KNEE", "ANKLE").associateWith { pair(it == "KNEE") })
    }
    private fun changeJoint(key: String, value: Any?): Map<String, Any?> {
        val p=payload(); val joints=p["joints"] as Map<*, *>; val left=joints["LEFT_KNEE"] as Map<*, *>
        return p + ("joints" to (joints + ("LEFT_KNEE" to (left + (key to value)))))
    }
    @Test fun acceptsExactAggregateWithUnavailableMetrics() { check(AnalysisStoragePolicy.validPayload(payload(), id)) }
    @Test fun rejectsWrongIdMethodAndExercise() {
        check(!AnalysisStoragePolicy.validPayload(payload(), "different"))
        check(!AnalysisStoragePolicy.validPayload(payload()+("method" to "WORLD_3D_ESTIMATE"), id))
        check(!AnalysisStoragePolicy.validPayload(payload()+("exerciseId" to "other"), id))
    }
    @Test fun requiresAssignedExerciseAndPatient() {
        check(AnalysisStoragePolicy.eligible(program,"patient-123","squat_demo"))
        check(!AnalysisStoragePolicy.eligible(program,"other","squat_demo"))
        check(!AnalysisStoragePolicy.eligible(program.copy(exerciseIds=listOf("squat")),"patient-123","squat_demo"))
        check(!AnalysisStoragePolicy.eligible(program,"patient-123","other"))
    }
    @Test fun refusesUnknownRootAndNestedFields() {
        check(!AnalysisStoragePolicy.validPayload(payload()+("coordinates" to listOf(0,1)),id))
        check(!AnalysisStoragePolicy.validPayload(changeJoint("rawPose", listOf(0,1)),id))
    }
    @Test fun rejectsNonFiniteAndOutOfBoundsAngles() {
        check(!AnalysisStoragePolicy.validPayload(changeJoint("minimumDegrees", Double.NaN),id))
        check(!AnalysisStoragePolicy.validPayload(changeJoint("maximumDegrees",181.0),id))
        check(!AnalysisStoragePolicy.validPayload(changeJoint("minimumDegrees",15.0),id))
    }
    @Test fun noSyntheticRomOrSpeedWithInsufficientSamples() {
        check(!AnalysisStoragePolicy.validPayload(changeJoint("romDegrees",0.0),id))
        check(!AnalysisStoragePolicy.validPayload(changeJoint("meanSpeedDegreesPerSecond",0.0),id))
    }
    @Test fun rejectsInconsistentCoverageAndNumericTypes() {
        check(!AnalysisStoragePolicy.validPayload(payload()+("acceptedFrames" to 2L),id))
        check(!AnalysisStoragePolicy.validPayload(payload()+("validFrames" to 1.0),id))
        check(!AnalysisStoragePolicy.validPayload(changeJoint("invalidSamples",1L),id))
    }
    @Test fun retryComparisonNormalizesFirestoreIntegerRepresentationButNotDifferentValues() {
        check(AnalysisStoragePolicy.samePayload(payload(),payload()+("schemaVersion" to 1L)))
        check(!AnalysisStoragePolicy.samePayload(payload(),payload()+("completedRepetitions" to 1L)))
        check(!AnalysisStoragePolicy.samePayload(payload(),payload()+("extra" to null)))
    }
}
