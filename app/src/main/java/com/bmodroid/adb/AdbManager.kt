package com.bmodroid.adb

import android.content.Context
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbStream
import org.conscrypt.Conscrypt
import java.security.PrivateKey
import java.security.Security
import java.security.cert.Certificate

/**
 * The app's on-device adb client, backed by libadb-android.
 *
 * Runs the Android 11 wireless-debugging pairing and connection entirely in-process, so
 * the app can open a shell (as uid 2000) against its own device — no native binary and no
 * computer. The identity is the persisted [AdbKeyStore] keypair, so a one-time pairing
 * keeps working across reconnects and reboots.
 */
class AdbManager private constructor(context: Context) : AbsAdbConnectionManager() {

    private val identity = AdbKeyStore.loadOrCreate(context)

    init {
        api = Build.VERSION.SDK_INT
    }

    override fun getPrivateKey(): PrivateKey = identity.keyPair.private

    override fun getCertificate(): Certificate = identity.certificate

    override fun getDeviceName(): String = "bmo-droid"

    companion object {
        @Volatile
        private var instance: AdbManager? = null

        fun getInstance(context: Context): AdbManager =
            instance ?: synchronized(this) {
                instance ?: AdbManager(context.applicationContext).also {
                    ensureConscrypt()
                    instance = it
                }
            }

        /** libadb's TLS 1.3 pairing needs Conscrypt as a high-priority security provider. */
        private fun ensureConscrypt() {
            if (Security.getProvider("Conscrypt") == null) {
                Security.insertProviderAt(Conscrypt.newProvider(), 1)
            }
        }
    }
}

/** Reads all of a shell stream's output as text, then closes it. */
fun AdbStream.readAll(): String = openInputStream().use { it.readBytes().toString(Charsets.UTF_8) }
