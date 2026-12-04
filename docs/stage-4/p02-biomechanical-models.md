# P02 — Biomechanical domain models

P02 adds Kotlin-only contracts. No camera, Room, Firebase, or UI code changes.

- `JointType`: six anatomical joints. Left and right mean the subject's sides.
- `MeasurementMethod`: image-plane 2D or inferred world-space 3D. Both are estimates.
- `AngleConvention`: unsigned segment angle 0–180 degrees, or knee flexion measured from extension (180 minus segment angle). Hip and ankle currently accept only segment angle; signed clinical conventions are not implemented.
- `JointMeasurement`: timestamp in milliseconds (same monotonic time base as source), method, convention, status, nullable angle. A valid zero is different from missing. Non-valid measurements have no angle. Negative timestamps cannot be represented; source validators must reject them before creating results. INVALID_TIMESTAMP can represent invalid sequence timing at a nonnegative timestamp.
- `BiomechanicalFrameResult`: exactly one measurement per explicitly requested joint, including unavailable ones. No mixed methods or timestamps. VALID/PARTIAL/UNAVAILABLE refer to derived measurements, not raw pose confidence. A missing unrequested joint is not a failure.
- `ExerciseDefinition`: structural metadata only. No clinical goals, phase thresholds, or exercise algorithms yet.

## Integration boundary

P03 must inspect BodyLandmark, PoseCoordinates, PoseLandmark and PoseFrame before mapping their real APIs. P04 must inspect and reuse PoseQuality and PoseQualityPolicy rather than implement a second raw pose quality system. MeasurementStatus expresses the outcome of derived measurements; it does not score raw pose quality. No duplicate coordinate model, entity or repository is added. The mapping from pose data to joint identities is deliberately deferred. Future IMU input requires a new calibrated adapter and a new measurement method, not fictional image coordinates.

## Verification

Run the focused JUnit test class, then assembleDebug, testDebugUnitTest and lintDebug. RED introduces the tests before models exist; unresolved model references are expected. GREEN implements the contracts. Documentation is a third commit. This is not a clinical validation, and no angles are computed yet.
