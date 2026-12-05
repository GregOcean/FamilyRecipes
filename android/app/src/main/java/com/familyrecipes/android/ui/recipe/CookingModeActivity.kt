package com.familyrecipes.android.ui.recipe

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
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
import com.familyrecipes.android.timer.CookingTimerScheduler
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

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
    private lateinit var timerBanner: LinearLayout
    private lateinit var timerBannerText: TextView
    private var lastTimerSignature: String? = null
    private val timerHandler = Handler(Looper.getMainLooper())
    private val timerTick = object : Runnable {
        override fun run() {
            renderTimerBanner()
            timerHandler.postDelayed(this, 1_000L)
        }
    }
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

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

    override fun onStart() {
        super.onStart()
        timerHandler.removeCallbacks(timerTick)
        timerHandler.post(timerTick)
    }

    override fun onStop() {
        timerHandler.removeCallbacks(timerTick)
        super.onStop()
    }

    override fun onDestroy() {
        timerHandler.removeCallbacks(timerTick)
        super.onDestroy()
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
        root.addView(buildTimerBanner(), LinearLayout.LayoutParams(-1, -2).apply {
            leftMargin = dp(8)
            rightMargin = dp(8)
            bottomMargin = dp(6)
        })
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

    private fun buildTimerBanner(): LinearLayout {
        timerBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(7), dp(8), dp(7))
            background = with(Ui) { this@CookingModeActivity.paperCard(Ui.mustardSoft, 14, Ui.outlineSoft) }
            visibility = View.GONE
        }
        timerBanner.addView(Ui.text(this, "⏱", 18f, true).apply {
            setTextColor(Ui.primaryDark)
            setPadding(0, 0, dp(8), 0)
        })
        timerBannerText = Ui.text(this, "", 14f, true).apply {
            setTextColor(Ui.primaryDark)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, 0, 0, 0)
        }
        timerBanner.addView(timerBannerText, LinearLayout.LayoutParams(0, -2, 1f))
        val close = Ui.text(this, "×", 20f, true).apply {
            gravity = Gravity.CENTER
            setTextColor(Ui.primaryDark)
            setPadding(dp(10), 0, dp(8), 0)
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.cooking_mode_timer_cancel)
            setOnClickListener {
                CookingTimerScheduler.cancel(this@CookingModeActivity)
                renderTimerBanner()
                pager.adapter?.notifyItemChanged(currentStep)
            }
        }
        timerBanner.addView(close, LinearLayout.LayoutParams(dp(44), dp(34)))
        return timerBanner
    }

    private fun renderTimerBanner() {
        if (!::timerBanner.isInitialized || !::timerBannerText.isInitialized) return
        val timer = CookingTimerScheduler.stored(this)
            ?.takeIf { it.recipeId == (recipe?.id ?: 0L) }
        val signature = timer?.let { "${it.endAt}:${it.stepNumber}" } ?: "none"
        if (signature != lastTimerSignature) {
            lastTimerSignature = signature
            if (::pager.isInitialized) pager.adapter?.notifyItemChanged(currentStep)
        }
        if (timer == null) {
            timerBanner.visibility = View.GONE
            return
        }
        val remaining = timer.endAt - System.currentTimeMillis()
        timerBannerText.text = if (remaining <= 0L) {
            getString(R.string.cooking_mode_timer_finished, timer.stepNumber)
        } else {
            getString(
                R.string.cooking_mode_timer_active,
                timer.stepNumber,
                formatRemaining(remaining)
            )
        }
        timerBanner.visibility = View.VISIBLE
    }

    private fun formatRemaining(millis: Long): String {
        val total = ((millis.coerceAtLeast(0L) + 999L) / 1_000L).toInt()
        val hours = total / 3_600
        val minutes = (total % 3_600) / 60
        val seconds = total % 60
        return if (hours > 0) {
            String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
        }
    }

    private fun stepTimerCard(stepIndex: Int, step: CookingStep): LinearLayout {
        val active = CookingTimerScheduler.stored(this)
            ?.takeIf { it.recipeId == (recipe?.id ?: 0L) && it.stepIndex == stepIndex }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(11), dp(12), dp(11))
            isClickable = true
            isFocusable = true
            background = with(Ui) { this@CookingModeActivity.paperCard(Ui.pale, 16, Ui.outlineSoft) }
            setOnClickListener { showTimerSheet(stepIndex) }
        }
        card.addView(Ui.text(this, "⏱", 21f, true).apply {
            setTextColor(Ui.primaryDark)
            setPadding(0, 0, dp(10), 0)
        })
        val copy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val title = if (active != null) {
            val remaining = active.endAt - System.currentTimeMillis()
            if (remaining <= 0L) {
                getString(R.string.cooking_mode_timer_finished, active.stepNumber)
            } else {
                getString(
                    R.string.cooking_mode_timer_active_short,
                    formatRemaining(remaining)
                )
            }
        } else {
            getString(R.string.cooking_mode_timer)
        }
        copy.addView(Ui.text(this, title, 14f, true).apply {
            setTextColor(Ui.primaryDark)
            setPadding(0, 0, 0, dp(1))
        })
        val subtitle = when {
            active != null -> getString(R.string.cooking_mode_timer_sub)
            (step.duration ?: 0) > 0 -> getString(
                R.string.cooking_mode_timer_suggested,
                step.duration
            )
            else -> getString(R.string.cooking_mode_timer_sub)
        }
        copy.addView(Ui.text(this, subtitle, 12f).apply {
            setTextColor(Ui.muted)
            setPadding(0, 0, 0, 0)
        })
        card.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(Ui.text(this, "›", 22f, true).apply {
            setTextColor(Ui.primaryDark)
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, 0, 0)
        })
        return card
    }

    private fun showTimerSheet(stepIndex: Int) {
        val step = steps.getOrNull(stepIndex) ?: return
        val sheet = BottomSheetDialog(this)
        val content = Ui.box(this)
        content.addView(Ui.text(
            this,
            getString(R.string.cooking_mode_timer_title, stepIndex + 1),
            22f,
            true
        ))
        content.addView(Ui.text(this, getString(R.string.cooking_mode_timer_hint), 14f).apply {
            setTextColor(Ui.muted)
            setPadding(0, dp(2), 0, dp(12))
        })

        val current = CookingTimerScheduler.stored(this)
            ?.takeIf { it.recipeId == (recipe?.id ?: 0L) }
        if (current != null) {
            val remaining = current.endAt - System.currentTimeMillis()
            content.addView(Ui.text(
                this,
                if (remaining <= 0L) getString(R.string.cooking_mode_timer_finished, current.stepNumber)
                else getString(
                    R.string.cooking_mode_timer_active,
                    current.stepNumber,
                    formatRemaining(remaining)
                ),
                15f,
                true
            ).apply {
                setTextColor(Ui.primaryDark)
                setPadding(0, 0, 0, dp(8))
            })
            content.addView(Ui.button(this, getString(R.string.cooking_mode_timer_cancel)) {
                CookingTimerScheduler.cancel(this@CookingModeActivity)
                renderTimerBanner()
                pager.adapter?.notifyItemChanged(stepIndex)
                sheet.dismiss()
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        }

        if ((step.duration ?: 0) > 0) {
            content.addView(Ui.text(
                this,
                getString(R.string.cooking_mode_timer_suggested, step.duration),
                13f,
                true
            ).apply {
                setTextColor(Ui.mustard)
                setPadding(dp(2), dp(6), 0, dp(4))
            })
        }

        val presets = listOf(1, 3, 5, 10, 15, 20, 30)
        var selected = step.duration?.takeIf { it in presets } ?: 5
        lateinit var customInput: EditText
        val chips = mutableListOf<Pair<Int, TextView>>()
        val chipRows = listOf(
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            },
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
        )
        fun paintChips() {
            chips.forEach { (minutes, chip) ->
                val active = minutes == selected
                chip.setTextColor(if (active) Ui.onBlue else Ui.ink)
                chip.background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(if (active) Ui.primaryDark else Ui.surfaceAlt)
                    setStroke(dp(1), if (active) Ui.primaryDark else Ui.outlineSoft)
                }
            }
        }
        fun select(minutes: Int) {
            selected = minutes
            customInput.setText("")
            customInput.clearFocus()
            getSystemService(InputMethodManager::class.java)
                ?.hideSoftInputFromWindow(customInput.windowToken, 0)
            paintChips()
        }
        presets.forEachIndexed { index, minutes ->
            val chip = TextView(this).apply {
                text = getString(R.string.cooking_mode_minutes, minutes)
                textSize = 14f
                gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                isClickable = true
                isFocusable = true
                setOnClickListener { select(minutes) }
            }
            chips += minutes to chip
            val row = chipRows[if (index < 4) 0 else 1]
            row.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginEnd = dp(8)
            })
        }
        chipRows[0].getChildAt(3).layoutParams = (chipRows[0].getChildAt(3).layoutParams as LinearLayout.LayoutParams).apply { marginEnd = 0 }
        chipRows[1].getChildAt(chipRows[1].childCount - 1).layoutParams =
            (chipRows[1].getChildAt(chipRows[1].childCount - 1).layoutParams as LinearLayout.LayoutParams).apply { marginEnd = 0 }
        content.addView(chipRows[0], LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(4)
            bottomMargin = dp(6)
        })
        content.addView(chipRows[1], LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(8)
        })

        val custom = EditText(this).apply {
            hint = getString(R.string.cooking_mode_timer_custom_hint)
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(3))
            textSize = 16f
            setTextColor(Ui.ink)
            setHintTextColor(Ui.muted)
            minHeight = dp(48)
            val suggested = step.duration ?: 0
            if (suggested > 0 && suggested !in presets) setText(suggested.toString())
        }
        customInput = custom
        custom.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (!s.isNullOrEmpty()) {
                    selected = -1
                    paintChips()
                }
            }
        })
        if (custom.text.isNotEmpty()) selected = -1
        val customRow = Ui.row(this)
        customRow.addView(custom, LinearLayout.LayoutParams(0, -2, 1f))
        customRow.addView(Ui.text(this, getString(R.string.cooking_mode_minutes_unit), 14f).apply {
            setTextColor(Ui.muted)
            setPadding(dp(8), 0, 0, 0)
        })
        content.addView(customRow, LinearLayout.LayoutParams(-1, -2))
        paintChips()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !CookingTimerScheduler.canScheduleExactAlarms(this)
        ) {
            content.addView(Ui.text(this, getString(R.string.cooking_mode_timer_exact_hint), 12f).apply {
                setTextColor(Ui.mustard)
                setPadding(0, dp(8), 0, dp(2))
            })
            content.addView(Ui.pillButton(
                this,
                getString(R.string.cooking_mode_timer_exact_settings)
            ) { openExactAlarmSettings() })
        }

        content.addView(Ui.button(
            this,
            getString(if (current != null) R.string.cooking_mode_timer_restart
            else R.string.cooking_mode_timer_start),
            true
        ) {
            val minutes = custom.text.toString().toIntOrNull() ?: selected
            if (minutes !in 1..180) {
                Toast.makeText(
                    this@CookingModeActivity,
                    getString(R.string.cooking_mode_timer_invalid),
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                startTimer(stepIndex, minutes)
                sheet.dismiss()
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        sheet.setContentView(Ui.scroll(this, content))
        sheet.show()
    }

    private fun startTimer(stepIndex: Int, minutes: Int) {
        val recipe = recipe ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            Toast.makeText(
                this,
                getString(R.string.cooking_mode_timer_notification_hint),
                Toast.LENGTH_LONG
            ).show()
        }
        CookingTimerScheduler.start(this, recipe, stepIndex, minutes)
        renderTimerBanner()
        pager.adapter?.notifyItemChanged(stepIndex)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !CookingTimerScheduler.canScheduleExactAlarms(this)
        ) {
            Toast.makeText(
                this,
                getString(R.string.cooking_mode_timer_exact_hint),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun openExactAlarmSettings() {
        val intent = Intent(
            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
            Uri.parse("package:$packageName")
        )
        try {
            startActivity(intent)
        } catch (_: Exception) {
            startActivity(Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            ))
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
            val stepImage = step.image
            val imageUrl = stepImage ?: recipe?.coverImage
            val usingCover = stepImage.isNullOrBlank() && !imageUrl.isNullOrBlank()
            holder.body.gravity = if (usingCover) Gravity.TOP else Gravity.CENTER_VERTICAL
            if (!imageUrl.isNullOrBlank()) {
                val image = ImageView(holder.body.context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = GradientDrawable().apply {
                        cornerRadius = dp(22).toFloat()
                        setColor(Ui.pale)
                    }
                    clipToOutline = true
                }
                val frame = FrameLayout(holder.body.context)
                frame.addView(image, FrameLayout.LayoutParams(-1, -1))
                if (usingCover) {
                    frame.addView(Ui.text(this@CookingModeActivity, getString(R.string.cooking_mode_cover_image), 10f, true).apply {
                        setTextColor(Color.WHITE)
                        setPadding(dp(8), dp(3), dp(8), dp(3))
                        background = GradientDrawable().apply {
                            cornerRadius = dp(10).toFloat()
                            setColor(0xB3000000.toInt())
                        }
                    }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply {
                        leftMargin = dp(10)
                        bottomMargin = dp(10)
                    })
                }
                holder.body.addView(frame, LinearLayout.LayoutParams(
                    -1,
                    dp(if (usingCover) 130 else 260)
                ).apply {
                    bottomMargin = dp(if (usingCover) 12 else 18)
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
                    setPadding(0, dp(12), 0, 0)
                })
            }
            holder.body.addView(stepTimerCard(position, step), LinearLayout.LayoutParams(
                -1,
                -2
            ).apply { topMargin = dp(18) })
        }

        override fun getItemCount() = steps.size
    }

    private class StepHolder(val scroll: ScrollView, val body: LinearLayout) :
        RecyclerView.ViewHolder(scroll)
}
