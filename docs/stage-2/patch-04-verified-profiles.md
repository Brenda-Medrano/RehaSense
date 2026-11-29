# RehaSense - Patch 04: Verified profiles and consent

## Scope
- Self-registration creates ONLY `users/{uid}` with `role=PATIENT`, `status=ACTIVE`.
- Professional requests are saved to `professional_requests/{uid}` with `status=PENDING`.
- A trusted administrator must verify the professional OFFLINE and change `users/{uid}` to `role=PHYSIOTHERAPIST`, `status=VERIFIED` using Firebase Console / trusted Admin SDK. Never do this from the mobile app.
- A patient initiates `care_links/{patientUid}/therapists/{therapistUid}` (`PENDING`). Only the verified therapist can change it to `ACTIVE` or `DECLINED`. The patient can delete at any time (revoke consent).
- All clinical collections remain inaccessible. Patients and therapists cannot inspect medical records until later rule designs are tested.
- `users` stores only a basic name and role. Never store diagnoses or medical details here.

## Critical deployment dependency
Until the new rules are verified with the emulator and published to the correct Firebase project, the Android UI may encounter `PERMISSION_DENIED`. DO NOT deploy the new app before publishing tested rules and DO NOT open Firestore in test mode. Verify the project ID in Firebase Console.

## Rule tests
Requires Java, Firebase CLI, Node/npm, and Firestore emulator (no production credentials):

```powershell
npm --prefix tests/firestore install
firebase emulators:exec --config firebase.p04.json --project demo-rehasense-p04 --only firestore "npm --prefix tests/firestore test"
```

## Clinical caution
The professional verification workflow is deliberately MANUAL. Compare a valid license/registration using a trusted external procedure; a user typing a number is NOT proof of credentials. Do not self-verify your own test account with production privileges without a trusted administrative process. Do not use real patient information in tests.

## Offline behavior
Profile roles are fetched with `Source.SERVER`, so cached roles cannot enable UI access when offline. Writes may remain pending; timeout messages do not imply the server saved them. Inspect state from the server before retrying.
