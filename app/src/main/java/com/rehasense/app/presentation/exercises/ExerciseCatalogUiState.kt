package com.rehasense.app.presentation.exercises

import com.rehasense.app.domain.exercises.Exercise

data class ExerciseCatalogUiState(
    val loadedUid: String? = null,
    val isLoading: Boolean = false,
    val isLoaded: Boolean = false,
    val exercises: List<Exercise> = emptyList(),
    val selected: Exercise? = null,
    val isOfflineCopy: Boolean = false,
    val isDetailLoading: Boolean = false,
    val error: String? = null
)
