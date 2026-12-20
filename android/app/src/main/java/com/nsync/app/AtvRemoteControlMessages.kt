
package com.nsync.app

internal object AtvRemoteControlMessages {

    // Android key codes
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
        val result = ArrayList<Byte>()

        while ((current and -128L) != 0L) {
            result.add(
                ((current and 127L) or 128L).toByte()
            )
            current = current ushr 7
        }

        result.add(current.toByte())
        return result.toByteArray()
    }

    private fun field(
        number: Int,
        value: Long
    ): ByteArray {
        require(number > 0)

        return varint(number.toLong() shl 3) +
            varint(value)
    }

    private fun message(
        number: Int,
        payload: ByteArray
    ): ByteArray {
        require(number > 0)

        return varint(
            ((number shl 3) or 2).toLong()
        ) +
            varint(payload.size.toLong()) +
            payload
    }

    /**
     * Creates a key event payload.
     *
     * This is not yet a complete Google TV wire message.
     */
    fun keyCodePayload(
        keyCode: Int,
        isDown: Boolean
    ): ByteArray {
        require(keyCode > 0) {
            "Invalid Android key code"
        }

        val keyEvent =
            field(1, keyCode.toLong()) +
            field(2, if (isDown) 1L else 0L)

        return message(1, keyEvent)
    }

    /**
     * Creates key-down and key-up payloads.
     */
    fun keyPressPayload(
        keyCode: Int
    ): Pair<ByteArray, ByteArray> {
        return Pair(
            keyCodePayload(keyCode, true),
            keyCodePayload(keyCode, false)
        )
    }
}
