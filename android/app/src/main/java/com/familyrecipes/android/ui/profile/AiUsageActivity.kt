package com.familyrecipes.android.ui.profile

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.model.MyAiUsageOverview
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.familyrecipes.android.util.AuthUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

/** 用户个人 AI Agent Token 消耗与估算费用看板。 */
class AiUsageActivity : AppCompatActivity() {
    private lateinit var content: LinearLayout

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (!AuthUtil.requireLogin(this)) {
            finish()
            return
        }
        val root = Ui.box(this)
        val header = Ui.row(this)
        header.addView(Ui.back(this) { finish() })
        header.addView(Ui.text(this, getString(R.string.ai_usage_title), 20f, true),
            LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(header)
        content = Ui.box(this, 0)
        root.addView(Ui.scroll(this, content), LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        load()
    }

    private fun load() {
        content.removeAllViews()
        content.addView(Ui.text(this, getString(R.string.ui_fb4ca1cf1b), 14f).apply { setTextColor(Ui.muted) })
        lifecycleScope.launch {
            try {
                val data = Ui.data(ApiClient.getService().myAiUsage())
                render(data)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                content.removeAllViews()
                content.addView(Ui.button(this@AiUsageActivity, Ui.errorMessage(this@AiUsageActivity, e)) { load() })
            }
        }
    }

    private fun featureLabel(code: String): String = when (code) {
        "recipe_agent" -> getString(R.string.ai_feature_recipe_agent)
        "receipt_text" -> getString(R.string.ai_feature_receipt_text)
        "receipt_vision" -> getString(R.string.ai_feature_receipt_vision)
        "item_vision" -> getString(R.string.ai_feature_item_vision)
        "chat_translate" -> getString(R.string.ai_feature_chat_translate)
        else -> code
    }

    private fun formatCost(cost: Double): String = String.format(Locale.ROOT, "¥%.4f", cost)
    private fun formatInt(n: Long): String = NumberFormat.getIntegerInstance().format(n)

    private fun render(data: MyAiUsageOverview) {
        content.removeAllViews()
        val summaryCard = Ui.card(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(14), dp(8), dp(14))
        }
        fun metricColumn(title: String, tokens: Long, cost: Double, sub: String): LinearLayout =
            Ui.box(this, 0).apply {
                setBackgroundColor(Color.TRANSPARENT)
                gravity = Gravity.CENTER
                addView(Ui.text(this@AiUsageActivity, title, 12.5f).apply {
                    setTextColor(Ui.muted); gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(4))
                })
                addView(Ui.text(this@AiUsageActivity, "${formatInt(tokens)} Tokens", 18f, true).apply {
                    setTextColor(Ui.ink); gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(2))
                })
                addView(Ui.text(this@AiUsageActivity, "$sub · ${formatCost(cost)}", 13f, true).apply {
                    setTextColor(Ui.primaryDark); gravity = Gravity.CENTER; setPadding(0, 0, 0, 0)
                })
            }

        summaryCard.addView(
            metricColumn(getString(R.string.ai_usage_month_label), data.monthTokens, data.monthCost, "CNY"),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        summaryCard.addView(View(this).apply { setBackgroundColor(Ui.outlineSoft) },
            LinearLayout.LayoutParams(1, dp(48)))
        summaryCard.addView(
            metricColumn(
                getString(R.string.ai_usage_total_label),
                data.totalTokens,
                data.totalCost,
                getString(R.string.ai_usage_calls_unit, data.totalCalls)
            ),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        content.addView(summaryCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        val quotaCard = Ui.card(this).apply {
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        quotaCard.addView(Ui.text(this, getString(R.string.ai_quota_today_title), 13.5f, true).apply {
            setTextColor(Ui.primaryDark)
            setPadding(0, 0, 0, dp(3))
        })
        quotaCard.addView(Ui.text(
            this,
            getString(
                R.string.ai_quota_today_summary,
                data.todayCalls,
                data.dailyCallLimit,
                data.todayVisionCalls,
                data.dailyVisionLimit,
                formatInt(data.todayTokens),
                formatInt(data.dailyTokenLimit.toLong())
            ),
            13.5f
        ).apply {
            setTextColor(Ui.ink)
            setPadding(0, 0, 0, 0)
        })
        content.addView(quotaCard, LinearLayout.LayoutParams(-1, -2))

        fun appendQuotaFootnote() {
            content.addView(Ui.text(
                this,
                getString(
                    R.string.ai_quota_subtle_note,
                    data.dailyCallLimit,
                    formatInt(data.dailyTokenLimit.toLong()),
                    data.dailyVisionLimit
                ),
                12f
            ).apply {
                setTextColor(Ui.muted)
                setPadding(dp(6), dp(14), dp(6), dp(12))
            })
        }

        if (data.byFeature.isEmpty() && data.recent.isEmpty()) {
            content.addView(Ui.text(this, getString(R.string.ai_usage_empty), 14f).apply {
                setTextColor(Ui.muted)
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(28), dp(16), dp(16))
            })
            appendQuotaFootnote()
            return
        }

        if (data.byFeature.isNotEmpty()) {
            content.addView(Ui.sectionHeader(this, getString(R.string.ai_usage_by_feature)))
            val featureCard = Ui.groupCard(this)
            data.byFeature.forEachIndexed { idx, f ->
                val row = Ui.row(this).apply { setPadding(dp(14), dp(11), dp(14), dp(11)) }
                val left = Ui.box(this, 0).apply { setBackgroundColor(Color.TRANSPARENT) }
                left.addView(Ui.text(this, featureLabel(f.feature), 15f, true).apply { setPadding(0, 0, 0, dp(2)) })
                left.addView(Ui.text(
                    this,
                    "${getString(R.string.ai_usage_calls_unit, f.calls)} · In ${formatInt(f.promptTokens)} / Out ${formatInt(f.completionTokens)}",
                    12.5f
                ).apply { setTextColor(Ui.muted); setPadding(0, 0, 0, 0) })
                row.addView(left, LinearLayout.LayoutParams(0, -2, 1f))

                val right = Ui.box(this, 0).apply {
                    setBackgroundColor(Color.TRANSPARENT)
                    gravity = Gravity.END
                }
                right.addView(Ui.text(this, "${formatInt(f.totalTokens)} T", 14.5f, true).apply {
                    gravity = Gravity.END; setPadding(0, 0, 0, dp(2))
                })
                right.addView(Ui.text(this, formatCost(f.estimatedCost), 12.5f).apply {
                    setTextColor(Ui.primaryDark); gravity = Gravity.END; setPadding(0, 0, 0, 0)
                })
                row.addView(right)
                featureCard.addView(row)
                if (idx < data.byFeature.lastIndex) {
                    featureCard.addView(View(this).apply { setBackgroundColor(Ui.outlineSoft) },
                        LinearLayout.LayoutParams(-1, 1).apply { marginStart = dp(14); marginEnd = dp(14) })
                }
            }
            content.addView(featureCard)
        }

        if (data.recent.isNotEmpty()) {
            content.addView(Ui.sectionHeader(this, getString(R.string.ai_usage_recent)))
            val recentCard = Ui.groupCard(this)
            data.recent.forEachIndexed { idx, r ->
                val row = Ui.row(this).apply { setPadding(dp(14), dp(10), dp(14), dp(10)) }
                val left = Ui.box(this, 0).apply { setBackgroundColor(Color.TRANSPARENT) }
                left.addView(Ui.text(this, featureLabel(r.feature), 14.5f, true).apply { setPadding(0, 0, 0, dp(2)) })
                left.addView(Ui.text(this, "${r.createdAt.orEmpty()} · ${r.model}", 12f).apply {
                    setTextColor(Ui.muted); setPadding(0, 0, 0, 0)
                })
                row.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(Ui.text(this, "${r.totalTokens} T · ${formatCost(r.estimatedCost)}", 13f, true).apply {
                    setTextColor(Ui.ink); setPadding(0, 0, 0, 0)
                })
                recentCard.addView(row)
                if (idx < data.recent.lastIndex) {
                    recentCard.addView(View(this).apply { setBackgroundColor(Ui.outlineSoft) },
                        LinearLayout.LayoutParams(-1, 1).apply { marginStart = dp(14); marginEnd = dp(14) })
                }
            }
            content.addView(recentCard)
        }
        appendQuotaFootnote()
    }
}
