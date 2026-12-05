package com.familyrecipes.android.ui.recipe

import android.content.Context
import com.familyrecipes.android.data.model.Recipe
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/** 本地并行做菜会话：最多 5 道，切换时保留每道菜的当前步骤。 */
object CookingSessionStore {
    const val MAX_RECIPES = 5
    private const val PREFS = "cooking_session"
    private const val KEY_ITEMS = "items"
    private const val KEY_SELECTED = "selected_recipe_id"
    private val gson = Gson()
    private val type = object : TypeToken<List<Item>>() {}.type

    data class Item(
        val recipeId: Long = 0L,
        val recipeName: String = "",
        val coverImage: String? = null,
        val currentStep: Int = 0,
        val totalSteps: Int = 0,
        val addedAt: Long = 0L,
        val updatedAt: Long = 0L
    )

    enum class AddResult { ADDED, UPDATED, FULL }

    @Synchronized
    fun items(context: Context): List<Item> {
        val raw = prefs(context).getString(KEY_ITEMS, null) ?: return emptyList()
        return runCatching { gson.fromJson<List<Item>>(raw, type) }
            .getOrNull().orEmpty()
            .filter { it.recipeId > 0L }
            .sortedBy { it.addedAt }
    }

    @Synchronized
    fun selectedId(context: Context): Long =
        prefs(context).getLong(KEY_SELECTED, 0L)

    @Synchronized
    fun addOrUpdate(
        context: Context,
        recipe: Recipe,
        totalSteps: Int,
        initialStep: Int? = null
    ): AddResult {
        val id = recipe.id ?: return AddResult.FULL
        val list = items(context).toMutableList()
        val existing = list.indexOfFirst { it.recipeId == id }
        val step = initialStep?.coerceAtLeast(0)
            ?: if (existing >= 0) list[existing].currentStep else 0
        val addedAt = if (existing >= 0) list[existing].addedAt else System.currentTimeMillis()
        val item = Item(
            recipeId = id,
            recipeName = recipe.name,
            coverImage = recipe.coverImage,
            currentStep = if (totalSteps > 0) step.coerceAtMost(totalSteps - 1) else 0,
            totalSteps = totalSteps,
            addedAt = addedAt,
            updatedAt = System.currentTimeMillis()
        )
        if (existing >= 0) {
            list[existing] = item
            save(context, list, id)
            return AddResult.UPDATED
        }
        if (list.size >= MAX_RECIPES) return AddResult.FULL
        list.add(item)
        save(context, list, id)
        return AddResult.ADDED
    }

    @Synchronized
    fun select(context: Context, recipeId: Long) {
        val list = items(context)
        if (list.none { it.recipeId == recipeId }) return
        prefs(context).edit().putLong(KEY_SELECTED, recipeId).apply()
    }

    @Synchronized
    fun updateStep(context: Context, recipeId: Long, step: Int) {
        val list = items(context).toMutableList()
        val index = list.indexOfFirst { it.recipeId == recipeId }
        if (index < 0) return
        val item = list[index]
        val bounded = if (item.totalSteps > 0) step.coerceIn(0, item.totalSteps - 1) else step.coerceAtLeast(0)
        if (item.currentStep == bounded) return
        list[index] = item.copy(currentStep = bounded, updatedAt = System.currentTimeMillis())
        save(context, list, recipeId)
    }

    @Synchronized
    fun remove(context: Context, recipeId: Long) {
        val list = items(context).filterNot { it.recipeId == recipeId }
        val selected = if (selectedId(context) == recipeId) list.lastOrNull()?.recipeId ?: 0L else selectedId(context)
        prefs(context).edit()
            .putString(KEY_ITEMS, gson.toJson(list))
            .putLong(KEY_SELECTED, selected)
            .apply()
    }

    @Synchronized
    fun clear(context: Context) {
        prefs(context).edit().remove(KEY_ITEMS).remove(KEY_SELECTED).apply()
    }

    private fun save(context: Context, list: List<Item>, selected: Long) {
        prefs(context).edit()
            .putString(KEY_ITEMS, gson.toJson(list))
            .putLong(KEY_SELECTED, selected)
            .apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
