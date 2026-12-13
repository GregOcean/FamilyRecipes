package com.familyrecipes.android.ui.design

import com.familyrecipes.android.ui.design.UiStrings
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.*
import com.familyrecipes.android.data.model.ApiResponse
import com.familyrecipes.android.data.remote.ApiErrors
import com.google.android.material.button.MaterialButton
import retrofit2.Response

object Ui {
    private fun color(id: Int): Int {
        val app = com.familyrecipes.android.FamilyRecipesApp.instance
        val config = android.content.res.Configuration(app.resources.configuration)
        val mode = androidx.appcompat.app.AppCompatDelegate.getDefaultNightMode()
        val night = when(mode) {
            androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES -> android.content.res.Configuration.UI_MODE_NIGHT_YES
            androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO -> android.content.res.Configuration.UI_MODE_NIGHT_NO
            else -> config.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
        }
        config.uiMode = (config.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        return app.createConfigurationContext(config).getColor(id)
    }
    val blue get() = color(com.familyrecipes.android.R.color.primary)
    val ink get() = color(com.familyrecipes.android.R.color.text_primary)
    val muted get() = color(com.familyrecipes.android.R.color.text_secondary)
    val bg get() = color(com.familyrecipes.android.R.color.background)
    val pale get() = color(com.familyrecipes.android.R.color.primary_light)
    val surface get() = color(com.familyrecipes.android.R.color.surface)
    val surfaceAlt get() = color(com.familyrecipes.android.R.color.surface_alt)
    val outline get() = color(com.familyrecipes.android.R.color.outline)
    val outlineSoft get() = color(com.familyrecipes.android.R.color.outline_soft)
    val onBlue get() = color(com.familyrecipes.android.R.color.on_primary)
    val warm get() = color(com.familyrecipes.android.R.color.warm_surface)
    val green get() = color(com.familyrecipes.android.R.color.green_surface)
    val purple get() = color(com.familyrecipes.android.R.color.purple_surface)
    val mustard get() = color(com.familyrecipes.android.R.color.accent)
    val mustardSoft get() = color(com.familyrecipes.android.R.color.accent_light)
    val primaryDark get() = color(com.familyrecipes.android.R.color.primary_dark)
    val selectedSurface get() = color(com.familyrecipes.android.R.color.selected_surface)

    private fun rounded(fill: Int, radius: Int, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fill)
            cornerRadius = radius.toFloat()
            stroke?.let { setStroke(1, it) }
        }

    fun Context.dp(n: Int) = (resources.displayMetrics.density * n).toInt()

    fun Context.paperCard(fill: Int, radius: Int = 16, stroke: Int? = outline): GradientDrawable =
        rounded(fill, dp(radius), stroke)

    fun Context.paperPill(fill: Int, stroke: Int? = outline): GradientDrawable =
        rounded(fill, dp(22), stroke)

    fun Context.paperIcon() = rounded(pale, dp(12), null)

    private fun Context.roundedTypeface(bold: Boolean = false) =
        Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)

    fun box(c: Context, padding: Int = 16) =
        LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(padding), c.dp(padding), c.dp(padding), c.dp(padding))
            setBackgroundColor(bg)
        }

    fun row(c: Context) =
        LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }

    fun text(c: Context, value: String, size: Float = 16f, bold: Boolean = false) =
        TextView(c).apply {
            text = value
            textSize = size
            setTextColor(ink)
            typeface = c.roundedTypeface(bold)
            includeFontPadding = false
            setPadding(0, c.dp(5), 0, c.dp(5))
        }

    fun sectionHeader(c: Context, title: String) =
        text(c, title, 13f, true).apply {
            setTextColor(muted)
            setPadding(c.dp(4), c.dp(14), c.dp(4), c.dp(6))
        }

    /** 商业级统一按钮：主按钮纯色无描边 14dp 圆角；次按钮白底细灰边深色字，默认填满宽度或按父布局权重。 */
    fun button(c: Context, label: String, primary: Boolean = false, action: () -> Unit) =
        MaterialButton(c).apply {
            text = label
            textSize = 15f
            isAllCaps = false
            typeface = c.roundedTypeface(true)
            minHeight = c.dp(46)
            minimumHeight = c.dp(46)
            minWidth = 0
            minimumWidth = 0
            insetTop = c.dp(4)
            insetBottom = c.dp(4)
            elevation = 0f
            stateListAnimator = null
            cornerRadius = c.dp(14)
            setPadding(c.dp(16), c.dp(2), c.dp(16), c.dp(2))
            if (!primary) layoutParams = LinearLayout.LayoutParams(-2, -2)
            setTextColor(if (primary) onBlue else ink)
            backgroundTintList =
                android.content.res.ColorStateList.valueOf(if (primary) blue else surface)
            strokeWidth = if (primary) 0 else c.dp(1)
            strokeColor = android.content.res.ColorStateList.valueOf(outline)
            setOnClickListener { action() }
        }

    /** 柔和强调按钮（如 AI 智能辅助、次级主操作） */
    fun tonalButton(c: Context, label: String, action: () -> Unit) =
        button(c, label, false, action).apply {
            setTextColor(primaryDark)
            backgroundTintList = android.content.res.ColorStateList.valueOf(pale)
            strokeWidth = c.dp(1)
            strokeColor = android.content.res.ColorStateList.valueOf(outlineSoft)
        }

    /** 小型胶囊按钮：克制白底/浅灰底细描边。 */
    fun pillButton(c: Context, label: String, action: () -> Unit) =
        TextView(c).apply {
            text = label
            textSize = 12.5f
            gravity = android.view.Gravity.CENTER
            typeface = c.roundedTypeface(true)
            setTextColor(ink)
            isClickable = true
            isFocusable = true
            minHeight = c.dp(32)
            minimumHeight = c.dp(32)
            setPadding(c.dp(12), c.dp(4), c.dp(12), c.dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = c.dp(16).toFloat()
                setColor(surface)
                setStroke(c.dp(1), outline)
            }
            setOnClickListener { action() }
        }

    /** Compact visual arrow with a full accessible touch target. */
    fun back(c: Context, action: () -> Unit) =
        androidx.appcompat.widget.AppCompatImageButton(c).apply {
            setImageResource(com.familyrecipes.android.R.drawable.ic_arrow_back)
            imageTintList = android.content.res.ColorStateList.valueOf(ink)
            contentDescription = UiStrings.s(com.familyrecipes.android.R.string.ui_5f411223ca)
            setPadding(c.dp(12), c.dp(12), c.dp(12), c.dp(12))
            val value = android.util.TypedValue()
            c.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, value, true)
            setBackgroundResource(value.resourceId)
            layoutParams = LinearLayout.LayoutParams(c.dp(48), c.dp(48)).apply {
                gravity = android.view.Gravity.START
            }
            setOnClickListener { action() }
        }

    fun field(c: Context, label: String, value: String = "", multi: Boolean = false) =
        EditText(c).apply {
            hint = label
            setText(value)
            textSize = 16f
            minHeight = c.dp(52)
            setTextColor(ink)
            setHintTextColor(muted)
            typeface = c.roundedTypeface()
            inputType =
                if (multi)
                    android.text.InputType.TYPE_CLASS_TEXT or
                        android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                else android.text.InputType.TYPE_CLASS_TEXT
            setSingleLine(!multi)
            if (multi) {
                minLines = 3
                gravity = android.view.Gravity.TOP
            }
            setPadding(c.dp(14), c.dp(13), c.dp(14), c.dp(13))
            background = rounded(surface, c.dp(18), outline)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = c.dp(12) }
        }

    fun select(c: Context, items: List<String>, selected: Int = 0, change: (Int) -> Unit) =
        PaperSpinner(c).apply {
            minimumHeight = c.dp(52)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = c.dp(12) }
            background = androidx.core.content.ContextCompat.getDrawable(
                c, com.familyrecipes.android.R.drawable.bg_paper_select)
            setPadding(c.dp(14), 0, c.dp(40), 0)
            adapter =
                object :
                    ArrayAdapter<String>(c, android.R.layout.simple_spinner_dropdown_item, items) {
                    override fun getView(
                        position: Int,
                        convert: View?,
                        parent: android.view.ViewGroup
                    ): View {
                        return (super.getView(position, convert, parent) as TextView).apply {
                            textSize = 15f
                            typeface = c.roundedTypeface()
                            setTextColor(ink)
                            setPadding(c.dp(4), 0, 0, 0)
                            maxLines = 2
                            ellipsize = null
                        }
                    }
                }
            setSelection(selected)
            onItemSelectedListener =
                object : AdapterView.OnItemSelectedListener {
                    override fun onNothingSelected(p: AdapterView<*>?) {}

                    override fun onItemSelected(p: AdapterView<*>?, v: View?, i: Int, id: Long) {
                        change(i)
                    }
                }
        }

    fun card(c: Context) =
        box(c, 14).apply {
            background = rounded(surface, c.dp(16), outline)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = c.dp(10) }
        }

    /** 分组列表卡片容器（类似微信/小红书/iOS 设置分组卡片，内部用 groupRow 承载多行，风格整洁统一） */
    fun groupCard(c: Context) =
        LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, c.dp(2), 0, c.dp(2))
            background = rounded(surface, c.dp(16), outline)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = c.dp(8) }
        }

    fun groupRow(
        c: Context,
        title: String,
        trailing: String = "",
        icon: Int,
        showDivider: Boolean = true,
        iconTint: Int? = null,
        iconBackground: Int? = null,
        action: () -> Unit
    ): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            val inner = row(c).apply {
                minimumHeight = c.dp(52)
                setPadding(c.dp(14), c.dp(8), c.dp(14), c.dp(8))
                val value = android.util.TypedValue()
                c.theme.resolveAttribute(android.R.attr.selectableItemBackground, value, true)
                setBackgroundResource(value.resourceId)
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
            }
            val art = ImageView(c).apply {
                setImageResource(icon)
                imageTintList = android.content.res.ColorStateList.valueOf(iconTint ?: iconColor(icon))
                setPadding(c.dp(7), c.dp(7), c.dp(7), c.dp(7))
                background = rounded(iconBackground ?: iconSurface(icon), c.dp(10), null)
            }
            inner.addView(art, LinearLayout.LayoutParams(c.dp(32), c.dp(32)))
            inner.addView(
                text(c, title, 15.5f, false).apply {
                    setPadding(c.dp(12), 0, c.dp(8), 0)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            if (trailing.isNotBlank()) {
                inner.addView(
                    text(c, trailing, 13f, false).apply {
                        setTextColor(muted)
                        setPadding(0, 0, c.dp(6), 0)
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    }
                )
            }
            inner.addView(
                text(c, "›", 20f, false).apply {
                    setTextColor(color(com.familyrecipes.android.R.color.text_hint))
                    setPadding(0, 0, 0, 0)
                }
            )
            addView(inner)
            if (showDivider) {
                addView(
                    View(c).apply { setBackgroundColor(outlineSoft) },
                    LinearLayout.LayoutParams(-1, 1).apply { marginStart = c.dp(58); marginEnd = c.dp(14) }
                )
            }
        }

    fun scroll(c: Context, box: View) =
        ScrollView(c).apply {
            isFillViewport = true
            addView(box, android.widget.FrameLayout.LayoutParams(-1, -2))
        }

    /** 同一个图标在任何页面都用同一套颜色，按功能分类上色（食材绿、备菜靛蓝、点菜琥珀、导入青蓝互不混淆）。 */
    fun iconColor(icon: Int): Int = when (icon) {
        com.familyrecipes.android.R.drawable.ic_recipe, com.familyrecipes.android.R.drawable.ic_recipe_open_book, com.familyrecipes.android.R.drawable.ic_recipe_simple,
        com.familyrecipes.android.R.drawable.ic_book_outline, com.familyrecipes.android.R.drawable.ic_food, com.familyrecipes.android.R.drawable.ic_food_white,
        com.familyrecipes.android.R.drawable.ic_ui_draft, com.familyrecipes.android.R.drawable.ic_favorite_border, com.familyrecipes.android.R.drawable.ic_favorite_filled ->
            color(com.familyrecipes.android.R.color.icon_recipe)
        com.familyrecipes.android.R.drawable.ic_ui_prep ->
            color(com.familyrecipes.android.R.color.icon_prep)
        com.familyrecipes.android.R.drawable.ic_import_json, com.familyrecipes.android.R.drawable.ic_export_file ->
            color(com.familyrecipes.android.R.color.icon_import)
        com.familyrecipes.android.R.drawable.ic_ui_kitchen, com.familyrecipes.android.R.drawable.ic_ui_produce,
        com.familyrecipes.android.R.drawable.ic_fridge, com.familyrecipes.android.R.drawable.ic_storage, com.familyrecipes.android.R.drawable.ic_inventory_outline,
        com.familyrecipes.android.R.drawable.ic_scan_square,
        com.familyrecipes.android.R.drawable.ic_servings, com.familyrecipes.android.R.drawable.ic_difficulty -> color(com.familyrecipes.android.R.color.icon_kitchen)
        com.familyrecipes.android.R.drawable.ic_calendar, com.familyrecipes.android.R.drawable.ic_menu_board, com.familyrecipes.android.R.drawable.ic_menu_board_simple,
        com.familyrecipes.android.R.drawable.ic_menu_paper, com.familyrecipes.android.R.drawable.ic_ui_order -> color(com.familyrecipes.android.R.color.icon_plan)
        com.familyrecipes.android.R.drawable.ic_friends, com.familyrecipes.android.R.drawable.ic_groups, com.familyrecipes.android.R.drawable.ic_ui_users,
        com.familyrecipes.android.R.drawable.ic_message, com.familyrecipes.android.R.drawable.ic_chat_filled, com.familyrecipes.android.R.drawable.ic_at,
        com.familyrecipes.android.R.drawable.ic_scan_qr,
        com.familyrecipes.android.R.drawable.ic_person_filled, com.familyrecipes.android.R.drawable.ic_share -> color(com.familyrecipes.android.R.color.icon_social)
        com.familyrecipes.android.R.drawable.ic_profile, com.familyrecipes.android.R.drawable.ic_edit, com.familyrecipes.android.R.drawable.ic_tag_note,
        com.familyrecipes.android.R.drawable.ic_heart_border, com.familyrecipes.android.R.drawable.ic_heart_filled -> color(com.familyrecipes.android.R.color.icon_profile)
        com.familyrecipes.android.R.drawable.ic_history, com.familyrecipes.android.R.drawable.ic_timer_alarm,
        com.familyrecipes.android.R.drawable.ic_clock_filled -> color(com.familyrecipes.android.R.color.icon_history)
        com.familyrecipes.android.R.drawable.ic_trophy, com.familyrecipes.android.R.drawable.ic_trophy_outline,
        com.familyrecipes.android.R.drawable.ic_recommend -> color(com.familyrecipes.android.R.color.icon_achievement)
        com.familyrecipes.android.R.drawable.ic_star_filled, com.familyrecipes.android.R.drawable.ic_star_border -> color(com.familyrecipes.android.R.color.icon_recipe)
        com.familyrecipes.android.R.drawable.ic_delete -> color(com.familyrecipes.android.R.color.icon_danger)
        else -> color(com.familyrecipes.android.R.color.icon_tool)
    }

    fun iconSurface(icon: Int): Int = when (icon) {
        com.familyrecipes.android.R.drawable.ic_recipe, com.familyrecipes.android.R.drawable.ic_recipe_open_book, com.familyrecipes.android.R.drawable.ic_recipe_simple,
        com.familyrecipes.android.R.drawable.ic_book_outline, com.familyrecipes.android.R.drawable.ic_food, com.familyrecipes.android.R.drawable.ic_food_white,
        com.familyrecipes.android.R.drawable.ic_ui_draft, com.familyrecipes.android.R.drawable.ic_favorite_border, com.familyrecipes.android.R.drawable.ic_favorite_filled ->
            color(com.familyrecipes.android.R.color.icon_recipe_soft)
        com.familyrecipes.android.R.drawable.ic_ui_prep ->
            color(com.familyrecipes.android.R.color.icon_prep_soft)
        com.familyrecipes.android.R.drawable.ic_import_json, com.familyrecipes.android.R.drawable.ic_export_file ->
            color(com.familyrecipes.android.R.color.icon_import_soft)
        com.familyrecipes.android.R.drawable.ic_ui_kitchen, com.familyrecipes.android.R.drawable.ic_ui_produce,
        com.familyrecipes.android.R.drawable.ic_fridge, com.familyrecipes.android.R.drawable.ic_storage, com.familyrecipes.android.R.drawable.ic_inventory_outline,
        com.familyrecipes.android.R.drawable.ic_scan_square,
        com.familyrecipes.android.R.drawable.ic_servings, com.familyrecipes.android.R.drawable.ic_difficulty -> color(com.familyrecipes.android.R.color.icon_kitchen_soft)
        com.familyrecipes.android.R.drawable.ic_calendar, com.familyrecipes.android.R.drawable.ic_menu_board, com.familyrecipes.android.R.drawable.ic_menu_board_simple,
        com.familyrecipes.android.R.drawable.ic_menu_paper, com.familyrecipes.android.R.drawable.ic_ui_order -> color(com.familyrecipes.android.R.color.icon_plan_soft)
        com.familyrecipes.android.R.drawable.ic_friends, com.familyrecipes.android.R.drawable.ic_groups, com.familyrecipes.android.R.drawable.ic_ui_users,
        com.familyrecipes.android.R.drawable.ic_message, com.familyrecipes.android.R.drawable.ic_chat_filled, com.familyrecipes.android.R.drawable.ic_at,
        com.familyrecipes.android.R.drawable.ic_scan_qr,
        com.familyrecipes.android.R.drawable.ic_person_filled, com.familyrecipes.android.R.drawable.ic_share -> color(com.familyrecipes.android.R.color.icon_social_soft)
        com.familyrecipes.android.R.drawable.ic_profile, com.familyrecipes.android.R.drawable.ic_edit, com.familyrecipes.android.R.drawable.ic_tag_note,
        com.familyrecipes.android.R.drawable.ic_heart_border, com.familyrecipes.android.R.drawable.ic_heart_filled -> color(com.familyrecipes.android.R.color.icon_profile_soft)
        com.familyrecipes.android.R.drawable.ic_history, com.familyrecipes.android.R.drawable.ic_timer_alarm,
        com.familyrecipes.android.R.drawable.ic_clock_filled -> color(com.familyrecipes.android.R.color.icon_history_soft)
        com.familyrecipes.android.R.drawable.ic_trophy, com.familyrecipes.android.R.drawable.ic_trophy_outline,
        com.familyrecipes.android.R.drawable.ic_recommend -> color(com.familyrecipes.android.R.color.icon_achievement_soft)
        com.familyrecipes.android.R.drawable.ic_star_filled, com.familyrecipes.android.R.drawable.ic_star_border -> color(com.familyrecipes.android.R.color.icon_recipe_soft)
        com.familyrecipes.android.R.drawable.ic_delete -> color(com.familyrecipes.android.R.color.icon_danger_soft)
        else -> color(com.familyrecipes.android.R.color.icon_tool_soft)
    }

    fun tile(c: Context, label: String, icon: Int, tint: Int = surface, action: () -> Unit): LinearLayout =
        card(c).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=android.view.Gravity.CENTER_VERTICAL
            setPadding(c.dp(14), c.dp(12), c.dp(12), c.dp(12))
            background = rounded(surface, c.dp(16), outline)
            minimumHeight=c.dp(60)
            val art=ImageView(c).apply {
                setImageResource(icon)
                imageTintList=android.content.res.ColorStateList.valueOf(iconColor(icon))
                setPadding(c.dp(8),c.dp(8),c.dp(8),c.dp(8))
                background=rounded(iconSurface(icon), c.dp(11), null)
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            addView(art, LinearLayout.LayoutParams(c.dp(36),c.dp(36)).apply{marginEnd=c.dp(10)})
            addView(text(c,label,15f,true).apply{setPadding(0,0,0,0)},LinearLayout.LayoutParams(0,-2,1f))
            isFocusable=true; contentDescription=label
            setOnClickListener { action() }
        }

    fun entry(c: Context, title: String, subtitle: String, icon: Int, iconTint: Int? = null, iconBackground: Int? = null, action: () -> Unit): LinearLayout =
        row(c).apply {
            setPadding(c.dp(12),c.dp(9),c.dp(12),c.dp(9)); minimumHeight=c.dp(54)
            background=rounded(surface,c.dp(15),outline)
            val art=ImageView(c).apply {
                setImageResource(icon)
                imageTintList=android.content.res.ColorStateList.valueOf(iconTint ?: iconColor(icon))
                setPadding(c.dp(8),c.dp(8),c.dp(8),c.dp(8))
                background=rounded(iconBackground ?: iconSurface(icon),c.dp(11),null)
            }
            addView(art,LinearLayout.LayoutParams(c.dp(34),c.dp(34)))
            val words=box(c,0).apply {setBackgroundColor(Color.TRANSPARENT);setPadding(c.dp(12),0,c.dp(8),0)}
            words.addView(text(c,title,15.5f,true).apply{setPadding(0,0,0,if(subtitle.isBlank())0 else c.dp(2))})
            if(subtitle.isNotBlank()) words.addView(text(c,subtitle,13f).apply{setTextColor(muted);setPadding(0,0,0,0);maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END})
            addView(words,LinearLayout.LayoutParams(0,-2,1f));addView(text(c,"›",20f,false).apply{setTextColor(color(com.familyrecipes.android.R.color.text_hint))})
            layoutParams=LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=c.dp(6)}
            isFocusable=true;setOnClickListener{action()}
        }

    /**
     * Compact single/multi choice sheet. Replaces the platform dialogs whose
     * title and row text are much larger than the rest of the paper UI.
     */
    fun chooseSheet(
        c: Context,
        title: String,
        items: List<String>,
        checked: Set<Int> = emptySet(),
        multi: Boolean = false,
        allLabel: String? = null,
        onCancel: (() -> Unit)? = null,
        showAll: Boolean = true,
        validate: ((Set<Int>) -> Boolean)? = null,
        onApply: (Set<Int>) -> Unit
    ) {
        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(c).apply {
            setOnCancelListener { onCancel?.invoke() }
        }
        val root = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(18), c.dp(10), c.dp(18), c.dp(18))
            background = c.paperCard(surface, 24, outline)
        }
        root.addView(View(c).apply {
            background = GradientDrawable().apply {
                setColor(outlineSoft)
                cornerRadius = c.dp(2).toFloat()
            }
        }, LinearLayout.LayoutParams(c.dp(38), c.dp(4)).apply {
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            bottomMargin = c.dp(14)
        })
        root.addView(text(c, title, 19f, true).apply { setPadding(0, 0, 0, c.dp(8)) })

        val selected = checked.toMutableSet()
        val list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        items.forEachIndexed { index, label ->
            val row = row(c).apply {
                minimumHeight = c.dp(48)
                setPadding(c.dp(10), c.dp(4), c.dp(8), c.dp(4))
                isClickable = true
                isFocusable = true
                background = c.paperCard(if (index in selected) pale else surface, 14, if (index in selected) blue else outlineSoft)
            }
            row.addView(text(c, label, 15f, index in selected).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, 0, 0, 0)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            val mark = if (multi)
                CheckBox(c).apply {
                    isClickable = false
                    isFocusable = false
                    buttonTintList = android.content.res.ColorStateList.valueOf(blue)
                    isChecked = index in selected
                    minWidth = 0
                    minimumWidth = 0
                    scaleX = 0.88f
                    scaleY = 0.88f
                }
            else
                TextView(c).apply {
                    text = if (index in selected) "✓" else ""
                    textSize = 18f
                    typeface = c.roundedTypeface(true)
                    setTextColor(primaryDark)
                    gravity = android.view.Gravity.CENTER
                }
            row.addView(mark, LinearLayout.LayoutParams(c.dp(32), c.dp(32)))
            row.setOnClickListener {
                if (multi) {
                    if (index in selected) selected.remove(index) else selected.add(index)
                    (mark as CheckBox).isChecked = index in selected
                    row.background = c.paperCard(if (index in selected) pale else surface, 14, if (index in selected) blue else outlineSoft)
                } else {
                    onApply(setOf(index))
                    dialog.dismiss()
                }
            }
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = c.dp(4) })
        }
        val rowHeight = c.dp(52)
        val maxHeight = c.dp(322)
        val scroll = ScrollView(c).apply { isFillViewport = false; addView(list) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, minOf(items.size * rowHeight + c.dp(4), maxHeight)))

        if (multi) {
            val footer = row(c).apply { setPadding(0, c.dp(12), 0, 0) }
            fun footerButton(label: String, primary: Boolean, action: () -> Unit) =
                button(c, label, primary, action).apply {
                    textSize = 14f
                    minHeight = c.dp(44)
                    minimumHeight = c.dp(44)
                    insetTop = 0
                    insetBottom = 0
                }
            val startGap = if (showAll) c.dp(5) else 0
            if (showAll) footer.addView(footerButton(allLabel ?: c.getString(com.familyrecipes.android.R.string.ui_a8b0c20416), false) {
                onApply(emptySet()); dialog.dismiss()
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = c.dp(5) })
            footer.addView(footerButton(c.getString(android.R.string.cancel), false) { dialog.dismiss(); onCancel?.invoke() },
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = startGap; marginEnd = c.dp(5) })
            footer.addView(footerButton(c.getString(android.R.string.ok), true) {
                val chosen = selected.toSet()
                if (validate != null && !validate(chosen)) return@footerButton
                onApply(chosen); dialog.dismiss()
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = c.dp(5) })
            root.addView(footer, LinearLayout.LayoutParams(-1, -2))
        }

        dialog.setContentView(root)
        dialog.show()
    }

    private fun extractHttpServerMessage(error: retrofit2.HttpException): String? = runCatching {
        val raw = error.response()?.errorBody()?.source()?.peek()?.readUtf8() ?: return@runCatching null
        com.google.gson.Gson().fromJson(raw, ApiResponse::class.java)
            ?.message?.trim()
            ?.takeIf { it.isNotEmpty() && it !in setOf("请求处理失败", "请求不可处理") }
    }.getOrNull()

    private fun localizeServerMessage(rawMsg: String): String? {
        val msg = rawMsg.trim()
        if (msg.isEmpty()) return null
        return if (UiStrings.isEnglish()) {
            when {
                msg.contains(" / ") -> msg.substringAfter(" / ").trim().takeIf { it.isNotEmpty() }
                msg.none { it in '\u4e00'..'\u9fff' } && !msg.startsWith("HTTP ", ignoreCase = true) -> msg
                else -> null
            }
        } else {
            msg.substringBefore(" / ").trim().takeIf { it.isNotEmpty() && !it.startsWith("HTTP ", ignoreCase = true) }
        }
    }

    fun errorMessage(c: Context, error: Throwable): String {
        if (error is retrofit2.HttpException) {
            extractHttpServerMessage(error)?.let { localizeServerMessage(it) }?.let { return it }
            return when (error.code()) {
                401 -> UiStrings.s(com.familyrecipes.android.R.string.review_login_required)
                403 -> UiStrings.s(com.familyrecipes.android.R.string.review_access_denied)
                404 -> UiStrings.s(com.familyrecipes.android.R.string.review_not_found)
                429 -> UiStrings.s(com.familyrecipes.android.R.string.review_rate_limited)
                else -> UiStrings.s(com.familyrecipes.android.R.string.review_request_failed)
            }
        }
        return when {
            error is java.net.SocketTimeoutException -> UiStrings.s(com.familyrecipes.android.R.string.review_timeout)
            error is java.io.IOException -> UiStrings.s(com.familyrecipes.android.R.string.review_offline)
            else -> error.message?.let { localizeServerMessage(it) }
                ?: UiStrings.s(com.familyrecipes.android.R.string.review_request_failed)
        }
    }

    fun toast(c: Context, error: Throwable) = Toast.makeText(c,errorMessage(c,error),Toast.LENGTH_LONG).show()

    fun <T> data(r: Response<ApiResponse<T>>): T {
        if(!r.isSuccessful) throw retrofit2.HttpException(r)
        check(r.body()?.code == 200) { ApiErrors.message(r, UiStrings.s(com.familyrecipes.android.R.string.ui_915593a1d4)) }
        return requireNotNull(r.body()?.data) { UiStrings.s(com.familyrecipes.android.R.string.ui_eb719e385c) }
    }

    fun ok(r: Response<out ApiResponse<*>>) {
        if(!r.isSuccessful) throw retrofit2.HttpException(r)
        check(r.body()?.code == 200) { ApiErrors.message(r, UiStrings.s(com.familyrecipes.android.R.string.ui_915593a1d4)) }
    }
}


/** Spinner with the app-styled compact dropdown instead of the oversized platform popup. */
class PaperSpinner(context: Context) : Spinner(context) {
    private fun px(n: Int) = (resources.displayMetrics.density * n).toInt()
    override fun performClick(): Boolean {
        val items = adapter ?: return false
        if (items.count == 0) return false
        val popup = androidx.appcompat.widget.ListPopupWindow(context)
        popup.anchorView = this
        popup.width = width.coerceAtLeast(px(160))
        popup.height = minOf(items.count * px(46) + px(8), px(300))
        popup.isModal = true
        popup.verticalOffset = px(4)
        popup.setBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply {
            setColor(Ui.surface)
            cornerRadius = px(16).toFloat()
            setStroke(px(1), Ui.outline)
        })
        popup.listView?.apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setPadding(px(4),px(4),px(4),px(4))
        }
        popup.setAdapter(object : BaseAdapter() {
            override fun getCount() = items.count
            override fun getItem(position: Int) = items.getItem(position)
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                return TextView(context).apply {
                    text = items.getItem(position).toString()
                    textSize = 15f
                    typeface = Typeface.create("sans-serif-rounded", if (position == selectedItemPosition) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (position == selectedItemPosition) Ui.primaryDark else Ui.ink)
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(px(14), 0, px(14), 0)
                    minHeight = px(46)
                    background = if (position == selectedItemPosition)
                        GradientDrawable().apply {
                            setColor(Ui.pale)
                            cornerRadius = px(10).toFloat()
                        }
                    else null
                }
            }
        })
        popup.setOnItemClickListener { _, _, position, _ ->
            setSelection(position)
            popup.dismiss()
        }
        popup.show()
        return true
    }
}
