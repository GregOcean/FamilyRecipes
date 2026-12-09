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
import org.json.JSONArray
import org.json.JSONObject

/**
 * Per-step cooking timers. Each step can own one timer, and several steps can be timed at the
 * same time (for example simmering soup while another step rests). AlarmManager backups keep
 * each deadline alive even if the foreground timer service is gone.
 */
object CookingTimerScheduler {
    const val ACTION_START = "com.familyrecipes.android.action.COOKING_TIMER_START"
    const val ACTION_FIRE = "com.familyrecipes.android.action.COOKING_TIMER_FIRE"
    const val ACTION_STOP = "com.familyrecipes.android.action.COOKING_TIMER_STOP"
    const val ACTION_STOP_ALL = "com.familyrecipes.android.action.COOKING_TIMER_STOP_ALL"
    const val ACTION_SILENCE = "com.familyrecipes.android.action.COOKING_TIMER_SILENCE"
    const val ACTION_SYNC = "com.familyrecipes.android.action.COOKING_TIMER_SYNC"

    const val EXTRA_RECIPE_ID = "timer_recipe_id"
    const val EXTRA_RECIPE_NAME = "timer_recipe_name"
    const val EXTRA_STEP_INDEX = "timer_step_index"
    const val EXTRA_STEP_NUMBER = "timer_step_number"
    const val EXTRA_TIMER_ID = "timer_id"

    const val CHANNEL_ALARM = "cooking_timer_alarm"
    const val CHANNEL_SERVICE = "cooking_timer_service"
    const val CHANNEL_RINGING = "cooking_timer_ringing"

    private const val PREFS = "cooking_timer"
    private const val KEY_TIMERS = "timers"

    data class ActiveTimer(
        val recipeId: Long,
        val recipeName: String,
        val stepIndex: Int,
        val stepNumber: Int,
        val endAt: Long,
        val requestCode: Int
    ) {
        val id: String get() = timerId(recipeId, stepIndex)
    }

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

    fun start(context: Context, recipe: Recipe, stepIndex: Int, seconds: Int): ActiveTimer {
        val recipeId = recipe.id ?: 0L
        val targetId = timerId(recipeId, stepIndex)
        val previous = timers(context)
        previous.firstOrNull { it.id == targetId }?.let { cancelAlarm(context, it) }

        val now = System.currentTimeMillis()
        val timer = ActiveTimer(
            recipeId = recipeId,
            recipeName = recipe.name,
            stepIndex = stepIndex,
            stepNumber = stepIndex + 1,
            endAt = now + seconds.coerceIn(1, 24 * 60 * 60 - 1) * 1_000L,
            requestCode = requestCode(targetId)
        )
        save(context, previous.filterNot { it.id == targetId } + timer)
        scheduleAlarm(context, timer)
        // Called from the cooking screen while it is in the foreground, so Android allows the
        // foreground service start. The service then owns the countdown and the long alarm.
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, CookingTimerService::class.java).setAction(ACTION_START)
            )
        }
        return timer
    }

    fun cancel(context: Context, recipeId: Long, stepIndex: Int) {
        val targetId = timerId(recipeId, stepIndex)
        val current = timers(context)
        current.firstOrNull { it.id == targetId }?.let { cancelAlarm(context, it) }
        val remaining = current.filterNot { it.id == targetId }
        save(context, remaining)
        if (remaining.isEmpty()) {
            context.stopService(Intent(context, CookingTimerService::class.java))
        } else {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, CookingTimerService::class.java).setAction(ACTION_SYNC)
                )
            }
        }
    }

    fun cancelAll(context: Context) {
        timers(context).forEach { cancelAlarm(context, it) }
        clearState(context)
        context.stopService(Intent(context, CookingTimerService::class.java))
    }

    /** Removes a timer whose deadline already fired. The AlarmManager entry is one-shot. */
    fun remove(context: Context, timerId: String) {
        save(context, timers(context).filterNot { it.id == timerId })
    }

    fun timer(context: Context, recipeId: Long, stepIndex: Int): ActiveTimer? =
        timers(context).firstOrNull { it.recipeId == recipeId && it.stepIndex == stepIndex }

    fun timers(context: Context): List<ActiveTimer> {
        val raw = prefs(context).getString(KEY_TIMERS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val recipeId = item.optLong("recipe_id", 0L)
                    val stepIndex = item.optInt("step_index", -1)
                    if (recipeId <= 0L || stepIndex < 0) continue
                    add(
                        ActiveTimer(
                            recipeId = recipeId,
                            recipeName = item.optString("recipe_name", ""),
                            stepIndex = stepIndex,
                            stepNumber = item.optInt("step_number", stepIndex + 1),
                            endAt = item.optLong("end_at", 0L),
                            requestCode = item.optInt("request_code", requestCode(timerId(recipeId, stepIndex)))
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun canScheduleExactAlarms(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun pendingIntent(context: Context, timer: ActiveTimer): PendingIntent {
        val intent = Intent(context, CookingTimerReceiver::class.java).apply {
            action = ACTION_FIRE
            data = Uri.parse("familyrecipes://cooking-timer/${timer.id}")
            putExtra(EXTRA_TIMER_ID, timer.id)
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

    fun clearState(context: Context) {
        prefs(context).edit().clear().apply()
    }

    private fun scheduleAlarm(context: Context, timer: ActiveTimer) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val pending = pendingIntent(context, timer)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarm.canScheduleExactAlarms()) {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, timer.endAt, pending)
        } else {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, timer.endAt, pending)
        }
    }

    private fun cancelAlarm(context: Context, timer: ActiveTimer) {
        context.getSystemService(AlarmManager::class.java).cancel(pendingIntent(context, timer))
    }

    private fun save(context: Context, timers: List<ActiveTimer>) {
        val array = JSONArray()
        timers.forEach { timer ->
            array.put(JSONObject().apply {
                put("recipe_id", timer.recipeId)
                put("recipe_name", timer.recipeName)
                put("step_index", timer.stepIndex)
                put("step_number", timer.stepNumber)
                put("end_at", timer.endAt)
                put("request_code", timer.requestCode)
            })
        }
        prefs(context).edit().putString(KEY_TIMERS, array.toString()).apply()
    }

    private fun timerId(recipeId: Long, stepIndex: Int): String = "$recipeId:$stepIndex"

    private fun requestCode(timerId: String): Int = timerId.hashCode() and 0x7fffffff

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
