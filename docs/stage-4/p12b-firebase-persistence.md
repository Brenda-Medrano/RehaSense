# Stage 4 P12-B — Authorized aggregate persistence

## Contract

- Only the existing `squat_demo` preset and `IMAGE_2D` are supported by storage schema v1. A trusted administrator must publish an educational catalogue document with ID `squat_demo`, then a verified, actively linked professional must assign that exact ID to an active program. There is no client catalogue write or exercise-name matching. Existing programs with other IDs must not be relabelled or silently reused. Create a new demo program if necessary.
- Explicit save after review. Path: `rehabilitation_programs/{patientUid}/items/{programId}/biomechanical_analyses/{analysisId}`. Four fields: patientUid, programId, savedAt (server timestamp), summary (P12-A's explicit aggregate). Does not write to `sessions`, alter the activity evolution calculation, or imply a prescribed exercise was correctly performed. The result is client-generated and can be forged by an authorized modified client; it is not verified clinical evidence.
- Creation: active patient owning the program, active program with assigned published exercise, verified assigned clinician and active link. Reads reuse canReadSession; existing reports remain readable to the patient after revocation; clinician reads require current verification, assignment and consent. No client updates/deletes, no collection-group grant. Privileged retention/deletion/export policy is a separate operational task.
- Server rules require exact nested field sets and validate scalar types, bounds, availability and coverage. Local Kotlin additionally checks arithmetic consistency. This is a privacy/schema/authorization boundary, not attestation of the measurement source. All fields remain aggregated, no frames, coordinates, clinical notes or absolute capture timestamps. Schema v1 bounds: 3 h observed interval, 200,000 accepted frames, angles 0..180, speed 0..720 plus numerical tolerance; engineering limits only.
- Stable UUID per program; transaction reads existing document first and accepts an identical retry without a write; conflicting payload rejected. Confirmation is a server read. A timeout or leaving the screen can occur after a server commit; retry the same summary and program, or inspect history. The UI locks program selection on the first attempt. This is per-program idempotency, not global uniqueness across programs/modified clients.
- History queries last 30 by savedAt, existing single-field indexing suffices with default Firestore indexing. No cache results displayed; SDK disk cache configuration is not changed by this patch. The UI clears on background/navigation and revalidates on entry/refresh; data already delivered while a screen remains open is not remotely erased by a revocation. No real patient data until access/retention/cache policies have been validated.

## Verification gate

Run Android Gradle and all Firestore emulator tests on a demo project. Do not deploy rules if any positive or negative case fails. The new populated-summary test also guards the Rules expression budget; emulator compilation and actual evaluation remain mandatory. Test with two synthetic accounts and an unrelated account. Confirm only the aggregate is stored and no session completion record is created.

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
npm --prefix tests/firestore ci
npx firebase-tools emulators:exec --config firebase.p06.json --project demo-rehasense-p04 --only firestore "npm --prefix tests/firestore test"
```

After all pass, verify project ID and deploy only the versioned rules to an authorized test Firebase project. Use a trusted administrator for catalogue publication, not a mobile client. Test patient save, same-ID retry, clinician history, wrong account, revocation, offline failure and correct empty/null display. The old rules remain unchanged outside the new match/helpers; no new composite index is required.
