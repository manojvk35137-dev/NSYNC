
package com.nsync.app

/**
 * Android TV Remote v2 pairing message builders.
 * Uses the existing AtvProtoWriter.
 */
internal object AtvRemoteMessages {

    private const val PROTOCOL_VERSION = 2L
    private const val STATUS_OK = 200L

    private const val FIELD_PAIRING_REQUEST = 10
    private const val FIELD_PAIRING_OPTION = 20
    private const val FIELD_PAIRING_CONFIGURATION = 30
    private const val FIELD_CONFIGURATION_ACK = 31

    private fun outerMessage(
        field: Int,
        payload: ByteArray
    ): ByteArray {
        val writer = AtvProtoWriter()
        writer.writeInt(1, PROTOCOL_VERSION)
        writer.writeInt(2, STATUS_OK)
        writer.writeMessage(field, payload)
        return writer.toByteArray()
    }

    private fun encoding(): ByteArray {
        val writer = AtvProtoWriter()
        writer.writeInt(1, 2L) // Numeric encoding
        writer.writeInt(2, 6L) // Six-digit PIN
        return writer.toByteArray()
    }

    fun pairingRequest(
        clientName: String = "NSYNC"
    ): ByteArray {
        val request = AtvProtoWriter()
        request.writeString(1, "androidtvremote")
        request.writeString(2, clientName)

        return outerMessage(
            FIELD_PAIRING_REQUEST,
            request.toByteArray()
        )
    }

    fun pairingOption(): ByteArray {
        val option = AtvProtoWriter()
        val numericEncoding = encoding()

        option.writeMessage(1, numericEncoding)
        option.writeMessage(2, numericEncoding)
        option.writeInt(3, 1L) // Client role: INPUT

        return outerMessage(
            FIELD_PAIRING_OPTION,
            option.toByteArray()
        )
    }

    fun pairingConfiguration(
        encodingType: Long = 2L,
        symbolLength: Long = 6L
    ): ByteArray {
        val selectedEncoding = AtvProtoWriter()
        selectedEncoding.writeInt(1, encodingType)
        selectedEncoding.writeInt(2, symbolLength)

        val configuration = AtvProtoWriter()
        configuration.writeMessage(
            1,
            selectedEncoding.toByteArray()
        )
        configuration.writeInt(2, 1L)

        return outerMessage(
            FIELD_PAIRING_CONFIGURATION,
            configuration.toByteArray()
        )
    }

    fun configurationAck(): ByteArray {
        return outerMessage(
            FIELD_CONFIGURATION_ACK,
            ByteArray(0)
        )
    }
}
