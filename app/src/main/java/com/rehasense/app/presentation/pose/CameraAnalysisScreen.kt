package com.rehasense.app.presentation.pose

import android.Manifest
import android.os.SystemClock
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalConfiguration
import com.rehasense.app.data.camera.PreviewPoseFrame
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rehasense.app.data.camera.CameraFrame
import com.rehasense.app.data.camera.CameraXController
import com.rehasense.app.presentation.biomechanics.BiomechanicalMetricsPanel
import com.rehasense.app.presentation.biomechanics.LiveBiomechanicsSnapshot
import com.rehasense.app.domain.pose.BodyLandmark
import com.rehasense.app.domain.biomechanics.session.BiomechanicalSessionSummary
import com.rehasense.app.presentation.biomechanics.FinalBiomechanicsSummaryPanel
import com.rehasense.app.domain.pose.PoseFrame
import com.rehasense.app.domain.pose.PoseQualityPolicy
import com.rehasense.app.domain.pose.PoseQualityState
import java.util.Locale
import kotlinx.coroutines.delay
import com.rehasense.app.data.camera.InferencePerformance
import com.rehasense.app.data.camera.PoseResultFreshness
import com.rehasense.app.data.camera.VisionCaptureMode
import com.rehasense.app.domain.fusion.FusionSessionCoordinator
import com.rehasense.app.domain.fusion.FusionSessionSummary
import com.rehasense.app.domain.fusion.SessionMode
import com.rehasense.app.presentation.fusion.FusionModeSelector
import com.rehasense.app.presentation.fusion.FusionSessionPanel
import com.rehasense.app.presentation.fusion.FusionSummaryPanel

@Composable
fun CameraAnalysisScreen(
    onBack: () -> Unit,
    uid: String? = null,
    programs: com.rehasense.app.domain.repository.RehabProgramRepository? = null,
    analysisRepository: com.rehasense.app.domain.repository.BiomechanicalAnalysisRepository? = null
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val orientation = LocalConfiguration.current.orientation
    var previewSize by remember { mutableStateOf(IntSize.Zero) }
    var projected by remember { mutableStateOf<PreviewPoseFrame?>(null) }
    fun hasPermission() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(hasPermission()) }
    var running by remember { mutableStateOf(false) }
    var front by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Cámara detenida") }
    var frame by remember { mutableStateOf<CameraFrame?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var pose by remember { mutableStateOf<PoseFrame?>(null) }
    val qualityPolicy = remember { PoseQualityPolicy() }
    var biomechanics by remember { mutableStateOf<LiveBiomechanicsSnapshot?>(null) }
    var performance by remember { mutableStateOf<InferencePerformance?>(null) }
    var expired by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(VisionCaptureMode.STANDARD) }
    var activeController by remember { mutableStateOf<CameraXController?>(null) }
    var requestedMode by remember { mutableStateOf(SessionMode.CAMERA_ONLY) }
    var activeFusion by remember { mutableStateOf<FusionSessionCoordinator?>(null) }
    var finalFusion by remember { mutableStateOf<FusionSessionSummary?>(null) }
    // Read the clock inside the same monitor used by the camera worker.
    fun sealFusion(coordinator: FusionSessionCoordinator): FusionSessionSummary = synchronized(coordinator.sources) {
        coordinator.finish(SystemClock.elapsedRealtime())
    }
    var summaryRequest by remember { mutableStateOf<Any?>(null) }
    var finalSummary by remember { mutableStateOf<BiomechanicalSessionSummary?>(null) }
    var finalMessage by remember { mutableStateOf<String?>(null) }
    fun clearResults() {
        pose = null; projected = null; frame = null; performance = null; expired = false
        biomechanics = null
    }
    fun stopCamera(keepFinalization: Boolean = false) {
        if (!keepFinalization) {
            summaryRequest = null; finalSummary = null; finalMessage = null; finalFusion = null
            activeFusion?.let { sealFusion(it) }
            activeFusion = null
        }
        running = false
        clearResults()
        previewSize = IntSize.Zero
        status = "Cámara detenida"
    }
    fun finishCamera() {
        val controller = activeController
        if (controller == null) {
            stopCamera()
            finalMessage = "No hay un análisis disponible."
            return
        }
        val coordinator = activeFusion
        val request = Any()
        summaryRequest = request
        finalSummary = null; finalMessage = null; finalFusion = null
        val accepted = controller.finishAnalysis { summary ->
            if (summaryRequest === request) {
                summaryRequest = null
                val fusion = coordinator?.let { sealFusion(it) }
                finalFusion = fusion
                val enriched = if (summary != null && fusion != null) summary.withFusion(fusion) else null
                finalSummary = enriched ?: summary
                if (summary != null && enriched == null) {
                    finalMessage = "No se pudo asociar el resumen de fuentes. Solo se guardará el análisis visual."
                }
                if (activeFusion === coordinator) activeFusion = null
                if (summary == null) finalMessage = "No hubo mediciones válidas para resumir."
            }
        }
        stopCamera(keepFinalization = true)
        if (!accepted) {
            summaryRequest = null
            coordinator?.let { sealFusion(it) }
            if (activeFusion === coordinator) activeFusion = null
            finalMessage = "El análisis ya estaba cerrado."
        }
    }
    LaunchedEffect(running, granted, front, previewSize, orientation, owner) {
        if (running && granted) {
            while (true) {
                delay(200L)
                val latest = performance
                if (latest != null && !expired && !PoseResultFreshness.isFresh(
                        latest.completedAtNs, SystemClock.elapsedRealtimeNanos())) {
                    expired = true
                    pose = null
                    projected = null
                    biomechanics = null
                }
            }
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        granted = allowed
        if (!allowed) error = "Permiso de cámara no concedido."
        else error = null
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = hasPermission()
                if (!granted) stopCamera()
            }
            if (event == Lifecycle.Event.ON_STOP) {
                stopCamera()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            summaryRequest = null
            activeFusion?.let { sealFusion(it) }
            activeFusion = null
            owner.lifecycle.removeObserver(observer)
        }
    }
    val preview = remember(context) { PreviewView(context).apply {
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        scaleType = PreviewView.ScaleType.FIT_CENTER
    } }
    if (running && granted && previewSize.width > 0 && previewSize.height > 0) {
        DisposableEffect(owner, preview, front, previewSize, orientation, mode, requestedMode) {
            clearResults()
            val coordinator = FusionSessionCoordinator(requestedMode, SystemClock.elapsedRealtime())
            activeFusion = coordinator
            val controller = CameraXController(context, owner, preview,
                onPerformance = { performance = it; expired = false },
                onPreviewPose = { projected = it }, onFrame = { frame = it },
                onStatus = { status = it }, mode = mode, fusionSession = coordinator,
                onBiomechanics = { if (running && granted && !expired) biomechanics = it })
            val subscription = controller.observe(
                onFrame = { pose = it },
                onError = { error = it.message ?: "Error de procesamiento."; stopCamera() }
            )
            activeController = controller
            controller.start(front)
            onDispose {
                if (activeController === controller) activeController = null
                try { subscription.close() } finally {
                    try { controller.close() } finally {
                        // Explicit finish drains the worker first; keep BLE alive until its callback.
                        // All other exits discard this analysis and seal the old coordinator.
                        if (summaryRequest == null || activeFusion !== coordinator) {
                            sealFusion(coordinator)
                            if (activeFusion === coordinator) activeFusion = null
                        }
                        clearResults()
                    }
                }
            }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = { stopCamera(); onBack() }) { Text("Volver") }
        Text("Análisis corporal", style = MaterialTheme.typography.headlineSmall)
        Text("Detección corporal local. Mantén las articulaciones visibles.")
        if (!granted) {
            Text("Se requiere acceso a la cámara para analizar movimientos localmente.")
            Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("Conceder permiso") }
            TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
            }) { Text("Abrir ajustes") }
        } else {
            if (!running && summaryRequest == null) {
                FusionModeSelector(requestedMode, onSelect = { requestedMode = it })
            }
            if (running) {
                Box(Modifier.fillMaxWidth().height(280.dp).onSizeChanged { previewSize = it }) {
                    AndroidView(factory = { preview }, modifier = Modifier.matchParentSize())
                    PoseSkeletonOverlay(pose, projected, Modifier.matchParentSize())
                }
                Text("Esqueleto: verde = izquierda, azul = derecha, amarillo = conexiones centrales.")
                Text("Ejercicio: sentadilla (demostración). Al reiniciar la cámara o cambiar la orientación se reinicia el análisis.",
                    style = MaterialTheme.typography.bodySmall)
                BiomechanicalMetricsPanel(if (expired) null else biomechanics)
            }
            activeFusion?.let { coordinator ->
                key(coordinator) {
                    FusionSessionPanel(coordinator, controlsEnabled = running && summaryRequest == null)
                }
            }
            Text(status)
            Text(if (front) "Cámara frontal" else "Cámara trasera")
            frame?.let { Text("Fotograma recibido: ${it.width} × ${it.height}; rotación ${it.rotationDegrees}°; tiempo ${it.timestampMs} ms") }
            if (running) {
                val current = pose
                if (expired) Text("Sin resultados recientes; esperando nueva inferencia.")
                val stats = performance
                if (stats != null && !expired) {
                    Text("Rendimiento de detección", style = MaterialTheme.typography.titleMedium)
                    Text(String.format(Locale.ROOT, "Modelo: %.1f ms · Detección y análisis: %.1f ms",
                        stats.meanModelMs, stats.meanPipelineMs))
                    Text(stats.resultsPerSecond?.let {
                        String.format(Locale.ROOT, "Resultados: %.1f FPS", it)
                    } ?: "Resultados: calculando FPS…")
                    Text("Analizados: ${stats.analyzed} · Procesados: ${stats.completed} · Omitidos: ${stats.skipped}")
                }
                LowerBodyQualityPanel(LowerBodyGuidance.evaluate(current, projected, previewSize.width, previewSize.height))
                val mapped = projected?.takeIf { it.timestampMs == current?.timestampMs &&
                    it.width == previewSize.width && it.height == previewSize.height }
                if (mapped == null) Text("Transformación de vista no disponible")
                else {
                    Text("Puntos proyectados: ${mapped.points.size}; vista ${mapped.width} × ${mapped.height} px")
                    mapped.points.firstOrNull { it.body == BodyLandmark.LEFT_KNEE }?.let {
                        Text(String.format(Locale.ROOT, "Rodilla izquierda en vista: %.1f, %.1f px", it.x, it.y))
                    }
                }
                if (current == null) Text("Esperando resultado de MediaPipe…")
                else {
                    val quality = qualityPolicy.evaluate(current)
                    Text(when (quality.state) {
                        PoseQualityState.NO_POSE -> "Sin persona detectada"
                        PoseQualityState.PARTIAL -> "Detección parcial"
                        PoseQualityState.COMPLETE -> "Tren inferior visible"
                    })
                    Text("Puntos devueltos: ${current.landmarks.size}; utilizables: ${quality.usableCount}/${quality.expectedCount}")
                    BodyLandmark.lowerBody.sortedBy { it.id }.forEach { joint ->
                        val point = current.landmark(joint)
                        val name = when (joint) {
                            BodyLandmark.LEFT_HIP -> "Cadera izquierda"
                            BodyLandmark.RIGHT_HIP -> "Cadera derecha"
                            BodyLandmark.LEFT_KNEE -> "Rodilla izquierda"
                            BodyLandmark.RIGHT_KNEE -> "Rodilla derecha"
                            BodyLandmark.LEFT_ANKLE -> "Tobillo izquierdo"
                            BodyLandmark.RIGHT_ANKLE -> "Tobillo derecho"
                            else -> joint.name
                        }
                        Text("$name: " + if (point == null) "Sin datos" else
                            String.format(Locale.ROOT, "x=%.2f y=%.2f", point.normalized.x, point.normalized.y) +
                                if (joint in quality.usableLandmarks) " · Utilizable" else " · No utilizable")
                    }
                }
            }
            Text(if (mode == VisionCaptureMode.STANDARD) "Modo estándar (hasta 10 FPS)" else "Modo de menor carga (hasta 5 FPS)")
            OutlinedButton(onClick = {
                mode = if (mode == VisionCaptureMode.STANDARD) VisionCaptureMode.LOW_LOAD else VisionCaptureMode.STANDARD
            }, enabled = !running && summaryRequest == null) { Text("Cambiar modo de procesamiento") }
            Button(onClick = {
                summaryRequest = null; finalSummary = null; finalMessage = null; finalFusion = null
                error = null; clearResults(); previewSize = IntSize.Zero
                status = "Preparando cámara…"; running = true
            }, enabled = !running && summaryRequest == null) { Text("Iniciar cámara") }
            OutlinedButton(onClick = { finishCamera() }, enabled = running) { Text("Finalizar análisis") }
            OutlinedButton(onClick = { front = !front; clearResults(); error = null }, enabled = !running && summaryRequest == null) { Text("Cambiar cámara") }
        }
        if (summaryRequest != null) Text("Preparando resumen final…")
        finalMessage?.let { Text(it) }
        finalFusion?.let { FusionSummaryPanel(it) }
        finalSummary?.let {
            FinalBiomechanicsSummaryPanel(it)
            if(uid != null && programs != null && analysisRepository != null) {
                com.rehasense.app.presentation.biomechanics.SaveBiomechanicalAnalysisPanel(uid,it,programs,analysisRepository)
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Text("Las imágenes no se guardan ni se envían a Firebase.")
    }
}
