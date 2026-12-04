# Stage 4 — P13: Final validation and targeted optimization

## Baseline and scope

Prepared against the user's P12B source export plus the delivered P12-B patches and the three corrections (reserved namespace, expression overhead, atomic storage). The working baseline has the four-document layout v2 and summary schema v1. The local reconstructed SHA is not the user's remote SHA. The user reported successful compilation of the preceding patch; the 42 emulator tests and end-to-end storage have not been confirmed. No changes to Firestore rules or Firebase configuration are made here.

The final patch adds regression coverage, extracts the layout codec from the Firebase SDK repository and removes two temporary lists per joint from the coordinate processing hot path. It does not replace the filter, change thresholds, alter anatomical mappings, change storage layout or update dependencies. The codec validates the complete aggregate before encoding and again on reconstruction; document authorization, account identity and server confirmation remain in the existing repository/rules. Splitting/joining alone is not a security boundary.

## Automated validation

- 229 selected previous Kotlin tests and 11 new cases (240 in total) executed on JVM using kotlinc and a local reflection runner with a test annotation stub. The Android Gradle/JUnit suite and Firebase Emulator were not executed in the preparation environment.
- Synthetic four-cycle sequence with irregular 90/100/110 ms spacing: exactly four events and a valid aggregate.
- Identical pixel-space geometry represented in 1000x1000, 1920x1080 and 480x640 images: angular agreement within 0.001 degrees. This is a numerical tolerance, not real-world precision.
- Missing poses and resolution changes: no velocity across the discontinuity. Interrupted incomplete cycle: zero repetitions.
- Invalid landmark priority remains in first/vertex/last order.
- 3600 synthetic frames with 100 ms timestamp spacing: 3565 valid, 35 unavailable, zero repetitions, 359900 ms observed interval, valid schema. Elapsed JVM time printed as informational only; no timing threshold is asserted.
- Layout v2 codec: round trip, missing/extra/swapped parts, wrong identity, unexpected nested fields, nonfinite values, invalid encoding.

The optimized joint processing reads three filtered points directly instead of allocating two lists per joint. It preserves the original ordering of invalid status and checks the same discontinuities. Six joints avoid 12 list construction operations on every accepted frame. This is a source-level reduction, not a measured reduction in RAM or battery use; no before/after device benchmark is claimed.

## Run in Windows

Before applying: P12-B including all three corrections must be committed; previous build and unit tests must pass. If the 42 emulator tests have not passed, do not deploy or merge until corrected.

After applying and committing P13, run from the repository root:

```powershell
npm --prefix tests/firestore ci # only if dependencies are missing or lockfile changed
powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\stage-4\Test-Stage4Final.ps1
```

The script uses the CLI version 15.38.1 seen in the user's previous successful emulator startup, checks the working tree and required paths, runs assembleDebug/testDebugUnitTest/lintDebug, then the demo-project emulator suite. It does not deploy. If the user has a connected authorized test device, add `-Instrumented` to the invocation. Inspect reports and expected counts; the script checks command exit codes, not the count of individual test cases. PowerShell and Android SDK were not available to execute the script here.

## Manual verification (test accounts and synthetic data only)

| ID | Procedure | Expected evidence |
| --- | --- | --- |
| M01 | Start camera, grant permission; deny/regrant separately | Correct permissions and no frozen UI |
| M02 | Test stable geometry, then hide a required knee | Unavailable metric, no invented angle or velocity |
| M03 | Perform comfortable supervised demonstration and incomplete movement | Valid cycle counts once, interrupted cycle does not count |
| M04 | Rotate, leave screen, stop/restart camera | Old callbacks do not contaminate another session |
| M05 | Finalize and review summary; select assigned squat_demo | Real aggregates only; explicit confirmation |
| M06 | Save to authorized test program, retry same id/program | Exactly header plus HIP/KNEE/ANKLE; no duplicate or session counter increment |
| M07 | Disconnect network before confirmation | No unconfirmed success; retry after reconnection |
| M08 | Patient and assigned verified professional refresh history | Both authorized reads reproduce summary |
| M09 | Other account and revoked link attempt fresh access | Denied; no stale authorized data on refreshed history |
| M10 | Inspect stored fields and logs | No images, video, raw coordinates, capture timestamps, credentials or real patient data |

## Device performance protocol

Use a low-, mid- and high-range Android device when available, one fixed resolution/camera/lighting configuration and only consented demonstration data. Record model, Android version, build SHA, thermal state, duration, existing inference performance (mean pipeline ms, model ms, result rate), Android Studio Profiler CPU/memory and visible UI responsiveness. Repeat the same workload three times per device for baseline P12-B and P13; report median and variability. Check that frame frequency changes do not change timing semantics. If using a synthetic replay, explicitly label it separately from real camera measurements. Record the actual measurements in the blank table; do not invent values.

| Device / Android / build | Run | Mean pipeline ms | Results/s | Memory before/after | Thermal / UI notes |
| --- | --- | --- | --- | --- | --- |
| Pending | 1 | Pending | Pending | Pending | Pending |
| Pending | 2 | Pending | Pending | Pending | Pending |
| Pending | 3 | Pending | Pending | Pending | Pending |

## Requirements and limitations

- Lower-body six joints: integrated 2D image-plane estimates. 3D estimated geometry exists in the domain but is not connected to production camera or Firebase storage; do not label 2D output as calibrated 3D.
- The only end-to-end exercise is `squat_demo`. Knee extension/flexion, heel raise and hip mobility require configuration, safe demonstration criteria, selection UI and storage policy/rule changes. The reusable engine exists but those four exercise flows are not delivered or validated. No automated therapeutic recommendations.
- Clinical validation: with a qualified physiotherapist, establish the protocol, safe subject-specific ranges and independent reference instrument (e.g. calibrated goniometer or appropriate motion capture). Obtain consent; compare paired measurements at predefined poses, account for occlusion/perspective, report mean absolute error, bias and repeatability with sample size and exclusions. No clinical use before sufficient validation. No specific clinical error threshold is assumed.
- Future IMU integration is not implemented. No raw sensor or pose recording is required for the current storage flow.
- Security and Firebase: 42 emulator cases, physical device and staging save/retry/read/revocation must be confirmed before deploying. The app does not establish that client-generated metrics are authentic clinical measurements. Existing cache/privacy limitations and per-program duplicate prevention remain.
- The final package delivery does not itself constitute acceptance. Close the stage only after recorded automated and manual evidence; outstanding requirements remain explicit.
