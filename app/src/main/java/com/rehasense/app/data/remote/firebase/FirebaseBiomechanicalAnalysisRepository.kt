package com.rehasense.app.data.remote.firebase

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.DocumentReference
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
    private val partIds = listOf("HIP", "KNEE", "ANKLE")
    private fun part(ref: DocumentReference, id: String) = ref.collection("parts").document(id)
    private fun split(fields: Map<String, Any?>, id: String): Map<String, Any?> {
        val joints = fields.getValue("joints") as Map<*, *>
        val bilateral = fields.getValue("bilateral") as Map<*, *>
        return mapOf("joints" to mapOf("LEFT_$id" to joints["LEFT_$id"], "RIGHT_$id" to joints["RIGHT_$id"]),
            "bilateral" to mapOf(id to bilateral[id]))
    }
    private fun join(doc: DocumentSnapshot, parts: List<DocumentSnapshot>, patientUid: String, programId: String): Map<String, Any?>? {
        if (!doc.exists() || doc.data?.keys != setOf("patientUid","programId","savedAt","layoutVersion","summary") ||
            doc.getString("patientUid") != patientUid || doc.getString("programId") != programId || doc.getLong("layoutVersion") != 2L) return null
        val header = doc.get("summary") as? Map<*, *> ?: return null
        if (header.keys.any { it !is String } || "joints" in header || "bilateral" in header || parts.map { it.id } != partIds) return null
        val joints = mutableMapOf<String, Any?>()
        val bilateral = mutableMapOf<String, Any?>()
        for (entry in parts) {
            val id = entry.id
            if (!entry.exists() || entry.data?.keys != setOf("joints", "bilateral")) return null
            val j = entry.get("joints") as? Map<*, *> ?: return null
            val b = entry.get("bilateral") as? Map<*, *> ?: return null
            if (j.keys != setOf("LEFT_$id", "RIGHT_$id") || b.keys != setOf(id)) return null
            joints["LEFT_$id"] = j["LEFT_$id"]
            joints["RIGHT_$id"] = j["RIGHT_$id"]
            bilateral[id] = b[id]
        }
        val full = header.entries.associate { (k,v) -> k as String to v } + mapOf("joints" to joints, "bilateral" to bilateral)
        return full.takeIf { AnalysisStoragePolicy.validPayload(it, doc.id) }
    }
    private suspend fun map(doc: DocumentSnapshot, uid: String, patientUid: String, programId: String): StoredBiomechanicalAnalysis? {
        if (!confirmed(doc)) return null
        val time = doc.getTimestamp("savedAt")?.toDate()?.time?.takeIf { it > 0 } ?: return null
        val parts = partIds.map { id ->
            requireSession(uid)
            part(doc.reference, id).get(Source.SERVER).awaitFirebaseTask().also { requireSession(uid) }
        }
        if (!parts.all { confirmed(it) }) return null
        val data = join(doc, parts, patientUid, programId) ?: return null
        return StoredBiomechanicalAnalysis(doc.id, time, data)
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
                val priorParts = partIds.map { tx.get(part(ref, it)) }
                check(AnalysisStoragePolicy.samePayload(join(prior, priorParts, uid, program.id),fields)) { "El identificador ya contiene otro resultado" }
            } else {
                tx.set(ref,mapOf("patientUid" to uid,"programId" to program.id,
                    "savedAt" to FieldValue.serverTimestamp(),"layoutVersion" to 2,
                    "summary" to (fields - setOf("joints", "bilateral"))))
                partIds.forEach { id -> tx.set(part(ref, id), split(fields, id)) }
            }
            ref.id
        }.awaitFirebaseTask()
        requireSession(uid)
        val result=ref.get(Source.SERVER).awaitFirebaseTask()
        requireSession(uid)
        val stored=checkNotNull(map(result,uid,uid,program.id)) { "No se confirmó el análisis" }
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
        return result.documents.map { checkNotNull(map(it,uid,patientUid,programId)) { "Resultado incompatible" } }
    }
}
