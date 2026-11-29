package com.rehasense.app.data.remote.firebase

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.rehasense.app.domain.programs.RehabProgram
import com.rehasense.app.domain.sessions.RehabSession
import com.rehasense.app.domain.sessions.RehabSessionPolicy
import com.rehasense.app.domain.repository.RehabSessionRepository

/** Session completion is a self-report. Transactions do not silently queue offline writes. */
class FirebaseRehabSessionRepository(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore
) : RehabSessionRepository {
    private fun currentUid(): String = auth.currentUser?.uid ?: error("Inicia sesión para continuar")
    private fun sessionUnchanged(uid: String) {
        check(auth.currentUser?.uid == uid) { "La sesión ha cambiado" }
    }
    private fun program(patientUid: String, programId: String) =
        firestore.collection("rehabilitation_programs").document(patientUid)
            .collection("items").document(programId)

    private fun map(doc: DocumentSnapshot): RehabSession? {
        if (!doc.exists() || doc.metadata.isFromCache || doc.metadata.hasPendingWrites()) return null
        val duration = doc.getLong("durationMinutes")?.takeIf { it in 1L..180L }?.toInt() ?: return null
        val timestamp = doc.getTimestamp("completedAt")?.toDate()?.time ?: return null
        return RehabSessionPolicy.parse(
            doc.id, doc.getString("patientUid"), doc.getString("programId"),
            duration, timestamp, doc.getString("status")
        )
    }

    override suspend fun listForProgram(patientUid: String, programId: String): List<RehabSession> {
        require(RehabSessionPolicy.validId(patientUid) && RehabSessionPolicy.validId(programId)) {
            "Programa inválido"
        }
        val uid = currentUid()
        val parent = program(patientUid, programId).get(Source.SERVER).awaitFirebaseTask()
        sessionUnchanged(uid)
        check(parent.exists() && !parent.metadata.isFromCache &&
            !parent.metadata.hasPendingWrites() && parent.getString("status") == "ACTIVE" &&
            parent.getString("patientUid") == patientUid &&
            (uid == patientUid || parent.getString("therapistUid") == uid)) {
            "No se pudo confirmar la autorización del programa"
        }
        val snapshot = program(patientUid, programId).collection("sessions")
            .orderBy("completedAt", Query.Direction.DESCENDING).limit(30)
            .get(Source.SERVER).awaitFirebaseTask()
        sessionUnchanged(uid)
        check(!snapshot.metadata.isFromCache && !snapshot.metadata.hasPendingWrites()) {
            "No se pudo confirmar el historial con el servidor"
        }
        return snapshot.documents.mapNotNull(::map)
            .filter { it.patientUid == patientUid && it.programId == programId }
    }

    override suspend fun recordCompletion(program: RehabProgram, durationMinutes: Int): RehabSession {
        require(RehabSessionPolicy.validId(program.patientUid) &&
            RehabSessionPolicy.validId(program.id) &&
            RehabSessionPolicy.validDuration(durationMinutes)) { "Datos de sesión inválidos" }
        val uid = currentUid()
        check(uid == program.patientUid) { "Solo el paciente puede registrar la sesión" }
        val me = firestore.collection("users").document(uid).get(Source.SERVER).awaitFirebaseTask()
        sessionUnchanged(uid)
        val snapshot = FirestoreUserMapper.map(uid, me.data.orEmpty(),
            me.metadata.isFromCache, me.metadata.hasPendingWrites())
        check(RehabSessionPolicy.canRecord(uid, snapshot)) { "Perfil de paciente no confirmado" }

        val parentRef = program(program.patientUid, program.id)
        val sessionRef = parentRef.collection("sessions").document()
        // Firestore transactions fail without server connectivity, avoiding offline queued writes.
        firestore.runTransaction { transaction ->
            val parent = transaction.get(parentRef)
            check(parent.exists() && parent.getString("status") == "ACTIVE" &&
                parent.getString("patientUid") == uid &&
                parent.getString("therapistUid") == program.therapistUid) {
                "El programa ya no está disponible"
            }
            transaction.set(sessionRef, mapOf(
                "patientUid" to uid,
                "programId" to program.id,
                "durationMinutes" to durationMinutes,
                "status" to "COMPLETED",
                "completedAt" to FieldValue.serverTimestamp()
            ))
            sessionRef.id
        }.awaitFirebaseTask()
        sessionUnchanged(uid)
        val confirmed = sessionRef.get(Source.SERVER).awaitFirebaseTask()
        sessionUnchanged(uid)
        return map(confirmed) ?: error("No fue posible confirmar la sesión en el servidor")
    }
}
