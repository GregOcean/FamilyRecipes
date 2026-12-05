package com.familyrecipes.android.ui.recipe

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.bumptech.glide.Glide
import com.familyrecipes.android.R
import com.familyrecipes.android.data.model.CookingStep
import com.familyrecipes.android.data.model.Recipe
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Immersive step-by-step cooking view. */
class CookingModeActivity : AppCompatActivity() {
    private var recipe: Recipe? = null
    private var steps: List<CookingStep> = emptyList()
    private lateinit var pager: ViewPager2
    private lateinit var strip: LinearLayout
    private lateinit var stripScroll: HorizontalScrollView
    private lateinit var nextRow: LinearLayout
    private lateinit var nextLabel: TextView
    private lateinit var nextText: TextView
    private lateinit var nextArrow: TextView
    private lateinit var leftArrow: ImageView
    private lateinit var rightArrow: ImageView
    private var currentStep = 0
    private val stripItems = mutableListOf<View>()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val loading = FrameLayout(this).apply {
            setBackgroundColor(Ui.bg)
            addView(ProgressBar(this@CookingModeActivity), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        setContentView(loading)
        val id = intent.getLongExtra("recipe_id", 0L)
        if (id <= 0) { finish(); return }
        lifecycleScope.launch {
            try {
                val loaded = Ui.data(ApiClient.getService().getRecipeDetail(id))
                recipe = loaded
                steps = loaded.steps.orEmpty().sortedBy { it.stepNumber }
                if (steps.isEmpty()) {
                    showEmpty(loaded)
                } else {
                    showCooking(loaded)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@CookingModeActivity, e)
                finish()
            }
        }
    }

    private fun showEmpty(recipe: Recipe) {
        val root = Ui.box(this)
        val top = topBar(recipe)
        root.addView(top)
        root.addView(Ui.text(this, getString(R.string.cooking_mode_empty_steps), 20f, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(80), 0, 0)
        })
        setContentView(root)
    }

    private fun showCooking(recipe: Recipe) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.bg)
            setPadding(dp(4), dp(8), dp(4), 0)
        }
        root.addView(topBar(recipe))
        pager = ViewPager2(this).apply {
            orientation = ViewPager2.ORIENTATION_HORIZONTAL
            adapter = StepAdapter()
            offscreenPageLimit = 2
        }
        val pagerFrame = FrameLayout(this).apply {
            addView(pager, FrameLayout.LayoutParams(-1, -1))
        }
        leftArrow = sideArrow(left = true)
        rightArrow = sideArrow(left = false)
        pagerFrame.addView(leftArrow, FrameLayout.LayoutParams(dp(32), dp(32),
            Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = dp(4) })
        pagerFrame.addView(rightArrow, FrameLayout.LayoutParams(dp(32), dp(32),
            Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dp(4) })
        root.addView(pagerFrame, LinearLayout.LayoutParams(-1, 0, 1f))

        val stripBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(10))
            setBackgroundColor(Ui.surface)
        }
        nextRow = nextPreview()
        stripBar.addView(nextRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        stripScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        stripScroll.addView(strip)
        stripBar.addView(stripScroll, LinearLayout.LayoutParams(-1, dp(62)))
        root.addView(stripBar)
        setContentView(root)
        strip.post {
            updateChrome(0)
            renderStrip(0)
        }
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                updateChrome(position)
                renderStrip(position)
                stripItems.getOrNull(position)?.let { item ->
                    stripScroll.post {
                        val centered = item.left - (stripScroll.width - item.width) / 2
                        stripScroll.smoothScrollTo(centered.coerceAtLeast(0), 0)
                    }
                }
            }
        })
        root.setOnApplyWindowInsetsListener { view, insets ->
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            view.setPadding(dp(4) + cutout.left, dp(8) + cutout.top, dp(4) + cutout.right, 0)
            insets
        }
    }

    private fun sideArrow(left: Boolean): ImageView = ImageView(this).apply {
        setImageResource(R.drawable.ic_arrow_right)
        if (left) rotation = 180f
        imageTintList = android.content.res.ColorStateList.valueOf(Ui.primaryDark)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Ui.surface)
            setStroke(dp(1), Ui.outline)
        }
        setPadding(dp(7), dp(7), dp(7), dp(7))
        alpha = 0.92f
        elevation = dp(2).toFloat()
        isClickable = true
        isFocusable = true
        contentDescription = getString(if (left) R.string.cooking_mode_prev_hint else R.string.cooking_mode_next_hint)
        setOnClickListener { goTo(currentStep + if (left) -1 else 1) }
    }

    private fun nextPreview(): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(10), dp(8))
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Ui.pale)
                setStroke(dp(1), Ui.outlineSoft)
            }
            setOnClickListener { goTo(currentStep + 1) }
        }
        val copy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        nextLabel = Ui.text(this, "", 10f, true).apply {
            setTextColor(Ui.mustard)
            letterSpacing = 0.1f
            setPadding(0, 0, 0, dp(1))
        }
        nextText = Ui.text(this, "", 14f, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, 0, 0, 0)
        }
        copy.addView(nextLabel)
        copy.addView(nextText)
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        nextArrow = Ui.text(this, "→", 18f, true).apply {
            gravity = Gravity.CENTER
            setTextColor(Ui.primaryDark)
            setPadding(dp(8), 0, dp(4), 0)
        }
        row.addView(nextArrow)
        return row
    }

    private fun goTo(position: Int) {
        if (position in steps.indices) pager.setCurrentItem(position, true)
    }

    private fun updateChrome(position: Int) {
        currentStep = position
        leftArrow.visibility = if (position > 0) View.VISIBLE else View.INVISIBLE
        rightArrow.visibility = if (position < steps.lastIndex) View.VISIBLE else View.INVISIBLE
        if (position < steps.lastIndex) {
            nextRow.visibility = View.VISIBLE
            nextLabel.text = getString(R.string.cooking_mode_up_next, position + 2)
            nextText.text = preview(steps[position + 1].description)
        } else {
            nextLabel.text = getString(R.string.cooking_mode_last_step)
            nextText.text = getString(R.string.cooking_mode_last_hint)
        }
        nextArrow.visibility = if (position < steps.lastIndex) View.VISIBLE else View.GONE
    }

    private fun preview(value: String?): String {
        val clean = com.familyrecipes.android.util.RecipeText.clean(value.orEmpty()).trim()
        return if (clean.length > 38) clean.take(38).trimEnd() + "…" else clean
    }

    private fun topBar(recipe: Recipe): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(2), dp(10), dp(4))
        }
        val back = Ui.back(this) { finish() }
        back.contentDescription = getString(R.string.cooking_mode_back)
        bar.addView(back)
        bar.addView(Ui.text(this, recipe.name, 16f, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(2), 0, dp(8), 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(Ui.pillButton(this, getString(R.string.cooking_mode_ingredients)) { showIngredients() })
        return bar
    }

    private fun showIngredients() {
        val recipe = recipe ?: return
        val sheet = BottomSheetDialog(this)
        val content = Ui.box(this)
        content.addView(Ui.text(this, getString(R.string.cooking_mode_ingredients_title), 22f, true))
        if (!recipe.coverImage.isNullOrBlank()) {
            val cover = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(Ui.pale)
                }
                clipToOutline = true
            }
            content.addView(cover, LinearLayout.LayoutParams(-1, dp(180)).apply {
                topMargin = dp(8)
                bottomMargin = dp(8)
            })
            Glide.with(this).load(com.familyrecipes.android.util.MediaImages.model(recipe.coverImage))
                .placeholder(R.drawable.placeholder_recipe).centerCrop().into(cover)
        }
        val ingredients = recipe.ingredients.orEmpty()
        if (ingredients.isEmpty()) {
            content.addView(Ui.text(this, getString(R.string.cooking_mode_no_ingredients), 16f))
        } else {
            ingredients.forEach { item ->
                val row = Ui.row(this).apply {
                    setPadding(0, dp(7), 0, dp(7))
                }
                val name = item.ingredient?.name.orEmpty()
                val thumb = ImageView(this).apply {
                    setImageDrawable(com.familyrecipes.android.util.IngredientIcon.drawable(name, item.ingredient?.category.orEmpty()))
                    setPadding(dp(6), dp(6), dp(6), dp(6))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(Ui.surfaceAlt)
                        setStroke(dp(1), Ui.outlineSoft)
                    }
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                row.addView(thumb, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(10) })
                row.addView(Ui.text(this, name, 18f).apply {
                    setPadding(0, 0, 0, 0)
                }, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(Ui.text(this, item.amount.orEmpty(), 16f).apply {
                    setTextColor(Ui.muted)
                    setPadding(0, 0, 0, 0)
                })
                content.addView(row)
            }
        }
        sheet.setContentView(Ui.scroll(this, content))
        sheet.show()
    }

    private fun renderStrip(current: Int) {
        if (!::strip.isInitialized) return
        strip.removeAllViews()
        stripItems.clear()
        steps.forEachIndexed { index, _ ->
            val completed = index < current
            val active = index == current
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(when {
                        active -> Ui.pale
                        completed -> Ui.green
                        else -> Ui.surfaceAlt
                    })
                    setStroke(
                        dp(if (active) 2 else 1),
                        when {
                            active -> Ui.blue
                            completed -> Ui.outlineSoft
                            else -> Ui.outline
                        }
                    )
                }
                setOnClickListener { goTo(index) }
            }
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(Ui.text(this, getString(R.string.cooking_mode_step_short, index + 1), 10f, true).apply {
                letterSpacing = 0.08f
                setTextColor(if (active) Ui.primaryDark else Ui.ink)
                setPadding(0, 0, 0, 0)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (completed) {
                top.addView(Ui.text(this, "★", 11f, true).apply {
                    setTextColor(Ui.mustard)
                    setPadding(dp(2), 0, 0, 0)
                })
            }
            item.addView(top)
            item.addView(Ui.text(
                this,
                getString(when {
                    active -> R.string.cooking_mode_now
                    completed -> R.string.cooking_mode_done
                    else -> R.string.cooking_mode_todo
                }),
                10f,
                active
            ).apply {
                setTextColor(when {
                    active -> Ui.primaryDark
                    completed -> Ui.muted
                    else -> Ui.muted
                })
                letterSpacing = 0.06f
                setPadding(0, dp(1), 0, 0)
            })
            strip.addView(item, LinearLayout.LayoutParams(dp(76), dp(56)))
            stripItems.add(item)
            if (index < steps.lastIndex) {
                strip.addView(Ui.text(this, "›", 16f, true).apply {
                    gravity = Gravity.CENTER
                    setTextColor(Ui.outline)
                    setPadding(0, 0, 0, 0)
                }, LinearLayout.LayoutParams(dp(10), dp(56)))
            }
        }
    }

    private inner class StepAdapter : RecyclerView.Adapter<StepHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StepHolder {
            val scroll = ScrollView(parent.context).apply {
                isFillViewport = true
                layoutParams = ViewGroup.LayoutParams(-1, -1)
                overScrollMode = View.OVER_SCROLL_NEVER
                setBackgroundColor(Ui.bg)
            }
            val body = LinearLayout(parent.context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = ViewGroup.LayoutParams(-1, -1)
                setPadding(dp(38), dp(20), dp(38), dp(32))
            }
            scroll.addView(body)
            return StepHolder(scroll, body)
        }

        override fun onBindViewHolder(holder: StepHolder, position: Int) {
            val step = steps[position]
            holder.body.removeAllViews()
            val imageUrl = step.image ?: recipe?.coverImage
            if (!imageUrl.isNullOrBlank()) {
                val image = ImageView(holder.body.context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = GradientDrawable().apply {
                        cornerRadius = dp(22).toFloat()
                        setColor(Ui.pale)
                    }
                    clipToOutline = true
                }
                holder.body.addView(image, LinearLayout.LayoutParams(-1, dp(260)).apply {
                    bottomMargin = dp(18)
                })
                Glide.with(this@CookingModeActivity)
                    .load(com.familyrecipes.android.util.MediaImages.model(imageUrl))
                    .placeholder(R.drawable.placeholder_recipe)
                    .centerCrop()
                    .into(image)
            }
            holder.body.addView(Ui.text(
                this@CookingModeActivity,
                getString(R.string.cooking_mode_step, position + 1, steps.size),
                14f, true
            ).apply {
                setTextColor(Ui.primaryDark)
                setPadding(0, 0, 0, dp(6))
            })
            val text = TextView(this@CookingModeActivity).apply {
                text = com.familyrecipes.android.util.RecipeText.clean(step.description)
                textSize = 30f
                setTextColor(Ui.ink)
                typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
                includeFontPadding = false
                setLineSpacing(dp(9).toFloat(), 1.12f)
                setPadding(0, 0, 0, 0)
            }
            holder.body.addView(text, LinearLayout.LayoutParams(-1, -2))
            if ((step.duration ?: 0) > 0) {
                holder.body.addView(Ui.text(
                    this@CookingModeActivity,
                    getString(R.string.minutes_value, step.duration),
                    14f
                ).apply {
                    setTextColor(Ui.muted)
                    setPadding(0, dp(16), 0, 0)
                })
            }
        }

        override fun getItemCount() = steps.size
    }

    private class StepHolder(val scroll: ScrollView, val body: LinearLayout) :
        RecyclerView.ViewHolder(scroll)
}
