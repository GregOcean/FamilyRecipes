package com.familyrecipes.android.timer

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.familyrecipes.android.R
import com.familyrecipes.android.ui.recipe.CookingModeActivity

/**
 * Owns all running per-step cooking timers and the long alarm sound. It is started while the
 * cooking screen is in the foreground so Android lets it become a foreground service; from then
 * on it keeps counting down and rings even if the screen is closed or the app is in background.
 */
class CookingTimerService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var ringing = false
    private var foregroundStarted = false
    private val ringingTimers = mutableListOf<CookingTimerScheduler.ActiveTimer>()

    private val tickRunnable = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val timers = CookingTimerScheduler.timers(this@CookingTimerService)
            val due = timers.filter { it.endAt <= now }
            if (due.isNotEmpty()) {
                due.forEach { CookingTimerScheduler.remove(this@CookingTimerService, it.id) }
                val remaining = timers.filterNot { timer -> due.any { it.id == timer.id } }
                if (!ringing) {
                    beginRinging(due, remaining)
                } else {
                    ringingTimers += due
                    notificationManager()?.notify(RINGING_ID, ringingNotification(ringingTimers))
                    updateServiceNotification(remaining, ringingTimers)
                }
            } else if (timers.isEmpty() && !ringing) {
                finishAlarm()
                return
            } else {
                updateServiceNotification(timers, if (ringing) ringingTimers else emptyList())
            }
            handler.postDelayed(this, 1_000L)
        }
    }

    private val stopRunnable = Runnable { stopRinging() }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        CookingTimerScheduler.createChannels(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            CookingTimerScheduler.ACTION_STOP,
            CookingTimerScheduler.ACTION_STOP_ALL -> {
                CookingTimerScheduler.cancelAll(this)
                finishAlarm()
                return START_NOT_STICKY
            }

            CookingTimerScheduler.ACTION_SILENCE -> {
                if (ringing) stopRinging() else refresh()
                return START_STICKY
            }
        }

        // ACTION_START, ACTION_SYNC, or a sticky restart after the process was killed.
        refresh()
        return START_STICKY
    }

    private fun refresh() {
        val timers = CookingTimerScheduler.timers(this)
        if (timers.isEmpty() && !ringing) {
            finishAlarm()
            return
        }
        ensureForeground(timers, if (ringing) ringingTimers else emptyList())
        handler.removeCallbacks(tickRunnable)
        handler.post(tickRunnable)
    }

    private fun ensureForeground(
        timers: List<CookingTimerScheduler.ActiveTimer>,
        due: List<CookingTimerScheduler.ActiveTimer>
    ) {
        val notification = summaryNotification(timers, due)
        if (foregroundStarted) {
            // Updating the existing foreground notification from the background is allowed;
            // calling startForeground again is not.
            notificationManager()?.notify(RUNNING_ID, notification)
            return
        }
        try {
            startForeground(RUNNING_ID, notification)
            foregroundStarted = true
        } catch (_: Exception) {
            // Sticky restart while the app is in the background. The AlarmManager backup will
            // still alert at the deadline, so do not crash or double-ring now.
            stopSelf()
        }
    }

    private fun beginRinging(
        due: List<CookingTimerScheduler.ActiveTimer>,
        remaining: List<CookingTimerScheduler.ActiveTimer>
    ) {
        if (ringing) return
        ringing = true
        ringingTimers.clear()
        ringingTimers += due
        ensureForeground(remaining, ringingTimers)
        if (!foregroundStarted) return
        // Keep the existing foreground notification and add a high-priority heads-up one.
        // Switching the foreground notification itself is rejected while the app is backgrounded.
        notificationManager()?.notify(RINGING_ID, ringingNotification(ringingTimers))
        playAlarm()
        handler.removeCallbacks(stopRunnable)
        handler.postDelayed(stopRunnable, ALARM_DURATION_MS)
    }

    private fun stopRinging() {
        if (!ringing) return
        handler.removeCallbacks(stopRunnable)
        stopSound()
        ringing = false
        ringingTimers.clear()
        notificationManager()?.cancel(RINGING_ID)
        val timers = CookingTimerScheduler.timers(this)
        if (timers.isEmpty()) {
            finishAlarm()
        } else {
            ensureForeground(timers, emptyList())
            handler.removeCallbacks(tickRunnable)
            handler.post(tickRunnable)
        }
    }

    private fun updateServiceNotification(
        timers: List<CookingTimerScheduler.ActiveTimer>,
        due: List<CookingTimerScheduler.ActiveTimer>
    ) {
        if (!foregroundStarted) return
        notificationManager()?.notify(RUNNING_ID, summaryNotification(timers, due))
    }

    private fun openIntent(recipeId: Long): PendingIntent {
        val open = Intent(this, CookingModeActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("recipe_id", recipeId)
        }
        return PendingIntent.getActivity(
            this,
            recipeId.toInt(),
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun stopAllIntent(): PendingIntent = PendingIntent.getService(
        this,
        101,
        Intent(this, CookingTimerService::class.java).setAction(CookingTimerScheduler.ACTION_STOP_ALL),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun silenceIntent(): PendingIntent = PendingIntent.getService(
        this,
        102,
        Intent(this, CookingTimerService::class.java).setAction(CookingTimerScheduler.ACTION_SILENCE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun summaryNotification(
        timers: List<CookingTimerScheduler.ActiveTimer>,
        due: List<CookingTimerScheduler.ActiveTimer>
    ): Notification {
        val single = timers.singleOrNull()
        val builder = NotificationCompat.Builder(this, CookingTimerScheduler.CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(Color.rgb(135, 73, 46))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(if (due.isEmpty()) NotificationCompat.CATEGORY_PROGRESS else NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setDeleteIntent(stopAllIntent())
            .addAction(0, getString(R.string.cooking_timer_cancel_all), stopAllIntent())

        if (single != null && due.isEmpty()) {
            builder
                .setContentTitle(getString(R.string.cooking_timer_running_title))
                .setContentText(timerBody(single))
                .setWhen(single.endAt)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setContentIntent(openIntent(single.recipeId))
            return builder.build()
        }

        val target = timers.firstOrNull() ?: due.first()
        builder.setContentIntent(openIntent(target.recipeId))
        if (timers.isEmpty()) {
            builder
                .setContentTitle(getString(R.string.cooking_timer_running_title))
                .setContentText(getString(R.string.cooking_timer_notification_title))
        } else if (timers.size == 1) {
            builder
                .setContentTitle(getString(R.string.cooking_timer_running_title))
                .setContentText(timerBody(single ?: timers.first()) + " · " + getString(R.string.cooking_timer_notification_title))
        } else {
            builder
                .setContentTitle(getString(R.string.cooking_timer_running_multiple_title))
                .setContentText(
                    getString(
                        R.string.cooking_timer_running_multiple_body,
                        timers.size,
                        stepsLabel(timers)
                    )
                )
                .setStyle(
                    NotificationCompat.BigTextStyle().bigText(
                        getString(
                            R.string.cooking_timer_running_multiple_body,
                            timers.size,
                            stepsLabel(timers)
                        )
                    )
                )
        }
        return builder.build()
    }

    private fun ringingNotification(due: List<CookingTimerScheduler.ActiveTimer>): Notification {
        val target = due.first()
        val names = due.map { it.recipeName.ifBlank { getString(R.string.cooking_mode_timer_recipe) } }
            .distinct()
            .joinToString(" / ")
        val text = names + " · " + stepsLabel(due)
        return NotificationCompat.Builder(this, CookingTimerScheduler.CHANNEL_RINGING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.cooking_timer_notification_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setColor(Color.rgb(135, 73, 46))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSilent(true)
            .setContentIntent(openIntent(target.recipeId))
            .addAction(0, getString(R.string.cooking_timer_stop), silenceIntent())
            .setDeleteIntent(silenceIntent())
            .build()
    }

    private fun timerBody(timer: CookingTimerScheduler.ActiveTimer): String =
        getString(
            R.string.cooking_timer_notification_body,
            timer.recipeName.ifBlank { getString(R.string.cooking_mode_timer_recipe) },
            timer.stepNumber
        )

    private fun stepsLabel(timers: List<CookingTimerScheduler.ActiveTimer>): String =
        timers.joinToString(" · ") {
            getString(R.string.cooking_mode_step_short, it.stepNumber)
        }

    private fun notificationManager(): NotificationManager? =
        getSystemService(NotificationManager::class.java)

    private fun playAlarm() {
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FamilyRecipes:cookingTimer")
            .apply { acquire(ALARM_DURATION_MS + 5_000L) }
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(attributes)
                setDataSource(this@CookingTimerService, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (_: Exception) {
            // Some devices have no alarm ringtone URI. Ringtone is a last-resort sound.
            runCatching {
                ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
                    audioAttributes = attributes
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isLooping = true
                    play()
                }
            }
        }
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(
                    VibrationEffect.createWaveform(longArrayOf(0, 700, 500, 700), 0)
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(longArrayOf(0, 700, 500, 700), 0)
            }
        }
    }

    private fun stopSound() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        runCatching { ringtone?.stop() }
        ringtone = null
        runCatching { vibrator?.cancel() }
        vibrator = null
        runCatching { wakeLock?.release() }
        wakeLock = null
    }

    private fun finishAlarm() {
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(stopRunnable)
        stopSound()
        ringing = false
        ringingTimers.clear()
        foregroundStarted = false
        notificationManager()?.cancel(RINGING_ID)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(stopRunnable)
        stopSound()
        isRunning = false
        super.onDestroy()
    }

    companion object {
        const val RUNNING_ID = 9100
        const val RINGING_ID = 9101
        private const val ALARM_DURATION_MS = 90_000L

        @Volatile
        var isRunning = false
            private set
    }
}
