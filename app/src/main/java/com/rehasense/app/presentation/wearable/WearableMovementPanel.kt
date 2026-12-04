package com.rehasense.app.presentation.wearable

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rehasense.app.data.wearable.WearableLinkState
import com.rehasense.app.domain.wearable.WearableHistory
import com.rehasense.app.domain.wearable.WearableHistoryPoint
import com.rehasense.app.domain.wearable.WearableSample
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun WearableMovementPanel(connection: WearableLinkState.Receiving) {
    val p = connection.sample
    val updated = remember(connection.updatedAtEpochMs) {
        DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(connection.updatedAtEpochMs))
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Mediciones actuales", style = MaterialTheme.typography.titleLarge)
            Text("Última recepción: $updated (hora del teléfono)")
            Text("Nodo: ${p.node} · Secuencia: ${p.sequence}")
            Text("Tiempo ESP32: ${p.timestampMs} ms")
            Text(if (p.calibrated) "Giroscopio compensado" else "Giroscopio sin compensar")
            Text("Válidas: ${connection.received} · Inválidas: ${connection.invalid}")
            Text("Muestras en memoria: ${connection.history.size} / ${WearableHistory.MAX_POINTS}")
        }
    }
    val q = connection.quality
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Calidad de recepción", style = MaterialTheme.typography.titleLarge)
            Text("Frecuencia recibida: " + (q.hz?.let { String.format(Locale.ROOT, "%.1f Hz", it) } ?: "Midiendo…"))
            Text("Saltos de secuencia: ${q.missing}")
            Text("Duplicados descartados: ${q.duplicates}")
            Text("Fuera de orden o nodo distinto: ${q.rejected}")
            Text("Proporción de saltos: " + (q.missingPercent?.let { String.format(Locale.ROOT, "%.2f %%", it) } ?: "Midiendo…"))
            Text("Estadísticas de la conexión actual. Los saltos pueden deberse a adquisición o transporte; no son pérdida BLE medida directamente.",
                style = MaterialTheme.typography.bodySmall)
        }
    }
    MovementChart("Aceleración", "m/s²", listOf("AX", "AY", "AZ"), p,
        connection.history, 20.0, 3) { listOf(it.ax, it.ay, it.az) }
    MovementChart("Velocidad angular", "°/s", listOf("GX", "GY", "GZ"), p,
        connection.history, 10.0, 2) { listOf(it.gx, it.gy, it.gz) }
    Text("Ventana de 5 s según recepción en Android. No representa ángulos articulares. " +
        "Las discontinuidades de secuencia o pausas de recepción se muestran sin unir los puntos.",
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun MovementChart(
    title: String, unit: String, labels: List<String>, latest: WearableSample,
    points: List<WearableHistoryPoint>, limit: Double, decimals: Int,
    axes: (WearableSample) -> List<Double>
) {
    val colors = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.onSurface)
    val grid = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    val values = axes(latest)
    // Minimum display range, expanded to cover actual measurements.
    val bound = remember(points, limit) {
        points.fold(limit) { max, point -> maxOf(max, axes(point.sample).maxOf { kotlin.math.abs(it) }) }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            for (i in labels.indices) {
                val value = String.format(Locale.ROOT, "%.${decimals}f", values[i])
                Text("${labels[i]}: $value $unit", color = colors[i], style = MaterialTheme.typography.bodyLarge)
            }
            Text("+${String.format(Locale.ROOT, "%.1f", bound)} $unit", style = MaterialTheme.typography.labelSmall)
            Canvas(Modifier.fillMaxWidth().height(150.dp).semantics {
                contentDescription = "Gráfica de $title de los últimos cinco segundos"
            }) {
                val newest = points.lastOrNull()?.arrivalMs ?: return@Canvas
                val width = size.width
                val height = size.height
                for (i in 0..4) {
                    val y = height * i / 4f
                    drawLine(grid, Offset(0f, y), Offset(width, y), strokeWidth = if (i == 2) 2f else 1f)
                }
                for (i in 0..5) {
                    val x = width * i / 5f
                    drawLine(grid, Offset(x, 0f), Offset(x, height))
                }
                fun position(point: WearableHistoryPoint, value: Double): Offset {
                    val age = (newest - point.arrivalMs).toDouble() / WearableHistory.WINDOW_MS
                    val x = ((1.0 - age).coerceIn(0.0, 1.0) * width).toFloat()
                    val y = ((1.0 - value / bound).coerceIn(0.0, 2.0) * height / 2.0).toFloat()
                    return Offset(x, y)
                }
                var previous: WearableHistoryPoint? = null
                var previousAxes: List<Double>? = null
                for (point in points) {
                    val currentAxes = axes(point.sample)
                    for (i in colors.indices) {
                        val end = position(point, currentAxes[i])
                        val prior = previous
                        val priorValues = previousAxes
                        if (prior != null && priorValues != null && point.connectToPrevious) {
                            drawLine(colors[i], position(prior, priorValues[i]), end, strokeWidth = 1.5.dp.toPx())
                        } else {
                            drawCircle(colors[i], radius = 2.dp.toPx(), center = end)
                        }
                    }
                    previous = point
                    previousAxes = currentAxes
                }
            }
            Text("−${String.format(Locale.ROOT, "%.1f", bound)} $unit", style = MaterialTheme.typography.labelSmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("−5 s", style = MaterialTheme.typography.labelSmall)
                Text("Ahora", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
