package com.rehasense.app.presentation.biomechanics

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rehasense.app.domain.biomechanics.model.JointType
import com.rehasense.app.domain.biomechanics.session.BiomechanicalSessionSummary
import java.util.Locale

@Composable
fun FinalBiomechanicsSummaryPanel(summary: BiomechanicalSessionSummary) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Resumen final del análisis", style = MaterialTheme.typography.titleLarge)
            Text("Resumen local. El estado de guardado se muestra por separado.")
            Text("Repeticiones completas: ${summary.completedRepetitions}")
            Text("Intervalo observado: ${number(summary.observedDurationMs / 1000.0, "s")}")
            Text("Fotogramas: ${summary.acceptedFrames}; completos: ${summary.validFrames}; parciales: ${summary.partialFrames}; sin mediciones: ${summary.unavailableFrames}")
            Text("Método: ${if (summary.method.name == "IMAGE_2D") "estimación 2D" else "estimación 3D"}")
            summary.ranges.forEach { (joint, range) ->
                val velocity = summary.velocities.getValue(joint)
                Text(jointLabel(joint), style = MaterialTheme.typography.titleSmall)
                Text("ROM: ${number(range.observedRomDegrees, "°")} · rapidez media: ${number(velocity.meanAbsoluteDegreesPerSecond, "°/s")}")
                Text("Muestras válidas: ${range.validSamples}; inválidas: ${range.invalidSamples}", style = MaterialTheme.typography.bodySmall)
            }
            Text("Comparación bilateral observada", style = MaterialTheme.typography.titleMedium)
            summary.bilateral.forEach { (pair, value) ->
                val name = when(pair.name) { "HIP" -> "Cadera"; "KNEE" -> "Rodilla"; else -> "Tobillo" }
                Text("$name: diferencia ROM ${number(value.romDifferenceDegrees, "°")}; muestras emparejadas ${value.pairedAngleSamples}")
            }
            Text("Estimaciones descriptivas, no calibradas. No acreditan una sesión terapéutica completada.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun number(value: Double?, unit: String): String = value?.let {
    String.format(Locale.ROOT, "%.1f %s", it, unit)
} ?: "No disponible"

private fun jointLabel(joint: JointType) = when(joint) {
    JointType.LEFT_HIP -> "Cadera izquierda"
    JointType.RIGHT_HIP -> "Cadera derecha"
    JointType.LEFT_KNEE -> "Rodilla izquierda"
    JointType.RIGHT_KNEE -> "Rodilla derecha"
    JointType.LEFT_ANKLE -> "Tobillo izquierdo"
    JointType.RIGHT_ANKLE -> "Tobillo derecho"
}
