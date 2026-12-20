
package com.nsync.app

import android.content.Context
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Date
import java.util.UUID

internal data class AtvIdentity(
    val keyPair: KeyPair,
    val certificate: X509Certificate
)

internal class AtvCertificate(
    context: Context
) {
    private val file = File(context.filesDir, "nsync-atv-identity.p12")
    private val password = "NSYNC-local-identity".toCharArray()
    private val alias = "nsync-client"

    @Synchronized
    fun loadOrCreate(): AtvIdentity {
        if (file.exists()) {
            return load()
        }

        val identity = createIdentity()
        save(identity)
        return identity
    }

    private fun createIdentity(): AtvIdentity {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(2048, SecureRandom())

        val keyPair = generator.generateKeyPair()

        val now = System.currentTimeMillis()
        val start = Date(now - 60_000)
        val end = Date(now + 10L * 365 * 24 * 60 * 60 * 1000)

        val subject = X500Name(
            "CN=NSYNC-${UUID.randomUUID()}"
        )

        val builder = JcaX509v3CertificateBuilder(
            subject,
            BigInteger(160, SecureRandom()),
            start,
            end,
            subject,
            keyPair.public
        )

        val signer = JcaContentSignerBuilder("SHA256withRSA")
            .build(keyPair.private)

        val certificateHolder = builder.build(signer)

        val certificate = JcaX509CertificateConverter()
            .getCertificate(certificateHolder)

        certificate.verify(keyPair.public)

        return AtvIdentity(keyPair, certificate)
    }

    private fun save(identity: AtvIdentity) {
        val store = KeyStore.getInstance("PKCS12")
        store.load(null, password)

        store.setKeyEntry(
            alias,
            identity.keyPair.private,
            password,
            arrayOf(identity.certificate)
        )

        file.outputStream().use { output ->
            store.store(output, password)
        }
    }

    private fun load(): AtvIdentity {
        val store = KeyStore.getInstance("PKCS12")

        file.inputStream().use { input ->
            store.load(input, password)
        }

        val privateKey = store.getKey(alias, password)
            ?: error("NSYNC private key missing")

        val certificate = store.getCertificate(alias)
            as? X509Certificate
            ?: error("NSYNC certificate missing")

        val publicKey = certificate.publicKey

        return AtvIdentity(
            KeyPair(publicKey, privateKey as java.security.PrivateKey),
            certificate
        )
    }
}
