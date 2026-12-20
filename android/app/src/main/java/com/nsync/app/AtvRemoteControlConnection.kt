
package com.nsync.app

import android.content.Context
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * Separate TLS transport for Android TV remote-control service.
 *
 * Important:
 * This transport must use the TV certificate captured during
 * pairing. Do not accept arbitrary TV certificates here.
 */
internal class AtvRemoteControlConnection(
    context: Context,
    private val host: String,
    private val pairedTvCertificate: X509Certificate
) : Closeable {

    companion object {
        private const val REMOTE_PORT = 6466
        private const val CONNECT_TIMEOUT_MS = 5000
        private const val READ_TIMEOUT_MS = 10000
    }

    private var socket: SSLSocket? = null
    private var input: DataInputStream? = null
    private var output: DataOutputStream? = null

    private val identity = AtvCertificate(context).loadOrCreate()

    private val pinnedTrustManager = object : X509TrustManager {

        override fun checkClientTrusted(
            chain: Array<out X509Certificate>,
            authType: String
        ) {
            throw SecurityException("Unexpected client certificate")
        }

        override fun checkServerTrusted(
            chain: Array<out X509Certificate>,
            authType: String
        ) {
            require(chain.isNotEmpty()) {
                "TV certificate missing"
            }

            require(
                chain[0].encoded.contentEquals(
                    pairedTvCertificate.encoded
                )
            ) {
                "TV certificate does not match paired device"
            }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> {
            return arrayOf(pairedTvCertificate)
        }
    }

    @Synchronized
    fun connect() {
        check(socket == null) {
            "Remote connection already open"
        }

        require(host.isNotBlank()) {
            "TV address is missing"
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
            arrayOf(pinnedTrustManager),
            SecureRandom()
        )

        val sslSocket = sslContext.socketFactory
            .createSocket() as SSLSocket

        try {
            sslSocket.connect(
                InetSocketAddress(host, REMOTE_PORT),
                CONNECT_TIMEOUT_MS
            )

            sslSocket.soTimeout = READ_TIMEOUT_MS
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
    fun writeFrame(frame: ByteArray) {
        check(isConnected()) {
            "Remote connection is not connected"
        }

        val stream = output
            ?: error("Remote output stream unavailable")

        stream.write(frame)
        stream.flush()
    }

    @Synchronized
    fun readFrame(): ByteArray {
        check(isConnected()) {
            "Remote connection is not connected"
        }

        val stream = input
            ?: error("Remote input stream unavailable")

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
