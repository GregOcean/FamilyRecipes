package com.familyrecipes.android.data.local

import com.familyrecipes.android.data.model.TagNotificationPage
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.google.gson.Gson
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 家人给自己贴标签后的消息提醒；默认走系统通知 + 消息页提醒入口。 */
object TagNotifications {
    private val mutex = Mutex()

    suspend fun cached(account: String = LocalStore.account): TagNotificationPage =
        LocalStore.instance.records().get(account, "tag-notifications", "latest")?.let {
            runCatching { Gson().fromJson(it, TagNotificationPage::class.java) }.getOrNull()
        } ?: TagNotificationPage()

    suspend fun sync(notify: Boolean = true) = mutex.withLock {
        if (!PreferenceManager.isLoggedIn()) return@withLock
        val account = LocalStore.account
        val page = Ui.data(ApiClient.getAccountService(account).tagNotifications())
        if (account != LocalStore.account) return@withLock
        LocalStore.instance.records().put(
            LocalRecord(account, "tag-notifications", "latest", Gson().toJson(page)))
        val context = com.familyrecipes.android.FamilyRecipesApp.instance
        val prefs = context.getSharedPreferences("tag-alerts", 0)
        val seen = prefs.getLong(account, 0)
        val latest = page.items.maxOfOrNull { it.id } ?: 0
        val manager = androidx.core.app.NotificationManagerCompat.from(context)
        val tag = "tag:$account"
        if (notify && page.unread == 0) manager.cancel(tag, 3)
        if (notify && page.items.any { !it.isRead && it.id > seen } && manager.areNotificationsEnabled()) {
            val intent = android.content.Intent(
                context,
                com.familyrecipes.android.ui.message.TagNotificationsActivity::class.java)
                .putExtra("notification_account", account)
            val pending = android.app.PendingIntent.getActivity(
                context, account.hashCode(), intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
            try {
                if (!ChatNotifications.publish(
                        account, tag, 3,
                        androidx.core.app.NotificationCompat.Builder(context, "family_messages")
                            .setSmallIcon(com.familyrecipes.android.R.drawable.ic_notification)
                            .setContentTitle(context.getString(com.familyrecipes.android.R.string.tag_alerts))
                            .setContentText(context.getString(
                                com.familyrecipes.android.R.string.tag_alert_count, page.unread))
                            .setContentIntent(pending).setAutoCancel(true).build())) return@withLock
            } catch (_: SecurityException) {
                return@withLock
            }
        }
        if (notify && manager.areNotificationsEnabled())
            prefs.edit().putLong(account, maxOf(seen, latest)).apply()
    }
}
