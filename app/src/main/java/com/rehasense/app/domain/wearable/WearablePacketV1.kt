package com.rehasense.app.domain.wearable

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

data class WearableSample(
    val node: Int, val calibrated: Boolean, val sequence: Int, val timestampMs: Long,
    val ax: Double, val ay: Double, val az: Double,
    val gx: Double, val gy: Double, val gz: Double
)

object WearablePacketV1 {
    const val size = 20
    val dataUuid: UUID = UUID.fromString("83a6c101-9d74-4cb7-a610-7f4e2c401501")
    val cccdUuid: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    fun decode(bytes: ByteArray): WearableSample? {
        if (bytes.size != size) return null
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val flags = b.get().toInt() and 0xff
        val node = b.get().toInt() and 0xff
        if ((flags ushr 4) != 1 || (flags and 0x0e) != 0 || node == 0) return null
        return WearableSample(
            node, (flags and 1) != 0, b.short.toInt() and 0xffff,
            b.int.toLong() and 0xffffffffL,
            b.short / 1000.0, b.short / 1000.0, b.short / 1000.0,
            b.short / 100.0, b.short / 100.0, b.short / 100.0
        )
    }
}
