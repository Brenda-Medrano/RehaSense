package com.rehasense.app.data.remote.firebase

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.rehasense.app.domain.exercises.Exercise
import com.rehasense.app.domain.exercises.ExerciseCatalogPolicy
import com.rehasense.app.domain.repository.ExerciseCatalogRepository

/** Read-only curated catalogue: server source prevents showing removed items as current. */
class FirebaseExerciseCatalogRepository(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore
) : ExerciseCatalogRepository {
    private fun currentUid(): String = auth.currentUser?.uid
        ?: throw IllegalStateException("Debes iniciar sesión")

    private fun checkSession(uid: String) {
        check(auth.currentUser?.uid == uid) { "La sesión cambió durante la consulta" }
    }

    private suspend fun authorizedUid(): String {
        val uid = currentUid()
        val document = firestore.collection("users").document(uid)
            .get(Source.SERVER).awaitFirebaseTask()
        checkSession(uid)
        check(document.exists()) { "Debes completar tu perfil antes de acceder al catálogo" }
        val snapshot = FirestoreUserMapper.map(
            uid, document.data.orEmpty(), document.metadata.isFromCache, document.metadata.hasPendingWrites()
        )
        check(ExerciseCatalogPolicy.canBrowse(uid, snapshot)) {
            "No se pudo confirmar el acceso al catálogo con el servidor"
        }
        return uid
    }

    private fun mapExercise(document: DocumentSnapshot): Exercise? {
        if (!document.exists() || document.metadata.isFromCache || document.metadata.hasPendingWrites()) return null
        val rawSteps = document.get("instructions") as? List<*> ?: return null
        val steps = rawSteps.map { it as? String ?: return null }
        val minutes = document.getLong("estimatedMinutes")?.takeIf { it in 1L..180L }?.toInt()
        return ExerciseCatalogPolicy.parse(
            document.id,
            document.getString("title"),
            document.getString("category"),
            document.getString("description"),
            steps,
            minutes,
            document.getString("status")
        )
    }

    override suspend fun listPublished(): List<Exercise> {
        val uid = authorizedUid()
        val result = firestore.collection("exercises")
            .whereEqualTo("status", "PUBLISHED")
            .limit(50)
            .get(Source.SERVER).awaitFirebaseTask()
        checkSession(uid)
        check(!result.metadata.isFromCache && !result.metadata.hasPendingWrites()) {
            "Catálogo no confirmado en el servidor"
        }
        return result.documents.mapNotNull(::mapExercise).sortedBy { it.title.lowercase() }
    }

    override suspend fun getPublished(id: String): Exercise? {
        val uid = authorizedUid()
        require(id.isNotBlank() && !id.contains('/')) { "Identificador de ejercicio inválido" }
        val document = firestore.collection("exercises").document(id)
            .get(Source.SERVER).awaitFirebaseTask()
        checkSession(uid)
        check(!document.metadata.isFromCache && !document.metadata.hasPendingWrites()) {
            "Detalle no confirmado en el servidor"
        }
        return mapExercise(document)
    }
}
