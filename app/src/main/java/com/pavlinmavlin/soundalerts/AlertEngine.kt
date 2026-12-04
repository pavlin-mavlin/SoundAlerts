package com.pavlinmavlin.soundalerts

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Runs the reminder series. Each [AlertType] has its own series: how many sounds are left and when
 * the next one is due. State lives in SharedPreferences so it survives process death; a single exact
 * alarm is kept for the earliest due sound.
 */
object AlertEngine {
    private const val TAG = "AlertEngine"
    /** Sounds due within this window of an alarm are played by that alarm. */
    private const val GRACE_MS = 30_000L

    private val _changes = MutableStateFlow(0)
    /** Bumped on every state change; observe to refresh status displays. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    data class Series(val remaining: Int, val nextAt: Long)

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("alert_state", Context.MODE_PRIVATE)

    fun series(context: Context, type: AlertType): Series? {
        val p = prefs(context)
        val remaining = p.getInt("${type.key}_remaining", 0)
        if (remaining <= 0) return null
        return Series(remaining, p.getLong("${type.key}_next", 0))
    }

    private fun setSeries(context: Context, type: AlertType, series: Series?) {
        prefs(context).edit {
            if (series == null || series.remaining <= 0) {
                remove("${type.key}_remaining")
                remove("${type.key}_next")
            } else {
                putInt("${type.key}_remaining", series.remaining)
                putLong("${type.key}_next", series.nextAt)
            }
        }
    }

    /** An event of [type] happened: start its series (or refill the running one). */
    fun trigger(context: Context, type: AlertType, checkInUse: Boolean = true) {
        val settings = AppSettings(context)
        if (!settings.isEnabled(type)) return
        val count = settings.repeatCount(type).coerceAtLeast(1)
        val interval = settings.intervalMinutes(type).coerceAtLeast(1) * 60_000L
        val now = System.currentTimeMillis()

        if (checkInUse && DeviceState.isInUse(context)) {
            // The user is looking at the phone: no series. A battery event still gets one sound.
            Log.i(TAG, "$type while the phone is in use")
            if (type.playImmediately) SoundPlayer.play(context, settings.soundUri(type))
            return
        }

        val running = series(context, type)
        val next = when {
            type.playImmediately -> {
                SoundPlayer.play(context, settings.soundUri(type))
                Series(count - 1, now + interval)
            }
            // A new event during a running series restores the full count, keeping the timing.
            running != null -> Series(count, running.nextAt)
            else -> Series(count, now + interval)
        }
        Log.i(TAG, "$type triggered: $next")
        setSeries(context, type, next)
        reschedule(context)
    }

    /** The alarm fired: play every series that is due and plan the next sounds. */
    fun onAlarm(context: Context) {
        if (DeviceState.isInUse(context)) {
            stopAll(context)
            return
        }
        val settings = AppSettings(context)
        val now = System.currentTimeMillis()
        var played = false
        for (type in AlertType.entries) {
            val s = series(context, type) ?: continue
            if (s.nextAt > now + GRACE_MS) continue
            if (!played) {
                SoundPlayer.play(context, settings.soundUri(type))
                played = true
            }
            val interval = settings.intervalMinutes(type).coerceAtLeast(1) * 60_000L
            setSeries(context, type, Series(s.remaining - 1, now + interval))
        }
        reschedule(context)
    }

    fun cancel(context: Context, type: AlertType) {
        if (series(context, type) == null) return
        setSeries(context, type, null)
        reschedule(context)
    }

    /** Phone unlocked (or the user pressed stop): silence everything and drop all series. */
    fun stopAll(context: Context) {
        SoundPlayer.stop()
        val p = prefs(context)
        val battery = p.getBoolean(KEY_BATTERY_FIRED, false)
        p.edit {
            clear()
            putBoolean(KEY_BATTERY_FIRED, battery)
        }
        reschedule(context)
    }

    fun anyActive(context: Context): Boolean = AlertType.entries.any { series(context, it) != null }

    /** Sets the single alarm to the earliest due sound, or cancels it when nothing runs. */
    fun reschedule(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val pi = alarmIntent(context)
        val nextAt = AlertType.entries.mapNotNull { series(context, it)?.nextAt }.minOrNull()
        if (nextAt == null) {
            alarms.cancel(pi)
        } else {
            val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
            if (exact) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextAt, pi)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextAt, pi)
            }
        }
        _changes.value++
    }

    private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0,
        Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_ALARM),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    // --- Battery: fire once per charging session ---

    private const val KEY_BATTERY_FIRED = "battery_fired"

    fun onBatteryState(context: Context, percent: Int, plugged: Boolean) {
        val p = prefs(context)
        val fired = p.getBoolean(KEY_BATTERY_FIRED, false)
        if (!plugged) {
            if (fired) p.edit { putBoolean(KEY_BATTERY_FIRED, false) }
            cancel(context, AlertType.BATTERY)
            return
        }
        val settings = AppSettings(context)
        if (fired || !settings.isEnabled(AlertType.BATTERY)) return
        if (percent >= settings.batteryLevel) {
            p.edit { putBoolean(KEY_BATTERY_FIRED, true) }
            trigger(context, AlertType.BATTERY)
        }
    }

    /** Lets the battery reminder fire again in the current charging session (after a settings change). */
    fun resetBattery(context: Context) {
        prefs(context).edit { putBoolean(KEY_BATTERY_FIRED, false) }
    }
}
