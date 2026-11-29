package com.rehasense.app.presentation.exercises

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rehasense.app.domain.repository.ExerciseCatalogRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

class ExerciseCatalogViewModel(private val repository: ExerciseCatalogRepository) : ViewModel() {
    private val mutable = MutableStateFlow(ExerciseCatalogUiState())
    val state: StateFlow<ExerciseCatalogUiState> = mutable.asStateFlow()
    private var currentUid: String? = null
    private var job: Job? = null

    fun bindUser(uid: String?) {
        if (currentUid == uid) return
        job?.cancel()
        currentUid = uid
        mutable.value = ExerciseCatalogUiState(loadedUid = uid)
    }

    fun refresh() {
        val uid = currentUid ?: return
        job?.cancel()
        mutable.value = ExerciseCatalogUiState(loadedUid = uid, isLoading = true)
        job = viewModelScope.launch {
            try {
                val items = withTimeout(20000) { repository.listPublished() }
                if (currentUid == uid) mutable.value = ExerciseCatalogUiState(
                    loadedUid = uid, isLoaded = true, exercises = items
                )
            } catch (e: TimeoutCancellationException) {
                fail(uid, "No se recibió respuesta del servidor. Reintenta con conexión.")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                fail(uid, "No se pudo cargar el catálogo. Revisa tu perfil, permisos y conexión.")
            }
        }
    }

    fun openDetail(id: String) {
        val uid = currentUid ?: return
        job?.cancel()
        // Clear previous list while revalidating to avoid displaying withdrawn content.
        mutable.value = ExerciseCatalogUiState(loadedUid = uid, isDetailLoading = true)
        job = viewModelScope.launch {
            try {
                val item = withTimeout(20000) { repository.getPublished(id) }
                if (currentUid == uid) mutable.value = if (item != null) {
                    ExerciseCatalogUiState(loadedUid = uid, isLoaded = true, selected = item)
                } else {
                    ExerciseCatalogUiState(loadedUid = uid, error = "El ejercicio ya no está publicado.")
                }
            } catch (e: TimeoutCancellationException) { fail(uid, "No se confirmó el ejercicio con el servidor.") }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { fail(uid, "No se pudo verificar el detalle del ejercicio.") }
        }
    }

    fun closeDetail() { refresh() }

    private fun fail(uid: String, message: String) {
        if (currentUid == uid) mutable.value = ExerciseCatalogUiState(loadedUid = uid, error = message)
    }
}
