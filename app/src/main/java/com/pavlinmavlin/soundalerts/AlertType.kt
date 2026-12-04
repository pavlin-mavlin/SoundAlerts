package com.pavlinmavlin.soundalerts

/**
 * One kind of event that starts a series of sound reminders.
 *
 * @property playImmediately play the first sound as soon as the event happens; otherwise the first
 *   sound comes one period after the event.
 */
enum class AlertType(val key: String, val title: String, val playImmediately: Boolean) {
    BATTERY("battery", "Батарея", playImmediately = true),
    CALL("call", "Звонки", playImmediately = false),
    SMS("sms", "SMS", playImmediately = false),
    TELEGRAM("telegram", "Telegram", playImmediately = false),
}
