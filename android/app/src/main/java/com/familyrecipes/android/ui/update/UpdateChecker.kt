package com.familyrecipes.android.ui.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.BuildConfig
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.familyrecipes.android.ui.design.Ui.paperCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 版本更新提示。
 *
 * 数据源是官网下载目录里的 /apk/release.json（由 publish-apk-only.sh 维护），
 * 所以每次发版只要换掉 APK 并更新 release.json，客户端下次启动就能感知到新版本。
 * 自动检查最多 6 小时一次；用户点「稍后」当天不再打扰，「跳过此版本」则直到下个版本都不再弹。
 */
object UpdateChecker {

    private const val PREFS = "app-update"
    private const val KEY_LAST_CHECK = "last_check_at"
    private const val KEY_SNOOZE_VERSION = "snooze_version"
    private const val KEY_SNOOZE_UNTIL = "snooze_until"
    private const val KEY_SKIPPED_VERSION = "skipped_version"

    private const val AUTO_INTERVAL_MS = 6 * 60 * 60 * 1000L      // 自动检查间隔
    private const val SNOOZE_MS = 18 * 60 * 60 * 1000L            // 「稍后」静默期
    private var promptShownInSession = false

    private data class Release(val version: String, val url: String?, val publishedAt: String?)

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    /** 下载站根地址：正式环境 api.familyrecipes.live → familyrecipes.live；QA/调试环境用同源。 */
    internal fun downloadOrigin(rawBase: String = PreferenceManager.baseUrl): String {
        val parsed = rawBase.trim().toHttpUrlOrNull() ?: return "https://familyrecipes.live"
        val host = parsed.host.removePrefix("api.")
        val defaultPort = (parsed.scheme == "https" && parsed.port == 443) || (parsed.scheme == "http" && parsed.port == 80)
        return if (defaultPort) "${parsed.scheme}://$host" else "${parsed.scheme}://$host:${parsed.port}"
    }

    internal fun releaseJsonUrl(rawBase: String = PreferenceManager.baseUrl) = "${downloadOrigin(rawBase)}/apk/release.json"

    private fun fetch(): Release? {
        val request = Request.Builder()
            .url(releaseJsonUrl())
            .header("Cache-Control", "no-store")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string() ?: return null
            val json = JSONObject(body)
            val version = json.optString("version").takeIf { it.isNotBlank() } ?: return null
            return Release(version, json.optString("url").takeIf { it.isNotBlank() }, json.optString("publishedAt").takeIf { it.isNotBlank() })
        }
    }

    /** 逐段比较 x.y.z，忽略后缀。 */
    private fun isNewer(latest: String, current: String): Boolean {
        val a = latest.trim().split(".")
        val b = current.trim().split(".")
        for (i in 0 until 3) {
            val x = a.getOrNull(i)?.toIntOrNull() ?: 0
            val y = b.getOrNull(i)?.toIntOrNull() ?: 0
            if (x != y) return x > y
        }
        return false
    }

    /** App 启动时调用：满足间隔就静默检查一次，有新版本才弹窗。 */
    fun maybePrompt(activity: AppCompatActivity) {
        if (promptShownInSession) return
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_LAST_CHECK, 0L) < AUTO_INTERVAL_MS) return
        if (prefs.getString(KEY_SKIPPED_VERSION, null) == null &&
            prefs.getString(KEY_SNOOZE_VERSION, null) != null &&
            now > prefs.getLong(KEY_SNOOZE_UNTIL, 0L)) {
            // 静默期结束后允许再提醒一次
        }
        activity.lifecycleScope.launch {
            val release = withContext(Dispatchers.IO) { runCatching { fetch() }.getOrNull() } ?: return@launch
            prefs.edit().putLong(KEY_LAST_CHECK, now).apply()
            val current = currentVersion()
            if (!isNewer(release.version, current)) return@launch
            if (prefs.getString(KEY_SKIPPED_VERSION, null) == release.version) return@launch
            if (prefs.getString(KEY_SNOOZE_VERSION, null) == release.version &&
                now < prefs.getLong(KEY_SNOOZE_UNTIL, 0L)) return@launch
            if (activity.isFinishing || activity.isDestroyed) return@launch
            promptShownInSession = true
            showDialog(activity, release, current)
        }
    }

    /** 设置页「检查更新」：主动查一次，给明确反馈。 */
    fun checkManually(activity: AppCompatActivity) {
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        activity.lifecycleScope.launch {
            val release = withContext(Dispatchers.IO) { runCatching { fetch() }.getOrNull() }
            if (release != null) {
                prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
            }
            val current = currentVersion()
            when {
                release == null -> Toast.makeText(activity, R.string.update_check_failed, Toast.LENGTH_SHORT).show()
                isNewer(release.version, current) -> {
                    prefs.edit().remove(KEY_SNOOZE_VERSION).remove(KEY_SKIPPED_VERSION).apply()
                    showDialog(activity, release, current)
                }
                else -> Toast.makeText(activity, activity.getString(R.string.update_is_latest, current), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showDialog(activity: AppCompatActivity, release: Release, current: String) {
        val c = activity
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val dialog = android.app.Dialog(c).apply { requestWindowFeature(Window.FEATURE_NO_TITLE) }
        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(22), c.dp(22), c.dp(22), c.dp(16))
            background = c.paperCard(Ui.surface, 24)
        }

        val badge = FrameLayout(c).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(Ui.iconSurface(R.drawable.ic_trophy))
            }
        }
        badge.addView(ImageView(c).apply {
            setImageResource(R.drawable.ic_trophy)
            imageTintList = android.content.res.ColorStateList.valueOf(Ui.iconColor(R.drawable.ic_trophy))
            setPadding(c.dp(15), c.dp(15), c.dp(15), c.dp(15))
        }, FrameLayout.LayoutParams(c.dp(60), c.dp(60), Gravity.CENTER))
        card.addView(LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(badge, LinearLayout.LayoutParams(c.dp(60), c.dp(60)).apply { marginEnd = c.dp(14) })
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(c, c.getString(R.string.update_available_title), 13f).apply {
                    setTextColor(Ui.muted)
                    setPadding(0, 0, 0, 0)
                })
                addView(Ui.text(c, getStringVersion(release.version), 26f, true).apply { setPadding(0, c.dp(2), 0, 0) })
                addView(Ui.text(c, c.getString(R.string.update_available_sub, release.version, current), 13f).apply {
                    setTextColor(Ui.muted)
                    setPadding(0, c.dp(2), 0, 0)
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })

        card.addView(Ui.text(c, c.getString(R.string.update_available_note), 14f).apply {
            setPadding(0, c.dp(14), 0, c.dp(8))
        })

        val buttons = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, c.dp(6), 0, 0)
        }
        buttons.addView(Ui.button(c, c.getString(R.string.update_later), false) {
            prefs.edit().putString(KEY_SNOOZE_VERSION, release.version)
                .putLong(KEY_SNOOZE_UNTIL, System.currentTimeMillis() + SNOOZE_MS).apply()
            dialog.dismiss()
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = c.dp(8) })
        buttons.addView(Ui.button(c, c.getString(R.string.update_now), true) {
            prefs.edit().remove(KEY_SNOOZE_VERSION).apply()
            dialog.dismiss()
            runCatching {
                c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("${downloadOrigin()}/"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(buttons)

        card.addView(Ui.text(c, c.getString(R.string.update_skip), 13f).apply {
            setTextColor(Ui.muted)
            gravity = Gravity.CENTER
            setPadding(0, c.dp(10), 0, c.dp(2))
            isFocusable = true
            setOnClickListener {
                prefs.edit().putString(KEY_SKIPPED_VERSION, release.version).apply()
                dialog.dismiss()
            }
        })

        dialog.setContentView(card)
        dialog.setCanceledOnTouchOutside(true)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.CENTER)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.55f)
        }
        dialog.setOnShowListener {
            val width = (c.resources.displayMetrics.widthPixels * 0.86f).toInt()
            dialog.window?.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    private fun getStringVersion(version: String) = "v$version"

    /** Debug 包的 versionName 带 -debug 后缀，提示用户时只显示正式版本号。 */
    private fun currentVersion() = BuildConfig.VERSION_NAME.substringBefore("-")
}
