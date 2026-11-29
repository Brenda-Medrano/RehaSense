import { before, after, beforeEach, test } from 'node:test';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { doc, getDoc, setDoc, updateDoc, deleteDoc, serverTimestamp } from 'firebase/firestore';

const projectId = 'demo-rehasense-p04';
let env;
const user = uid => doc(env.authenticatedContext(uid).firestore(), 'users', uid);
const patient = () => env.authenticatedContext('patient-123').firestore();
const professional = () => env.authenticatedContext('physio-123').firestore();
const attacker = () => env.authenticatedContext('attacker-123').firestore();
const registration = (uid, name, role = 'PATIENT', status = 'ACTIVE') => ({
  uid, displayName: name, role, status,
  createdAt: serverTimestamp(), updatedAt: serverTimestamp()
});
const link = (db, patientId = 'patient-123', therapistId = 'physio-123') =>
  doc(db, 'care_links', patientId, 'therapists', therapistId);

before(async () => {
  env = await initializeTestEnvironment({
    projectId,
    firestore: {
      host: '127.0.0.1', port: 8080,
      rules: readFileSync(resolve(process.cwd(), 'firestore.rules'), 'utf8')
    }
  });
});
after(async () => { if (env) await env.cleanup(); });
beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async ctx => {
    const db = ctx.firestore();
    // Only trusted server/admin operations may verify professionals.
    await setDoc(doc(db, 'users', 'physio-123'), {
      uid: 'physio-123', displayName: 'Licensed clinician',
      role: 'PHYSIOTHERAPIST', status: 'VERIFIED'
    });
  });
});

test('anonymous clients cannot read users', async () => {
  const db = env.unauthenticatedContext().firestore();
  await assertFails(getDoc(doc(db, 'users', 'physio-123')));
});

test('patient may create own basic profile but not promote role', async () => {
  const db = patient();
  await assertSucceeds(setDoc(doc(db, 'users', 'patient-123'), registration('patient-123', 'Ana Ruiz')));
  await assertFails(updateDoc(doc(db, 'users', 'patient-123'), {role: 'PHYSIOTHERAPIST'}));
  await assertFails(updateDoc(doc(db, 'users', 'patient-123'), {status: 'VERIFIED'}));
  await assertSucceeds(updateDoc(doc(db, 'users', 'patient-123'), {displayName: 'Ana', updatedAt: serverTimestamp()}));
  await assertFails(getDoc(doc(attacker(), 'users', 'patient-123')));
});

test('self creation of a verified clinician is forbidden', async () => {
  const db = attacker();
  await assertFails(setDoc(doc(db, 'users', 'attacker-123'),
    registration('attacker-123', 'Unauthorized', 'PHYSIOTHERAPIST', 'VERIFIED')));
});

test('professional request cannot be self approved', async () => {
  const db = patient();
  await assertSucceeds(setDoc(doc(db, 'users', 'patient-123'), registration('patient-123', 'Ana Ruiz')));
  const request = doc(db, 'professional_requests', 'patient-123');
  await assertSucceeds(setDoc(request, {
    uid: 'patient-123', licenseNumber: 'LIC-12345', status: 'PENDING', createdAt: serverTimestamp()
  }));
  await assertFails(updateDoc(request, {status: 'APPROVED'}));
});

test('consent requires patient request and verified therapist acceptance', async () => {
  const p = patient(), t = professional(), a = attacker();
  await assertSucceeds(setDoc(doc(p, 'users', 'patient-123'), registration('patient-123', 'Ana Ruiz')));
  await assertFails(setDoc(link(t), {
    patientUid: 'patient-123', therapistUid: 'physio-123', status: 'ACTIVE',
    createdAt: serverTimestamp(), updatedAt: serverTimestamp()
  }));
  await assertSucceeds(setDoc(link(p), {
    patientUid: 'patient-123', therapistUid: 'physio-123', status: 'PENDING',
    createdAt: serverTimestamp(), updatedAt: serverTimestamp()
  }));
  await assertFails(getDoc(link(a)));
  await assertFails(updateDoc(link(p), {status: 'ACTIVE', updatedAt: serverTimestamp()}));
  await assertSucceeds(updateDoc(link(t), {status: 'ACTIVE', updatedAt: serverTimestamp()}));
  await assertSucceeds(getDoc(doc(t, 'users', 'patient-123')));
  await assertSucceeds(deleteDoc(link(p)));
  await assertFails(getDoc(doc(t, 'users', 'patient-123')));
});

test('clinical collections stay locked', async () => {
  const db = professional();
  await assertFails(getDoc(doc(db, 'sessions', 'session-01')));
  await assertFails(setDoc(doc(db, 'patients', 'patient-123'), {name: 'No'}));
});


test('patient cannot select an unverified therapist', async () => {
  const p = patient();
  await assertSucceeds(setDoc(doc(p, 'users', 'patient-123'), registration('patient-123', 'Ana Ruiz')));
  await assertFails(setDoc(link(p, 'patient-123', 'attacker-123'), {
    patientUid: 'patient-123', therapistUid: 'attacker-123', status: 'PENDING',
    createdAt: serverTimestamp(), updatedAt: serverTimestamp()
  }));
});

test('approved links cannot be elevated or edited by either party', async () => {
  const p = patient(), t = professional();
  await assertSucceeds(setDoc(doc(p, 'users', 'patient-123'), registration('patient-123', 'Ana Ruiz')));
  await assertSucceeds(setDoc(link(p), {
    patientUid: 'patient-123', therapistUid: 'physio-123', status: 'PENDING',
    createdAt: serverTimestamp(), updatedAt: serverTimestamp()
  }));
  await assertFails(updateDoc(link(attacker()), {status: 'ACTIVE', updatedAt: serverTimestamp()}));
  await assertSucceeds(updateDoc(link(t), {status: 'ACTIVE', updatedAt: serverTimestamp()}));
  await assertFails(updateDoc(link(t), {status: 'PENDING', updatedAt: serverTimestamp()}));
  await assertFails(updateDoc(link(t), {therapistUid: 'attacker-123', updatedAt: serverTimestamp()}));
});
