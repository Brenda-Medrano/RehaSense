package com.rehasense.app.presentation.pose

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rehasense.app.domain.pose.BodyLandmark

@Composable
internal fun LowerBodyQualityPanel(observation: LowerBodyObservation) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Calidad de observación del tren inferior", style = MaterialTheme.typography.titleMedium)
            Text("Articulaciones disponibles: ${observation.usableCount}/6")
            LinearProgressIndicator(progress = { observation.usableCount / 6f }, modifier = Modifier.fillMaxWidth())
            Text(when (observation.state) {
                GuidanceState.WAITING -> "Esperando la primera inferencia."
                GuidanceState.NO_POSE -> "Colócate frente a la cámara."
                GuidanceState.PROJECTION_PENDING -> "Esperando una proyección sincronizada."
                GuidanceState.COMPLETE -> "Las seis articulaciones están disponibles en este fotograma."
                GuidanceState.PARTIAL -> "Ajusta el encuadre, evita oclusiones y mejora la iluminación si es necesario."
            })
            if (observation.state != GuidanceState.WAITING && observation.state != GuidanceState.NO_POSE) {
                observation.joints.forEach { (body, state) ->
                    Text("${jointName(body)}: ${when (state) {
                        JointObservation.MISSING -> "Sin datos"
                        JointObservation.OUTSIDE -> "Fuera del encuadre"
                        JointObservation.LOW_CONFIDENCE -> "Confianza insuficiente o desconocida"
                        JointObservation.PROJECTION_UNAVAILABLE -> "No visible en la proyección"
                        JointObservation.USABLE -> "Disponible"
                    }}", style = MaterialTheme.typography.bodySmall)
                }
            }
            Text("Disponibilidad visual; no equivale a precisión clínica.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun jointName(body: BodyLandmark): String = when (body) {
    BodyLandmark.LEFT_HIP -> "Cadera izquierda"
    BodyLandmark.RIGHT_HIP -> "Cadera derecha"
    BodyLandmark.LEFT_KNEE -> "Rodilla izquierda"
    BodyLandmark.RIGHT_KNEE -> "Rodilla derecha"
    BodyLandmark.LEFT_ANKLE -> "Tobillo izquierdo"
    BodyLandmark.RIGHT_ANKLE -> "Tobillo derecho"
    else -> body.name
}
