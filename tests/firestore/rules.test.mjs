import { before, after, beforeEach, test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { doc, getDoc, setDoc, updateDoc, deleteDoc, serverTimestamp, collection, collectionGroup, query, where, limit, getDocs, writeBatch } from 'firebase/firestore';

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


// P08: clinician-authorized, patient-scoped exercise programs; no clinical notes.
const program = (db, patientId = 'patient-123', id = 'plan-1') =>
  doc(db, 'rehabilitation_programs', patientId, 'items', id);
const programData = (patientId = 'patient-123', therapistId = 'physio-123', ids = ['ex-1']) => ({
  patientUid: patientId, therapistUid: therapistId, title: 'Plan de movilidad',
  exerciseIds: ids, sessionsPerWeek: 3, status: 'ACTIVE',
  createdAt: serverTimestamp(), updatedAt: serverTimestamp()
});
async function setupProgramCase({ activeLink = true, published = true } = {}) {
  await assertSucceeds(setDoc(doc(patient(), 'users', 'patient-123'), registration('patient-123', 'Ana Ruiz')));
  await env.withSecurityRulesDisabled(async ctx => {
    await setDoc(doc(ctx.firestore(), 'exercises', 'ex-1'), {
      title: 'Movilidad', category: 'General', description: 'Texto', instructions: ['Paso'],
      estimatedMinutes: 5, status: published ? 'PUBLISHED' : 'DRAFT'
    });
  });
  await assertSucceeds(setDoc(link(patient()), {
    patientUid: 'patient-123', therapistUid: 'physio-123', status: 'PENDING',
    createdAt: serverTimestamp(), updatedAt: serverTimestamp()
  }));
  if (activeLink) {
    await assertSucceeds(updateDoc(link(professional()), { status: 'ACTIVE', updatedAt: serverTimestamp() }));
  }
}

test('P08 verified therapist can assign published exercises with consent', async () => {
  await setupProgramCase();
  const t = professional();
  await assertSucceeds(setDoc(program(t), programData()));
  const loaded = await assertSucceeds(getDoc(program(patient())));
  assert.equal(loaded.get('title'), 'Plan de movilidad');
  const assigned = await assertSucceeds(getDocs(query(
    collection(t, 'rehabilitation_programs', 'patient-123', 'items'),
    where('status', '==', 'ACTIVE'), where('therapistUid', '==', 'physio-123'), limit(30)
  )));
  assert.equal(assigned.size, 1);
});

test('P08 patient and outsider cannot assign or modify an assigned program', async () => {
  await setupProgramCase();
  await assertFails(setDoc(program(patient()), programData('patient-123', 'patient-123')));
  await assertFails(setDoc(program(attacker()), programData('patient-123', 'attacker-123')));
  await assertSucceeds(setDoc(program(professional()), programData()));
  await assertFails(updateDoc(program(professional()), { title: 'Modificado' }));
  await assertFails(deleteDoc(program(professional())));
  await assertFails(getDoc(program(attacker())));
});

test('P08 refuses unpublished exercise IDs, bad frequencies and unlinked clinicians', async () => {
  await setupProgramCase({activeLink: false});
  await assertFails(setDoc(program(professional()), programData()));
  await assertSucceeds(updateDoc(link(professional()), {status: 'ACTIVE', updatedAt: serverTimestamp()}));
  await assertFails(setDoc(program(professional()), programData('patient-123', 'physio-123', ['no-such-exercise'])));
  await assertFails(setDoc(program(professional()), {...programData(), sessionsPerWeek: 9}));
  await assertFails(setDoc(program(professional()), {...programData(), exerciseIds: ['ex-1', 'ex-1']}));
  await assertFails(setDoc(program(professional()), {...programData(), clinicalNotes: 'No permitido'}));
});

test('P08 revocation removes professional access while patient retains own program', async () => {
  await setupProgramCase();
  await assertSucceeds(setDoc(program(professional()), programData()));
  await assertSucceeds(deleteDoc(link(patient())));
  await assertFails(getDoc(program(professional())));
  await assertFails(getDocs(query(collection(professional(), 'rehabilitation_programs', 'patient-123', 'items'),
    where('status', '==', 'ACTIVE'), where('therapistUid', '==', 'physio-123'), limit(30))));
  await assertSucceeds(getDoc(program(patient())));
});


test('P08 another verified therapist cannot view programs they did not assign', async () => {
  await setupProgramCase();
  await assertSucceeds(setDoc(program(professional()), programData()));
  await env.withSecurityRulesDisabled(async ctx => {
    await setDoc(doc(ctx.firestore(), 'users', 'physio-2'), {
      uid: 'physio-2', displayName: 'Another therapist', role: 'PHYSIOTHERAPIST', status: 'VERIFIED'
    });
    await setDoc(link(ctx.firestore(), 'patient-123', 'physio-2'), {
      patientUid: 'patient-123', therapistUid: 'physio-2', status: 'ACTIVE'
    });
  });
  const second = env.authenticatedContext('physio-2').firestore();
  // A direct read of a program assigned by another therapist must be denied.
  await assertFails(getDoc(program(second)));

  // A correctly constrained query is allowed, but it must return no foreign programs.
  const ownPrograms = await assertSucceeds(getDocs(query(
    collection(second, 'rehabilitation_programs', 'patient-123', 'items'),
    where('status', '==', 'ACTIVE'), where('therapistUid', '==', 'physio-2'), limit(30)
  )));
  assert.equal(ownPrograms.size, 0, 'another therapist must not see foreign programs');

  // A query that could enumerate programs from all therapists must be denied.
  await assertFails(getDocs(query(
    collection(second, 'rehabilitation_programs', 'patient-123', 'items'),
    where('status', '==', 'ACTIVE'), limit(30)
  )));
});

// P09: patient self-reported session completion, immutable and scoped by program.
const session = (db, patientId = 'patient-123', programId = 'plan-1', sessionId = 'session-1') =>
  doc(db, 'rehabilitation_programs', patientId, 'items', programId, 'sessions', sessionId);
const sessionData = (patientId = 'patient-123', programId = 'plan-1', minutes = 25) => ({
  patientUid: patientId, programId, durationMinutes: minutes,
  status: 'COMPLETED', completedAt: serverTimestamp()
});
async function setupSessionCase() {
  await setupProgramCase();
  await assertSucceeds(setDoc(program(professional()), programData()));
}
const sessionHistory = (db, patientId = 'patient-123', programId = 'plan-1', max = 30) =>
  query(collection(db, 'rehabilitation_programs', patientId, 'items', programId, 'sessions'),
    limit(max));

test('P09 patient can record completion and both authorized parties can see it', async () => {
  await setupSessionCase();
  const p = patient(), t = professional();
  await assertSucceeds(setDoc(session(p), sessionData()));
  const own = await assertSucceeds(getDocs(sessionHistory(p)));
  assert.equal(own.size, 1);
  assert.equal(own.docs[0].get('durationMinutes'), 25);
  const clinician = await assertSucceeds(getDocs(sessionHistory(t)));
  assert.equal(clinician.size, 1);
});

test('P09 clinician, outsider and anonymous users cannot forge session completion', async () => {
  await setupSessionCase();
  await assertFails(setDoc(session(professional()), sessionData()));
  await assertFails(setDoc(session(attacker()), sessionData()));
  const anonymous = env.unauthenticatedContext().firestore();
  await assertFails(setDoc(session(anonymous), sessionData()));
});

test('P09 invalid durations, timestamps, status and extra medical fields are rejected', async () => {
  await setupSessionCase();
  const p = patient();
  await assertFails(setDoc(session(p), sessionData('patient-123', 'plan-1', 0)));
  await assertFails(setDoc(session(p), sessionData('patient-123', 'plan-1', 181)));
  await assertFails(setDoc(session(p), {...sessionData(), completedAt: new Date(0)}));
  await assertFails(setDoc(session(p), {...sessionData(), status: 'PENDING'}));
  await assertFails(setDoc(session(p), {...sessionData(), diagnosis: 'No autorizado'}));
  await assertFails(setDoc(session(p), sessionData('other-patient')));
  await assertFails(setDoc(session(p, 'patient-123', 'other-program'), sessionData('patient-123', 'other-program')));
});

test('P09 sessions are immutable and collection history requires a bounded query', async () => {
  await setupSessionCase();
  await assertSucceeds(setDoc(session(patient()), sessionData()));
  await assertFails(updateDoc(session(patient()), {durationMinutes: 55}));
  await assertFails(deleteDoc(session(patient())));
  await assertFails(getDocs(sessionHistory(patient(), 'patient-123', 'plan-1', 31)));
  await assertFails(getDocs(sessionHistory(attacker())));
});

test('P09 revoked therapist loses history access while patient retains it', async () => {
  await setupSessionCase();
  await assertSucceeds(setDoc(session(patient()), sessionData()));
  await assertSucceeds(deleteDoc(link(patient())));
  await assertFails(getDoc(session(professional())));
  await assertFails(getDocs(sessionHistory(professional())));
  await assertSucceeds(getDoc(session(patient())));
});

test('P09 another linked therapist cannot read history of another assignment', async () => {
  await setupSessionCase();
  await assertSucceeds(setDoc(session(patient()), sessionData()));
  await env.withSecurityRulesDisabled(async ctx => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'users', 'physio-2'), {
      uid: 'physio-2', role: 'PHYSIOTHERAPIST', status: 'VERIFIED', displayName: 'Segundo'
    });
    await setDoc(link(db, 'patient-123', 'physio-2'), {
      patientUid: 'patient-123', therapistUid: 'physio-2', status: 'ACTIVE'
    });
  });
  const other = env.authenticatedContext('physio-2').firestore();
  await assertFails(getDoc(session(other)));
  await assertFails(getDocs(sessionHistory(other)));
});

// P12: release regressions against role changes and consent withdrawal.
test('P12 revoking professional verification immediately blocks program and history reads', async () => {
  await setupSessionCase();
  await assertSucceeds(setDoc(session(patient()), sessionData()));
  await env.withSecurityRulesDisabled(async ctx => {
    await updateDoc(doc(ctx.firestore(), 'users', 'physio-123'), {status: 'PENDING'});
  });
  await assertFails(getDoc(program(professional())));
  await assertFails(getDocs(query(
    collection(professional(), 'rehabilitation_programs', 'patient-123', 'items'),
    where('status', '==', 'ACTIVE'), where('therapistUid', '==', 'physio-123'), limit(30)
  )));
  await assertFails(getDoc(session(professional())));
  await assertFails(setDoc(program(professional(), 'patient-123', 'plan-2'), programData()));
  await assertSucceeds(getDoc(program(patient())));
  await assertSucceeds(getDoc(session(patient())));
});

test('P12 revoked consent cannot be reused to create a new program', async () => {
  await setupProgramCase();
  await assertSucceeds(deleteDoc(link(patient())));
  await assertFails(setDoc(program(professional(), 'patient-123', 'new-plan'), programData()));
  await assertFails(getDoc(doc(professional(), 'users', 'patient-123')));
});

// Stage 4 P12-B: aggregate camera estimates, separate from self-reported completions.
const analysisId = '12345678-1234-1234-1234-123456789abc';
const analysis = (db, plan = 'plan-demo', id = analysisId) =>
  doc(db, 'rehabilitation_programs', 'patient-123', 'items', plan, 'biomechanical_analyses', id);
function aggregate() {
  const joint = knee => ({convention: knee ? 'KNEE_FLEXION_FROM_EXTENSION' : 'SEGMENT_ANGLE',
    minimumDegrees: 10, maximumDegrees: 10, romDegrees: null, validSamples: 1, invalidSamples: 0,
    discontinuitySamples: 0, validIntervals: 0, coveredDurationMs: 0,
    meanSpeedDegreesPerSecond: null, peakSpeedDegreesPerSecond: null});
  const pair = knee => ({convention: knee ? 'KNEE_FLEXION_FROM_EXTENSION' : 'SEGMENT_ANGLE',
    pairedAngleSamples: 1, unpairedAngleSamples: 0, leftRomDegrees: null, rightRomDegrees: null,
    romDifferenceDegrees: null, pairedIntervals: 0, pairedDurationMs: 0,
    meanSpeedDifferenceDegreesPerSecond: null, activeDurationDifferenceMs: null});
  return {patientUid: 'patient-123', programId: 'plan-demo', savedAt: serverTimestamp(),
    summary: {schemaVersion: 1, analysisId, exerciseId: 'squat_demo', method: 'IMAGE_2D',
      observedDurationMs: 0, acceptedFrames: 1, validFrames: 1, partialFrames: 0, unavailableFrames: 0,
      completedRepetitions: 0, joints: Object.fromEntries(['LEFT_HIP','RIGHT_HIP','LEFT_KNEE','RIGHT_KNEE','LEFT_ANKLE','RIGHT_ANKLE'].map(k=>[k,joint(k.endsWith('KNEE'))])),
      bilateral: {HIP: pair(false), KNEE: pair(true), ANKLE: pair(false)}}};
}
async function setupAnalysis() {
  await setupSessionCase();
  await env.withSecurityRulesDisabled(async ctx => {
    const db = ctx.firestore();
    await setDoc(doc(db,'exercises','squat_demo'), {status:'PUBLISHED'});
    await setDoc(program(db,'patient-123','plan-demo'), {
      patientUid:'patient-123', therapistUid:'physio-123', status:'ACTIVE', exerciseIds:['squat_demo']
    });
  });
}
const analysisQuery = (db,max=30) => query(collection(db,'rehabilitation_programs','patient-123','items','plan-demo','biomechanical_analyses'),limit(max));
const partIds = ['HIP','KNEE','ANKLE'];
const partRef = (ref,id) => doc(ref,'parts',id);
function writeAggregate(ref,data,options={}) {
  const {joints,bilateral,...header} = data.summary;
  const batch=writeBatch(ref.firestore);
  if (!options.omitHeader) batch.set(ref,{...data,layoutVersion:2,summary:header});
  for (const id of partIds) {
    if (options.omitPart===id) continue;
    const j=Object.fromEntries(Object.entries(joints).filter(([k])=>k===`LEFT_${id}` || k===`RIGHT_${id}` ||
      (id==='HIP' && !partIds.some(p=>k===`LEFT_${p}` || k===`RIGHT_${p}`))));
    const b=Object.fromEntries(Object.entries(bilateral).filter(([k])=>k===id || (id==='HIP' && !partIds.includes(k))));
    batch.set(partRef(ref,id),{joints:j,bilateral:b});
  }
  if(options.extraPart) batch.set(partRef(ref,'EXTRA'),{joints:{},bilateral:{}});
  return batch.commit();
}
test('S4 P12-B patient saves aggregate; assigned verified therapist reads; session counter unaffected', async () => {
  await setupAnalysis();
  await assertSucceeds(writeAggregate(analysis(patient()),aggregate()));
  await assertSucceeds(getDoc(analysis(patient())));
  await assertSucceeds(getDocs(analysisQuery(professional())));
  assert.equal((await assertSucceeds(getDocs(sessionHistory(patient(),'patient-123','plan-demo')))).size,0);
});
test('S4 P12-B rejects outsiders, anonymous and professional writes', async () => {
  await setupAnalysis();
  for(const db of [attacker(),professional(),env.unauthenticatedContext().firestore()]) await assertFails(writeAggregate(analysis(db),aggregate()));
  await assertSucceeds(writeAggregate(analysis(patient()),aggregate()));
  await assertFails(getDoc(analysis(attacker())));
  await assertFails(getDocs(analysisQuery(attacker())));
});
test('S4 P12-B rejects unassigned exercise and wrong document ID', async () => {
  await setupAnalysis();
  await assertFails(writeAggregate(analysis(patient(),'plan-1'),{...aggregate(),programId:'plan-1'}));
  await assertFails(writeAggregate(analysis(patient(),'plan-demo','other'),aggregate()));
  const d=aggregate(); d.summary.exerciseId='other'; await assertFails(writeAggregate(analysis(patient()),d));
});
test('S4 P12-B rejects raw fields at every nesting level', async () => {
  await setupAnalysis();
  const a=aggregate(); a.coordinates=[1,2]; await assertFails(writeAggregate(analysis(patient()),a));
  const b=aggregate(); b.summary.rawFrames=[]; await assertFails(writeAggregate(analysis(patient()),b));
  const c=aggregate(); c.summary.joints.LEFT_KNEE.x=0; await assertFails(writeAggregate(analysis(patient()),c));
  const d=aggregate(); d.summary.bilateral.HIP.image='raw'; await assertFails(writeAggregate(analysis(patient()),d));
});
test('S4 P12-B rejects invalid values, fabricated availability and coverage', async () => {
  await setupAnalysis();
  const a=aggregate(); a.summary.joints.LEFT_KNEE.minimumDegrees=NaN; await assertFails(writeAggregate(analysis(patient()),a));
  const b=aggregate(); b.summary.acceptedFrames=2; await assertFails(writeAggregate(analysis(patient()),b));
  const c=aggregate(); c.summary.joints.LEFT_KNEE.romDegrees=0; await assertFails(writeAggregate(analysis(patient()),c));
  const d=aggregate(); d.savedAt=new Date(0); await assertFails(writeAggregate(analysis(patient()),d));
});
test('S4 P12-B immutable reports and bounded history', async () => {
  await setupAnalysis(); await assertSucceeds(writeAggregate(analysis(patient()),aggregate()));
  await assertFails(writeAggregate(analysis(patient()),aggregate()));
  await assertFails(updateDoc(analysis(patient()),{'summary.completedRepetitions':2}));
  await assertFails(deleteDoc(analysis(patient())));
  await assertFails(getDocs(analysisQuery(patient(),31)));
});
test('S4 P12-B revoked consent blocks new reports and clinician reads; patient retains history', async () => {
  await setupAnalysis(); await assertSucceeds(writeAggregate(analysis(patient()),aggregate()));
  await assertSucceeds(deleteDoc(link(patient())));
  await assertFails(getDoc(analysis(professional())));
  await assertFails(getDocs(analysisQuery(professional())));
  await assertSucceeds(getDoc(analysis(patient())));
  const other='abcdefab-1234-1234-1234-123456789abc'; const d=aggregate(); d.summary.analysisId=other;
  await assertFails(writeAggregate(analysis(patient(),'plan-demo',other),d));
});
test('S4 P12-B other linked therapist and unverified assigned therapist cannot read', async () => {
  await setupAnalysis(); await assertSucceeds(writeAggregate(analysis(patient()),aggregate()));
  await env.withSecurityRulesDisabled(async ctx => {
    const db=ctx.firestore();
    await setDoc(doc(db,'users','physio-2'), {role:'PHYSIOTHERAPIST',status:'VERIFIED'});
    await setDoc(link(db,'patient-123','physio-2'), {status:'ACTIVE'});
    await updateDoc(doc(db,'users','physio-123'),{status:'PENDING'});
  });
  await assertFails(getDoc(analysis(env.authenticatedContext('physio-2').firestore())));
  await assertFails(getDoc(analysis(professional())));
});

test('S4 P12-B accepts nonempty ROM and speed intervals in all joints and pairs', async () => {
  await setupAnalysis(); const data=aggregate(); const s=data.summary;
  s.observedDurationMs=100; s.acceptedFrames=2; s.validFrames=2;
  for(const j of Object.values(s.joints)) Object.assign(j,{minimumDegrees:10,maximumDegrees:20,romDegrees:10,
    validSamples:2,validIntervals:1,coveredDurationMs:100,meanSpeedDegreesPerSecond:100,peakSpeedDegreesPerSecond:100});
  for(const b of Object.values(s.bilateral)) Object.assign(b,{pairedAngleSamples:2,leftRomDegrees:10,rightRomDegrees:10,
    romDifferenceDegrees:0,pairedIntervals:1,pairedDurationMs:100,meanSpeedDifferenceDegreesPerSecond:0,activeDurationDifferenceMs:0});
  await assertSucceeds(writeAggregate(analysis(patient()),data));
});


// Budget regression: a valid write in the same test prevents false success due to blanket denial.
test('S4 P12-B all six joints reject invalid numeric types and missing keys', async () => {
  await setupAnalysis();
  for (const key of Object.keys(aggregate().summary.joints)) {
    const bad = aggregate(); bad.summary.joints[key].validSamples = '1';
    await assertFails(writeAggregate(analysis(patient()),bad));
    const missing = aggregate(); delete missing.summary.joints[key].romDegrees;
    await assertFails(writeAggregate(analysis(patient()),missing));
  }
  await assertSucceeds(writeAggregate(analysis(patient()),aggregate()));
});
test('S4 P12-B all three bilateral maps reject extra keys and invalid counts', async () => {
  await setupAnalysis();
  for (const key of Object.keys(aggregate().summary.bilateral)) {
    const bad = aggregate(); bad.summary.bilateral[key].unpairedAngleSamples = -1;
    await assertFails(writeAggregate(analysis(patient()),bad));
    const extra = aggregate(); extra.summary.bilateral[key].raw = [];
    await assertFails(writeAggregate(analysis(patient()),extra));
  }
  await assertSucceeds(writeAggregate(analysis(patient()),aggregate()));
});

// Atomic layout: no incomplete, orphan, late or extra part may be written.
test('S4 P12-B atomic layout rejects incomplete and orphan reports', async () => {
  await setupAnalysis(); const ref=analysis(patient());
  for(const id of partIds) await assertFails(writeAggregate(ref,aggregate(),{omitPart:id}));
  await assertFails(writeAggregate(ref,aggregate(),{omitHeader:true}));
  await assertFails(writeAggregate(ref,aggregate(),{extraPart:true}));
  assert.equal((await getDoc(ref)).exists(),false);
  await assertSucceeds(writeAggregate(ref,aggregate()));
  for(const id of partIds) {
    const part=partRef(ref,id);
    await assertSucceeds(getDoc(part));
    await assertFails(setDoc(part,{joints:{},bilateral:{}}));
    await assertFails(deleteDoc(part));
  }
});
test('S4 P12-B parts enforce assigned therapist, revocation and bounded header history', async () => {
  await setupAnalysis(); await assertSucceeds(writeAggregate(analysis(patient()),aggregate()));
  for(const id of partIds) {
    await assertSucceeds(getDoc(partRef(analysis(professional()),id)));
    await assertFails(getDoc(partRef(analysis(attacker()),id)));
  }
  await assertFails(getDocs(collection(analysis(patient()),'parts')));
  await assertSucceeds(deleteDoc(link(patient())));
  for(const id of partIds) {
    await assertFails(getDoc(partRef(analysis(professional()),id)));
    await assertSucceeds(getDoc(partRef(analysis(patient()),id)));
  }
});

// Stage 6 P09: backward-compatible summary schema v2.
function fusionAggregate(combined = false) {
  const data = aggregate(); data.summary.schemaVersion = 2;
  data.summary.fusion = {requestedMode: combined ? 'CAMERA_AND_IMU' : 'CAMERA_ONLY',
    analysisMode: combined ? 'CAMERA_AND_IMU' : 'CAMERA_ONLY', visionOnlyFrames: combined ? 0 : 1,
    complementedFrames: combined ? 1 : 0, imuOnlyFrames: 0, unavailableFrames: 0,
    usableImuFrames: combined ? 1 : 0, endedImuSubscriptions: 0,
    peakAssociatedAccelerationIncludingGravity: combined ? 10 : null,
    peakAssociatedSegmentSpeedDegreesPerSecond: combined ? 20 : null};
  return data;
}
test('S6 P09 camera-only v2 is accepted and authorized therapist can read it', async () => {
  await setupAnalysis(); await assertSucceeds(writeAggregate(analysis(patient()),fusionAggregate()));
  await assertSucceeds(getDoc(analysis(professional())));
  await assertFails(getDoc(analysis(attacker())));
});
test('S6 P09 combined v2 preserves atomic layout', async () => {
  await setupAnalysis(); await assertFails(writeAggregate(analysis(patient()),fusionAggregate(true),{omitPart:'HIP'}));
  await assertSucceeds(writeAggregate(analysis(patient()),fusionAggregate(true)));
  await assertFails(updateDoc(analysis(patient()),{'summary.fusion.usableImuFrames':0}));
});
test('S6 P09 rejects inconsistent counts, modes, raw fields and impossible peaks', async () => {
  await setupAnalysis();
  for (const bad of [{usableImuFrames:0},{analysisMode:'CAMERA_ONLY'},{visionOnlyFrames:1},
    {requestedMode:'CAMERA_ONLY'},{rawSamples:[]},{peakAssociatedSegmentSpeedDegreesPerSecond:569},
    {peakAssociatedAccelerationIncludingGravity:null},{endedImuSubscriptions:-1}]) {
    const d = fusionAggregate(true); Object.assign(d.summary.fusion,bad);
    await assertFails(writeAggregate(analysis(patient()),d));
  }
  const d = fusionAggregate(); d.summary.fusion.peakAssociatedSegmentSpeedDegreesPerSecond=0;
  await assertFails(writeAggregate(analysis(patient()),d));
  const legacy = fusionAggregate(); legacy.summary.schemaVersion=1;
  await assertFails(writeAggregate(analysis(patient()),legacy));
  await assertSucceeds(writeAggregate(analysis(patient()),aggregate()));
});
