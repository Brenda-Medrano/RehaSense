package com.rehasense.app.domain.wearable

import org.junit.Assert.*
import org.junit.Test

class WearablePacketV1Test {
    private fun vector() = "1101341204030201D2043CF652262EFB3800B2FF"
        .chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun firmwareReferenceVector() {
        val p = WearablePacketV1.decode(vector())!!
        assertEquals(1, p.node)
        assertTrue(p.calibrated)
        assertEquals(4660, p.sequence)
        assertEquals(16909060L, p.timestampMs)
        assertEquals(1.234, p.ax, 0.000001)
        assertEquals(-2.5, p.ay, 0.000001)
        assertEquals(9.81, p.az, 0.000001)
        assertEquals(-12.34, p.gx, 0.000001)
        assertEquals(0.56, p.gy, 0.000001)
        assertEquals(-0.78, p.gz, 0.000001)
    }

    @Test fun rejectsWrongLengths() {
        assertNull(WearablePacketV1.decode(vector().copyOf(19)))
        assertNull(WearablePacketV1.decode(vector().copyOf(21)))
    }
    @Test fun rejectsUnknownVersion() {
        assertNull(WearablePacketV1.decode(vector().apply { this[0] = 0x21 }))
    }
    @Test fun rejectsReservedFlags() {
        assertNull(WearablePacketV1.decode(vector().apply { this[0] = 0x13 }))
    }
    @Test fun rejectsZeroNode() {
        assertNull(WearablePacketV1.decode(vector().apply { this[1] = 0 }))
    }
    @Test fun acceptsUncalibratedFlag() {
        assertFalse(WearablePacketV1.decode(vector().apply { this[0] = 0x10 })!!.calibrated)
    }
    @Test fun unsignedFieldsAndSignedLimits() {
        val p = WearablePacketV1.decode(vector().apply {
            for (i in 2..7) this[i] = 0xff.toByte()
            this[8] = 0; this[9] = 0x80.toByte()
            this[14] = 0xff.toByte(); this[15] = 0x7f
        })!!
        assertEquals(65535, p.sequence)
        assertEquals(4294967295L, p.timestampMs)
        assertEquals(-32.768, p.ax, 0.000001)
        assertEquals(327.67, p.gx, 0.000001)
    }
}
