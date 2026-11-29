package com.rehasense.app.data.remote.firebase

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.rehasense.app.domain.model.CloudUserRole
import com.rehasense.app.domain.model.CloudProfileStatus
import com.rehasense.app.domain.patients.LinkedPatient
import com.rehasense.app.domain.patients.PatientDirectoryPolicy
import com.rehasense.app.domain.repository.PatientDirectoryRepository

/** Server-only views over patient-consented links. No clinical document is read. */
class FirebasePatientDirectoryRepository(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore
) : PatientDirectoryRepository {
    private fun sessionUid() = auth.currentUser?.uid
        ?: throw IllegalStateException("Debes iniciar sesión")

    private fun checkSession(uid: String) {
        check(auth.currentUser?.uid == uid) { "La sesión cambió durante la consulta" }
    }

    private suspend fun verifiedTherapist(): String {
        val uid = sessionUid()
        val doc = firestore.collection("users").document(uid).get(Source.SERVER).awaitFirebaseTask()
        checkSession(uid)
        check(doc.exists() && doc.getString("uid") == uid) { "Perfil profesional no disponible" }
        val snapshot = FirestoreUserMapper.map(
            uid, doc.data.orEmpty(), doc.metadata.isFromCache, doc.metadata.hasPendingWrites()
        )
        check(PatientDirectoryPolicy.canRead(uid, snapshot)) {
            "No existe una verificación profesional confirmada"
        }
        return uid
    }

    private suspend fun patientSummary(patientUid: String, therapistUid: String): LinkedPatient? {
        val profile = firestore.collection("users").document(patientUid)
            .get(Source.SERVER).awaitFirebaseTask()
        checkSession(therapistUid)
        if (!profile.exists()) return null
        check(!profile.metadata.isFromCache && !profile.metadata.hasPendingWrites()) {
            "El perfil del paciente no está confirmado por el servidor"
        }
        if (profile.getString("uid") != patientUid ||
            profile.getString("role") != CloudUserRole.PATIENT.name ||
            profile.getString("status") != CloudProfileStatus.ACTIVE.name) return null
        val name = profile.getString("displayName")?.trim().orEmpty()
        if (name.isBlank()) return null
        return LinkedPatient(patientUid, name)
    }

    override suspend fun listLinkedPatients(): List<LinkedPatient> {
        val uid = verifiedTherapist()
        // Both equality filters and limit are mandatory under firestore.rules.
        val links = firestore.collectionGroup("therapists")
            .whereEqualTo("therapistUid", uid)
            .whereEqualTo("status", "ACTIVE")
            .limit(50)
            .get(Source.SERVER).awaitFirebaseTask()
        checkSession(uid)
        check(!links.metadata.isFromCache && !links.metadata.hasPendingWrites()) {
            "Las vinculaciones no están confirmadas por el servidor"
        }
        val patients = mutableListOf<LinkedPatient>()
        for (doc in links.documents) {
            val patientUid = doc.reference.parent.parent?.id ?: continue
            if (doc.id != uid || doc.metadata.hasPendingWrites() ||
                !PatientDirectoryPolicy.acceptsLink(
                    uid, patientUid,
                    doc.getString("patientUid"), doc.getString("therapistUid"), doc.getString("status")
                )) continue
            patientSummary(patientUid, uid)?.let(patients::add)
        }
        checkSession(uid)
        return patients.distinctBy { it.patientUid }.sortedBy { it.displayName.lowercase() }
    }

    override suspend fun getLinkedPatient(patientUid: String): LinkedPatient? {
        val uid = verifiedTherapist()
        val id = patientUid.trim()
        require(PatientDirectoryPolicy.validPatientUid(id)) { "Identificador inválido" }
        val doc = firestore.collection("care_links").document(id)
            .collection("therapists").document(uid)
            .get(Source.SERVER).awaitFirebaseTask()
        checkSession(uid)
        if (!doc.exists()) return null
        check(!doc.metadata.isFromCache && !doc.metadata.hasPendingWrites()) {
            "Vinculación no confirmada en el servidor"
        }
        if (!PatientDirectoryPolicy.acceptsLink(
                uid, id, doc.getString("patientUid"), doc.getString("therapistUid"), doc.getString("status")
            )) return null
        return patientSummary(id, uid)
    }
}
