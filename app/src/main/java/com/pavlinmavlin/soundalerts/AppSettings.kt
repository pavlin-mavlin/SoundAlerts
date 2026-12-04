package com.pavlinmavlin.soundalerts

import android.content.Context
import android.net.Uri
import androidx.core.content.edit

/** User settings, one group per [AlertType]. */
class AppSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun isEnabled(type: AlertType): Boolean = prefs.getBoolean("${type.key}_enabled", true)
    fun setEnabled(type: AlertType, value: Boolean) = prefs.edit { putBoolean("${type.key}_enabled", value) }

    fun intervalMinutes(type: AlertType): Int = prefs.getInt("${type.key}_interval", DEFAULT_INTERVAL_MIN)
    fun setIntervalMinutes(type: AlertType, value: Int) = prefs.edit { putInt("${type.key}_interval", value) }

    fun repeatCount(type: AlertType): Int = prefs.getInt("${type.key}_count", DEFAULT_COUNT)
    fun setRepeatCount(type: AlertType, value: Int) = prefs.edit { putInt("${type.key}_count", value) }

    /** Chosen audio file, or null for the system default sound. */
    fun soundUri(type: AlertType): Uri? = prefs.getString("${type.key}_sound", null)?.let(Uri::parse)
    fun soundName(type: AlertType): String? = prefs.getString("${type.key}_sound_name", null)
    fun setSound(type: AlertType, uri: Uri?, name: String?) = prefs.edit {
        putString("${type.key}_sound", uri?.toString())
        putString("${type.key}_sound_name", name)
    }

    /** Battery percentage that starts the battery reminders while charging. */
    var batteryLevel: Int
        get() = prefs.getInt("battery_level", DEFAULT_BATTERY_LEVEL)
        set(value) = prefs.edit { putInt("battery_level", value) }

    fun anyEnabled(): Boolean = AlertType.entries.any(::isEnabled)

    companion object {
        const val DEFAULT_INTERVAL_MIN = 10
        const val DEFAULT_COUNT = 10
        const val DEFAULT_BATTERY_LEVEL = 100
    }
}
