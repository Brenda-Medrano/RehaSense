package com.rehasense.app.presentation.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.rehasense.app.domain.model.CareLinkStatus
import com.rehasense.app.domain.model.CloudProfileStatus
import com.rehasense.app.domain.model.CloudUserRole

/** Screen provides basic profiles and explicit two-sided consent, not medical records. */
@Composable
fun CloudProfileScreen(
    uid: String,
    email: String?,
    viewModel: CloudProfileViewModel,
    onSignOut: () -> Unit
) {
    val state by viewModel.state.collectAsState()
    val clipboard = LocalClipboardManager.current
    var name by remember(uid) { mutableStateOf("") }
    var license by remember(uid) { mutableStateOf("") }
    var therapistUid by remember(uid) { mutableStateOf("") }
    var patientUid by remember(uid) { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Cuenta: ${email ?: "sin correo disponible"}")
        Text("Tu identificador: $uid")
        TextButton(onClick = { clipboard.setText(AnnotatedString(uid)) }) { Text("Copiar mi identificador") }

        if (state.isBusy || !state.isLoaded || state.loadedUid != uid) CircularProgressIndicator()
        state.error?.let { Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
        state.notice?.let { Text(it) }
        if (state.isLoaded && state.loadedUid == uid) {
            val account = state.profile?.profile
            if (account == null) {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Completar perfil")
                        Text("Todas las cuentas comienzan con un perfil básico de paciente. La acreditación profesional requiere revisión administrativa.")
                        OutlinedTextField(value = name, onValueChange = { name = it },
                            label = { Text("Nombre completo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Button(onClick = { viewModel.createProfile(name) }, enabled = !state.isBusy) {
                            Text("Crear perfil básico")
                        }
                    }
                }
            } else {
                Text("Nombre: ${account.displayName}")
                Text("Rol registrado: ${if (account.role == CloudUserRole.PATIENT) "Paciente" else "Fisioterapeuta"}")
                Text("Verificación: ${account.status}")
                OutlinedTextField(value = name, onValueChange = { name = it },
                    label = { Text("Nuevo nombre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(onClick = { viewModel.rename(name) }, enabled = !state.isBusy) { Text("Actualizar nombre") }

                if (account.role == CloudUserRole.PATIENT) {
                    Card {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Solicitar verificación como fisioterapeuta")
                            Text("La solicitud no cambia tu rol. Un administrador debe comprobar la acreditación por un canal seguro.")
                            Text("Estado de solicitud: ${state.professionalRequestStatus ?: "sin solicitud"}")
                            if (state.professionalRequestStatus == null) {
                                OutlinedTextField(value = license, onValueChange = { license = it },
                                    label = { Text("Registro profesional") }, modifier = Modifier.fillMaxWidth())
                                Button(onClick = { viewModel.requestProfessionalReview(license) }, enabled = !state.isBusy) {
                                    Text("Enviar solicitud")
                                }
                            }
                        }
                    }
                    Card {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Vincular fisioterapeuta")
                            Text("Solicita el identificador al profesional. No hay acceso a datos sin su aceptación.")
                            OutlinedTextField(value = therapistUid, onValueChange = { therapistUid = it },
                                label = { Text("Identificador del profesional") }, modifier = Modifier.fillMaxWidth())
                            Button(onClick = { viewModel.requestTherapist(therapistUid) }, enabled = !state.isBusy) {
                                Text("Enviar solicitud de vinculación")
                            }
                            state.links.forEach { link ->
                                Text("${link.therapistUid}: ${link.status}")
                                TextButton(onClick = { viewModel.revokeTherapist(link.therapistUid) }, enabled = !state.isBusy) {
                                    Text("Revocar solicitud o vinculación")
                                }
                            }
                        }
                    }
                } else if (account.status == CloudProfileStatus.VERIFIED) {
                    Card {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Consultar solicitud de un paciente")
                            Text("El paciente debe proporcionarte su identificador y enviar primero la solicitud.")
                            OutlinedTextField(value = patientUid, onValueChange = { patientUid = it },
                                label = { Text("Identificador del paciente") }, modifier = Modifier.fillMaxWidth())
                            Button(onClick = { viewModel.findIncoming(patientUid) }, enabled = !state.isBusy) {
                                Text("Buscar solicitud")
                            }
                            state.incoming?.let { request ->
                                Text("Paciente: ${request.patientUid} — ${request.status}")
                                if (request.status == CareLinkStatus.PENDING) {
                                    Button(onClick = { viewModel.respondToIncoming(request.patientUid, true) },
                                        enabled = !state.isBusy) { Text("Aceptar") }
                                    TextButton(onClick = { viewModel.respondToIncoming(request.patientUid, false) },
                                        enabled = !state.isBusy) { Text("Rechazar") }
                                }
                            }
                        }
                    }
                } else {
                    Text("La cuenta profesional no está verificada. No hay acceso a pacientes.")
                }
            }
        }
        TextButton(onClick = viewModel::refresh, enabled = !state.isBusy) { Text("Actualizar estado del servidor") }
        Button(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) { Text("Cerrar sesión") }
        Text("Los historiales y datos clínicos permanecen bloqueados en este parche.")
    }
}
