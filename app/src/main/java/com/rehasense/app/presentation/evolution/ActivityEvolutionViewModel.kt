package com.rehasense.app.presentation.evolution

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rehasense.app.domain.evolution.ActivityEvolutionLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Server-confirmed and all-or-nothing. Never retain stale data after sign-out/revocation. */
class ActivityEvolutionViewModel(private val loader: ActivityEvolutionLoader) : ViewModel() {
    private val mutable = MutableStateFlow(ActivityEvolutionUiState())
    val state: StateFlow<ActivityEvolutionUiState> = mutable.asStateFlow()
    private var uid: String? = null
    private var therapist: Boolean = false
    private var fetch: Job? = null
    private var version = 0L

    fun bindUser(nextUid: String?, isTherapist: Boolean) {
        if (uid == nextUid && therapist == isTherapist) {
            if (nextUid != null) refresh() // revalidate on re-entry
            return
        }
        fetch?.cancel()
        version++
        uid = nextUid
        therapist = isTherapist
        mutable.value = ActivityEvolutionUiState(loadedUid = nextUid, therapist = isTherapist)
        if (nextUid != null) refresh()
    }

    fun refresh() = load(mutable.value.selectedPatientUid)

    fun choosePatient(patientUid: String) {
        if (!therapist || mutable.value.patients.none { it.patientUid == patientUid }) return
        load(patientUid)
    }

    private fun load(requested: String?) {
        val current = uid ?: return
        fetch?.cancel()
        val requestVersion = ++version
        // Clear potentially sensitive material before every revalidation.
        mutable.value = ActivityEvolutionUiState(
            loadedUid = current, therapist = therapist,
            isLoading = true
        )
        fetch = viewModelScope.launch {
            try {
                val result = withTimeout(45000) { loader.load(current, therapist, requested) }
                if (uid == current && version == requestVersion) {
                    mutable.value = ActivityEvolutionUiState(
                        loadedUid = current, therapist = therapist, isLoaded = true,
                        patients = result.patients, selectedPatientUid = result.selectedPatientUid,
                        summary = result.summary, recent = result.recent
                    )
                }
            } catch (e: TimeoutCancellationException) {
                fail(current, requestVersion, "La consulta tardó demasiado. Comprueba conexión y reintenta.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(current, requestVersion, "No se pudo verificar todo el historial o el consentimiento. Reintenta.")
            }
        }
    }

    private fun fail(current: String, requestVersion: Long, message: String) {
        if (uid == current && version == requestVersion) {
            mutable.value = ActivityEvolutionUiState(
                loadedUid = current, therapist = therapist, error = message
            )
        }
    }
}
