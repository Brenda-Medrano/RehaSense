package com.rehasense.app.presentation.biomechanics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rehasense.app.domain.biomechanics.exercise.ExercisePhase
import com.rehasense.app.domain.biomechanics.metrics.BilateralJoint
import com.rehasense.app.domain.biomechanics.model.*
import java.util.Locale

/** Stateless panel. Owner must clear snapshot when capture stops or delivery becomes stale.
 * Place inside the existing scrollable screen; does not own camera or navigation.
 */
@Composable
fun BiomechanicalMetricsPanel(snapshot: LiveBiomechanicsSnapshot?, modifier: Modifier = Modifier) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Análisis biomecánico", style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary)
            Text("Estimación 2D · no calibrada para uso clínico", style = MaterialTheme.typography.bodySmall)
            if (snapshot == null) {
                Text("Sin mediciones actuales")
            } else {
                Text("Repeticiones completas: ${snapshot.completedRepetitions}", style = MaterialTheme.typography.titleMedium)
                Text("Fase: ${phaseLabel(snapshot.phase)}")
                Text("Calidad: ${qualityLabel(snapshot.quality)}")
                if (snapshot.interruption != null) Text("Ciclo interrumpido; vuelve a la posición inicial.")
                JointType.values().forEach { joint ->
                    val metrics = snapshot.joints[joint]
                    if (metrics != null) {
                        Text(jointLabel(joint), style = MaterialTheme.typography.titleSmall)
                        val convention = if (metrics.convention == AngleConvention.KNEE_FLEXION_FROM_EXTENSION) "Flexión estimada" else "Ángulo geométrico"
                        Text("$convention: ${metric(metrics.angleDegrees, "°")}")
                        Text("Estado: ${statusLabel(metrics.status)}")
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("ROM de sesión: ${metric(metrics.romDegrees, "°")}")
                            Text("Vel.: ${metric(metrics.velocityDegreesPerSecond, "°/s")}")
                        }
                    }
                }
                Text("Diferencias bilaterales observadas", style = MaterialTheme.typography.titleMedium)
                BilateralJoint.values().forEach { pair ->
                    val value = snapshot.bilateral[pair]
                    if (value != null) {
                        val name = when(pair) { BilateralJoint.HIP -> "Cadera"; BilateralJoint.KNEE -> "Rodilla"; BilateralJoint.ANKLE -> "Tobillo" }
                        Text("$name: ${metric(value.angleDifferenceDegrees, "°")} · ROM: ${metric(value.romDifferenceDegrees, "°")} · rapidez: ${metric(value.speedDifferenceDegreesPerSecond, "°/s")}")
                    }
                }
                Text("Las diferencias son descriptivas, no diagnósticos.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun metric(value: Double?, unit: String): String = value?.let { String.format(Locale.getDefault(), "%.1f%s", it, unit) } ?: "—"
private fun jointLabel(joint: JointType) = when(joint) {
    JointType.LEFT_HIP -> "Cadera izquierda"; JointType.RIGHT_HIP -> "Cadera derecha"
    JointType.LEFT_KNEE -> "Rodilla izquierda"; JointType.RIGHT_KNEE -> "Rodilla derecha"
    JointType.LEFT_ANKLE -> "Tobillo izquierdo"; JointType.RIGHT_ANKLE -> "Tobillo derecho"
}
private fun phaseLabel(phase: ExercisePhase) = when(phase) {
    ExercisePhase.WAITING_INITIAL -> "Esperando posición inicial"; ExercisePhase.INITIAL -> "Inicio confirmado"
    ExercisePhase.OUTBOUND -> "Hacia el objetivo"; ExercisePhase.TARGET -> "Zona objetivo"
    ExercisePhase.RETURNING -> "Retorno"; ExercisePhase.COMPLETED -> "Ciclo completado"
}
private fun qualityLabel(quality: FrameMeasurementQuality) = when(quality) {
    FrameMeasurementQuality.VALID -> "Válida"; FrameMeasurementQuality.PARTIAL -> "Parcial"; FrameMeasurementQuality.UNAVAILABLE -> "No disponible"
}
private fun statusLabel(status: MeasurementStatus) = when(status) {
    MeasurementStatus.VALID -> "Válida"; MeasurementStatus.MISSING_LANDMARK -> "Punto ausente"
    MeasurementStatus.LOW_CONFIDENCE -> "Confianza insuficiente"; MeasurementStatus.UNKNOWN_CONFIDENCE -> "Confianza desconocida"
    MeasurementStatus.TRACKING_LOST -> "Seguimiento perdido"; MeasurementStatus.INVALID_COORDINATES -> "Coordenadas inválidas"
    MeasurementStatus.INVALID_GEOMETRY -> "Geometría inválida"; MeasurementStatus.INVALID_TIMESTAMP -> "Tiempo inválido"
    MeasurementStatus.UNAVAILABLE -> "No disponible"
}
