// SPDX-License-Identifier: GPL-3.0-only
package org.nothingessential.detector

import android.content.Context

/** Private, local opt-in and gesture choices. */
interface ControlSettings {
    val backgroundEnabled: Boolean
    fun saveBackgroundEnabled(enabled: Boolean): Boolean
}

class SavedControlSettings(context: Context) : ControlSettings {
    private val preferences = context.applicationContext.getSharedPreferences("button_control", Context.MODE_PRIVATE)

    override val backgroundEnabled: Boolean
        get() = preferences.getBoolean("remapping_enabled", false)

    // Complete this tiny write before returning, especially when Stop is followed by process death.
    override fun saveBackgroundEnabled(enabled: Boolean): Boolean =
        preferences.edit().putBoolean("remapping_enabled", enabled).commit()

    val verified get() = knownButton() || preferences.getBoolean("confirmed_0_250", false)
    fun confirmButton() = preferences.edit().putBoolean("confirmed_0_250", true).commit()

    fun mappings() = GestureType.entries.associateWith {
        ButtonAction.decode(preferences.getString(it.name, null))
    }

    fun save(gesture: GestureType, action: ButtonAction) =
        preferences.edit().putString(gesture.name, action.encode()).commit()
}
