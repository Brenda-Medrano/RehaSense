# P05: Joint movement analysis

One MovementAnalyzer per session, joint, method and angle convention. Run serially off the UI thread. `process(ProcessedJointFrame)` consumes the exact P04 result and only the selected joint's discontinuity. Do not call for null (skipped/duplicate) P04 frames. Direct JointMeasurement input is supported with an explicit discontinuity flag. Mixing joint, convention or method is a caller error; create a new analyzer for a new series.

## Signal and parameters

Rate = (current angle - previous angle) * 1000 / elapsed milliseconds. This is internal, not a calibrated velocity metric; P09 will provide velocity results. Defaults: enter 10 deg/s, exit 5 deg/s, minimum net displacement 3 degrees, 150 ms confirmation and at least two successive intervals. A previously confirmed movement can continue above the lower exit threshold. The deadband can produce STABLE after the confirmation time. Between exit and enter with no active compatible motion, return UNKNOWN/PENDING. Direction and displacement must persist before confirmation. STABLE is relative to the configured rate deadband, not a guarantee of no displacement; slow drift can be classified stable. These provisional values are not therapeutic criteria. Noise, filtering lag, very slow movement and camera viewpoint affect classifications; tune with real recordings.

For KNEE_FLEXION_FROM_EXTENSION, increase means FLEXING and decrease EXTENDING, relative to estimated unsigned flexion. This cannot detect hyperextension separately. For SEGMENT_ANGLE, report only ANGLE_INCREASING or ANGLE_DECREASING, including hip/ankle. No anatomical direction is inferred from unsigned segment angles. A confirmed reversal emits directionChanged once, also across a confirmed stable period within the same uninterrupted series.

## Continuity and downstream contract

Non-increasing timestamps return null without changing state. Invalid samples, explicit P04 discontinuities, gaps greater than 400 ms (configurable) and angular jumps greater than 720 deg/s (configurable technical guard) interrupt the series. For an outlier, do not seed with the outlier; the next valid sample starts a fresh series. Initial, recovery and interruption results are UNKNOWN with continuityBroken=true. Incompatible series are rejected by require. reset clears all state including clock. No fabricated values or extrapolation.

P06 must invalidate any in-flight phase cycle on continuityBroken, and must not advance based on an invalid measurement, OUTLIER or unconfirmed direction. OUTLIER preserves the original P02 measurement for provenance but rejects its use as a motion signal; it is not a new geometry validity judgment. P08/P09 will explicitly decide their own quality policy and should not treat OUTLIER as a usable angle for temporal metrics. Stable and pending are different: pending is not confirmation of stability. No counting, phase transitions or clinical decisions in P05.

The P02-P04 source packages were used directly. The production PoseFrame adapter, Android Gradle and clinical validation remain outside this patch. All tests use controlled data.
