
package com.nsync.app

internal object AtvRemoteControlMessages {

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

    private const val FIELD_CONFIGURE = 1
    private const val FIELD_SET_ACTIVE = 2
    private const val FIELD_PING_RESPONSE = 9
    private const val FIELD_KEY_INJECT = 10

    // App launch request in RemoteMessage
    private const val FIELD_APP_LINK_LAUNCH_REQUEST = 90

    const val FEATURE_PING = 1L
    const val FEATURE_KEY = 2L
    const val FEATURE_IME = 4L
    const val FEATURE_POWER = 32L
    const val FEATURE_VOLUME = 64L

    // Android TV Remote Protocol v2 APP_LINK feature
    const val FEATURE_APP_LINK = 512L

    const val DIRECTION_START_LONG = 1
    const val DIRECTION_END_LONG = 2
    const val DIRECTION_SHORT = 3

    private fun remoteMessage(
        fieldNumber: Int,
        payload: ByteArray
    ): ByteArray {
        return AtvProtoWriter().apply {
            writeMessage(fieldNumber, payload)
        }.toByteArray()
    }

    fun configure(
        features: Long,
        model: String,
        manufacturer: String,
        osVersion: String,
        appName: String = "NSYNC",
        appVersion: String = "1.0"
    ): ByteArray {

        val deviceInfo = AtvProtoWriter().apply {
            writeString(1, model)
            writeString(2, manufacturer)
            writeInt(3, 1L)
            writeString(4, osVersion)
            writeString(5, appName)
            writeString(6, appVersion)
        }.toByteArray()

        val payload = AtvProtoWriter().apply {
            writeInt(1, features)
            writeMessage(2, deviceInfo)
        }.toByteArray()

        return remoteMessage(FIELD_CONFIGURE, payload)
    }

    fun setActive(features: Long): ByteArray {
        val payload = AtvProtoWriter().apply {
            writeInt(1, features)
        }.toByteArray()

        return remoteMessage(FIELD_SET_ACTIVE, payload)
    }

    fun pingResponse(value: Long): ByteArray {
        val payload = AtvProtoWriter().apply {
            writeInt(1, value)
        }.toByteArray()

        return remoteMessage(FIELD_PING_RESPONSE, payload)
    }

    fun keyEvent(
        keyCode: Int,
        direction: Int
    ): ByteArray {
        require(keyCode > 0) {
            "Invalid Android key code"
        }

        require(direction in 1..3) {
            "Invalid key direction"
        }

        val payload = AtvProtoWriter().apply {
            writeInt(1, keyCode.toLong())
            writeInt(2, direction.toLong())
        }.toByteArray()

        return remoteMessage(FIELD_KEY_INJECT, payload)
    }

    fun keyPress(keyCode: Int): ByteArray {
        return keyEvent(keyCode, DIRECTION_SHORT)
    }

    fun keyDown(keyCode: Int): ByteArray {
        return keyEvent(keyCode, DIRECTION_START_LONG)
    }

    fun keyUp(keyCode: Int): ByteArray {
        return keyEvent(keyCode, DIRECTION_END_LONG)
    }

    /**
     * Ask Android TV to launch an app using its app link/package ID.
     */
    fun launchApp(appLink: String): ByteArray {
        require(appLink.isNotBlank()) {
            "App link cannot be empty"
        }

        val payload = AtvProtoWriter().apply {
            writeString(1, appLink)
        }.toByteArray()

        return remoteMessage(
            FIELD_APP_LINK_LAUNCH_REQUEST,
            payload
        )
    }
}
