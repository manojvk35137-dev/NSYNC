
package com.nsync.app

import android.content.Context
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

internal class AtvTlsConnection(
    context: Context,
    private val host: String,
    private val port: Int
) : AtvPairingTransport {

    private var socket: SSLSocket? = null
    private var input: DataInputStream? = null
    private var output: DataOutputStream? = null

    private val identity = AtvCertificate(context).loadOrCreate()

    @Synchronized
    fun connect() {
        check(socket == null) {
            "Connection already open"
        }

        require(host.isNotBlank()) {
            "TV address is missing"
        }

        require(port in 1..65535) {
            "Invalid TV port"
        }

        val keyStore = KeyStore.getInstance("PKCS12")
        keyStore.load(null, null)

        keyStore.setKeyEntry(
            "nsync-client",
            identity.keyPair.private,
            CharArray(0),
            arrayOf(identity.certificate)
        )

        val keyManagerFactory = KeyManagerFactory.getInstance(
            KeyManagerFactory.getDefaultAlgorithm()
        )

        keyManagerFactory.init(keyStore, CharArray(0))

        val sslContext = SSLContext.getInstance("TLS")

        sslContext.init(
            keyManagerFactory.keyManagers,
            null,
            java.security.SecureRandom()
        )

        val sslSocket = sslContext.socketFactory
            .createSocket() as SSLSocket

        try {
            sslSocket.connect(
                InetSocketAddress(host, port),
                5000
            )

            sslSocket.soTimeout = 10000
            sslSocket.startHandshake()

            input = DataInputStream(sslSocket.inputStream)
            output = DataOutputStream(sslSocket.outputStream)

            socket = sslSocket

        } catch (error: Exception) {
            try {
                sslSocket.close()
            } catch (_: Exception) {
            }

            throw error
        }
    }

    @Synchronized
    override fun writeFrame(frame: ByteArray) {
        check(isConnected()) {
            "TV is not connected"
        }

        val stream = output
            ?: error("Output stream unavailable")

        stream.write(frame)
        stream.flush()
    }

    @Synchronized
    override fun readFrame(): ByteArray {
        check(isConnected()) {
            "TV is not connected"
        }

        val stream = input
            ?: error("Input stream unavailable")

        return AtvProtoFrame.read(stream)
    }

    @Synchronized
    fun isConnected(): Boolean {
        return socket?.let {
            it.isConnected &&
                !it.isClosed &&
                !it.isInputShutdown &&
                !it.isOutputShutdown
        } ?: false
    }

    @Synchronized
    override fun close() {
        try {
            socket?.close()
        } finally {
            socket = null
            input = null
            output = null
        }
    }
}
