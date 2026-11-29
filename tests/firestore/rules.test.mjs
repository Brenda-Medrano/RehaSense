import { before, after, beforeEach, test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { doc, getDoc, setDoc, updateDoc, deleteDoc, serverTimestamp, collection, collectionGroup, query, where, limit, getDocs } from 'firebase/firestore';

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
      rules: readFileSync(new URL('../../firestore.rules', import.meta.url), 'utf8')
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

// Patch 06: clinician directory is derived solely from ACTIVE, patient-consented links.
const activePatientsQuery = (db, therapistUid = 'physio-123') =>
  query(collectionGroup(db, 'therapists'),
    where('therapistUid', '==', therapistUid), where('status', '==', 'ACTIVE'), limit(50));

async function createPatientWithLink(db, id, status) {
  await setDoc(doc(db, 'users', id), registration(id, `Paciente ${id}`));
  await setDoc(link(db, id), {
    patientUid: id, therapistUid: 'physio-123', status: 'PENDING',
    createdAt: serverTimestamp(), updatedAt: serverTimestamp()
  });
  if (status === 'ACTIVE') {
    await updateDoc(link(professional(), id), {status: 'ACTIVE', updatedAt: serverTimestamp()});
  }
}

test('verified professional lists only own ACTIVE consensual links', async () => {
  await createPatientWithLink(patient(), 'patient-123', 'ACTIVE');
  const results = await assertSucceeds(getDocs(activePatientsQuery(professional())));
  if (results.size !== 1 || results.docs[0].get('patientUid') !== 'patient-123') {
    throw new Error('Directory should contain exactly the active patient');
  }
});

test('PENDING links are not included in a clinical directory', async () => {
  await createPatientWithLink(patient(), 'patient-123', 'PENDING');
  const results = await assertSucceeds(getDocs(activePatientsQuery(professional())));
  if (!results.empty) throw new Error('Pending consent must not appear');
});

test('patient, outsider and unverified professional cannot enumerate patients', async () => {
  await createPatientWithLink(patient(), 'patient-123', 'ACTIVE');
  await assertFails(getDocs(activePatientsQuery(patient())));
  await assertFails(getDocs(activePatientsQuery(attacker())));
  await assertFails(getDocs(query(collectionGroup(professional(), 'therapists'), limit(50))));
});

test('unverified professionals and searches for another UID cannot list patients', async () => {
  await createPatientWithLink(patient(), 'patient-123', 'ACTIVE');
  await env.withSecurityRulesDisabled(async ctx => {
    await setDoc(doc(ctx.firestore(), 'users', 'unverified-123'), {
      uid: 'unverified-123', displayName: 'Professional pending',
      role: 'PHYSIOTHERAPIST', status: 'ACTIVE'
    });
  });
  const unverified = env.authenticatedContext('unverified-123').firestore();
  await assertFails(getDocs(activePatientsQuery(unverified, 'unverified-123')));
  await assertFails(getDocs(activePatientsQuery(professional(), 'other-uid')));
});

test('revocation removes patient from professional directory', async () => {
  await createPatientWithLink(patient(), 'patient-123', 'ACTIVE');
  const first = await assertSucceeds(getDocs(activePatientsQuery(professional())));
  if (first.size !== 1) throw new Error('Missing active patient');
  await assertSucceeds(deleteDoc(link(patient())));
  const afterRevoke = await assertSucceeds(getDocs(activePatientsQuery(professional())));
  if (!afterRevoke.empty) throw new Error('Revoked patient must disappear');
  await assertFails(getDoc(doc(professional(), 'users', 'patient-123')));
});


// P07: curated exercise catalogue is read-only for confirmed accounts.
test('patient and verified therapist may list published exercise records only', async () => {
  await env.withSecurityRulesDisabled(async ctx => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'users', 'patient-123'), { uid: 'patient-123', displayName: 'Paciente', role: 'PATIENT', status: 'ACTIVE' });
    await setDoc(doc(db, 'exercises', 'published-01'), {
      title: 'Movilidad de hombros', category: 'Movilidad', description: 'Ejercicio general',
      instructions: ['Paso 1'], estimatedMinutes: 5, status: 'PUBLISHED'
    });
    await setDoc(doc(db, 'exercises', 'draft-01'), {
      title: 'Borrador', category: 'Otro', description: 'Oculto',
      instructions: ['Paso 1'], estimatedMinutes: 5, status: 'DRAFT'
    });
  });
  const pDb = patient();
  const tDb = professional();
  const publishedQuery = db => query(collection(db, 'exercises'), where('status', '==', 'PUBLISHED'), limit(50));
  const patientDocs = await assertSucceeds(getDocs(publishedQuery(pDb)));
  const therapistDocs = await assertSucceeds(getDocs(publishedQuery(tDb)));
  assert.equal(patientDocs.size, 1);
  assert.equal(therapistDocs.size, 1);
  await assertSucceeds(getDoc(doc(pDb, 'exercises', 'published-01')));
  await assertFails(getDoc(doc(pDb, 'exercises', 'draft-01')));
});

test('exercise catalogue refuses unauthorized readers and all mobile writes', async () => {
  await env.withSecurityRulesDisabled(async ctx => {
    await setDoc(doc(ctx.firestore(), 'exercises', 'published-01'), {
      title: 'Movilidad', category: 'General', description: 'Descripción',
      instructions: ['Paso 1'], estimatedMinutes: 5, status: 'PUBLISHED'
    });
  });
  const published = db => doc(db, 'exercises', 'published-01');
  await assertFails(getDoc(published(env.unauthenticatedContext().firestore())));
  await assertFails(getDoc(published(attacker())));
  await assertFails(setDoc(doc(professional(), 'exercises', 'new-exercise'), {status: 'PUBLISHED'}));
  await assertFails(updateDoc(published(professional()), {title: 'Modificado'}));
  await assertFails(deleteDoc(published(professional())));
});

test('exercise catalogue refuses unfiltered or unbounded collection queries', async () => {
  await env.withSecurityRulesDisabled(async ctx => {
    await setDoc(doc(ctx.firestore(), 'users', 'patient-123'), {
      uid: 'patient-123', displayName: 'Paciente', role: 'PATIENT', status: 'ACTIVE'
    });
  });
  await assertFails(getDocs(query(collection(patient(), 'exercises'), limit(50))));
  await assertFails(getDocs(query(collection(patient(), 'exercises'), where('status', '==', 'PUBLISHED'))));
  await assertFails(getDocs(query(collection(patient(), 'exercises'), where('status', '==', 'PUBLISHED'), limit(51))));
});
