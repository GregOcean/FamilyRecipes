package com.familyrecipes.android.data.local

import android.content.Context
import android.content.SharedPreferences
import com.familyrecipes.android.BuildConfig

/**
 * SharedPreferences管理类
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

    private lateinit var prefs: SharedPreferences
    private val sessionChanges = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val sessionRevision: kotlinx.coroutines.flow.StateFlow<Long> = sessionChanges

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    // Token相关
    var authToken: String?
        get() = prefs.getString(KEY_TOKEN, null)
        set(value) = prefs.edit().putString(KEY_TOKEN, value).apply()

    // 用户信息
    var userId: Long
        get() = prefs.getLong(KEY_USER_ID, 0)
        set(value) = prefs.edit().putLong(KEY_USER_ID, value).apply()

    var userEmail: String?
        get() = prefs.getString(KEY_USER_EMAIL, null)
        set(value) = prefs.edit().putString(KEY_USER_EMAIL, value).apply()

    var userName: String?
        get() = prefs.getString(KEY_USER_NAME, null)
        set(value) = prefs.edit().putString(KEY_USER_NAME, value).apply()

    /** 解锁成就时的庆祝弹窗总开关，默认开启。 */
    var achievementToasts: Boolean
        get() = prefs.getBoolean("achievement_toasts", true)
        set(value) = prefs.edit().putBoolean("achievement_toasts", value).apply()

    // 服务器地址 - 自动根据编译类型选择
    var baseUrl: String
        get() = prefs.getString(KEY_BASE_URL, BuildConfig.API_BASE_URL) ?: BuildConfig.API_BASE_URL
        set(value) = prefs.edit().putString(KEY_BASE_URL, value).apply()
    
    // 获取当前环境
    val environment: String
        get() = BuildConfig.ENVIRONMENT

    // 是否已登录
    fun isLoggedIn(): Boolean {
        return !authToken.isNullOrEmpty()
    }

    // 清除登录信息
    @Synchronized fun clearUserData() {
        com.familyrecipes.android.data.local.ChatNotifications.clear(LocalStore.account)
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

    // 保存登录信息
    @Synchronized fun saveLoginInfo(token: String, userId: Long, email: String, userName: String) {
        if (this.userId != userId) {
            com.familyrecipes.android.data.local.ChatNotifications.clear(LocalStore.account)
            prefs.edit().remove(KEY_CURRENT_KITCHEN).remove(KEY_CURRENT_KITCHEN_ID).remove("current_group_id").apply()
        }
        prefs.edit().apply {
            putString(KEY_TOKEN, token)
            putLong(KEY_USER_ID, userId)
            putString(KEY_USER_EMAIL, email)
            putString(KEY_USER_NAME, userName)
            apply()
        }
        sessionChanges.value += 1
    }

    /** 修改密码后服务端会签发新 token，旧 token 已全部失效。 */
    @Synchronized fun updateToken(token: String) {
        prefs.edit().putString(KEY_TOKEN, token).apply()
        sessionChanges.value += 1
    }

    /** A late 401 from an older session must never log out a newly signed-in account. */
    @Synchronized fun invalidateToken(expected: String) {
        if (authToken == expected) clearUserData()
    }
    
    var currentGroupId: Long?
        get() = prefs.getLong("current_group_id", -1).takeIf { it > 0 }
        set(value) { prefs.edit().putLong("current_group_id", value ?: -1).apply() }

    // 当前厨房信息
    var currentKitchenName: String?
        get() = prefs.getString(KEY_CURRENT_KITCHEN, null)
        set(value) = prefs.edit().putString(KEY_CURRENT_KITCHEN, value).apply()
    
    var currentKitchenId: Long?
        get() {
            val id = prefs.getLong(KEY_CURRENT_KITCHEN_ID, -1)
            return if (id == -1L) null else id
        }
        set(value) = prefs.edit().putLong(KEY_CURRENT_KITCHEN_ID, value ?: -1).apply()
    
    // 保存当前厨房
    fun saveCurrentKitchen(kitchenId: Long?, kitchenName: String?) {
        prefs.edit().apply {
            putLong(KEY_CURRENT_KITCHEN_ID, kitchenId ?: -1)
            putString(KEY_CURRENT_KITCHEN, kitchenName)
            apply()
        }
    }
}

