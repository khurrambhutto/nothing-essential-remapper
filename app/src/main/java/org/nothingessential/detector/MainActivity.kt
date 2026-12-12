// SPDX-License-Identifier: GPL-3.0-only
package org.nothingessential.detector

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.nothingessential.detector.ui.theme.NothingEssentialTheme

class MainActivity : ComponentActivity() {
    private val settings by lazy { SavedControlSettings(this) }
    private var resumeCount by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        CaptureMonitor.configure(settings)
        setContent { NothingEssentialTheme { Home() } }
    }

    private val packageChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!intent.getBooleanExtra(Intent.EXTRA_REPLACING, false) || intent.action != Intent.ACTION_PACKAGE_REMOVED) {
                refreshPackages()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(packageChanges, EssentialApp.changes(), RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(packageChanges, EssentialApp.changes())
    }

    override fun onStop() {
        unregisterReceiver(packageChanges)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        CaptureMonitor.setForeground(true)
        refreshPackages()
    }

    private fun refreshPackages() {
        if (CaptureMonitor.state.value.backgroundEnabled && essentialApps().toDisable != null) CaptureMonitor.stop()
        resumeCount++
    }

    override fun onPause() {
        CaptureMonitor.setForeground(false)
        super.onPause()
    }

    @Composable
    private fun Home() {
        val state by CaptureMonitor.state.collectAsState()
        val pairing by PairingService.status.collectAsState()
        val apps = remember(resumeCount, pairing) { essentialApps() }
        var setup by rememberSaveable { mutableStateOf(false) }
        var restore by rememberSaveable { mutableStateOf(false) }
        var selecting by rememberSaveable { mutableStateOf<GestureType?>(null) }
        var error by rememberSaveable { mutableStateOf<String?>(null) }
        val active = state.backgroundEnabled
        val colors = MaterialTheme.colorScheme
        val type = MaterialTheme.typography
        val toggle = { enabled: Boolean ->
            if (!enabled) {
                CaptureMonitor.stop()
                restore = apps.toRestore != null && CaptureMonitor.state.value.controlError == null
            }
            else if (state.serviceConnected && state.unlocked &&
                apps.toDisable == null && settings.verified) enable()
            else setup = true
        }
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().widthIn(max = 560.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 36.dp)) {
                Text("Essential key", style = type.displaySmall)
                Spacer(Modifier.height(32.dp))
                Surface(shape = MaterialTheme.shapes.extraLarge,
                    color = if (active) colors.primaryContainer else colors.surfaceContainerHigh) {
                    Row(Modifier.fillMaxWidth().toggleable(active, role = Role.Switch, onValueChange = toggle)
                        .padding(horizontal = 22.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Remap key", Modifier.weight(1f), style = type.titleLarge)
                        Switch(active, onCheckedChange = null)
                    }
                }
                Spacer(Modifier.height(32.dp))
                GestureType.entries.forEachIndexed { index, gesture ->
                    val action = state.mappings[gesture] ?: ButtonAction.None
                    val label = remember(action, resumeCount) { actionLabel(action) }
                    val top = if (index == 0) 28.dp else 6.dp
                    val bottom = if (index == GestureType.entries.lastIndex) 28.dp else 6.dp
                    Surface(onClick = { selecting = gesture }, color = colors.surfaceContainer,
                        shape = RoundedCornerShape(top, top, bottom, bottom)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 22.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            PressMark(gesture)
                            Column(Modifier.weight(1f)) {
                                Text(gesture.label, style = type.titleMedium)
                                Text(label, style = type.bodyLarge, color = colors.onSurfaceVariant)
                            }
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                }
                Spacer(Modifier.height(16.dp))
                (state.controlError ?: state.actionError)?.let { Text(it, color = colors.error) }
                if (apps.toRestore != null) TextButton(onClick = { restore = true }) { Text("Restore Essential key") }
            }
        }
        selecting?.let { gesture ->
            ActionPicker(gesture, state.mappings[gesture] ?: ButtonAction.None, { selecting = null }) {
                CaptureMonitor.assign(gesture, it)
                selecting = null
            }
        }
        val targets = apps.targets(restore)
        when {
            pairing?.running == true -> AlertDialog(
                onDismissRequest = {},
                title = { Text("Essential key setup") },
                text = { Text(pairing?.message.orEmpty()) },
                confirmButton = { TextButton(onClick = {
                    openSettings(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) { error = it }
                }) { Text("Developer options") } },
                dismissButton = { TextButton(onClick = {
                    stopService(Intent(this, PairingService::class.java))
                    setup = false
                    restore = false
                }) { Text("Cancel") } },
            )
            pairing != null -> AlertDialog(onDismissRequest = { PairingService.status.value = null },
                text = { Text(pairing?.message.orEmpty()) }, confirmButton = {
                    TextButton(onClick = { PairingService.status.value = null }) { Text("OK") }
                })
            (setup || restore) && targets.isNotEmpty() ->
                PackageStep(targets, restore, { setup = false; restore = false }, { error = it })
            restore -> LaunchedEffect(Unit) { restore = false }
            setup -> Setup(state, { setup = false }, { error = it })
        }
        error?.let { message ->
            AlertDialog(onDismissRequest = { error = null }, text = { Text(message) },
                confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } })
        }
    }

    private fun enable() {
        if (essentialApps().toDisable != null || !settings.verified) return
        CaptureMonitor.setActionsEnabled(true)
        CaptureMonitor.setBackgroundEnabled(true)
    }

    private fun openSettings(intent: Intent, report: (String) -> Unit) {
        try {
            startActivity(intent)
        } catch (_: android.content.ActivityNotFoundException) {
            report("Open Android settings manually and return here.")
        } catch (_: SecurityException) {
            report("Android blocked this shortcut. Open Settings manually.")
        }
    }

    @Composable
    private fun PackageStep(targets: List<EssentialApp>, restore: Boolean, cancel: () -> Unit, report: (String) -> Unit) {
        var guided by rememberSaveable(restore) { mutableStateOf(false) }
        var denied by rememberSaveable { mutableStateOf(false) }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            denied = !it
            resumeCount++
        }
        val developer = remember(resumeCount) {
            Settings.Global.getInt(contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        }
        val names = targets.joinToString(" and ") { it.title }
        val verb = if (restore) "Restore" else "Disable"
        when {
            !guided -> AlertDialog(
                onDismissRequest = cancel,
                title = { Text("$verb $names?") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(if (restore) "Remapping will stop. Restore the stock key and note capture."
                            else "This turns off the selected stock apps, including their button actions. You can restore them here later.")
                        Spacer(Modifier.height(12.dp))
                        Text("Wireless debugging grants powerful system access. This app connects only to this phone to change these apps. Turn debugging off after setup.")
                        TextButton(onClick = { targets.first().openSettings(this@MainActivity, restore)?.let(report) }) {
                            Text("Open app info instead")
                        }
                    }
                },
                confirmButton = { Button(onClick = { guided = true }) { Text("Use wireless pairing") } },
                dismissButton = { TextButton(onClick = cancel) { Text("Cancel") } },
            )
            !PairingService.allowed(this) -> Prompt("Allow pairing notifications?",
                "Enter the six-digit code in a temporary notification. It disappears when setup ends.",
                if (Build.VERSION.SDK_INT >= 33 && !denied) "Allow" else "Open settings", cancel) {
                if (Build.VERSION.SDK_INT >= 33 && !denied) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else openSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName), report)
            }
            !developer -> Prompt("Enable Developer options", "In About phone, open the software version and tap Build number seven times. Then come back.",
                "About phone", cancel) { openSettings(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS), report) }
            else -> Prompt("$verb $names", "Connect to Wi-Fi. In Developer options, turn on Wireless debugging and open it. Choose Pair device with pairing code. Keep the dialog open and enter the code in the notification. A saved pairing reconnects automatically.",
                "Start setup", cancel) {
                PairingService.start(this, restore)
                if (!getSharedPreferences("stock_apps", MODE_PRIVATE).getBoolean("paired", false) ||
                    Settings.Global.getInt(contentResolver, "adb_wifi_enabled", 0) != 1) {
                    openSettings(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), report)
                }
            }
        }
    }

    @Composable
    private fun Setup(state: DetectorState, close: () -> Unit, report: (String) -> Unit) {
        var testing by rememberSaveable { mutableStateOf(false) }
        val cancel = {
            if (testing) CaptureMonitor.clear()
            close()
        }
        when {
            !state.serviceConnected -> Prompt("Allow button access?",
                "In Accessibility, turn on Essential button detector. It filters hardware key events while unlocked to run your shortcuts, even in other apps. It doesn’t read your screen, save key events or send data.",
                "Open accessibility", cancel) { openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), report) }
            !settings.verified && (!testing || state.gestures.isEmpty()) -> {
                if (state.isCapturing) AlertDialog(onDismissRequest = cancel,
                    title = { Text("Press the Essential key") }, text = { Text("Listening for up to 15 seconds…") },
                    confirmButton = { TextButton(onClick = cancel) { Text("Cancel") } })
                else Prompt("Check your Essential key",
                    if (testing) "No matching press. This phone may use a different key."
                    else "This model is unverified. Test the Essential key for 15 seconds before remapping.",
                    "Start test", cancel) {
                    CaptureMonitor.start()
                    testing = true
                }
            }
            else -> Prompt("Remap Essential key?",
                "Only your selected actions will run while unlocked. Unassigned presses will do nothing.",
                "Turn on", cancel) {
                if (!settings.verified && !settings.confirmButton()) report("Could not save the key. Try again.")
                else {
                    CaptureMonitor.clear()
                    enable()
                    close()
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun actionLabel(action: ButtonAction) = when (action) {
        ButtonAction.None -> "Do nothing"
        ButtonAction.Camera -> "Camera"
        ButtonAction.Torch -> "Flashlight"
        is ButtonAction.App -> try {
            packageManager.getActivityInfo(action.component, 0).loadLabel(packageManager).toString()
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            "App unavailable"
        }
    }
}

@Composable
private fun PressMark(gesture: GestureType) {
    val color = MaterialTheme.colorScheme.onSurface
    Row(Modifier.size(44.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        repeat(if (gesture == GestureType.DOUBLE_PRESS) 2 else 1) {
            Box(Modifier.size(if (gesture == GestureType.LONG_PRESS) 21.dp else 8.dp, 8.dp).background(color, CircleShape))
        }
    }
}

@Composable
private fun Prompt(title: String, message: String, button: String, cancel: () -> Unit, accept: () -> Unit) {
    AlertDialog(onDismissRequest = cancel, title = { Text(title) }, text = { Text(message) },
        confirmButton = { Button(onClick = accept) { Text(button) } },
        dismissButton = { TextButton(onClick = cancel) { Text("Cancel") } })
}
