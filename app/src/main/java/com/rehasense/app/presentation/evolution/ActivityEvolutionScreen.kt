package com.rehasense.app.presentation.evolution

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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

@Composable
fun ActivityEvolutionScreen(
    uid: String,
    therapist: Boolean,
    viewModel: ActivityEvolutionViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(uid, therapist) { viewModel.bindUser(uid, therapist) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Actividad de rehabilitación", style = MaterialTheme.typography.headlineSmall)
        Text("Resumen de sesiones declaradas, no una medición de recuperación clínica.",
            style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onBack) { Text("Volver al inicio") }
        Button(onClick = viewModel::refresh, enabled = !state.isLoading) {
            Text("Actualizar desde el servidor")
        }
        if (state.loadedUid != uid || state.isLoading) {
            CircularProgressIndicator()
            Text("Verificando historial y autorizaciones…")
        } else {
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (therapist && state.isLoaded) {
                Text("Paciente", style = MaterialTheme.typography.titleMedium)
                if (state.patients.isEmpty()) Text("No hay pacientes con consentimiento activo.")
                state.patients.forEach { patient ->
                    FilterChip(
                        selected = state.selectedPatientUid == patient.patientUid,
                        onClick = { viewModel.choosePatient(patient.patientUid) },
                        label = { Text(patient.displayName) }
                    )
                }
            }
            if (state.isLoaded && state.selectedPatientUid != null) {
                state.summary?.let { summary ->
                    Text("Últimos 28 días (según la fecha del dispositivo)",
                        style = MaterialTheme.typography.titleMedium)
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${summary.sessionCount} sesiones declaradas", style = MaterialTheme.typography.titleLarge)
                            Text("${summary.totalMinutes} minutos registrados")
                            Text("${summary.programsWithActivity} programas con actividad")
                            summary.latestCompletionEpochMillis?.let { millis ->
                                Text("Última sesión: ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))}")
                            }
                        }
                    }
                    val maxCount = summary.weeks.maxOfOrNull { it.sessions }?.coerceAtLeast(1) ?: 1
                    summary.weeks.forEach { week ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Semana ${week.index} de 4")
                                Text("${week.sessions} sesiones · ${week.minutes} min")
                            }
                            LinearProgressIndicator(
                                progress = { week.sessions.toFloat() / maxCount.toFloat() },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    if (summary.hasQueryLimit) {
                        Text("Resumen posiblemente incompleto: se alcanzó el límite de resultados de Firestore.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Cada programa aporta como máximo sus 30 sesiones más recientes; se consultan hasta 30 programas. " +
                        "Las barras comparan semanas entre sí, no indican mejoría clínica ni cumplimiento del tratamiento.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Text("Últimas actividades del período", style = MaterialTheme.typography.titleMedium)
                if (state.recent.isEmpty()) Text("No hay sesiones reportadas en los últimos 28 días.")
                state.recent.forEach { row ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(row.programTitle, style = MaterialTheme.typography.titleSmall)
                            Text("${row.durationMinutes} minutos declarados")
                            Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                                .format(Date(row.completedAtEpochMillis)))
                        }
                    }
                }
            }
        }
    }
}
