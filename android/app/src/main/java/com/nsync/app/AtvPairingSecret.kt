
package com.nsync.app

import java.math.BigInteger
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey
import java.security.cert.X509Certificate

internal object AtvPairingSecret {

    fun create(
        clientCertificate: X509Certificate,
        serverCertificate: X509Certificate,
        pin: String
    ): ByteArray {

        require(pin.matches(Regex("^[0-9A-Fa-f]{6}$"))) {
            "PIN must contain exactly 6 hexadecimal characters"
        }

        val clientKey = clientCertificate.publicKey as? RSAPublicKey
            ?: error("Client certificate must use RSA")

        val serverKey = serverCertificate.publicKey as? RSAPublicKey
            ?: error("TV certificate must use RSA")

        val pinBytes = hexToBytes(pin)

        val digest = MessageDigest.getInstance("SHA-256")

        digest.update(unsignedBytes(clientKey.modulus))
        digest.update(unsignedBytes(clientKey.publicExponent))

        digest.update(unsignedBytes(serverKey.modulus))
        digest.update(unsignedBytes(serverKey.publicExponent))

        // Last four hexadecimal PIN characters
        digest.update(pinBytes.copyOfRange(1, 3))

        val secret = digest.digest()

        require(secret[0] == pinBytes[0]) {
            "Incorrect TV pairing PIN"
        }

        return secret
    }

    private fun unsignedBytes(value: BigInteger): ByteArray {
        val bytes = value.toByteArray()

        return if (bytes.size > 1 && bytes[0] == 0.toByte()) {
            bytes.copyOfRange(1, bytes.size)
        } else {
            bytes
        }
    }

    private fun hexToBytes(value: String): ByteArray {
        return ByteArray(value.length / 2) { index ->
            value.substring(index * 2, index * 2 + 2)
                .toInt(16)
                .toByte()
        }
    }
}
