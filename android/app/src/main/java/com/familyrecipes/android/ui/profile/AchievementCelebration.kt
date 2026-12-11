package com.familyrecipes.android.ui.profile

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.LifecycleOwner
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.AchievementItem
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 解锁成就的庆祝弹窗：每次启动最多一条，看完即标记已读；设置里可以整体关掉。
 */
object AchievementCelebration {
    private var checkedThisRun = false

    fun maybeShow(activity: Activity) {
        if (checkedThisRun) return
        checkedThisRun = true
        if (!PreferenceManager.achievementToasts || !PreferenceManager.isLoggedIn()) return
        (activity as LifecycleOwner).lifecycleScope.launch {
            try {
                val data = Ui.data(ApiClient.getService().achievements())
                val code = data.newUnlocks.firstOrNull() ?: return@launch
                val item = data.items.firstOrNull { it.code == code } ?: return@launch
                ApiClient.getService().markAchievementsSeen(com.familyrecipes.android.data.model.AchievementsSeenRequest(listOf(code)))
                show(activity, item, activity.resources.configuration.locales[0].language == "zh")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* 成就提示失败不该打扰用户 */ }
        }
    }

    fun show(activity: Context, item: AchievementItem, chinese: Boolean) {
        val dialog = Dialog(activity).apply { window?.setGravity(Gravity.CENTER) }
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val accent = runCatching { Color.parseColor(item.color) }.getOrDefault(Ui.blue)
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(activity, 26), dp(activity, 26), dp(activity, 26), dp(activity, 20))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
                accent, blend(accent, Color.BLACK, 0.45f)
            )).apply { cornerRadius = dp(activity, 26).toFloat() }
        }
        card.addView(TextView(activity).apply {
            text = "✨"
            textSize = 18f
            gravity = Gravity.CENTER
        })
        val disc = TextView(activity).apply {
            text = item.icon
            textSize = 54f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
            }
            elevation = dp(activity, 8).toFloat()
        }
        card.addView(disc, LinearLayout.LayoutParams(dp(activity, 112), dp(activity, 112)))
        card.addView(Ui.text(activity, activity.getString(R.string.achievements_unlocked_celebration), 13f)
            .apply { setTextColor(0xCCFFFFFF.toInt()); gravity = Gravity.CENTER; setPadding(0, dp(activity, 12), 0, 0) })
        card.addView(Ui.text(activity, if (chinese) item.title else item.titleEn.ifBlank { item.title }, 24f, true)
            .apply { setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(0, dp(activity, 4), 0, 0) })
        card.addView(Ui.text(activity, if (chinese) item.desc else item.descEn.ifBlank { item.desc }, 14f)
            .apply { setTextColor(0xDDFFFFFF.toInt()); gravity = Gravity.CENTER; setPadding(0, dp(activity, 6), 0, dp(activity, 16)) })
        val button = TextView(activity).apply {
            text = activity.getString(R.string.achievements_celebrate_ok)
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(accent)
            setPadding(dp(activity, 26), dp(activity, 12), dp(activity, 26), dp(activity, 12))
            background = GradientDrawable().apply { cornerRadius = dp(activity, 24).toFloat(); setColor(Color.WHITE) }
            setOnClickListener { dialog.dismiss() }
        }
        card.addView(button, LinearLayout.LayoutParams(-2, -2))
        dialog.setContentView(card)
        // 圆角卡片铺在透明窗体上，不然会露出四方白底
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.65f)
            val metrics = activity.resources.displayMetrics
            setLayout((metrics.widthPixels * 0.84f).toInt(), android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.setOnShowListener {
            // 徽章轻轻跳一下，比直接出现更有惊喜感
            disc.scaleX = 0.4f
            disc.scaleY = 0.4f
            disc.animate().scaleX(1f).scaleY(1f).setDuration(600)
                .setInterpolator(OvershootInterpolator(2.2f)).start()
        }
        dialog.show()
    }

    private fun dp(c: Context, v: Int) = (c.resources.displayMetrics.density * v).toInt()

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun c(v: Int, s: Int) = ((v shr s) and 0xFF)
        val r = (c(a, 16) * (1 - t) + c(b, 16) * t).toInt()
        val g = (c(a, 8) * (1 - t) + c(b, 8) * t).toInt()
        val bl = (c(a, 0) * (1 - t) + c(b, 0) * t).toInt()
        return Color.rgb(r, g, bl)
    }
}
