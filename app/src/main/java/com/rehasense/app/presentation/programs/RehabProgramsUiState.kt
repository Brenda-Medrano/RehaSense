package com.rehasense.app.presentation.programs

import com.rehasense.app.domain.exercises.Exercise
import com.rehasense.app.domain.patients.LinkedPatient
import com.rehasense.app.domain.programs.RehabProgram

data class RehabProgramsUiState(
    val loadedUid: String? = null,
    val therapist: Boolean = false,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val isLoaded: Boolean = false,
    val patients: List<LinkedPatient> = emptyList(),
    val exercises: List<Exercise> = emptyList(),
    val selectedPatientUid: String? = null,
    val programs: List<RehabProgram> = emptyList(),
    val error: String? = null,
    val notice: String? = null
)
