package com.rehasense.app.data.wearable

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.rehasense.app.domain.fusion.FusionSources
import com.rehasense.app.domain.fusion.ImuSourceToken
import com.rehasense.app.domain.wearable.WearableDiscoveryContract
import com.rehasense.app.domain.wearable.WearablePacketV1
import com.rehasense.app.domain.wearable.WearableSample
import com.rehasense.app.domain.wearable.WearableHistory
import com.rehasense.app.domain.wearable.WearableHistoryPoint
import com.rehasense.app.domain.wearable.WearableStreamQuality
import com.rehasense.app.domain.wearable.WearableQualitySnapshot
import com.rehasense.app.domain.wearable.WearableRetryPolicy

sealed interface WearableLinkState {
    data object Idle : WearableLinkState
    data object Connecting : WearableLinkState
    data object Discovering : WearableLinkState
    data object Subscribing : WearableLinkState
    data object WaitingForData : WearableLinkState
    data class Receiving(
        val sample: WearableSample, val received: Long, val invalid: Long,
        val history: List<WearableHistoryPoint>, val updatedAtEpochMs: Long,
        val quality: WearableQualitySnapshot
    ) : WearableLinkState
    data class Reconnecting(val attempt: Int, val delayMs: Long, val reason: String) : WearableLinkState
    data class Error(val message: String) : WearableLinkState
}

/** One foreground GATT session. Public methods and state changes run on the main thread. */
@SuppressLint("MissingPermission")
class WearableGattClient(context: Context, private val onState: (WearableLinkState) -> Unit) {
    private var fusionSources: FusionSources? = null
    private var fusionToken: ImuSourceToken? = null

    /** Optional source for a rehabilitation session; existing monitor constructor is unchanged. */
    constructor(context: Context, fusionSources: FusionSources, onState: (WearableLinkState) -> Unit) : this(context, onState) {
        this.fusionSources = fusionSources
    }
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var current: BluetoothGatt? = null
    private var state: WearableLinkState = WearableLinkState.Idle
    private var timer: Runnable? = null
    private var received = 0L
    private var invalid = 0L
    private var lastUi = 0L
    private var lastValid = 0L
    private val history = WearableHistory()
    private val quality = WearableStreamQuality()
    private val retries = WearableRetryPolicy()
    private var targetAddress: String? = null
    private var retryTask: Runnable? = null

    private fun publish(value: WearableLinkState) { state = value; onState(value) }
    private fun clearTimer() { timer?.let { handler.removeCallbacks(it) }; timer = null }
    private fun timeout(ms: Long, message: String) {
        clearTimer()
        val session = current
        val task = Runnable { if (current != null && current === session) fail(message, retryable = true) }
        timer = task; handler.postDelayed(task, ms)
    }
    private fun release() {
        fusionToken?.let { fusionSources?.endImu(it) }
        fusionToken = null
        clearTimer()
        history.clear()
        val old = current
        current = null
        try { old?.disconnect() } catch (_: RuntimeException) { }
        try { old?.close() } catch (_: RuntimeException) { }
    }
    private fun cancelRetry() { retryTask?.let { handler.removeCallbacks(it) }; retryTask = null }
    fun disconnect() {
        cancelRetry(); targetAddress = null; retries.reset(); release()
        publish(WearableLinkState.Idle)
    }
    private fun fail(message: String, retryable: Boolean = false) {
        release(); cancelRetry()
        val address = targetAddress
        val next = if (retryable && address != null) retries.next() else null
        if (next == null || address == null) {
            targetAddress = null
            publish(WearableLinkState.Error(message))
            return
        }
        val task = Runnable {
            retryTask = null
            if (targetAddress == address && state is WearableLinkState.Reconnecting) open(address)
        }
        retryTask = task
        publish(WearableLinkState.Reconnecting(next.attempt, next.delayMs, message))
        if (retryTask === task) handler.postDelayed(task, next.delayMs)
    }

    fun connect(address: String) {
        // A session explicitly using only the camera must not open a BLE connection.
        if (fusionSources?.imuRequested == false) { disconnect(); return }
        cancelRetry(); retries.reset(); targetAddress = address
        open(address)
    }
    private fun open(address: String) {
        release(); quality.reset(); retries.newConnection()
        received = 0; invalid = 0; lastUi = 0; lastValid = 0
        publish(WearableLinkState.Connecting)
        try {
            val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter == null || !adapter.isEnabled) { fail("Activa Bluetooth y vuelve a intentar"); return }
            val device = adapter.getRemoteDevice(address)
            current = device.connectGatt(app, false, callback, BluetoothDevice.TRANSPORT_LE)
            if (current == null) { fail("No se pudo abrir GATT", retryable = true); return }
            timeout(15_000, "Tiempo de conexión agotado")
        } catch (_: SecurityException) { fail("Permiso Bluetooth no disponible") }
        catch (e: RuntimeException) { fail(e.message ?: "No se pudo conectar") }
    }

    private fun dispatch(gatt: BluetoothGatt, action: () -> Unit) {
        handler.post {
            if (current !== gatt) return@post
            try { action() }
            catch (_: SecurityException) { fail("Permiso Bluetooth no disponible") }
            catch (e: RuntimeException) { fail(e.message ?: "Error GATT") }
        }
    }
    private fun watchStream() {
        clearTimer()
        val session = current
        val task = object : Runnable {
            override fun run() {
                if (current == null || current !== session) return
                if (SystemClock.elapsedRealtime() - lastValid >= 5_000) {
                    fail("Sin muestras válidas durante 5 segundos", retryable = true)
                } else handler.postDelayed(this, 1_000)
            }
        }
        timer = task; handler.postDelayed(task, 1_000)
    }
    private fun receive(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, bytes: ByteArray) {
        if (characteristic.uuid != WearablePacketV1.dataUuid ||
            characteristic.service?.uuid != WearableDiscoveryContract.serviceUuid) return
        // Capture host ingress before queueing on main; this is not ESP32 capture time.
        val arrival = SystemClock.elapsedRealtime()
        dispatch(gatt) {
            if (state !is WearableLinkState.WaitingForData && state !is WearableLinkState.Receiving) return@dispatch
            val sample = WearablePacketV1.decode(bytes)
            if (sample == null) {
                invalid++
                fusionToken?.let { fusionSources?.markImuInvalid(it, arrival) }
                return@dispatch
            }
            val now = SystemClock.elapsedRealtime()
            if (!quality.accept(sample, now)) return@dispatch
            received++
            retries.onAccepted(now)
            lastValid = now
            history.add(sample, now)
            // Forward every accepted packet, not only the 100 ms UI snapshots.
            fusionToken?.let { fusionSources?.acceptImu(it, sample, arrival) }
            if (state is WearableLinkState.WaitingForData) watchStream()
            if (state is WearableLinkState.WaitingForData || now - lastUi >= 100) {
                lastUi = now
                publish(WearableLinkState.Receiving(sample, received, invalid, history.snapshot(), System.currentTimeMillis(), quality.snapshot()))
            }
        }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) = dispatch(gatt) {
            if (status != BluetoothGatt.GATT_SUCCESS) { fail("Error de conexión GATT: $status", retryable = true); return@dispatch }
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    if (state !is WearableLinkState.Connecting) return@dispatch
                    publish(WearableLinkState.Discovering)
                    timeout(10_000, "No se descubrieron los servicios BLE")
                    if (!gatt.discoverServices()) fail("No se pudo iniciar el descubrimiento GATT")
                }
                BluetoothProfile.STATE_DISCONNECTED -> fail("Wearable desconectado", retryable = true)
            }
        }
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = dispatch(gatt) {
            if (state !is WearableLinkState.Discovering) return@dispatch
            if (status != BluetoothGatt.GATT_SUCCESS) { fail("Error al descubrir servicios: $status"); return@dispatch }
            val characteristic = gatt.getService(WearableDiscoveryContract.serviceUuid)
                ?.getCharacteristic(WearablePacketV1.dataUuid)
            if (characteristic == null || (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) == 0) {
                fail("Característica de movimiento no disponible"); return@dispatch
            }
            val descriptor = characteristic.getDescriptor(WearablePacketV1.cccdUuid)
            if (descriptor == null) { fail("Descriptor de notificaciones no disponible"); return@dispatch }
            if (!gatt.setCharacteristicNotification(characteristic, true)) { fail("No se pudo habilitar NOTIFY"); return@dispatch }
            publish(WearableLinkState.Subscribing)
            timeout(10_000, "Tiempo de suscripción agotado")
            val value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            val started = if (Build.VERSION.SDK_INT >= 33) {
                gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                val ok = descriptor.setValue(value) && gatt.writeDescriptor(descriptor)
                ok
            }
            if (!started) fail("No se pudo escribir el descriptor CCCD")
        }
        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) = dispatch(gatt) {
            if (state !is WearableLinkState.Subscribing || descriptor.uuid != WearablePacketV1.cccdUuid ||
                descriptor.characteristic.uuid != WearablePacketV1.dataUuid) return@dispatch
            if (status != BluetoothGatt.GATT_SUCCESS) { fail("Error al suscribirse: $status"); return@dispatch }
            fusionToken = targetAddress?.let { fusionSources?.beginImu(it) }
            publish(WearableLinkState.WaitingForData)
            timeout(20_000, "No llegaron muestras válidas. Comprueba la calibración del ESP32.")
        }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            receive(gatt, characteristic, value.copyOf())
        }
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) characteristic.value?.let { receive(gatt, characteristic, it.copyOf()) }
        }
    }
}
