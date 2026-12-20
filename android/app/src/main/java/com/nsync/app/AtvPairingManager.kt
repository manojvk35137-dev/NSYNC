
package com.nsync.app

import java.io.Closeable

internal interface AtvPairingTransport : Closeable {
    fun writeFrame(frame: ByteArray)
    fun readFrame(): ByteArray
}

internal sealed class AtvPairingState {
    data object Idle : AtvPairingState()
    data object Connecting : AtvPairingState()
    data object WaitingForRequestAck : AtvPairingState()
    data object WaitingForOption : AtvPairingState()
    data object WaitingForConfigurationAck : AtvPairingState()
    data object AwaitingPin : AtvPairingState()
    data class Failed(val reason: String) : AtvPairingState()
}

internal class AtvPairingManager(
    private val transport: AtvPairingTransport
) : Closeable {

    @Volatile
    var state: AtvPairingState = AtvPairingState.Idle
        private set

    private data class PairingResponse(
        val version: Long?,
        val status: Long?,
        val messageType: Int?,
        val supportsHexSix: Boolean
    )

    @Synchronized
    fun start(clientName: String = "NSYNC"): AtvPairingState {
        check(state is AtvPairingState.Idle) {
            "Pairing has already started"
        }

        return try {
            state = AtvPairingState.Connecting

            send(AtvRemoteMessages.pairingRequest(clientName))

            state = AtvPairingState.WaitingForRequestAck

            val ack = receive()

            validate(ack, 11, "PairingRequestAck")

            send(AtvRemoteMessages.pairingOption())

            state = AtvPairingState.WaitingForOption

            val option = receive()

            validate(option, 20, "PairingOption")

            require(option.supportsHexSix) {
                "TV does not advertise HEX six-digit output encoding"
            }

            send(AtvRemoteMessages.pairingConfiguration())

            state = AtvPairingState.WaitingForConfigurationAck

            val configurationAck = receive()

            validate(
                configurationAck,
                31,
                "PairingConfigurationAck"
            )

            state = AtvPairingState.AwaitingPin
            state

        } catch (error: Exception) {
            state = AtvPairingState.Failed(
                error.message ?: "Pairing failed"
            )
            state
        }
    }

    private fun validate(
        response: PairingResponse,
        expectedType: Int,
        name: String
    ) {
        require(response.version == 2L) {
            "Unsupported pairing protocol version"
        }

        require(response.status == 200L) {
            "TV returned an unsuccessful status"
        }

        require(response.messageType == expectedType) {
            "Expected $name from TV"
        }
    }

    private fun send(message: ByteArray) {
        transport.writeFrame(
            AtvProtoFrame.encode(message)
        )
    }

    private fun receive(): PairingResponse {
        val message = transport.readFrame()
        val reader = AtvProtoReader(message)

        var version: Long? = null
        var status: Long? = null
        var messageType: Int? = null
        var supportsHexSix = false

        while (reader.hasNext()) {
            val field = reader.nextField() ?: break

            when (field.number) {
                1, 2 -> {
                    require(field.wireType == 0) {
                        "Invalid pairing header"
                    }

                    val value = reader.readVarint()

                    if (field.number == 1) {
                        version = value
                    } else {
                        status = value
                    }
                }

                11, 20, 30, 31, 40, 41 -> {
                    require(field.wireType == 2) {
                        "Invalid pairing message"
                    }

                    val payload = reader.readBytes()
                    messageType = field.number

                    if (field.number == 20) {
                        supportsHexSix =
                            hasHexSixOutputEncoding(payload)
                    }
                }

                else -> reader.skipField(field.wireType)
            }
        }

        return PairingResponse(
            version = version,
            status = status,
            messageType = messageType,
            supportsHexSix = supportsHexSix
        )
    }

    private fun hasHexSixOutputEncoding(
        payload: ByteArray
    ): Boolean {
        val reader = AtvProtoReader(payload)

        while (reader.hasNext()) {
            val field = reader.nextField() ?: break

            when (field.number) {
                2 -> {
                    require(field.wireType == 2) {
                        "Invalid output encoding"
                    }

                    val encoding = AtvProtoReader(
                        reader.readBytes()
                    )

                    var type: Long? = null
                    var length: Long? = null

                    while (encoding.hasNext()) {
                        val item = encoding.nextField() ?: break

                        when (item.number) {
                            1 -> {
                                require(item.wireType == 0)
                                type = encoding.readVarint()
                            }

                            2 -> {
                                require(item.wireType == 0)
                                length = encoding.readVarint()
                            }

                            else -> encoding.skipField(item.wireType)
                        }
                    }

                    if (type == 3L && length == 6L) {
                        return true
                    }
                }

                else -> reader.skipField(field.wireType)
            }
        }

        return false
    }

    @Synchronized
    override fun close() {
        try {
            transport.close()
        } finally {
            state = AtvPairingState.Idle
        }
    }
}
