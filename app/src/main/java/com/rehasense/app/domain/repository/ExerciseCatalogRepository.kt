package com.rehasense.app.domain.repository

import com.rehasense.app.domain.exercises.Exercise

interface ExerciseCatalogRepository {
    suspend fun listPublished(): List<Exercise>
    suspend fun getPublished(id: String): Exercise?
}
