package com.familyrecipes.android.ui.recipe

import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.CookingRecord
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.google.gson.Gson
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The cooking diary: one calendar, recipe filters and every cooking record. */
class CookingRecordsActivity : AppCompatActivity() {
    private lateinit var calendarHost: LinearLayout
    private lateinit var filterHost: LinearLayout
    private lateinit var listHost: LinearLayout
    private var month = YearMonth.now()
    private var selectedDate: LocalDate? = null
    private var selectedRecipeId: Long? = null
    private var records: List<CookingRecord> = emptyList()
    private var loading = true

    private val initialRecipeId get() = intent.getLongExtra("recipe_id", 0L).takeIf { it > 0 }
    private val initialRecipeName get() = intent.getStringExtra("recipe_name").orEmpty()
    private val isChinese get() = resources.configuration.locales[0].language == "zh"

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        selectedRecipeId = initialRecipeId
        val root = Ui.box(this)
        setContentView(Ui.scroll(this, root))

        val heading = Ui.row(this)
        heading.addView(Ui.back(this) { finish() })
        heading.addView(Ui.text(this, getString(R.string.cooking_records_title), 24f, true))
        root.addView(heading)
        root.addView(Ui.text(this, getString(R.string.cooking_records_subtitle), 14f).apply { setTextColor(Ui.muted) })

        calendarHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(calendarHost)
        val filters = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        filterHost = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, dp(8))
        }
        filters.addView(filterHost)
        root.addView(filters)
        listHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listHost)

        if (!PreferenceManager.isLoggedIn()) {
            loading = false
            calendarHost.visibility = View.GONE
            filterHost.visibility = View.GONE
            listHost.addView(Ui.text(this, getString(R.string.cooking_records_login), 16f))
            return
        }
        render()
        load()
    }

    private fun load() {
        lifecycleScope.launch {
            try {
                records = Ui.data(ApiClient.getService().allCookingRecords())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@CookingRecordsActivity, e)
            } finally {
                loading = false
                render()
            }
        }
    }

    private fun render() {
        renderCalendar()
        renderFilters()
        renderList()
    }

    private fun renderCalendar() {
        calendarHost.removeAllViews()
        val card = Ui.card(this).apply { setPadding(dp(10), dp(10), dp(10), dp(8)) }
        val header = Ui.row(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(navButton("‹") {
            month = month.minusMonths(1)
            if (selectedDate?.let { YearMonth.from(it) } != month) selectedDate = null
            render()
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        val title = Ui.text(this, monthTitle(), 19f, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 0)
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(navButton("›") {
            month = month.plusMonths(1)
            if (selectedDate?.let { YearMonth.from(it) } != month) selectedDate = null
            render()
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        header.addView(filterChip(getString(R.string.cooking_records_today), false) {
            month = YearMonth.now()
            selectedDate = LocalDate.now()
            render()
        }.apply { layoutParams = LinearLayout.LayoutParams(-2, dp(34)).apply { marginStart = dp(4) } })
        card.addView(header)

        val weekdays = if (isChinese) listOf("一", "二", "三", "四", "五", "六", "日")
        else listOf("M", "T", "W", "T", "F", "S", "S")
        val week = android.widget.GridLayout(this).apply { columnCount = 7 }
        weekdays.forEachIndexed { index, label ->
            week.addView(TextView(this).apply {
                text = label
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(Ui.muted)
                typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
            }, cellParams(0, index))
        }
        card.addView(week)

        val grid = android.widget.GridLayout(this).apply { columnCount = 7 }
        val first = month.atDay(1)
        val offset = (first.dayOfWeek.value - DayOfWeek.MONDAY.value + 7) % 7
        repeat(offset) { index ->
            grid.addView(View(this), cellParams(0, index))
        }
        var row = 0
        var column = offset
        for (day in 1..month.lengthOfMonth()) {
            if (column == 7) { column = 0; row++ }
            val date = month.atDay(day)
            grid.addView(dayCell(date), cellParams(row, column))
            column++
        }
        card.addView(grid)
        calendarHost.addView(card)
    }

    private fun cellParams(row: Int, column: Int) =
        android.widget.GridLayout.LayoutParams(
            android.widget.GridLayout.spec(row),
            android.widget.GridLayout.spec(column, 1f)
        ).apply {
            width = 0
            height = dp(46)
        }

    private fun navButton(label: String, action: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Ui.primaryDark)
            typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Ui.pale)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    private fun dayCell(date: LocalDate): LinearLayout {
        val selected = selectedDate == date
        val today = date == LocalDate.now()
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setOnClickListener {
                selectedDate = if (selectedDate == date) null else date
                render()
            }
        }
        val number = TextView(this).apply {
            text = date.dayOfMonth.toString()
            textSize = 14f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-rounded", if (selected || today) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(if (selected) Ui.onBlue else Ui.ink)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (selected) Ui.blue else android.graphics.Color.TRANSPARENT)
                if (today && !selected) setStroke(dp(1), Ui.blue)
            }
        }
        cell.addView(number, LinearLayout.LayoutParams(dp(32), dp(32)))
        val dot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (selected) Ui.primaryDark else Ui.blue)
            }
            visibility = if (hasRecordOn(date)) View.VISIBLE else View.INVISIBLE
        }
        cell.addView(dot, LinearLayout.LayoutParams(dp(4), dp(4)).apply { topMargin = dp(1) })
        return cell
    }

    private fun hasRecordOn(date: LocalDate) =
        records.any { it.cookedAt.take(10) == date.toString() }

    private fun monthTitle(): String {
        val locale = resources.configuration.locales[0]
        return if (isChinese) getString(R.string.cooking_records_month, month.year, month.monthValue)
        else month.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale))
    }

    private fun renderFilters() {
        filterHost.removeAllViews()
        val options = linkedMapOf<Long?, String>()
        options[null] = getString(R.string.cooking_records_all_recipes)
        records.mapNotNull { r -> r.recipeId?.let { id -> id to (r.recipeName.orEmpty().ifBlank { getString(R.string.cooking_records_recipe_missing) }) } }
            .distinctBy { it.first }
            .forEach { options[it.first] = it.second }
        initialRecipeId?.let { id ->
            if (!options.containsKey(id)) options[id] = initialRecipeName.ifBlank { getString(R.string.cooking_records_recipe_missing) }
        }
        options.forEach { (id, label) ->
            filterHost.addView(filterChip(label, selectedRecipeId == id) {
                selectedRecipeId = id
                render()
            }, LinearLayout.LayoutParams(-2, dp(34)).apply { marginEnd = dp(8) })
        }
    }

    private fun filterChip(label: String, active: Boolean, action: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(dp(12), 0, dp(12), 0)
            typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
            setTextColor(if (active) Ui.onBlue else Ui.primaryDark)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(17).toFloat()
                setColor(if (active) Ui.blue else Ui.pale)
                setStroke(dp(1), if (active) Ui.blue else Ui.outline)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    private fun renderList() {
        listHost.removeAllViews()
        val filtered = records.filter { record ->
            (selectedRecipeId == null || record.recipeId == selectedRecipeId) &&
                (selectedDate == null || record.cookedAt.take(10) == selectedDate.toString())
        }
        val summary = Ui.row(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(6))
        }
        summary.addView(Ui.text(this, getString(R.string.cooking_records_count, filtered.size), 15f, true),
            LinearLayout.LayoutParams(0, -2, 1f))
        selectedDate?.let { date ->
            summary.addView(filterChip(getString(R.string.cooking_records_clear_date), false) {
                selectedDate = null
                render()
            }, LinearLayout.LayoutParams(-2, dp(34)))
        }
        listHost.addView(summary)
        when {
            loading -> listHost.addView(Ui.text(this, "…", 16f))
            records.isEmpty() -> listHost.addView(Ui.text(this, getString(R.string.cooking_records_empty), 16f))
            filtered.isEmpty() -> listHost.addView(Ui.text(this, getString(R.string.cooking_records_empty_filter), 16f))
            else -> filtered.forEach { listHost.addView(recordCard(it)) }
        }
    }

    private fun recordCard(record: CookingRecord): View {
        val card = Ui.card(this).apply { setPadding(dp(10), dp(10), dp(10), dp(10)) }
        val row = Ui.row(this).apply { gravity = Gravity.TOP }
        val cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(R.drawable.placeholder_recipe)
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Ui.pale)
            }
            clipToOutline = true
        }
        row.addView(cover, LinearLayout.LayoutParams(dp(72), dp(76)).apply { marginEnd = dp(10) })
        val coverUrl = record.recipeCover
        if (!coverUrl.isNullOrBlank()) {
            Glide.with(this).load(com.familyrecipes.android.util.MediaImages.model(coverUrl))
                .placeholder(R.drawable.placeholder_recipe).centerCrop().into(cover)
        }
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        words.addView(Ui.text(this, dateLabel(record.cookedAt), 13f, true).apply {
            setTextColor(Ui.primaryDark)
            setPadding(0, 0, 0, dp(2))
        })
        words.addView(Ui.text(this, record.recipeName.orEmpty().ifBlank { getString(R.string.cooking_records_recipe_missing) }, 18f, true).apply {
            setPadding(0, 0, 0, dp(2))
        })
        val notes = record.notes.trim()
        words.addView(Ui.text(this, if (notes.isBlank()) getString(R.string.cooking_records_no_notes) else notes, 14f).apply {
            setTextColor(if (notes.isBlank()) Ui.muted else Ui.ink)
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, 0, 0, 0)
        })
        val photos = runCatching { Gson().fromJson(record.images, Array<String>::class.java) }.getOrNull().orEmpty()
        if (photos.isNotEmpty()) {
            words.addView(Ui.text(this, getString(R.string.cooking_records_photos, photos.size), 12f).apply {
                setTextColor(Ui.muted)
                setPadding(0, dp(3), 0, 0)
            })
        }
        row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(row)
        val recipeId = record.recipeId
        if (recipeId != null && recipeId > 0) {
            card.isClickable = true
            card.isFocusable = true
            card.setOnClickListener {
                startActivity(
                    Intent(this, RecipeDetailActivity::class.java)
                        .putExtra(RecipeDetailActivity.EXTRA_RECIPE_ID, recipeId)
                )
            }
        }
        return card
    }

    private fun dateLabel(value: String): String {
        val date = runCatching { LocalDate.parse(value.take(10)) }.getOrNull() ?: return value.take(10)
        val locale = resources.configuration.locales[0]
        val pattern = if (isChinese) "M月d日 EEEE" else "MMM d, EEEE"
        return date.format(DateTimeFormatter.ofPattern(pattern, locale))
    }
}
