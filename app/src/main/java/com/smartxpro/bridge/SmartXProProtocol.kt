package com.smartxpro.bridge

import java.util.UUID

object SmartXProProtocol {
    val SERVICE_UUID: UUID = UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb")
    val WRITE_CHAR_UUID: UUID = UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb")
    val NOTIFY_CHAR_UUID: UUID = UUID.fromString("0000ffe2-0000-1000-8000-00805f9b34fb")

    val BATTERY_SERVICE_UUID: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
    val BATTERY_CHAR_UUID: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")

    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val FRAME_HEADER: Byte = 0x55
    const val FRAME_LENGTH = 9

    const val CMD_ANALOG = 0x86
    const val CMD_BUTTON = 0x84

    const val CTRL_FOCUS = 0x00
    const val CTRL_ZOOM = 0x01
    const val CTRL_RECORD = 0x04

    sealed class GimbalEvent {
        data class FocusStep(val delta: Int) : GimbalEvent()
        data class ZoomState(val value: Int) : GimbalEvent()
        data object RecordClick : GimbalEvent()
        data class Unknown(val cmd: Int, val ctrl: Int, val value: Int, val rawHex: String) : GimbalEvent()
    }

    /**
     * Parses one or more concatenated 9-byte frames emitted on 0xFFE2.
     * Frame: [0x55, 0x0B, 0x04, CMD, 0x02, 0x02, CTRL, VAL_i8, CHECKSUM]
     * Checksum: sum(bytes[1..7]) & 0xFF
     */
    fun parse(data: ByteArray): List<GimbalEvent> {
        val events = mutableListOf<GimbalEvent>()
        var i = 0
        while (i + FRAME_LENGTH <= data.size) {
            if (data[i] != FRAME_HEADER) {
                i++
                continue
            }
            var sum = 0
            for (k in 1 until FRAME_LENGTH - 1) {
                sum += data[i + k].toInt() and 0xFF
            }
            val expectedChecksum = sum and 0xFF
            val actualChecksum = data[i + FRAME_LENGTH - 1].toInt() and 0xFF
            if (expectedChecksum != actualChecksum) {
                i++
                continue
            }

            val cmd = data[i + 3].toInt() and 0xFF
            val ctrl = data[i + 6].toInt() and 0xFF
            val signedVal = data[i + 7].toInt() // Byte.toInt() sign-extends int8 (-128..127)

            val event = when {
                cmd == CMD_ANALOG && ctrl == CTRL_FOCUS -> GimbalEvent.FocusStep(signedVal)
                cmd == CMD_ANALOG && ctrl == CTRL_ZOOM -> GimbalEvent.ZoomState(signedVal)
                cmd == CMD_BUTTON && ctrl == CTRL_RECORD && signedVal == 1 -> GimbalEvent.RecordClick
                else -> GimbalEvent.Unknown(
                    cmd = cmd,
                    ctrl = ctrl,
                    value = signedVal,
                    rawHex = data.copyOfRange(i, i + FRAME_LENGTH).toHexString()
                )
            }
            events.add(event)
            i += FRAME_LENGTH
        }
        return events
    }

    fun ByteArray.toHexString(): String = joinToString(" ") { "%02X".format(it) }
}
