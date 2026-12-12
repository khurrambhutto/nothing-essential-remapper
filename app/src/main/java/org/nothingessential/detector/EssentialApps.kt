// SPDX-License-Identifier: GPL-3.0-only
package org.nothingessential.detector

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PatternMatcher
import android.provider.Settings

enum class EssentialApp(val id: String, val title: String) {
    Space("com.nothing.ntessentialspace", "Essential Space"),
    Recorder("com.nothing.ntessentialrecorder", "Essential Recorder");

    fun command(restore: Boolean, previouslyEnabled: Boolean = false): String {
        val operation = if (!restore) "disable-user" else if (previouslyEnabled) "enable" else "default-state"
        return "shell:pm $operation --user current $id"
    }

    fun openSettings(context: Context, restore: Boolean): String? {
        CaptureMonitor.stop()
        CaptureMonitor.state.value.controlError?.let { return it }
        val button = if (restore) "Enable" else "Disable"
        return try {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$id")))
            null
        } catch (_: ActivityNotFoundException) {
            "Open Android Settings, then Apps, then $title, and tap $button."
        } catch (_: SecurityException) {
            "Android blocked the shortcut. Open Settings, then Apps, then $title, and tap $button."
        }
    }

    companion object {
        fun changes() = IntentFilter(Intent.ACTION_PACKAGE_CHANGED).apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
            entries.forEach { addDataSchemeSpecificPart(it.id, PatternMatcher.PATTERN_LITERAL) }
        }
    }
}

// Missing packages need no action. Check Recorder first so a blocked Disable
// control never makes a new user disable Space unnecessarily.
data class EssentialApps(val enabled: Map<EssentialApp, Boolean>) {
    val toDisable get() = EssentialApp.entries.lastOrNull { enabled[it] == true }
    val toRestore get() = EssentialApp.entries.firstOrNull { enabled[it] == false }
}

@Suppress("DEPRECATION")
fun Context.essentialApps() = EssentialApps(EssentialApp.entries.mapNotNull { app ->
    try {
        app to packageManager.getApplicationInfo(app.id, PackageManager.MATCH_DISABLED_COMPONENTS).enabled
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}.toMap())
