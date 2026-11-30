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
        repository.resetOfflineAuthorization()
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
                showOfflineCopyOrError(uid, "No se recibió respuesta del servidor. Reintenta con conexión.")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (repository.isConnectivityFailure(e)) {
                    showOfflineCopyOrError(uid, "No se pudo consultar el catálogo sin conexión.")
                } else {
                    // Auth/permission errors are not connectivity failures: fail closed.
                    repository.resetOfflineAuthorization()
                    fail(uid, "No se pudo verificar el catálogo y sus permisos con el servidor.")
                }
            }
        }
    }

    fun openDetail(id: String) {
        val uid = currentUid ?: return
        job?.cancel()
        if (mutable.value.isOfflineCopy) {
            // Read from the already labelled local-only catalogue; no hidden online verification.
            val exercise = mutable.value.exercises.firstOrNull { it.id == id }
            mutable.value = mutable.value.copy(
                selected = exercise,
                error = if (exercise == null) "No existe una copia local del ejercicio." else null
            )
            return
        }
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

    fun closeDetail() {
        if (mutable.value.isOfflineCopy) {
            mutable.value = mutable.value.copy(selected = null, error = null)
        } else refresh()
    }

    private suspend fun showOfflineCopyOrError(uid: String, message: String) {
        val cached = try {
            withTimeout(4000) { repository.listCachedPublished() }
        } catch (_: TimeoutCancellationException) { null }
          catch (e: CancellationException) { throw e }
          catch (_: Exception) { null }
        if (currentUid == uid) {
            mutable.value = if (cached == null) {
                ExerciseCatalogUiState(loadedUid = uid, error = message)
            } else {
                ExerciseCatalogUiState(
                    loadedUid = uid, isLoaded = true,
                    exercises = cached, isOfflineCopy = true
                )
            }
        }
    }

    private fun fail(uid: String, message: String) {
        if (currentUid == uid) mutable.value = ExerciseCatalogUiState(loadedUid = uid, error = message)
    }
}
