package com.rehasense.app.presentation.pose

import android.Manifest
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rehasense.app.data.camera.CameraFrame
import com.rehasense.app.data.camera.CameraXController

@Composable
fun CameraAnalysisScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    fun hasPermission() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(hasPermission()) }
    var running by remember { mutableStateOf(false) }
    var front by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Cámara detenida") }
    var frame by remember { mutableStateOf<CameraFrame?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        granted = allowed
        if (!allowed) error = "Permiso de cámara no concedido."
        else error = null
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) granted = hasPermission()
            if (event == Lifecycle.Event.ON_STOP) {
                running = false
                frame = null
                status = "Cámara detenida"
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val preview = remember(context) { PreviewView(context).apply {
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        scaleType = PreviewView.ScaleType.FIT_CENTER
    } }
    if (running && granted) {
        DisposableEffect(owner, preview, front) {
            val controller = CameraXController(context, owner, preview,
                onFrame = { frame = it }, onStatus = { status = it }, onError = {
                    error = it; running = false; frame = null; status = "Cámara detenida"
                })
            controller.start(front)
            onDispose { controller.close() }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = onBack) { Text("Volver") }
        Text("Análisis corporal", style = MaterialTheme.typography.headlineSmall)
        Text("Prueba de cámara. Todavía no se detectan articulaciones.")
        if (!granted) {
            Text("Se requiere acceso a la cámara para analizar movimientos localmente.")
            Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("Conceder permiso") }
            TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
            }) { Text("Abrir ajustes") }
        } else {
            if (running) AndroidView(factory = { preview }, modifier = Modifier.fillMaxWidth().height(280.dp))
            Text(status)
            Text(if (front) "Cámara frontal" else "Cámara trasera")
            frame?.let { Text("Fotograma recibido: ${it.width} × ${it.height}; rotación ${it.rotationDegrees}°; tiempo ${it.timestampMs} ms") }
            Button(onClick = { error = null; frame = null; running = true }, enabled = !running) { Text("Iniciar cámara") }
            OutlinedButton(onClick = { running = false; frame = null; status = "Cámara detenida" }, enabled = running) { Text("Detener cámara") }
            OutlinedButton(onClick = { front = !front; frame = null; error = null }) { Text("Cambiar cámara") }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Text("Las imágenes no se guardan ni se envían a Firebase.")
    }
}
