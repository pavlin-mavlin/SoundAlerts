package com.pavlinmavlin.soundalerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            // Series from before the reboot are stale.
            AlertEngine.stopAll(context)
        } else {
            AlertEngine.reschedule(context)
        }
        MonitorService.ensure(context)
    }
}
