package com.rehasense.app.presentation.patients

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rehasense.app.domain.repository.PatientDirectoryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Never retains a previous account's list when the authenticated UID changes. */
class PatientDirectoryViewModel(private val repository: PatientDirectoryRepository) : ViewModel() {
    private val mutable = MutableStateFlow(PatientDirectoryUiState())
    val state: StateFlow<PatientDirectoryUiState> = mutable.asStateFlow()
    private var currentUid: String? = null
    private var task: Job? = null

    fun bindUser(uid: String?) {
        if (uid == currentUid) return
        task?.cancel()
        currentUid = uid
        mutable.value = PatientDirectoryUiState(loadedUid = uid)
        if (uid != null) refresh()
    }

    fun refresh() {
        val uid = currentUid ?: return
        task?.cancel()
        mutable.value = PatientDirectoryUiState(loadedUid = uid, isLoading = true)
        task = viewModelScope.launch {
            try {
                val result = withTimeout(20000) { repository.listLinkedPatients() }
                if (currentUid == uid) mutable.value = PatientDirectoryUiState(
                    loadedUid = uid, isLoaded = true, patients = result
                )
            } catch (e: TimeoutCancellationException) {
                fail(uid, "El servidor no respondió. Reintenta con conexión.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(uid, "No se pudo verificar la lista de pacientes. Revisa permisos y conexión.")
            }
        }
    }

    fun openDetail(patientUid: String) {
        val uid = currentUid ?: return
        task?.cancel()
        mutable.value = mutable.value.copy(selected = null, isDetailLoading = true, error = null)
        task = viewModelScope.launch {
            try {
                val patient = withTimeout(20000) { repository.getLinkedPatient(patientUid) }
                if (currentUid == uid) {
                    mutable.value = if (patient == null) {
                        // Do not keep an old name visible after a failed consent check.
                        PatientDirectoryUiState(
                            loadedUid = uid,
                            error = "La vinculación ya no está activa o el paciente no está disponible. Actualiza la lista."
                        )
                    } else {
                        mutable.value.copy(isDetailLoading = false, selected = patient)
                    }
                }
            } catch (e: TimeoutCancellationException) {
                fail(uid, "No se confirmó el detalle con el servidor.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(uid, "No se pudo consultar el paciente. Comprueba el consentimiento y la conexión.")
            }
        }
    }

    fun closeDetail() {
        task?.cancel()
        mutable.value = mutable.value.copy(selected = null, isDetailLoading = false, error = null)
    }

    private fun fail(uid: String, message: String) {
        if (currentUid == uid) mutable.value = PatientDirectoryUiState(loadedUid = uid, error = message)
    }
}
