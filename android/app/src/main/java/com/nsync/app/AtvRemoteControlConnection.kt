
package com.nsync.app

import android.content.Context
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

internal class AtvRemoteControlConnection(
    private val context: Context,
    private val host: String,
    private val pairedTvCertificate: X509Certificate
) : Closeable {

    private val readLock = Any()
    private val writeLock = Any()

    @Volatile
    private var socket: SSLSocket? = null

    @Volatile
    private var input: InputStream? = null

    @Volatile
    private var output: OutputStream? = null

    fun connect() {
        check(socket == null) { "Connection already started" }

        val identity = AtvCertificate(context).loadOrCreate()

        val sslContext = SSLContext.getInstance("TLS").apply {
            init(
                arrayOf(identity.keyManager),
                arrayOf(object : javax.net.ssl.X509TrustManager {
                    override fun getAcceptedIssuers(): Array<X509Certificate> =
                        arrayOf(pairedTvCertificate)

                    override fun checkClientTrusted(
                        chain: Array<out X509Certificate>,
                        authType: String
                    ) {}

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
                }),
                java.security.SecureRandom()
            )
        }

        val rawSocket = Socket()
        rawSocket.connect(InetSocketAddress(host, 6466), 10000)

        try {
            val sslSocket = sslContext.socketFactory
                .createSocket(
                    rawSocket,
                    host,
                    6466,
                    true
                ) as SSLSocket

            sslSocket.soTimeout = 10000
            sslSocket.startHandshake()

            socket = sslSocket
            input = sslSocket.inputStream
            output = sslSocket.outputStream
        } catch (error: Exception) {
            rawSocket.close()
            throw error
        }
    }

    fun writeFrame(frame: ByteArray) {
        synchronized(writeLock) {
            val stream = output
                ?: error("Remote connection is not connected")

            stream.write(frame)
            stream.flush()
        }
    }

    fun readFrame(): ByteArray {
        synchronized(readLock) {
            val stream = input
                ?: error("Remote connection is not connected")

            return AtvProtoFrame.read(stream)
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
        } catch (_: Exception) {
        }

        socket = null
        input = null
        output = null
    }
}
