package com.familyrecipes.android.ui.profile

import android.app.Activity
import android.content.Intent
import android.widget.LinearLayout
import com.familyrecipes.android.R
import com.familyrecipes.android.data.model.SharedReactionRecipe
import com.familyrecipes.android.data.model.SharedReactions
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.familyrecipes.android.ui.recipe.RecipeDetailActivity

/** 喜欢 / 收藏 / 踩过的菜谱，个人主页和“我的偏好”共用。 */
object ProfileRecipes {
    fun render(activity: Activity, parent: LinearLayout, reactions: SharedReactions) {
        section(
            activity,
            parent,
            activity.getString(R.string.recipe_liked_recipes),
            reactions.liked,
            R.drawable.ic_heart_filled,
            Ui.primaryDark,
            activity.getString(R.string.recipe_liked_recipes_empty))
        section(
            activity,
            parent,
            activity.getString(R.string.profile_reactions_favorites),
            reactions.favorites,
            R.drawable.ic_star_filled,
            activity.getColor(R.color.icon_recipe),
            activity.getString(R.string.profile_reactions_empty_favorites))
        section(
            activity,
            parent,
            activity.getString(R.string.profile_reactions_disliked),
            reactions.disliked,
            R.drawable.ic_thumb_down_outline,
            Ui.primaryDark,
            activity.getString(R.string.profile_reactions_empty_disliked))
    }

    private fun section(
        activity: Activity,
        parent: LinearLayout,
        title: String,
        recipes: List<SharedReactionRecipe>,
        icon: Int,
        tint: Int,
        emptyText: String
    ) {
        val card = Ui.card(activity)
        val head = Ui.row(activity)
        head.addView(Ui.text(activity, title, 18f, true), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(Ui.text(activity, recipes.size.toString(), 12f).apply {
            setTextColor(Ui.muted)
            setPadding(0, 0, 0, 0)
        })
        card.addView(head)
        if (recipes.isEmpty()) {
            card.addView(Ui.text(activity, emptyText, 13f).apply {
                setTextColor(Ui.muted)
                setPadding(activity.dp(2), activity.dp(7), activity.dp(2), 0)
            })
        } else {
            recipes.forEach { recipe ->
                card.addView(
                    Ui.entry(activity, recipe.name, "", icon, tint, Ui.pale) {
                        activity.startActivity(
                            Intent(activity, RecipeDetailActivity::class.java)
                                .putExtra(RecipeDetailActivity.EXTRA_RECIPE_ID, recipe.id))
                    },
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(6) })
            }
        }
        parent.addView(card)
    }
}
