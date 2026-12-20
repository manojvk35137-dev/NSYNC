
package com.nsync.app

import android.content.Context
import java.io.Closeable
import java.net.InetSocketAddress
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

internal class AtvTlsConnection(
    context: Context,
    private val host: String,
    private val port: Int
) : Closeable {

    private var socket: SSLSocket? = null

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

        val identity = AtvCertificate(context).loadOrCreate()

        val keyStore = KeyStore.getInstance("PKCS12")
        keyStore.load(null, null)

        keyStore.setKeyEntry(
            "nsync-client",
            identity.keyPair.private,
            CharArray(0),
            arrayOf(identity.certificate)
        )

        val keyManagerFactory =
            KeyManagerFactory.getInstance(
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

            sslSocket.soTimeout = 5000
            sslSocket.startHandshake()

            socket = sslSocket
        } catch (error: Exception) {
            try {
                sslSocket.close()
            } catch (_: Exception) {
            }
            throw error
        }
    }

    fun isConnected(): Boolean {
        return socket?.let {
            it.isConnected && !it.isClosed
        } ?: false
    }

    override fun close() {
        try {
            socket?.close()
        } finally {
            socket = null
        }
    }
}
