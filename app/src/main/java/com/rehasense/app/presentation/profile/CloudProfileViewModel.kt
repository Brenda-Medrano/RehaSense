package com.rehasense.app.presentation.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rehasense.app.domain.model.CloudProfileStatus
import com.rehasense.app.domain.model.CloudUserRole
import com.rehasense.app.domain.repository.CloudProfileRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** UI gating only: server rules, not this ViewModel, enforce actual permissions. */
class CloudProfileViewModel(private val repository: CloudProfileRepository) : ViewModel() {
    private val mutable = MutableStateFlow(CloudProfileUiState())
    val state: StateFlow<CloudProfileUiState> = mutable.asStateFlow()
    private var currentUid: String? = null
    private fun modify(block: (CloudProfileUiState) -> CloudProfileUiState) { mutable.value = block(mutable.value) }

    fun bindUser(uid: String?) {
        if (uid == currentUid) return
        currentUid = uid
        mutable.value = CloudProfileUiState(loadedUid = uid)
        if (uid != null) refresh()
    }

    fun refresh() {
        val uid = currentUid ?: return
        if (mutable.value.isBusy) return
        viewModelScope.launch {
            modify { it.copy(isBusy = true, error = null, notice = null) }
            try {
                withTimeout(20000) { loadServerState(uid) }
            } catch (timeout: TimeoutCancellationException) {
                if (uid == currentUid) modify { it.copy(error = "Sin confirmación del servidor. Verifica la conexión y reintenta.") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (uid == currentUid) modify { it.copy(error = "No se pudo consultar tu perfil. Comprueba tu conexión y permisos.") }
            } finally {
                if (uid == currentUid) modify { it.copy(isLoaded = true, isBusy = false) }
            }
        }
    }

    private suspend fun loadServerState(uid: String) {
        val profile = repository.getMine()
        if (uid != currentUid) return
        val isPatient = profile?.profile?.role == CloudUserRole.PATIENT
        val request = if (isPatient) repository.getProfessionalRequestStatus() else null
        val links = if (isPatient) repository.myCareLinks() else emptyList()
        if (uid == currentUid) modify {
            it.copy(profile = profile, professionalRequestStatus = request,
                links = links, incoming = null, isLoaded = true)
        }
    }

    private fun perform(doneMessage: String, action: suspend () -> Unit) {
        val uid = currentUid ?: return
        if (mutable.value.isBusy) return
        viewModelScope.launch {
            modify { it.copy(isBusy = true, error = null, notice = null) }
            try {
                withTimeout(20000) {
                    action()
                    loadServerState(uid)
                }
                if (uid == currentUid) modify { it.copy(notice = doneMessage) }
            } catch (timeout: TimeoutCancellationException) {
                if (uid == currentUid) modify { it.copy(error = "No se confirmó en el servidor. Consulta el estado antes de reintentar.") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (uid == currentUid) modify { it.copy(error = "Operación no confirmada. Revisa los permisos o vuelve a intentarlo con conexión.") }
            } finally {
                if (uid == currentUid) modify { it.copy(isLoaded = true, isBusy = false) }
            }
        }
    }

    private fun invalid(error: String?) = error?.let { message ->
        modify { it.copy(error = message, notice = null) }
    } != null

    fun createProfile(name: String) {
        if (invalid(ProfileInputValidator.name(name))) return
        perform("Perfil básico creado en el servidor.") { repository.createPatientProfile(name) }
    }

    fun rename(name: String) {
        if (invalid(ProfileInputValidator.name(name))) return
        perform("Nombre actualizado.") { repository.changeName(name) }
    }

    fun requestProfessionalReview(licenseNumber: String) {
        if (invalid(ProfileInputValidator.license(licenseNumber))) return
        perform("Solicitud enviada. No concede permisos profesionales.") {
            repository.requestProfessionalVerification(licenseNumber)
        }
    }

    fun requestTherapist(uid: String) {
        if (invalid(ProfileInputValidator.uid(uid))) return
        if (uid.trim() == currentUid) {
            invalid("No puedes vincularte contigo mismo.")
            return
        }
        perform("Solicitud enviada al profesional. Aún no está activa.") {
            repository.requestTherapist(uid.trim())
        }
    }

    fun revokeTherapist(uid: String) {
        perform("Vinculación o solicitud revocada.") { repository.revokeTherapist(uid) }
    }

    fun findIncoming(uid: String) {
        if (invalid(ProfileInputValidator.uid(uid))) return
        if (mutable.value.profile?.profile?.let {
            it.role == CloudUserRole.PHYSIOTHERAPIST && it.status == CloudProfileStatus.VERIFIED
        } != true) {
            invalid("Es necesario verificar el perfil profesional.")
            return
        }
        performIncoming(uid.trim())
    }

    private fun performIncoming(patientUid: String) {
        val uid = currentUid ?: return
        if (mutable.value.isBusy) return
        viewModelScope.launch {
            modify { it.copy(isBusy = true, error = null, notice = null, incoming = null) }
            try {
                val request = withTimeout(20000) { repository.findIncomingRequest(patientUid) }
                if (uid == currentUid) modify {
                    it.copy(incoming = request,
                        notice = if (request == null) "No existe una solicitud de ese paciente." else null)
                }
            } catch (timeout: TimeoutCancellationException) {
                if (uid == currentUid) modify { it.copy(error = "No se confirmó la consulta. Reintenta con conexión.") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (uid == currentUid) modify { it.copy(error = "No se puede consultar esa solicitud.") }
            } finally {
                if (uid == currentUid) modify { it.copy(isBusy = false) }
            }
        }
    }

    fun respondToIncoming(patientUid: String, accept: Boolean) {
        perform(if (accept) "Solicitud aceptada." else "Solicitud rechazada.") {
            repository.respondIncomingRequest(patientUid, accept)
        }
    }
}
