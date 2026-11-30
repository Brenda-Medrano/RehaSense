package com.rehasense.app.data.remote.firebase

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.rehasense.app.domain.model.CloudProfileStatus
import com.rehasense.app.domain.model.CloudUserRole
import com.rehasense.app.domain.programs.ProgramDraft
import com.rehasense.app.domain.programs.RehabProgram
import com.rehasense.app.domain.programs.RehabProgramPolicy
import com.rehasense.app.domain.programs.ProgramAssignmentCommitPolicy
import com.rehasense.app.domain.programs.ProgramAssignmentEvidence
import com.rehasense.app.domain.repository.ExerciseCatalogRepository
import com.rehasense.app.domain.repository.RehabProgramRepository

/** Server-confirmed programs only; no offline optimistic success or clinical notes. */
class FirebaseRehabProgramRepository(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val catalogue: ExerciseCatalogRepository
) : RehabProgramRepository {
    private fun uid(): String = auth.currentUser?.uid ?: error("Inicia sesión para continuar")
    private fun sessionMatches(expected: String) {
        check(auth.currentUser?.uid == expected) { "La sesión cambió" }
    }

    private suspend fun currentProfile(expected: String) =
        firestore.collection("users").document(expected).get(Source.SERVER).awaitFirebaseTask().also {
            sessionMatches(expected)
            check(it.exists() && !it.metadata.isFromCache && !it.metadata.hasPendingWrites()) {
                "No se pudo confirmar el perfil con el servidor"
            }
            check(it.getString("uid") == expected) { "Identidad de perfil inválida" }
        }

    private suspend fun verifyConsent(patientUid: String, therapistUid: String) {
        val link = firestore.collection("care_links").document(patientUid)
            .collection("therapists").document(therapistUid)
            .get(Source.SERVER).awaitFirebaseTask()
        sessionMatches(therapistUid)
        check(link.exists() && !link.metadata.isFromCache && !link.metadata.hasPendingWrites() &&
            link.getString("patientUid") == patientUid &&
            link.getString("therapistUid") == therapistUid && link.getString("status") == "ACTIVE") {
            "No existe consentimiento activo para este paciente"
        }
    }

    private suspend fun verifiedProfessional(expected: String) {
        val doc = currentProfile(expected)
        val snapshot = FirestoreUserMapper.map(
            expected, doc.data.orEmpty(), doc.metadata.isFromCache, doc.metadata.hasPendingWrites()
        )
        check(RehabProgramPolicy.canAssign(expected, snapshot)) { "Acreditación profesional no confirmada" }
    }

    private fun folder(patientUid: String) = firestore.collection("rehabilitation_programs")
        .document(patientUid).collection("items")

    private fun map(doc: DocumentSnapshot): RehabProgram? {
        if (!doc.exists() || doc.metadata.isFromCache || doc.metadata.hasPendingWrites()) return null
        val ids = doc.get("exerciseIds") as? List<*> ?: return null
        val names = ids.map { it as? String ?: return null }
        val week = doc.getLong("sessionsPerWeek")?.takeIf { it in 1L..7L }?.toInt() ?: return null
        return RehabProgramPolicy.parse(
            doc.id, doc.getString("patientUid"), doc.getString("therapistUid"),
            doc.getString("title"), names, week, doc.getString("status")
        )
    }

    override suspend fun listForPatient(patientUid: String): List<RehabProgram> {
        require(RehabProgramPolicy.validId(patientUid)) { "Paciente inválido" }
        val userUid = uid()
        val me = currentProfile(userUid)
        if (userUid == patientUid) {
            check(me.getString("role") == CloudUserRole.PATIENT.name &&
                me.getString("status") == CloudProfileStatus.ACTIVE.name) {
                "Tu perfil de paciente no está activo"
            }
        } else {
            verifiedProfessional(userUid)
            verifyConsent(patientUid, userUid)
        }
        val baseQuery = folder(patientUid).whereEqualTo("status", "ACTIVE")
        // A clinician must request only programs assigned by their own UID.
        val scoped = if (userUid == patientUid) baseQuery
            else baseQuery.whereEqualTo("therapistUid", userUid)
        val result = scoped.limit(30).get(Source.SERVER).awaitFirebaseTask()
        sessionMatches(userUid)
        check(!result.metadata.isFromCache && !result.metadata.hasPendingWrites()) {
            "No se pudieron confirmar programas con el servidor"
        }
        return result.documents.mapNotNull(::map).filter { it.patientUid == patientUid }
            .sortedBy { it.title.lowercase() }
    }

    override suspend fun assign(draft: ProgramDraft): RehabProgram {
        require(RehabProgramPolicy.validate(draft)) { "Verifica el título, los ejercicios y la frecuencia" }
        val clinician = uid()
        // Initial checks provide useful errors; they are NOT sufficient to authorize the write.
        verifiedProfessional(clinician)
        verifyConsent(draft.patientUid, clinician)
        val reference = folder(draft.patientUid).document()
        val professionalRef = firestore.collection("users").document(clinician)
        val patientRef = firestore.collection("users").document(draft.patientUid)
        val linkRef = firestore.collection("care_links").document(draft.patientUid)
            .collection("therapists").document(clinician)
        val exerciseRefs = draft.exerciseIds.map { firestore.collection("exercises").document(it) }

        // All read operations occur BEFORE transaction.set. Firestore transactions fail
        // offline and re-run when any read document changes: no queued clinical assignments.
        firestore.runTransaction { transaction ->
            check(auth.currentUser?.uid == clinician) { "La sesión cambió durante la asignación" }
            val professional = transaction.get(professionalRef)
            val patient = transaction.get(patientRef)
            val link = transaction.get(linkRef)
            val exercises = exerciseRefs.map { transaction.get(it) }
            val publishedIds = exerciseRefs.zip(exercises).mapNotNull { (ref, doc) ->
                ref.id.takeIf { doc.exists() && doc.getString("status") == "PUBLISHED" }
            }
            val evidence = ProgramAssignmentEvidence(
                sessionUid = auth.currentUser?.uid,
                therapistDocumentUid = professional.getString("uid"),
                therapistRole = professional.getString("role"),
                therapistStatus = professional.getString("status"),
                patientDocumentUid = patient.getString("uid"),
                patientRole = patient.getString("role"),
                patientStatus = patient.getString("status"),
                linkPatientUid = link.getString("patientUid"),
                linkTherapistUid = link.getString("therapistUid"),
                linkStatus = link.getString("status"),
                publishedExerciseIds = publishedIds
            )
            check(ProgramAssignmentCommitPolicy.canCommit(draft, evidence)) {
                "La acreditación, el consentimiento o los ejercicios cambiaron. Actualiza y reintenta."
            }
            val serverTime = FieldValue.serverTimestamp()
            transaction.set(reference, mapOf(
                "patientUid" to draft.patientUid,
                "therapistUid" to clinician,
                "title" to draft.title,
                "exerciseIds" to draft.exerciseIds,
                "sessionsPerWeek" to draft.sessionsPerWeek,
                "status" to "ACTIVE",
                "createdAt" to serverTime,
                "updatedAt" to serverTime
            ))
            reference.id
        }.awaitFirebaseTask()
        sessionMatches(clinician)
        // A transaction commit can succeed even if the following confirmation read fails.
        // Report uncertainty, NEVER silently retry and duplicate the assignment.
        val confirmed = reference.get(Source.SERVER).awaitFirebaseTask()
        sessionMatches(clinician)
        return map(confirmed) ?: error("No fue posible confirmar el programa en el servidor; revisa tus programas antes de repetir.")
    }
}
