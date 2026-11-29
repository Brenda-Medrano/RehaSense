package com.rehasense.app.presentation.sessions

import com.rehasense.app.domain.patients.LinkedPatient
import com.rehasense.app.domain.programs.RehabProgram
import com.rehasense.app.domain.sessions.RehabSession

data class SessionHistoryUiState(
    val loadedUid: String? = null,
    val therapist: Boolean = false,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val isLoaded: Boolean = false,
    val patients: List<LinkedPatient> = emptyList(),
    val selectedPatientUid: String? = null,
    val programs: List<RehabProgram> = emptyList(),
    val selectedProgramId: String? = null,
    val sessions: List<RehabSession> = emptyList(),
    val error: String? = null,
    val notice: String? = null
)
