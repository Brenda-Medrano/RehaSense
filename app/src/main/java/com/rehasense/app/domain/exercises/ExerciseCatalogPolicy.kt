package com.rehasense.app.domain.exercises

import com.rehasense.app.domain.model.CloudProfileStatus
import com.rehasense.app.domain.model.CloudUserRole
import com.rehasense.app.domain.model.CloudUserSnapshot

/** Public catalogue content only: no patient plans, treatments or clinical records. */
data class Exercise(
    val id: String,
    val title: String,
    val category: String,
    val description: String,
    val instructions: List<String>,
    val estimatedMinutes: Int
)

/** Defensive validation is additional to (not a replacement for) Firestore rules. */
object ExerciseCatalogPolicy {
    fun canBrowse(uid: String?, snapshot: CloudUserSnapshot?): Boolean {
        if (uid.isNullOrBlank() || snapshot == null || snapshot.profile.uid != uid ||
            snapshot.fromCache || snapshot.hasPendingWrites) return false
        return when (snapshot.profile.role) {
            CloudUserRole.PATIENT -> snapshot.profile.status == CloudProfileStatus.ACTIVE
            CloudUserRole.PHYSIOTHERAPIST -> snapshot.profile.status == CloudProfileStatus.VERIFIED
        }
    }

    fun parse(id: String, title: String?, category: String?, description: String?,
              instructions: List<String>?, estimatedMinutes: Int?, status: String?): Exercise? {
        if (id.isBlank() || id.contains('/') || status != "PUBLISHED") return null
        val cleanTitle = title?.trim().orEmpty()
        val cleanCategory = category?.trim().orEmpty()
        val cleanDescription = description?.trim().orEmpty()
        val steps = instructions?.map { it.trim() } ?: return null
        if (cleanTitle.isEmpty() || cleanCategory.isEmpty() || cleanDescription.isEmpty() ||
            steps.isEmpty() || steps.any { it.isEmpty() } || estimatedMinutes == null ||
            estimatedMinutes !in 1..180) return null
        return Exercise(id, cleanTitle, cleanCategory, cleanDescription, steps, estimatedMinutes)
    }

    fun filter(items: List<Exercise>, query: String): List<Exercise> {
        val q = query.trim()
        return if (q.isEmpty()) items else items.filter {
            it.title.contains(q, ignoreCase = true) || it.category.contains(q, ignoreCase = true)
        }
    }
}
