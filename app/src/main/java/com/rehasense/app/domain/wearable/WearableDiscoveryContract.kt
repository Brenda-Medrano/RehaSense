package com.rehasense.app.domain.wearable

import java.util.UUID

object WearableDiscoveryContract {
    val serviceUuid: UUID = UUID.fromString("83a6c100-9d74-4cb7-a610-7f4e2c401501")
    const val deviceName = "RehaSense-ESP32"
    const val scanTimeoutMillis = 10_000L

    fun requiredPermissions(sdk: Int): List<String> = if (sdk >= 31) {
        listOf("android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT")
    } else {
        listOf("android.permission.ACCESS_FINE_LOCATION")
    }

    fun matchesService(advertised: Collection<UUID>): Boolean = serviceUuid in advertised
}
