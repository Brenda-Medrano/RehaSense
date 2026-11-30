package com.rehasense.app.presentation.exercises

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rehasense.app.domain.exercises.ExerciseCatalogPolicy

@Composable
fun ExerciseCatalogScreen(uid: String, viewModel: ExerciseCatalogViewModel) {
    val state by viewModel.state.collectAsState()
    var search by rememberSaveable(uid) { mutableStateOf("") }
    // Refresh on every entrance; never trust a previous account's cached catalogue.
    LaunchedEffect(uid) {
        viewModel.bindUser(uid)
        viewModel.refresh()
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Catálogo de ejercicios", style = MaterialTheme.typography.headlineSmall)
        Text("Información general; los ejercicios personalizados requieren indicación profesional.",
            style = MaterialTheme.typography.bodySmall)
        if (state.loadedUid == uid && state.isOfflineCopy) {
            Card {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text("COPIA LOCAL · SIN CONFIRMACIÓN DEL SERVIDOR",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.titleSmall)
                    Text("Puede contener ejercicios retirados o desactualizados. " +
                        "Es solo material informativo, no una indicación clínica ni una asignación nueva.")
                    Text("Requiere una comprobación en línea para volver a mostrar contenido vigente.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (state.loadedUid != uid || state.isLoading || state.isDetailLoading) {
            CircularProgressIndicator()
            Text("Consultando ejercicios publicados en el servidor…")
        } else if (state.selected != null) {
            val exercise = state.selected!!
            Card {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(exercise.title, style = MaterialTheme.typography.titleLarge)
                    Text(exercise.category + " · " + exercise.estimatedMinutes + " min (estimados)")
                    Text(exercise.description)
                    Text("Indicaciones generales", style = MaterialTheme.typography.titleMedium)
                    exercise.instructions.forEachIndexed { index, instruction ->
                        Text("${index + 1}. $instruction")
                    }
                    TextButton(onClick = viewModel::closeDetail) { Text("Volver al catálogo") }
                }
            }
        } else {
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = viewModel::refresh) {
                Text(if (state.isOfflineCopy) "Revalidar en el servidor" else "Actualizar desde el servidor")
            }
            if (state.isLoaded) {
                OutlinedTextField(
                    value = search, onValueChange = { search = it },
                    label = { Text("Buscar por nombre o categoría") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                val filtered = ExerciseCatalogPolicy.filter(state.exercises, search)
                if (filtered.isEmpty()) {
                    Text("No hay ejercicios publicados que coincidan con la búsqueda.")
                } else {
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(filtered, key = { it.id }) { item ->
                            Card {
                                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        Text(item.title, style = MaterialTheme.typography.titleMedium)
                                        Text(item.category + " · " + item.estimatedMinutes + " min")
                                    }
                                    Button(onClick = { viewModel.openDetail(item.id) }) { Text("Ver") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
