# Stage 6 P09 — Fusion aggregate persistence

## Proposed schema change and justification

Keep the existing immutable `biomechanical_analyses/{analysisId}` header and HIP, KNEE, ANKLE parts, layoutVersion 2 and single transaction. Logical schemaVersion 1 remains valid; schemaVersion 2 adds exactly one `summary.fusion` map. No new collections, indexes, migrations or changes to rehab completion records. The existing repository and codec automatically encode/decode the extra header field through the extended allowlist. New readers accept both versions. Older applications cannot read v2 with their strict v1 decoder: update both patient and therapist clients before writing v2. Deploy rules only after explicit approval and emulator regression tests; until then v2 writes are rejected (v1 data remains unchanged). Do not deploy from this patch automatically.

## Meaning

- `requestedMode` is patient preference; `analysisMode` is derived from actual complemented frames, not connection. CAMERA_ONLY means no joint analysis complemented, even if independent IMU data exists.
- `visionOnlyFrames`, `complementedFrames`, `imuOnlyFrames`, `unavailableFrames` partition all accepted coordinator frames. `usableImuFrames` counts camera events at which an independent valid, fresh, calibrated V1 sample exists, including complemented events. These are event counts, not time coverage, BLE packet counts or medical quality.
- `endedImuSubscriptions` counts ended subscriptions, including intentional stops, not necessarily unexpected disconnects. Bounds are defensive engineering limits.
- The two peak fields are maximum magnitudes over real time-associated samples only (m/s² including gravity; deg/s segment angular speed). They are null when no association is recorded, not zero. If placement changes, peaks may reflect different segments; they are not per-joint measurements, not gravity-corrected, not clinical estimates. No raw samples, IDs, orientation, placement or capture timestamps are persisted.
- Attach metadata only when the final visual summary and coordinator agree on total events and repetitions. Both come from the same explicit finish callback. On disagreement keep visual schema v1 and show a message. No fabricated historical modality. No implicit upload or second counter.
- Camera processing remains local. The existing explicit server-confirmed save needs Internet, verified authorization and an eligible assigned squat_demo program; no offline queue is added. No analysis is persisted when there are no valid visual measurements. Existing idempotent transaction checks the same aggregate on retry.
- P08 does not provide validated physical timing evidence. Thus the real app can show available independent IMU without producing associated peaks; synthetic tests exercise the association path. No accuracy claim.

## Verification

Run Gradle assembleDebug, testDebugUnitTest, lintDebug, then run the Firestore emulator suite with firebase.p06.json and demo-rehasense-p04. Check legacy read, authorized patient writes and therapist reads, rejects malformed data and unauthorized access, immutable four-document layout and no completion record. On device test only camera, hybrid without hardware, hybrid with usable but unsynchronized samples, disconnect, repeat save, legacy history. Check null metrics and no extra document. Do not deploy live rules if tests fail. No live deployment included.
