# Stage 6 P07 — Session coordination

## Ownership and lifecycle

Create one `FusionSessionCoordinator` per camera analysis, using the patient's chosen `SessionMode` and Android elapsed realtime. Pass it to `CameraXController(fusionSession = ...)` and pass the **same** `coordinator.sources` to `WearableGattClient`. Do not create a BLE client or request BLE permissions in camera-only mode. If BLE is unavailable, start the existing camera analysis anyway. The P08 UI owns the camera and optional GATT client; this patch does not create a new screen or connect a device automatically.

The camera worker calls `recordFrame` on each accepted biomechanical result before UI conflation. It supplies the original engine's cumulative repetitions, processing ingress time and evaluation time. No second repetition engine, pose detector or camera is introduced. Only one camera binding is supported per coordinator because the upstream biomechanical processor resets on camera rebind. A camera restart is a new analysis; a BLE reconnect is not. When closing the camera, let its worker finish and deliver `finishAnalysis` before finalizing the coordinator. Normal finalization should seal the coordinator before tearing down GATT, to avoid counting the intentional teardown as an ended subscription. If GATT is released earlier, its accepted end event will be counted. Cancelled analyses may discard the runtime summary.

## Live state and coverage

`requestedMode` is the original patient preference; `snapshot(nowElapsedMs)` exposes the effective sources and independent connection/quality status. A disconnect, stale sample or denied permission must not call the camera close/restart path. Polling the snapshot never adds a coverage event; the recorded frame uses the sources actually available when that frame was evaluated. A later live snapshot can expose a different association for the last frame; it does not retroactively change coverage.

`FusionFrameCoverage` counts accepted camera-result events, including unavailable frames, not elapsed time or IMU packets. `complemented == 0` means CAMERA_ONLY; every accepted frame complemented means CAMERA_AND_IMU; intermediate coverage means CAMERA_WITH_PARTIAL_IMU. IMU-only observations are diagnostic and do not count as joint fusion. A zero-frame summary is not a completed analysis, and its repetition total is null. Ended subscription count represents accepted BLE subscription end events (including manual disconnect), not an independently inferred count of physical radio failures.

`setTimingEvidence` and `setPlacement` require actual validated per-stream information. No production timing limits are fabricated. The P04/P06 identity checks prevent evidence and placement from a previous GATT connection from being reused. Until new evidence is verified, the camera is independent and any usable IMU readings remain independent.

`finish(nowElapsedMs)` is idempotent. It rejects late frame/IMU events by sealing the source registry and returns a runtime-only aggregate without device addresses, raw images or raw samples. It does not stop hardware or write Room/Firestore. Preserve the Stage 4 summary and its persistence path; P09 will define storage compatibility.

## Validation

Run `:app:testDebugUnitTest --tests "*FusionSessionCoordinatorTest"`, then `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug`. The isolated Kotlin/JVM check executes the original bodies of all fusion tests, not Gradle/JUnit or Android instrumentation. Android controller integration, actual session UI, physical synchronization and hardware validation remain pending.
