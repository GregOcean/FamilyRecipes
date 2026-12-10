package com.familyrecipes.android.ui.meal

import com.familyrecipes.android.ui.design.UiStrings
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.data.local.*
import com.familyrecipes.android.data.model.*
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.familyrecipes.android.R
import com.familyrecipes.android.ui.recipe.RecipePickerActivity
import com.google.gson.Gson
import kotlinx.coroutines.*

class MealEditorActivity : AppCompatActivity() {
    private val account = LocalStore.account
    private lateinit var key: String
    private lateinit var root: LinearLayout
    private lateinit var title: EditText
    private lateinit var dishList: LinearLayout
    private lateinit var date: EditText
    private lateinit var textAdd: EditText
    private lateinit var shoppingList: LinearLayout
    private var meal = ""
    private var ready = false
    private var busy = false
    private var saved = false
    private var hasDraft=false
    private var rawDraft=""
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
                    while(!ready)delay(25)
                    saved=false
                    model=model.copy(dishes=MealDefaults.mergeDishes(model.dishes,added))
                    renderDishes()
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
            intent.getLongExtra("kitchen_id",0).takeIf { it>0 } ?: PreferenceManager.currentKitchenId
        val kind = intent.getStringExtra("kind") ?: "prep"
        // 新建时同一厨房、同一类型只保留一份草稿，避免每次打开都生成新草稿。
        key =
            intent.getStringExtra("draft_key")
                ?: state?.getString("key")
                ?: if (id != null) "meal:$id" else "meal:new:${kitchenId ?: 0}:$kind"
        model =
            MealArrangement(
                id = id,
                kitchenId = kitchenId,
                kind = kind)
        root = Ui.box(this)
        setContentView(Ui.scroll(this, root))
        root.addView(Ui.text(this, UiStrings.s(com.familyrecipes.android.R.string.ui_fb4ca1cf1b)))
        lifecycleScope.launch {
            try {
                DraftWrites.flush()
                val stored = LocalStore.instance.records().get(account, "draft", key)
                hasDraft=stored!=null
                model =
                    if (stored != null) Gson().fromJson(stored, MealArrangement::class.java)
                    else if (id != null) Ui.data(ApiClient.getService().meal(id, original = false)) else model
                if(stored==null && id==null) {
                    val next=MealDefaults.next(java.time.LocalDateTime.now())
                    model=model.copy(title="${next.date} - ${UiStrings.domain(next.meal)}",mealDate=next.date.toString(),meal=next.meal)
                }
                intent.getStringExtra("recipe_name")?.let {
                    if (model.dishes.isEmpty())
                        model =
                            model.copy(
                                dishes =
                                    listOf(
                                        MealDish(
                                            intent.getLongExtra("recipe_id", 0).takeIf { it > 0 },
                                            it)))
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
                root.addView(Ui.text(this@MealEditorActivity, Ui.errorMessage(this@MealEditorActivity,e)))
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

    private fun draw() {
        ready = false
        root.removeAllViews()
        val isPrep = model.kind == "prep"
        val heading = Ui.row(this)
        heading.addView(Ui.back(this) { finish() })
        heading.addView(Ui.text(this, getString(R.string.menu_title), 22f, true))
        root.addView(heading)
        val editable = model.ownerId == null || model.ownerId == PreferenceManager.userId

        title = Ui.field(this, UiStrings.s(com.familyrecipes.android.R.string.ui_8ee9f276a6), model.title)
        root.addView(title)

        // 先确认这一餐的时间，始终保持可见，不再藏在“时间与餐次”按钮后。
        root.addView(Ui.text(this, getString(R.string.menu_details), 13f, true).apply {
            setTextColor(Ui.muted)
            setPadding(0, 0, 0, dp(4))
        })
        date = Ui.field(this, getString(R.string.review_date_hint), model.mealDate.orEmpty()).apply {
            isFocusable = false
            setOnClickListener {
                val current = runCatching { java.time.LocalDate.parse(text.toString()) }.getOrDefault(java.time.LocalDate.now())
                val picker = android.app.DatePickerDialog(this@MealEditorActivity, { _, year, month, day ->
                    setText(java.time.LocalDate.of(year, month + 1, day).toString())
                }, current.year, current.monthValue - 1, current.dayOfMonth)
                picker.setButton(android.content.DialogInterface.BUTTON_NEUTRAL, getString(R.string.review_clear_date)) { _, _ -> setText("") }
                picker.show()
            }
        }
        meal = model.meal.orEmpty()
        val meals = listOf("", "早餐", "午餐", "晚餐", "加餐")
        val labels = listOf(
            UiStrings.s(com.familyrecipes.android.R.string.ui_7dc2d8a222),
            UiStrings.s(com.familyrecipes.android.R.string.enum_edb33656),
            UiStrings.s(com.familyrecipes.android.R.string.enum_3cc4b779),
            UiStrings.s(com.familyrecipes.android.R.string.enum_96a6ae14),
            UiStrings.s(com.familyrecipes.android.R.string.enum_601c4270))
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

        // 菜单：备菜按“菜 → 所需食材”展示。
        val dishHead = Ui.row(this)
        dishHead.addView(sectionTitle(getString(R.string.meal_dish_list)).apply { setPadding(0, dp(12), 0, dp(2)) }, LinearLayout.LayoutParams(0, -2, 1f))
        if (isPrep && editable) {
            dishHead.addView(Ui.pillButton(this, getString(R.string.meal_auto_link_short)) { autoLinkDishes() },
                LinearLayout.LayoutParams(-2, -2))
        }
        root.addView(dishHead)
        dishList = Ui.box(this, 0)
        root.addView(dishList)
        renderDishes()

        // 文字添加：输入后点“加入清单”，或直接点底部“保存”。
        textAdd = Ui.field(this, getString(R.string.menu_input_hint), rawDraft, multi = true).apply {
            minLines = 2
            doAfterTextChanged { rawDraft = it.toString(); if (ready) DraftWrites.put(account, "text:$key", rawDraft) }
        }
        if (editable) {
            root.addView(textAdd)
            val addRow = Ui.row(this).apply { gravity = android.view.Gravity.END }
            addRow.addView(Ui.pillButton(this, getString(R.string.meal_pick_recipe_short)) {
                picker.launch(Intent(this, RecipePickerActivity::class.java))
            })
            addRow.addView(android.view.View(this), LinearLayout.LayoutParams(0, 1, 1f))
            addRow.addView(Ui.pillButton(this, getString(R.string.meal_add_to_list)) { addFromText() },
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
            root.addView(addRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }

        // 备菜的采购清单：直接展开，不再用一个孤零零的按钮来切换。
        if (isPrep) {
            root.addView(sectionTitle(getString(R.string.menu_shopping)))
            val shoppingSection = Ui.box(this, 0)
            root.addView(shoppingSection)
            if (editable) {
                shoppingSection.addView(Ui.pillButton(this, getString(R.string.meal_generate_short)) { generateIngredients() },
                    LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(6) })
            }
            shoppingList = Ui.box(this, 0)
            shoppingSection.addView(shoppingList)
            renderShopping()
            if (editable) {
                val addRow = Ui.row(this)
                val itemAdd = Ui.field(this, getString(R.string.meal_add_shopping_hint)).apply {
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) }
                }
                addRow.addView(itemAdd)
                addRow.addView(Ui.pillButton(this, getString(R.string.meal_add_short)) {
                    val name = itemAdd.text.toString().trim()
                    if (name.isNotBlank()) {
                        saved = false
                        model = model.copy(shopping = mergeShopping(model.shopping, listOf(name)))
                        itemAdd.setText("")
                        renderShopping()
                        draft()
                    }
                })
                shoppingSection.addView(addRow)
            }
        }

        listOf(title, date).forEach {
            it.isEnabled = editable
            it.doAfterTextChanged { if (ready && !busy) saved = false; draft() }
        }
        textAdd.isEnabled = editable
        select.isEnabled = editable

        if (editable) {
            root.addView(Ui.button(this, getString(R.string.meal_save_short), true) { save(false) },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            val shareRow = Ui.row(this).apply { gravity = android.view.Gravity.END }
            shareRow.addView(Ui.pillButton(this, getString(R.string.meal_save_share)) { save(true) })
            root.addView(shareRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        } else {
            root.addView(Ui.button(this, getString(R.string.meal_save_as_prep), true) { saveCopyAsPrep() },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }
        ready = true
    }

    /** 手动标记这道菜已做完，菜单会记住，不必依赖做菜记录自动回写。 */
    private fun toggleDishCooked(index: Int, dish: MealDish) {
        val mealId = model.id ?: return
        lifecycleScope.launch {
            try {
                val updated = Ui.data(ApiClient.getService().markDishCooked(mealId, index, mapOf("cooked" to !dish.cooked)))
                model = model.copy(dishes = updated.dishes, revision = updated.revision)
                saved = true
                renderDishes(); draft()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Ui.toast(this@MealEditorActivity, e) }
        }
    }

    /** 备菜里没有菜谱的菜，一键存成自己的菜谱草稿，并把这道菜回链过去。 */
    private fun saveDishAsRecipe(index: Int) {
        val mealId = model.id ?: return
        lifecycleScope.launch {
            try {
                val result = Ui.data(ApiClient.getService().draftDishRecipe(mealId, index))
                val recipeId = (result["recipeId"] as? Number)?.toLong() ?: return@launch
                model = model.copy(dishes = model.dishes.mapIndexed { i, d ->
                    if (i == index) d.copy(recipeId = recipeId) else d
                })
                saved = false
                renderDishes(); draft()
                Toast.makeText(this@MealEditorActivity, getString(R.string.meal_saved_as_recipe), Toast.LENGTH_SHORT).show()
                startActivity(Intent(this@MealEditorActivity, com.familyrecipes.android.ui.recipe.RecipeDetailActivity::class.java)
                    .putExtra("recipe_id", recipeId))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Ui.toast(this@MealEditorActivity, e) }
        }
    }

    private fun renderDishes() {
        dishList.removeAllViews()
        val editable=model.ownerId==null || model.ownerId==PreferenceManager.userId
        val isPrep = model.kind == "prep"

        model.dishes.forEachIndexed { index,dish ->
            val card=Ui.card(this).apply { setPadding(dp(12), dp(8), dp(12), dp(8)) }
            val row=Ui.row(this)
            val info=Ui.box(this,0).apply{setBackgroundColor(android.graphics.Color.TRANSPARENT)}
            info.addView(Ui.text(this,"${index+1}. ${dish.name}",18f,true).apply{setPadding(0,0,0,2)})
            val summary = buildList {
                add(getString(if(dish.recipeId!=null)R.string.meal_recipe_linked else R.string.meal_manual_dish))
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
            row.addView(info,LinearLayout.LayoutParams(0,-2,1f))
            fun openRecipe(){startActivity(Intent(this,com.familyrecipes.android.ui.recipe.RecipeDetailActivity::class.java).putExtra("recipe_id",dish.recipeId))}
            fun rename(){
                val input=Ui.field(this,getString(R.string.meal_dish_name),dish.name)
                val dialog=androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.meal_rename_dish)
                    .setView(input).setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,null).create()
                dialog.setOnShowListener {dialog.getButton(-1).setOnClickListener {
                    val name=input.text.toString().trim()
                    if(name.isBlank()){input.error=getString(R.string.meal_dish_name);return@setOnClickListener}
                    model=model.copy(dishes=model.dishes.mapIndexed { i,d->if(i==index)d.copy(name=name) else d })
                    saved=false;renderDishes();draft();dialog.dismiss()
                }};dialog.show()
            }
            fun editIngredients(){
                val input=Ui.field(this,getString(R.string.meal_dish_ingredients),dish.ingredients.orEmpty().joinToString("、"),true)
                val dialog=androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.meal_dish_ingredients)
                    .setView(input).setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,null).create()
                dialog.setOnShowListener {dialog.getButton(-1).setOnClickListener {
                    val items=parseIngredients(input.text.toString())
                    model=model.copy(
                        dishes=model.dishes.mapIndexed { i,d->if(i==index)d.copy(ingredients=items) else d },
                        shopping=mergeShopping(model.shopping,items))
                    saved=false;renderDishes();if(::shoppingList.isInitialized)renderShopping();draft();dialog.dismiss()
                }};dialog.show()
            }
            if(dish.recipeId!=null){card.isFocusable=true;card.setOnClickListener{openRecipe()}}
            if(editable) {
                val more=androidx.appcompat.widget.AppCompatImageButton(this).apply {
                    setImageResource(R.drawable.ic_more_vert);imageTintList=android.content.res.ColorStateList.valueOf(Ui.blue)
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    contentDescription=getString(R.string.review_meal_edit_dish)+": "+dish.name
                    setPadding(dp(12),dp(12),dp(12),dp(12))
                    setOnClickListener {anchor->PopupMenu(this@MealEditorActivity,anchor).apply {
                        if(dish.recipeId!=null)menu.add(0,0,0,R.string.meal_open_recipe)
                        if(model.id!=null)menu.add(0,5,5,if(dish.cooked)R.string.meal_mark_not_cooked else R.string.meal_mark_cooked)
                        if(dish.recipeId==null && model.id!=null)menu.add(0,6,6,R.string.meal_save_as_recipe)
                        menu.add(0,1,1,R.string.meal_rename_dish)
                        if(isPrep)menu.add(0,2,2,R.string.meal_dish_ingredients)
                        if(isPrep)menu.add(0,4,4,if(dish.recipeId!=null)R.string.meal_change_recipe else R.string.meal_link_recipe)
                        menu.add(0,3,3,R.string.meal_remove_dish)
                        setOnMenuItemClickListener {item->when(item.itemId){
                            0->openRecipe()
                            1->rename()
                            2->editIngredients()
                            3->{model=model.copy(dishes=model.dishes.filterIndexed { i,_->i!=index });saved=false;renderDishes();if(::shoppingList.isInitialized)renderShopping();draft()}
                            4->{linkingDish=index;linkPicker.launch(Intent(this@MealEditorActivity,RecipePickerActivity::class.java).putExtra("pick_one",true).putExtra("query",dish.name))}
                            5->toggleDishCooked(index,dish)
                            6->saveDishAsRecipe(index)
                            else->{}
                        };true};show()
                    }}
                }
                row.addView(more,LinearLayout.LayoutParams(dp(48),dp(48)))
            } else if(dish.recipeId!=null)row.addView(Ui.text(this,"›",24f))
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

    /** 只认完全同名菜谱；唯一结果直接关联，多个结果交给备菜人选择。 */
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
                            pageSize = 50))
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
        Ui.chooseSheet(this, getString(R.string.meal_link_choose, dishName), matches.map { recipeChoiceLabel(it) },
            onCancel = { askRecipeChoice(choices, position + 1, linked) }) { picked ->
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
            Toast.LENGTH_SHORT).show()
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
                    isEnabled=model.ownerId==null||model.ownerId==PreferenceManager.userId
                    setOnCheckedChangeListener { _, v ->
                        saved = false
                        model = model.copy(shopping = model.shopping.mapIndexed { j, x -> if (j == i) x.copy(done = v) else x })
                        draft()
                    }
                }, LinearLayout.LayoutParams(0, -2, 1f))
            if (model.ownerId == null || model.ownerId == PreferenceManager.userId) {
                row.addView(Ui.pillButton(this, getString(R.string.meal_remove_item)) {
                    saved = false
                    model = model.copy(shopping = model.shopping.filterIndexed { j, _ -> j != i })
                    renderShopping(); draft()
                })
            }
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

    /** 一行一道菜：菜名：食材1、食材2；没有冒号时只添加菜名。 */
    private fun addFromText() {
        if(model.ownerId!=null&&model.ownerId!=PreferenceManager.userId)return
        val raw = textAdd.text.toString().trim()
        if (raw.isBlank()) {
            Toast.makeText(this, getString(R.string.meal_quick_empty), Toast.LENGTH_SHORT).show()
            return
        }
        val parsed = raw.lines().mapNotNull { line ->
            val value = line.trim().removePrefix("-").trim()
            if (value.isBlank()) return@mapNotNull null
            val parts = value.split('：', ':', limit = 2)
            val name = parts[0].trim().take(100)
            if (name.isBlank()) return@mapNotNull null
            MealDish(name = name, ingredients = if (parts.size > 1) parseIngredients(parts[1]) else emptyList())
        }
        if (parsed.isEmpty()) return
        var dishes = model.dishes
        val addedIngredients = mutableListOf<String>()
        parsed.forEach { dish ->
            val existing = dishes.indexOfFirst { it.name == dish.name }
            if (existing >= 0) {
                dishes = dishes.mapIndexed { i, d ->
                    if (i == existing) d.copy(ingredients = (d.ingredients.orEmpty() + dish.ingredients.orEmpty()).distinct()) else d
                }
            } else if (dishes.size < 100) {
                dishes = dishes + dish
            }
            addedIngredients.addAll(dish.ingredients.orEmpty())
        }
        saved = false
        model = model.copy(dishes = dishes, shopping = mergeShopping(model.shopping, addedIngredients))
        textAdd.setText("")
        renderDishes()
        if (::shoppingList.isInitialized) renderShopping()
        draft()
    }

    private fun value() =
        model.copy(
            title = title.text.toString().trim(),
            mealDate = date.text.toString().trim().ifBlank { null },
            meal = meal.ifBlank { null },
            dishes = model.dishes,
            shopping = model.shopping)

    private fun draft() {
        if (ready && !hasDraft && title.text.isBlank() && model.dishes.isEmpty() && model.shopping.isEmpty()) return
        if (ready &&
            !saved &&
            !busy &&
            (model.ownerId == null || model.ownerId == PreferenceManager.userId))
            {hasDraft=true;DraftWrites.put(account, key, Gson().toJson(value()))}
    }

    override fun onStop() {
        draft()
        super.onStop()
    }

    /** 从关联菜谱和库存生成每道菜要买的食材。 */
    private fun generateIngredients() {
        if (busy || (model.ownerId!=null&&model.ownerId!=PreferenceManager.userId)) return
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
                    val id = dish.recipeId ?: return@map dish
                    val items = Ui.data(ApiClient.getService().getRecipeDetail(id))
                        .ingredients
                        .orEmpty()
                        .filter { it.ingredientId !in stock }
                        .map { "${it.ingredient?.name.orEmpty()} ${it.amount.orEmpty()}".trim() }
                        .filter { it.isNotBlank() }
                    dish.copy(ingredients = (dish.ingredients.orEmpty() + items).distinct())
                }
                val all = dishes.flatMap { it.ingredients.orEmpty() }.distinct()
                model = snapshot.copy(dishes = dishes, shopping = mergeShopping(snapshot.shopping, all))
                renderDishes(); renderShopping()
                Toast.makeText(this@MealEditorActivity, UiStrings.s(com.familyrecipes.android.R.string.ui_24ea6b09e1), Toast.LENGTH_LONG)
                    .show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@MealEditorActivity, e)
            } finally {
                busy = false
                saved=false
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

    /** 非创建者看到别人的菜单时，直接保存一份自己的备菜副本。 */
    private fun saveCopyAsPrep() {
        if (busy) return
        val snapshot = value()
        if (snapshot.title.isBlank()) {
            title.error = UiStrings.s(com.familyrecipes.android.R.string.ui_856d0df5f2)
            return
        }
        val copy = snapshot.copy(
            id = null,
            ownerId = null,
            revision = null,
            kind = "prep",
            sourceId = snapshot.id,
            kitchenId = PreferenceManager.currentKitchenId ?: snapshot.kitchenId)
        busy = true
        enableEditing(false)
        lifecycleScope.launch {
            try {
                Ui.data(ApiClient.getService().saveMeal(copy))
                saved = true
                setResult(RESULT_OK)
                Toast.makeText(this@MealEditorActivity, getString(R.string.meal_saved_copy), Toast.LENGTH_SHORT).show()
                finish()
            } catch (e: CancellationException) { throw e }
              catch (e: Exception) { Ui.toast(this@MealEditorActivity, e) }
              finally { busy = false; enableEditing(true) }
        }
    }

    private fun save(share: Boolean) {
        if (busy) return
        if(::textAdd.isInitialized && textAdd.text.isNotBlank())addFromText()
        val v = value()
        if (v.title.isBlank()) {
            title.error = UiStrings.s(com.familyrecipes.android.R.string.ui_856d0df5f2)
            return
        }
        if (v.mealDate != null && runCatching { java.time.LocalDate.parse(v.mealDate) }.isFailure) {
            date.error = UiStrings.s(com.familyrecipes.android.R.string.ui_17f50e0655)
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
                DraftWrites.clear(account,"text:$key")
                hasDraft=false
                key="meal:${result.id}"
                setResult(RESULT_OK)
                if (share) share(result)
                else {
                    Toast.makeText(this@MealEditorActivity, UiStrings.s(com.familyrecipes.android.R.string.ui_f8dfedcd8a), Toast.LENGTH_SHORT).show()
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
        val groups = Ui.data(ApiClient.getService().getGroupsList())
        if(groups.isEmpty()) {
            Toast.makeText(this,getString(R.string.review_saved_no_group),Toast.LENGTH_LONG).show()
            finish();return
        }
        if (groups.size == 1) {
            // 只有一个群时直接转发，减少一次点击。
            Ui.data(ApiClient.getService().shareMeal(m.id!!, ChatShareRequest(groups.first().id!!)))
            Toast.makeText(this, UiStrings.s(com.familyrecipes.android.R.string.ui_54bba45c94), Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        Ui.chooseSheet(this, UiStrings.s(com.familyrecipes.android.R.string.ui_c809061b3c), groups.map { it.name },
            onCancel = { saved=false }) { picked ->
                val index = picked.firstOrNull() ?: return@chooseSheet
                lifecycleScope.launch {
                    try {
                        Ui.ok(
                            ApiClient.getService()
                                .shareMeal(m.id!!, ChatShareRequest(groups[index].id!!)))
                        Toast.makeText(this@MealEditorActivity, UiStrings.s(com.familyrecipes.android.R.string.ui_54bba45c94), Toast.LENGTH_SHORT).show()
                        finish()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Ui.toast(this@MealEditorActivity, e)
                    }
                }
        }
    }
}
