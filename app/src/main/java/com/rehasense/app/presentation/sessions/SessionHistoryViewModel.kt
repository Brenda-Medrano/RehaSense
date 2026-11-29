package com.rehasense.app.presentation.sessions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rehasense.app.domain.repository.PatientDirectoryRepository
import com.rehasense.app.domain.repository.RehabProgramRepository
import com.rehasense.app.domain.repository.RehabSessionRepository
import com.rehasense.app.domain.sessions.RehabSessionPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Patient records completions; a verified professional may only view authorized history. */
class SessionHistoryViewModel(
    private val sessionRepository: RehabSessionRepository,
    private val programRepository: RehabProgramRepository,
    private val directoryRepository: PatientDirectoryRepository
) : ViewModel() {
    private val mutable = MutableStateFlow(SessionHistoryUiState())
    val state: StateFlow<SessionHistoryUiState> = mutable.asStateFlow()
    private var uid: String? = null
    private var clinician = false
    private var loadJob: Job? = null
    private var saveJob: Job? = null

    fun bindUser(userUid: String?, isClinician: Boolean) {
        if (uid == userUid && clinician == isClinician) {
            // Revalidate on every re-entry: consent may have been revoked while away.
            if (userUid != null) refresh()
            return
        }
        loadJob?.cancel()
        saveJob?.cancel()
        uid = userUid
        clinician = isClinician
        mutable.value = SessionHistoryUiState(loadedUid = userUid, therapist = isClinician)
        if (userUid != null) refresh()
    }

    fun refresh() {
        val userUid = uid ?: return
        if (saveJob?.isActive == true) return
        loadJob?.cancel()
        mutable.value = SessionHistoryUiState(
            loadedUid = userUid, therapist = clinician, isLoading = true
        )
        loadJob = viewModelScope.launch {
            try {
                val patients = if (clinician) withTimeout(20000) {
                    directoryRepository.listLinkedPatients()
                } else emptyList()
                val patientId = if (clinician) patients.firstOrNull()?.patientUid else userUid
                val programs = if (patientId != null) withTimeout(20000) {
                    programRepository.listForPatient(patientId)
                } else emptyList()
                val selected = programs.firstOrNull()
                val sessions = if (selected != null) withTimeout(20000) {
                    sessionRepository.listForProgram(selected.patientUid, selected.id)
                } else emptyList()
                if (uid == userUid) mutable.value = SessionHistoryUiState(
                    loadedUid = userUid, therapist = clinician, isLoaded = true,
                    patients = patients, selectedPatientUid = patientId,
                    programs = programs, selectedProgramId = selected?.id, sessions = sessions
                )
            } catch (e: TimeoutCancellationException) { fail(userUid, "Se agotó el tiempo de consulta. Reintenta.") }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { fail(userUid, "No se pudo confirmar el historial y sus permisos.") }
        }
    }

    fun choosePatient(patientUid: String) {
        val userUid = uid ?: return
        val stateNow = mutable.value
        if (!clinician || stateNow.isSaving || stateNow.patients.none { it.patientUid == patientUid }) return
        loadJob?.cancel()
        mutable.value = stateNow.copy(selectedPatientUid = patientUid, programs = emptyList(),
            selectedProgramId = null, sessions = emptyList(), isLoading = true, error = null, notice = null)
        loadJob = viewModelScope.launch {
            try {
                val programs = withTimeout(20000) { programRepository.listForPatient(patientUid) }
                val selected = programs.firstOrNull()
                val sessions = if (selected != null) withTimeout(20000) {
                    sessionRepository.listForProgram(patientUid, selected.id)
                } else emptyList()
                if (uid == userUid && mutable.value.selectedPatientUid == patientUid) {
                    mutable.value = mutable.value.copy(isLoading = false, isLoaded = true,
                        programs = programs, selectedProgramId = selected?.id, sessions = sessions)
                }
            } catch (e: TimeoutCancellationException) { fail(userUid, "Se agotó el tiempo de consulta.") }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { fail(userUid, "No tienes acceso a los programas de este paciente.") }
        }
    }

    fun chooseProgram(programId: String) {
        val userUid = uid ?: return
        val stateNow = mutable.value
        val selected = stateNow.programs.firstOrNull { it.id == programId } ?: return
        if (stateNow.isSaving || stateNow.isLoading) return
        loadJob?.cancel()
        mutable.value = stateNow.copy(selectedProgramId = programId, sessions = emptyList(),
            isLoading = true, error = null, notice = null)
        loadJob = viewModelScope.launch {
            try {
                val sessions = withTimeout(20000) {
                    sessionRepository.listForProgram(selected.patientUid, selected.id)
                }
                if (uid == userUid && mutable.value.selectedProgramId == programId) {
                    mutable.value = mutable.value.copy(isLoading = false, isLoaded = true, sessions = sessions)
                }
            } catch (e: TimeoutCancellationException) { fail(userUid, "Consulta demasiado lenta. Reintenta.") }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { fail(userUid, "No se pudo confirmar el historial del programa.") }
        }
    }

    fun recordCompletion(minutes: Int) {
        val userUid = uid ?: return
        val now = mutable.value
        val selected = now.programs.firstOrNull { it.id == now.selectedProgramId } ?: return
        if (clinician || selected.patientUid != userUid || !now.isLoaded || now.isSaving || now.isLoading) return
        if (!RehabSessionPolicy.validDuration(minutes)) {
            mutable.value = now.copy(error = "La duración debe estar entre 1 y 180 minutos.")
            return
        }
        saveJob = viewModelScope.launch {
            mutable.value = mutable.value.copy(isSaving = true, error = null, notice = null)
            try {
                withTimeout(30000) { sessionRepository.recordCompletion(selected, minutes) }
                val latest = withTimeout(20000) {
                    sessionRepository.listForProgram(selected.patientUid, selected.id)
                }
                if (uid == userUid && mutable.value.selectedProgramId == selected.id) {
                    mutable.value = mutable.value.copy(isSaving = false, sessions = latest,
                        notice = "Sesión confirmada en el servidor.")
                }
            } catch (e: TimeoutCancellationException) {
                if (uid == userUid) mutable.value = mutable.value.copy(isSaving = false,
                    error = "No se confirmó el registro. Actualiza el historial antes de reintentar para evitar duplicados.")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (uid == userUid) mutable.value = mutable.value.copy(isSaving = false,
                    error = "No se pudo registrar. Comprueba conexión, programa y permisos antes de reintentar.")
            }
        }
    }

    private fun fail(userUid: String, message: String) {
        if (uid == userUid) mutable.value = mutable.value.copy(isLoading = false,
            isLoaded = false, programs = emptyList(), selectedProgramId = null,
            sessions = emptyList(), error = message)
    }
}
