package com.familyrecipes.android.ui.profile

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.SharedTag
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp

/** 便利贴风格的家庭标签：暖纸色、细描边、轻微斜贴。 */
object ProfileTags {
    private fun colors() = intArrayOf(Ui.pale, Ui.warm, Ui.green, Ui.purple, Ui.mustardSoft)

    fun attach(parent: LinearLayout, tags: List<SharedTag>) {
        parent.removeAllViews()
        val flow = TagFlowLayout(parent.context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val palette = colors()
        tags.forEachIndexed { index, tag ->
            flow.addView(note(parent.context, tag, palette[index % palette.size], index))
        }
        parent.addView(flow)
    }

    private fun note(context: Context, tag: SharedTag, fill: Int, index: Int): LinearLayout {
        val note = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(11), context.dp(9), context.dp(11), context.dp(8))
            background = with(Ui) { context.paperCard(fill, 9) }
            rotation = if (index % 2 == 0) -1.3f else 1.3f
            elevation = context.dp(1).toFloat()
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val words = TextView(context).apply {
            text = tag.text
            textSize = 14f
            setTextColor(Ui.ink)
            typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
            maxLines = 2
            maxWidth = context.dp(190)
            ellipsize = android.text.TextUtils.TruncateAt.END
            setLineSpacing(context.dp(1).toFloat(), 1.0f)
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
}
