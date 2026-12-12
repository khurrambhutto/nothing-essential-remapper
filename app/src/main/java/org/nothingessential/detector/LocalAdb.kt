// SPDX-License-Identifier: GPL-3.0-only
package org.nothingessential.detector

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.util.concurrent.TimeUnit
import javax.security.auth.x500.X500Principal

/** The host and package operations are fixed here. No shell input comes from a notification. */
internal class LocalAdb : AbsAdbConnectionManager() {
    private val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val alias = "essential-local-pairing"

    init {
        if (!keys.containsAlias(alias)) {
            val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(2048)
                .setCertificateSubject(X500Principal("CN=Nothing Essential"))
                .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384,
                    KeyProperties.DIGEST_SHA512, KeyProperties.DIGEST_NONE)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1, KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
            KeyPairGenerator.getInstance("RSA", "AndroidKeyStore").apply { initialize(spec) }.generateKeyPair()
        }
        setApi(Build.VERSION.SDK_INT)
        setTimeout(6, TimeUnit.SECONDS)
        setThrowOnUnauthorised(true)
    }

    override fun getPrivateKey() = keys.getKey(alias, null) as PrivateKey
    override fun getCertificate() = keys.getCertificate(alias)
    override fun getDeviceName() = "NothingEssential"

    fun authorize(port: Int, code: String) {
        require(validCode(code))
        check(pair("127.0.0.1", port, code))
    }

    suspend fun applyChanges(context: Context, port: Int, targets: List<EssentialApp>, restore: Boolean) {
        val prefs = context.getSharedPreferences("stock_apps", Context.MODE_PRIVATE)
        try {
            check(connect("127.0.0.1", port))
            for (app in targets) {
                currentCoroutineContext().ensureActive()
                if (context.essentialApps().enabled[app] != !restore) continue
                if (!restore) {
                    val previous = context.packageManager.getApplicationEnabledSetting(app.id)
                    check(prefs.edit().putInt(app.id, previous).commit())
                }
                val explicit = prefs.getInt(app.id, 0) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                currentCoroutineContext().ensureActive()
                openStream(app.command(restore, explicit)).use { stream ->
                    val buffer = ByteArray(512)
                    stream.read(buffer, 0, buffer.size)
                }
                check(context.essentialApps().enabled[app] == restore) { "Package state unchanged" }
                if (restore) prefs.edit().remove(app.id).apply()
            }
        } finally {
            disconnect()
        }
    }
}

internal fun validCode(value: String) = value.length == 6 && value.all { it in '0'..'9' }

internal fun EssentialApps.targets(restore: Boolean) =
    (if (restore) EssentialApp.entries else EssentialApp.entries.reversed()).filter { enabled[it] == !restore }
