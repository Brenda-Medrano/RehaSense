# P04: Coordinate validation and filtering

## Input and quality

The filter consumes anatomical keys supplied by an adapter. Use the existing BodyLandmark and PoseQualityPolicy after checking their exact signatures. Do not introduce another confidence threshold. Map per-point source verdicts into MeasurementStatus; absent or unknown confidence must not be promoted to VALID. The default input status is UNKNOWN_CONFIDENCE. No production camera adapter is included because the current pose contracts could not be inspected.

IMAGE_2D expects normalized x/y in [0,1], no z, and original inference coordinate dimensions; output is pixels. WORLD_3D_ESTIMATE expects finite x/y/z in estimated meters; negative world coordinates are valid. No silent fallback or mixing methods. The image bounds policy is conservative. Do not use preview coordinates. Ensure the dimensions match the coordinate space after any camera rotation or crop; reset when camera geometry changes, even if dimensions remain equal.

## Temporal handling

An explicit empty detection produces TRACKING_LOST. Omitted inference must not call process. Non-increasing or negative timestamps return null without updating state. Missing/invalid points clear their histories. A gap strictly greater than maxGapMs or an image-size change resets history. The first accepted sample seeds the filter. A jump is rejected without moving the last accepted anchor; recovery re-seeds and marks discontinuity. A prolonged gap from the last accepted sample permits reacquisition. Invalid geometric angles also break continuity.

EMA: alpha = 1 - exp(-dt/tau). Defaults: tau=100 ms, maxGapMs=400 ms, 3 image diagonals/s or 5 estimated m/s for jump rejection. All defaults are provisional engineering parameters, not clinical cutoffs. Jump rejection may discard fast genuine motion. Filtered data has lag. Both need testing on recordings and real devices. The speed of a landmark in the image is not the patient's physical velocity.

## Joint processing

JointCoordinateProcessor shares filtering across mapped points and calls the existing JointAngleCalculator. Each joint mapping specifies anatomical identifiers and the P02 angle convention. No automatic mapping is assumed. If several points fail, the first failing point in triplet order supplies the joint status. The result has no numeric angle for invalid joints. The first valid sample and each interrupted series carry a discontinuity flag.

Downstream consumers MUST reset velocity, phase and repetition tracking for affected joints on discontinuity; never bridge invalid intervals. ROM can retain earlier valid measurements with quality context. Instantiate per session, use one sequential consumer off the main thread, and reset on session end, camera reconfiguration or source change. Never treat a null update as a sample. Store only summaries later.

Tests use synthetic observations. The real pose adapter, Android Gradle, physical-device and clinical validation remain pending.
