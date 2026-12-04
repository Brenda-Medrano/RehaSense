# P06 — Exercise phase state machine

Depends on the P02 domain contracts, P04 ProcessedJointFrame and P05 MovementAnalyzer. No SDK, database or UI dependency.

Use one ExerciseStateMachine per exercise, session and measurement method. For each non-null P04 update, obtain the primary P05 MovementResult and call `process(frame, movement)` in timestamp order. Skip null updates; do not manufacture missing frames. Required joints must all have valid measurements and no reported discontinuity; unrelated joints do not invalidate the cycle. The primary measurement and movement must match. A loss, outlier, discontinuity, excessive time gap or timeout interrupts the cycle; duplicates/older updates are ignored. Reset both analyzer and state machine at session boundaries. A missing primary is rejected as invalid data, not zero degrees.

## Transition rules

- WAITING_INITIAL: two or more confirmed STABLE samples in the initial zone spanning initialHoldMs.
- INITIAL: confirmed outbound direction outside the initial zone starts a cycle.
- OUTBOUND: confirmed outbound or stable samples in the target zone spanning targetHoldMs (at least two samples). Confirmed premature reverse aborts.
- TARGET: confirmed opposite direction starts RETURNING. Target denotes a sustained zone, not a detected exact maximum.
- RETURNING: confirmed stable samples in the initial zone spanning returnHoldMs (at least two samples) complete the cycle. A confirmed new outbound direction before completion aborts.
- COMPLETED: one-update event `completedCycle`; next accepted continuous frame reuses the confirmed initial position. No cumulative counter yet (P07).

A pending/unknown direction does not satisfy a dwell; it resets the dwell candidate. Only `CONFIRMED` P05 directions advance the state machine. The cycle clock begins at confirmed departure, not actual physical motion onset. Dwell and cycle timeout are based on monotonic timestamps. Timeout, loss and reversal are conservative: real fast or interrupted cycles may be missed rather than counted without sufficient evidence.

## Config

The initial and target boundaries are distinct, in [0,180] degrees. If target > initial, initial is <= initial boundary, target is >= target boundary; inverse when target < initial. Direction labels come from P02 convention. `SEGMENT_ANGLE` is not a clinical flexion measurement. The default demonstration squat uses knee flexion from extension, primary knee selected, both knees required for detection quality, initial <=15°, target >=70°, 200 ms initial, 150 ms target, 200 ms return, 400 ms max gap, 30 s max cycle. These are **technical demonstration settings only**, not therapeutic goals or normal ranges. Bilateral validity is not bilateral motion/form confirmation. P06 does not detect physical depth, true peak flexion, or unsafe posture, and the other four exercise presets need further definition/validation.

## Verification

Run `:app:testDebugUnitTest --tests "com.rehasense.app.domain.biomechanics.exercise.ExerciseStateMachineTest"`, all unit tests, assembleDebug and lintDebug. Synthetic tests include the actual P05 MovementAnalyzer feeding the state machine. Camera-based validation and clinical validation are separate. No Firebase or Room changes.
