package com.familyrecipes.android.ui.design

import com.familyrecipes.android.ui.design.UiStrings
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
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

    fun Context.paperCard(fill: Int, radius: Int = 20, stroke: Int? = outline): GradientDrawable =
        rounded(fill, dp(radius), stroke)

    fun Context.paperPill(fill: Int, stroke: Int? = outline): GradientDrawable =
        rounded(fill, dp(28), stroke)

    fun Context.paperIcon() = rounded(pale, dp(14), outlineSoft)

    private fun Context.roundedTypeface(bold: Boolean = false) =
        Typeface.create("sans-serif-rounded", if (bold) Typeface.BOLD else Typeface.NORMAL)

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

    fun text(c: Context, value: String, size: Float = 17f, bold: Boolean = false) =
        TextView(c).apply {
            text = value
            textSize = size
            setTextColor(ink)
            typeface = c.roundedTypeface(bold)
            includeFontPadding = false
            setPadding(0, c.dp(6), 0, c.dp(6))
        }

    fun button(c: Context, label: String, primary: Boolean = false, action: () -> Unit) =
        MaterialButton(c).apply {
            text = label
            textSize = 15f
            isAllCaps = false
            typeface = c.roundedTypeface(true)
            minHeight = c.dp(48)
            minimumHeight = c.dp(48)
            minWidth = 0
            minimumWidth = 0
            insetTop = c.dp(6)
            insetBottom = c.dp(6)
            cornerRadius = c.dp(24)
            setPadding(c.dp(14), c.dp(2), c.dp(14), c.dp(2))
            if (!primary) layoutParams = LinearLayout.LayoutParams(-2, -2)
            setTextColor(if (primary) onBlue else primaryDark)
            backgroundTintList =
                android.content.res.ColorStateList.valueOf(if (primary) blue else pale)
            strokeWidth = c.dp(1)
            strokeColor = android.content.res.ColorStateList.valueOf(
                if (primary) primaryDark else blue)
            setOnClickListener { action() }
        }

    /** 小型胶囊按钮：自绘描边，避免 MaterialButton 在紧凑高度下裁掉底部线条。 */
    fun pillButton(c: Context, label: String, action: () -> Unit) =
        TextView(c).apply {
            text = label
            textSize = 12f
            gravity = android.view.Gravity.CENTER
            typeface = c.roundedTypeface(true)
            setTextColor(primaryDark)
            isClickable = true
            isFocusable = true
            minHeight = c.dp(34)
            minimumHeight = c.dp(34)
            setPadding(c.dp(10), c.dp(3), c.dp(10), c.dp(3))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = c.dp(14).toFloat()
                setColor(pale)
                setStroke(c.dp(1), blue)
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
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = c.dp(10) }
        }

    fun select(c: Context, items: List<String>, selected: Int = 0, change: (Int) -> Unit) =
        Spinner(c).apply {
            minimumHeight = c.dp(52)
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
        box(c,14).apply {
            background = rounded(surface, c.dp(20), outline)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = c.dp(10) }
        }

    fun scroll(c: Context, box: View) =
        ScrollView(c).apply {
            isFillViewport = true
            addView(box)
        }

    fun tile(c: Context, label: String, icon: Int, tint: Int = pale, action: () -> Unit): LinearLayout =
        card(c).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=android.view.Gravity.CENTER_VERTICAL
            setPadding(c.dp(14), c.dp(12), c.dp(12), c.dp(12))
            background = rounded(tint, c.dp(18), outline)
            minimumHeight=c.dp(64)
            val art=ImageView(c).apply {
                setImageResource(icon)
                imageTintList=android.content.res.ColorStateList.valueOf(ink)
                setPadding(c.dp(7),c.dp(7),c.dp(7),c.dp(7))
                background=rounded(surface, c.dp(12), outlineSoft)
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            addView(art, LinearLayout.LayoutParams(c.dp(36),c.dp(36)).apply{marginEnd=c.dp(9)})
            addView(text(c,label,15f,true).apply{setPadding(0,0,0,0)},LinearLayout.LayoutParams(0,-2,1f))
            isFocusable=true; contentDescription=label
            setOnClickListener { action() }
        }

    fun entry(c: Context, title: String, subtitle: String, icon: Int, iconTint: Int = ink, iconBackground: Int = pale, action: () -> Unit): LinearLayout =
        row(c).apply {
            setPadding(c.dp(9),c.dp(7),c.dp(10),c.dp(7)); minimumHeight=c.dp(60)
            background=rounded(surface,c.dp(18),outline)
            val art=ImageView(c).apply {
                setImageResource(icon)
                imageTintList=android.content.res.ColorStateList.valueOf(iconTint)
                setPadding(c.dp(9),c.dp(9),c.dp(9),c.dp(9))
                background=rounded(iconBackground,c.dp(14),outlineSoft)
            }
            addView(art,LinearLayout.LayoutParams(c.dp(38),c.dp(38)))
            val words=box(c,0).apply {setBackgroundColor(Color.TRANSPARENT);setPadding(c.dp(12),0,c.dp(8),0)}
            words.addView(text(c,title,16f,true).apply{setPadding(0,0,0,if(subtitle.isBlank())0 else c.dp(3))})
            if(subtitle.isNotBlank()) words.addView(text(c,subtitle,14f).apply{setTextColor(muted);setPadding(0,0,0,0);maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END})
            addView(words,LinearLayout.LayoutParams(0,-2,1f));addView(text(c,"›",24f,true).apply{setTextColor(primaryDark)})
            layoutParams=LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=c.dp(7)}
            isFocusable=true;setOnClickListener{action()}
        }

    fun errorMessage(c: Context, error: Throwable): String = when {
        error is retrofit2.HttpException && error.code()==401 -> c.getString(com.familyrecipes.android.R.string.review_login_required)
        error is retrofit2.HttpException && error.code()==403 -> c.getString(com.familyrecipes.android.R.string.review_access_denied)
        error is retrofit2.HttpException && error.code()==404 -> c.getString(com.familyrecipes.android.R.string.review_not_found)
        error is retrofit2.HttpException && error.code()==429 -> c.getString(com.familyrecipes.android.R.string.review_rate_limited)
        error is java.net.SocketTimeoutException -> c.getString(com.familyrecipes.android.R.string.review_timeout)
        error is java.io.IOException -> c.getString(com.familyrecipes.android.R.string.review_offline)
        c.resources.configuration.locales[0].language=="en" -> c.getString(com.familyrecipes.android.R.string.review_request_failed)
        else -> error.message ?: c.getString(com.familyrecipes.android.R.string.review_request_failed)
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
