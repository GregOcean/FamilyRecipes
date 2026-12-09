package com.familyrecipes.android.util

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.StapleMatch
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.familyrecipes.android.ui.fridge.StaplesActivity
import kotlinx.coroutines.CancellationException

/** 菜谱食材与当前厨房常用品的轻量匹配。 */
object StapleMatcher {
    suspend fun load(ingredientIds: Collection<Long?>): Map<Long, List<StapleMatch>> {
        val kitchen = PreferenceManager.currentKitchenId ?: return emptyMap()
        if (!PreferenceManager.isLoggedIn()) return emptyMap()
        val ids = ingredientIds.filterNotNull().filter { it > 0L }.distinct().take(100)
        if (ids.isEmpty()) return emptyMap()
        return try {
            Ui.data(ApiClient.getService().matchStaples(kitchen, ids))
                .filter { it.ingredientId != null }
                .groupBy { it.ingredientId!! }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun badge(context: Context, match: StapleMatch): TextView {
        val fills = listOf(Ui.green, Ui.purple, Ui.mustardSoft, Ui.pale)
        val seed = (match.ingredientId ?: match.id).hashCode()
        val fill = fills[(seed and Int.MAX_VALUE) % fills.size]
        return TextView(context).apply {
            text = context.getString(R.string.staple_match_badge)
            textSize = 11f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
            setTextColor(Ui.primaryDark)
            isClickable = true
            isFocusable = true
            minHeight = context.dp(26)
            minimumHeight = context.dp(26)
            setPadding(context.dp(8), context.dp(2), context.dp(8), context.dp(2))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = context.dp(13).toFloat()
                setColor(fill)
                setStroke(1, Ui.outlineSoft)
            }
            val label = match.brand.ifBlank { match.name }
            contentDescription = context.getString(R.string.staple_match_open, label)
            setOnClickListener { open(context, match) }
        }
    }

    /** 每个食材行只放一个入口；多个匹配时按后端排序取最近更新的那个。 */
    fun attach(context: Context, hosts: List<LinearLayout>, match: StapleMatch) {
        hosts.forEach { host ->
            if (host.childCount == 0) host.addView(badge(context, match))
        }
    }

    private fun open(context: Context, match: StapleMatch) {
        context.startActivity(
            Intent(context, StaplesActivity::class.java)
                .putExtra("staple_id", match.id)
        )
    }
}
