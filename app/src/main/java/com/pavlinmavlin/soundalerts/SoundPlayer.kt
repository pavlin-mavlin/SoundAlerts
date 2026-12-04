package com.pavlinmavlin.soundalerts

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log

/** Plays one sound at a time on the alarm stream, keeping the CPU awake while it plays. */
object SoundPlayer {
    private const val TAG = "SoundPlayer"
    /** Longer files are cut off so a long track cannot play for minutes. */
    private const val MAX_PLAY_MS = 60_000L

    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val timeout = Runnable { stopNow() }

    fun defaultUri(): Uri =
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)

    fun play(context: Context, uri: Uri?) {
        val app = context.applicationContext
        handler.post { start(app, uri ?: defaultUri(), allowFallback = uri != null) }
    }

    fun stop() {
        handler.post { stopNow() }
    }

    private fun start(context: Context, uri: Uri, allowFallback: Boolean) {
        stopNow()
        wakeLock = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SoundAlerts:play")
            .apply {
                setReferenceCounted(false)
                acquire(MAX_PLAY_MS + 5_000)
            }
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            mp.setDataSource(context, uri)
            mp.setOnPreparedListener { if (player === it) it.start() }
            mp.setOnCompletionListener { if (player === it) stopNow() }
            mp.setOnErrorListener { p, what, extra ->
                Log.w(TAG, "Playback error $what/$extra for $uri")
                if (player === p) {
                    stopNow()
                    if (allowFallback) start(context, defaultUri(), allowFallback = false)
                }
                true
            }
            mp.prepareAsync()
            handler.postDelayed(timeout, MAX_PLAY_MS)
        } catch (e: Exception) {
            Log.w(TAG, "Cannot play $uri", e)
            stopNow()
            if (allowFallback) start(context, defaultUri(), allowFallback = false)
        }
    }

    private fun stopNow() {
        handler.removeCallbacks(timeout)
        player?.let {
            player = null
            runCatching { it.stop() }
            it.release()
        }
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }
}
