// SPDX-License-Identifier: GPL-3.0-only
package org.nothingessential.detector

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore

sealed interface ButtonAction {
    data object None : ButtonAction
    data object Torch : ButtonAction
    data object Camera : ButtonAction
    data class App(val component: ComponentName) : ButtonAction

    fun encode() = when (this) {
        None -> "none"
        Torch -> "flashlight"
        Camera -> "camera"
        is App -> component.flattenToString()
    }

    companion object {
        fun decode(value: String?): ButtonAction = when (value) {
            "flashlight" -> Torch
            "camera" -> Camera
            else -> value?.let(ComponentName::unflattenFromString)?.let(::App) ?: None
        }
    }
}

data class LauncherEntry(val component: ComponentName, val label: String)

@Suppress("DEPRECATION")
fun Context.launchers(): List<LauncherEntry> =
    packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .filter { it.activityInfo.exported && it.activityInfo.packageName != packageName }
        .map {
            LauncherEntry(ComponentName(it.activityInfo.packageName, it.activityInfo.name),
                it.loadLabel(packageManager).toString().lineSequence().first().take(80))
        }.distinctBy { it.component }.sortedBy { it.label.lowercase() }

fun Context.openTarget(action: ButtonAction): String? {
    val intent = when (action) {
        ButtonAction.Camera -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        is ButtonAction.App -> Intent.makeMainActivity(action.component)
        else -> return null
    }
    return try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
        null
    } catch (_: ActivityNotFoundException) {
        "App unavailable. Choose another action."
    } catch (_: SecurityException) {
        "Android blocked this app. Choose another action."
    }
}

fun knownButton(manufacturer: String = Build.MANUFACTURER, model: String = Build.MODEL) =
    manufacturer.equals("Nothing", ignoreCase = true) && model == "A001"
