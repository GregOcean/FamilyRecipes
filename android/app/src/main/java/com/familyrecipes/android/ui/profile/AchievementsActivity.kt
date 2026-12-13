package com.familyrecipes.android.ui.profile

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.AchievementItem
import com.familyrecipes.android.data.model.AchievementsOverview
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 成就徽章墙：类似多邻国的彩色大徽章 + 进度环 + 解锁动效。 */
class AchievementsActivity : AppCompatActivity() {
    private lateinit var host: LinearLayout
    private lateinit var hero: LinearLayout
    private val isChinese get() = !com.familyrecipes.android.ui.design.UiStrings.isEnglish()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = Ui.box(this)
        setContentView(Ui.scroll(this, root))
        val heading = Ui.row(this)
        heading.addView(Ui.back(this) { finish() })
        heading.addView(Ui.text(this, getString(R.string.achievements_title), 24f, true))
        root.addView(heading)
        root.addView(Ui.text(this, getString(R.string.achievements_subtitle), 14f).apply { setTextColor(Ui.muted) })
        hero = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(hero)
        host = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(host)
        if (!PreferenceManager.isLoggedIn()) {
            host.addView(Ui.text(this, getString(R.string.achievements_login), 16f).apply { setTextColor(Ui.muted) })
            return
        }
        load(animate = true)
    }

    private fun load(animate: Boolean) {
        lifecycleScope.launch {
            try {
                val data = Ui.data(ApiClient.getService().achievements())
                render(data, animate)
                if (data.newUnlocks.isNotEmpty()) {
                    // 每次启动只提示一个，看到就标记已读，之后不再打扰
                    val code = data.newUnlocks.first()
                    val item = data.items.firstOrNull { it.code == code }
                    ApiClient.getService().markAchievementsSeen(com.familyrecipes.android.data.model.AchievementsSeenRequest(listOf(code)))
                    if (item != null) AchievementCelebration.show(this@AchievementsActivity, item, isChinese)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Ui.toast(this@AchievementsActivity, e) }
        }
    }

    private fun render(data: AchievementsOverview, animate: Boolean) {
        hero.removeAllViews()
        host.removeAllViews()
        val heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = Ui.run { this@AchievementsActivity.paperCard(0xFFFFFFFF.toInt(), 22, null) }
        }
        heroCard.addView(ProgressRing(this, data.unlockedCount, data.total), LinearLayout.LayoutParams(dp(96), dp(96)))
        val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        text.addView(Ui.text(this, getString(R.string.achievements_counter, data.unlockedCount, data.total), 22f, true))
        text.addView(Ui.text(this, getString(R.string.achievements_counter_hint), 13f).apply { setTextColor(Ui.muted) })
        heroCard.addView(text, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14) })
        hero.addView(heroCard)

        var shown = 0
        for (chunk in data.items.chunked(2)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { item ->
                val card = badgeCard(item)
                row.addView(card, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(10) })
                if (animate) {
                    card.alpha = 0f
                    card.scaleX = 0.85f
                    card.scaleY = 0.85f
                    card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                        .setStartDelay(60L * shown)
                        .setDuration(420)
                        .setInterpolator(OvershootInterpolator(1.4f))
                        .start()
                    shown++
                }
            }
            if (chunk.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginEnd = dp(10) })
            host.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
    }

    private fun badgeCard(item: AchievementItem): LinearLayout {
        val unlocked = item.unlocked
        val accent = runCatching { Color.parseColor(item.color) }.getOrDefault(Ui.blue)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(12), dp(16), dp(12), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(if (unlocked) blend(accent, 0xFFFDF8EE.toInt(), 0.14f) else 0xFFF3F4F5.toInt())
                if (!unlocked) setStroke(dp(1), 0x14000000)
            }
        }
        // 大圆徽章
        val disc = TextView(this).apply {
            text = if (unlocked) item.icon else "🔒"
            textSize = 34f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            // 未解锁的徽章统一灰阶，不用彩色，避免和已解锁的混在一起。
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, if (unlocked)
                intArrayOf(accent, blend(accent, Color.BLACK, 0.35f))
            else intArrayOf(0xFFC7CBD1.toInt(), 0xFF9AA0A6.toInt())).apply {
                shape = GradientDrawable.OVAL
                cornerRadius = dp(40).toFloat()
                setStroke(dp(3), if (unlocked) Color.WHITE else 0xFFF2F4F6.toInt())
            }
            elevation = dp(4).toFloat()
            alpha = 1f
        }
        card.addView(disc, LinearLayout.LayoutParams(dp(78), dp(78)))
        card.addView(Ui.text(this, if (isChinese) item.title else item.titleEn.ifBlank { item.title }, 16f, true)
            .apply {
                gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(2)); maxLines = 2
                if (!unlocked) setTextColor(0xFF7C8288.toInt())
            }, LinearLayout.LayoutParams(-1, -2))
        card.addView(Ui.text(this, if (isChinese) item.desc else item.descEn.ifBlank { item.desc }, 12f)
            .apply { gravity = Gravity.CENTER; setTextColor(Ui.muted); maxLines = 2; minHeight = dp(32) }, LinearLayout.LayoutParams(-1, -2))
        val label = if (unlocked) getString(R.string.achievements_unlocked)
            else getString(R.string.achievements_progress, item.progress, item.target)
        card.addView(Ui.text(this, label, 12f, true).apply {
            gravity = Gravity.CENTER
            setTextColor(if (unlocked) accent else Ui.muted)
            setPadding(dp(8), dp(2), dp(8), dp(2))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(if (unlocked) blend(accent, Color.WHITE, 0.82f) else 0x11000000)
            }
        }, LinearLayout.LayoutParams(-2, -2))
        return card
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun c(v: Int, s: Int) = ((v shr s) and 0xFF)
        val r = (c(a, 16) * (1 - t) + c(b, 16) * t).toInt()
        val g = (c(a, 8) * (1 - t) + c(b, 8) * t).toInt()
        val bl = (c(a, 0) * (1 - t) + c(b, 0) * t).toInt()
        return Color.rgb(r, g, bl)
    }
}

/** 顶部进度环。 */
private class ProgressRing(context: Context, private val done: Int, private val total: Int) : View(context) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x18000000; style = Paint.Style.STROKE; strokeWidth = 10f }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE8A33D.toInt(); style = Paint.Style.STROKE; strokeWidth = 10f }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2C2A26.toInt(); textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif", Typeface.BOLD); textSize = 34f
    }
    override fun onDraw(canvas: Canvas) {
        val pad = 8f + 5f
        val box = RectF(pad, pad, width - pad, height - pad)
        canvas.drawOval(box, track)
        val ratio = if (total <= 0) 0f else done.toFloat() / total
        canvas.drawArc(box, -90f, 360f * ratio, false, arc)
        canvas.drawText("$done/$total", width / 2f, height / 2f + text.textSize / 2.6f, text)
    }
}
