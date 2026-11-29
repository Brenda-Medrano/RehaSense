package com.rehasense.app.presentation.patients

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Lists basic profiles only; medical records remain protected and unavailable. */
@Composable
fun PatientDirectoryScreen(uid: String, viewModel: PatientDirectoryViewModel) {
    val state by viewModel.state.collectAsState()
    var search by rememberSaveable(uid) { mutableStateOf("") }
    LaunchedEffect(uid) { viewModel.bindUser(uid) }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Pacientes vinculados", style = MaterialTheme.typography.headlineSmall)
        Text("Solo aparecen vinculaciones activas aceptadas por el fisioterapeuta. " +
            "El paciente puede revocar el acceso en cualquier momento.",
            style = MaterialTheme.typography.bodySmall)
        Button(onClick = viewModel::refresh, enabled = state.loadedUid == uid &&
                !state.isLoading && !state.isDetailLoading) { Text("Actualizar desde el servidor") }
        if (state.loadedUid != uid || state.isLoading) {
            CircularProgressIndicator()
            Text("Verificando las vinculaciones…")
        } else {
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.isDetailLoading) {
                CircularProgressIndicator()
                Text("Comprobando consentimiento para mostrar el detalle…")
            } else if (state.selected != null) {
                val patient = state.selected!!
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Detalle básico", style = MaterialTheme.typography.titleMedium)
                        Text("Nombre: ${patient.displayName}")
                        Text("ID de paciente: ${patient.patientUid}")
                        Text("No incluye información clínica ni historial.", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { viewModel.openDetail(patient.patientUid) }) { Text("Verificar de nuevo") }
                            TextButton(onClick = viewModel::closeDetail) { Text("Volver") }
                        }
                    }
                }
            } else if (state.isLoaded) {
                OutlinedTextField(
                    value = search, onValueChange = { search = it },
                    singleLine = true, label = { Text("Buscar por nombre o ID") },
                    modifier = Modifier.fillMaxWidth()
                )
                val filtered = state.patients.filter {
                    it.displayName.contains(search.trim(), ignoreCase = true) ||
                        it.patientUid.contains(search.trim(), ignoreCase = true)
                }
                if (filtered.isEmpty()) {
                    Text("No hay pacientes con consentimiento activo que coincidan con la búsqueda.")
                } else {
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(filtered, key = { it.patientUid }) { patient ->
                            Card {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(patient.displayName, style = MaterialTheme.typography.titleMedium)
                                        Text(patient.patientUid, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Button(onClick = { viewModel.openDetail(patient.patientUid) }) { Text("Ver") }
                                }
                            }
                        }
                    }
                }
                Text("Se muestran hasta 50 vinculaciones activas. Para aceptar una solicitud nueva, usa la pestaña Perfil.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
