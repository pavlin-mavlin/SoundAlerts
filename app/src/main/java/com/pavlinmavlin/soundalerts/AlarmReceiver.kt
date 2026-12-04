package com.pavlinmavlin.soundalerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Exact alarm of the next due sound, and the "stop" action of the status notification. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_ALARM -> {
                AlertEngine.onAlarm(context)
                // An exact alarm allows starting the foreground service if it was killed.
                MonitorService.ensure(context)
            }
            ACTION_STOP -> AlertEngine.stopAll(context)
        }
    }

    companion object {
        const val ACTION_ALARM = "com.pavlinmavlin.soundalerts.ALARM"
        const val ACTION_STOP = "com.pavlinmavlin.soundalerts.STOP"
    }
}
