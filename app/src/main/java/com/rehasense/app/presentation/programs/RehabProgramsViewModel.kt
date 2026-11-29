package com.rehasense.app.presentation.programs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rehasense.app.domain.programs.ProgramDraft
import com.rehasense.app.domain.programs.RehabProgramPolicy
import com.rehasense.app.domain.repository.ExerciseCatalogRepository
import com.rehasense.app.domain.repository.PatientDirectoryRepository
import com.rehasense.app.domain.repository.RehabProgramRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Read/write operations require server-confirmed authorization in the repository. */
class RehabProgramsViewModel(
    private val programs: RehabProgramRepository,
    private val directory: PatientDirectoryRepository,
    private val exercises: ExerciseCatalogRepository
) : ViewModel() {
    private val mutable = MutableStateFlow(RehabProgramsUiState())
    val state: StateFlow<RehabProgramsUiState> = mutable.asStateFlow()
    private var currentUid: String? = null
    private var isTherapist = false
    private var loadJob: Job? = null
    private var saveJob: Job? = null

    fun bindUser(uid: String?, therapist: Boolean) {
        if (currentUid == uid && isTherapist == therapist) return
        loadJob?.cancel()
        saveJob?.cancel()
        currentUid = uid
        isTherapist = therapist
        mutable.value = RehabProgramsUiState(loadedUid = uid, therapist = therapist)
        if (uid != null) refresh()
    }

    fun refresh() {
        val uid = currentUid ?: return
        if (saveJob?.isActive == true) return
        loadJob?.cancel()
        mutable.value = RehabProgramsUiState(loadedUid = uid, therapist = isTherapist, isLoading = true)
        loadJob = viewModelScope.launch {
            try {
                val patientList = if (isTherapist) withTimeout(20000) { directory.listLinkedPatients() } else emptyList()
                val selected = if (isTherapist) patientList.firstOrNull()?.patientUid else uid
                val catalogue = if (isTherapist) withTimeout(20000) { exercises.listPublished() } else emptyList()
                val result = if (selected != null) withTimeout(20000) { programs.listForPatient(selected) } else emptyList()
                if (currentUid == uid) mutable.value = RehabProgramsUiState(
                    loadedUid = uid, therapist = isTherapist, isLoaded = true,
                    patients = patientList, exercises = catalogue,
                    selectedPatientUid = selected, programs = result
                )
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException) fail(uid, "No se obtuvo respuesta del servidor. Reintenta con conexión.")
                else throw e
            } catch (e: Exception) { fail(uid, "No fue posible consultar los programas y sus permisos.") }
        }
    }

    fun choosePatient(patientUid: String) {
        val uid = currentUid ?: return
        if (!isTherapist || saveJob?.isActive == true ||
            mutable.value.patients.none { it.patientUid == patientUid }) return
        loadJob?.cancel()
        mutable.value = mutable.value.copy(
            selectedPatientUid = patientUid, programs = emptyList(), isLoading = true, error = null, notice = null
        )
        loadJob = viewModelScope.launch {
            try {
                val rows = withTimeout(20000) { programs.listForPatient(patientUid) }
                if (currentUid == uid && mutable.value.selectedPatientUid == patientUid) {
                    mutable.value = mutable.value.copy(isLoading = false, isLoaded = true, programs = rows)
                }
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException) fail(uid, "No se confirmó la vinculación del paciente.")
                else throw e
            } catch (e: Exception) { fail(uid, "No se pudieron consultar sus programas. Verifica el consentimiento.") }
        }
    }

    fun assign(title: String, exerciseIds: List<String>, sessionsPerWeek: Int) {
        val uid = currentUid ?: return
        val stateNow = mutable.value
        val patientUid = stateNow.selectedPatientUid ?: return
        if (!isTherapist || stateNow.isSaving || stateNow.isLoading ||
            stateNow.patients.none { it.patientUid == patientUid } ||
            exerciseIds.any { id -> stateNow.exercises.none { it.id == id } }) return
        val draft = ProgramDraft(patientUid, title.trim(), exerciseIds, sessionsPerWeek)
        if (!RehabProgramPolicy.validate(draft)) {
            mutable.value = stateNow.copy(error = "Título: 4-100 caracteres; 1-3 ejercicios distintos; 1-7 sesiones semanales.")
            return
        }
        saveJob = viewModelScope.launch {
            mutable.value = mutable.value.copy(isSaving = true, error = null, notice = null)
            try {
                withTimeout(25000) { programs.assign(draft) }
                // Refresh from server; do not show optimistic writes as committed.
                val rows = withTimeout(20000) { programs.listForPatient(patientUid) }
                if (currentUid == uid && mutable.value.selectedPatientUid == patientUid) {
                    mutable.value = mutable.value.copy(
                        isSaving = false, programs = rows, notice = "Programa confirmado en el servidor.", error = null
                    )
                }
            } catch (e: TimeoutCancellationException) {
                if (currentUid == uid) mutable.value = mutable.value.copy(isSaving = false,
                    error = "No se confirmó el guardado. Podría haber una escritura pendiente: revisa los programas antes de reintentar.")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (currentUid == uid) mutable.value = mutable.value.copy(isSaving = false,
                    error = "No se pudo asignar el programa. Verifica permisos, ejercicios y conexión antes de reintentar.")
            }
        }
    }

    private fun fail(uid: String, message: String) {
        if (currentUid == uid) mutable.value = mutable.value.copy(isLoading = false, error = message)
    }
}
