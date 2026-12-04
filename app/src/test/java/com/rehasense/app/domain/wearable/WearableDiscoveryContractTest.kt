package com.rehasense.app.domain.wearable

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class WearableDiscoveryContractTest {
    @Test fun modernAndroidUsesNearbyDevicePermissions() {
        assertEquals(listOf("android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT"),
            WearableDiscoveryContract.requiredPermissions(31))
        assertEquals(WearableDiscoveryContract.requiredPermissions(31), WearableDiscoveryContract.requiredPermissions(37))
    }
    @Test fun legacyAndroidUsesFineLocation() {
        for (sdk in 26..30) assertEquals(listOf("android.permission.ACCESS_FINE_LOCATION"),
            WearableDiscoveryContract.requiredPermissions(sdk))
    }
    @Test fun matchesFirmwareServiceOnly() {
        val uuid = UUID.fromString("83a6c100-9d74-4cb7-a610-7f4e2c401501")
        assertEquals(uuid, WearableDiscoveryContract.serviceUuid)
        assertTrue(WearableDiscoveryContract.matchesService(listOf(uuid)))
        assertFalse(WearableDiscoveryContract.matchesService(emptyList()))
        assertFalse(WearableDiscoveryContract.matchesService(listOf(UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb"))))
    }
    @Test fun discoveryIsTimeLimited() {
        assertEquals(10_000L, WearableDiscoveryContract.scanTimeoutMillis)
    }
}
