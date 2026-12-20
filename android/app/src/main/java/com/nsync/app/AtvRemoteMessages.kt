
package com.nsync.app

/**
 * Android TV / Google TV Remote Protocol v2
 * Pairing protobuf message encoder.
 */
internal object AtvRemoteMessages {

    private const val PROTOCOL_VERSION = 2L
    private const val STATUS_OK = 200L

    // PairingMessage fields
    private const val FIELD_PAIRING_REQUEST = 10
    private const val FIELD_PAIRING_OPTION = 20
    private const val FIELD_PAIRING_CONFIGURATION = 30
    private const val FIELD_CONFIGURATION_ACK = 31

    // PairingEncoding values
    private const val ENCODING_HEXADECIMAL = 3L
    private const val PIN_LENGTH = 6L

    // RoleType
    private const val ROLE_INPUT = 1L

    private const val SERVICE_NAME = "androidtvremote"

    /**
     * Wraps a pairing payload inside PairingMessage.
     */
    private fun wrap(
        fieldNumber: Int,
        payload: ByteArray
    ): ByteArray {
        val writer = AtvProtoWriter()

        writer.writeInt(1, PROTOCOL_VERSION)
        writer.writeInt(2, STATUS_OK)
        writer.writeMessage(fieldNumber, payload)

        return writer.toByteArray()
    }

    /**
     * Creates hexadecimal six-digit PIN encoding.
     */
    private fun createEncoding(): ByteArray {
        val writer = AtvProtoWriter()

        writer.writeInt(1, ENCODING_HEXADECIMAL)
        writer.writeInt(2, PIN_LENGTH)

        return writer.toByteArray()
    }

    /**
     * Initial pairing request.
     */
    fun pairingRequest(
        clientName: String = "NSYNC"
    ): ByteArray {
        require(clientName.isNotBlank()) {
            "Client name cannot be empty"
        }

        val writer = AtvProtoWriter()

        writer.writeString(1, SERVICE_NAME)
        writer.writeString(2, clientName)

        return wrap(
            FIELD_PAIRING_REQUEST,
            writer.toByteArray()
        )
    }

    /**
     * Advertises supported input encoding and preferred role.
     */
    fun pairingOption(): ByteArray {
        val writer = AtvProtoWriter()

        writer.writeMessage(1, createEncoding())
        writer.writeInt(3, ROLE_INPUT)

        return wrap(
            FIELD_PAIRING_OPTION,
            writer.toByteArray()
        )
    }

    /**
     * Selects the agreed pairing configuration.
     */
    fun pairingConfiguration(): ByteArray {
        val writer = AtvProtoWriter()

        writer.writeMessage(1, createEncoding())
        writer.writeInt(2, ROLE_INPUT)

        return wrap(
            FIELD_PAIRING_CONFIGURATION,
            writer.toByteArray()
        )
    }

    /**
     * Empty configuration acknowledgement message.
     */
    fun configurationAck(): ByteArray {
        return wrap(
            FIELD_CONFIGURATION_ACK,
            ByteArray(0)
        )
    }
}
