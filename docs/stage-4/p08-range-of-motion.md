# Stage 4 — P08: Observed range of motion

The calculator consumes P04 `ProcessedJointFrame`, optionally with the corresponding P06 `ExercisePhaseResult` and P07 `RepetitionUpdate.newRepetition`. It is Kotlin-only and does not modify existing components.

## Measurement contract

- Configure one exercise ID, measurement method and a convention for every tracked joint. Optional goals specify **ROM** in degrees, not peak flexion or a prescribed normal range. There are no default clinical goals.
- For each accepted frame, valid angles update running minimum and maximum. Invalid or absent joints increment invalid sample counts, never supply a fabricated value. P04 discontinuity flags are counted separately (including initial acquisition); a valid reacquired point may update extrema.
- Observed ROM = maximum - minimum when at least two valid samples exist. With one sample, extrema exist but ROM is null. With two identical valid samples, ROM is 0. With no samples, extrema and ROM are null.
- Session extrema may span discontinuous intervals; they are observed extrema, not evidence of one continuous motion. Goal comparison is only a numeric comparison of observed ROM with a supplied goal. False does not prove inability to reach the goal, especially with missing data; true does not imply correct posture or therapeutic success.
- Duplicate and older timestamps are ignored. A different method or configured joint convention is rejected before changing state. Time is monotonic source milliseconds.

## Repetition contract

Use the same frame for P05, P06, P07 and P08, sequentially, before UI conflation. Example:

```kotlin
val phase = movement.process(processed)?.let { machine.process(processed, it) }
val repetition = counter.process(phase)?.newRepetition
val romUpdate = rom.process(processed, phase, repetition)
```

A repetition accumulator starts at the first OUTBOUND event whose `cycleStartedAtMs` equals the frame timestamp. It includes the confirmed start and completion samples. It does not include the earlier initial dwell or movement before P06 confirmed departure, so it may underestimate the full anatomical excursion. A missing phase, interruption or abandoned cycle discards the active repetition accumulator, not session extrema. Completion must match P07's newly counted record. If the beginning was not consumed, no repetition ROM is emitted. Optional joints may have partial data; inspect counts. P06 already invalidates cycles with broken required-joint tracking. P08 does not independently recognize phases.

`process(null)` is an omitted input, not a tracking-loss frame; pass actual invalid measurements and P06 interruptions. Reset the calculator with other components at each session boundary after discarding queued events. Consume each `completedRange` before UI throttling. Only the last completed range is retained. Persisting summaries belongs to P12.

State is bounded by the number of configured joints (six currently); no sample or repetition history is retained. Each update creates bounded snapshots and looks up measurements in the P02 frame. The method and convention are preserved in results.

## Verification

Run `:app:testDebugUnitTest --tests "com.rehasense.app.domain.biomechanics.metrics.RangeOfMotionCalculatorTest"`, then assembleDebug, testDebugUnitTest and lintDebug. The 23 P08 tests cover extrema, quality, goals, temporal rejection, repetition lifecycle and integration with the real P05–P07 classes. These are mathematical/software tests, not clinical validation.
