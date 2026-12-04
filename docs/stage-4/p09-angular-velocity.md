# P09 — Angular velocity estimation

## Contract

`AngularVelocityCalculator(method, conventions, config)` consumes every `ProcessedJointFrame` once, sequentially, before UI conflation. Use one calculator per exercise session and method. No Android, camera or persistence dependencies. `reset()` clears all anchors, statistics and ordering; discard pending previous-session frames.

`AngularVelocityUpdate.samples` provides per-joint `JointAngularVelocity`: signed degrees/second, absolute speed, interval start/end and `VelocityStatus`. Values are average slopes over the last accepted interval, not exact instantaneous derivatives. Only compare bilateral velocities for the same convention, method and identical interval endpoints (P10).

## Mathematics

For consecutive valid, continuous measurements, dt = (t2 - t1)/1000 seconds and rate = (angle2 - angle1)/dt. Knee flexion convention: positive means increasing estimated flexion; negative means decreasing flexion. Segment angle convention: positive/negative only describe geometric angle change, not anatomical movement direction. Stable valid angles can produce zero; missing data never produces zero.

Session signed mean = sum(delta angle) / sum(valid dt). Absolute mean = sum(abs(delta angle)) / sum(valid dt). Peak absolute = max(abs(rate)). A signed mean can cancel on return movements. These means are time-weighted; they include valid stationary intervals. Covered duration is the sum of accepted intervals, not total session duration. Statistics remain null until an accepted interval exists. Peak is the greatest observed interval-average magnitude, not the true instantaneous peak. Filtering and camera sampling affect all estimates.

## Continuity

Null P04 result = skipped frame; ignore it. Duplicate/older timestamps = ignore without mutation. Incompatible method or convention on a new frame = reject before state mutation. Invalid/missing measurement = clear that joint anchor. Explicit discontinuity = count it and, if valid, seed a new anchor without bridging. Long gap = seed anew; angular outlier = clear anchor and do not seed from outlier. One joint's loss does not invalidate other joints. Counters for discontinuities may overlap invalid samples; gap counts refer to gaps detected locally (P04 may already flag a discontinuity). No missing intervals are interpolated or included in statistics.

`AngularVelocityConfig.fromMovement(config)` shares P05's maximum gap and rate policy (defaults 400 ms and 720 degrees/s). These are provisional engineering protections, not clinical limits. P09 computes slopes even before P05 confirms movement direction; it does not duplicate the direction/hysteresis classifier. P10 should construct both from the same movement configuration. No per-repetition velocity aggregate yet; P09 provides session aggregates and interval values for further composition.

O(J) per frame and O(J) memory, where J is number of configured joints. No frame history retained. No clinical validation or hardware testing performed.
