
package com.nsync.app

import android.content.Context
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

internal class AtvTlsConnection(
    context: Context,
    private val host: String,
    private val port: Int
) : AtvPairingTransport {

    private var socket: SSLSocket? = null
    private var input: DataInputStream? = null
    private var output: DataOutputStream? = null

    @Volatile
    private var tvCertificate: X509Certificate? = null

    private val identity = AtvCertificate(context).loadOrCreate()

    private val pairingTrustManager = object : X509TrustManager {

        override fun checkClientTrusted(
            chain: Array<out X509Certificate>,
            authType: String
        ) {
            throw CertificateException(
                "Client certificate validation is not used here"
            )
        }

        override fun checkServerTrusted(
            chain: Array<out X509Certificate>,
            authType: String
        ) {
            require(chain.isNotEmpty()) {
                "TV certificate is missing"
            }

            tvCertificate = chain[0]
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> {
            return emptyArray()
        }
    }

    @Synchronized
    fun connect() {
        check(socket == null) {
            "Connection already open"
        }

        require(host.isNotBlank()) {
            "TV address is missing"
        }

        require(port == 6467) {
            "Pairing connection must use port 6467"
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
            arrayOf(pairingTrustManager),
            SecureRandom()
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

            check(tvCertificate != null) {
                "TV certificate was not received"
            }

            input = DataInputStream(sslSocket.inputStream)
            output = DataOutputStream(sslSocket.outputStream)
            socket = sslSocket

        } catch (error: Exception) {
            try {
                sslSocket.close()
            } catch (_: Exception) {
            }

            tvCertificate = null
            throw error
        }
    }

    fun serverCertificate(): X509Certificate {
        return tvCertificate
            ?: error("TV certificate is not available")
    }

    /**
     * Returns the TV certificate captured during pairing.
     * Call this after successful pairing and before close().
     */
    fun pairedCertificate(): X509Certificate {
        check(tvCertificate != null) {
            "TV certificate is not available"
        }

        return serverCertificate()
    }

    override fun createPairingSecret(pin: String): ByteArray {
        return AtvPairingSecret.create(
            clientCertificate = identity.certificate,
            serverCertificate = pairedCertificate(),
            pin = pin
        )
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
            tvCertificate = null
        }
    }
}
