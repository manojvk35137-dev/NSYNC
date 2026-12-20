
package com.nsync.app

/**
 * Google TV / Android TV Remote Control message definitions.
 *
 * Uses the protobuf-style message envelope used by the
 * Android TV Remote Service protocol.
 */
internal object AtvRemoteControlMessages {

    private const val VERSION = 2L
    private const val STATUS_OK = 200L

    // Remote key codes
    const val KEYCODE_HOME = 3
    const val KEYCODE_BACK = 4
    const val KEYCODE_DPAD_UP = 19
    const val KEYCODE_DPAD_DOWN = 20
    const val KEYCODE_DPAD_LEFT = 21
    const val KEYCODE_DPAD_RIGHT = 22
    const val KEYCODE_DPAD_CENTER = 23
    const val KEYCODE_VOLUME_UP = 24
    const val KEYCODE_VOLUME_DOWN = 25
    const val KEYCODE_POWER = 26
    const val KEYCODE_MEDIA_PLAY_PAUSE = 85
    const val KEYCODE_MEDIA_STOP = 86
    const val KEYCODE_MEDIA_NEXT = 87
    const val KEYCODE_MEDIA_PREVIOUS = 88
    const val KEYCODE_MUTE = 164

    private fun varint(value: Long): ByteArray {
        var current = value
        val output = ArrayList<Byte>()

        while (current and -128L != 0L) {
            output.add(((current and 127L) or 128L).toByte())
            current = current ushr 7
        }

        output.add(current.toByte())
        return output.toByteArray()
    }

    private fun field(number: Int, value: Long): ByteArray {
        return varint((number shl 3).toLong()) + varint(value)
    }

    private fun message(number: Int, payload: ByteArray): ByteArray {
        return varint(((number shl 3) or 2).toLong()) +
            varint(payload.size.toLong()) +
            payload
    }

    private fun envelope(payload: ByteArray): ByteArray {
        return field(1, VERSION) +
            field(2, STATUS_OK) +
            payload
    }

    /**
     * Build a key event payload.
     *
     * This is the key-code data only; the remote session layer
     * must wrap it in the correct protocol message type.
     */
    fun keyCodePayload(keyCode: Int, isDown: Boolean): ByteArray {
        require(keyCode > 0) { "Invalid Android key code" }

        val keyEvent = field(1, keyCode.toLong()) +
            field(2, if (isDown) 1L else 0L)

        return message(1, keyEvent)
    }

    /**
     * Complete envelope helper for a protocol message type.
     * The caller must supply a verified message field number.
     */
    fun buildMessage(
        messageFieldNumber: Int,
        payload: ByteArray
    ): ByteArray {
        require(messageFieldNumber > 0)
        return envelope(message(messageFieldNumber, payload))
    }
}
