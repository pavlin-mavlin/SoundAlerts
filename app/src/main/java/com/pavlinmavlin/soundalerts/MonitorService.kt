package com.pavlinmavlin.soundalerts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.provider.Telephony
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import java.text.DateFormat
import java.util.Date

/**
 * Foreground service that receives the broadcasts only a running component can get: battery
 * level, phone state, SMS, screen on and unlock. Runs while at least one reminder is enabled.
 */
class MonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val receivers = mutableListOf<BroadcastReceiver>()

    // Phone call tracking: RINGING then IDLE without OFFHOOK is a missed call.
    private var ringing = false
    private var answered = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        goForeground()

        register(IntentFilter(Intent.ACTION_BATTERY_CHANGED)) { onBattery(it) }
        register(IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
        }) { intent ->
            // USER_PRESENT: the lock screen was dismissed. SCREEN_ON without a lock screen counts too.
            if (intent.action == Intent.ACTION_USER_PRESENT || DeviceState.isInUse(this)) {
                if (AlertEngine.anyActive(this)) Log.i(TAG, "Unlocked: stopping all reminders")
                AlertEngine.stopAll(this)
            }
        }
        register(IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)) { onPhoneState(it) }
        register(IntentFilter(Telephony.Sms.Intents.SMS_RECEIVED_ACTION)) {
            AlertEngine.trigger(this, AlertType.SMS)
        }

        AlertEngine.changes.onEach { updateNotification() }.launchIn(scope)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        if (!AppSettings(this).anyEnabled() && !AlertEngine.anyActive(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Settings may have changed: re-check the current battery state.
        ContextCompat.registerReceiver(
            this, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_EXPORTED,
        )?.let(::onBattery)
        return START_STICKY
    }

    override fun onDestroy() {
        receivers.forEach(::unregisterReceiver)
        receivers.clear()
        scope.cancel()
        super.onDestroy()
    }

    private fun register(filter: IntentFilter, onReceive: (Intent) -> Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = onReceive(intent)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        receivers += receiver
    }

    private fun onBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) return
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        AlertEngine.onBatteryState(this, level * 100 / scale, plugged)
    }

    private fun onPhoneState(intent: Intent) {
        when (intent.getStringExtra(TelephonyManager.EXTRA_STATE)) {
            TelephonyManager.EXTRA_STATE_RINGING -> if (!ringing) {
                ringing = true
                answered = false
            }
            TelephonyManager.EXTRA_STATE_OFFHOOK -> if (ringing) answered = true
            TelephonyManager.EXTRA_STATE_IDLE -> {
                if (ringing && !answered) {
                    Log.i(TAG, "Missed call")
                    // The ringing screen turns the display on, so do not treat it as "in use".
                    AlertEngine.trigger(this, AlertType.CALL, checkInUse = false)
                }
                ringing = false
                answered = false
            }
        }
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Работа в фоне", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
    }

    private fun buildNotification(): Notification {
        val active = AlertType.entries.mapNotNull { type ->
            AlertEngine.series(this, type)?.let { type to it }
        }
        val time = DateFormat.getTimeInstance(DateFormat.SHORT)
        val text = if (active.isEmpty()) {
            "Ожидание событий"
        } else {
            active.joinToString("; ") { (type, s) ->
                "${type.title}: осталось ${s.remaining}, след. в ${time.format(Date(s.nextAt))}"
            }
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                if (active.isNotEmpty()) {
                    val stop = PendingIntent.getBroadcast(
                        this@MonitorService, 1,
                        Intent(this@MonitorService, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_STOP),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                    addAction(0, "Остановить", stop)
                }
            }
            .build()
    }

    private fun goForeground() {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
    }

    companion object {
        private const val TAG = "MonitorService"
        private const val CHANNEL_ID = "monitor"
        private const val NOTIFICATION_ID = 1

        /** Starts the service (or lets it stop itself when every reminder is off). */
        fun ensure(context: Context) {
            val settings = AppSettings(context)
            if (!settings.anyEnabled() && !AlertEngine.anyActive(context)) {
                context.stopService(Intent(context, MonitorService::class.java))
                return
            }
            try {
                ContextCompat.startForegroundService(context, Intent(context, MonitorService::class.java))
            } catch (e: Exception) {
                // Not allowed from the background right now; it starts again from the app or at boot.
                Log.w(TAG, "Cannot start the monitor service", e)
            }
        }
    }
}
