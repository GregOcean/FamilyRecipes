package com.familyrecipes.android.timer

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import androidx.core.app.NotificationCompat
import com.familyrecipes.android.R
import com.familyrecipes.android.ui.recipe.CookingModeActivity
import kotlin.math.absoluteValue

/** Backstop for one AlarmManager deadline when the foreground timer service is gone. */
class CookingTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != CookingTimerScheduler.ACTION_FIRE) return
        val recipeId = intent.getLongExtra(CookingTimerScheduler.EXTRA_RECIPE_ID, 0L)
        val recipeName = intent.getStringExtra(CookingTimerScheduler.EXTRA_RECIPE_NAME).orEmpty()
        val stepIndex = intent.getIntExtra(CookingTimerScheduler.EXTRA_STEP_INDEX, 0)
        val stepNumber = intent.getIntExtra(CookingTimerScheduler.EXTRA_STEP_NUMBER, stepIndex + 1)
        val timerId = intent.getStringExtra(CookingTimerScheduler.EXTRA_TIMER_ID)
            ?: "$recipeId:$stepIndex"
        // The foreground service already owns the countdown and will ring at the deadline.
        // Starting another foreground service from this background receiver would be denied on
        // Android 14 and could double-alert, so only act when the service is gone.
        if (CookingTimerService.isRunning) return
        CookingTimerScheduler.remove(context, timerId)

        // If the foreground service was killed, Android 14 will not let this background
        // receiver start it again. A high-priority alarm notification is the reliable fallback.
        postFallbackNotification(context, timerId, recipeId, recipeName, stepNumber)
    }

    private fun postFallbackNotification(
        context: Context,
        timerId: String,
        recipeId: Long,
        recipeName: String,
        stepNumber: Int
    ) {
        CookingTimerScheduler.createChannels(context)
        val open = Intent(context, CookingModeActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("recipe_id", recipeId)
        }
        val content = PendingIntent.getActivity(
            context,
            recipeId.toInt(),
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CookingTimerScheduler.CHANNEL_ALARM)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.cooking_timer_notification_title))
            .setContentText(
                context.getString(
                    R.string.cooking_timer_notification_body,
                    recipeName.ifBlank { context.getString(R.string.cooking_mode_timer_recipe) },
                    stepNumber
                )
            )
            .setColor(Color.rgb(135, 73, 46))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(content)
            .build()
        try {
            context.getSystemService(NotificationManager::class.java)
                ?.notify(FALLBACK_BASE + (timerId.hashCode().absoluteValue % 1_000), notification)
        } catch (_: SecurityException) {
            // Notification permission may be denied; the timer is still cleared.
        }
    }

    private companion object {
        const val FALLBACK_BASE = 9_200
    }
}
