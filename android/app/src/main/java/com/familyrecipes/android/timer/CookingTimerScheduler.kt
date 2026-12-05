package com.familyrecipes.android.timer

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import com.familyrecipes.android.R
import com.familyrecipes.android.data.model.Recipe

/**
 * One cooking timer at a time. The alarm is scheduled with AlarmManager so it still fires
 * when the cooking screen is in the background or the process has been recreated.
 */
object CookingTimerScheduler {
    const val ACTION_START = "com.familyrecipes.android.action.COOKING_TIMER_START"
    const val ACTION_FIRE = "com.familyrecipes.android.action.COOKING_TIMER_FIRE"
    const val ACTION_STOP = "com.familyrecipes.android.action.COOKING_TIMER_STOP"

    const val EXTRA_RECIPE_ID = "timer_recipe_id"
    const val EXTRA_RECIPE_NAME = "timer_recipe_name"
    const val EXTRA_STEP_INDEX = "timer_step_index"
    const val EXTRA_STEP_NUMBER = "timer_step_number"

    const val CHANNEL_ALARM = "cooking_timer_alarm"
    const val CHANNEL_SERVICE = "cooking_timer_service"
    const val CHANNEL_RINGING = "cooking_timer_ringing"

    private const val PREFS = "cooking_timer"
    private const val KEY_RECIPE_ID = "recipe_id"
    private const val KEY_RECIPE_NAME = "recipe_name"
    private const val KEY_STEP_INDEX = "step_index"
    private const val KEY_STEP_NUMBER = "step_number"
    private const val KEY_END_AT = "end_at"
    private const val KEY_REQUEST_CODE = "request_code"

    data class ActiveTimer(
        val recipeId: Long,
        val recipeName: String,
        val stepIndex: Int,
        val stepNumber: Int,
        val endAt: Long,
        val requestCode: Int
    )

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val alarm = NotificationChannel(
            CHANNEL_ALARM,
            context.getString(R.string.cooking_timer_channel),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.cooking_timer_channel_description)
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 700, 500, 700)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        val running = NotificationChannel(
            CHANNEL_SERVICE,
            context.getString(R.string.cooking_timer_running_channel),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.cooking_timer_channel_description)
            setSound(null, null)
            enableVibration(false)
        }
        val ringing = NotificationChannel(
            CHANNEL_RINGING,
            context.getString(R.string.cooking_timer_ringing_channel),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.cooking_timer_channel_description)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(alarm)
        manager.createNotificationChannel(running)
        manager.createNotificationChannel(ringing)
    }

    fun start(context: Context, recipe: Recipe, stepIndex: Int, minutes: Int): ActiveTimer {
        cancelScheduled(context)
        val now = System.currentTimeMillis()
        val endAt = now + minutes.coerceIn(1, 180) * 60_000L
        val requestCode = ((now / 1000L) % Int.MAX_VALUE).toInt()
        val timer = ActiveTimer(
            recipeId = recipe.id ?: 0L,
            recipeName = recipe.name,
            stepIndex = stepIndex,
            stepNumber = stepIndex + 1,
            endAt = endAt,
            requestCode = requestCode
        )
        prefs(context).edit()
            .putLong(KEY_RECIPE_ID, timer.recipeId)
            .putString(KEY_RECIPE_NAME, timer.recipeName)
            .putInt(KEY_STEP_INDEX, timer.stepIndex)
            .putInt(KEY_STEP_NUMBER, timer.stepNumber)
            .putLong(KEY_END_AT, timer.endAt)
            .putInt(KEY_REQUEST_CODE, timer.requestCode)
            .apply()

        val alarm = context.getSystemService(AlarmManager::class.java)
        val pending = pendingIntent(context, timer)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarm.canScheduleExactAlarms()) {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, pending)
        } else {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, pending)
        }
        // The foreground service owns the countdown while it is alive, so it rings on time even
        // when exact alarms are not allowed. AlarmManager remains the backup if the service dies.
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, CookingTimerService::class.java).setAction(ACTION_START)
            )
        }
        return timer
    }

    private fun cancelScheduled(context: Context) {
        val timer = stored(context)
        if (timer != null) {
            context.getSystemService(AlarmManager::class.java)
                .cancel(pendingIntent(context, timer))
        }
        clearState(context)
    }

    fun cancel(context: Context) {
        cancelScheduled(context)
        context.stopService(Intent(context, CookingTimerService::class.java))
    }

    fun stored(context: Context): ActiveTimer? {
        val p = prefs(context)
        val endAt = p.getLong(KEY_END_AT, 0L)
        if (endAt <= 0L) return null
        return ActiveTimer(
            recipeId = p.getLong(KEY_RECIPE_ID, 0L),
            recipeName = p.getString(KEY_RECIPE_NAME, "").orEmpty(),
            stepIndex = p.getInt(KEY_STEP_INDEX, 0),
            stepNumber = p.getInt(KEY_STEP_NUMBER, 1),
            endAt = endAt,
            requestCode = p.getInt(KEY_REQUEST_CODE, 0)
        )
    }

    fun clearState(context: Context) {
        prefs(context).edit().clear().apply()
    }

    fun canScheduleExactAlarms(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun pendingIntent(context: Context, timer: ActiveTimer): PendingIntent {
        val intent = Intent(context, CookingTimerReceiver::class.java).apply {
            action = ACTION_FIRE
            data = Uri.parse("familyrecipes://cooking-timer/${timer.requestCode}")
            putExtra(EXTRA_RECIPE_ID, timer.recipeId)
            putExtra(EXTRA_RECIPE_NAME, timer.recipeName)
            putExtra(EXTRA_STEP_INDEX, timer.stepIndex)
            putExtra(EXTRA_STEP_NUMBER, timer.stepNumber)
        }
        return PendingIntent.getBroadcast(
            context,
            timer.requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
