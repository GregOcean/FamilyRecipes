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
 * Owns the running cooking timer and the long alarm sound. It is started while the cooking
 * screen is in the foreground so Android lets it become a foreground service; from then on it
 * keeps counting down and rings even if the screen is closed or the app is in the background.
 */
class CookingTimerService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var ringing = false
    private var foregroundStarted = false
    private var currentRecipeId = 0L
    private var currentRecipeName = ""
    private var currentStepNumber = 1

    private val deadlineRunnable = Runnable { beginRinging() }
    private val stopRunnable = Runnable { finishAlarm() }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        CookingTimerScheduler.createChannels(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            CookingTimerScheduler.ACTION_STOP -> {
                CookingTimerScheduler.clearState(this)
                finishAlarm()
                return START_NOT_STICKY
            }

            CookingTimerScheduler.ACTION_FIRE -> {
                if (ringing) return START_NOT_STICKY
                beginRinging(
                    recipeId = intent.getLongExtra(CookingTimerScheduler.EXTRA_RECIPE_ID, 0L),
                    recipeName = intent.getStringExtra(CookingTimerScheduler.EXTRA_RECIPE_NAME).orEmpty(),
                    stepNumber = intent.getIntExtra(
                        CookingTimerScheduler.EXTRA_STEP_NUMBER,
                        intent.getIntExtra(CookingTimerScheduler.EXTRA_STEP_INDEX, 0) + 1
                    )
                )
                return START_NOT_STICKY
            }
        }

        // ACTION_START, or a sticky restart after the process was killed.
        val timer = CookingTimerScheduler.stored(this)
        if (timer == null) {
            finishAlarm()
            return START_NOT_STICKY
        }
        if (timer.endAt <= System.currentTimeMillis()) {
            beginRinging(timer.recipeId, timer.recipeName, timer.stepNumber)
            return START_NOT_STICKY
        }
        startCountdown(timer)
        return START_STICKY
    }

    private fun startCountdown(timer: CookingTimerScheduler.ActiveTimer) {
        stopSound()
        ringing = false
        currentRecipeId = timer.recipeId
        currentRecipeName = timer.recipeName
        currentStepNumber = timer.stepNumber
        notificationManager()?.cancel(RINGING_ID)
        val notification = runningNotification(timer)
        if (foregroundStarted) {
            // Updating the existing foreground notification from the background is allowed;
            // calling startForeground again is not.
            notificationManager()?.notify(RUNNING_ID, notification)
        } else {
            try {
                startForeground(RUNNING_ID, notification)
                foregroundStarted = true
            } catch (_: Exception) {
                // Sticky restart while the app is in the background. The AlarmManager backup will
                // still alert at the deadline, so do not crash or double-ring now.
                stopSelf()
                return
            }
        }
        handler.removeCallbacks(deadlineRunnable)
        handler.postDelayed(deadlineRunnable, (timer.endAt - System.currentTimeMillis()).coerceAtLeast(0L))
    }

    private fun beginRinging(
        recipeId: Long = currentRecipeId,
        recipeName: String = currentRecipeName,
        stepNumber: Int = currentStepNumber
    ) {
        if (ringing) return
        ringing = true
        currentRecipeId = recipeId
        currentRecipeName = recipeName
        currentStepNumber = stepNumber
        handler.removeCallbacks(deadlineRunnable)
        CookingTimerScheduler.clearState(this)
        if (!foregroundStarted) {
            try {
                startForeground(RINGING_ID, ringingNotification(recipeId, recipeName, stepNumber))
                foregroundStarted = true
            } catch (_: Exception) {
                stopSelf()
                return
            }
        }
        // Keep the existing foreground notification and add a high-priority heads-up one.
        // Switching the foreground notification itself is rejected while the app is backgrounded.
        notificationManager()?.notify(RINGING_ID, ringingNotification(recipeId, recipeName, stepNumber))
        notificationManager()?.notify(
            RUNNING_ID,
            doneServiceNotification(recipeId, recipeName, stepNumber)
        )
        playAlarm()
        handler.removeCallbacks(stopRunnable)
        handler.postDelayed(stopRunnable, ALARM_DURATION_MS)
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

    private fun stopIntent(): PendingIntent = PendingIntent.getService(
        this,
        101,
        Intent(this, CookingTimerService::class.java).setAction(CookingTimerScheduler.ACTION_STOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun runningNotification(timer: CookingTimerScheduler.ActiveTimer): Notification =
        NotificationCompat.Builder(this, CookingTimerScheduler.CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.cooking_timer_running_title))
            .setContentText(
                getString(
                    R.string.cooking_timer_notification_body,
                    timer.recipeName.ifBlank { getString(R.string.cooking_mode_timer_recipe) },
                    timer.stepNumber
                )
            )
            .setWhen(timer.endAt)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setColor(Color.rgb(135, 73, 46))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openIntent(timer.recipeId))
            .addAction(0, getString(R.string.cooking_mode_timer_cancel), stopIntent())
            .setDeleteIntent(stopIntent())
            .build()

    private fun doneServiceNotification(recipeId: Long, recipeName: String, stepNumber: Int): Notification =
        NotificationCompat.Builder(this, CookingTimerScheduler.CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.cooking_timer_running_title))
            .setContentText(
                getString(
                    R.string.cooking_timer_notification_body,
                    recipeName.ifBlank { getString(R.string.cooking_mode_timer_recipe) },
                    stepNumber
                )
            )
            .setColor(Color.rgb(135, 73, 46))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openIntent(recipeId))
            .addAction(0, getString(R.string.cooking_timer_stop), stopIntent())
            .setDeleteIntent(stopIntent())
            .build()

    private fun ringingNotification(recipeId: Long, recipeName: String, stepNumber: Int): Notification =
        NotificationCompat.Builder(this, CookingTimerScheduler.CHANNEL_RINGING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.cooking_timer_notification_title))
            .setContentText(
                getString(
                    R.string.cooking_timer_notification_body,
                    recipeName.ifBlank { getString(R.string.cooking_mode_timer_recipe) },
                    stepNumber
                )
            )
            .setColor(Color.rgb(135, 73, 46))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSilent(true)
            .setContentIntent(openIntent(recipeId))
            .addAction(0, getString(R.string.cooking_timer_stop), stopIntent())
            .setDeleteIntent(stopIntent())
            .build()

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
        handler.removeCallbacks(deadlineRunnable)
        handler.removeCallbacks(stopRunnable)
        stopSound()
        ringing = false
        foregroundStarted = false
        notificationManager()?.cancel(RINGING_ID)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(deadlineRunnable)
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
