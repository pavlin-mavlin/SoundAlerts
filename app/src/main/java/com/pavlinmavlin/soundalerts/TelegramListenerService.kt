package com.pavlinmavlin.soundalerts

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Sees notifications of Telegram clients; a new message notification starts the Telegram series. */
class TelegramListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        MonitorService.ensure(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in TELEGRAM_PACKAGES) return
        val n = sbn.notification
        if (sbn.isOngoing) return // calls in progress, uploads, "updating" etc.
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (n.category == Notification.CATEGORY_PROGRESS || n.category == Notification.CATEGORY_SERVICE) return
        AlertEngine.trigger(this, AlertType.TELEGRAM)
    }

    companion object {
        val TELEGRAM_PACKAGES = setOf(
            "org.telegram.messenger",
            "org.telegram.messenger.web",
            "org.telegram.messenger.beta",
            "org.thunderdog.challegram", // Telegram X
            "org.telegram.plus",
            "tw.nekomimi.nekogram",
            "com.exteragram.messenger",
        )
    }
}
