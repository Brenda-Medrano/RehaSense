package com.rehasense.app.domain.repository

import com.rehasense.app.domain.exercises.Exercise

interface ExerciseCatalogRepository {
    suspend fun listPublished(): List<Exercise>
    suspend fun getPublished(id: String): Exercise?

    /** Non-clinical copy only; null means not authorized or not cached. */
    suspend fun listCachedPublished(): List<Exercise>? = null

    /** Only network failures may trigger a cached fallback, never PERMISSION_DENIED. */
    fun isConnectivityFailure(error: Throwable): Boolean = false

    /** Must be called on logout/account switch to avoid cross-session reuse. */
    fun resetOfflineAuthorization() = Unit
}
