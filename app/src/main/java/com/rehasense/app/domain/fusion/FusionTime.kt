package com.rehasense.app.domain.fusion

/** The same millisecond value in different clock domains does not imply the same instant. */
enum class FusionClock {
    CAMERA_CAPTURE, WEARABLE_DEVICE_UINT32, ANDROID_ELAPSED_REALTIME
}

/** Raw time and its origin; intentionally not Comparable. No clock alignment is performed here.
 * Camera capture time is not assumed to use Android elapsed realtime.
 * Wearable V1 time is a raw uint32 field; its clock origin must be confirmed before alignment.
 */
data class FusionTimestamp(val milliseconds: Long, val clock: FusionClock) {
    init {
        require(milliseconds >= 0) { "Timestamp must be non-negative" }
        if (clock == FusionClock.WEARABLE_DEVICE_UINT32) {
            require(milliseconds <= 0xffff_ffffL) { "V1 timestamp must fit uint32" }
        }
    }
}

/** Temporal compatibility is evaluated separately from each source's own quality. */
enum class TemporalAlignment { NOT_APPLICABLE, NOT_EVALUATED, SYNCHRONIZED, UNSYNCHRONIZED }
