package com.familyrecipes.android.data.local

import android.content.Context
import android.content.SharedPreferences
import com.familyrecipes.android.BuildConfig
import org.json.JSONArray
import org.json.JSONObject

/**
 * SharedPreferences管理类（含本机历史登录账号记忆与一键多账号切换）
 */
object PreferenceManager {
    private const val PREF_NAME = "family_recipes_prefs"
    private const val KEY_TOKEN = "auth_token"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_USER_EMAIL = "user_email"
    private const val KEY_USER_NAME = "user_name"
    private const val KEY_BASE_URL = "base_url"
    private const val KEY_CURRENT_KITCHEN = "current_kitchen"
    private const val KEY_CURRENT_KITCHEN_ID = "current_kitchen_id"

    data class SavedAccount(
        val userId: Long,
        val email: String,
        val username: String,
        val token: String? = null,
        val lastUsedAt: Long = System.currentTimeMillis()
    )

    private lateinit var prefs: SharedPreferences
    private val sessionChanges = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val sessionRevision: kotlinx.coroutines.flow.StateFlow<Long> = sessionChanges

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    var authToken: String?
        get() = prefs.getString(KEY_TOKEN, null)
        set(value) = prefs.edit().putString(KEY_TOKEN, value).apply()

    var userId: Long
        get() = prefs.getLong(KEY_USER_ID, 0)
        set(value) = prefs.edit().putLong(KEY_USER_ID, value).apply()

    var userEmail: String?
        get() = prefs.getString(KEY_USER_EMAIL, null)
        set(value) = prefs.edit().putString(KEY_USER_EMAIL, value).apply()

    var userName: String?
        get() = prefs.getString(KEY_USER_NAME, null)
        set(value) {
            prefs.edit().putString(KEY_USER_NAME, value).apply()
            if (userId > 0 && !value.isNullOrBlank()) {
                upsertSavedAccount(
                    SavedAccount(
                        userId = userId,
                        email = userEmail.orEmpty(),
                        username = value,
                        token = authToken
                    )
                )
            }
        }

    var achievementToasts: Boolean
        get() = prefs.getBoolean("achievement_toasts", true)
        set(value) = prefs.edit().putBoolean("achievement_toasts", value).apply()

    var recipeViewMode: String
        get() = prefs.getString("recipe_view_mode", "grid")?.takeIf { it in setOf("grid", "list", "compact") } ?: "grid"
        set(value) = prefs.edit().putString("recipe_view_mode", value).apply()

    var baseUrl: String
        get() = prefs.getString(KEY_BASE_URL, BuildConfig.API_BASE_URL) ?: BuildConfig.API_BASE_URL
        set(value) = prefs.edit().putString(KEY_BASE_URL, value).apply()

    val environment: String
        get() = BuildConfig.ENVIRONMENT

    fun isLoggedIn(): Boolean = !authToken.isNullOrEmpty()

    private fun savedAccountsKey(): String = "saved_accounts:" + baseUrl.trimEnd('/')

    @Synchronized
    fun getSavedAccounts(): List<SavedAccount> {
        val list = readSavedAccountsInternal().toMutableList()
        // 兼容升级前的当前已登录账号：自动补入本机记忆列表
        if (isLoggedIn() && userId > 0) {
            val curEmail = userEmail.orEmpty()
            val curName = userName.orEmpty()
            if (list.none { it.userId == userId || (curEmail.isNotBlank() && it.email.equals(curEmail, ignoreCase = true)) }) {
                val seeded = SavedAccount(
                    userId = userId,
                    email = curEmail,
                    username = curName,
                    token = authToken,
                    lastUsedAt = System.currentTimeMillis()
                )
                list.add(0, seeded)
                writeSavedAccountsInternal(list)
            }
        }
        return list.sortedByDescending { it.lastUsedAt }
    }

    private fun readSavedAccountsInternal(): List<SavedAccount> {
        val raw = prefs.getString(savedAccountsKey(), null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val uid = o.optLong("userId", 0L)
                    val email = o.optString("email", "")
                    val username = o.optString("username", "")
                    val token = o.optString("token", "").takeIf { it.isNotBlank() }
                    val ts = o.optLong("lastUsedAt", 0L)
                    if (uid > 0L || email.isNotBlank() || username.isNotBlank()) {
                        add(SavedAccount(uid, email, username, token, ts))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeSavedAccountsInternal(accounts: List<SavedAccount>) {
        val arr = JSONArray()
        accounts.sortedByDescending { it.lastUsedAt }.take(10).forEach { a ->
            arr.put(
                JSONObject()
                    .put("userId", a.userId)
                    .put("email", a.email)
                    .put("username", a.username)
                    .put("token", a.token ?: "")
                    .put("lastUsedAt", a.lastUsedAt)
            )
        }
        prefs.edit().putString(savedAccountsKey(), arr.toString()).apply()
    }

    private fun upsertSavedAccount(entry: SavedAccount) {
        val list = readSavedAccountsInternal().toMutableList()
        val idx = list.indexOfFirst {
            (entry.userId > 0 && it.userId == entry.userId) ||
                (entry.email.isNotBlank() && it.email.equals(entry.email, ignoreCase = true))
        }
        val merged = if (idx >= 0) {
            val old = list.removeAt(idx)
            entry.copy(
                email = entry.email.ifBlank { old.email },
                username = entry.username.ifBlank { old.username }
            )
        } else entry
        list.add(0, merged)
        writeSavedAccountsInternal(list)
    }

    @Synchronized
    fun removeSavedAccount(targetUserId: Long, targetEmail: String) {
        val filtered = readSavedAccountsInternal().filterNot {
            (targetUserId > 0 && it.userId == targetUserId) ||
                (targetEmail.isNotBlank() && it.email.equals(targetEmail, ignoreCase = true))
        }
        writeSavedAccountsInternal(filtered)
    }

    @Synchronized
    fun clearSavedAccountToken(targetUserId: Long) {
        if (targetUserId <= 0) return
        val updated = readSavedAccountsInternal().map {
            if (it.userId == targetUserId) it.copy(token = null) else it
        }
        writeSavedAccountsInternal(updated)
    }

    /** 退出登录 / 401 失效：清除当前激活会话与该账号 token，但保留本机历史邮箱与用户名方便下次免输邮箱。 */
    @Synchronized
    fun clearUserData() {
        val outgoingId = this.userId
        val outgoingEmail = this.userEmail.orEmpty()
        val outgoingName = this.userName.orEmpty()
        if (outgoingId > 0 || outgoingEmail.isNotBlank()) {
            upsertSavedAccount(
                SavedAccount(
                    userId = outgoingId,
                    email = outgoingEmail,
                    username = outgoingName,
                    token = null,
                    lastUsedAt = System.currentTimeMillis()
                )
            )
        }
        ChatNotifications.clear(LocalStore.account)
        com.familyrecipes.android.websocket.WebSocketManager.getInstance().disconnect()
        prefs.edit().apply {
            remove("current_group_id")
            remove(KEY_CURRENT_KITCHEN)
            remove(KEY_CURRENT_KITCHEN_ID)
            remove(KEY_TOKEN)
            remove(KEY_USER_ID)
            remove(KEY_USER_EMAIL)
            remove(KEY_USER_NAME)
            apply()
        }
        sessionChanges.value += 1
    }

    /** 登录或一键切号：先保留原在线账号的有效 token 到本机账号池，再切换为目标账号。 */
    @Synchronized
    fun saveLoginInfo(token: String, userId: Long, email: String, userName: String) {
        if (this.userId > 0 && !this.authToken.isNullOrBlank() && this.userId != userId) {
            upsertSavedAccount(
                SavedAccount(
                    userId = this.userId,
                    email = this.userEmail.orEmpty(),
                    username = this.userName.orEmpty(),
                    token = this.authToken,
                    lastUsedAt = System.currentTimeMillis() - 1
                )
            )
        }
        if (this.userId != userId) {
            ChatNotifications.clear(LocalStore.account)
            prefs.edit()
                .remove(KEY_CURRENT_KITCHEN)
                .remove(KEY_CURRENT_KITCHEN_ID)
                .remove("current_group_id")
                .apply()
        }
        prefs.edit().apply {
            putString(KEY_TOKEN, token)
            putLong(KEY_USER_ID, userId)
            putString(KEY_USER_EMAIL, email)
            putString(KEY_USER_NAME, userName)
            apply()
        }
        upsertSavedAccount(
            SavedAccount(
                userId = userId,
                email = email,
                username = userName,
                token = token,
                lastUsedAt = System.currentTimeMillis()
            )
        )
        sessionChanges.value += 1
    }

    @Synchronized
    fun switchToSavedAccount(saved: SavedAccount): Boolean {
        val tok = saved.token?.takeIf { it.isNotBlank() } ?: return false
        saveLoginInfo(tok, saved.userId, saved.email, saved.username)
        return true
    }

    /** 修改密码后服务端签发新 token，旧 token 全部失效。 */
    @Synchronized
    fun updateToken(token: String) {
        prefs.edit().putString(KEY_TOKEN, token).apply()
        if (userId > 0) {
            upsertSavedAccount(
                SavedAccount(
                    userId = userId,
                    email = userEmail.orEmpty(),
                    username = userName.orEmpty(),
                    token = token,
                    lastUsedAt = System.currentTimeMillis()
                )
            )
        }
        sessionChanges.value += 1
    }

    /** 服务端滑动续期静默更新 token（不触发页面重建闪烁）。 */
    @Synchronized
    fun renewActiveToken(expectedOld: String, renewed: String) {
        if (authToken != expectedOld || renewed.isBlank() || renewed == expectedOld) return
        prefs.edit().putString(KEY_TOKEN, renewed).apply()
        if (userId > 0) {
            upsertSavedAccount(
                SavedAccount(
                    userId = userId,
                    email = userEmail.orEmpty(),
                    username = userName.orEmpty(),
                    token = renewed,
                    lastUsedAt = System.currentTimeMillis()
                )
            )
        }
    }

    /** A late 401 from an older session must never log out a newly signed-in account. */
    @Synchronized
    fun invalidateToken(expected: String) {
        if (authToken == expected) clearUserData()
    }

    var currentGroupId: Long?
        get() = prefs.getLong("current_group_id", -1).takeIf { it > 0 }
        set(value) { prefs.edit().putLong("current_group_id", value ?: -1).apply() }

    var currentKitchenName: String?
        get() = prefs.getString(KEY_CURRENT_KITCHEN, null)
        set(value) = prefs.edit().putString(KEY_CURRENT_KITCHEN, value).apply()

    var currentKitchenId: Long?
        get() {
            val id = prefs.getLong(KEY_CURRENT_KITCHEN_ID, -1)
            return if (id == -1L) null else id
        }
        set(value) = prefs.edit().putLong(KEY_CURRENT_KITCHEN_ID, value ?: -1).apply()

    fun saveCurrentKitchen(kitchenId: Long?, kitchenName: String?) {
        prefs.edit().apply {
            putLong(KEY_CURRENT_KITCHEN_ID, kitchenId ?: -1)
            putString(KEY_CURRENT_KITCHEN, kitchenName)
            apply()
        }
    }
}
