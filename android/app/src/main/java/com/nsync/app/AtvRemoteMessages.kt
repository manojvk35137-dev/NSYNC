
package com.nsync.app

internal object AtvRemoteMessages {

    private const val PROTOCOL_VERSION = 2L
    private const val STATUS_OK = 200L

    private const val FIELD_PAIRING_REQUEST = 10
    private const val FIELD_PAIRING_OPTION = 20
    private const val FIELD_PAIRING_CONFIGURATION = 30
    private const val FIELD_CONFIGURATION_ACK = 31
    private const val FIELD_PAIRING_SECRET = 40

    private const val ENCODING_HEXADECIMAL = 3L
    private const val PIN_LENGTH = 6L
    private const val ROLE_INPUT = 1L

    private const val SERVICE_NAME = "androidtvremote"

    private fun wrap(
        fieldNumber: Int,
        payload: ByteArray
    ): ByteArray {
        return AtvProtoWriter().apply {
            writeInt(1, PROTOCOL_VERSION)
            writeInt(2, STATUS_OK)
            writeMessage(fieldNumber, payload)
        }.toByteArray()
    }

    private fun createEncoding(): ByteArray {
        return AtvProtoWriter().apply {
            writeInt(1, ENCODING_HEXADECIMAL)
            writeInt(2, PIN_LENGTH)
        }.toByteArray()
    }

    fun pairingRequest(
        clientName: String = "NSYNC"
    ): ByteArray {
        require(clientName.isNotBlank())

        val payload = AtvProtoWriter().apply {
            writeString(1, SERVICE_NAME)
            writeString(2, clientName)
        }.toByteArray()

        return wrap(FIELD_PAIRING_REQUEST, payload)
    }

    fun pairingOption(): ByteArray {
        val encoding = createEncoding()

        val payload = AtvProtoWriter().apply {

            // Input encodings
            writeMessage(1, encoding)

            // Output encodings
            writeMessage(2, encoding)

            // Preferred role
            writeInt(3, ROLE_INPUT)

        }.toByteArray()

        return wrap(FIELD_PAIRING_OPTION, payload)
    }

    fun pairingConfiguration(): ByteArray {
        val payload = AtvProtoWriter().apply {
            writeMessage(1, createEncoding())
            writeInt(2, ROLE_INPUT)
        }.toByteArray()

        return wrap(FIELD_PAIRING_CONFIGURATION, payload)
    }

    fun pairingSecret(secret: ByteArray): ByteArray {
        require(secret.isNotEmpty())

        val payload = AtvProtoWriter().apply {
            writeBytes(1, secret)
        }.toByteArray()

        return wrap(FIELD_PAIRING_SECRET, payload)
    }

    fun configurationAck(): ByteArray {
        return wrap(
            FIELD_CONFIGURATION_ACK,
            ByteArray(0)
        )
    }
}
