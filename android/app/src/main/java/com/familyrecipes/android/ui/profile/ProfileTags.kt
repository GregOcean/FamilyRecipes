package com.familyrecipes.android.ui.profile

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.SharedTag
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp

/** 便利贴风格的家庭标签：方角纸片、完整细描边、红色图钉。 */
object ProfileTags {
    private fun colors() = intArrayOf(
        0xFFF5D8C3.toInt(),
        0xFFF2E3BB.toInt(),
        0xFFDCE8D0.toInt(),
        0xFFEAD8DC.toInt(),
        0xFFF0DCB9.toInt()
    )

    fun attach(parent: LinearLayout, tags: List<SharedTag>) {
        parent.removeAllViews()
        val flow = TagFlowLayout(parent.context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            clipChildren = false
            clipToPadding = false
            setPadding(0, parent.context.dp(2), 0, parent.context.dp(4))
        }
        val palette = colors()
        tags.forEachIndexed { index, tag ->
            flow.addView(note(parent.context, tag, palette[index % palette.size]))
        }
        parent.addView(flow)
    }

    fun note(context: Context, tag: SharedTag, fill: Int): StickyNote {
        val note = StickyNote(context, fill).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val words = TextView(context).apply {
            text = tag.text
            textSize = 14.5f
            setTextColor(Ui.ink)
            typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
            maxLines = 2
            maxWidth = context.dp(178)
            ellipsize = android.text.TextUtils.TruncateAt.END
            setLineSpacing(context.dp(2).toFloat(), 1.0f)
        }
        note.addView(words)
        val author = if (tag.authorId == PreferenceManager.userId)
            context.getString(R.string.recipe_preference_you) else tag.authorName
        val meta = TextView(context).apply {
            text = context.getString(R.string.profile_tag_by, author, tag.groupName)
            textSize = 10f
            setTextColor(Ui.primaryDark)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.START
            setPadding(0, context.dp(3), 0, 0)
        }
        note.addView(meta)
        return note
    }

    /** 方角便签：自绘边框保证四边都可见，并在顶部钉一枚红色图钉。 */
    class StickyNote(context: Context, private val fill: Int) : LinearLayout(context) {
        private val density = resources.displayMetrics.density
        private fun d(v: Float) = (v * density).toFloat()

        init {
            orientation = VERTICAL
            setWillNotDraw(false)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 0f
                setColor(fill)
            }
            elevation = d(2f)
            setPadding(context.dp(10), context.dp(18), context.dp(10), context.dp(8))
            minimumWidth = context.dp(104)
            minimumHeight = context.dp(64)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val stroke = kotlin.math.max(1f, d(1.1f))
            val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke
                color = Ui.outline
            }
            canvas.drawRect(
                stroke / 2f,
                stroke / 2f,
                width.toFloat() - stroke / 2f,
                height.toFloat() - stroke / 2f,
                border)
            drawPin(canvas)
        }

        private fun drawPin(canvas: Canvas) {
            val cx = width / 2f
            val cy = d(7f)
            val radius = d(4f)
            val stem = Path().apply {
                moveTo(cx - d(1.3f), cy + d(2.2f))
                lineTo(cx + d(1.3f), cy + d(2.2f))
                lineTo(cx + d(0.2f), cy + d(9f))
                lineTo(cx - d(0.2f), cy + d(9f))
                close()
            }
            canvas.drawPath(stem, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(122, 51, 40)
            })
            canvas.drawCircle(cx + d(0.8f), cy + d(0.8f), radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(143, 46, 34)
            })
            canvas.drawCircle(cx, cy, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(194, 70, 51)
            })
            canvas.drawCircle(cx - d(1.3f), cy - d(1.3f), d(1.1f), Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(210, 255, 244, 232)
            })
        }
    }
}
