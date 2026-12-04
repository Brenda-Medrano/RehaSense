# P03 — Joint-angle geometry

Uses P02 models unchanged. AnglePoint is a geometry-only argument, not a replacement for PoseLandmark or the camera coordinate models.

- Caller supplies three points (proximal, joint vertex, distal), method and explicit source quality status. Only VALID permits geometry. Missing points and invalid quality produce no numeric angle. A negative timestamp or unsupported convention is a programming error (P02 invariant); temporal validation must reject invalid frames before calling.
- IMAGE_2D requires image pixels and no Z. Convert normalized X/Y using respective image dimensions from the same frame; reuse the existing conversion when verified. Never use overlay coordinates. WORLD_3D_ESTIMATE requires three finite coordinates in estimated meters, not normalized depth. No silent fallback or mixing methods.
- Minimum segment lengths default to 1 pixel or 0.000001 estimated meters. These are configurable numerical guards, not clinical or confidence thresholds. Bounds, landmark confidence, temporal quality and smoothing belong to P04; callers must not claim VALID without checking quality.
- u = first - vertex; v = last - vertex. Normalize both vectors, clamp dot product to [-1,1], calculate acos in degrees. SEGMENT_ANGLE is unsigned 0..180. KNEE_FLEXION_FROM_EXTENSION = 180 - segment angle; only valid for knees and cannot distinguish hyperextension.
- Hip shoulder-hip-knee is a trunk-relative approximation. Ankle knee-ankle-foot index gives a segment angle, not signed dorsiflexion/plantarflexion. Select anatomical landmarks, never mirrored preview labels.

P03 is a pure, stateless calculator. No camera, Firebase, Room, UI or detector modifications. PoseFrame mapping and PoseQualityPolicy reuse are deferred until their actual contracts can be verified in P04. No results are displayed yet. JointAngleCalculatorTest covers 18 cases. No clinical precision claimed.
