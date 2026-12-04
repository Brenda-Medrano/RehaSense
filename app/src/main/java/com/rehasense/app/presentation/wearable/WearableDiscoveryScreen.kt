package com.rehasense.app.presentation.wearable

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rehasense.app.data.wearable.DiscoveryState
import com.rehasense.app.data.wearable.WearableScanner

@Composable
fun WearableDiscoveryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var state by remember { mutableStateOf<DiscoveryState>(DiscoveryState.Idle) }
    val scanner = remember(context) { WearableScanner(context) { state = it } }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (scanner.missingPermissions().isEmpty()) scanner.start()
        else state = DiscoveryState.MissingPermissions
    }
    val enableBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        scanner.start()
    }
    DisposableEffect(scanner, owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) scanner.stop()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            scanner.stop()
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TextButton(onClick = { scanner.stop(); onBack() }) { Text("Volver") }
        Text("Wearable", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.secondary)
        Text("Busca el ESP32 de RehaSense. En este parche solo se detecta el dispositivo; todavía no se conecta.")
        Button(modifier = Modifier.fillMaxWidth(), enabled = state !is DiscoveryState.Scanning, onClick = {
            val missing = scanner.missingPermissions()
            if (missing.isNotEmpty()) permissions.launch(missing.toTypedArray()) else scanner.start()
        }) { Text("Buscar wearable") }
        when (val current = state) {
            DiscoveryState.Idle -> Text("Listo para buscar")
            DiscoveryState.Scanning -> {
                CircularProgressIndicator()
                Text("Buscando (máximo 10 segundos)…")
                OutlinedButton(onClick = scanner::stop) { Text("Detener búsqueda") }
            }
            DiscoveryState.MissingPermissions -> {
                Text("Se necesitan permisos para buscar dispositivos cercanos.")
                TextButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}")))
                }) { Text("Abrir permisos en ajustes") }
            }
            DiscoveryState.BluetoothOff -> {
                Text("Bluetooth está desactivado.")
                Button(onClick = {
                    try { enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
                    catch (_: RuntimeException) { state = DiscoveryState.Error("Activa Bluetooth desde los ajustes del teléfono") }
                }) { Text("Activar Bluetooth") }
            }
            DiscoveryState.LocationOff -> {
                Text("En Android 11 o anterior, activa la ubicación para la búsqueda BLE.")
                TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) { Text("Abrir ubicación") }
            }
            DiscoveryState.Unsupported -> Text("Este teléfono no admite Bluetooth LE.")
            DiscoveryState.NotFound -> Text("No se encontró el wearable. Comprueba su alimentación y desconecta nRF Connect.")
            is DiscoveryState.Error -> Text(current.message, color = MaterialTheme.colorScheme.error)
            is DiscoveryState.Found -> Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Dispositivo encontrado", style = MaterialTheme.typography.titleLarge)
                    Text(current.name)
                    Text("Dirección: ${current.address}")
                    Text("Señal: ${current.rssi} dBm")
                    Text("Detectado · no conectado")
                }
            }
        }
    }
}
