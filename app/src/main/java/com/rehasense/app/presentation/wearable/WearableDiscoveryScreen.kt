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
import com.rehasense.app.data.wearable.WearableGattClient
import com.rehasense.app.data.wearable.WearableLinkState
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import kotlinx.coroutines.delay

@Composable
fun WearableDiscoveryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var bluetooth by remember(context) { mutableStateOf(bluetoothStatus(context)) }
    LaunchedEffect(context) {
        while (true) {
            bluetooth = bluetoothStatus(context)
            delay(1000)
        }
    }
    var state by remember { mutableStateOf<DiscoveryState>(DiscoveryState.Idle) }
    val scanner = remember(context) { WearableScanner(context) { state = it } }
    var link by remember { mutableStateOf<WearableLinkState>(WearableLinkState.Idle) }
    val client = remember(context) { WearableGattClient(context) { link = it } }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (scanner.missingPermissions().isEmpty()) scanner.start()
        else state = DiscoveryState.MissingPermissions
    }
    val enableBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        scanner.start()
    }
    DisposableEffect(scanner, client, owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { scanner.stop(); client.disconnect() }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            scanner.stop()
            client.disconnect()
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TextButton(onClick = { scanner.stop(); client.disconnect(); onBack() }) { Text("Volver") }
        Text("Monitor de movimiento", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.secondary)
        Text(bluetooth, style = MaterialTheme.typography.bodyMedium)
        Text("Busca y conecta el ESP32 de RehaSense para recibir datos de movimiento.")
        Button(modifier = Modifier.fillMaxWidth(), enabled = state !is DiscoveryState.Scanning && (link is WearableLinkState.Idle || link is WearableLinkState.Error), onClick = {
            client.disconnect()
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
                    Text("Señal al detectar: ${current.rssi} dBm")
                    when (val connection = link) {
                        WearableLinkState.Idle -> Text("Detectado · no conectado")
                        WearableLinkState.Connecting -> Text("Conectando…")
                        WearableLinkState.Discovering -> Text("Descubriendo servicios…")
                        WearableLinkState.Subscribing -> Text("Habilitando notificaciones…")
                        WearableLinkState.WaitingForData -> Text("Conectado · esperando datos")
                        is WearableLinkState.Reconnecting -> {
                            Text("Reconexión ${connection.attempt}/3 en ${connection.delayMs / 1000} s")
                            Text(connection.reason, style = MaterialTheme.typography.bodySmall)
                        }
                        is WearableLinkState.Error -> Text(connection.message, color = MaterialTheme.colorScheme.error)
                        is WearableLinkState.Receiving -> Text("Conectado · recibiendo datos", color = MaterialTheme.colorScheme.primary)
                    }
                    if (link is WearableLinkState.Idle || link is WearableLinkState.Error) {
                        Button(onClick = { client.connect(current.address) }) { Text("Conectar") }
                    } else {
                        OutlinedButton(onClick = client::disconnect) {
                            Text(if (link is WearableLinkState.Reconnecting) "Cancelar reconexión" else "Desconectar")
                        }
                    }
                }
            }
        }
        val receiving = link as? WearableLinkState.Receiving
        if (receiving != null && state is DiscoveryState.Found) {
            WearableMovementPanel(receiving)
        } else {
            Text("Sin mediciones activas. Conecta el wearable para iniciar el monitor.")
        }
    }
}

@SuppressLint("MissingPermission")
private fun bluetoothStatus(context: Context): String = try {
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    when {
        adapter == null -> "Bluetooth: no disponible"
        adapter.isEnabled -> "Bluetooth: activado"
        else -> "Bluetooth: desactivado"
    }
} catch (_: SecurityException) {
    "Bluetooth: concede permisos para verificar el estado"
}
