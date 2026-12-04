package com.rehasense.app.presentation.sessions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.rehasense.app.domain.sessions.RehabSessionPolicy
import java.text.DateFormat
import java.util.Date

@Composable
fun SessionHistoryScreen(
    uid: String,
    therapist: Boolean,
    viewModel: SessionHistoryViewModel,
    onBack: () -> Unit,
    analysisRepository: com.rehasense.app.domain.repository.BiomechanicalAnalysisRepository? = null
) {
    val state by viewModel.state.collectAsState()
    var duration by remember(uid) { mutableStateOf("20") }
    LaunchedEffect(uid, therapist) { viewModel.bindUser(uid, therapist) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Historial de sesiones", style = MaterialTheme.typography.headlineSmall)
        Text("Registros declarados por el paciente. No equivalen a mediciones clínicas.",
            style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onBack) { Text("Volver al inicio") }
        Button(onClick = viewModel::refresh, enabled = !state.isSaving && !state.isLoading) {
            Text("Actualizar desde el servidor")
        }
        if (state.loadedUid != uid || state.isLoading) {
            CircularProgressIndicator()
            Text("Confirmando programas, consentimiento e historial…")
        } else {
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            state.notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            if (therapist && state.isLoaded) {
                Text("Pacientes vinculados", style = MaterialTheme.typography.titleMedium)
                if (state.patients.isEmpty()) Text("No hay pacientes con vínculo activo.")
                state.patients.forEach { patient ->
                    FilterChip(
                        selected = state.selectedPatientUid == patient.patientUid,
                        onClick = { viewModel.choosePatient(patient.patientUid) },
                        label = { Text(patient.displayName) }
                    )
                }
            }
            if (state.isLoaded) {
                Text("Seleccionar programa", style = MaterialTheme.typography.titleMedium)
                if (state.programs.isEmpty()) Text("No hay programas disponibles.")
                state.programs.forEach { program ->
                    FilterChip(
                        selected = state.selectedProgramId == program.id,
                        onClick = { viewModel.chooseProgram(program.id) },
                        label = { Text(program.title) }
                    )
                }
                val activeProgram = state.programs.firstOrNull { it.id == state.selectedProgramId }
                if (activeProgram != null) {
                    if (!therapist) {
                        Text("Registrar una sesión completada", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = duration,
                            onValueChange = { duration = it.filter(Char::isDigit).take(3) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Duración real (minutos, de 1 a 180)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true, enabled = !state.isSaving
                        )
                        Button(
                            onClick = { viewModel.recordCompletion(duration.toIntOrNull() ?: 0) },
                            enabled = !state.isSaving &&
                                RehabSessionPolicy.validDuration(duration.toIntOrNull() ?: 0)
                        ) { Text(if (state.isSaving) "Confirmando…" else "Registrar sesión realizada") }
                        if (state.isSaving) CircularProgressIndicator()
                    }
                    if(analysisRepository != null) {
                        com.rehasense.app.presentation.biomechanics.BiomechanicalHistoryPanel(uid,activeProgram,analysisRepository)
                    }
                    Text("Sesiones confirmadas", style = MaterialTheme.typography.titleMedium)
                    if (state.sessions.isEmpty()) Text("Aún no existen sesiones registradas para este programa.")
                    state.sessions.forEach { session ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Sesión completada", style = MaterialTheme.typography.titleMedium)
                                Text("Duración declarada: ${session.durationMinutes} minutos")
                                Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                                    .format(Date(session.completedAtEpochMillis)))
                            }
                        }
                    }
                }
            }
        }
    }
}
