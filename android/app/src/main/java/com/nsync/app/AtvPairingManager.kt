
package com.nsync.app

import java.io.Closeable

/**
 * Transport adapter contract.
 *
 * writeFrame() must send one complete length-prefixed protobuf frame.
 * readFrame() must return one decoded protobuf message.
 *
 * The TLS implementation will be connected separately.
 */
internal interface AtvPairingTransport : Closeable {
    fun writeFrame(frame: ByteArray)
    fun readFrame(): ByteArray
}

internal sealed class AtvPairingState {
    data object Idle : AtvPairingState()
    data object Connecting : AtvPairingState()
    data object WaitingForRequestAck : AtvPairingState()
    data object WaitingForConfiguration : AtvPairingState()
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
        val status: Long?,
        val messageType: Int?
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

            val requestAck = receive()

            require(requestAck.status == 200L) {
                "TV rejected pairing request"
            }

            require(requestAck.messageType == 11) {
                "Expected PairingRequestAck from TV"
            }

            send(AtvRemoteMessages.pairingOption())

            state = AtvPairingState.WaitingForConfiguration

            val configuration = receive()

            require(configuration.status == 200L) {
                "TV rejected pairing configuration"
            }

            require(configuration.messageType == 30) {
                "Expected PairingConfiguration from TV"
            }

            send(AtvRemoteMessages.configurationAck())

            state = AtvPairingState.AwaitingPin
            state

        } catch (error: Exception) {
            state = AtvPairingState.Failed(
                error.message ?: "Pairing protocol error"
            )
            state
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

        var status: Long? = null
        var messageType: Int? = null

        while (reader.hasNext()) {
            val field = reader.nextField() ?: break

            when (field.number) {
                1, 2 -> {
                    require(field.wireType == 0) {
                        "Invalid pairing response field"
                    }

                    val value = reader.readVarint()

                    if (field.number == 2) {
                        status = value
                    }
                }

                11, 20, 30, 31, 40, 41 -> {
                    require(field.wireType == 2) {
                        "Invalid pairing message type"
                    }

                    reader.readBytes()
                    messageType = field.number
                }

                else -> reader.skipField(field.wireType)
            }
        }

        return PairingResponse(
            status = status,
            messageType = messageType
        )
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
