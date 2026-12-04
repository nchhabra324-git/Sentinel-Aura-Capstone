package com.auraband.app.ble

import java.util.UUID

/** The fixed BLE protocol of the Aura Band firmware. Do not change these values. */
object BleConstants {
    const val DEVICE_NAME = "Aura Band"

    val SERVICE_UUID: UUID = UUID.fromString("a5b10000-7c4e-4f8e-9b1a-2d3c4e5f6a70")

    /** band -> phone: READ + NOTIFY. Text like IDLE, PENDING:FALL, ALERT:SOS, CANCELLED. */
    val STATUS_UUID: UUID = UUID.fromString("a5b10001-7c4e-4f8e-9b1a-2d3c4e5f6a70")

    /** phone -> band: WRITE. Text: ACK, CANCEL, FIND. */
    val COMMAND_UUID: UUID = UUID.fromString("a5b10002-7c4e-4f8e-9b1a-2d3c4e5f6a70")

    /** Standard "Client Characteristic Configuration Descriptor" (0x2902) used to switch notifications on. */
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val CMD_ACK = "ACK"
    const val CMD_CANCEL = "CANCEL"
    const val CMD_FIND = "FIND"
}
