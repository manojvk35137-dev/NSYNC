
package com.nsync.app

internal object AtvRemoteMessages {

    private const val VERSION = 2L
    private const val STATUS_OK = 200L

    private const val PAIRING_REQUEST = 10
    private const val PAIRING_OPTION = 20
    private const val PAIRING_CONFIGURATION = 30
    private const val CONFIGURATION_ACK = 31

    private const val HEXADECIMAL = 3L
    private const val SIX_DIGITS = 6L
    private const val INPUT_ROLE = 1L

    private fun wrap(field: Int, payload: ByteArray): ByteArray {
        val writer = AtvProtoWriter()
        writer.writeInt(1, VERSION)
        writer.writeInt(2, STATUS_OK)
        writer.writeMessage(field, payload)
        return writer.toByteArray()
    }

    private fun encoding(): ByteArray {
        val writer = AtvProtoWriter()
        writer.writeInt(1, HEXADECIMAL)
        writer.writeInt(2, SIX_DIGITS)
        return writer.toByteArray()
    }

    fun pairingRequest(clientName: String = "NSYNC"): ByteArray {
        val writer = AtvProtoWriter()
        writer.writeString(1, "androidtvremote")
        writer.writeString(2, clientName)
        return wrap(PAIRING_REQUEST, writer.toByteArray())
    }

    fun pairingOption(): ByteArray {
        val writer = AtvProtoWriter()
        writer.writeMessage(1, encoding())
        writer.writeInt(3, INPUT_ROLE)
        return wrap(PAIRING_OPTION, writer.toByteArray())
    }

    fun pairingConfiguration(): ByteArray {
        val writer = AtvProtoWriter()
        writer.writeMessage(1, encoding())
        writer.writeInt(2, INPUT_ROLE)
        return wrap(PAIRING_CONFIGURATION, writer.toByteArray())
    }

    fun configurationAck(): ByteArray {
        return wrap(CONFIGURATION_ACK, ByteArray(0))
    }
}
