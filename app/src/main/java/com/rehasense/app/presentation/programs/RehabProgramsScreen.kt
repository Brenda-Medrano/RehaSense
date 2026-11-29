package com.rehasense.app.presentation.programs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp

/** Basic programs; does not collect symptoms, diagnoses, medical notes or sensor data. */
@Composable
fun RehabProgramsScreen(uid: String, therapist: Boolean, viewModel: RehabProgramsViewModel) {
    val state by viewModel.state.collectAsState()
    var title by remember(uid) { mutableStateOf("") }
    var frequency by remember(uid) { mutableStateOf("3") }
    var selectedExercises by remember(uid) { mutableStateOf(listOf<String>()) }
    LaunchedEffect(uid, therapist) { viewModel.bindUser(uid, therapist) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (therapist) "Asignar programas" else "Mis programas", style = MaterialTheme.typography.headlineSmall)
        Text("Programas básicos de ejercicios; consulta al profesional antes de realizar actividades nuevas.",
            style = MaterialTheme.typography.bodySmall)
        Button(onClick = viewModel::refresh, enabled = !state.isSaving && !state.isLoading) {
            Text("Actualizar desde el servidor")
        }
        if (state.loadedUid != uid || state.isLoading) {
            CircularProgressIndicator()
            Text("Validando acceso y programas…")
        } else {
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            state.notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            if (therapist && state.isLoaded) {
                Text("Pacientes con consentimiento activo", style = MaterialTheme.typography.titleMedium)
                if (state.patients.isEmpty()) Text("No hay pacientes vinculados.")
                state.patients.forEach { patient ->
                    FilterChip(
                        selected = patient.patientUid == state.selectedPatientUid,
                        onClick = { selectedExercises = emptyList(); viewModel.choosePatient(patient.patientUid) },
                        label = { Text(patient.displayName) },
                        enabled = !state.isSaving
                    )
                }
                if (state.selectedPatientUid != null) {
                    OutlinedTextField(
                        value = title, onValueChange = { title = it.take(100) },
                        modifier = Modifier.fillMaxWidth(), label = { Text("Nombre del programa") },
                        singleLine = true, enabled = !state.isSaving
                    )
                    OutlinedTextField(
                        value = frequency, onValueChange = { frequency = it.filter(Char::isDigit).take(1) },
                        modifier = Modifier.fillMaxWidth(), label = { Text("Sesiones por semana (1 a 7)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true, enabled = !state.isSaving
                    )
                    Text("Selecciona de 1 a 3 ejercicios publicados", style = MaterialTheme.typography.titleMedium)
                    if (state.exercises.isEmpty()) Text("No hay ejercicios publicados disponibles.")
                    state.exercises.forEach { exercise ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Checkbox(
                                checked = exercise.id in selectedExercises,
                                enabled = !state.isSaving && (exercise.id in selectedExercises || selectedExercises.size < 3),
                                onCheckedChange = { checked ->
                                    selectedExercises = if (checked) selectedExercises + exercise.id
                                        else selectedExercises - exercise.id
                                }
                            )
                            Text(exercise.title, modifier = Modifier.padding(top = 12.dp))
                        }
                    }
                    Button(
                        onClick = { viewModel.assign(title, selectedExercises, frequency.toIntOrNull() ?: 0) },
                        enabled = !state.isSaving && title.trim().length in 4..100 &&
                            selectedExercises.size in 1..3 && (frequency.toIntOrNull() ?: 0) in 1..7
                    ) { Text(if (state.isSaving) "Confirmando…" else "Asignar programa") }
                    if (state.isSaving) CircularProgressIndicator()
                }
            }
            if (state.isLoaded) {
                Text(if (therapist) "Programas del paciente seleccionado" else "Programas asignados",
                    style = MaterialTheme.typography.titleMedium)
                if (state.programs.isEmpty()) Text("No hay programas confirmados para mostrar.")
                state.programs.forEach { program ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(program.title, style = MaterialTheme.typography.titleMedium)
                            Text("${program.sessionsPerWeek} sesión(es) por semana")
                            Text("Ejercicios:")
                            program.exerciseIds.forEach { exerciseId ->
                                val name = state.exercises.firstOrNull { it.id == exerciseId }?.title
                                Text("• ${name ?: "Ejercicio no disponible en el catálogo actual"}")
                            }
                            if (!therapist) Text("Asignado por un profesional. No modifica tu historial.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
