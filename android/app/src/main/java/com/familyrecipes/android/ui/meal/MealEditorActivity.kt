package com.familyrecipes.android.ui.meal

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.*
import com.familyrecipes.android.data.model.*
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.familyrecipes.android.ui.design.UiStrings
import com.familyrecipes.android.ui.recipe.RecipePickerActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.gson.Gson
import kotlinx.coroutines.*

/**
 * 统一餐次菜单与备菜编辑台：
 * - 同一张贴纸在「点菜中 → 备菜中（显示响应人） → 已做完 ✓」三态间原地流转，绝不克隆新贴纸；
 * - 共享厨房全体群成员均可协同加菜、改菜、匹配菜谱与勾选采购单；
 * - 进入备菜且有采购单后新加的菜，自动提示「新加 · 待核对食材」并提供一键「补入采购单」。
 */
class MealEditorActivity : AppCompatActivity() {
    private val account = LocalStore.account
    private lateinit var key: String
    private lateinit var root: LinearLayout
    private lateinit var title: EditText
    private lateinit var dishList: LinearLayout
    private lateinit var date: EditText
    private lateinit var textAdd: EditText
    private lateinit var shoppingList: LinearLayout
    private lateinit var statusPill: TextView
    private var meal = ""
    private var ready = false
    private var busy = false
    private var saved = false
    private var hasDraft = false
    private var rawDraft = ""
    private var linkingDish = -1
    private lateinit var model: MealArrangement

    private val linkPicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            if (r.resultCode == Activity.RESULT_OK && linkingDish >= 0) {
                val id = r.data?.getLongExtra("recipe_id", 0) ?: 0L
                val index = linkingDish
                linkingDish = -1
                if (id > 0 && index in model.dishes.indices) {
                    saved = false
                    model = model.copy(dishes = model.dishes.mapIndexed { i, dish ->
                        if (i == index) dish.copy(recipeId = id) else dish
                    })
                    renderDishes()
                    draft()
                }
            }
        }

    private val picker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            if (r.resultCode == Activity.RESULT_OK) {
                val added =
                    Gson()
                        .fromJson(r.data?.getStringExtra("dishes"), Array<MealDish>::class.java)
                        .orEmpty()
                        .toList()
                lifecycleScope.launch {
                    while (!ready) delay(25)
                    saved = false
                    if (added.isNotEmpty() && ::textAdd.isInitialized) {
                        val raw = textAdd.text?.toString().orEmpty()
                        val parts = raw.split('\n', '、', '，', ',', '；', ';').map { it.trim() }.filter { it.isNotBlank() }
                        val tail = parts.lastOrNull()
                        if (!tail.isNullOrBlank() && added.any { it.name.contains(tail, ignoreCase = true) }) {
                            val remaining = parts.dropLast(1).joinToString("、")
                            textAdd.setText(remaining)
                            textAdd.setSelection(remaining.length)
                        }
                    }
                    val preppingWithShopping = model.kind == "prep" && model.shopping.isNotEmpty()
                    val flaggedAdded = added.map { d ->
                        if (preppingWithShopping && d.ingredients.isNullOrEmpty()) d.copy(addedAfterPrep = true) else d
                    }
                    model = model.copy(dishes = MealDefaults.mergeDishes(model.dishes, flaggedAdded))
                    renderDishes()
                    refreshStatusHeader()
                    draft()
                }
            }
        }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val id =
            intent.getLongExtra("meal_id", 0).takeIf { it > 0 }
                ?: intent.data?.lastPathSegment?.toLongOrNull()
        val kitchenId =
            intent.getLongExtra("kitchen_id", 0).takeIf { it > 0 } ?: PreferenceManager.currentKitchenId
        val kind = intent.getStringExtra("kind") ?: "prep"
        key =
            intent.getStringExtra("draft_key")
                ?: state?.getString("key")
                ?: if (id != null) "meal:$id" else "meal:new:${kitchenId ?: 0}:$kind"
        model = MealArrangement(id = id, kitchenId = kitchenId, kind = kind)
        root = Ui.box(this)
        setContentView(Ui.scroll(this, root))
        root.addView(Ui.text(this, UiStrings.s(R.string.ui_fb4ca1cf1b)))

        lifecycleScope.launch {
            try {
                DraftWrites.flush()
                val stored = LocalStore.instance.records().get(account, "draft", key)
                if (id != null) {
                    // 已保存的共享贴纸：优先拉服务端最新 revision 与家人新增菜品，离线时才回退本地草稿
                    val remote = runCatching { Ui.data(ApiClient.getService().meal(id, original = false)) }.getOrNull()
                    if (remote != null) {
                        val localDraft = stored?.let { runCatching { Gson().fromJson(it, MealArrangement::class.java) }.getOrNull() }
                        model = if (localDraft != null && localDraft.dishes.isNotEmpty()) {
                            remote.copy(dishes = MealDefaults.mergeDishes(remote.dishes, localDraft.dishes))
                        } else {
                            remote
                        }
                    } else if (stored != null) {
                        hasDraft = true
                        model = Gson().fromJson(stored, MealArrangement::class.java)
                    } else {
                        model = Ui.data(ApiClient.getService().meal(id, original = false))
                    }
                } else if (stored != null) {
                    hasDraft = true
                    model = Gson().fromJson(stored, MealArrangement::class.java)
                } else {
                    val next = MealDefaults.next(java.time.LocalDateTime.now())
                    model = model.copy(
                        title = "${next.date} - ${UiStrings.domain(next.meal)}",
                        mealDate = next.date.toString(),
                        meal = next.meal
                    )
                }

                intent.getStringExtra("recipe_name")?.let {
                    if (model.dishes.isEmpty()) {
                        model = model.copy(
                            dishes = listOf(
                                MealDish(
                                    intent.getLongExtra("recipe_id", 0).takeIf { it > 0 },
                                    it
                                )
                            )
                        )
                    }
                }
                intent.getStringExtra("prefill_dishes")?.let { jsonStr ->
                    val batchDishes = runCatching {
                        Gson().fromJson(jsonStr, Array<MealDish>::class.java).orEmpty().toList()
                    }.getOrDefault(emptyList())
                    if (batchDishes.isNotEmpty()) {
                        model = model.copy(dishes = MealDefaults.mergeDishes(model.dishes, batchDishes))
                    }
                }
                rawDraft =
                    if (stored == null) intent.getStringExtra("prefill_text").orEmpty()
                    else LocalStore.instance.records().get(account, "draft", "text:$key").orEmpty()
                draw()
                if (stored == null && rawDraft.isNotBlank()) {
                    textAdd.setText(rawDraft)
                    addFromText()
                } else if (stored != null) {
                    val prefill = intent.getStringExtra("prefill_text").orEmpty().trim()
                    if (prefill.isNotBlank() && prefill != rawDraft.trim()) {
                        rawDraft = (rawDraft.trim() + "\n" + prefill).trim()
                        textAdd.setText(prefill)
                        addFromText()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                root.removeAllViews()
                root.addView(Ui.text(this@MealEditorActivity, Ui.errorMessage(this@MealEditorActivity, e)))
                root.addView(Ui.back(this@MealEditorActivity) { finish() })
            }
        }
    }

    override fun onSaveInstanceState(b: Bundle) {
        super.onSaveInstanceState(b)
        b.putString("key", key)
    }

    private fun sectionTitle(value: String): TextView =
        Ui.text(this, value, 20f, true).apply { setPadding(0, dp(14), 0, dp(2)) }

    private fun currentStatusText(): String {
        val allCooked = model.dishes.isNotEmpty() && model.dishes.all { it.cooked }
        return when {
            allCooked -> getString(R.string.fridge_sticker_status_cooked)
            model.kind == "prep" -> {
                if (model.personalKitchen != true && !model.responderName.isNullOrBlank()) {
                    getString(R.string.fridge_sticker_status_prep_by, model.responderName)
                } else {
                    getString(R.string.fridge_sticker_status_prep)
                }
            }
            else -> getString(R.string.fridge_sticker_status_order)
        }
    }

    private fun refreshStatusHeader() {
        if (::statusPill.isInitialized) {
            statusPill.text = currentStatusText()
        }
    }

    private fun draw() {
        ready = false
        root.removeAllViews()
        val heading = Ui.row(this).apply { gravity = Gravity.CENTER_VERTICAL }
        heading.addView(Ui.back(this) { finish() })
        heading.addView(
            Ui.text(this, getString(R.string.menu_title), 21f, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        statusPill = TextView(this).apply {
            text = currentStatusText()
            textSize = 12f
            setTextColor(Ui.primaryDark)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                setColor(Ui.pale)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Ui.outline)
            }
        }
        heading.addView(statusPill, LinearLayout.LayoutParams(-2, -2))
        if (model.kind != "prep" && model.id != null) {
            heading.addView(
                Ui.pillButton(this, getString(R.string.meal_claim_prep_btn)) { claimPrepInPlace() },
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) }
            )
        }
        root.addView(heading)

        title = Ui.field(this, UiStrings.s(R.string.ui_8ee9f276a6), model.title)
        root.addView(title)

        root.addView(Ui.text(this, getString(R.string.menu_details), 13f, true).apply {
            setTextColor(Ui.muted)
            setPadding(0, 0, 0, dp(4))
        })
        date = Ui.field(this, getString(R.string.review_date_hint), model.mealDate.orEmpty()).apply {
            isFocusable = false
            setOnClickListener {
                val current = runCatching { java.time.LocalDate.parse(text.toString()) }.getOrDefault(java.time.LocalDate.now())
                val pickerDialog = android.app.DatePickerDialog(this@MealEditorActivity, { _, year, month, day ->
                    setText(java.time.LocalDate.of(year, month + 1, day).toString())
                }, current.year, current.monthValue - 1, current.dayOfMonth)
                pickerDialog.setButton(android.content.DialogInterface.BUTTON_NEUTRAL, getString(R.string.review_clear_date)) { _, _ -> setText("") }
                pickerDialog.show()
            }
        }
        meal = model.meal.orEmpty()
        val meals = listOf("", "早餐", "午餐", "晚餐", "夜宵", "加餐")
        val labels = listOf(
            UiStrings.s(R.string.ui_7dc2d8a222),
            UiStrings.s(R.string.enum_edb33656),
            UiStrings.s(R.string.enum_3cc4b779),
            UiStrings.s(R.string.enum_96a6ae14),
            UiStrings.s(R.string.meal_slot_latenight),
            UiStrings.s(R.string.enum_601c4270)
        )
        val select = Ui.select(this, labels, meals.indexOf(meal).coerceAtLeast(0)) {
            meal = if (it == 0) "" else meals[it]
            if (ready) saved = false
            draft()
        }
        val schedule = Ui.card(this).apply { setPadding(dp(12), dp(10), dp(12), dp(10)) }
        val scheduleRow = Ui.row(this)
        scheduleRow.addView(date, LinearLayout.LayoutParams(0, -2, 1.15f).apply { marginEnd = dp(8) })
        scheduleRow.addView(select, LinearLayout.LayoutParams(0, -2, 1f))
        schedule.addView(scheduleRow)
        root.addView(schedule, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })

        // 菜品清单（直接在标题栏提供「✓ 整顿做完」按钮 + 每行左侧复选框一键勾做完）
        val dishHead = Ui.row(this).apply { gravity = Gravity.CENTER_VERTICAL }
        dishHead.addView(
            sectionTitle(getString(R.string.meal_dish_list)).apply { setPadding(0, dp(12), 0, dp(2)) },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        if (model.id != null && model.dishes.isNotEmpty()) {
            val allCooked = model.dishes.all { it.cooked }
            dishHead.addView(
                Ui.pillButton(
                    this,
                    getString(if (allCooked) R.string.meal_uncomplete_all_btn else R.string.meal_complete_all_btn)
                ) { completeEntireMeal(!allCooked) },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
            )
        }
        dishHead.addView(
            Ui.pillButton(this, getString(R.string.meal_auto_link_short)) { autoLinkDishes() },
            LinearLayout.LayoutParams(-2, -2)
        )
        root.addView(dishHead)
        dishList = Ui.box(this, 0)
        root.addView(dishList)
        renderDishes()

        // 文字快捷加菜 + 从菜谱选择（带已有关键词搜索并以列表模式打开）
        textAdd = Ui.field(this, getString(R.string.menu_input_hint), rawDraft, multi = true).apply {
            minLines = 2
            doAfterTextChanged { rawDraft = it.toString(); if (ready) DraftWrites.put(account, "text:$key", rawDraft) }
        }
        root.addView(textAdd)
        val addRow = Ui.row(this).apply { gravity = Gravity.END }
        addRow.addView(Ui.pillButton(this, getString(R.string.meal_pick_recipe_short)) {
            val prefillQuery = textAdd.text?.toString()
                ?.split('\n', '、', '，', ',', '；', ';')
                ?.lastOrNull { it.isNotBlank() }
                ?.substringBefore(':')
                ?.substringBefore('：')
                ?.trim()
                .orEmpty()
            picker.launch(
                Intent(this, RecipePickerActivity::class.java).apply {
                    if (prefillQuery.isNotEmpty()) putExtra("query", prefillQuery)
                }
            )
        })
        addRow.addView(android.view.View(this), LinearLayout.LayoutParams(0, 1, 1f))
        addRow.addView(
            Ui.pillButton(this, getString(R.string.meal_add_to_list)) { addFromText() },
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) }
        )
        root.addView(addRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        // 采购清单始终对全员开放：一旦生成或添加采购项，自动推进为「备菜中」状态
        root.addView(sectionTitle(getString(R.string.menu_shopping)))
        val shoppingSection = Ui.box(this, 0)
        root.addView(shoppingSection)
        shoppingSection.addView(
            Ui.pillButton(this, getString(R.string.meal_generate_short)) { generateIngredients() },
            LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(6) }
        )
        shoppingList = Ui.box(this, 0)
        shoppingSection.addView(shoppingList)
        renderShopping()

        val shopAddRow = Ui.row(this)
        val itemAdd = Ui.field(this, getString(R.string.meal_add_shopping_hint)).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) }
        }
        shopAddRow.addView(itemAdd)
        shopAddRow.addView(Ui.pillButton(this, getString(R.string.meal_add_short)) {
            val name = itemAdd.text.toString().trim()
            if (name.isNotBlank()) {
                saved = false
                model = model.copy(
                    kind = "prep",
                    shopping = mergeShopping(model.shopping, listOf(name))
                )
                itemAdd.setText("")
                renderShopping()
                refreshStatusHeader()
                draft()
            }
        })
        shoppingSection.addView(shopAddRow)

        listOf(title, date).forEach {
            it.doAfterTextChanged { if (ready && !busy) saved = false; draft() }
        }

        val actionRow = Ui.row(this).apply { gravity = Gravity.CENTER_VERTICAL }
        actionRow.addView(
            Ui.button(this, getString(R.string.meal_save_short), true) { save(false) },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) }
        )
        actionRow.addView(
            Ui.button(this, getString(R.string.meal_save_share), false) { save(true) },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(6) }
        )
        root.addView(actionRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        ready = true
    }

    private fun claimPrepInPlace() {
        val mealId = model.id ?: return
        if (busy) return
        busy = true
        lifecycleScope.launch {
            try {
                model = Ui.data(ApiClient.getService().claimMealPrep(mealId))
                saved = true
                draw()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@MealEditorActivity, e)
            } finally {
                busy = false
            }
        }
    }

    private fun completeEntireMeal(cooked: Boolean) {
        val mealId = model.id ?: return
        if (busy) return
        busy = true
        lifecycleScope.launch {
            try {
                val updated = Ui.data(ApiClient.getService().completeMeal(mealId, mapOf("cooked" to cooked)))
                model = model.copy(dishes = updated.dishes, revision = updated.revision)
                saved = true
                if (cooked) {
                    Toast.makeText(this@MealEditorActivity, R.string.meal_completed_toast, Toast.LENGTH_SHORT).show()
                }
                draw()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@MealEditorActivity, e)
            } finally {
                busy = false
            }
        }
    }

    private fun toggleDishCooked(index: Int, dish: MealDish) {
        val mealId = model.id ?: return
        lifecycleScope.launch {
            try {
                val updated = Ui.data(ApiClient.getService().markDishCooked(mealId, index, mapOf("cooked" to !dish.cooked)))
                model = model.copy(dishes = updated.dishes, revision = updated.revision)
                saved = true
                draw()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@MealEditorActivity, e)
            }
        }
    }

    private fun saveDishAsRecipe(index: Int) {
        val mealId = model.id ?: return
        lifecycleScope.launch {
            try {
                val result = Ui.data(ApiClient.getService().draftDishRecipe(mealId, index))
                val recipeId = result.recipeId ?: return@launch
                model = model.copy(dishes = model.dishes.mapIndexed { i, d ->
                    if (i == index) d.copy(recipeId = recipeId) else d
                })
                saved = false
                renderDishes()
                draft()
                Toast.makeText(this@MealEditorActivity, getString(R.string.meal_saved_as_recipe), Toast.LENGTH_SHORT).show()
                startActivity(
                    Intent(this@MealEditorActivity, com.familyrecipes.android.ui.recipe.RecipeDetailActivity::class.java)
                        .putExtra("recipe_id", recipeId)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@MealEditorActivity, e)
            }
        }
    }

    /** 一键把备菜后半途新加的某道菜补入采购清单。 */
    private fun fillSingleDishShopping(index: Int, dish: MealDish, editManualFallback: () -> Unit) {
        val rid = dish.recipeId
        if (rid == null) {
            editManualFallback()
            return
        }
        if (busy) return
        busy = true
        lifecycleScope.launch {
            try {
                val stock = Ui.data(ApiClient.getService().getFridgeItems(model.kitchenId, original = true))
                    .filter { it.status != "expired" }
                    .map { it.ingredientId }
                    .toSet()
                val items = Ui.data(ApiClient.getService().getRecipeDetail(rid))
                    .ingredients
                    .orEmpty()
                    .filter { it.ingredientId !in stock }
                    .map { "${it.ingredient?.name.orEmpty()} ${it.amount.orEmpty()}".trim() }
                    .filter { it.isNotBlank() }
                model = model.copy(
                    kind = "prep",
                    dishes = model.dishes.mapIndexed { i, d ->
                        if (i == index) d.copy(
                            ingredients = (d.ingredients.orEmpty() + items).distinct(),
                            addedAfterPrep = false
                        ) else d
                    },
                    shopping = mergeShopping(model.shopping, items)
                )
                saved = false
                renderDishes()
                renderShopping()
                refreshStatusHeader()
                draft()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@MealEditorActivity, e)
            } finally {
                busy = false
            }
        }
    }

    private fun renderDishes() {
        dishList.removeAllViews()
        val isPrep = model.kind == "prep"
        val sharedKitchen = model.personalKitchen != true
        val myId = PreferenceManager.userId

        model.dishes.forEachIndexed { index, dish ->
            val card = Ui.card(this).apply { setPadding(dp(12), dp(8), dp(12), dp(8)) }
            val row = Ui.row(this).apply { gravity = Gravity.CENTER_VERTICAL }
            // 直观复选框：无需点三个点菜单，点一下左框即可切换「已做完 ✓」
            val cookedCheck = CheckBox(this).apply {
                isChecked = dish.cooked
                buttonTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.icon_kitchen))
                minWidth = 0
                minimumWidth = 0
                setOnClickListener {
                    if (model.id != null) {
                        toggleDishCooked(index, dish)
                    } else {
                        model = model.copy(dishes = model.dishes.mapIndexed { i, d ->
                            if (i == index) d.copy(cooked = isChecked) else d
                        })
                        saved = false
                        renderDishes()
                        refreshStatusHeader()
                        draft()
                    }
                }
            }
            row.addView(cookedCheck, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            val info = Ui.box(this, 0).apply { setBackgroundColor(Color.TRANSPARENT) }

            val titleLine = buildString {
                append("${index + 1}. ${dish.name}")
                if (sharedKitchen && !dish.addedByName.isNullOrBlank()) {
                    append("  · ")
                    append(getString(R.string.fridge_dish_ordered_by, dish.addedByName))
                }
            }
            info.addView(Ui.text(this, titleLine, 17.5f, true).apply { setPadding(0, 0, 0, 2) })

            val summary = buildList {
                add(getString(if (dish.recipeId != null) R.string.meal_recipe_linked else R.string.meal_manual_dish))
                dish.ingredients.orEmpty().takeIf { it.isNotEmpty() }?.let { add(it.joinToString("、")) }
                if (isPrep && dish.ingredients.isNullOrEmpty()) add(getString(R.string.meal_no_ingredients))
                if (dish.cooked) add(getString(R.string.meal_dish_done))
            }.joinToString(" · ")
            info.addView(Ui.text(this, summary, 13f).apply {
                setTextColor(Ui.muted)
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, 0, 0, 0)
            })

            fun editIngredients() {
                val input = Ui.field(this, getString(R.string.meal_dish_ingredients), dish.ingredients.orEmpty().joinToString("、"), true)
                val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle(R.string.meal_dish_ingredients)
                    .setView(input)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok, null)
                    .create()
                dialog.setOnShowListener {
                    dialog.getButton(-1).setOnClickListener {
                        val items = parseIngredients(input.text.toString())
                        model = model.copy(
                            kind = if (items.isNotEmpty()) "prep" else model.kind,
                            dishes = model.dishes.mapIndexed { i, d ->
                                if (i == index) d.copy(ingredients = items, addedAfterPrep = false) else d
                            },
                            shopping = mergeShopping(model.shopping, items)
                        )
                        saved = false
                        renderDishes()
                        renderShopping()
                        refreshStatusHeader()
                        draft()
                        dialog.dismiss()
                    }
                }
                dialog.show()
            }

            // 备菜后半途追加的新菜：醒目提示「新加 · 待核对食材」+ 一键「补入采购单」
            if (dish.addedAfterPrep) {
                val alertRow = Ui.row(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(4), 0, 0)
                }
                alertRow.addView(TextView(this).apply {
                    text = getString(R.string.meal_added_after_prep_badge)
                    textSize = 12f
                    setTextColor(getColor(R.color.icon_plan))
                    paint.isFakeBoldText = true
                }, LinearLayout.LayoutParams(0, -2, 1f))
                alertRow.addView(Ui.pillButton(this, getString(R.string.meal_fill_shopping_btn)) {
                    fillSingleDishShopping(index, dish, ::editIngredients)
                })
                info.addView(alertRow)
            }

            row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))

            fun openRecipe() {
                startActivity(
                    Intent(this, com.familyrecipes.android.ui.recipe.RecipeDetailActivity::class.java)
                        .putExtra("recipe_id", dish.recipeId)
                )
            }

            fun rename() {
                val input = Ui.field(this, getString(R.string.meal_dish_name), dish.name)
                val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle(R.string.meal_rename_dish)
                    .setView(input)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok, null)
                    .create()
                dialog.setOnShowListener {
                    dialog.getButton(-1).setOnClickListener {
                        val name = input.text.toString().trim()
                        if (name.isBlank()) {
                            input.error = getString(R.string.meal_dish_name)
                            return@setOnClickListener
                        }
                        model = model.copy(dishes = model.dishes.mapIndexed { i, d -> if (i == index) d.copy(name = name) else d })
                        saved = false
                        renderDishes()
                        draft()
                        dialog.dismiss()
                    }
                }
                dialog.show()
            }

            fun confirmAndRemoveDish() {
                val doRemove = {
                    model = model.copy(dishes = model.dishes.filterIndexed { i, _ -> i != index })
                    saved = false
                    renderDishes()
                    renderShopping()
                    refreshStatusHeader()
                    draft()
                }
                val isOtherMemberDish = dish.addedBy != null && dish.addedBy != myId && !dish.addedByName.isNullOrBlank()
                if (isOtherMemberDish) {
                    MaterialAlertDialogBuilder(this)
                        .setMessage(getString(R.string.fridge_remove_other_dish_confirm, dish.name, dish.addedByName))
                        .setPositiveButton(R.string.ok) { _, _ -> doRemove() }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                } else {
                    doRemove()
                }
            }

            if (dish.recipeId != null) {
                card.isFocusable = true
                card.setOnClickListener { openRecipe() }
            }

            val more = androidx.appcompat.widget.AppCompatImageButton(this).apply {
                setImageResource(R.drawable.ic_more_vert)
                imageTintList = android.content.res.ColorStateList.valueOf(Ui.blue)
                setBackgroundColor(Color.TRANSPARENT)
                contentDescription = getString(R.string.review_meal_edit_dish) + ": " + dish.name
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setOnClickListener { anchor ->
                    PopupMenu(this@MealEditorActivity, anchor).apply {
                        if (dish.recipeId != null) menu.add(0, 0, 0, R.string.meal_open_recipe)
                        if (model.id != null) menu.add(0, 5, 5, if (dish.cooked) R.string.meal_mark_not_cooked else R.string.meal_mark_cooked)
                        if (dish.recipeId == null && model.id != null) menu.add(0, 6, 6, R.string.meal_save_as_recipe)
                        menu.add(0, 1, 1, R.string.meal_rename_dish)
                        menu.add(0, 2, 2, R.string.meal_dish_ingredients)
                        menu.add(0, 4, 4, if (dish.recipeId != null) R.string.meal_change_recipe else R.string.meal_link_recipe)
                        menu.add(0, 3, 3, R.string.meal_remove_dish)
                        setOnMenuItemClickListener { item ->
                            when (item.itemId) {
                                0 -> openRecipe()
                                1 -> rename()
                                2 -> editIngredients()
                                3 -> confirmAndRemoveDish()
                                4 -> {
                                    linkingDish = index
                                    linkPicker.launch(
                                        Intent(this@MealEditorActivity, RecipePickerActivity::class.java)
                                            .putExtra("pick_one", true)
                                            .putExtra("query", dish.name)
                                    )
                                }
                                5 -> toggleDishCooked(index, dish)
                                6 -> saveDishAsRecipe(index)
                            }
                            true
                        }
                        show()
                    }
                }
            }
            row.addView(more, LinearLayout.LayoutParams(dp(48), dp(48)))
            card.addView(row)
            dishList.addView(card)
        }
    }

    private fun recipeChoiceLabel(recipe: Recipe): String {
        val mine = recipe.creatorId == PreferenceManager.userId
        val who = recipe.creator?.username?.takeIf { it.isNotBlank() }
        return when {
            mine && who != null -> "${getString(R.string.meal_my_recipe)} · $who"
            mine -> "${getString(R.string.meal_my_recipe)} · #${recipe.id}"
            who != null -> who
            else -> "#${recipe.id}"
        }
    }

    private fun autoLinkDishes() {
        if (busy || !ready) return
        val targets = model.dishes.mapIndexedNotNull { index, dish ->
            if (dish.recipeId == null && dish.name.isNotBlank()) index to dish.name else null
        }
        if (targets.isEmpty()) {
            Toast.makeText(this, getString(R.string.meal_auto_link_empty), Toast.LENGTH_SHORT).show()
            return
        }
        busy = true
        enableEditing(false)
        lifecycleScope.launch {
            try {
                var linked = 0
                val ambiguous = mutableListOf<Pair<Int, List<Recipe>>>()
                targets.forEach { (index, name) ->
                    val matches = Ui.data(
                        ApiClient.getService().searchRecipes(
                            kitchenId = model.kitchenId,
                            keyword = name,
                            pageSize = 50
                        )
                    )
                        .list
                        .filter { it.id != null && it.name.trim().equals(name.trim(), ignoreCase = true) }
                        .sortedByDescending { it.creatorId == PreferenceManager.userId }
                    when {
                        matches.size == 1 -> {
                            model = model.copy(dishes = model.dishes.mapIndexed { i, dish ->
                                if (i == index) dish.copy(recipeId = matches.first().id) else dish
                            })
                            linked++
                        }
                        matches.size > 1 -> ambiguous.add(index to matches)
                    }
                }
                if (ambiguous.isEmpty()) completeAutoLink(linked)
                else askRecipeChoice(ambiguous, 0, linked)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                busy = false
                enableEditing(true)
                Ui.toast(this@MealEditorActivity, e)
            }
        }
    }

    private fun askRecipeChoice(choices: List<Pair<Int, List<Recipe>>>, position: Int, linked: Int) {
        if (position >= choices.size) {
            completeAutoLink(linked)
            return
        }
        val (index, matches) = choices[position]
        val dishName = model.dishes.getOrNull(index)?.name.orEmpty()
        Ui.chooseSheet(
            this,
            getString(R.string.meal_link_choose, dishName),
            matches.map { recipeChoiceLabel(it) },
            onCancel = { askRecipeChoice(choices, position + 1, linked) }
        ) { picked ->
            val which = picked.firstOrNull() ?: return@chooseSheet
            val recipe = matches.getOrNull(which) ?: return@chooseSheet
            model = model.copy(dishes = model.dishes.mapIndexed { i, dish ->
                if (i == index) dish.copy(recipeId = recipe.id) else dish
            })
            askRecipeChoice(choices, position + 1, linked + 1)
        }
    }

    private fun completeAutoLink(linked: Int) {
        busy = false
        enableEditing(true)
        saved = false
        renderDishes()
        draft()
        Toast.makeText(
            this,
            if (linked > 0) getString(R.string.meal_auto_linked, linked)
            else getString(R.string.meal_auto_link_empty),
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun renderShopping() {
        if (!::shoppingList.isInitialized) return
        shoppingList.removeAllViews()
        if (model.shopping.isEmpty()) {
            shoppingList.addView(Ui.text(this, getString(R.string.meal_shopping_empty), 14f).apply { setTextColor(Ui.muted) })
            return
        }
        model.shopping.forEachIndexed { i, item ->
            val row = Ui.row(this)
            row.addView(
                CheckBox(this).apply {
                    text = item.name
                    isChecked = item.done
                    setOnCheckedChangeListener { _, v ->
                        saved = false
                        model = model.copy(shopping = model.shopping.mapIndexed { j, x -> if (j == i) x.copy(done = v) else x })
                        draft()
                    }
                },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            row.addView(Ui.pillButton(this, getString(R.string.meal_remove_item)) {
                saved = false
                model = model.copy(shopping = model.shopping.filterIndexed { j, _ -> j != i })
                renderShopping()
                draft()
            })
            shoppingList.addView(row)
        }
    }

    private fun parseIngredients(text: String): List<String> =
        text.lines().flatMap { it.split('、', '，', ',', '；', ';') }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(30)

    private fun mergeShopping(existing: List<ShoppingItem>, names: List<String>): List<ShoppingItem> {
        val byName = existing.associateBy { it.name }
        return (existing.map { it.name } + names)
            .distinct()
            .map { byName[it] ?: ShoppingItem(it) }
            .take(200)
    }

    private fun addFromText() {
        val raw = textAdd.text.toString().trim()
        if (raw.isBlank()) {
            Toast.makeText(this, getString(R.string.meal_quick_empty), Toast.LENGTH_SHORT).show()
            return
        }
        val preppingWithShopping = model.kind == "prep" && model.shopping.isNotEmpty()
        val parsed = raw.lines().mapNotNull { line ->
            val value = line.trim().removePrefix("-").trim()
            if (value.isBlank()) return@mapNotNull null
            val parts = value.split('：', ':', limit = 2)
            val name = parts[0].trim().take(100)
            if (name.isBlank()) return@mapNotNull null
            val ings = if (parts.size > 1) parseIngredients(parts[1]) else emptyList()
            MealDish(
                name = name,
                ingredients = ings,
                addedAfterPrep = preppingWithShopping && ings.isEmpty()
            )
        }
        if (parsed.isEmpty()) return
        var dishes = model.dishes
        val addedIngredients = mutableListOf<String>()
        parsed.forEach { dish ->
            val existing = dishes.indexOfFirst { it.name == dish.name }
            if (existing >= 0) {
                dishes = dishes.mapIndexed { i, d ->
                    if (i == existing) {
                        val mergedIngs = (d.ingredients.orEmpty() + dish.ingredients.orEmpty()).distinct()
                        d.copy(
                            ingredients = mergedIngs,
                            addedAfterPrep = d.addedAfterPrep && mergedIngs.isEmpty()
                        )
                    } else d
                }
            } else if (dishes.size < 100) {
                dishes = dishes + dish
            }
            addedIngredients.addAll(dish.ingredients.orEmpty())
        }
        saved = false
        val nextShopping = mergeShopping(model.shopping, addedIngredients)
        model = model.copy(
            kind = if (nextShopping.isNotEmpty()) "prep" else model.kind,
            dishes = dishes,
            shopping = nextShopping
        )
        textAdd.setText("")
        renderDishes()
        renderShopping()
        refreshStatusHeader()
        draft()
    }

    private fun value() =
        model.copy(
            kind = if (model.shopping.isNotEmpty()) "prep" else model.kind,
            title = title.text.toString().trim(),
            mealDate = date.text.toString().trim().ifBlank { null },
            meal = meal.ifBlank { null },
            dishes = model.dishes,
            shopping = model.shopping
        )

    private fun draft() {
        if (ready && !hasDraft && title.text.isBlank() && model.dishes.isEmpty() && model.shopping.isEmpty()) return
        if (ready && !saved && !busy) {
            hasDraft = true
            DraftWrites.put(account, key, Gson().toJson(value()))
        }
    }

    override fun onStop() {
        draft()
        super.onStop()
    }

    private fun generateIngredients() {
        if (busy) return
        busy = true
        lifecycleScope.launch {
            try {
                val snapshot = value()
                val stock =
                    Ui.data(ApiClient.getService().getFridgeItems(snapshot.kitchenId, original = true))
                        .filter { it.status != "expired" }
                        .map { it.ingredientId }
                        .toSet()
                val dishes = snapshot.dishes.map { dish ->
                    val id = dish.recipeId ?: return@map dish.copy(addedAfterPrep = false)
                    val items = Ui.data(ApiClient.getService().getRecipeDetail(id))
                        .ingredients
                        .orEmpty()
                        .filter { it.ingredientId !in stock }
                        .map { "${it.ingredient?.name.orEmpty()} ${it.amount.orEmpty()}".trim() }
                        .filter { it.isNotBlank() }
                    dish.copy(
                        ingredients = (dish.ingredients.orEmpty() + items).distinct(),
                        addedAfterPrep = false
                    )
                }
                val all = dishes.flatMap { it.ingredients.orEmpty() }.distinct()
                model = snapshot.copy(
                    kind = "prep",
                    dishes = dishes,
                    shopping = mergeShopping(snapshot.shopping, all)
                )
                renderDishes()
                renderShopping()
                refreshStatusHeader()
                Toast.makeText(this@MealEditorActivity, UiStrings.s(R.string.ui_24ea6b09e1), Toast.LENGTH_LONG).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@MealEditorActivity, e)
            } finally {
                busy = false
                saved = false
                draft()
            }
        }
    }

    private fun enableEditing(enabled: Boolean) {
        fun change(v: android.view.View) {
            v.isEnabled = enabled
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) change(v.getChildAt(i))
        }
        change(root)
    }

    private fun save(share: Boolean) {
        if (busy) return
        if (::textAdd.isInitialized && textAdd.text.isNotBlank()) addFromText()
        val v = value()
        if (v.title.isBlank()) {
            title.error = UiStrings.s(R.string.ui_856d0df5f2)
            return
        }
        if (v.mealDate != null && runCatching { java.time.LocalDate.parse(v.mealDate) }.isFailure) {
            date.error = UiStrings.s(R.string.ui_17f50e0655)
            return
        }
        draft()
        busy = true
        enableEditing(false)
        lifecycleScope.launch {
            try {
                val result = Ui.data(ApiClient.getService().saveMeal(v))
                model = result
                saved = true
                DraftWrites.clear(account, key)
                DraftWrites.clear(account, "text:$key")
                hasDraft = false
                key = "meal:${result.id}"
                setResult(RESULT_OK)
                if (share) share(result)
                else {
                    Toast.makeText(this@MealEditorActivity, UiStrings.s(R.string.ui_f8dfedcd8a), Toast.LENGTH_SHORT).show()
                    finish()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@MealEditorActivity, e)
            } finally {
                busy = false
                enableEditing(true)
            }
        }
    }

    private suspend fun share(m: MealArrangement) {
        val groups = Ui.data(ApiClient.getService().getGroupsList()).filter { !it.personal }
        if (groups.isEmpty()) {
            Toast.makeText(this, getString(R.string.review_saved_no_group), Toast.LENGTH_LONG).show()
            finish()
            return
        }
        suspend fun send(groupId: Long) {
            Ui.data(ApiClient.getService().shareMeal(m.id!!, ChatShareRequest(groupId)))
            Toast.makeText(this, UiStrings.s(R.string.ui_54bba45c94), Toast.LENGTH_SHORT).show()
            finish()
        }
        if (groups.size == 1) send(groups.first().id!!)
        else Ui.chooseSheet(this, UiStrings.s(R.string.ui_74c11dae2c), groups.map { it.name }) { picked ->
            val which = picked.firstOrNull() ?: return@chooseSheet
            lifecycleScope.launch {
                try {
                    send(groups[which].id!!)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Ui.toast(this@MealEditorActivity, e)
                }
            }
        }
    }
}
