package com.familyrecipes.android.ui.meal

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.*
import android.view.animation.OvershootInterpolator
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.LocalRecord
import com.familyrecipes.android.data.local.LocalStore
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.ChatShareRequest
import com.familyrecipes.android.data.model.KitchenMemo
import com.familyrecipes.android.data.model.MealArrangement
import com.familyrecipes.android.data.model.MealDish
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.familyrecipes.android.ui.design.UiStrings
import com.familyrecipes.android.ui.recipe.RecipeDetailActivity
import com.familyrecipes.android.ui.recipe.RecipePickerActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.gson.Gson
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 「安排」一屏银灰双温区冰箱（不整页滚动）：
 * - 上门（冷藏室 ~57%）：留出充足拉丝银灰金属门面与右侧无字纯金属竖拉手；门上贴紧凑的「未来 7 天点菜磁贴板」（左侧「今天」略大，右侧其余 6 天为 3×2 紧凑小格）
 * - 中间：明显的横向冷藏/冷冻深凹门缝分隔槽
 * - 下门（冷冻室 ~43%）：左侧紧凑的实时中英手写「家庭公告板」（点击放大浮起编辑） + 中间竖排吸附在银灰门板上的 5 支写实白板马克笔 + 右侧冷冻门纯金属竖拉手
 */
class MealFragment : Fragment() {

    enum class MealSlot(
        val dbValue: String,
        val emoji: String,
        val labelRes: Int,
        val shortRes: Int,
        val bgColorRes: Int,
        val tiltDeg: Float
    ) {
        BREAKFAST("早餐", "☀️", R.string.meal_slot_breakfast, R.string.meal_slot_breakfast_short, R.color.sticker_breakfast_bg, -0.8f),
        LUNCH("午餐", "🌤️", R.string.meal_slot_lunch, R.string.meal_slot_lunch_short, R.color.sticker_lunch_bg, 0.7f),
        DINNER("晚餐", "🌙", R.string.meal_slot_dinner, R.string.meal_slot_dinner_short, R.color.sticker_dinner_bg, -0.6f),
        LATENIGHT("夜宵", "✨", R.string.meal_slot_latenight, R.string.meal_slot_latenight_short, R.color.sticker_latenight_bg, 0.8f);

        companion object {
            fun fromDb(meal: String?): MealSlot? = when (meal?.trim()?.lowercase(java.util.Locale.ROOT)) {
                "早餐", "breakfast" -> BREAKFAST
                "午餐", "lunch" -> LUNCH
                "晚餐", "dinner" -> DINNER
                "夜宵", "加餐", "late-night", "latenight", "snack" -> LATENIGHT
                else -> null
            }
        }
    }

    private lateinit var fridgeViewWrapper: FrameLayout
    private lateinit var prepListWrapper: LinearLayout
    private lateinit var prepListCardsHost: LinearLayout
    private var listFilterStatus: String = "all" // all | order | prep | cooked
    private lateinit var calendarBody: LinearLayout
    private lateinit var memoPreviewText: TextView
    private lateinit var activePenDot: View
    private val doorPenViews = mutableListOf<MarkerPenView>()

    private var activePen: FridgePen = FridgePen.CHARCOAL
    private var userPickedPenManually = false
    private var allMeals: List<MealArrangement> = emptyList()
    private var currentMemo: KitchenMemo = KitchenMemo()
    private var loadJob: Job? = null
    private var tabCompat: String = "fridge"

    private var pendingPickedCallback: ((List<MealDish>) -> Unit)? = null
    private val recipePickerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val added = runCatching {
                    Gson().fromJson(result.data?.getStringExtra("dishes"), Array<MealDish>::class.java)
                        .orEmpty()
                        .toList()
                }.getOrDefault(emptyList())
                if (added.isNotEmpty()) {
                    pendingPickedCallback?.invoke(added)
                }
            }
        }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        val ctx = requireContext()
        activePen = FridgePen.fromKey(state?.getString("pen"))
        tabCompat = state?.getString("view_tab") ?: tabCompat
        listFilterStatus = state?.getString("list_filter") ?: "all"

        val pageRoot = FrameLayout(ctx).apply {
            setBackgroundColor(Ui.bg)
        }

        // 视图 A：拟态银灰双门冰箱门视图
        fridgeViewWrapper = FrameLayout(ctx).apply {
            setPadding(ctx.dp(14), ctx.dp(4), ctx.dp(14), ctx.dp(6))
        }

        val fridgeChassis = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(0xFF5D656F.toInt())
                cornerRadius = ctx.dp(5).toFloat()
            }
            elevation = ctx.dp(3).toFloat()
        }

        val upperDoor = buildUpperChillDoor(ctx)
        fridgeChassis.addView(upperDoor, LinearLayout.LayoutParams(-1, 0, 0.57f))

        fridgeChassis.addView(FridgeDoorSeamView(ctx), LinearLayout.LayoutParams(-1, ctx.dp(9)))

        val lowerDoor = buildLowerFreezerDoor(ctx)
        fridgeChassis.addView(lowerDoor, LinearLayout.LayoutParams(-1, 0, 0.43f))

        fridgeViewWrapper.addView(fridgeChassis, FrameLayout.LayoutParams(-1, -1))
        pageRoot.addView(fridgeViewWrapper, FrameLayout.LayoutParams(-1, -1))

        // 视图 B：备菜单全量状态列表视图（直观展示所有点菜贴纸、状态筛选、直接勾选做完）
        prepListWrapper = buildPrepListView(ctx)
        pageRoot.addView(prepListWrapper, FrameLayout.LayoutParams(-1, -1))

        refreshViewVisibility()
        renderCalendarBoard()
        renderMemoPreview()
        renderPrepListCards()
        return pageRoot
    }

    private fun refreshViewVisibility() {
        if (!::fridgeViewWrapper.isInitialized || !::prepListWrapper.isInitialized) return
        val showList = tabCompat == "list"
        fridgeViewWrapper.visibility = if (showList) View.GONE else View.VISIBLE
        prepListWrapper.visibility = if (showList) View.VISIBLE else View.GONE
    }

    private fun buildPrepListView(ctx: android.content.Context): LinearLayout {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(14), ctx.dp(4), ctx.dp(14), ctx.dp(8))
        }
        val filterRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, ctx.dp(8))
        }
        val filterTabs = listOf(
            "all" to ctx.getString(R.string.ui_a8b0c20416),
            "order" to ctx.getString(R.string.fridge_sticker_status_order),
            "prep" to ctx.getString(R.string.fridge_sticker_status_prep),
            "cooked" to ctx.getString(R.string.fridge_sticker_status_cooked)
        )
        fun rebuildFilterChips() {
            filterRow.removeAllViews()
            filterTabs.forEach { (key, label) ->
                val active = listFilterStatus == key
                val chip = TextView(ctx).apply {
                    text = label
                    textSize = 12f
                    gravity = Gravity.CENTER
                    paint.isFakeBoldText = true
                    setPadding(ctx.dp(10), ctx.dp(6), ctx.dp(10), ctx.dp(6))
                    setTextColor(if (active) Ui.onBlue else Ui.ink)
                    background = GradientDrawable().apply {
                        setColor(if (active) Ui.blue else Ui.surface)
                        cornerRadius = ctx.dp(15).toFloat()
                        if (!active) setStroke(ctx.dp(1), Ui.outline)
                    }
                    setOnClickListener {
                        if (listFilterStatus != key) {
                            listFilterStatus = key
                            rebuildFilterChips()
                            renderPrepListCards()
                        }
                    }
                }
                filterRow.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = ctx.dp(5) })
            }
            val newBtn = TextView(ctx).apply {
                text = "＋"
                textSize = 16f
                gravity = Gravity.CENTER
                paint.isFakeBoldText = true
                setTextColor(Ui.primaryDark)
                background = GradientDrawable().apply {
                    setColor(Ui.pale)
                    cornerRadius = ctx.dp(15).toFloat()
                    setStroke(ctx.dp(1), Ui.outline)
                }
                setOnClickListener {
                    openStickerComposerDialog(LocalDate.now(), null, null)
                }
            }
            filterRow.addView(newBtn, LinearLayout.LayoutParams(ctx.dp(34), ctx.dp(32)))
        }
        rebuildFilterChips()
        box.addView(filterRow, LinearLayout.LayoutParams(-1, -2))

        prepListCardsHost = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
        }
        box.addView(Ui.scroll(ctx, prepListCardsHost), LinearLayout.LayoutParams(-1, 0, 1f))
        return box
    }

    private fun renderPrepListCards() {
        if (!::prepListCardsHost.isInitialized || !isAdded) return
        val ctx = requireContext()
        prepListCardsHost.removeAllViews()

        val filtered = allMeals
            .filter { it.dishes.isNotEmpty() }
            .filter { m ->
                val allCooked = m.dishes.all { it.cooked }
                when (listFilterStatus) {
                    "order" -> !allCooked && m.kind != "prep"
                    "prep" -> !allCooked && m.kind == "prep"
                    "cooked" -> allCooked
                    else -> true
                }
            }
            .sortedWith(
                compareBy<MealArrangement> { if (it.dishes.all { d -> d.cooked }) 1 else 0 }
                    .thenBy { it.mealDate ?: "9999-99-99" }
                    .thenByDescending { it.id ?: 0L }
            )

        if (filtered.isEmpty()) {
            prepListCardsHost.addView(Ui.text(ctx, ctx.getString(R.string.menu_empty), 14f).apply {
                gravity = Gravity.CENTER
                setTextColor(Ui.muted)
                setPadding(ctx.dp(16), ctx.dp(40), ctx.dp(16), ctx.dp(40))
            })
            return
        }

        filtered.forEach { m ->
            val slot = MealSlot.fromDb(m.meal)
            val dateParsed = m.mealDate?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val allCooked = m.dishes.all { it.cooked }
            val sharedKitchen = m.personalKitchen != true

            val card = Ui.card(ctx).apply {
                setPadding(ctx.dp(14), ctx.dp(12), ctx.dp(14), ctx.dp(12))
            }

            // 头部：日期餐次 + 状态徽章
            val head = Ui.row(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
            val whenLabel = buildString {
                if (dateParsed != null) append(formatDayLabel(ctx, dateParsed, full = true))
                else if (!m.mealDate.isNullOrBlank()) append(m.mealDate)
                if (slot != null) {
                    if (isNotEmpty()) append(" · ")
                    append("${slot.emoji}${ctx.getString(slot.labelRes)}")
                } else if (isEmpty()) {
                    append(m.title)
                }
            }
            head.addView(Ui.text(ctx, whenLabel, 16f, true), LinearLayout.LayoutParams(0, -2, 1f))

            val statusBadge = TextView(ctx).apply {
                text = stickerStatusLabel(ctx, m)
                textSize = 11.5f
                paint.isFakeBoldText = true
                setPadding(ctx.dp(9), ctx.dp(3), ctx.dp(9), ctx.dp(3))
                setTextColor(
                    when {
                        allCooked -> ContextCompat.getColor(ctx, R.color.icon_kitchen)
                        m.kind == "prep" -> ContextCompat.getColor(ctx, R.color.icon_prep)
                        else -> ContextCompat.getColor(ctx, R.color.icon_plan)
                    }
                )
                background = GradientDrawable().apply {
                    setColor(
                        ContextCompat.getColor(
                            ctx,
                            when {
                                allCooked -> R.color.icon_kitchen_soft
                                m.kind == "prep" -> R.color.icon_prep_soft
                                else -> R.color.icon_plan_soft
                            }
                        )
                    )
                    cornerRadius = ctx.dp(10).toFloat()
                }
            }
            head.addView(statusBadge, LinearLayout.LayoutParams(-2, -2))
            card.addView(head)

            // 菜品复选清单（直接点复选框就能打勾做完！）
            val dishesBox = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, ctx.dp(6), 0, ctx.dp(4))
            }
            m.dishes.forEachIndexed { idx, dish ->
                val dRow = Ui.row(ctx).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, ctx.dp(2), 0, ctx.dp(2))
                }
                val cb = CheckBox(ctx).apply {
                    isChecked = dish.cooked
                    buttonTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.icon_kitchen))
                    minWidth = 0
                    minimumWidth = 0
                    setOnClickListener {
                        if (m.id != null) {
                            toggleSingleDishCookedQuick(m.id, idx, !dish.cooked)
                        }
                    }
                }
                dRow.addView(cb, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ctx.dp(6) })

                val who = if (sharedKitchen && !dish.addedByName.isNullOrBlank()) {
                    " · ${ctx.getString(R.string.fridge_dish_ordered_by, dish.addedByName)}"
                } else ""
                val dTitle = TextView(ctx).apply {
                    text = dish.name + who
                    textSize = 14.5f
                    setTextColor(if (dish.cooked) Ui.muted else Ui.ink)
                    if (dish.cooked) paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
                    if (dish.recipeId != null) {
                        setOnClickListener {
                            startActivity(Intent(ctx, RecipeDetailActivity::class.java).putExtra("recipe_id", dish.recipeId))
                        }
                    }
                }
                dRow.addView(dTitle, LinearLayout.LayoutParams(0, -2, 1f))
                if (dish.recipeId != null) {
                    dRow.addView(TextView(ctx).apply {
                        text = "📖"
                        textSize = 12f
                        setOnClickListener {
                            startActivity(Intent(ctx, RecipeDetailActivity::class.java).putExtra("recipe_id", dish.recipeId))
                        }
                    })
                }
                dishesBox.addView(dRow)
            }
            card.addView(dishesBox)

            // 采购进度行
            if (m.shopping.isNotEmpty()) {
                val doneCount = m.shopping.count { it.done }
                card.addView(TextView(ctx).apply {
                    text = ctx.getString(R.string.meal_shopping_progress, doneCount, m.shopping.size)
                    textSize = 12f
                    setTextColor(Ui.muted)
                    setPadding(0, 0, 0, ctx.dp(6))
                })
            }

            // 快捷状态流转与编辑按钮行
            val actions = Ui.row(ctx).apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setPadding(0, ctx.dp(4), 0, 0)
            }
            if (m.id != null) {
                if (!allCooked && m.kind != "prep") {
                    actions.addView(
                        Ui.pillButton(ctx, ctx.getString(R.string.meal_claim_prep_btn)) {
                            transitionStickerToPrep(m)
                        },
                        LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ctx.dp(6) }
                    )
                }
                actions.addView(
                    Ui.pillButton(
                        ctx,
                        ctx.getString(if (allCooked) R.string.meal_uncomplete_all_btn else R.string.meal_complete_all_btn)
                    ) {
                        completeEntireMealQuick(m.id, !allCooked)
                    }.apply {
                        if (!allCooked) setTextColor(ContextCompat.getColor(ctx, R.color.icon_kitchen))
                    },
                    LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ctx.dp(6) }
                )
                actions.addView(
                    Ui.pillButton(ctx, ctx.getString(R.string.edit)) {
                        startActivity(Intent(ctx, MealEditorActivity::class.java).putExtra("meal_id", m.id))
                    }
                )
            }
            card.addView(actions)
            prepListCardsHost.addView(card)
        }
    }

    private fun toggleSingleDishCookedQuick(mealId: Long, index: Int, cooked: Boolean) {
        val ctx = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                Ui.data(ApiClient.getService().markDishCooked(mealId, index, mapOf("cooked" to cooked)))
                reload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(ctx, e)
            }
        }
    }

    private fun completeEntireMealQuick(mealId: Long, cooked: Boolean) {
        val ctx = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                Ui.data(ApiClient.getService().completeMeal(mealId, mapOf("cooked" to cooked)))
                if (cooked) {
                    Toast.makeText(ctx, R.string.meal_completed_toast, Toast.LENGTH_SHORT).show()
                }
                reload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(ctx, e)
            }
        }
    }

    /** 上方冷藏室银灰门：顶部留出银灰金属和温控铭牌，中间内缩贴日历白板，右侧配纯金属长拉手。 */
    private fun buildUpperChillDoor(ctx: android.content.Context): LinearLayout {
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = BrushedSilverDoorDrawable(ctx, upperDoor = true)
            setPadding(ctx.dp(16), ctx.dp(8), ctx.dp(10), ctx.dp(14))

            // 冰箱门左上角极简金属铭牌 + 右侧往期小磁贴（留出大片银灰门面）
            val metalTopStrip = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ctx.dp(2), 0, ctx.dp(24), ctx.dp(6))
            }
            val ledBadge = TextView(ctx).apply {
                text = "CHILL  04°C"
                textSize = 10f
                letterSpacing = 0.12f
                typeface = Typeface.MONOSPACE
                setTextColor(0x88303842.toInt())
                paint.isFakeBoldText = true
            }
            metalTopStrip.addView(ledBadge, LinearLayout.LayoutParams(0, -2, 1f))

            val historyMagnet = TextView(ctx).apply {
                text = "📋 " + ctx.getString(R.string.fridge_history_btn)
                textSize = 11f
                setTextColor(Ui.ink)
                setPadding(ctx.dp(8), ctx.dp(2), ctx.dp(8), ctx.dp(2))
                background = GradientDrawable().apply {
                    setColor(ContextCompat.getColor(ctx, R.color.fridge_whiteboard_bg))
                    cornerRadius = ctx.dp(5).toFloat()
                    setStroke(ctx.dp(1), 0x5524272B)
                }
                HandwritingFont.apply(this, 1.0f)
                setOnClickListener {
                    val host = activity as? com.familyrecipes.android.ui.MainActivity
                    if (host != null) host.switchMealTab("list")
                    else startActivity(Intent(ctx, MealHistoryActivity::class.java))
                }
            }
            metalTopStrip.addView(historyMagnet, LinearLayout.LayoutParams(-2, -2))
            addView(metalTopStrip, LinearLayout.LayoutParams(-1, -2))

            // 冷藏门主体：左侧内缩的 7 天磁贴白板 + 右侧银色金属竖拉手
            val doorRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val calendarBoard = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = RuledWhiteboardDrawable(
                    ctx,
                    showRules = false,
                    magnetLeftColor = 0xFFE0432E.toInt(),
                    magnetRightColor = 0xFFF09018.toInt()
                )
                setPadding(ctx.dp(8), ctx.dp(6), ctx.dp(8), ctx.dp(8))

                val boardHeader = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(ctx.dp(10), 0, ctx.dp(10), ctx.dp(3))
                }
                boardHeader.addView(TextView(ctx).apply {
                    text = ctx.getString(R.string.fridge_calendar_title)
                    textSize = 13.5f
                    setTextColor(Ui.ink)
                    paint.isFakeBoldText = true
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    HandwritingFont.apply(this, 1.0f)
                }, LinearLayout.LayoutParams(0, -2, 1f))

                boardHeader.addView(TextView(ctx).apply {
                    text = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy.MM"))
                    textSize = 11.5f
                    setTextColor(Ui.muted)
                    HandwritingFont.apply(this, 1.0f)
                }, LinearLayout.LayoutParams(-2, -2))
                addView(boardHeader, LinearLayout.LayoutParams(-1, -2))

                calendarBody = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                addView(calendarBody, LinearLayout.LayoutParams(-1, 0, 1f))
            }
            doorRow.addView(calendarBoard, LinearLayout.LayoutParams(0, -1, 1f).apply {
                marginEnd = ctx.dp(6)
            })

            // 纯金属冷藏门竖拉手（无文字；点击或左拉自动跳转到「冷藏」库存筛选）
            val upperHandle = buildInteractiveDoorHandle(ctx, "冷藏")
            doorRow.addView(upperHandle, LinearLayout.LayoutParams(ctx.dp(24), -1).apply {
                topMargin = ctx.dp(8)
                bottomMargin = ctx.dp(6)
            })

            addView(doorRow, LinearLayout.LayoutParams(-1, 0, 1f))
        }
    }

    /** 下方冷冻室银灰门：左侧紧凑手写公告板 + 中间银灰门板上的 5 支写实竖排白板笔 + 右侧冷冻门纯金属竖拉手。 */
    private fun buildLowerFreezerDoor(ctx: android.content.Context): LinearLayout {
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = BrushedSilverDoorDrawable(ctx, upperDoor = false)
            setPadding(ctx.dp(16), ctx.dp(7), ctx.dp(10), ctx.dp(14))

            val freezerLabel = TextView(ctx).apply {
                text = "FREEZE -18°C"
                textSize = 9.5f
                letterSpacing = 0.12f
                typeface = Typeface.MONOSPACE
                setTextColor(0x88303842.toInt())
                paint.isFakeBoldText = true
                setPadding(ctx.dp(2), 0, 0, ctx.dp(5))
            }
            addView(freezerLabel, LinearLayout.LayoutParams(-2, -2))

            val lowerRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            // 1. 紧凑手写公告板（占冷冻门左侧 ~68% 宽，周围露出银灰金属）
            val memoBoard = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = RuledWhiteboardDrawable(
                    ctx,
                    showRules = true,
                    magnetLeftColor = 0xFF299E60.toInt(),
                    magnetRightColor = 0xFF356BE0.toInt()
                )
                setPadding(ctx.dp(10), ctx.dp(6), ctx.dp(10), ctx.dp(8))
                isClickable = true
                isFocusable = true
                setOnClickListener { openZoomedMemoDialog() }

                val header = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(ctx.dp(8), 0, ctx.dp(8), ctx.dp(2))
                }
                header.addView(TextView(ctx).apply {
                    text = ctx.getString(R.string.fridge_memo_title)
                    textSize = 13f
                    setTextColor(Ui.ink)
                    paint.isFakeBoldText = true
                    HandwritingFont.apply(this, 1.0f)
                }, LinearLayout.LayoutParams(-2, -2))

                activePenDot = View(ctx).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(activePen.capColor)
                    }
                }
                header.addView(activePenDot, LinearLayout.LayoutParams(ctx.dp(7), ctx.dp(7)).apply {
                    marginStart = ctx.dp(5)
                })
                header.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
                header.addView(TextView(ctx).apply {
                    text = "⤢"
                    textSize = 12f
                    setTextColor(Ui.muted)
                })
                addView(header, LinearLayout.LayoutParams(-1, -2))

                memoPreviewText = TextView(ctx).apply {
                    textSize = 15f
                    gravity = Gravity.TOP or Gravity.START
                    ellipsize = TextUtils.TruncateAt.END
                    maxLines = 5
                    setPadding(ctx.dp(4), ctx.dp(2), ctx.dp(4), 0)
                    HandwritingFont.apply(this, 1.15f)
                }
                addView(memoPreviewText, LinearLayout.LayoutParams(-1, 0, 1f))
            }
            lowerRow.addView(memoBoard, LinearLayout.LayoutParams(0, -1, 1f))

            // 2. 直接竖排磁吸在银灰冰箱门面上的 5 支写实白板马克笔（修长笔帽+笔夹+白笔杆）
            val penRack = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                clipChildren = false
                clipToPadding = false
                setPadding(ctx.dp(8), ctx.dp(6), ctx.dp(8), 0)
            }
            doorPenViews.clear()
            FridgePen.entries.forEach { pen ->
                val pv = MarkerPenView(ctx, pen).apply {
                    setOnClickListener {
                        userPickedPenManually = true
                        selectPen(pen)
                    }
                }
                doorPenViews.add(pv)
                penRack.addView(
                    pv,
                    LinearLayout.LayoutParams(ctx.dp(14), ctx.dp(74)).apply {
                        marginStart = ctx.dp(1)
                        marginEnd = ctx.dp(1)
                    }
                )
            }
            refreshDoorPens(animate = false)
            lowerRow.addView(penRack, LinearLayout.LayoutParams(-2, -1))

            // 3. 纯金属冷冻门竖拉手（点击或左拉自动跳转到「冷冻」库存筛选）
            val lowerHandle = buildInteractiveDoorHandle(ctx, "冷冻")
            lowerRow.addView(lowerHandle, LinearLayout.LayoutParams(ctx.dp(24), -1).apply {
                topMargin = ctx.dp(4)
                bottomMargin = ctx.dp(8)
            })

            addView(lowerRow, LinearLayout.LayoutParams(-1, 0, 1f))
        }
    }

    private fun buildInteractiveDoorHandle(ctx: android.content.Context, storageTarget: String): View {
        return MetallicFridgeHandleView(ctx).apply {
            isClickable = true
            isFocusable = true
            contentDescription = storageTarget
            var downX = 0f
            var triggered = false
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = ev.rawX
                        triggered = false
                        v.animate().scaleX(0.90f).setDuration(80).start()
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!triggered && ev.rawX - downX < -ctx.dp(14)) {
                            triggered = true
                            v.animate().scaleX(1f).setDuration(120).start()
                            (activity as? com.familyrecipes.android.ui.MainActivity)
                                ?.openStockWithStorageFilter(storageTarget)
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        v.animate().scaleX(1f).setDuration(120).start()
                        if (!triggered) {
                            v.performClick()
                            (activity as? com.familyrecipes.android.ui.MainActivity)
                                ?.openStockWithStorageFilter(storageTarget)
                        }
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        v.animate().scaleX(1f).setDuration(120).start()
                        true
                    }
                    else -> false
                }
            }
        }
    }

    private fun selectPen(pen: FridgePen) {
        activePen = pen
        refreshDoorPens(animate = true)
        if (::activePenDot.isInitialized) {
            (activePenDot.background as? GradientDrawable)?.setColor(pen.capColor)
        }
    }

    private fun refreshDoorPens(animate: Boolean) {
        doorPenViews.forEach { it.setActivePen(it.pen == activePen, animate) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("pen", activePen.key)
        outState.putString("view_tab", tabCompat)
        outState.putString("list_filter", listFilterStatus)
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) reload()
    }

    fun currentTab(): String = tabCompat
    fun showTab(value: String) {
        tabCompat = if (value == "list" || value == "prep") "list" else "fridge"
        if (isAdded) {
            refreshViewVisibility()
            reload()
        }
    }

    fun reload() {
        if (!isAdded || !::calendarBody.isInitialized) return
        val account = LocalStore.account
        val kitchen = PreferenceManager.currentKitchenId
        if (kitchen == null) {
            renderCalendarBoard()
            renderMemoPreview()
            renderPrepListCards()
            return
        }
        loadCachedMemo(account, kitchen)
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            launch {
                try {
                    val remoteMemo = Ui.data(ApiClient.getService().getKitchenMemo(kitchen))
                    if (account == LocalStore.account && kitchen == PreferenceManager.currentKitchenId) {
                        currentMemo = remoteMemo
                        if (remoteMemo.penKey.isNotBlank() && !userPickedPenManually) {
                            selectPen(FridgePen.fromKey(remoteMemo.penKey))
                        }
                        cacheMemoLocally(account, kitchen, remoteMemo)
                        renderMemoPreview()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            try {
                val rows = Ui.data(ApiClient.getService().meals(kitchen))
                if (account != LocalStore.account || kitchen != PreferenceManager.currentKitchenId) return@launch
                allMeals = rows
                renderCalendarBoard()
                renderPrepListCards()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                renderCalendarBoard()
                renderPrepListCards()
            }
        }
    }

    private fun loadCachedMemo(account: String, kitchenId: Long) {
        viewLifecycleOwner.lifecycleScope.launch {
            val json = LocalStore.instance.records().get(account, "kitchen_memo", kitchenId.toString())
            if (!json.isNullOrBlank()) {
                runCatching { Gson().fromJson(json, KitchenMemo::class.java) }.getOrNull()?.let {
                    currentMemo = it
                    renderMemoPreview()
                }
            } else {
                currentMemo = KitchenMemo(kitchenId = kitchenId)
                renderMemoPreview()
            }
        }
    }

    private suspend fun cacheMemoLocally(account: String, kitchenId: Long, memo: KitchenMemo) {
        LocalStore.instance.records().put(
            LocalRecord(account, "kitchen_memo", kitchenId.toString(), Gson().toJson(memo))
        )
    }

    private fun renderMemoPreview() {
        if (!::memoPreviewText.isInitialized || !isAdded) return
        val ctx = requireContext()
        val text = currentMemo.content
        if (text.isBlank()) {
            memoPreviewText.text = ctx.getString(R.string.fridge_memo_placeholder)
            memoPreviewText.setTextColor(Ui.muted)
        } else {
            memoPreviewText.setTextColor(Ui.ink)
            memoPreviewText.text = MemoSpanCodec.buildStyledText(
                ctx,
                text,
                currentMemo.spansJson,
                currentMemo.penKey
            )
        }
    }

    // ==================== 未来 7 天紧凑日历白板：今天占左侧较大格，其余 6 天右侧 3×2 小格 ====================

    private data class DayModel(
        val date: LocalDate,
        val stickers: Map<MealSlot, MealArrangement>
    )

    private fun buildWeekModels(): List<DayModel> {
        val today = LocalDate.now()
        val days = (0L..6L).map { today.plusDays(it) }
        val daySet = days.toSet()

        val byDate = days.associateWith { linkedMapOf<MealSlot, MealArrangement>() }
        val sorted = allMeals
            .filter { it.dishes.isNotEmpty() && !it.mealDate.isNullOrBlank() }
            .sortedWith(compareBy<MealArrangement> { if (it.kind == "prep") 1 else 0 }.thenBy { it.id ?: 0L })

        for (m in sorted) {
            val d = runCatching { LocalDate.parse(m.mealDate!!.take(10)) }.getOrNull() ?: continue
            if (d !in daySet) continue
            val map = byDate[d] ?: continue
            val explicit = MealSlot.fromDb(m.meal)
            if (explicit != null) {
                map[explicit] = m
            } else {
                val free = MealSlot.entries.firstOrNull { it !in map }
                if (free != null) map[free] = m
            }
        }
        return days.map { d ->
            val ordered = linkedMapOf<MealSlot, MealArrangement>()
            MealSlot.entries.forEach { s -> byDate[d]?.get(s)?.let { ordered[s] = it } }
            DayModel(d, ordered)
        }
    }

    private fun renderCalendarBoard() {
        if (!::calendarBody.isInitialized || !isAdded) return
        val ctx = requireContext()
        calendarBody.removeAllViews()

        val week = buildWeekModels()
        val todayModel = week[0]
        val restDays = week.drop(1) // 其余 6 天

        // 左侧 ~40%：「今天」重点格子（比其他 6 天明显更大，从容展示早/午/晚/宵 4 张贴纸）
        val todayCard = buildTodayFeaturedCell(ctx, todayModel)
        calendarBody.addView(
            todayCard,
            LinearLayout.LayoutParams(0, -1, 0.40f).apply { marginEnd = ctx.dp(5) }
        )

        // 右侧 ~60%：未来 6 天排为紧凑规整的 3 行 × 2 列日历小格
        val rightGrid = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
        }
        for (r in 0 until 3) {
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            val leftDay = restDays[r * 2]
            val rightDay = restDays[r * 2 + 1]
            row.addView(
                buildSmallFutureCell(ctx, leftDay),
                LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = ctx.dp(4) }
            )
            row.addView(
                buildSmallFutureCell(ctx, rightDay),
                LinearLayout.LayoutParams(0, -1, 1f)
            )
            rightGrid.addView(
                row,
                LinearLayout.LayoutParams(-1, 0, 1f).apply {
                    if (r < 2) bottomMargin = ctx.dp(4)
                }
            )
        }
        calendarBody.addView(rightGrid, LinearLayout.LayoutParams(0, -1, 0.60f))
    }

    /** 左侧「今天」较大主格：清晰展示今天的日期与最多 4 张餐次贴纸。 */
    private fun buildTodayFeaturedCell(ctx: android.content.Context, day: DayModel): View {
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Ui.pale)
                cornerRadius = ctx.dp(7).toFloat()
                setStroke(ctx.dp(1), Ui.blue)
            }
            setPadding(ctx.dp(7), ctx.dp(5), ctx.dp(7), ctx.dp(5))
            if (day.stickers.isEmpty()) {
                isClickable = true
                isFocusable = true
                setOnClickListener { openStickerComposerDialog(day.date, null, null) }
            }

            val head = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            head.addView(TextView(ctx).apply {
                text = formatDayLabel(ctx, day.date, full = true)
                textSize = 13f
                setTextColor(Ui.primaryDark)
                paint.isFakeBoldText = true
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                HandwritingFont.apply(this, 1.0f)
            }, LinearLayout.LayoutParams(0, -2, 1f))

            if (day.stickers.size < 4) {
                head.addView(TextView(ctx).apply {
                    text = "＋"
                    textSize = 14f
                    setTextColor(Ui.blue)
                    paint.isFakeBoldText = true
                    setPadding(ctx.dp(4), 0, ctx.dp(2), 0)
                    setOnClickListener {
                        val freeSlot = MealSlot.entries.firstOrNull { it !in day.stickers }
                        openStickerComposerDialog(day.date, freeSlot, null)
                    }
                })
            }
            addView(head, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(3) })

            if (day.stickers.isEmpty()) {
                addView(TextView(ctx).apply {
                    text = ctx.getString(R.string.fridge_empty_day_prompt)
                    textSize = 12.5f
                    gravity = Gravity.CENTER
                    setTextColor(Ui.muted)
                    HandwritingFont.apply(this, 1.05f)
                }, LinearLayout.LayoutParams(-1, 0, 1f))
            } else {
                val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                val entries = day.stickers.entries.toList()
                entries.forEachIndexed { idx, (slot, meal) ->
                    box.addView(
                        buildStickerChip(ctx, day.date, slot, meal, tiny = entries.size >= 4),
                        LinearLayout.LayoutParams(-1, 0, 1f).apply {
                            if (idx < entries.lastIndex) bottomMargin = ctx.dp(3)
                        }
                    )
                }
                // 若只有 1~2 张贴纸，底部留白区点击也能继续贴新餐次
                if (entries.size <= 2) {
                    box.addView(View(ctx).apply {
                        setOnClickListener {
                            val freeSlot = MealSlot.entries.firstOrNull { it !in day.stickers }
                            openStickerComposerDialog(day.date, freeSlot, null)
                        }
                    }, LinearLayout.LayoutParams(-1, 0, (3 - entries.size) * 0.45f))
                }
                addView(box, LinearLayout.LayoutParams(-1, 0, 1f))
            }
        }
    }

    /** 右侧未来 6 天的紧凑小格（有贴纸时高亮底边并排布迷你贴纸，无贴纸时清爽留白）。 */
    private fun buildSmallFutureCell(ctx: android.content.Context, day: DayModel): View {
        val hasStickers = day.stickers.isNotEmpty()
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(if (hasStickers) Ui.surface else Color.TRANSPARENT)
                cornerRadius = ctx.dp(6).toFloat()
                setStroke(
                    ctx.dp(1),
                    if (hasStickers) Ui.primaryDark and 0x66FFFFFF or 0x44000000 else ContextCompat.getColor(ctx, R.color.fridge_whiteboard_rule)
                )
            }
            setPadding(ctx.dp(5), ctx.dp(3), ctx.dp(5), ctx.dp(3))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val freeSlot = MealSlot.entries.firstOrNull { it !in day.stickers }
                openStickerComposerDialog(day.date, freeSlot, null)
            }

            val head = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            head.addView(TextView(ctx).apply {
                text = formatCompactFutureDay(ctx, day.date)
                textSize = 11f
                setTextColor(if (hasStickers) Ui.ink else Ui.muted)
                paint.isFakeBoldText = hasStickers
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                HandwritingFont.apply(this, 1.0f)
            }, LinearLayout.LayoutParams(0, -2, 1f))

            if (day.stickers.size < 4) {
                head.addView(TextView(ctx).apply {
                    text = "＋"
                    textSize = 11f
                    setTextColor(if (hasStickers) Ui.blue else Ui.muted)
                    setOnClickListener {
                        val freeSlot = MealSlot.entries.firstOrNull { it !in day.stickers }
                        openStickerComposerDialog(day.date, freeSlot, null)
                    }
                })
            }
            addView(head)

            val entries = day.stickers.entries.toList()
            if (entries.isNotEmpty()) {
                val grid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                if (entries.size == 1) {
                    grid.addView(
                        buildStickerChip(ctx, day.date, entries[0].key, entries[0].value, tiny = true),
                        LinearLayout.LayoutParams(-1, 0, 1f)
                    )
                } else {
                    val chunks = entries.chunked(2)
                    chunks.forEachIndexed { rIdx, pair ->
                        val r = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                        r.addView(
                            buildStickerChip(ctx, day.date, pair[0].key, pair[0].value, tiny = true, ultraCompact = pair.size > 1),
                            LinearLayout.LayoutParams(0, -1, 1f).apply {
                                if (pair.size > 1) marginEnd = ctx.dp(2)
                            }
                        )
                        if (pair.size > 1) {
                            r.addView(
                                buildStickerChip(ctx, day.date, pair[1].key, pair[1].value, tiny = true, ultraCompact = true),
                                LinearLayout.LayoutParams(0, -1, 1f)
                            )
                        }
                        grid.addView(r, LinearLayout.LayoutParams(-1, 0, 1f).apply {
                            if (rIdx < chunks.lastIndex) bottomMargin = ctx.dp(2)
                        })
                    }
                }
                addView(grid, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = ctx.dp(1) })
            }
        }
    }

    private fun buildStickerChip(
        ctx: android.content.Context,
        date: LocalDate,
        slot: MealSlot,
        meal: MealArrangement,
        tiny: Boolean = false,
        ultraCompact: Boolean = false
    ): View {
        val pen = FridgePen.fromKey(meal.inkColor)
        val allCooked = meal.dishes.isNotEmpty() && meal.dishes.all { it.cooked }
        val isPrep = meal.kind == "prep"

        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            rotation = if (tiny) slot.tiltDeg * 0.35f else slot.tiltDeg * 0.7f
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(ctx, slot.bgColorRes))
                cornerRadius = ctx.dp(if (tiny) 5 else 7).toFloat()
                setStroke(ctx.dp(1), pen.capColor and 0x55FFFFFF or 0x33000000)
            }
            val ph = ctx.dp(if (ultraCompact) 3 else if (tiny) 4 else 6)
            val pv = ctx.dp(if (tiny) 1 else 2)
            setPadding(ph, pv, ph, pv)
            isClickable = true
            isFocusable = true
            setOnClickListener { openStickerDetailDialog(date, slot, meal) }

            val slotWord = ctx.getString(slot.shortRes)
            val firstDish = meal.dishes.firstOrNull()?.name ?: meal.title
            val display = if (ultraCompact) {
                "$slotWord·$firstDish"
            } else {
                val more = if (meal.dishes.size > 1) "+${meal.dishes.size - 1}" else ""
                "${slot.emoji}$slotWord $firstDish$more"
            }

            val tv = TextView(ctx).apply {
                text = display + if (allCooked) "✓" else if (isPrep) "·备" else ""
                textSize = if (ultraCompact) 9.5f else if (tiny) 10.5f else 12f
                setTextColor(pen.ink(ctx))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                HandwritingFont.apply(this, 1.0f)
            }
            addView(tv, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun stickerStatusLabel(ctx: android.content.Context, meal: MealArrangement): String {
        val allCooked = meal.dishes.isNotEmpty() && meal.dishes.all { it.cooked }
        return when {
            allCooked -> ctx.getString(R.string.fridge_sticker_status_cooked)
            meal.kind == "prep" -> {
                if (meal.personalKitchen != true && !meal.responderName.isNullOrBlank()) {
                    ctx.getString(R.string.fridge_sticker_status_prep_by, meal.responderName)
                } else {
                    ctx.getString(R.string.fridge_sticker_status_prep)
                }
            }
            else -> ctx.getString(R.string.fridge_sticker_status_order)
        }
    }

    // ==================== 点击贴纸放大卡片 -> 原地转备菜状态（全群成员可改菜/加菜） ====================

    private fun openStickerDetailDialog(date: LocalDate, slot: MealSlot, meal: MealArrangement) {
        val ctx = requireContext()
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val pen = FridgePen.fromKey(meal.inkColor)
        val myId = PreferenceManager.userId
        val sharedKitchen = meal.personalKitchen != true

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(ctx, slot.bgColorRes))
                cornerRadius = ctx.dp(16).toFloat()
                setStroke(ctx.dp(2), pen.capColor)
            }
            setPadding(ctx.dp(18), ctx.dp(16), ctx.dp(18), ctx.dp(16))
        }

        val topRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(View(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(pen.capColor)
            }
        }, LinearLayout.LayoutParams(ctx.dp(11), ctx.dp(11)).apply { marginEnd = ctx.dp(8) })

        topRow.addView(TextView(ctx).apply {
            text = "${formatDayLabel(ctx, date, full = true)} · ${slot.emoji}${ctx.getString(slot.labelRes)}"
            textSize = 17.5f
            setTextColor(Ui.ink)
            paint.isFakeBoldText = true
            HandwritingFont.apply(this, 1.05f)
        }, LinearLayout.LayoutParams(0, -2, 1f))

        topRow.addView(TextView(ctx).apply {
            text = stickerStatusLabel(ctx, meal)
            textSize = 11.5f
            setTextColor(Ui.primaryDark)
            setPadding(ctx.dp(8), ctx.dp(3), ctx.dp(8), ctx.dp(3))
            background = GradientDrawable().apply {
                setColor(Ui.surface)
                cornerRadius = ctx.dp(8).toFloat()
            }
            HandwritingFont.apply(this, 1.0f)
        })
        card.addView(topRow)

        val dishesContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, ctx.dp(12), 0, ctx.dp(12))
        }
        meal.dishes.forEachIndexed { idx, dish ->
            val dishRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ctx.dp(4), ctx.dp(5), ctx.dp(8), ctx.dp(5))
            }
            if (meal.id != null) {
                val cb = CheckBox(ctx).apply {
                    isChecked = dish.cooked
                    buttonTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.icon_kitchen))
                    minWidth = 0
                    minimumWidth = 0
                    setOnClickListener {
                        dialog.dismiss()
                        toggleSingleDishCookedQuick(meal.id, idx, !dish.cooked)
                    }
                }
                dishRow.addView(cb, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ctx.dp(6) })
            }
            val whoSuffix = if (sharedKitchen && !dish.addedByName.isNullOrBlank()) {
                "  · ${ctx.getString(R.string.fridge_dish_ordered_by, dish.addedByName)}"
            } else ""
            dishRow.addView(TextView(ctx).apply {
                val check = if (dish.cooked) " ✓" else ""
                text = "${idx + 1}. ${dish.name}$check$whoSuffix"
                textSize = 18f
                setTextColor(pen.ink(ctx))
                HandwritingFont.apply(this, 1.12f)
                if (dish.recipeId != null) {
                    setOnClickListener {
                        dialog.dismiss()
                        startActivity(Intent(ctx, RecipeDetailActivity::class.java).putExtra("recipe_id", dish.recipeId))
                    }
                }
            }, LinearLayout.LayoutParams(0, -2, 1f))

            if (dish.recipeId != null) {
                dishRow.addView(TextView(ctx).apply {
                    text = "📖 " + ctx.getString(R.string.meal_open_recipe)
                    textSize = 12f
                    setTextColor(Ui.blue)
                    HandwritingFont.apply(this, 1.0f)
                    setOnClickListener {
                        dialog.dismiss()
                        startActivity(Intent(ctx, RecipeDetailActivity::class.java).putExtra("recipe_id", dish.recipeId))
                    }
                })
            }
            dishesContainer.addView(dishRow)
        }
        card.addView(dishesContainer)

        val allCooked = meal.dishes.isNotEmpty() && meal.dishes.all { it.cooked }
        val primaryRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val toPrepBtn = Ui.button(ctx, ctx.getString(R.string.fridge_sticker_to_prep_btn), !allCooked) {
            dialog.dismiss()
            transitionStickerToPrep(meal)
        }
        primaryRow.addView(toPrepBtn, LinearLayout.LayoutParams(0, -2, 1.15f).apply {
            if (meal.id != null) marginEnd = ctx.dp(6)
        })
        if (meal.id != null) {
            val completeBtn = Ui.button(
                ctx,
                ctx.getString(if (allCooked) R.string.meal_uncomplete_all_btn else R.string.meal_complete_all_btn),
                false
            ) {
                dialog.dismiss()
                completeEntireMealQuick(meal.id, !allCooked)
            }
            primaryRow.addView(completeBtn, LinearLayout.LayoutParams(0, -2, 0.95f))
        }
        card.addView(primaryRow)

        // 全群成员均可加菜/改菜与揭下贴纸（揭下含他人所点菜品时弹防误触确认）
        val subRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        subRow.addView(
            Ui.button(ctx, ctx.getString(R.string.fridge_sticker_edit_dishes_btn), false) {
                dialog.dismiss()
                openStickerComposerDialog(date, slot, meal)
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = ctx.dp(6) }
        )
        if (meal.id != null) {
            subRow.addView(
                Ui.button(ctx, ctx.getString(R.string.fridge_sticker_peel_btn), false) {
                    val otherAuthors = meal.dishes
                        .filter { it.addedBy != null && it.addedBy != myId && !it.addedByName.isNullOrBlank() }
                        .mapNotNull { it.addedByName }
                        .distinct()
                    val confirmMsg = if (otherAuthors.isNotEmpty()) {
                        ctx.getString(R.string.fridge_peel_shared_confirm, otherAuthors.joinToString("、"))
                    } else {
                        ctx.getString(R.string.fridge_sticker_peel_confirm, meal.dishes.joinToString("、") { it.name })
                    }
                    MaterialAlertDialogBuilder(ctx)
                        .setMessage(confirmMsg)
                        .setPositiveButton(R.string.delete) { _, _ ->
                            dialog.dismiss()
                            peelOffSticker(meal)
                        }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
        }
        card.addView(subRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(8) })

        dialog.setContentView(card)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout((resources.displayMetrics.widthPixels * 0.90f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        card.scaleX = 0.88f
        card.scaleY = 0.88f
        card.alpha = 0f
        dialog.show()
        card.animate().scaleX(1f).scaleY(1f).alpha(1f)
            .setDuration(200)
            .setInterpolator(OvershootInterpolator(1.18f))
            .start()
    }

    /** 原地流转为「备菜中」状态并进入备菜编辑台（同一条 meal_id，绝不衍生新贴纸！）。 */
    private fun transitionStickerToPrep(meal: MealArrangement) {
        val ctx = requireContext()
        val id = meal.id ?: return
        if (meal.kind == "prep") {
            startActivity(Intent(ctx, MealEditorActivity::class.java).putExtra("meal_id", id))
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val claimed = Ui.data(ApiClient.getService().claimMealPrep(id))
                reload()
                startActivity(Intent(ctx, MealEditorActivity::class.java).putExtra("meal_id", claimed.id ?: id))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(ctx, e)
            }
        }
    }

    private fun peelOffSticker(meal: MealArrangement) {
        val id = meal.id ?: return
        val ctx = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                Ui.ok(ApiClient.getService().deleteMeal(id))
                Toast.makeText(ctx, R.string.fridge_sticker_peeled, Toast.LENGTH_SHORT).show()
                reload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(ctx, e)
            }
        }
    }

    // ==================== 新贴 / 编辑餐次 Sticker 弹窗（切早午晚餐不丢草稿 + 带词自动搜列表菜谱） ====================

    private data class SlotDraft(
        val existingRecord: MealArrangement?,
        var typedText: String,
        val chipDishes: MutableList<MealDish>,
        var pen: FridgePen,
        var touched: Boolean = false,
        var removedExisting: Boolean = false
    ) {
        fun hasAnyDish(): Boolean = chipDishes.isNotEmpty() || typedText.isNotBlank()
    }

    private fun openStickerComposerDialog(
        date: LocalDate,
        initialSlot: MealSlot?,
        existing: MealArrangement?
    ) {
        val ctx = requireContext()
        val kitchen = PreferenceManager.currentKitchenId
        if (kitchen == null) {
            Toast.makeText(ctx, R.string.ui_eb006cd6f1, Toast.LENGTH_SHORT).show()
            return
        }

        val dayMap = buildWeekModels().firstOrNull { it.date == date }?.stickers.orEmpty()
        var chosenSlot = initialSlot
            ?: existing?.meal?.let { MealSlot.fromDb(it) }
            ?: MealSlot.entries.firstOrNull { it !in dayMap }
            ?: MealSlot.DINNER

        // 为当天早/午/晚/夜宵 4 个槽位分别建立独立内存草稿：已有菜品保留署名与完成态，输入框专注加新菜，来回切换不丢记录！
        val slotDrafts = MealSlot.entries.associateWith { s ->
            val rec = if (existing != null && MealSlot.fromDb(existing.meal) == s) existing else dayMap[s]
            SlotDraft(
                existingRecord = rec,
                typedText = "",
                chipDishes = rec?.dishes?.toMutableList() ?: mutableListOf(),
                pen = FridgePen.fromKey(rec?.inkColor ?: activePen.key),
                touched = false,
                removedExisting = false
            )
        }
        val sharedKitchen = (existing ?: dayMap.values.firstOrNull())?.personalKitchen != true

        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(ctx, chosenSlot.bgColorRes))
                cornerRadius = ctx.dp(16).toFloat()
                setStroke(ctx.dp(2), slotDrafts.getValue(chosenSlot).pen.capColor)
            }
            setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(16), ctx.dp(14))
        }

        val titleTv = TextView(ctx).apply {
            textSize = 17f
            setTextColor(Ui.ink)
            paint.isFakeBoldText = true
            HandwritingFont.apply(this, 1.05f)
        }
        root.addView(titleTv)

        val slotRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, ctx.dp(8), 0, ctx.dp(8))
        }
        root.addView(slotRow)

        val linkedHost = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(linkedHost)

        var switchingSlot = false
        val dishInput = EditText(ctx).apply {
            hint = ctx.getString(R.string.fridge_sticker_input_hint)
            textSize = 18f
            minLines = 2
            maxLines = 4
            gravity = Gravity.TOP or Gravity.START
            setHintTextColor(Ui.muted)
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(ctx, R.color.fridge_whiteboard_bg))
                cornerRadius = ctx.dp(10).toFloat()
                setStroke(ctx.dp(1), Ui.outline)
            }
            setPadding(ctx.dp(12), ctx.dp(9), ctx.dp(12), ctx.dp(9))
            HandwritingFont.apply(this, 1.15f)
        }
        root.addView(dishInput)

        val toolsRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ctx.dp(8), 0, ctx.dp(10))
        }

        val penDots = mutableListOf<Pair<FridgePen, View>>()

        fun saveCurrentInputIntoDraft() {
            val draft = slotDrafts.getValue(chosenSlot)
            val newTyped = dishInput.text?.toString().orEmpty()
            if (newTyped != draft.typedText) {
                draft.typedText = newTyped
                draft.touched = true
            }
        }

        fun renderSlotTabs() {
            slotRow.removeAllViews()
            MealSlot.entries.forEachIndexed { idx, s ->
                val selected = s == chosenSlot
                val hasContent = slotDrafts.getValue(s).hasAnyDish()
                val chip = TextView(ctx).apply {
                    text = "${s.emoji}${ctx.getString(s.labelRes)}" + if (hasContent) " •" else ""
                    textSize = 12.5f
                    gravity = Gravity.CENTER
                    setPadding(ctx.dp(5), ctx.dp(5), ctx.dp(5), ctx.dp(5))
                    setTextColor(if (selected) Ui.onBlue else Ui.ink)
                    background = GradientDrawable().apply {
                        setColor(if (selected) Ui.blue else Ui.surface)
                        cornerRadius = ctx.dp(9).toFloat()
                        setStroke(ctx.dp(1), if (selected) Ui.blue else Ui.outline)
                    }
                    HandwritingFont.apply(this, 1.0f)
                    setOnClickListener {
                        if (chosenSlot != s) {
                            saveCurrentInputIntoDraft()
                            chosenSlot = s
                            switchingSlot = true
                            val nextDraft = slotDrafts.getValue(s)
                            dishInput.setText(nextDraft.typedText)
                            dishInput.setSelection(dishInput.text.length)
                            switchingSlot = false
                            val pen = nextDraft.pen
                            titleTv.text = ctx.getString(
                                R.string.fridge_sticker_edit_title,
                                formatDayLabel(ctx, date, full = true),
                                "${chosenSlot.emoji}${ctx.getString(chosenSlot.labelRes)}"
                            )
                            (root.background as? GradientDrawable)?.apply {
                                setColor(ContextCompat.getColor(ctx, chosenSlot.bgColorRes))
                                setStroke(ctx.dp(2), pen.capColor)
                            }
                            dishInput.setTextColor(pen.ink(ctx))
                            penDots.forEach { (p, v) ->
                                v.scaleX = if (p == pen) 1.25f else 1f
                                v.scaleY = if (p == pen) 1.25f else 1f
                            }
                            renderDishChips(ctx, linkedHost, nextDraft.chipDishes, pen, sharedKitchen) {
                                nextDraft.touched = true
                                nextDraft.removedExisting = true
                                renderSlotTabs()
                            }
                            renderSlotTabs()
                        }
                    }
                }
                slotRow.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (idx < MealSlot.entries.lastIndex) marginEnd = ctx.dp(4)
                })
            }
        }

        dishInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                if (switchingSlot) return
                val d = slotDrafts.getValue(chosenSlot)
                d.typedText = s?.toString().orEmpty()
                d.touched = true
            }
        })

        val pickRecipeBtn = Ui.pillButton(ctx, ctx.getString(R.string.meal_pick_recipe_short)) {
            saveCurrentInputIntoDraft()
            val currentDraft = slotDrafts.getValue(chosenSlot)
            val rawParts = currentDraft.typedText
                .split('\n', '、', '，', ',', '；', ';')
                .map { it.trim() }
                .filter { it.isNotBlank() }
            val prefillQuery = rawParts.lastOrNull().orEmpty()

            pendingPickedCallback = { picked ->
                currentDraft.touched = true
                picked.forEach { d ->
                    if (currentDraft.chipDishes.none { (it.recipeId != null && it.recipeId == d.recipeId) || it.name.equals(d.name, ignoreCase = true) }) {
                        currentDraft.chipDishes.add(d)
                    }
                }
                if (prefillQuery.isNotEmpty() && picked.any { it.name.contains(prefillQuery, ignoreCase = true) }) {
                    val kept = rawParts.dropLast(1).joinToString("、")
                    currentDraft.typedText = kept
                    switchingSlot = true
                    dishInput.setText(kept)
                    dishInput.setSelection(kept.length)
                    switchingSlot = false
                }
                renderDishChips(ctx, linkedHost, currentDraft.chipDishes, currentDraft.pen, sharedKitchen) {
                    currentDraft.touched = true
                    currentDraft.removedExisting = true
                    renderSlotTabs()
                }
                renderSlotTabs()
            }
            recipePickerLauncher.launch(
                Intent(ctx, RecipePickerActivity::class.java).apply {
                    if (prefillQuery.isNotEmpty()) putExtra("query", prefillQuery)
                }
            )
        }
        toolsRow.addView(pickRecipeBtn)
        toolsRow.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))

        fun refreshVisualsForCurrentSlot() {
            val draft = slotDrafts.getValue(chosenSlot)
            val pen = draft.pen
            titleTv.text = ctx.getString(
                R.string.fridge_sticker_edit_title,
                formatDayLabel(ctx, date, full = true),
                "${chosenSlot.emoji}${ctx.getString(chosenSlot.labelRes)}"
            )
            (root.background as? GradientDrawable)?.apply {
                setColor(ContextCompat.getColor(ctx, chosenSlot.bgColorRes))
                setStroke(ctx.dp(2), pen.capColor)
            }
            dishInput.setTextColor(pen.ink(ctx))
            penDots.forEach { (p, v) ->
                v.scaleX = if (p == pen) 1.25f else 1f
                v.scaleY = if (p == pen) 1.25f else 1f
                (v.background as? GradientDrawable)?.setStroke(
                    ctx.dp(if (p == pen) 2 else 1),
                    if (p == pen) Ui.ink else 0x33000000
                )
            }
            renderDishChips(ctx, linkedHost, draft.chipDishes, pen, sharedKitchen) {
                draft.touched = true
                draft.removedExisting = true
                renderSlotTabs()
            }
            renderSlotTabs()
        }

        FridgePen.entries.forEach { p ->
            val dot = View(ctx).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(p.capColor)
                }
                isClickable = true
                isFocusable = true
                contentDescription = ctx.getString(p.labelRes)
                setOnClickListener {
                    val draft = slotDrafts.getValue(chosenSlot)
                    draft.pen = p
                    draft.touched = true
                    userPickedPenManually = true
                    selectPen(p)
                    refreshVisualsForCurrentSlot()
                }
            }
            penDots.add(p to dot)
            toolsRow.addView(dot, LinearLayout.LayoutParams(ctx.dp(20), ctx.dp(20)).apply {
                marginStart = ctx.dp(7)
            })
        }
        root.addView(toolsRow)

        switchingSlot = true
        dishInput.setText(slotDrafts.getValue(chosenSlot).typedText)
        dishInput.setSelection(dishInput.text.length)
        switchingSlot = false
        refreshVisualsForCurrentSlot()

        val btnRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        var saving = false
        fun submitStickers(shareToGroup: Boolean) {
            if (saving) return
            saveCurrentInputIntoDraft()

            val slotsToProcess = MealSlot.entries.filter { s ->
                val d = slotDrafts.getValue(s)
                (d.hasAnyDish() && (d.touched || s == chosenSlot)) ||
                    (d.existingRecord?.id != null && d.removedExisting && !d.hasAnyDish())
            }
            if (slotsToProcess.isEmpty()) {
                Toast.makeText(ctx, R.string.meal_quick_empty, Toast.LENGTH_SHORT).show()
                return
            }
            saving = true
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    val savedIds = mutableListOf<Long>()
                    for (s in slotsToProcess) {
                        val d = slotDrafts.getValue(s)
                        val rec = d.existingRecord
                        val typed = parseTypedDishes(d.typedText)
                        val merged = MealDefaults.mergeDishes(d.chipDishes, typed)
                        if (merged.isEmpty()) {
                            if (rec?.id != null && d.removedExisting) {
                                Ui.ok(ApiClient.getService().deleteMeal(rec.id))
                            }
                            continue
                        }
                        val hasExisting = rec?.id != null
                        val payload = MealArrangement(
                            id = rec?.id,
                            kitchenId = kitchen,
                            kind = rec?.kind ?: "order",
                            title = (rec?.title?.takeIf { it.isNotBlank() && !d.removedExisting } ?: merged.first().name).take(80),
                            mealDate = date.toString(),
                            meal = s.dbValue,
                            inkColor = d.pen.key,
                            // 若用户只是加菜而未删改旧菜，传 mergeOnly=true 让服务端执行纯并发增量追加，绝不冲掉他人同时点的菜
                            mergeOnly = !d.removedExisting,
                            dishes = merged,
                            shopping = if (hasExisting) rec!!.shopping else emptyList(),
                            sourceId = rec?.sourceId,
                            revision = rec?.revision
                        )
                        val saved = Ui.data(ApiClient.getService().saveMeal(payload))
                        saved.id?.let { savedIds.add(it) }
                    }
                    dialog.dismiss()
                    reload()
                    if (shareToGroup && savedIds.isNotEmpty()) {
                        shareStickersToGroup(savedIds)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    saving = false
                    Ui.toast(ctx, e)
                }
            }
        }

        btnRow.addView(
            Ui.button(ctx, ctx.getString(R.string.fridge_sticker_stick_btn), true) { submitStickers(false) },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = ctx.dp(6) }
        )
        btnRow.addView(
            Ui.button(ctx, ctx.getString(R.string.fridge_sticker_stick_share_btn), false) { submitStickers(true) },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        root.addView(btnRow)

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
            @Suppress("DEPRECATION")
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.setOnDismissListener { pendingPickedCallback = null }
        dialog.show()
    }

    private fun renderDishChips(
        ctx: android.content.Context,
        host: LinearLayout,
        dishes: MutableList<MealDish>,
        pen: FridgePen,
        sharedKitchen: Boolean,
        onRemoved: () -> Unit = {}
    ) {
        host.removeAllViews()
        if (dishes.isEmpty()) return
        val myId = PreferenceManager.userId
        dishes.forEachIndexed { idx, dish ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    setColor(Ui.surface)
                    cornerRadius = ctx.dp(8).toFloat()
                    setStroke(ctx.dp(1), Ui.outline)
                }
                setPadding(ctx.dp(10), ctx.dp(4), ctx.dp(8), ctx.dp(4))
            }
            val prefix = if (dish.recipeId != null) "📖 " else "• "
            val who = if (sharedKitchen && !dish.addedByName.isNullOrBlank()) {
                " · ${ctx.getString(R.string.fridge_dish_ordered_by, dish.addedByName)}"
            } else ""
            row.addView(TextView(ctx).apply {
                text = "$prefix${dish.name}$who"
                textSize = 14.5f
                setTextColor(pen.ink(ctx))
                HandwritingFont.apply(this, 1.05f)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(TextView(ctx).apply {
                text = "✕"
                textSize = 13f
                setTextColor(Ui.muted)
                setPadding(ctx.dp(8), 0, ctx.dp(2), 0)
                setOnClickListener {
                    val isOtherMemberDish = dish.addedBy != null && dish.addedBy != myId && !dish.addedByName.isNullOrBlank()
                    if (isOtherMemberDish) {
                        MaterialAlertDialogBuilder(ctx)
                            .setMessage(ctx.getString(R.string.fridge_remove_other_dish_confirm, dish.name, dish.addedByName))
                            .setPositiveButton(R.string.ok) { _, _ ->
                                dishes.removeAt(idx)
                                onRemoved()
                                renderDishChips(ctx, host, dishes, pen, sharedKitchen, onRemoved)
                            }
                            .setNegativeButton(R.string.cancel, null)
                            .show()
                    } else {
                        dishes.removeAt(idx)
                        onRemoved()
                        renderDishChips(ctx, host, dishes, pen, sharedKitchen, onRemoved)
                    }
                }
            })
            host.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(4) })
        }
    }

    private fun parseTypedDishes(text: String): List<MealDish> =
        text.lines()
            .flatMap { it.split('、', '，', ',', '；', ';') }
            .map { it.trim().removePrefix("-").trim() }
            .filter { it.isNotBlank() }
            .map { MealDish(name = it.take(100)) }
            .distinctBy { it.name }
            .take(25)

    private fun shareStickersToGroup(mealIds: List<Long>) {
        val ctx = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val groups = Ui.data(ApiClient.getService().getGroupsList()).filter { !it.personal }
                when {
                    groups.isEmpty() -> Toast.makeText(ctx, R.string.review_saved_no_group, Toast.LENGTH_LONG).show()
                    groups.size == 1 -> {
                        val gid = groups.first().id!!
                        mealIds.forEach { id -> Ui.data(ApiClient.getService().shareMeal(id, ChatShareRequest(gid))) }
                        Toast.makeText(ctx, R.string.ui_54bba45c94, Toast.LENGTH_SHORT).show()
                    }
                    else -> Ui.chooseSheet(ctx, ctx.getString(R.string.meal_group_pick), groups.map { it.name }) { picked ->
                        val index = picked.firstOrNull() ?: return@chooseSheet
                        viewLifecycleOwner.lifecycleScope.launch {
                            try {
                                val gid = groups[index].id!!
                                mealIds.forEach { id -> Ui.data(ApiClient.getService().shareMeal(id, ChatShareRequest(gid))) }
                                Toast.makeText(ctx, R.string.ui_54bba45c94, Toast.LENGTH_SHORT).show()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Ui.toast(ctx, e)
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(ctx, e)
            }
        }
    }

    // ==================== 放大浮起实时手写公告板 ====================

    private fun openZoomedMemoDialog() {
        val ctx = requireContext()
        val kitchen = PreferenceManager.currentKitchenId
        if (kitchen == null) {
            Toast.makeText(ctx, R.string.ui_eb006cd6f1, Toast.LENGTH_SHORT).show()
            return
        }
        val account = LocalStore.account
        var dialogPen = activePen
        var persisted = false

        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val board = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            background = RuledWhiteboardDrawable(
                ctx,
                showRules = true,
                magnetLeftColor = 0xFF299E60.toInt(),
                magnetRightColor = 0xFF356BE0.toInt()
            )
            setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(16), ctx.dp(10))
        }

        val topBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(10), 0, ctx.dp(6), ctx.dp(6))
        }
        topBar.addView(TextView(ctx).apply {
            text = ctx.getString(R.string.fridge_memo_title)
            textSize = 17f
            setTextColor(Ui.ink)
            paint.isFakeBoldText = true
            HandwritingFont.apply(this, 1.05f)
        }, LinearLayout.LayoutParams(0, -2, 1f))

        lateinit var editor: EditText

        topBar.addView(Ui.pillButton(ctx, ctx.getString(R.string.fridge_memo_clear)) {
            if (editor.text.isNullOrEmpty()) return@pillButton
            MaterialAlertDialogBuilder(ctx)
                .setMessage(R.string.fridge_memo_clear_confirm)
                .setPositiveButton(R.string.ok) { _, _ -> editor.setText("") }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ctx.dp(6) })

        topBar.addView(Ui.button(ctx, ctx.getString(R.string.fridge_memo_done), true) {
            dialog.dismiss()
        }.apply {
            minHeight = ctx.dp(34)
            minimumHeight = ctx.dp(34)
            textSize = 13f
            setPadding(ctx.dp(12), 0, ctx.dp(12), 0)
        }, LinearLayout.LayoutParams(-2, -2))
        board.addView(topBar)

        editor = EditText(ctx).apply {
            hint = ctx.getString(R.string.fridge_memo_placeholder)
            textSize = 20.5f
            minLines = 6
            maxLines = 9
            gravity = Gravity.TOP or Gravity.START
            background = null
            setTextColor(Ui.ink)
            setHintTextColor(Ui.muted)
            setPadding(ctx.dp(6), ctx.dp(4), ctx.dp(6), ctx.dp(6))
            HandwritingFont.apply(this, 1.18f)
            setText(
                MemoSpanCodec.buildStyledText(
                    ctx,
                    currentMemo.content,
                    currentMemo.spansJson,
                    currentMemo.penKey
                ),
                TextView.BufferType.EDITABLE
            )
            setSelection(text.length)
        }
        MemoSpanCodec.attachLivePenWatcher(editor) { dialogPen }
        board.addView(editor, LinearLayout.LayoutParams(-1, -2))

        val penTray = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            clipChildren = false
            clipToPadding = false
            setPadding(ctx.dp(4), ctx.dp(8), ctx.dp(4), 0)
        }
        val penLabel = TextView(ctx).apply {
            textSize = 13f
            setPadding(0, 0, 0, ctx.dp(8))
            HandwritingFont.apply(this, 1.0f)
        }
        val dialogPens = mutableListOf<MarkerPenView>()
        fun updateDialogPens(animate: Boolean) {
            penLabel.text = ctx.getString(dialogPen.labelRes)
            penLabel.setTextColor(dialogPen.ink(ctx))
            dialogPens.forEach { it.setActivePen(it.pen == dialogPen, animate) }
        }
        penTray.addView(penLabel, LinearLayout.LayoutParams(0, -2, 1f))

        FridgePen.entries.forEach { p ->
            val pv = MarkerPenView(ctx, p).apply {
                setOnClickListener {
                    dialogPen = p
                    userPickedPenManually = true
                    selectPen(p)
                    MemoSpanCodec.applyPenToSelection(editor, p)
                    updateDialogPens(true)
                }
            }
            dialogPens.add(pv)
            penTray.addView(pv, LinearLayout.LayoutParams(ctx.dp(16), ctx.dp(56)).apply {
                marginStart = ctx.dp(6)
            })
        }
        updateDialogPens(false)
        board.addView(penTray)

        fun persistMemo() {
            if (persisted) return
            persisted = true
            val contentStr = editor.text?.toString().orEmpty().take(4000)
            val spansStr = MemoSpanCodec.encodeSpans(editor.text ?: "", dialogPen)
            // 未发生任何文本或笔迹变化时直接跳过网络保存，避免仅查看公告板时产生冗余请求
            if (contentStr == currentMemo.content &&
                spansStr == currentMemo.spansJson &&
                dialogPen.key == currentMemo.penKey
            ) {
                return
            }
            val updated = KitchenMemo(
                kitchenId = kitchen,
                content = contentStr,
                spansJson = spansStr,
                penKey = dialogPen.key
            )
            currentMemo = updated
            renderMemoPreview()
            viewLifecycleOwner.lifecycleScope.launch {
                cacheMemoLocally(account, kitchen, updated)
                try {
                    val saved = Ui.data(ApiClient.getService().saveKitchenMemo(kitchen, updated))
                    if (account == LocalStore.account && kitchen == PreferenceManager.currentKitchenId) {
                        currentMemo = saved
                        cacheMemoLocally(account, kitchen, saved)
                        renderMemoPreview()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (isAdded) Ui.toast(ctx, e)
                }
            }
        }

        dialog.setContentView(board)
        dialog.setOnDismissListener { persistMemo() }
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val lp = attributes
            lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            lp.y = ctx.dp(20)
            lp.width = (resources.displayMetrics.widthPixels * 0.94f).toInt()
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            attributes = lp
            @Suppress("DEPRECATION")
            setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
        }
        board.scaleX = 0.86f
        board.scaleY = 0.86f
        board.alpha = 0f
        dialog.show()
        editor.requestFocus()
        board.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(210)
            .setInterpolator(OvershootInterpolator(1.12f))
            .start()
    }

    // ==================== 日期本地化格式化 ====================

    private fun formatDayLabel(ctx: android.content.Context, date: LocalDate, full: Boolean): String {
        val today = LocalDate.now()
        val en = UiStrings.isEnglish()
        val locale = if (en) Locale.ENGLISH else Locale.SIMPLIFIED_CHINESE
        val dow = date.format(DateTimeFormatter.ofPattern("EEE", locale)).replace("星期", "周")
        val md = date.format(DateTimeFormatter.ofPattern("M/d", locale))
        return when (date) {
            today -> if (full) "${ctx.getString(R.string.fridge_day_today)} · $dow" else ctx.getString(R.string.fridge_day_today)
            today.plusDays(1) -> if (full) "${ctx.getString(R.string.fridge_day_tomorrow)} · $dow" else ctx.getString(R.string.fridge_day_tomorrow)
            else -> "$dow $md"
        }
    }

    private fun formatCompactFutureDay(ctx: android.content.Context, date: LocalDate): String {
        val today = LocalDate.now()
        val en = UiStrings.isEnglish()
        val locale = if (en) Locale.ENGLISH else Locale.SIMPLIFIED_CHINESE
        val dow = date.format(DateTimeFormatter.ofPattern("EEE", locale)).replace("星期", "周")
        val d = date.dayOfMonth
        return when (date) {
            today.plusDays(1) -> "${ctx.getString(R.string.fridge_day_tomorrow)} $d"
            else -> "$dow $d"
        }
    }
}
