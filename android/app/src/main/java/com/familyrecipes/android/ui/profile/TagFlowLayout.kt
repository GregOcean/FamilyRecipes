package com.familyrecipes.android.ui.profile

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import com.familyrecipes.android.ui.design.Ui.dp

/** 简单的换行标签容器，用来摆放便利贴式标签。 */
class TagFlowLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : ViewGroup(context, attrs) {
    var gap: Int = context.dp(7)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available =
            (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight).coerceAtLeast(0)
        var rowWidth = 0
        var rowHeight = 0
        var totalHeight = paddingTop + paddingBottom
        var widest = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == GONE) continue
            child.measure(
                MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val width = child.measuredWidth.coerceAtMost(available)
            val height = child.measuredHeight
            if (rowWidth > 0 && rowWidth + gap + width > available) {
                totalHeight += rowHeight + gap
                widest = maxOf(widest, rowWidth)
                rowWidth = 0
                rowHeight = 0
            }
            rowWidth += (if (rowWidth == 0) 0 else gap) + width
            rowHeight = maxOf(rowHeight, height)
        }
        totalHeight += rowHeight
        widest = maxOf(widest, rowWidth) + paddingLeft + paddingRight
        setMeasuredDimension(
            resolveSize(widest, widthMeasureSpec),
            resolveSize(totalHeight, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val available = r - l - paddingLeft - paddingRight
        var x = paddingLeft
        var y = paddingTop
        var rowHeight = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == GONE) continue
            val width = child.measuredWidth
            val height = child.measuredHeight
            if (x > paddingLeft && x + width > paddingLeft + available) {
                x = paddingLeft
                y += rowHeight + gap
                rowHeight = 0
            }
            child.layout(x, y, x + width, y + height)
            x += width + gap
            rowHeight = maxOf(rowHeight, height)
        }
    }
}
