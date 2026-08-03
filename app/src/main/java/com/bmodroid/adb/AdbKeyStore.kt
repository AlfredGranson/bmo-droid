package com.bmodroid.adb

import android.content.Context
import android.util.Log
import android.sun.security.x509.AlgorithmId
import android.sun.security.x509.CertificateAlgorithmId
import android.sun.security.x509.CertificateIssuerName
import android.sun.security.x509.CertificateSerialNumber
import android.sun.security.x509.CertificateSubjectName
import android.sun.security.x509.CertificateValidity
import android.sun.security.x509.CertificateVersion
import android.sun.security.x509.CertificateX509Key
import android.sun.security.x509.X500Name
import android.sun.security.x509.X509CertImpl
import android.sun.security.x509.X509CertInfo
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date

/**
 * The RSA keypair and self-signed certificate the app presents as its adb identity.
 *
 * Persisted so the same identity is reused: adb pairing authorizes this key once, and
 * every later connection (including after a reboot) must present the same one. Generated
 * on first use and stored in the app's private files.
 */
class AdbIdentity(val keyPair: KeyPair, val certificate: X509Certificate)

object AdbKeyStore {

    private const val TAG = "BmoAdb"
    private const val KEY_FILE = "adb_key.pk8"
    private const val CERT_FILE = "adb_cert.der"
    private const val SUBJECT = "CN=bmo-droid,O=bmo-droid,C=US"

    fun loadOrCreate(context: Context): AdbIdentity {
        val keyFile = File(context.filesDir, KEY_FILE)
        val certFile = File(context.filesDir, CERT_FILE)

        loadExisting(keyFile, certFile)?.let { return it }

        val keyPair = generateKeyPair()
        val certificate = generateCertificate(keyPair)
        runCatching {
            keyFile.writeBytes(keyPair.private.encoded) // PKCS#8
            certFile.writeBytes(certificate.encoded) // DER
        }.onFailure { Log.e(TAG, "failed to persist adb identity", it) }
        return AdbIdentity(keyPair, certificate)
    }

    private fun loadExisting(keyFile: File, certFile: File): AdbIdentity? {
        if (!keyFile.isFile || !certFile.isFile) return null
        return runCatching {
            val privateKey = KeyFactory.getInstance("RSA")
                .generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
            val certificate = CertificateFactory.getInstance("X.509")
                .generateCertificate(certFile.inputStream()) as X509Certificate
            AdbIdentity(KeyPair(certificate.publicKey, privateKey), certificate)
        }.getOrNull()
    }

    private fun generateKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    /** Self-signed cert over the keypair, using the AOSP sun.security X.509 classes. */
    private fun generateCertificate(keyPair: KeyPair): X509Certificate {
        val from = Date()
        val to = Date(from.time + 30L * 365 * 24 * 60 * 60 * 1000) // ~30 years
        val owner = X500Name(SUBJECT)

        val info = X509CertInfo()
        info.set(X509CertInfo.VALIDITY, CertificateValidity(from, to))
        info.set(
            X509CertInfo.SERIAL_NUMBER,
            CertificateSerialNumber(BigInteger(64, SecureRandom())),
        )
        // This AOSP-derived version checks instanceof CertificateSubjectName/IssuerName
        // (the pre-JDK8 API), so the X500Name must be wrapped rather than passed raw.
        info.set(X509CertInfo.SUBJECT, CertificateSubjectName(owner))
        info.set(X509CertInfo.ISSUER, CertificateIssuerName(owner))
        info.set(X509CertInfo.KEY, CertificateX509Key(keyPair.public))
        info.set(X509CertInfo.VERSION, CertificateVersion(CertificateVersion.V3))
        info.set(
            X509CertInfo.ALGORITHM_ID,
            CertificateAlgorithmId(AlgorithmId(AlgorithmId.sha256WithRSAEncryption_oid)),
        )

        // First sign to discover the real signature algorithm id, then re-sign with it set.
        var cert = X509CertImpl(info)
        cert.sign(keyPair.private, "SHA256withRSA")
        val actualAlgorithm = cert.get(X509CertImpl.SIG_ALG) as AlgorithmId
        info.set(
            "${X509CertInfo.ALGORITHM_ID}.${CertificateAlgorithmId.ALGORITHM}",
            actualAlgorithm,
        )
        cert = X509CertImpl(info)
        cert.sign(keyPair.private, "SHA256withRSA")
        return cert
    }
}
