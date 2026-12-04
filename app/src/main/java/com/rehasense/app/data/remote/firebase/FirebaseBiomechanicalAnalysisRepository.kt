package com.rehasense.app.data.remote.firebase

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.rehasense.app.domain.biomechanics.session.AnalysisStoragePolicy
import com.rehasense.app.domain.biomechanics.session.BiomechanicalSessionSummary
import com.rehasense.app.domain.biomechanics.session.toStorageFields
import com.rehasense.app.domain.programs.RehabProgram
import com.rehasense.app.domain.repository.BiomechanicalAnalysisRepository
import com.rehasense.app.domain.repository.StoredBiomechanicalAnalysis
import com.rehasense.app.domain.sessions.RehabSessionPolicy

/** Explicit, immutable aggregates; never queue writes offline or display unconfirmed cache data. */
class FirebaseBiomechanicalAnalysisRepository(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore
) : BiomechanicalAnalysisRepository {
    private fun requireSession(uid: String) {
        check(auth.currentUser?.uid == uid && uid.isNotBlank()) { "La sesión cambió" }
    }
    private fun parent(patientUid: String, programId: String) = firestore.collection("rehabilitation_programs")
        .document(patientUid).collection("items").document(programId)
    private fun confirmed(doc: DocumentSnapshot) = doc.exists() && !doc.metadata.isFromCache && !doc.metadata.hasPendingWrites()
    private fun map(doc: DocumentSnapshot, patientUid: String, programId: String): StoredBiomechanicalAnalysis? {
        if(!confirmed(doc) || doc.data?.keys != setOf("patientUid","programId","savedAt","summary") ||
            doc.getString("patientUid")!=patientUid || doc.getString("programId")!=programId) return null
        val time=doc.getTimestamp("savedAt")?.toDate()?.time?.takeIf { it>0 } ?: return null
        val data=doc.get("summary") as? Map<*, *> ?: return null
        if(!AnalysisStoragePolicy.validPayload(data,doc.id)) return null
        @Suppress("UNCHECKED_CAST")
        return StoredBiomechanicalAnalysis(doc.id,time,(data as Map<String,Any?>).toMap())
    }
    override suspend fun save(uid: String, program: RehabProgram, summary: BiomechanicalSessionSummary): StoredBiomechanicalAnalysis {
        requireSession(uid)
        val fields=summary.toStorageFields()
        require(AnalysisStoragePolicy.eligible(program,uid,summary.exerciseId) &&
            AnalysisStoragePolicy.validPayload(fields,summary.analysisId)) { "Análisis o programa incompatible" }
        val parentRef=parent(uid,program.id)
        val ref=parentRef.collection("biomechanical_analyses").document(summary.analysisId)
        firestore.runTransaction { tx ->
            requireSession(uid)
            val plan=tx.get(parentRef)
            check(plan.exists() && plan.getString("status")=="ACTIVE" && plan.getString("patientUid")==uid &&
                plan.getString("therapistUid")==program.therapistUid &&
                (plan.get("exerciseIds") as? List<*>)?.contains(summary.exerciseId)==true) { "Programa no disponible" }
            val prior=tx.get(ref)
            if(prior.exists()) {
                check(prior.getString("patientUid")==uid && prior.getString("programId")==program.id &&
                    AnalysisStoragePolicy.samePayload(prior.get("summary"),fields)) { "El identificador ya contiene otro resultado" }
            } else {
                tx.set(ref,mapOf("patientUid" to uid,"programId" to program.id,
                    "savedAt" to FieldValue.serverTimestamp(),"summary" to fields))
            }
            ref.id
        }.awaitFirebaseTask()
        requireSession(uid)
        val result=ref.get(Source.SERVER).awaitFirebaseTask()
        requireSession(uid)
        val stored=checkNotNull(map(result,uid,program.id)) { "No se confirmó el análisis" }
        check(AnalysisStoragePolicy.samePayload(stored.summary,fields)) { "Resultado diferente al enviado" }
        return stored
    }
    override suspend fun listForProgram(uid: String, patientUid: String, programId: String): List<StoredBiomechanicalAnalysis> {
        requireSession(uid)
        require(RehabSessionPolicy.validId(patientUid) && RehabSessionPolicy.validId(programId))
        val ref=parent(patientUid,programId)
        val plan=ref.get(Source.SERVER).awaitFirebaseTask()
        requireSession(uid)
        check(confirmed(plan) && plan.getString("status")=="ACTIVE" && plan.getString("patientUid")==patientUid &&
            (uid==patientUid || plan.getString("therapistUid")==uid)) { "Programa no autorizado" }
        val result=ref.collection("biomechanical_analyses").orderBy("savedAt",Query.Direction.DESCENDING)
            .limit(30).get(Source.SERVER).awaitFirebaseTask()
        requireSession(uid)
        check(!result.metadata.isFromCache && !result.metadata.hasPendingWrites()) { "Historial sin confirmar" }
        return result.documents.map { checkNotNull(map(it,patientUid,programId)) { "Resultado incompatible" } }
    }
}
