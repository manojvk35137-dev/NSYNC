
package com.nsync.app

import android.os.Build
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

internal class AtvRemoteControlSession(
    private val connection: AtvRemoteControlConnection
) : Closeable {

    companion object {
        private const val FIELD_CONFIGURE = 1
        private const val FIELD_SET_ACTIVE = 2
        private const val FIELD_PING_REQUEST = 8
        private const val FIELD_ERROR = 3

        private const val REQUESTED_FEATURES =
            AtvRemoteControlMessages.FEATURE_PING or
            AtvRemoteControlMessages.FEATURE_KEY or
            AtvRemoteControlMessages.FEATURE_APP_LINK
    }

    private val running = AtomicBoolean(false)
    private val writeLock = Any()

    @Volatile
    private var active = false

    @Volatile
    private var negotiatedFeatures = 0L

    private var readerThread: Thread? = null

    fun start() {
        check(!running.get()) {
            "Session already started"
        }

        connection.connect()

        try {
            val configureMessage = readMessage()

            check(configureMessage.first == FIELD_CONFIGURE) {
                "Expected TV Configure message"
            }

            val offeredFeatures = readFeatures(configureMessage.second)

            val selectedFeatures =
                offeredFeatures and REQUESTED_FEATURES

            check(
                selectedFeatures and
                    AtvRemoteControlMessages.FEATURE_KEY != 0L
            ) {
                "TV does not support remote key control"
            }

            negotiatedFeatures = selectedFeatures

            send(
                AtvRemoteControlMessages.configure(
                    features = selectedFeatures,
                    model = Build.MODEL ?: "Android",
                    manufacturer = Build.MANUFACTURER ?: "Unknown",
                    osVersion = Build.VERSION.RELEASE ?: "Unknown"
                )
            )

            val activeMessage = readMessage()

            check(activeMessage.first == FIELD_SET_ACTIVE) {
                "Expected TV SetActive message"
            }

            send(
                AtvRemoteControlMessages.setActive(
                    selectedFeatures
                )
            )

            active = true
            running.set(true)

            readerThread = Thread(
                { readLoop() },
                "NSYNC-TV-Remote"
            ).apply {
                isDaemon = true
                start()
            }

        } catch (error: Exception) {
            close()
            throw error
        }
    }

    fun sendKey(keyCode: Int) {
        check(active && running.get()) {
            "Remote session is not active"
        }

        check(
            negotiatedFeatures and
                AtvRemoteControlMessages.FEATURE_KEY != 0L
        ) {
            "Key control is not available"
        }

        send(
            AtvRemoteControlMessages.keyPress(keyCode)
        )
    }

    fun sendKeyDown(keyCode: Int) {
        check(active && running.get()) {
            "Remote session is not active"
        }

        check(
            negotiatedFeatures and
                AtvRemoteControlMessages.FEATURE_KEY != 0L
        ) {
            "Key control is not available"
        }

        send(
            AtvRemoteControlMessages.keyDown(keyCode)
        )
    }

    fun sendKeyUp(keyCode: Int) {
        check(active && running.get()) {
            "Remote session is not active"
        }

        check(
            negotiatedFeatures and
                AtvRemoteControlMessages.FEATURE_KEY != 0L
        ) {
            "Key control is not available"
        }

        send(
            AtvRemoteControlMessages.keyUp(keyCode)
        )
    }

    // LAUNCH APP ON ANDROID TV
    fun launchApp(appLink: String) {
        check(active && running.get()) {
            "Connect to TV first"
        }

        check(
            negotiatedFeatures and
                AtvRemoteControlMessages.FEATURE_APP_LINK != 0L
        ) {
            "TV does not support app launching"
        }

        require(appLink.isNotBlank()) {
            "App link cannot be empty"
        }

        send(
            AtvRemoteControlMessages.launchApp(appLink)
        )
    }

    private fun send(message: ByteArray) {
        synchronized(writeLock) {
            check(connection.isConnected()) {
                "TV connection is closed"
            }

            connection.writeFrame(
                AtvProtoFrame.encode(message)
            )
        }
    }

    private fun readMessage(): Pair<Int, ByteArray> {
        val frame = connection.readFrame()
        val reader = AtvProtoReader(frame)

        var messageField = -1
        var payload: ByteArray? = null

        while (reader.hasNext()) {
            val field = reader.nextField() ?: break

            if (field.wireType == 2) {
                val bytes = reader.readBytes()

                if (messageField == -1) {
                    messageField = field.number
                    payload = bytes
                }
            } else {
                reader.skipField(field.wireType)
            }
        }

        check(messageField != -1 && payload != null) {
            "Invalid remote message"
        }

        return Pair(messageField, payload)
    }

    private fun readFeatures(payload: ByteArray): Long {
        val reader = AtvProtoReader(payload)

        while (reader.hasNext()) {
            val field = reader.nextField() ?: break

            if (field.number == 1 && field.wireType == 0) {
                return reader.readVarint()
            }

            reader.skipField(field.wireType)
        }

        return 0L
    }

    private fun readPingValue(payload: ByteArray): Long {
        val reader = AtvProtoReader(payload)

        while (reader.hasNext()) {
            val field = reader.nextField() ?: break

            if (field.number == 1 && field.wireType == 0) {
                return reader.readVarint()
            }

            reader.skipField(field.wireType)
        }

        return 0L
    }

    private fun readLoop() {
        try {
            while (running.get() && connection.isConnected()) {
                val message = readMessage()

                when (message.first) {
                    FIELD_PING_REQUEST -> {
                        val value = readPingValue(message.second)

                        send(
                            AtvRemoteControlMessages.pingResponse(
                                value
                            )
                        )
                    }

                    FIELD_ERROR -> {
                        throw IllegalStateException(
                            "TV reported a remote protocol error"
                        )
                    }

                    else -> {
                        // Ignore unsupported TV notifications.
                    }
                }
            }
        } catch (_: Exception) {
            active = false
            running.set(false)
            connection.close()
        }
    }

    override fun close() {
        active = false
        running.set(false)
        connection.close()

        readerThread?.interrupt()
        readerThread = null
    }
}
