package com.rehasense.app.data.wearable

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.rehasense.app.domain.wearable.WearableDiscoveryContract as Contract

sealed interface DiscoveryState {
    data object Idle : DiscoveryState
    data object Scanning : DiscoveryState
    data object MissingPermissions : DiscoveryState
    data object BluetoothOff : DiscoveryState
    data object LocationOff : DiscoveryState
    data object Unsupported : DiscoveryState
    data object NotFound : DiscoveryState
    data class Found(val name: String, val address: String, val rssi: Int) : DiscoveryState
    data class Error(val message: String) : DiscoveryState
}

/** Foreground, single-shot scan. All public methods must run on the main thread. */
class WearableScanner(context: Context, private val onState: (DiscoveryState) -> Unit) {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var scanner: BluetoothLeScanner? = null
    private var active: ScanCallback? = null
    private var timeout: Runnable? = null

    fun missingPermissions(): List<String> = Contract.requiredPermissions(Build.VERSION.SDK_INT)
        .filter { ContextCompat.checkSelfPermission(app, it) != PackageManager.PERMISSION_GRANTED }

    @SuppressLint("MissingPermission")
    fun start() {
        if (active != null) return
        if (!app.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
            onState(DiscoveryState.Unsupported); return
        }
        if (missingPermissions().isNotEmpty()) {
            onState(DiscoveryState.MissingPermissions); return
        }
        try {
            val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter == null) { onState(DiscoveryState.Unsupported); return }
            if (!adapter.isEnabled) { onState(DiscoveryState.BluetoothOff); return }
            if (Build.VERSION.SDK_INT <= 30) {
                val lm = app.getSystemService(LocationManager::class.java)
                val enabled = if (Build.VERSION.SDK_INT >= 28) lm?.isLocationEnabled == true
                    else lm?.let { it.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                        it.isProviderEnabled(LocationManager.NETWORK_PROVIDER) } == true
                if (!enabled) { onState(DiscoveryState.LocationOff); return }
            }
            val le = adapter.bluetoothLeScanner
            if (le == null) { onState(DiscoveryState.Error("Escáner BLE no disponible")); return }
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    handler.post {
                        if (active !== this) return@post
                        val uuids = result.scanRecord?.serviceUuids.orEmpty().map { it.uuid }
                        if (!Contract.matchesService(uuids)) return@post
                        try {
                            val found = DiscoveryState.Found(result.scanRecord?.deviceName ?: Contract.deviceName,
                                result.device.address, result.rssi)
                            stopInternal()
                            onState(found)
                        } catch (_: SecurityException) {
                            stopInternal(); onState(DiscoveryState.MissingPermissions)
                        }
                    }
                }
                override fun onScanFailed(errorCode: Int) {
                    handler.post {
                        if (active !== this) return@post
                        stopInternal()
                        onState(DiscoveryState.Error("Error de búsqueda BLE: $errorCode"))
                    }
                }
            }
            active = callback
            scanner = le
            val task = Runnable {
                if (active === callback) { stopInternal(); onState(DiscoveryState.NotFound) }
            }
            timeout = task
            onState(DiscoveryState.Scanning)
            val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(Contract.serviceUuid)).build()
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            le.startScan(listOf(filter), settings, callback)
            handler.postDelayed(task, Contract.scanTimeoutMillis)
        } catch (_: SecurityException) {
            stopInternal(); onState(DiscoveryState.MissingPermissions)
        } catch (e: RuntimeException) {
            stopInternal(); onState(DiscoveryState.Error(e.message ?: "No se pudo iniciar BLE"))
        }
    }

    fun stop() {
        val wasScanning = active != null
        stopInternal()
        if (wasScanning) onState(DiscoveryState.Idle)
    }

    @SuppressLint("MissingPermission")
    private fun stopInternal() {
        timeout?.let { handler.removeCallbacks(it) }
        timeout = null
        val callback = active
        active = null
        val le = scanner
        scanner = null
        if (callback != null) {
            try { le?.stopScan(callback) } catch (_: SecurityException) { }
            catch (_: IllegalStateException) { }
        }
    }
}
