package com.familyrecipes.android.ui.recipe

import android.Manifest
import android.app.Activity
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
import android.widget.NumberPicker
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
    private var currentRecipeId = 0L
    private var switchingRecipe = false
    private var suppressPageSave = false
    private lateinit var titleView: TextView
    private lateinit var timerButton: LinearLayout
    private lateinit var timerLabel: TextView
    private lateinit var recipeTabs: LinearLayout
    private lateinit var recipeTabsScroll: HorizontalScrollView
    private lateinit var progressFill: View
    private lateinit var progressLabel: TextView
    private var sessionItems: List<CookingSessionStore.Item> = emptyList()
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
    private val timerTitleTag = "cooking-timer-title"
    private val timerSubtitleTag = "cooking-timer-subtitle"
    private val timerHandler = Handler(Looper.getMainLooper())
    private val timerTick = object : Runnable {
        override fun run() {
            updateVisibleTimerCard()
            updateTimerButton()
            timerHandler.postDelayed(this, 1_000L)
        }
    }
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val addRecipeLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.getLongExtra("recipe_id", 0L)?.takeIf { it > 0L }?.let { addRecipe(it) }
            }
        }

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
        val requestedId = intent.getLongExtra("recipe_id", 0L)
        sessionItems = CookingSessionStore.items(this)
        val selectedId = CookingSessionStore.selectedId(this)
        val id = requestedId.takeIf { it > 0L }
            ?: selectedId.takeIf { it > 0L }
            ?: sessionItems.lastOrNull()?.recipeId
            ?: 0L
        if (id <= 0L) { finish(); return }
        val existing = sessionItems.firstOrNull { it.recipeId == id }
        if (existing == null && sessionItems.size >= CookingSessionStore.MAX_RECIPES) {
            Toast.makeText(this, R.string.cooking_session_limit, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        currentRecipeId = id
        lifecycleScope.launch {
            try {
                val loaded = Ui.data(ApiClient.getService().getRecipeDetail(id))
                val loadedSteps = loaded.steps.orEmpty().sortedBy { it.stepNumber }
                if (loadedSteps.isEmpty()) {
                    showEmpty(loaded)
                    return@launch
                }
                val startStep = existing?.currentStep ?: 0
                CookingSessionStore.addOrUpdate(this@CookingModeActivity, loaded, loadedSteps.size, startStep)
                sessionItems = CookingSessionStore.items(this@CookingModeActivity)
                recipe = loaded
                steps = loadedSteps
                showCooking(loaded, startStep)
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

    private fun showCooking(recipe: Recipe, initialStep: Int = 0) {
        currentStep = initialStep.coerceIn(0, (steps.size - 1).coerceAtLeast(0))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.bg)
            setPadding(dp(4), dp(8), dp(4), 0)
        }
        root.addView(topBar(recipe))
        recipeTabsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        recipeTabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        recipeTabsScroll.addView(recipeTabs)
        root.addView(recipeTabsScroll, LinearLayout.LayoutParams(-1, dp(58)))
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
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setBackgroundColor(Ui.surface)
        }
        nextRow = nextPreview()
        stripBar.addView(nextRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        stripScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        stripScroll.addView(strip)
        stripBar.addView(stripScroll, LinearLayout.LayoutParams(-1, dp(34)))
        val progressRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        progressRow.addView(progressBar(), LinearLayout.LayoutParams(0, dp(24), 1f))
        val end = TextView(this).apply {
            text = getString(R.string.cooking_mode_end)
            textSize = 12f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
            setTextColor(getColor(R.color.error))
            isClickable = true
            isFocusable = true
            minHeight = dp(30)
            minimumHeight = dp(30)
            setPadding(dp(10), 0, dp(10), 0)
            background = GradientDrawable().apply {
                cornerRadius = dp(15).toFloat()
                setColor(Ui.surface)
                setStroke(dp(1), getColor(R.color.error))
            }
            setOnClickListener { endCooking() }
        }
        progressRow.addView(end, LinearLayout.LayoutParams(-2, dp(30)).apply { marginStart = dp(8) })
        stripBar.addView(progressRow, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(2)
        })
        root.addView(stripBar)
        setContentView(root)
        currentStep = initialStep.coerceIn(0, (steps.size - 1).coerceAtLeast(0))
        renderRecipeTabs()
        suppressPageSave = true
        strip.post {
            updateChrome(currentStep)
            renderStrip(currentStep)
            pager.setCurrentItem(currentStep, false)
            updateProgress()
            pager.post {
                suppressPageSave = false
                currentStep = pager.currentItem.coerceIn(0, steps.lastIndex.coerceAtLeast(0))
                updateChrome(currentStep)
                renderStrip(currentStep)
                updateProgress()
            }
        }
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                if (suppressPageSave || switchingRecipe) return
                currentStep = position
                CookingSessionStore.updateStep(
                    this@CookingModeActivity,
                    currentRecipeId,
                    position
                )
                sessionItems = CookingSessionStore.items(this@CookingModeActivity)
                updateChrome(position)
                renderStrip(position)
                renderRecipeTabs()
                updateProgress()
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

    private fun progressBar(): View {
        val frame = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(11).toFloat()
                setColor(Ui.surfaceAlt)
                setStroke(dp(1), Ui.outlineSoft)
            }
            clipToOutline = true
        }
        progressFill = View(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(11).toFloat()
                setColor(0x667FA89A)
            }
        }
        frame.addView(progressFill, FrameLayout.LayoutParams(0, -1))
        progressLabel = Ui.text(this, "", 11f, true).apply {
            gravity = Gravity.CENTER
            setTextColor(Ui.ink)
            letterSpacing = 0.04f
        }
        frame.addView(progressLabel, FrameLayout.LayoutParams(-1, -1))
        return frame
    }

    private fun updateProgress() {
        if (!::progressFill.isInitialized) return
        val total = steps.size
        val current = (currentStep + 1).coerceAtMost(total.coerceAtLeast(1))
        progressLabel.text = getString(R.string.cooking_mode_progress, current, total)
        progressFill.post {
            val width = (progressFill.parent as? View)?.width ?: 0
            val fraction = if (total > 0) current.toFloat() / total else 0f
            val fillWidth = (width * fraction).toInt().coerceAtLeast(if (total > 0) dp(24) else 0)
            progressFill.layoutParams = FrameLayout.LayoutParams(fillWidth, -1)
        }
    }

    private fun renderRecipeTabs() {
        if (!::recipeTabs.isInitialized) return
        sessionItems = CookingSessionStore.items(this)
        val scrollX = recipeTabsScroll.scrollX
        recipeTabs.removeAllViews()
        sessionItems.forEach { item ->
            val active = item.recipeId == currentRecipeId
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(6), dp(10), dp(6))
                isClickable = true
                isFocusable = true
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(if (active) Ui.pale else Ui.surfaceAlt)
                    setStroke(dp(if (active) 2 else 1), if (active) Ui.blue else Ui.outlineSoft)
                }
                setOnClickListener { switchToRecipe(item.recipeId) }
                setOnLongClickListener {
                    showSessionSheet(item.recipeId)
                    true
                }
            }
            val thumb = FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(9).toFloat()
                    setColor(Ui.surface)
                }
                clipToOutline = true
            }
            if (!item.coverImage.isNullOrBlank()) {
                val image = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                }
                thumb.addView(image, FrameLayout.LayoutParams(-1, -1))
                Glide.with(this).load(com.familyrecipes.android.util.MediaImages.model(item.coverImage))
                    .placeholder(R.drawable.placeholder_recipe).error(R.drawable.placeholder_recipe).centerCrop().into(image)
            } else {
                thumb.addView(Ui.text(this, "🍲", 15f).apply {
                    gravity = Gravity.CENTER
                }, FrameLayout.LayoutParams(-1, -1))
            }
            chip.addView(thumb, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(7) })
            val copy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            copy.addView(Ui.text(this, item.recipeName, 12f, active).apply {
                maxLines = 1
                maxWidth = dp(96)
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(if (active) Ui.primaryDark else Ui.ink)
                setPadding(0, 0, 0, dp(1))
            })
            val total = item.totalSteps
            val label = if (total > 0) {
                "${(item.currentStep + 1).coerceAtMost(total)}/$total"
            } else "—"
            copy.addView(Ui.text(this, label, 10f, true).apply {
                setTextColor(Ui.muted)
                setPadding(0, 0, 0, 0)
            })
            chip.addView(copy)
            recipeTabs.addView(chip, LinearLayout.LayoutParams(-2, dp(48)).apply { marginEnd = dp(6) })
        }
        if (sessionItems.size < CookingSessionStore.MAX_RECIPES) {
            val add = Ui.pillButton(this, "＋") { launchRecipePicker() }.apply {
                contentDescription = getString(R.string.cooking_session_add_recipe)
                minWidth = dp(44)
                minimumWidth = dp(44)
                setPadding(dp(10), 0, dp(10), 0)
            }
            recipeTabs.addView(add, LinearLayout.LayoutParams(dp(44), dp(40)).apply {
                gravity = Gravity.CENTER_VERTICAL
                marginEnd = dp(6)
            })
        }
        recipeTabsScroll.post { recipeTabsScroll.scrollTo(scrollX, 0) }
    }

    private fun switchToRecipe(recipeId: Long) {
        if (switchingRecipe || recipeId == currentRecipeId) return
        val latest = CookingSessionStore.items(this).firstOrNull { it.recipeId == recipeId }
            ?: sessionItems.firstOrNull { it.recipeId == recipeId } ?: return
        switchingRecipe = true
        CookingSessionStore.updateStep(this, currentRecipeId, currentStep)
        lifecycleScope.launch {
            try {
                val loaded = Ui.data(ApiClient.getService().getRecipeDetail(recipeId))
                val loadedSteps = loaded.steps.orEmpty().sortedBy { it.stepNumber }
                if (loadedSteps.isEmpty()) {
                    Toast.makeText(this@CookingModeActivity, R.string.cooking_mode_empty_steps, Toast.LENGTH_SHORT).show()
                    CookingSessionStore.remove(this@CookingModeActivity, recipeId)
                    sessionItems = CookingSessionStore.items(this@CookingModeActivity)
                    renderRecipeTabs()
                    if (recipeId == currentRecipeId && sessionItems.isEmpty()) finish()
                    return@launch
                }
                currentRecipeId = recipeId
                CookingSessionStore.select(this@CookingModeActivity, recipeId)
                CookingSessionStore.addOrUpdate(
                    this@CookingModeActivity, loaded, loadedSteps.size, latest.currentStep
                )
                sessionItems = CookingSessionStore.items(this@CookingModeActivity)
                recipe = loaded
                steps = loadedSteps
                titleView.text = loaded.name
                currentStep = latest.currentStep.coerceIn(0, loadedSteps.lastIndex)
                suppressPageSave = true
                pager.adapter?.notifyDataSetChanged()
                pager.setCurrentItem(currentStep, false)
                updateChrome(currentStep)
                renderStrip(currentStep)
                renderRecipeTabs()
                updateProgress()
                pager.post {
                    suppressPageSave = false
                    currentStep = pager.currentItem.coerceIn(0, steps.lastIndex.coerceAtLeast(0))
                    CookingSessionStore.updateStep(this@CookingModeActivity, recipeId, currentStep)
                    sessionItems = CookingSessionStore.items(this@CookingModeActivity)
                    updateChrome(currentStep)
                    renderStrip(currentStep)
                    renderRecipeTabs()
                    updateProgress()
                    switchingRecipe = false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@CookingModeActivity, e)
                suppressPageSave = false
                switchingRecipe = false
            }
        }
    }

    private fun addRecipe(recipeId: Long) {
        val existing = CookingSessionStore.items(this).firstOrNull { it.recipeId == recipeId }
        if (existing == null && sessionItems.size >= CookingSessionStore.MAX_RECIPES) {
            showSessionSheet(null)
            return
        }
        lifecycleScope.launch {
            try {
                val loaded = Ui.data(ApiClient.getService().getRecipeDetail(recipeId))
                val loadedSteps = loaded.steps.orEmpty().sortedBy { it.stepNumber }
                if (loadedSteps.isEmpty()) {
                    Toast.makeText(this@CookingModeActivity, R.string.cooking_mode_empty_steps, Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val result = CookingSessionStore.addOrUpdate(
                    this@CookingModeActivity, loaded, loadedSteps.size,
                    existing?.currentStep ?: 0
                )
                if (result == CookingSessionStore.AddResult.FULL) {
                    showSessionSheet(null)
                    return@launch
                }
                sessionItems = CookingSessionStore.items(this@CookingModeActivity)
                switchToRecipe(recipeId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@CookingModeActivity, e)
            }
        }
    }

    private fun launchRecipePicker() {
        if (CookingSessionStore.items(this).size >= CookingSessionStore.MAX_RECIPES) {
            showSessionSheet(null)
            return
        }
        val intent = Intent(this, RecipePickerActivity::class.java)
            .putExtra("pick_one", true)
        addRecipeLauncher.launch(intent)
    }

    private fun showSessionSheet(removeFirst: Long?) {
        val sheet = BottomSheetDialog(this)
        val content = Ui.box(this)
        content.addView(Ui.text(this, getString(R.string.cooking_session_title), 22f, true))
        content.addView(Ui.text(this, getString(R.string.cooking_session_hint), 13f).apply {
            setTextColor(Ui.muted)
            setPadding(0, dp(2), 0, dp(10))
        })
        val list = CookingSessionStore.items(this)
        list.forEach { item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(7), 0, dp(7))
            }
            val total = item.totalSteps
            row.addView(Ui.text(
                this,
                item.recipeName + if (total > 0) "  ${item.currentStep + 1}/$total" else "",
                16f,
                item.recipeId == currentRecipeId
            ).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Ui.pillButton(this, getString(R.string.cooking_session_end_one)) {
                CookingSessionStore.remove(this@CookingModeActivity, item.recipeId)
                sheet.dismiss()
                sessionItems = CookingSessionStore.items(this@CookingModeActivity)
                renderRecipeTabs()
                if (item.recipeId == currentRecipeId) {
                    val next = sessionItems.lastOrNull()
                    if (next == null) finish() else switchToRecipe(next.recipeId)
                }
            })
            content.addView(row)
        }
        content.addView(Ui.button(this, getString(R.string.cooking_session_end_all)) {
            CookingSessionStore.clear(this@CookingModeActivity)
            sheet.dismiss()
            finish()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        if (list.size >= CookingSessionStore.MAX_RECIPES) {
            content.addView(Ui.text(this, getString(R.string.cooking_session_full_hint), 12f).apply {
                setTextColor(Ui.mustard)
                setPadding(0, dp(8), 0, 0)
            })
        }
        sheet.setContentView(Ui.scroll(this, content))
        sheet.show()
        if (removeFirst != null) {
            // 长按胶囊时直接滚到对应行，便于确认要结束哪道菜。
            content.post { content.requestFocus() }
        }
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
        copy.addView(Ui.text(this, timerCardTitle(stepIndex), 14f, true).apply {
            tag = timerTitleTag
            setTextColor(Ui.primaryDark)
            setPadding(0, 0, 0, dp(1))
        })
        copy.addView(Ui.text(this, timerCardSubtitle(stepIndex, step), 12f).apply {
            tag = timerSubtitleTag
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

    private fun timerCardTitle(stepIndex: Int): String {
        val active = CookingTimerScheduler.timer(this, recipe?.id ?: 0L, stepIndex)
        if (active == null) return getString(R.string.cooking_mode_timer)
        val remaining = active.endAt - System.currentTimeMillis()
        return if (remaining <= 0L) {
            getString(R.string.cooking_mode_timer_finished, active.stepNumber)
        } else {
            getString(
                R.string.cooking_mode_timer_active_short,
                formatRemaining(remaining)
            )
        }
    }

    private fun timerCardSubtitle(stepIndex: Int, step: CookingStep): String {
        val active = CookingTimerScheduler.timer(this, recipe?.id ?: 0L, stepIndex)
        return when {
            active != null -> getString(R.string.cooking_mode_timer_sub)
            (step.duration ?: 0) > 0 -> getString(
                R.string.cooking_mode_timer_suggested,
                step.duration
            )
            else -> getString(R.string.cooking_mode_timer_sub)
        }
    }

    private fun updateVisibleTimerCard() {
        if (!::pager.isInitialized) return
        val position = currentStep
        val step = steps.getOrNull(position) ?: return
        val recycler = pager.getChildAt(0) as? RecyclerView ?: return
        val holder = recycler.findViewHolderForAdapterPosition(position) ?: return
        holder.itemView.findViewWithTag<TextView>(timerTitleTag)?.text =
            timerCardTitle(position)
        holder.itemView.findViewWithTag<TextView>(timerSubtitleTag)?.text =
            timerCardSubtitle(position, step)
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

        val current = CookingTimerScheduler.timer(
            this,
            recipe?.id ?: 0L,
            stepIndex
        )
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
                CookingTimerScheduler.cancel(
                    this@CookingModeActivity,
                    recipe?.id ?: 0L,
                    stepIndex
                )
                pager.adapter?.notifyItemChanged(stepIndex)
                sheet.dismiss()
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        }

        val suggestedSeconds = ((step.duration ?: 0).coerceAtLeast(0) * 60)
        if (suggestedSeconds > 0) {
            content.addView(Ui.text(
                this,
                getString(R.string.cooking_mode_timer_suggested, step.duration ?: 0),
                13f,
                true
            ).apply {
                setTextColor(Ui.mustard)
                setPadding(dp(2), dp(6), 0, dp(4))
            })
        }

        fun timerPicker(max: Int, initial: Int): NumberPicker =
            NumberPicker(this).apply {
                minValue = 0
                maxValue = max
                value = initial.coerceIn(0, max)
                wrapSelectorWheel = true
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                setBackgroundColor(Color.TRANSPARENT)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setSelectionDividerHeight(0)
                }
                setFormatter { String.format(Locale.US, "%02d", it) }
                post {
                    for (i in 0 until childCount) {
                        val child = getChildAt(i)
                        if (child is EditText) {
                            child.setTextSize(30f)
                            child.setTextColor(Ui.ink)
                            child.typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
                            child.setBackgroundColor(Color.TRANSPARENT)
                            child.gravity = Gravity.CENTER
                            child.setPadding(0, 0, 0, 0)
                            child.isFocusable = false
                            child.isClickable = false
                        }
                    }
                }
            }

        val remainingSeconds = current?.let {
            (((it.endAt - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)).toInt()
        } ?: 0
        val initialTotal = if (remainingSeconds > 0) remainingSeconds
        else suggestedSeconds.takeIf { it > 0 } ?: 300
        val hourPicker = timerPicker(23, (initialTotal / 3600).coerceAtMost(23))
        val minutePicker = timerPicker(59, (initialTotal % 3600) / 60)
        val secondPicker = timerPicker(59, initialTotal % 60)

        fun unitColumn(picker: NumberPicker, unit: String): LinearLayout =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(picker, LinearLayout.LayoutParams(-1, dp(154)))
                addView(Ui.text(this@CookingModeActivity, unit, 13f, true).apply {
                    setTextColor(Ui.muted)
                    gravity = Gravity.CENTER
                    setPadding(0, 0, 0, 0)
                }, LinearLayout.LayoutParams(-1, -2))
            }

        val wheelCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(Ui.surface)
                setStroke(dp(1), Ui.pale)
            }
            addView(LinearLayout(this@CookingModeActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    unitColumn(hourPicker, getString(R.string.cooking_mode_timer_hour_unit)),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                addView(
                    unitColumn(minutePicker, getString(R.string.cooking_mode_timer_minute_unit)),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                addView(
                    unitColumn(secondPicker, getString(R.string.cooking_mode_timer_second_unit)),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
            }, LinearLayout.LayoutParams(-1, -2))
            addView(Ui.text(
                this@CookingModeActivity,
                getString(R.string.cooking_mode_timer_wheel_hint),
                12f
            ).apply {
                setTextColor(Ui.muted)
                gravity = Gravity.CENTER
                setPadding(0, dp(2), 0, 0)
            }, LinearLayout.LayoutParams(-1, -2))
        }
        content.addView(wheelCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })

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
            val seconds = hourPicker.value * 3600 + minutePicker.value * 60 + secondPicker.value
            if (seconds < 1) {
                Toast.makeText(
                    this@CookingModeActivity,
                    getString(R.string.cooking_mode_timer_invalid),
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                startTimer(stepIndex, seconds)
                sheet.dismiss()
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        sheet.setContentView(Ui.scroll(this, content))
        sheet.show()
    }

    private fun startTimer(stepIndex: Int, seconds: Int) {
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
        CookingTimerScheduler.start(this, recipe, stepIndex, seconds)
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
            minimumHeight = dp(30)
            setPadding(dp(8), 0, dp(6), 0)
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                cornerRadius = dp(15).toFloat()
                setColor(Ui.pale)
                setStroke(dp(1), Ui.outlineSoft)
            }
            setOnClickListener { goTo(currentStep + 1) }
        }
        nextLabel = Ui.text(this, "", 9f, true).apply {
            setTextColor(Ui.mustard)
            letterSpacing = 0.08f
            maxLines = 1
            setPadding(0, 0, dp(6), 0)
        }
        nextText = Ui.text(this, "", 12f, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, 0, 0, 0)
        }
        row.addView(nextLabel)
        row.addView(nextText, LinearLayout.LayoutParams(0, -2, 1f))
        nextArrow = Ui.text(this, "→", 15f, true).apply {
            gravity = Gravity.CENTER
            setTextColor(Ui.primaryDark)
            setPadding(dp(6), 0, dp(2), 0)
        }
        row.addView(nextArrow)
        return row
    }

    private fun goTo(position: Int) {
        if (position in steps.indices) pager.setCurrentItem(position, true)
    }

    private fun updateChrome(position: Int) {
        currentStep = position
        updateTimerButton()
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

    private fun updateTimerButton() {
        if (!::timerButton.isInitialized || !::timerLabel.isInitialized) return
        val active = CookingTimerScheduler.timer(this, recipe?.id ?: 0L, currentStep)
        val label = if (active == null) {
            getString(R.string.cooking_mode_timer_label)
        } else {
            val remaining = active.endAt - System.currentTimeMillis()
            if (remaining <= 0L) {
                getString(R.string.cooking_mode_timer_label) + " " + getString(R.string.cooking_mode_timer_done_short)
            } else {
                getString(R.string.cooking_mode_timer_label) + " " + formatRemaining(remaining)
            }
        }
        timerLabel.text = label
        timerButton.contentDescription = if (active == null) {
            getString(R.string.cooking_mode_timer_label)
        } else {
            label
        }
    }

    private fun endCooking() {
        val list = CookingSessionStore.items(this)
        if (list.size <= 1) {
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setMessage(R.string.cooking_mode_end_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.cooking_mode_end) { _, _ ->
                    CookingSessionStore.remove(this, currentRecipeId)
                    finish()
                }
                .show()
        } else {
            showSessionSheet(null)
        }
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
        titleView = Ui.text(this, recipe.name, 16f, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(2), 0, dp(8), 0)
        }
        bar.addView(titleView, LinearLayout.LayoutParams(0, -2, 1f))
        val overview = Ui.pillButton(this, getString(R.string.cooking_mode_overview_short)) {
            showIngredients()
        }.apply {
            contentDescription = getString(R.string.cooking_mode_overview)
            textSize = 13f
            minHeight = dp(40)
            minimumHeight = dp(40)
            minWidth = dp(80)
            minimumWidth = dp(80)
            setPadding(dp(10), 0, dp(10), 0)
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(Ui.pale)
                setStroke(dp(1), Ui.blue)
            }
        }
        bar.addView(overview, LinearLayout.LayoutParams(-2, dp(40)).apply { marginEnd = dp(4) })
        timerButton = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            minimumHeight = dp(40)
            minimumWidth = dp(80)
            setPadding(dp(8), 0, dp(8), 0)
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(Ui.pale)
                setStroke(dp(1), Ui.blue)
            }
            setOnClickListener { showTimerSheet(currentStep) }
        }
        val timerIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_timer_alarm)
            imageTintList = android.content.res.ColorStateList.valueOf(Ui.primaryDark)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        timerButton.addView(timerIcon, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(4) })
        timerLabel = Ui.text(this, getString(R.string.cooking_mode_timer_label), 13f, true).apply {
            setTextColor(Ui.primaryDark)
            setPadding(0, 0, 0, 0)
        }
        timerButton.addView(timerLabel)
        updateTimerButton()
        bar.addView(timerButton, LinearLayout.LayoutParams(-2, dp(40)).apply { marginEnd = dp(2) })
        val info = androidx.appcompat.widget.AppCompatImageButton(this).apply {
            setImageResource(R.drawable.ic_info)
            imageTintList = android.content.res.ColorStateList.valueOf(Ui.primaryDark)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = getString(R.string.cooking_mode_info)
            val value = android.util.TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, value, true)
            setBackgroundResource(value.resourceId)
            setOnClickListener { showCookingInfo() }
        }
        bar.addView(info, LinearLayout.LayoutParams(dp(40), dp(40)))
        return bar
    }

    private fun showCookingInfo() {
        val sheet = BottomSheetDialog(this)
        val content = Ui.box(this)
        content.addView(Ui.text(this, getString(R.string.cooking_info_title), 22f, true))
        content.addView(Ui.text(this, getString(R.string.cooking_info_sub), 13f).apply {
            setTextColor(Ui.muted)
            setPadding(0, dp(2), 0, dp(10))
        })
        listOf(
            R.string.cooking_info_swipe,
            R.string.cooking_info_timer,
            R.string.cooking_info_overview,
            R.string.cooking_info_finish,
            R.string.cooking_info_switch
        ).forEach { textRes ->
            val row = Ui.row(this).apply { setPadding(0, dp(7), 0, dp(7)) }
            row.addView(Ui.text(this, "•", 18f, true).apply {
                setTextColor(Ui.mustard)
                setPadding(0, 0, dp(9), 0)
            })
            row.addView(Ui.text(this, getString(textRes), 15f).apply {
                setLineSpacing(dp(2).toFloat(), 1.05f)
                setPadding(0, 0, 0, 0)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            content.addView(row)
        }
        content.addView(Ui.button(this, getString(R.string.cooking_info_got_it), true) {
            sheet.dismiss()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        if (CookingSessionStore.items(this).size > 1) {
            content.addView(Ui.button(this, getString(R.string.cooking_info_manage)) {
                sheet.dismiss()
                showSessionSheet(null)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        }
        sheet.setContentView(Ui.scroll(this, content))
        sheet.show()
    }

    private fun showIngredients() {
        val recipe = recipe ?: return
        val sheet = BottomSheetDialog(this)
        val content = Ui.box(this)
        content.addView(Ui.text(this, getString(R.string.cooking_mode_overview), 22f, true))
        content.addView(Ui.text(this, recipe.name, 15f, true).apply {
            setTextColor(Ui.primaryDark)
            setPadding(0, dp(2), 0, dp(2))
        })
        content.addView(Ui.text(this, getString(R.string.cooking_mode_overview_sub), 13f).apply {
            setTextColor(Ui.muted)
            setPadding(0, 0, 0, dp(8))
        })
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
                .placeholder(R.drawable.placeholder_recipe).error(R.drawable.placeholder_recipe).centerCrop().into(cover)
        }
        content.addView(Ui.text(this, getString(R.string.cooking_mode_ingredients_title), 18f, true).apply {
            setPadding(0, dp(8), 0, dp(2))
        })
        val ingredients = recipe.ingredients.orEmpty()
        val badgeHosts = mutableMapOf<Long, MutableList<LinearLayout>>()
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
                item.ingredientId?.takeIf { it > 0L }?.let { id ->
                    val host = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    row.addView(host, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
                    badgeHosts.getOrPut(id) { mutableListOf() }.add(host)
                }
                row.addView(Ui.text(this, item.amount.orEmpty(), 16f).apply {
                    setTextColor(Ui.muted)
                    setPadding(0, 0, 0, 0)
                })
                content.addView(row)
            }
            if (badgeHosts.isNotEmpty()) lifecycleScope.launch {
                val matches = com.familyrecipes.android.util.StapleMatcher.load(badgeHosts.keys)
                if (!sheet.isShowing || matches.isEmpty()) return@launch
                badgeHosts.forEach { (id, hosts) ->
                    matches[id]?.firstOrNull()?.let {
                        com.familyrecipes.android.util.StapleMatcher.attach(this@CookingModeActivity, hosts, it)
                    }
                }
            }
        }
        val overviewSteps = recipe.steps.orEmpty().sortedBy { it.stepNumber }
        if (overviewSteps.isNotEmpty()) {
            content.addView(Ui.text(this, getString(R.string.cooking_mode_steps_title), 18f, true).apply {
                setPadding(0, dp(16), 0, dp(4))
            })
            overviewSteps.forEach { step ->
                val row = Ui.row(this).apply { setPadding(0, dp(4), 0, dp(4)) }
                row.addView(Ui.text(this, "${step.stepNumber}", 13f, true).apply {
                    setTextColor(Ui.primaryDark)
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(Ui.pale)
                    }
                }, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(10) })
                row.addView(Ui.text(this, preview(step.description), 15f).apply {
                    setTextColor(Ui.ink)
                }, LinearLayout.LayoutParams(0, -2, 1f))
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
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(dp(6), 0, dp(6), 0)
                contentDescription = getString(R.string.cooking_mode_step_short, index + 1) + " " + getString(
                    when {
                        active -> R.string.cooking_mode_now
                        completed -> R.string.cooking_mode_done
                        else -> R.string.cooking_mode_todo
                    })
                background = GradientDrawable().apply {
                    cornerRadius = dp(15).toFloat()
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
            item.addView(Ui.text(this, getString(R.string.cooking_mode_step_short, index + 1), 9f, true).apply {
                letterSpacing = 0.06f
                setTextColor(if (active) Ui.primaryDark else Ui.ink)
                setPadding(0, 0, 0, 0)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (completed) {
                item.addView(Ui.text(this, "★", 10f, true).apply {
                    setTextColor(Ui.mustard)
                    setPadding(dp(2), 0, 0, 0)
                })
            }
            strip.addView(item, LinearLayout.LayoutParams(dp(64), dp(30)))
            stripItems.add(item)
            if (index < steps.lastIndex) {
                strip.addView(Ui.text(this, "›", 14f, true).apply {
                    gravity = Gravity.CENTER
                    setTextColor(Ui.outline)
                    setPadding(0, 0, 0, 0)
                }, LinearLayout.LayoutParams(dp(6), dp(30)))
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
                    .error(R.drawable.placeholder_recipe)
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
        }

        override fun getItemCount() = steps.size
    }

    private class StepHolder(val scroll: ScrollView, val body: LinearLayout) :
        RecyclerView.ViewHolder(scroll)
}
