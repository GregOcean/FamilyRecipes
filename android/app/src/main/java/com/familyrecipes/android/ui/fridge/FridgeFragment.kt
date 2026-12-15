package com.familyrecipes.android.ui.fridge

import android.app.Activity
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.LocalStore
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.FridgeItem
import com.familyrecipes.android.data.model.InventoryCategory
import com.familyrecipes.android.data.model.KitchenStaple
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.databinding.FragmentFridgeBinding
import com.familyrecipes.android.ui.SearchableFragment
import com.familyrecipes.android.ui.adapter.FridgeAdapter
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.UiStrings
import com.familyrecipes.android.util.MediaImages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 库存与常备好物管理 Fragment：
 * - 顶部为位于冰箱箱体之外的 34dp 极简控制条：左侧为紧凑三联筛选（分类/存储/状态），右侧为排他 0-1 模式胶囊「★ 常备」；
 * - 下方独立冰箱/储藏箱体与「安排」页冰箱保持 1:1 相同的 14dp 左右边距、4.5dp 锐角和银灰拉丝金属材质。
 */
class FridgeFragment : Fragment(), SearchableFragment {

    private var loadJob: Job? = null
    private var loadGeneration = 0
    private var _binding: FragmentFridgeBinding? = null
    private val binding get() = _binding!!

    private lateinit var fridgeAdapter: FridgeAdapter
    private val items = mutableListOf<FridgeItem>()
    private val allItems = mutableListOf<FridgeItem>()
    private val allStaples = mutableListOf<KitchenStaple>()
    private val categories = mutableListOf<InventoryCategory>()

    private var currentTab = TAB_CURRENT
    private var selectedCategoryId: Long? = null
    private var selectedStorage: String = ""
    private var staplesMode: Boolean = false // 排他 0-1 模式：false=实时库存，true=常备好物图鉴
    private var externalQuery: String = ""
    private var selecting = false
    private var initialized = false
    private val selectedIds = linkedSetOf<Long>()
    private lateinit var selectionBar: LinearLayout
    private lateinit var selectionCount: TextView
    private var sceneDrawable: StorageSceneDrawable? = null
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    companion object {
        private const val TAB_CURRENT = 0
        private const val TAB_CONSUMED = 1
        private const val TAB_RECENT = 5
    }

    private val addIngredientLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            loadData()
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        externalQuery = state?.getString("inventory_query").orEmpty()
        selectedStorage = state?.getString("inventory_storage")
            ?: arguments?.getString("storage").orEmpty()
        staplesMode = state?.getBoolean("staples_mode") ?: false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("inventory_query", externalQuery)
        outState.putString("inventory_storage", selectedStorage)
        outState.putBoolean("staples_mode", staplesMode)
        super.onSaveInstanceState(outState)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentFridgeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // 背景仅绘制在下方独立冰箱/储藏间容器上，顶部 filter 条完全在冰箱外！
        sceneDrawable = StorageSceneDrawable(requireContext(), resolveSceneMode()).also {
            binding.fridgeCompartment.background = it
        }

        if (!com.familyrecipes.android.util.AuthUtil.isLoggedIn()) {
            showLoginPrompt()
            return
        }

        initAuthenticatedUi()
        loadCategories()
        loadData()
    }

    private fun initAuthenticatedUi() {
        initialized = true
        setupCategoryFilter()
        setupStorageFilter()
        setupStatusFilter()
        setupStaplesToggle()
        setupRecyclerView()
        setupSelection()
        setupListeners()
        refreshTopBarAndModeVisuals()
    }

    private fun resolveSceneMode(): StorageSceneDrawable.Mode {
        if (staplesMode) return StorageSceneDrawable.Mode.PANTRY
        return when (selectedStorage) {
            "冷藏" -> StorageSceneDrawable.Mode.CHILL
            "冷冻" -> StorageSceneDrawable.Mode.FREEZE
            else -> StorageSceneDrawable.Mode.PANTRY
        }
    }

    private fun styleCompactPill(tv: TextView, active: Boolean, solidPrimary: Boolean = false) {
        val ctx = requireContext()
        when {
            solidPrimary -> {
                tv.setTextColor(Ui.onBlue)
                tv.background = GradientDrawable().apply {
                    setColor(Ui.blue)
                    cornerRadius = dp(16).toFloat()
                }
            }
            active -> {
                tv.setTextColor(Ui.primaryDark)
                tv.background = GradientDrawable().apply {
                    setColor(Ui.selectedSurface)
                    cornerRadius = dp(16).toFloat()
                    setStroke(dp(1), Ui.blue)
                }
            }
            else -> {
                tv.setTextColor(Ui.ink)
                tv.background = GradientDrawable().apply {
                    setColor(Ui.surface)
                    cornerRadius = dp(16).toFloat()
                    setStroke(dp(1), Ui.outline)
                }
            }
        }
    }

    private fun setupStaplesToggle() {
        binding.segmentedModeSwitch.background = GradientDrawable().apply {
            setColor(Ui.surface)
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), Ui.outline)
        }
        binding.btnSegStock.setOnClickListener {
            if (staplesMode) {
                staplesMode = false
                refreshTopBarAndModeVisuals()
                loadData()
            }
        }
        binding.btnStapleBackStock.setOnClickListener {
            if (staplesMode) {
                staplesMode = false
                refreshTopBarAndModeVisuals()
                loadData()
            }
        }
        binding.btnStaplesToggle.setOnClickListener {
            if (!staplesMode) {
                exitSelection()
                staplesMode = true
                refreshTopBarAndModeVisuals()
                loadData()
            } else {
                // 即使在常备态再次点“常备”，或者点左侧“库存”/“‹返回库存”，都顺畅支持
                staplesMode = false
                refreshTopBarAndModeVisuals()
                loadData()
            }
        }
        styleCompactPill(binding.btnStapleBackStock, active = false)
        styleCompactPill(binding.btnStapleNew, active = true)
        binding.btnStapleNew.setOnClickListener {
            startActivity(Intent(requireContext(), StaplesActivity::class.java).putExtra("new", true))
        }
        styleCompactPill(binding.btnStapleManage, active = false)
        binding.btnStapleManage.setOnClickListener {
            startActivity(Intent(requireContext(), StaplesActivity::class.java))
        }
    }

    /** 在常备好物视图按系统返回手势时，直接切回库存列表。 */
    fun exitStaplesMode(): Boolean {
        if (!staplesMode) return false
        staplesMode = false
        if (_binding != null) {
            refreshTopBarAndModeVisuals()
            loadData()
        }
        return true
    }

    private fun styleSegmentTab(tv: TextView, selected: Boolean) {
        if (selected) {
            tv.setTextColor(Ui.onBlue)
            tv.background = GradientDrawable().apply {
                setColor(Ui.blue)
                cornerRadius = dp(14).toFloat()
            }
        } else {
            tv.setTextColor(Ui.muted)
            tv.background = null
        }
    }

    private fun refreshTopBarAndModeVisuals() {
        if (_binding == null) return
        sceneDrawable?.sceneMode = resolveSceneMode()
        binding.inventoryFilters.visibility = if (staplesMode) View.GONE else View.VISIBLE
        binding.staplesToolbar.visibility = if (staplesMode) View.VISIBLE else View.GONE
        binding.recyclerView.visibility = if (staplesMode) View.GONE else View.VISIBLE
        binding.staplesScroll.visibility = if (staplesMode) View.VISIBLE else View.GONE
        styleSegmentTab(binding.btnSegStock, selected = !staplesMode)
        styleSegmentTab(binding.btnStaplesToggle, selected = staplesMode)
        refreshFilterLabels()
    }

    private fun refreshFilterLabels() {
        if (_binding == null) return
        val catObj = categories.flatMap { listOf(it) + it.children.orEmpty() }.find { it.id == selectedCategoryId }
        val catActive = catObj != null
        binding.btnCategories.text = (catObj?.name?.let { UiStrings.domain(it) } ?: getString(R.string.filter_category_short)) + " ▾"
        styleCompactPill(binding.btnCategories, active = catActive)

        val storageActive = selectedStorage.isNotBlank()
        val storageWord = when (selectedStorage) {
            "冷藏" -> getString(R.string.receipt_cold)
            "冷冻" -> getString(R.string.receipt_frozen)
            "常温" -> getString(R.string.receipt_room)
            else -> getString(R.string.filter_storage_short)
        }
        binding.btnStorage.text = "$storageWord ▾"
        styleCompactPill(binding.btnStorage, active = storageActive)

        val statusChoices = statusChoicesList()
        val statusActive = currentTab != TAB_CURRENT
        val statusWord = if (statusActive) {
            getString(statusChoices.firstOrNull { it.first == currentTab }?.second ?: R.string.filter_any)
        } else {
            getString(R.string.filter_status_short)
        }
        binding.btnStatus.text = "$statusWord ▾"
        styleCompactPill(binding.btnStatus, active = statusActive)
    }

    private fun setupCategoryFilter() {
        binding.btnCategories.setOnClickListener {
            val choices = categories.flatMap { listOf(it) + it.children.orEmpty() }
            val labels = listOf(UiStrings.s(R.string.ui_1a75030502)) + choices.map {
                "${it.icon.orEmpty()} ${UiStrings.domain(it.name)}".trim()
            }
            val checked = choices.indexOfFirst { it.id == selectedCategoryId } + 1
            Ui.chooseSheet(
                requireContext(),
                UiStrings.s(R.string.ui_5fcb1e4d94),
                labels,
                checked = setOf(checked.coerceAtLeast(0)),
                multi = false
            ) { picked ->
                val index = picked.firstOrNull() ?: 0
                selectedCategoryId = choices.getOrNull(index - 1)?.id
                refreshFilterLabels()
                filterItemsByCategory()
            }
        }
    }

    private fun setupStorageFilter() {
        val choices = listOf(
            "" to R.string.filter_any,
            "冷藏" to R.string.receipt_cold,
            "冷冻" to R.string.receipt_frozen,
            "常温" to R.string.receipt_room
        )
        binding.btnStorage.setOnClickListener {
            val idx = choices.indexOfFirst { it.first == selectedStorage }.coerceAtLeast(0)
            Ui.chooseSheet(
                requireContext(),
                getString(R.string.inventory_storage_filter),
                choices.map { getString(it.second) },
                checked = setOf(idx),
                multi = false
            ) { picked ->
                val chosen = choices[picked.firstOrNull() ?: idx].first
                applyStorageFilter(chosen)
            }
        }
    }

    /** 供冰箱门上下拉手跳转时直接切换到「冷藏」或「冷冻」筛选与对应冰箱内腔背景（自动退出常备排他态）。 */
    fun applyStorageFilter(storage: String) {
        val leavingStaples = staplesMode
        staplesMode = false
        selectedStorage = storage
        if (_binding == null) return
        refreshTopBarAndModeVisuals()
        if (currentTab == TAB_CONSUMED || leavingStaples) {
            if (currentTab == TAB_CONSUMED) currentTab = TAB_CURRENT
            refreshFilterLabels()
            loadData()
        } else if (::fridgeAdapter.isInitialized) {
            filterItemsByCategory()
        }
    }

    private fun matchesStorage(item: FridgeItem, storage: String): Boolean {
        if (storage.isBlank()) return true
        val loc = item.storageLocation.orEmpty()
        return when (storage) {
            "冷藏" -> loc.contains("冷藏") || loc.contains("refrig", ignoreCase = true)
            "冷冻" -> loc.contains("冷冻") || loc.contains("froz", ignoreCase = true) || loc.contains("freez", ignoreCase = true)
            "常温" -> loc.contains("常温") || loc.contains("room", ignoreCase = true) || loc.contains("橱柜") || loc.contains("pantry", ignoreCase = true)
            else -> loc == storage
        }
    }

    private fun statusChoicesList() = listOf(
        TAB_CURRENT to R.string.filter_any,
        2 to R.string.ui_ac148b4c87,
        TAB_RECENT to R.string.inventory_recent,
        4 to R.string.inventory_status_fresh,
        3 to R.string.ui_4d5ccd0118,
        TAB_CONSUMED to R.string.ui_d813eea6b6
    )

    private fun setupStatusFilter() {
        val choices = statusChoicesList()
        binding.btnStatus.setOnClickListener {
            val selected = choices.indexOfFirst { it.first == currentTab }.coerceAtLeast(0)
            Ui.chooseSheet(
                requireContext(),
                getString(R.string.inventory_expiry_filter),
                choices.map { getString(it.second) },
                checked = setOf(selected),
                multi = false
            ) { picked ->
                val (id, _) = choices[picked.firstOrNull() ?: selected]
                val previous = currentTab
                currentTab = id
                refreshFilterLabels()
                if ((previous == TAB_CONSUMED) != (currentTab == TAB_CONSUMED)) {
                    allItems.clear()
                    filterItemsByCategory()
                    loadData()
                } else {
                    filterItemsByCategory()
                }
            }
        }
    }

    fun filterByQuery(query: String) {
        externalQuery = query
        if (_binding == null) return
        if (staplesMode) renderStaplesList()
        else if (::fridgeAdapter.isInitialized) filterItemsByCategory()
    }

    fun externalQueryText(): String = externalQuery

    private fun loadCategories() {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = ApiClient.getService().getCategoryTree()
                if (response.isSuccessful && response.body()?.code == 200) {
                    val categoryList = response.body()?.data ?: emptyList()
                    categories.clear()
                    categories.addAll(categoryList)
                    refreshFilterLabels()
                    if (!staplesMode) filterItemsByCategory()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("FridgeFragment", UiStrings.s(R.string.ui_87b0ac09f2), e)
            }
        }
    }

    private fun filterItemsByCategory() {
        if (staplesMode) return
        items.clear()
        val query = externalQuery
        val searched = allItems
            .filter { matchesStorage(it, selectedStorage) }
            .filter {
                when (currentTab) {
                    TAB_RECENT -> isRecentPurchase(it)
                    2 -> it.status == FridgeItem.STATUS_EXPIRING
                    3 -> it.status == FridgeItem.STATUS_EXPIRED
                    4 -> it.status != FridgeItem.STATUS_EXPIRING && it.status != FridgeItem.STATUS_EXPIRED
                    else -> true
                }
            }
            .filter {
                query.isEmpty() ||
                    it.displayName?.contains(query, ignoreCase = true) == true ||
                    it.storageLocation?.contains(query, ignoreCase = true) == true ||
                    it.originalContent?.values?.any { value -> value.contains(query, ignoreCase = true) } == true ||
                    it.ingredient?.name?.contains(query, ignoreCase = true) == true ||
                    it.ingredient?.aliases?.contains(query, ignoreCase = true) == true ||
                    it.categoryOverrideName?.contains(query, ignoreCase = true) == true
            }
        val ids = selectedCategoryId?.let { com.familyrecipes.android.util.InventoryCategories.descendants(it, categories) }
        items.addAll(searched.filter { ids == null || (it.categoryOverrideId ?: it.ingredient?.categoryId) in ids })
        if (selecting) selectedIds.retainAll(items.mapNotNull { it.id }.toSet())
        binding.tvInventoryEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        binding.tvInventoryEmpty.text = if (query.isNotEmpty()) UiStrings.s(R.string.ui_4a04af28b2)
        else UiStrings.s(R.string.ui_9762b17785)

        fridgeAdapter.notifyDataSetChanged()
        if (selecting) refreshSelection()
    }

    private fun renderStaplesList() {
        if (!staplesMode || _binding == null) return
        val host = binding.staplesContainer
        host.removeAllViews()
        val q = externalQuery.trim()
        val filtered = if (q.isEmpty()) allStaples else allStaples.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.brand.contains(q, ignoreCase = true) ||
                it.notes.contains(q, ignoreCase = true) ||
                it.purchaseLinks.orEmpty().any { lk ->
                    lk.title.contains(q, ignoreCase = true) || lk.notes.orEmpty().contains(q, ignoreCase = true)
                }
        }
        binding.tvInventoryEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        if (filtered.isEmpty()) {
            binding.tvInventoryEmpty.text = if (q.isNotEmpty()) getString(R.string.ui_4a04af28b2) else getString(R.string.staple_empty)
            return
        }
        val ctx = requireContext()
        filtered.forEach { s ->
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(76)
                background = GradientDrawable().apply {
                    setColor(ctx.getColor(R.color.fridge_item_card_bg))
                    cornerRadius = dp(16).toFloat()
                    setStroke(dp(1), Ui.outline)
                }
                setPadding(dp(10), dp(8), dp(10), dp(8))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    startActivity(Intent(ctx, StaplesActivity::class.java).putExtra("staple_id", s.id ?: 0L))
                }
            }
            val thumb = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = s.name
                background = GradientDrawable().apply {
                    setColor(Ui.pale)
                    cornerRadius = dp(10).toFloat()
                }
                clipToOutline = true
            }
            card.addView(thumb, LinearLayout.LayoutParams(dp(54), dp(54)))
            Glide.with(thumb)
                .load(MediaImages.model(s.images.firstOrNull()))
                .placeholder(R.drawable.placeholder_recipe)
                .error(R.drawable.placeholder_recipe)
                .centerCrop()
                .into(thumb)

            val info = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), 0, dp(8), 0)
            }
            info.addView(TextView(ctx).apply {
                text = s.name
                textSize = 15.5f
                setTextColor(Ui.ink)
                paint.isFakeBoldText = true
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            if (s.brand.isNotBlank()) {
                info.addView(TextView(ctx).apply {
                    text = getString(R.string.staple_inline_brand, s.brand)
                    textSize = 12f
                    setTextColor(Ui.primaryDark)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
            }
            if (s.notes.isNotBlank()) {
                info.addView(TextView(ctx).apply {
                    text = getString(R.string.staple_inline_notes, s.notes)
                    textSize = 11.5f
                    setTextColor(Ui.muted)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
            }
            val linkCount = s.purchaseLinks.orEmpty().size
            if (linkCount > 0) {
                info.addView(TextView(ctx).apply {
                    text = getString(R.string.staple_purchase_link_inline_count, linkCount)
                    textSize = 11f
                    setTextColor(Ui.blue)
                    maxLines = 1
                })
            }
            card.addView(info, LinearLayout.LayoutParams(0, -2, 1f))

            val restockBtn = Ui.pillButton(ctx, getString(R.string.staples_restock_short)) {
                startActivity(Intent(ctx, AddIngredientActivity::class.java).putExtra("staple_id", s.id))
            }
            card.addView(restockBtn, LinearLayout.LayoutParams(-2, -2))

            host.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                setMargins(dp(6), dp(4), dp(6), dp(4))
            })
        }
    }

    private fun setupRecyclerView() {
        fridgeAdapter = FridgeAdapter(
            items,
            onConsumeClick = { item -> markAsConsumed(item.id!!) },
            onDeleteClick = { item -> deleteItem(item.id!!) },
            onItemClick = { item -> navigateToRecipesByIngredient(item) },
            onManage = { showItemActions(it) },
            onToggleSelect = { if (selecting) toggleItem(it) else enterSelection(it) }
        )
        binding.recyclerView.apply {
            layoutManager = LinearLayoutManager(context)
            adapter = fridgeAdapter
        }
        setupSwipeGesture()
    }

    private fun setupSwipeGesture() {
        val itemTouchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            0,
            ItemTouchHelper.RIGHT or ItemTouchHelper.LEFT
        ) {
            override fun getSwipeDirs(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder): Int {
                return if (selecting || staplesMode) 0 else super.getSwipeDirs(recyclerView, viewHolder)
            }

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean = false

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                @Suppress("DEPRECATION")
                val position = viewHolder.adapterPosition
                if (position == RecyclerView.NO_POSITION || position >= items.size) return
                val item = items[position]
                when (direction) {
                    ItemTouchHelper.RIGHT -> {
                        if (currentTab != TAB_CONSUMED) markAsConsumed(item.id!!)
                        else fridgeAdapter.notifyItemChanged(position)
                    }
                    ItemTouchHelper.LEFT -> deleteItem(item.id!!)
                }
            }

            override fun onChildDraw(
                c: Canvas,
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                dX: Float,
                dY: Float,
                actionState: Int,
                isCurrentlyActive: Boolean
            ) {
                val itemView = viewHolder.itemView
                val paint = Paint()
                if (dX > 0 && currentTab == TAB_CURRENT) {
                    paint.color = Color.parseColor("#4CAF50")
                    val background = RectF(
                        itemView.left.toFloat(),
                        itemView.top.toFloat(),
                        dX,
                        itemView.bottom.toFloat()
                    )
                    c.drawRect(background, paint)
                    paint.color = Color.WHITE
                    paint.textSize = 40f
                    paint.textAlign = Paint.Align.LEFT
                    c.drawText(
                        UiStrings.s(R.string.ui_4665781935),
                        itemView.left + 40f,
                        itemView.top + (itemView.height / 2f) + 15f,
                        paint
                    )
                } else if (dX < 0) {
                    paint.color = Color.parseColor("#F44336")
                    val background = RectF(
                        itemView.right + dX,
                        itemView.top.toFloat(),
                        itemView.right.toFloat(),
                        itemView.bottom.toFloat()
                    )
                    c.drawRect(background, paint)
                    paint.color = Color.WHITE
                    paint.textSize = 40f
                    paint.textAlign = Paint.Align.RIGHT
                    c.drawText(
                        UiStrings.s(R.string.ui_2f4aaddde3),
                        itemView.right - 40f,
                        itemView.top + (itemView.height / 2f) + 15f,
                        paint
                    )
                }
                super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
            }
        })
        itemTouchHelper.attachToRecyclerView(binding.recyclerView)
    }

    private fun setupSelection() {
        selectionBar = Ui.row(requireContext()).apply {
            visibility = View.GONE
            setPadding(dp(4), dp(2), dp(4), dp(4))
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(requireContext().getColor(R.color.fridge_item_card_bg))
                cornerRadius = dp(12).toFloat()
            }
        }
        val close = androidx.appcompat.widget.AppCompatImageButton(requireContext()).apply {
            setImageResource(R.drawable.ic_close)
            imageTintList = android.content.res.ColorStateList.valueOf(Ui.muted)
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            contentDescription = UiStrings.s(R.string.batch_cancel)
            setOnClickListener { exitSelection() }
        }
        selectionBar.addView(close, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(2) })
        selectionCount = Ui.text(requireContext(), "", 13f, true).apply { setPadding(0, 0, dp(8), 0) }
        selectionBar.addView(selectionCount, LinearLayout.LayoutParams(0, -2, 1f))
        selectionBar.addView(
            Ui.pillButton(requireContext(), UiStrings.s(R.string.batch_select_all)) { toggleSelectAll() },
            LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
        )
        selectionBar.addView(
            Ui.pillButton(requireContext(), UiStrings.s(R.string.batch_mark_consumed)) { batchChange("consumed") },
            LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
        )
        selectionBar.addView(Ui.pillButton(requireContext(), UiStrings.s(R.string.batch_delete)) { confirmBatchDelete() }.apply {
            setTextColor(Color.rgb(179, 38, 30))
        })
        binding.fridgeCompartment.addView(selectionBar, 0, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(4)
        })
    }

    fun exitSelection(): Boolean {
        if (!selecting) return false
        selecting = false
        selectedIds.clear()
        refreshSelection()
        return true
    }

    private fun enterSelection(item: FridgeItem) {
        selecting = true
        item.id?.let { selectedIds.add(it) }
        refreshSelection()
    }

    private fun toggleItem(item: FridgeItem) {
        val id = item.id ?: return
        if (!selectedIds.remove(id)) selectedIds.add(id)
        refreshSelection()
    }

    private fun toggleSelectAll() {
        val ids = items.mapNotNull { it.id }
        if (ids.isNotEmpty() && ids.all { selectedIds.contains(it) }) selectedIds.clear()
        else selectedIds.addAll(ids)
        refreshSelection()
    }

    private fun refreshSelection() {
        if (!::fridgeAdapter.isInitialized) return
        selectionBar.visibility = if (selecting) View.VISIBLE else View.GONE
        selectionCount.text = UiStrings.f(R.string.batch_selected, selectedIds.size)
        fridgeAdapter.selecting = selecting
        fridgeAdapter.selectedIds = selectedIds.toSet()
        fridgeAdapter.notifyDataSetChanged()
    }

    private fun confirmBatchDelete() {
        if (selectedIds.isEmpty()) {
            Toast.makeText(requireContext(), R.string.batch_nothing_selected, Toast.LENGTH_SHORT).show()
            return
        }
        androidx.appcompat.app.AlertDialog.Builder(requireContext())
            .setMessage(getString(R.string.batch_delete_confirm, selectedIds.size))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> batchChange("deleted") }
            .show()
    }

    private fun batchChange(status: String) {
        if (selectedIds.isEmpty()) {
            Toast.makeText(requireContext(), R.string.batch_nothing_selected, Toast.LENGTH_SHORT).show()
            return
        }
        val ids = selectedIds.toList()
        viewLifecycleOwner.lifecycleScope.launch {
            var ok = 0
            var fail = 0
            ids.forEach { id ->
                runCatching { Ui.ok(ApiClient.getService().changeStockStatus(id, mapOf("status" to status))) }
                    .onSuccess { ok++ }
                    .onFailure { fail++ }
            }
            selecting = false
            selectedIds.clear()
            loadData()
            refreshSelection()
            val count = if (fail == 0) ok else fail
            Toast.makeText(
                requireContext(),
                getString(if (fail == 0) R.string.batch_done_count else R.string.batch_failed_count, count),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun setupListeners() {
        binding.swipeRefresh.setOnRefreshListener {
            loadData()
        }
    }

    private fun navigateToRecipesByIngredient(selectedItem: FridgeItem) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val account = LocalStore.account
                val dao = LocalStore.instance.records()
                val response = if (selectedItem.status == FridgeItem.STATUS_CONSUMED) {
                    ApiClient.getAccountService(account).getConsumedItems(selectedItem.kitchenId, original = true)
                } else {
                    ApiClient.getAccountService(account).getFridgeItems(selectedItem.kitchenId, original = true)
                }
                val item = Ui.data(response).find { it.id == selectedItem.id } ?: return@launch
                val key = "stock:${item.id}"
                val draft = dao.get(account, "draft", key)?.let { com.google.gson.Gson().fromJson(it, FridgeItem::class.java) } ?: item
                val kitchen = ApiClient.getService().getKitchens().body()?.data?.find { it.id == item.kitchenId } ?: return@launch
                val members = ApiClient.getService().getGroupDetail(requireNotNull(kitchen.groupId)).body()?.data?.members.orEmpty()
                val sheet = com.google.android.material.bottomsheet.BottomSheetDialog(requireContext())
                val root = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(18), dp(10), dp(18), dp(18))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(24).toFloat()
                        setColor(Ui.surface)
                        setStroke(dp(1), Ui.outline)
                    }
                }
                root.addView(View(requireContext()).apply {
                    background = GradientDrawable().apply {
                        setColor(Ui.outlineSoft); cornerRadius = dp(2).toFloat()
                    }
                }, LinearLayout.LayoutParams(dp(38), dp(4)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = dp(14)
                })
                root.addView(
                    Ui.text(
                        requireContext(),
                        UiStrings.f(
                            R.string.fridge_edit_title,
                            item.ingredient?.name ?: UiStrings.s(R.string.ui_0eac8802de)
                        ),
                        20f,
                        true
                    ).apply { setPadding(0, 0, 0, dp(2)) }
                )

                val form = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, dp(2), 0, dp(2))
                }
                fun label(value: String) = Ui.text(requireContext(), value, 12f).apply {
                    setTextColor(Ui.muted); setPadding(0, 0, 0, 0)
                }
                val amount = Ui.field(requireContext(), "", draft.amount.orEmpty())
                val expiry = Ui.field(requireContext(), "YYYY-MM-DD", draft.expiryDate.orEmpty())
                val storageValues = listOf("", "常温", "冷藏", "冷冻")
                val storageNames = listOf(
                    getString(R.string.receipt_unspecified),
                    getString(R.string.receipt_room),
                    getString(R.string.receipt_cold),
                    getString(R.string.receipt_frozen)
                )
                var chosenStorage = draft.storageLocation.orEmpty()
                val storageIndex = when {
                    chosenStorage.contains("常温") || chosenStorage.contains("room", true) -> 1
                    chosenStorage.contains("冷藏") || chosenStorage.contains("refrig", true) -> 2
                    chosenStorage.contains("冷冻") || chosenStorage.contains("froz", true) -> 3
                    else -> 0
                }
                var ownerId = draft.ownerUserId
                var categoryId = draft.categoryOverrideId
                val choices = listOf<Long?>(null) + categories.flatMap { listOf(it) + it.children.orEmpty() }.map { it.id }
                val names = listOf(
                    UiStrings.f(R.string.fridge_follow_catalog, UiStrings.domain(item.ingredient?.category.orEmpty()))
                ) + categories.flatMap { listOf(it) + it.children.orEmpty() }.map {
                    "${it.icon.orEmpty()} ${UiStrings.domain(it.name)}".trim()
                }
                val people = listOf<Long?>(null) + members.mapNotNull { it.userId }
                val peopleNames = listOf(UiStrings.s(R.string.ui_e0d982c2fd)) + members.map {
                    UiStrings.f(R.string.fridge_reserved_for, it.user?.username ?: "#${it.userId}")
                }
                fun value() = item.copy(
                    amount = amount.text.toString().trim().ifEmpty { null },
                    expiryDate = expiry.text.toString().trim().ifEmpty { null },
                    storageLocation = chosenStorage.ifBlank { null },
                    ownerUserId = ownerId,
                    categoryOverrideId = categoryId
                )
                fun persist() {
                    com.familyrecipes.android.data.local.DraftWrites.put(account, key, com.google.gson.Gson().toJson(value()))
                }
                amount.addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: android.text.Editable?) = persist()
                })
                expiry.addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: android.text.Editable?) = persist()
                })
                val categorySelect = Ui.select(requireContext(), names, choices.indexOf(categoryId).coerceAtLeast(0)) {
                    categoryId = choices[it]; persist()
                }
                val ownerSelect = Ui.select(requireContext(), peopleNames, people.indexOf(ownerId).coerceAtLeast(0)) {
                    ownerId = people[it]; persist()
                }
                val storageSelect = Ui.select(requireContext(), storageNames, storageIndex) {
                    chosenStorage = storageValues[it]; persist()
                }
                form.addView(label(UiStrings.s(R.string.ui_0bf60b32f9))); form.addView(amount)
                form.addView(label(UiStrings.s(R.string.receipt_storage))); form.addView(storageSelect)
                form.addView(label(UiStrings.s(R.string.ui_507692eb1b))); form.addView(expiry)
                form.addView(label(UiStrings.s(R.string.ui_e19581a0b5))); form.addView(categorySelect)
                form.addView(label(UiStrings.s(R.string.ui_6cec1849f4))); form.addView(ownerSelect)
                val scroll = android.widget.ScrollView(requireContext()).apply {
                    isFillViewport = true
                    addView(form)
                }
                root.addView(scroll, LinearLayout.LayoutParams(-1, dp(430)))
                val footer = Ui.row(requireContext()).apply { setPadding(0, dp(10), 0, 0) }
                val cancel = Ui.button(requireContext(), UiStrings.s(R.string.ui_625fb26b4b)) { sheet.dismiss() }
                val save = Ui.button(requireContext(), UiStrings.s(R.string.ui_be5fbbe34c), true) {}
                footer.addView(cancel, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(5) })
                footer.addView(save, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(5) })
                root.addView(footer, LinearLayout.LayoutParams(-1, -2))

                save.setOnClickListener {
                    viewLifecycleOwner.lifecycleScope.launch {
                        try {
                            if (account != LocalStore.account) return@launch
                            val v = value()
                            if (v.expiryDate != null) java.time.LocalDate.parse(v.expiryDate)
                            save.isEnabled = false
                            val res = ApiClient.getAccountService(account).updateFridgeItem(item.id!!, v)
                            Ui.data(res)
                            com.familyrecipes.android.data.local.DraftWrites.clear(account, key)
                            sheet.dismiss(); loadData()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: java.time.DateTimeException) {
                            expiry.error = UiStrings.s(R.string.ui_add39f45f2)
                        } catch (e: Exception) {
                            Ui.toast(requireContext(), e)
                        } finally {
                            if (sheet.isShowing) save.isEnabled = true
                        }
                    }
                }
                sheet.setContentView(root)
                sheet.show()
                sheet.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(context, UiStrings.s(R.string.ui_5cb892ec39), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun loadData() {
        if (staplesMode) {
            loadStaplesItems()
            return
        }
        when (currentTab) {
            TAB_CURRENT, TAB_RECENT, 2, 3, 4 -> loadFridgeItems()
            TAB_CONSUMED -> loadConsumedItems()
        }
    }

    private fun loadStaplesItems() {
        val revision = ++loadGeneration
        val kitchen = PreferenceManager.currentKitchenId
        loadJob?.cancel()
        if (kitchen == null) {
            _binding?.swipeRefresh?.isRefreshing = false
            return
        }
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val list = Ui.data(ApiClient.getService().staples(kitchen))
                if (revision != loadGeneration || kitchen != PreferenceManager.currentKitchenId) return@launch
                allStaples.clear()
                allStaples.addAll(list)
                renderStaplesList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isAdded) Ui.toast(requireContext(), e)
            } finally {
                if (revision == loadGeneration) _binding?.swipeRefresh?.isRefreshing = false
            }
        }
    }

    private fun isRecentPurchase(item: FridgeItem): Boolean {
        return runCatching {
            val date = item.purchaseDate?.take(10)?.let(java.time.LocalDate::parse)
            date != null && !date.isBefore(java.time.LocalDate.now().minusDays(7))
        }.getOrDefault(false)
    }

    private fun loadFridgeItems() {
        val revision = ++loadGeneration
        val kitchen = PreferenceManager.currentKitchenId
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = ApiClient.getService().getFridgeItems()
                if (revision != loadGeneration || kitchen != PreferenceManager.currentKitchenId) return@launch
                if (response.isSuccessful && response.body()?.code == 200) {
                    allItems.clear()
                    allItems.addAll(response.body()?.data ?: emptyList())
                    filterItemsByCategory()
                } else {
                    Toast.makeText(context, UiStrings.s(R.string.ui_866b795eae), Toast.LENGTH_SHORT).show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                context?.let { Ui.toast(it, e) }
            } finally {
                if (revision == loadGeneration) _binding?.swipeRefresh?.isRefreshing = false
            }
        }
    }

    private fun loadConsumedItems() {
        val revision = ++loadGeneration
        val kitchen = PreferenceManager.currentKitchenId
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = ApiClient.getService().getConsumedItems()
                if (revision != loadGeneration || kitchen != PreferenceManager.currentKitchenId) return@launch
                if (response.isSuccessful && response.body()?.code == 200) {
                    allItems.clear()
                    allItems.addAll(response.body()?.data ?: emptyList())
                    filterItemsByCategory()
                } else {
                    Toast.makeText(context, UiStrings.s(R.string.ui_866b795eae), Toast.LENGTH_SHORT).show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                context?.let { Ui.toast(it, e) }
            } finally {
                if (revision == loadGeneration) _binding?.swipeRefresh?.isRefreshing = false
            }
        }
    }

    private fun showItemActions(item: FridgeItem) {
        val consumed = item.status == FridgeItem.STATUS_CONSUMED
        val labels = listOf(
            if (consumed) UiStrings.s(R.string.ui_9dea8b88dd) else UiStrings.s(R.string.ui_4665781935),
            UiStrings.s(R.string.ui_ff62d758ff),
            UiStrings.s(R.string.ui_b2e3b9fa47),
            UiStrings.s(R.string.ui_a87bc7d464),
            getString(R.string.staple_from_stock)
        )
        Ui.chooseSheet(requireContext(), item.ingredient?.name ?: item.displayName.orEmpty(), labels) { picked ->
            when (picked.firstOrNull()) {
                0 -> changeStatus(item.id!!, if (consumed) "normal" else "consumed")
                1 -> navigateToRecipesByIngredient(item)
                2 -> changeStatus(item.id!!, "discarded")
                3 -> changeStatus(item.id!!, "deleted")
                4 -> startActivity(
                    Intent(requireContext(), StaplesActivity::class.java)
                        .putExtra("new", true)
                        .putExtra("name", item.displayName ?: item.ingredient?.name)
                        .putExtra("ingredient_id", item.ingredientId ?: 0L)
                        .putExtra("image", item.imageUrl)
                )
            }
        }
    }

    private fun markAsConsumed(itemId: Long) = changeStatus(itemId, "consumed")
    private fun deleteItem(itemId: Long) = changeStatus(itemId, "deleted")

    private fun changeStatus(itemId: Long, status: String, undo: Boolean = false) {
        val previous = allItems.find { it.id == itemId }?.status ?: "normal"
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                Ui.ok(ApiClient.getService().changeStockStatus(itemId, mapOf("status" to status)))
                loadData()
                if (!undo) {
                    com.google.android.material.snackbar.Snackbar.make(
                        binding.root,
                        when (status) {
                            "consumed" -> UiStrings.s(R.string.ui_339575cc1a)
                            "discarded" -> UiStrings.s(R.string.ui_14f66fc55d)
                            "deleted" -> UiStrings.s(R.string.ui_56c9087a99)
                            else -> UiStrings.s(R.string.ui_19277580db)
                        },
                        8000
                    ).setAction(UiStrings.s(R.string.ui_bd9fcf46b4)) {
                        changeStatus(itemId, if (previous == "consumed") "consumed" else "normal", true)
                    }.show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fridgeAdapter.notifyDataSetChanged()
                Ui.toast(requireContext(), e)
            }
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && initialized) loadData()
    }

    override fun performSearch(keyword: String) {
        externalQuery = keyword
        if (staplesMode) renderStaplesList() else filterItemsByCategory()
    }

    private fun showLoginPrompt() {
        binding.inventoryTopBar.visibility = View.GONE
        binding.fridgeCompartment.visibility = View.GONE
        Toast.makeText(context, UiStrings.s(R.string.ui_49eff504a4), Toast.LENGTH_LONG).show()
        com.familyrecipes.android.util.AuthUtil.navigateToProfile(requireContext())
    }

    override fun onResume() {
        super.onResume()
        if (com.familyrecipes.android.util.AuthUtil.isLoggedIn()) {
            if (!initialized) {
                binding.inventoryTopBar.visibility = View.VISIBLE
                binding.fridgeCompartment.visibility = View.VISIBLE
                initAuthenticatedUi()
                loadCategories()
            } else {
                refreshTopBarAndModeVisuals()
            }
            loadData()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        initialized = false
        _binding = null
    }
}
