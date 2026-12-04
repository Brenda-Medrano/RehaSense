package com.rehasense.app.presentation.biomechanics

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rehasense.app.domain.biomechanics.session.AnalysisStoragePolicy
import com.rehasense.app.domain.biomechanics.session.BiomechanicalSessionSummary
import com.rehasense.app.domain.programs.RehabProgram
import com.rehasense.app.domain.repository.BiomechanicalAnalysisRepository
import com.rehasense.app.domain.repository.RehabProgramRepository
import com.rehasense.app.domain.repository.StoredBiomechanicalAnalysis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Composable scoped to this analysis and account. No implicit save or automatic retry. */
@Composable
fun SaveBiomechanicalAnalysisPanel(
    uid: String,
    summary: BiomechanicalSessionSummary,
    programs: RehabProgramRepository,
    repository: BiomechanicalAnalysisRepository
) = key(uid, summary.analysisId) {
    var choices by remember { mutableStateOf(emptyList<RehabProgram>()) }
    var selected by remember { mutableStateOf<RehabProgram?>(null) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val scope=rememberCoroutineScope()
    LaunchedEffect(reload) {
        loading=true; choices=emptyList(); message=null
        if(!locked) selected=null
        try {
            choices=withTimeout(20000) { programs.listForPatient(uid) }
                .filter { AnalysisStoragePolicy.eligible(it,uid,summary.exerciseId) }
            if(!locked) selected=choices.firstOrNull()
        } catch(e: TimeoutCancellationException) { message="No se pudieron confirmar los programas. Reintenta." }
        catch(e: CancellationException) { throw e }
        catch(e: Exception) { message="No se pudieron confirmar programas y permisos." }
        finally { loading=false }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("Guardar análisis",style=MaterialTheme.typography.titleMedium)
            Text("Comparte solo el resumen agregado con el fisioterapeuta asignado y autorizado. No registra una sesión terapéutica completada.")
            if (summary.fusion != null) Text("Incluye el resumen agregado de fuentes y métricas IMU asociadas, si existen. No incluye señales crudas.")
            if(loading || saving) CircularProgressIndicator()
            if(!loading && choices.isEmpty() && !locked) Text("No hay programas confirmados con squat_demo asignado.")
            if(!locked) choices.forEach { plan ->
                FilterChip(selected=selected?.id==plan.id,onClick={ selected=plan },enabled=!saving && !saved,
                    label={ Text(plan.title) })
            } else Text("Programa seleccionado: ${selected?.title.orEmpty()}")
            message?.let { Text(it) }
            if(saved) Text("Análisis confirmado en Firebase.", color=MaterialTheme.colorScheme.primary)
            else {
                if(!locked) TextButton(onClick={ reload++ },enabled=!loading && !saving) { Text("Actualizar programas") }
                Button(onClick={
                    val plan=selected ?: return@Button
                    if(saving || saved || loading) return@Button
                    saving=true; locked=true; message=null
                    scope.launch {
                        try {
                            withTimeout(30000) { repository.save(uid,plan,summary) }
                            saved=true
                        } catch(e: TimeoutCancellationException) {
                            message="No se confirmó el guardado. Puedes reintentar en el mismo programa; no se duplicará el identificador."
                        } catch(e: CancellationException) { throw e }
                        catch(e: Exception) { message="No se confirmó el guardado. Revisa permisos y conexión; puedes reintentar en el mismo programa." }
                        finally { saving=false }
                    }
                },enabled=selected!=null && !loading && !saving) { Text(if(locked) "Reintentar guardado" else "Confirmar y guardar") }
            }
        }
    }
}

/** Server-only history, discarded on navigation, backgrounding or a failed authorization check. */
@Composable
fun BiomechanicalHistoryPanel(uid: String, program: RehabProgram, repository: BiomechanicalAnalysisRepository) =
    key(uid,program.patientUid,program.id) {
        val owner=LocalLifecycleOwner.current
        var active by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
        var entries by remember { mutableStateOf(emptyList<StoredBiomechanicalAnalysis>()) }
        var loaded by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf(false) }
        var refresh by remember { mutableIntStateOf(0) }
        DisposableEffect(owner) {
            val observer=LifecycleEventObserver { _, event ->
                if(event==Lifecycle.Event.ON_STOP) { active=false; entries=emptyList(); loaded=false; error=false }
                if(event==Lifecycle.Event.ON_START) { active=true; refresh++ }
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer) }
        }
        LaunchedEffect(active,refresh) {
            entries=emptyList(); loaded=false; error=false
            if(!active) return@LaunchedEffect
            try {
                val confirmed=withTimeout(20000) { repository.listForProgram(uid,program.patientUid,program.id) }
                if(active) { entries=confirmed; loaded=true }
            } catch(e: TimeoutCancellationException) { if(active) error=true }
            catch(e: CancellationException) { throw e }
            catch(e: Exception) { if(active) error=true }
        }
        Text("Análisis biomecánicos",style=MaterialTheme.typography.titleMedium)
        Text("Estimaciones 2D de demostración, no mediciones clínicas ni sesiones completadas.",style=MaterialTheme.typography.bodySmall)
        TextButton(onClick={ entries=emptyList(); loaded=false; error=false; refresh++ },enabled=active) { Text("Actualizar análisis desde el servidor") }
        if(active) {
            if(error) Text("No se pudo confirmar el historial o sus permisos.",color=MaterialTheme.colorScheme.error)
            else if(!loaded) CircularProgressIndicator()
            else if(entries.isEmpty()) Text("No hay análisis guardados en este programa.")
            else entries.forEach { entry -> StoredAnalysisCard(entry) }
        }
    }

@Composable
private fun StoredAnalysisCard(entry: StoredBiomechanicalAnalysis) {
    val s=entry.summary
    fun value(v: Any?,unit: String)= (v as? Number)?.let { String.format(Locale.ROOT,"%.1f %s",it.toDouble(),unit) } ?: "No disponible"
    val joints=s["joints"] as Map<*, *>
    val pairs=s["bilateral"] as Map<*, *>
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            Text("Sentadilla (demostración)",style=MaterialTheme.typography.titleSmall)
            Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(Date(entry.savedAtEpochMillis)))
            Text("Repeticiones: ${s["completedRepetitions"]}; intervalo: ${value((s["observedDurationMs"] as Number).toDouble()/1000,"s")}")
            Text("Fotogramas válidos: ${s["validFrames"]}/${s["acceptedFrames"]}; parciales: ${s["partialFrames"]}; sin datos: ${s["unavailableFrames"]}")
            val fusion = s["fusion"] as? Map<*, *>
            if (fusion == null) Text("Modalidad: no registrada (análisis anterior o resumen no disponible).")
            else {
                val requested = if (fusion["requestedMode"] == "CAMERA_ONLY") "Solo cámara" else "Cámara + sensores"
                val effective = when (fusion["analysisMode"]) {
                    "CAMERA_AND_IMU" -> "Cámara + IMU"
                    "CAMERA_WITH_PARTIAL_IMU" -> "Cámara con IMU parcial"
                    else -> "Sin asociación IMU"
                }
                Text("Modalidad elegida: $requested · Resultado: $effective")
                Text("Fotogramas complementados: ${fusion["complementedFrames"]}/${s["acceptedFrames"]}; con IMU utilizable: ${fusion["usableImuFrames"]}")
                Text("Suscripciones IMU finalizadas: ${fusion["endedImuSubscriptions"]}")
                if (fusion["peakAssociatedSegmentSpeedDegreesPerSecond"] != null) {
                    Text("Rapidez angular máxima entre segmentos asociados: ${value(fusion["peakAssociatedSegmentSpeedDegreesPerSecond"], "°/s")}")
                    Text("Magnitud máxima de aceleración (incluye gravedad): ${value(fusion["peakAssociatedAccelerationIncludingGravity"], "m/s²")}")
                }
            }
            val labels=mapOf("LEFT_HIP" to "Cadera izquierda","RIGHT_HIP" to "Cadera derecha","LEFT_KNEE" to "Rodilla izquierda",
                "RIGHT_KNEE" to "Rodilla derecha","LEFT_ANKLE" to "Tobillo izquierdo","RIGHT_ANKLE" to "Tobillo derecho")
            labels.forEach { (k,label) ->
                val j=joints[k] as Map<*, *>
                Text("$label: ROM ${value(j["romDegrees"],"°")} · rapidez media ${value(j["meanSpeedDegreesPerSecond"],"°/s")}",style=MaterialTheme.typography.bodySmall)
            }
            mapOf("HIP" to "Cadera","KNEE" to "Rodilla","ANKLE" to "Tobillo").forEach { (k,label) ->
                val b=pairs[k] as Map<*, *>
                Text("$label: diferencia ROM ${value(b["romDifferenceDegrees"],"°")} · pares ${b["pairedAngleSamples"]}",style=MaterialTheme.typography.bodySmall)
            }
        }
    }
}
