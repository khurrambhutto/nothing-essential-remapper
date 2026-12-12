// SPDX-License-Identifier: GPL-3.0-only
package org.nothingessential.detector

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import io.github.muntashirakon.adb.android.AdbMdns
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.UUID

internal data class PairingStatus(val message: String, val running: Boolean = true)

class PairingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val main = Handler(Looper.getMainLooper())
    private val discoveries = mutableListOf<AdbMdns>()
    private val session = UUID.randomUUID().toString()
    private var pairPort = 0
    private var connectPort = 0
    private var busy = false
    private var finished = false
    private var paired = false
    private var restore = false
    private var targets = emptyList<EssentialApp>()
    private val prefs by lazy { getSharedPreferences("stock_apps", MODE_PRIVATE) }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> if (targets.isEmpty() && !finished) {
                restore = intent.getBooleanExtra(RESTORE, false)
                targets = essentialApps().targets(restore)
                show("Open Wireless debugging and choose Pair device with pairing code.")
                if (targets.isEmpty()) finish(null)
                else {
                    scope.launch {
                        delay(120_000)
                        finish("Pairing timed out. Check Wi-Fi and Wireless debugging, then retry.")
                    }
                    discover(AdbMdns.SERVICE_TYPE_TLS_CONNECT)
                    discover(AdbMdns.SERVICE_TYPE_TLS_PAIRING)
                }
            }
            "cancel-$session" -> finish(null)
            "reply-$session" -> if (!busy && !finished && pairPort > 0) {
                val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(CODE)?.toString()?.trim().orEmpty()
                if (validCode(code)) pairDevice(pairPort, code)
                else show("Enter the six digits from the pairing dialog.", true)
            }
            else -> if (targets.isEmpty()) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun discover(type: String) {
        try {
            val discovery = AdbMdns(this, type) { _, port ->
                main.post {
                    if (!finished) {
                        if (type == AdbMdns.SERVICE_TYPE_TLS_PAIRING) pairPort = port
                        else connectPort = port
                        advance()
                    }
                }
            }
            discoveries.add(discovery)
            discovery.start()
        } catch (_: RuntimeException) {
            finish("Could not discover this phone. Check Wi-Fi and retry.")
        }
    }

    private fun advance() {
        if (busy || finished) return
        when {
            connectPort > 0 && (paired || prefs.getBoolean("paired", false)) -> changePackages(connectPort)
            paired -> show("Paired. Waiting for Wireless debugging…")
            pairPort > 0 -> show("Enter the six-digit pairing code.", true)
            else -> show("Open Wireless debugging and choose Pair device with pairing code.")
        }
    }

    private fun pairDevice(port: Int, code: String) {
        busy = true
        show("Pairing with this phone…")
        scope.launch {
            try {
                withContext(Dispatchers.IO) { LocalAdb().authorize(port, code) }
                prefs.edit().putBoolean("paired", true).apply()
                paired = true
                busy = false
                advance()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                finish("Pairing failed. Open a fresh pairing code and try again.")
            } catch (_: LinkageError) {
                finish("This phone cannot load the pairing library. Use app info.")
            }
        }
    }

    private fun changePackages(port: Int) {
        busy = true
        show(if (restore) "Restoring Essential apps…" else "Disabling Essential apps…")
        scope.launch {
            try {
                withContext(Dispatchers.IO) { LocalAdb().applyChanges(applicationContext, port, targets, restore) }
                finish(null)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (!paired) {
                    prefs.edit().remove("paired").apply()
                    busy = false
                    advance()
                } else finish("Could not change the remaining apps. Check Wireless debugging and retry.")
            } catch (_: LinkageError) {
                finish("This phone cannot load the pairing library. Use app info.")
            }
        }
    }

    private fun show(message: String, reply: Boolean = false) {
        if (finished) return
        status.value = PairingStatus(message)
        fun action(name: String, mutable: Boolean) = PendingIntent.getService(
            this, 0, Intent(this, PairingService::class.java).setAction("$name-$session"),
            if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_button)
            .setContentTitle("Essential key setup")
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setOngoing(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(PendingIntent.getActivity(this, 0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE))
        if (reply) {
            builder.addAction(Notification.Action.Builder(null, "Enter code", action("reply", true))
                .addRemoteInput(RemoteInput.Builder(CODE).setLabel("Pairing code").setAllowFreeFormInput(true).build())
                .setAllowGeneratedReplies(false).setAuthenticationRequired(true).build())
        }
        builder.addAction(Notification.Action.Builder(null, "Cancel", action("cancel", false)).build())
        startForeground(41, builder.build())
    }

    private fun finish(error: String?) {
        if (finished) return
        finished = true
        status.value = error?.let { PairingStatus(it, false) }
        scope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        finished = true
        scope.cancel()
        discoveries.forEach { runCatching { it.stop() } }
        if (status.value?.running == true) status.value = null
        super.onDestroy()
    }

    companion object {
        private const val CODE = "pairing_code"
        private const val START = "pair_local"
        private const val RESTORE = "restore"
        const val CHANNEL = "pairing"
        internal val status = MutableStateFlow<PairingStatus?>(null)

        fun allowed(context: Context): Boolean {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Wireless pairing", NotificationManager.IMPORTANCE_HIGH))
            return manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL).importance != NotificationManager.IMPORTANCE_NONE
        }

        fun start(context: Context, restore: Boolean) {
            CaptureMonitor.stop()
            if (CaptureMonitor.state.value.controlError != null) return
            context.startForegroundService(Intent(context, PairingService::class.java).setAction(START).putExtra(RESTORE, restore))
        }
    }
}
