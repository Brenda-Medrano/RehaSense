package com.rehasense.app.data.remote.firebase

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.rehasense.app.domain.model.CareLink
import com.rehasense.app.domain.model.CareLinkStatus
import com.rehasense.app.domain.model.CloudUserSnapshot
import com.rehasense.app.domain.repository.CloudProfileRepository

/** Server-backed access. Firestore rules remain the definitive authorization layer. */
class FirebaseProfileRepository(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore
) : CloudProfileRepository {

    private fun currentUid(): String = auth.currentUser?.uid
        ?: throw IllegalStateException("Debes iniciar sesión")

    private fun verifySession(uid: String) {
        check(currentUid() == uid) { "La sesión cambió durante la operación" }
    }

    override suspend fun getMine(): CloudUserSnapshot? {
        val uid = currentUid()
        // A cached role/verification MUST NOT be presented as confirmed authorization.
        val document = firestore.collection("users").document(uid)
            .get(Source.SERVER).awaitFirebaseTask()
        verifySession(uid)
        if (!document.exists()) return null
        return FirestoreUserMapper.map(
            uid, document.data.orEmpty(),
            document.metadata.isFromCache, document.metadata.hasPendingWrites()
        )
    }

    override suspend fun createPatientProfile(displayName: String): CloudUserSnapshot {
        val uid = currentUid()
        firestore.collection("users").document(uid).set(
            mapOf(
                "uid" to uid,
                "displayName" to displayName.trim(),
                "role" to "PATIENT",
                "status" to "ACTIVE",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).awaitFirebaseTask()
        verifySession(uid)
        return requireNotNull(getMine()) { "No se confirmó el perfil en el servidor" }
    }

    override suspend fun changeName(displayName: String): CloudUserSnapshot {
        val uid = currentUid()
        firestore.collection("users").document(uid)
            .update(mapOf("displayName" to displayName.trim(), "updatedAt" to FieldValue.serverTimestamp()))
            .awaitFirebaseTask()
        verifySession(uid)
        return requireNotNull(getMine())
    }

    override suspend fun requestProfessionalVerification(licenseNumber: String) {
        val uid = currentUid()
        firestore.collection("professional_requests").document(uid).set(
            mapOf(
                "uid" to uid,
                "licenseNumber" to licenseNumber.trim(),
                "status" to "PENDING",
                "createdAt" to FieldValue.serverTimestamp()
            )
        ).awaitFirebaseTask()
        verifySession(uid)
    }

    override suspend fun getProfessionalRequestStatus(): String? {
        val uid = currentUid()
        val request = firestore.collection("professional_requests").document(uid)
            .get(Source.SERVER).awaitFirebaseTask()
        verifySession(uid)
        return if (request.exists()) request.getString("status") else null
    }

    private fun linkDocument(patientUid: String, therapistUid: String) =
        firestore.collection("care_links").document(patientUid)
            .collection("therapists").document(therapistUid)

    override suspend fun requestTherapist(therapistUid: String) {
        val uid = currentUid()
        linkDocument(uid, therapistUid.trim()).set(
            mapOf(
                "patientUid" to uid,
                "therapistUid" to therapistUid.trim(),
                "status" to "PENDING",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).awaitFirebaseTask()
        verifySession(uid)
    }

    override suspend fun myCareLinks(): List<CareLink> {
        val uid = currentUid()
        val documents = firestore.collection("care_links").document(uid)
            .collection("therapists").get(Source.SERVER).awaitFirebaseTask()
        verifySession(uid)
        return documents.documents.mapNotNull { doc ->
            val status = doc.getString("status") ?: return@mapNotNull null
            val parsed = CareLinkStatus.entries.firstOrNull { it.name == status } ?: return@mapNotNull null
            if (doc.getString("patientUid") != uid || doc.getString("therapistUid") != doc.id) return@mapNotNull null
            CareLink(uid, doc.id, parsed)
        }
    }

    override suspend fun findIncomingRequest(patientUid: String): CareLink? {
        val uid = currentUid()
        val doc = linkDocument(patientUid.trim(), uid).get(Source.SERVER).awaitFirebaseTask()
        verifySession(uid)
        if (!doc.exists()) return null
        val status = CareLinkStatus.entries.firstOrNull { it.name == doc.getString("status") }
            ?: throw IllegalStateException("Estado de solicitud inválido")
        check(doc.getString("patientUid") == patientUid.trim() && doc.getString("therapistUid") == uid) {
            "Los identificadores no coinciden"
        }
        return CareLink(patientUid.trim(), uid, status)
    }

    override suspend fun respondIncomingRequest(patientUid: String, accept: Boolean) {
        val uid = currentUid()
        linkDocument(patientUid.trim(), uid).update(
            mapOf(
                "status" to if (accept) "ACTIVE" else "DECLINED",
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).awaitFirebaseTask()
        verifySession(uid)
    }

    override suspend fun revokeTherapist(therapistUid: String) {
        val uid = currentUid()
        linkDocument(uid, therapistUid.trim()).delete().awaitFirebaseTask()
        verifySession(uid)
    }
}
