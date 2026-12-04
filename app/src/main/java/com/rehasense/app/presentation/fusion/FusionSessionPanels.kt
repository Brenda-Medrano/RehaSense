package com.rehasense.app.presentation.fusion

import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rehasense.app.data.wearable.DiscoveryState
import com.rehasense.app.data.wearable.WearableGattClient
import com.rehasense.app.data.wearable.WearableLinkState
import com.rehasense.app.data.wearable.WearableScanner
import com.rehasense.app.domain.fusion.*
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
internal fun FusionModeSelector(mode: SessionMode, onSelect: (SessionMode) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Modalidad de análisis", style = MaterialTheme.typography.titleMedium)
            Text("Los sensores son opcionales. Puedes realizar toda la sesión con la cámara.")
            Row {
                RadioButton(selected = mode == SessionMode.CAMERA_ONLY,
                    onClick = { onSelect(SessionMode.CAMERA_ONLY) })
                Column(Modifier.padding(top = 8.dp)) {
                    Text("Solo cámara")
                    Text("Visión artificial y análisis biomecánico.", style = MaterialTheme.typography.bodySmall)
                }
            }
            Row {
                RadioButton(selected = mode == SessionMode.CAMERA_AND_IMU,
                    onClick = { onSelect(SessionMode.CAMERA_AND_IMU) })
                Column(Modifier.padding(top = 8.dp)) {
                    Text("Cámara + sensores")
                    Text("Conecta el wearable durante el análisis para recibir información adicional.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
internal fun FusionSessionPanel(coordinator: FusionSessionCoordinator, controlsEnabled: Boolean) {
    var snapshot by remember(coordinator) { mutableStateOf<FusionSessionSnapshot?>(null) }
    // Poll only for display. Counts are recorded on the existing camera worker.
    LaunchedEffect(coordinator) {
        while (true) {
            snapshot = synchronized(coordinator.sources) { coordinator.snapshot(SystemClock.elapsedRealtime()) }
            delay(200L)
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Fuentes del análisis", style = MaterialTheme.typography.titleMedium)
            val current = snapshot
            if (current == null) Text("Preparando información de la sesión…")
            else {
                val analysis = current.analysis
                Text(FusionPresentationPolicy.analysisLabel(analysis.sources))
                Text(FusionPresentationPolicy.visionLabel(analysis.quality.vision))
                if (coordinator.requestedMode.imuRequested) {
                    Text(FusionPresentationPolicy.imuLabel(analysis.quality.imu))
                    FusionPresentationPolicy.associationLabel(analysis.decision)?.let { Text(it) }
                    if (FusionPresentationPolicy.showFallback(coordinator.requestedMode,
                            current.imuConnected, current.endedImuSubscriptions)) {
                        Text("El wearable dejó de estar conectado. La sesión continúa con la cámara.",
                            color = MaterialTheme.colorScheme.primary)
                    }
                    analysis.independentImu?.let { measurement ->
                        Text("Lectura independiente del segmento (sin eliminar gravedad)")
                        Text(String.format(Locale.ROOT, "Magnitud de aceleración: %.2f m/s²", measurement.acceleration.magnitude))
                        Text(String.format(Locale.ROOT, "Rapidez angular del sensor: %.2f °/s", measurement.angularVelocity.magnitude))
                    }
                }
                Text("Repeticiones acumuladas: ${current.completedRepetitions?.toString() ?: "—"}")
            }
            if (coordinator.requestedMode.imuRequested) {
                OptionalWearableControls(coordinator, current, controlsEnabled)
            }
        }
    }
}

/** Only composed for an opted-in, active coordinator. This client shares its exact source
 * registry with the camera; it is not the standalone diagnostic monitor's client. */
@Composable
private fun OptionalWearableControls(coordinator: FusionSessionCoordinator,
    snapshot: FusionSessionSnapshot?, enabled: Boolean) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var discovery by remember(coordinator) { mutableStateOf<DiscoveryState>(DiscoveryState.Idle) }
    var link by remember(coordinator) { mutableStateOf<WearableLinkState>(WearableLinkState.Idle) }
    val scanner = remember(context, coordinator) { WearableScanner(context) { discovery = it } }
    val client = remember(context, coordinator) { WearableGattClient(context, coordinator.sources) { link = it } }
    var alive by remember(scanner, client, owner) { mutableStateOf(false) }
    val controlsEnabled by rememberUpdatedState(enabled)
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (alive && controlsEnabled && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            if (scanner.missingPermissions().isEmpty()) scanner.start()
            else discovery = DiscoveryState.MissingPermissions
        }
    }
    DisposableEffect(scanner, client, owner) {
        alive = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { scanner.stop(); client.disconnect() }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            alive = false
            owner.lifecycle.removeObserver(observer)
            scanner.stop()
            client.disconnect()
        }
    }
    LaunchedEffect(enabled, scanner) { if (!enabled) scanner.stop() }
    val idle = link is WearableLinkState.Idle || link is WearableLinkState.Error
    HorizontalDivider()
    Text("Wearable opcional", style = MaterialTheme.typography.titleSmall)
    Text("Si no puedes conectarlo, continúa el ejercicio normalmente. La conexión no garantiza una fusión válida.",
        style = MaterialTheme.typography.bodySmall)
    OutlinedButton(enabled = enabled && idle && discovery !is DiscoveryState.Scanning, onClick = {
        val missing = scanner.missingPermissions()
        if (missing.isEmpty()) scanner.start() else permissions.launch(missing.toTypedArray())
    }) { Text("Buscar wearable") }
    when (val found = discovery) {
        DiscoveryState.Idle -> Unit
        DiscoveryState.Scanning -> {
            Text("Buscando wearable…")
            TextButton(enabled = enabled, onClick = scanner::stop) { Text("Detener búsqueda") }
        }
        DiscoveryState.MissingPermissions -> Text("Permiso Bluetooth no concedido. Puedes continuar con la cámara.")
        DiscoveryState.BluetoothOff -> Text("Bluetooth está apagado. Actívalo desde los ajustes rápidos y vuelve a buscar, si deseas.")
        DiscoveryState.LocationOff -> Text("En Android 11 o anterior, la búsqueda requiere activar la ubicación. Es opcional para esta sesión.")
        DiscoveryState.Unsupported -> Text("Bluetooth LE no disponible. Continúa con la cámara.")
        DiscoveryState.NotFound -> Text("Wearable no encontrado. Comprueba que esté encendido o continúa con la cámara.")
        is DiscoveryState.Error -> Text("No se pudo buscar el wearable. Puedes volver a intentar o continuar.")
        is DiscoveryState.Found -> {
            Text("Detectado: ${found.name}")
            if (idle) OutlinedButton(enabled = enabled, onClick = { client.connect(found.address) }) { Text("Conectar") }
        }
    }
    when (link) {
        WearableLinkState.Idle -> Unit
        WearableLinkState.Connecting, WearableLinkState.Discovering, WearableLinkState.Subscribing -> Text("Preparando conexión…")
        WearableLinkState.WaitingForData -> Text("Conectado; esperando muestras…")
        is WearableLinkState.Receiving -> Text("Recibiendo paquetes del wearable")
        is WearableLinkState.Reconnecting -> Text("Intentando recuperar conexión; la cámara sigue activa.")
        is WearableLinkState.Error -> Text("Conexión no disponible. La cámara puede continuar.")
    }
    if (!idle) OutlinedButton(enabled = enabled, onClick = client::disconnect) { Text("Continuar sin wearable") }
    val stream = snapshot?.analysis?.independentImu?.raw?.stream
    // Confirmation is scoped to a real stream. Temporary staleness hides the selector;
    // a new connection/node requires a new explicit confirmation.
    var confirmed by remember(coordinator) { mutableStateOf<ImuPlacementSelection?>(null) }
    if (stream != null) {
        var selected by remember(stream) { mutableStateOf<WearablePlacement?>(null) }
        var expanded by remember(stream) { mutableStateOf(false) }
        val current = confirmed?.takeIf { it.stream == stream }
        Text("Ubicación del sensor: ${current?.placement?.let(::placementLabel) ?: "sin confirmar"}")
        Box {
            OutlinedButton(enabled = enabled, onClick = { expanded = true }) {
                Text(selected?.let(::placementLabel) ?: "Elegir segmento corporal")
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                WearablePlacement.entries.forEach { placement ->
                    DropdownMenuItem(text = { Text(placementLabel(placement)) }, onClick = {
                        selected = placement; expanded = false
                    })
                }
            }
        }
        OutlinedButton(enabled = enabled && selected != null, onClick = {
            val choice = selected ?: return@OutlinedButton
            // Recheck freshness/identity at the actual click, not at the last UI poll.
            val fresh = synchronized(coordinator.sources) {
                val live = coordinator.snapshot(SystemClock.elapsedRealtime())?.analysis?.independentImu?.raw?.stream
                if (live == stream) ImuPlacementSelection(stream, choice).also { coordinator.setPlacement(it) } else null
            }
            if (fresh != null) confirmed = fresh
        }) { Text("Confirmar ubicación") }
        Text("La confirmación no valida el reloj ni calibra la fijación del sensor.", style = MaterialTheme.typography.bodySmall)
    }
}

private fun placementLabel(placement: WearablePlacement): String = when (placement) {
    WearablePlacement.LEFT_THIGH -> "Muslo izquierdo"
    WearablePlacement.RIGHT_THIGH -> "Muslo derecho"
    WearablePlacement.LEFT_SHANK -> "Pierna inferior izquierda"
    WearablePlacement.RIGHT_SHANK -> "Pierna inferior derecha"
    WearablePlacement.LEFT_FOOT -> "Pie izquierdo"
    WearablePlacement.RIGHT_FOOT -> "Pie derecho"
}

@Composable
internal fun FusionSummaryPanel(summary: FusionSessionSummary) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Fuentes de la sesión", style = MaterialTheme.typography.titleMedium)
            Text(if (summary.requestedMode.imuRequested) "Elegida: cámara + sensores" else "Elegida: solo cámara")
            Text("Resultado: ${FusionPresentationPolicy.summaryLabel(summary.coverage)}")
            Text("Fotogramas solo visión: ${summary.coverage.visionOnly}")
            Text("Fotogramas complementados: ${summary.coverage.complemented}")
            Text("Fotogramas solo IMU: ${summary.coverage.imuOnly}")
            Text("Fotogramas sin mediciones: ${summary.coverage.unavailable}")
            Text("Suscripciones BLE finalizadas durante el análisis: ${summary.endedImuSubscriptions}")
            Text("Este resumen de fuentes todavía no se guarda en el historial.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
