
package com.nsync.app

import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey

internal object AtvPairingSecret {

    fun create(
        clientCertificate: X509Certificate,
        serverCertificate: X509Certificate,
        pin: String
    ): ByteArray {

        val code = pin.trim().uppercase()

        require(
            code.length == 6 &&
            code.all { it in "0123456789ABCDEF" }
        ) {
            "Enter the six-character hexadecimal PIN"
        }

        val clientKey = clientCertificate.publicKey
            as? RSAPublicKey
            ?: error("Client certificate must use RSA")

        val serverKey = serverCertificate.publicKey
            as? RSAPublicKey
            ?: error("TV certificate must use RSA")

        fun unsignedBytes(value: java.math.BigInteger): ByteArray {
            val bytes = value.toByteArray()

            return if (bytes.size > 1 && bytes[0] == 0.toByte()) {
                bytes.copyOfRange(1, bytes.size)
            } else {
                bytes
            }
        }

        val clientModulus = unsignedBytes(clientKey.modulus)
        val clientExponent = unsignedBytes(clientKey.publicExponent)

        val serverModulus = unsignedBytes(serverKey.modulus)
        val serverExponent = unsignedBytes(serverKey.publicExponent)

        val pinBytes = byteArrayOf(
            code.substring(2, 4).toInt(16).toByte(),
            code.substring(4, 6).toInt(16).toByte()
        )

        val data = clientModulus +
            clientExponent +
            serverModulus +
            serverExponent +
            pinBytes

        val digest = MessageDigest
            .getInstance("SHA-256")
            .digest(data)

        require(
            (digest[0].toInt() and 0xFF) ==
                code.substring(0, 2).toInt(16)
        ) {
            "Incorrect pairing PIN"
        }

        return digest
    }
}
