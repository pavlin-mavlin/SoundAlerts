package com.pavlinmavlin.soundalerts

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager

object DeviceState {
    /** The screen is on and the lock screen is dismissed: the user is looking at the phone. */
    fun isInUse(context: Context): Boolean {
        val power = context.getSystemService(PowerManager::class.java)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        return power.isInteractive && !keyguard.isKeyguardLocked
    }
}
