package com.familyrecipes.android.ui.fridge

import com.familyrecipes.android.ui.design.UiStrings
import android.app.Activity
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.widget.doAfterTextChanged
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.familyrecipes.android.data.model.FridgeItem
import com.familyrecipes.android.data.model.InventoryCategory
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.databinding.FragmentFridgeBinding
import com.familyrecipes.android.ui.SearchableFragment
import com.familyrecipes.android.ui.adapter.FridgeAdapter
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.R

import kotlinx.coroutines.launch

/**
 * 冰箱管理Fragment
 */
class FridgeFragment : Fragment(), SearchableFragment {

    private var loadJob: kotlinx.coroutines.Job? = null
    private var loadGeneration=0
    private var _binding: FragmentFridgeBinding? = null
    private val binding get() = _binding!!
    
    private lateinit var fridgeAdapter: FridgeAdapter
    private val items = mutableListOf<FridgeItem>()
    private val allItems = mutableListOf<FridgeItem>() // 保存所有数据用于筛选
    private val categories = mutableListOf<InventoryCategory>()
    
    private var currentTab = TAB_CURRENT  // 默认不限，需要时可切到快过期或最近购买
    private var selectedCategoryId: Long? = null // 当前选中的分类ID
    private var externalQuery: String = "" // 来自顶部搜索栏的查询
    private var selecting = false
    private val selectedIds = linkedSetOf<Long>()
    private lateinit var selectionBar: LinearLayout
    private lateinit var selectionCount: TextView
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    
    companion object {
        private const val TAB_CURRENT = 0    // 当前库存
        private const val TAB_CONSUMED = 1   // 消耗历史
        private const val TAB_RECENT = 5     // 最近 7 天购买
    }
    
    // 添加食材结果监听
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
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("inventory_query", externalQuery)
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
        binding.cardStaples.setOnClickListener { startActivity(Intent(requireContext(),StaplesActivity::class.java)) }

        
        // 检查登录状态
        if (!com.familyrecipes.android.util.AuthUtil.isLoggedIn()) {
            showLoginPrompt()
            return
        }
        
        setupCategoryFilter()
        setupRecyclerView()
        setupStatusFilter()
        setupSelection()
        setupListeners()
        loadCategories()
        loadData()
    }

    /**
     * 设置分类侧边栏
     */
    private fun setupCategoryFilter() {
        binding.btnCategories.setOnClickListener {
            val choices=categories.flatMap{listOf(it)+it.children.orEmpty()}
            val labels=listOf(UiStrings.s(com.familyrecipes.android.R.string.ui_1a75030502))+choices.map{"${it.icon.orEmpty()} ${it.name}".trim()}
            val checked=choices.indexOfFirst{it.id==selectedCategoryId}+1
            Ui.chooseSheet(requireContext(), UiStrings.s(com.familyrecipes.android.R.string.ui_5fcb1e4d94), labels,
                checked=setOf(checked.coerceAtLeast(0)), multi=false) { picked ->
                val index=picked.firstOrNull() ?: 0
                val selected=choices.getOrNull(index-1)
                selectedCategoryId=selected?.id
                binding.btnCategories.setValue(selected?.name?:getString(R.string.ui_1a75030502))
                filterItemsByCategory()
            }
        }
        binding.btnCategories.setLabel(getString(R.string.inventory_category_filter))
        binding.btnCategories.setValue(categories.flatMap{listOf(it)+it.children.orEmpty()}.find{it.id==selectedCategoryId}?.name ?: getString(R.string.ui_1a75030502))
    }

    /**
     * 由外部（MainActivity 顶部搜索栏）调用，设置搜索关键词并过滤
     */
    fun filterByQuery(query: String) {
        externalQuery = query
        if (::fridgeAdapter.isInitialized) filterItemsByCategory()
    }

    /**
     * 返回当前搜索关键词，供 MainActivity 恢复搜索框文本
     */
    fun externalQueryText(): String = externalQuery

    /**
     * 加载分类数据
     */
    private fun loadCategories() {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = ApiClient.getService().getCategoryTree()
                
                if (response.isSuccessful && response.body()?.code == 200) {
                    val categoryList = response.body()?.data ?: emptyList()
                    categories.clear()
                    categories.addAll(categoryList)
                    binding.btnCategories.setValue(categoryList.flatMap{listOf(it)+it.children.orEmpty()}.find{it.id==selectedCategoryId}?.name ?: getString(R.string.ui_1a75030502))
                    filterItemsByCategory()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("FridgeFragment", UiStrings.s(com.familyrecipes.android.R.string.ui_87b0ac09f2), e)
            }
        }
    }

    /**
     * 根据分类筛选库存
     */
    private fun filterItemsByCategory() {
        items.clear()
        val query = externalQuery
        val searched = allItems.filter { when(currentTab){TAB_RECENT-> isRecentPurchase(it);2->it.status==FridgeItem.STATUS_EXPIRING;3->it.status==FridgeItem.STATUS_EXPIRED;4->it.status!=FridgeItem.STATUS_EXPIRING && it.status!=FridgeItem.STATUS_EXPIRED;else->true} }.filter { query.isEmpty() || it.displayName?.contains(query, ignoreCase=true) == true || it.storageLocation?.contains(query, ignoreCase=true) == true || it.originalContent?.values?.any{value->value.contains(query,ignoreCase=true)}==true || it.ingredient?.name?.contains(query, ignoreCase=true) == true || it.ingredient?.aliases?.contains(query, ignoreCase=true) == true || it.categoryOverrideName?.contains(query, ignoreCase=true) == true }
        val ids = selectedCategoryId?.let { com.familyrecipes.android.util.InventoryCategories.descendants(it, categories) }
        items.addAll(searched.filter { ids == null || (it.categoryOverrideId ?: it.ingredient?.categoryId) in ids })
        if(selecting) selectedIds.retainAll(items.mapNotNull{it.id}.toSet())
        binding.tvInventoryEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        binding.tvInventoryEmpty.text = if (query.isNotEmpty()) UiStrings.s(com.familyrecipes.android.R.string.ui_4a04af28b2)
            else UiStrings.s(com.familyrecipes.android.R.string.ui_9762b17785)

        fridgeAdapter.notifyDataSetChanged()
        if(selecting) refreshSelection()
        
        // 更新适配器选中状态

    }

    private fun setupRecyclerView() {
        fridgeAdapter = FridgeAdapter(items, 
            onConsumeClick = { item ->
                markAsConsumed(item.id!!)
            },
            onDeleteClick = { item ->
                deleteItem(item.id!!)
            },
            onItemClick = { item ->
                // 点击食材，跳转到相关菜谱列表
                navigateToRecipesByIngredient(item)
            },
            onManage = { showItemActions(it) },
            onToggleSelect = { if (selecting) toggleItem(it) else enterSelection(it) }
        )
        
        binding.recyclerView.apply {
            layoutManager = LinearLayoutManager(context)
            adapter = fridgeAdapter
        }
        
        // 设置滑动手势
        setupSwipeGesture()
    }
    
    private fun setupSwipeGesture() {
        val itemTouchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            0,
            ItemTouchHelper.RIGHT
        ) {
            override fun getMovementFlags(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ): Int {
                if (selecting) return makeMovementFlags(0, 0)
                // 根据当前tab决定允许的滑动方向
                val swipeFlags = if (currentTab == TAB_CONSUMED) {
                    // 消耗历史：只允许左滑删除
                    0
                } else {
                    // 当前库存：允许左滑删除和右滑消耗
                    ItemTouchHelper.RIGHT
                }
                return makeMovementFlags(0, swipeFlags)
            }
            
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean = false

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val position = viewHolder.adapterPosition
                val item = items.getOrNull(position) ?: return
                
                when (direction) {
                    ItemTouchHelper.LEFT -> {
                        // 左滑删除
                        deleteItem(item.id!!)
                    }
                    ItemTouchHelper.RIGHT -> {
                        // 右滑标记为已消耗（仅在当前库存tab可用）
                        if (currentTab != TAB_CONSUMED) {
                            markAsConsumed(item.id!!)
                        }
                    }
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
                
                // 只在当前库存tab显示右滑"已吃完"提示
                if (dX > 0 && currentTab != TAB_CONSUMED) {
                    // 右滑 - 已消耗（绿色背景）
                    paint.color = Color.parseColor("#4CAF50")
                    val background = RectF(
                        itemView.left.toFloat(),
                        itemView.top.toFloat(),
                        itemView.left + dX,
                        itemView.bottom.toFloat()
                    )
                    c.drawRect(background, paint)
                    
                    // 绘制文字
                    paint.color = Color.WHITE
                    paint.textSize = 48f
                    paint.textAlign = Paint.Align.LEFT
                    c.drawText(
                        UiStrings.s(com.familyrecipes.android.R.string.ui_d813eea6b6),
                        itemView.left + 40f,
                        itemView.top + (itemView.height / 2f) + 15f,
                        paint
                    )
                } else if (dX < 0) {
                    // 左滑 - 删除（红色背景）
                    paint.color = Color.parseColor("#F44336")
                    val background = RectF(
                        itemView.right + dX,
                        itemView.top.toFloat(),
                        itemView.right.toFloat(),
                        itemView.bottom.toFloat()
                    )
                    c.drawRect(background, paint)
                    
                    // 绘制文字
                    paint.color = Color.WHITE
                    paint.textSize = 48f
                    paint.textAlign = Paint.Align.RIGHT
                    c.drawText(
                        UiStrings.s(com.familyrecipes.android.R.string.ui_2f4aaddde3),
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
    
    private fun setupStatusFilter() {
        val choices=listOf(
            TAB_CURRENT to R.string.filter_any,
            2 to R.string.ui_ac148b4c87,
            TAB_RECENT to R.string.inventory_recent,
            4 to R.string.inventory_status_fresh,
            3 to R.string.ui_4d5ccd0118,
            TAB_CONSUMED to R.string.ui_d813eea6b6)
        binding.btnStatus.setLabel(getString(R.string.inventory_expiry_filter))
        binding.btnStatus.setValue(getString(choices.first{it.first==currentTab}.second))
        binding.btnStatus.setOnClickListener {
            val selected=choices.indexOfFirst{it.first==currentTab}.coerceAtLeast(0)
            Ui.chooseSheet(requireContext(), getString(R.string.inventory_expiry_filter), choices.map{getString(it.second)},
                checked=setOf(selected), multi=false) { picked ->
                val (id,label)=choices[picked.firstOrNull() ?: selected]
                val previous=currentTab
                currentTab=id
                binding.btnStatus.setValue(getString(label))
                if((previous==TAB_CONSUMED)!=(currentTab==TAB_CONSUMED)) {
                    allItems.clear();filterItemsByCategory();loadData()
                } else filterItemsByCategory()
            }
        }
    }

    private fun setupSelection() {
        selectionBar = Ui.row(requireContext()).apply {
            visibility = View.GONE
            setPadding(0, dp(2), 0, dp(4))
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val close = androidx.appcompat.widget.AppCompatImageButton(requireContext()).apply {
            setImageResource(R.drawable.ic_close)
            imageTintList = android.content.res.ColorStateList.valueOf(Ui.muted)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            contentDescription = UiStrings.s(R.string.batch_cancel)
            setOnClickListener { exitSelection() }
        }
        selectionBar.addView(close, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(2) })
        selectionCount = Ui.text(requireContext(), "", 13f, true).apply { setPadding(0, 0, dp(8), 0) }
        selectionBar.addView(selectionCount, LinearLayout.LayoutParams(0, -2, 1f))
        selectionBar.addView(Ui.pillButton(requireContext(), UiStrings.s(R.string.batch_select_all)) { toggleSelectAll() },
            LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
        selectionBar.addView(Ui.pillButton(requireContext(), UiStrings.s(R.string.batch_mark_consumed)) { batchChange("consumed") },
            LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
        selectionBar.addView(Ui.pillButton(requireContext(), UiStrings.s(R.string.batch_delete)) { confirmBatchDelete() }.apply {
            setTextColor(android.graphics.Color.rgb(179, 38, 30))
        })
        binding.root.addView(selectionBar, 2, LinearLayout.LayoutParams(-1, -2))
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
        if (selectedIds.isEmpty()) { Toast.makeText(requireContext(), R.string.batch_nothing_selected, Toast.LENGTH_SHORT).show(); return }
        androidx.appcompat.app.AlertDialog.Builder(requireContext())
            .setMessage(getString(R.string.batch_delete_confirm, selectedIds.size))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> batchChange("deleted") }
            .show()
    }

    private fun batchChange(status: String) {
        if (selectedIds.isEmpty()) { Toast.makeText(requireContext(), R.string.batch_nothing_selected, Toast.LENGTH_SHORT).show(); return }
        val ids = selectedIds.toList()
        viewLifecycleOwner.lifecycleScope.launch {
            var ok = 0; var fail = 0
            ids.forEach { id ->
                runCatching { Ui.ok(ApiClient.getService().changeStockStatus(id, mapOf("status" to status))) }
                    .onSuccess { ok++ }.onFailure { fail++ }
            }
            selecting = false; selectedIds.clear()
            loadData()
            refreshSelection()
            val count = if (fail == 0) ok else fail
            Toast.makeText(requireContext(), getString(if (fail == 0) R.string.batch_done_count else R.string.batch_failed_count, count), Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupListeners() {
        binding.swipeRefresh.setOnRefreshListener {
            loadData()
        }
    }
    
    /**
     * 点击食材，查看相关菜谱
     * 即使食材ID不存在或没有关联菜谱，也应优雅处理
     */
    private fun navigateToRecipesByIngredient(selectedItem: FridgeItem) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val account=com.familyrecipes.android.data.local.LocalStore.account
                val dao=com.familyrecipes.android.data.local.LocalStore.instance.records()
                val response=if(selectedItem.status==FridgeItem.STATUS_CONSUMED)ApiClient.getAccountService(account).getConsumedItems(selectedItem.kitchenId,original=true) else ApiClient.getAccountService(account).getFridgeItems(selectedItem.kitchenId,original=true)
                val item = com.familyrecipes.android.ui.design.Ui.data(response).find { it.id == selectedItem.id } ?: return@launch
                val key="stock:${item.id}"
                val draft=dao.get(account,"draft",key)?.let { com.google.gson.Gson().fromJson(it,FridgeItem::class.java) } ?: item
                val kitchen=ApiClient.getService().getKitchens().body()?.data?.find { it.id==item.kitchenId } ?: return@launch
                val members=ApiClient.getService().getGroupDetail(requireNotNull(kitchen.groupId)).body()?.data?.members.orEmpty()
                val sheet = com.google.android.material.bottomsheet.BottomSheetDialog(requireContext())
                val root = android.widget.LinearLayout(requireContext()).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                    setPadding(dp(18), dp(10), dp(18), dp(18))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = dp(24).toFloat()
                        setColor(Ui.surface)
                        setStroke(dp(1), Ui.outline)
                    }
                }
                root.addView(View(requireContext()).apply {
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(Ui.outlineSoft); cornerRadius = dp(2).toFloat()
                    }
                }, android.widget.LinearLayout.LayoutParams(dp(38), dp(4)).apply {
                    gravity = android.view.Gravity.CENTER_HORIZONTAL
                    bottomMargin = dp(14)
                })
                root.addView(Ui.text(requireContext(), UiStrings.f(
                    com.familyrecipes.android.R.string.fridge_edit_title,
                    item.ingredient?.name ?: UiStrings.s(com.familyrecipes.android.R.string.ui_0eac8802de)
                ), 20f, true).apply { setPadding(0, 0, 0, dp(2)) })


                val form = android.widget.LinearLayout(requireContext()).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                    setPadding(0, dp(2), 0, dp(2))
                }
                fun label(value:String)=Ui.text(requireContext(),value,12f).apply{
                    setTextColor(Ui.muted);setPadding(0,0,0,0)
                }
                val amount = Ui.field(requireContext(), "", draft.amount.orEmpty())
                val expiry = Ui.field(requireContext(), "YYYY-MM-DD", draft.expiryDate.orEmpty())
                val location = Ui.field(requireContext(), "", draft.storageLocation.orEmpty())
                form.addView(label(UiStrings.s(com.familyrecipes.android.R.string.ui_0bf60b32f9)))
                form.addView(amount)
                form.addView(label(UiStrings.s(com.familyrecipes.android.R.string.ui_507692eb1b)))
                form.addView(expiry)
                form.addView(label(UiStrings.s(com.familyrecipes.android.R.string.ui_bea7aa0b1b)))
                form.addView(location)

                var ownerIndex=(members.indexOfFirst { it.userId==draft.ownerUserId }+1).coerceAtLeast(0)
                form.addView(label(UiStrings.s(com.familyrecipes.android.R.string.menu_reserved)))
                val owner=Ui.select(requireContext(),
                    listOf(UiStrings.s(com.familyrecipes.android.R.string.ui_e0d982c2fd))+members.map {
                        it.user?.username ?: it.userId.toString()
                    }, ownerIndex) { ownerIndex=it }
                form.addView(owner)

                val categoriesResponse = ApiClient.getService().getAllCategories()
                check(categoriesResponse.isSuccessful && categoriesResponse.body()?.code == 200)
                val choices = categoriesResponse.body()?.data.orEmpty()
                form.addView(label(UiStrings.s(com.familyrecipes.android.R.string.inventory_category_filter)))
                var categoryIndex=(choices.indexOfFirst { it.id == draft.categoryOverrideId } + 1).coerceAtLeast(0)
                val classification = Ui.select(requireContext(),
                    listOf(UiStrings.f(com.familyrecipes.android.R.string.fridge_follow_catalog, item.ingredient?.category.orEmpty())) + choices.map { "${it.icon.orEmpty()} ${it.name}".trim() },
                    categoryIndex) { categoryIndex=it }
                form.addView(classification)
                val notes=Ui.field(requireContext(), "", draft.notes.orEmpty(), multi=true).apply {
                    minLines=3; maxLines=4; setPadding(dp(14), dp(12), dp(14), dp(12))
                }
                form.addView(label(UiStrings.s(com.familyrecipes.android.R.string.ui_2432b57515)))
                form.addView(notes)

                fun value()=item.copy(amount=amount.text.toString(),expiryDate=expiry.text.toString().trim().ifBlank{null},
                    categoryOverrideId=choices.getOrNull(categoryIndex-1)?.id,
                    storageLocation=location.text.toString(),notes=notes.text.toString(),
                    ownerUserId=if(ownerIndex==0)null else members.getOrNull(ownerIndex-1)?.userId)
                fun saveDraft()=com.familyrecipes.android.data.local.DraftWrites.put(account,key,com.google.gson.Gson().toJson(value()))
                listOf(amount,expiry,location,notes).forEach { it.doAfterTextChanged { saveDraft() } }
                owner.onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent:android.widget.AdapterView<*>?,view:View?,position:Int,id:Long) { ownerIndex=position;saveDraft() }
                    override fun onNothingSelected(parent:android.widget.AdapterView<*>?) { }
                }
                classification.onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent:android.widget.AdapterView<*>?,view:View?,position:Int,id:Long) { categoryIndex=position;saveDraft() }
                    override fun onNothingSelected(parent:android.widget.AdapterView<*>?) { }
                }

                val scroll=android.widget.ScrollView(requireContext()).apply {
                    isFillViewport=false
                    addView(form)
                }
                root.addView(scroll, android.widget.LinearLayout.LayoutParams(-1, dp(430)))
                val footer=Ui.row(requireContext()).apply { setPadding(0, dp(10), 0, 0) }
                val cancel=Ui.button(requireContext(), UiStrings.s(com.familyrecipes.android.R.string.ui_625fb26b4b)) { sheet.dismiss() }
                val save=Ui.button(requireContext(), UiStrings.s(com.familyrecipes.android.R.string.ui_be5fbbe34c), true) {}
                footer.addView(cancel, android.widget.LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd=dp(5) })
                footer.addView(save, android.widget.LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart=dp(5) })
                root.addView(footer, android.widget.LinearLayout.LayoutParams(-1, -2))

                save.setOnClickListener {
                    viewLifecycleOwner.lifecycleScope.launch {
                        try {
                            if(account!=com.familyrecipes.android.data.local.LocalStore.account)return@launch
                            val value=value()
                            if(value.expiryDate!=null)java.time.LocalDate.parse(value.expiryDate)
                            save.isEnabled=false
                            val response=ApiClient.getAccountService(account).updateFridgeItem(item.id!!,value)
                            com.familyrecipes.android.ui.design.Ui.data(response)
                            com.familyrecipes.android.data.local.DraftWrites.clear(account,key)
                            sheet.dismiss();loadData()
                        } catch(e:kotlinx.coroutines.CancellationException) { throw e }
                          catch(e:java.time.DateTimeException) { expiry.error=UiStrings.s(com.familyrecipes.android.R.string.ui_add39f45f2) }
                          catch(e:Exception) {com.familyrecipes.android.ui.design.Ui.toast(requireContext(),e)}
                          finally {if(sheet.isShowing)save.isEnabled=true}
                    }
                }
                sheet.setContentView(root)
                sheet.show()
                sheet.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
            } catch(e:kotlinx.coroutines.CancellationException) { throw e }
              catch(_:Exception) { Toast.makeText(context,UiStrings.s(com.familyrecipes.android.R.string.ui_5cb892ec39),Toast.LENGTH_SHORT).show() }
        }
    }

    private fun loadData() {
        when (currentTab) {
            TAB_CURRENT, TAB_RECENT, 2, 3, 4 -> loadFridgeItems()
            TAB_CONSUMED -> loadConsumedItems()
        }
    }

    /** 最近买的：只保留最近 7 天录入/购买的食材，和临期状态无关。 */
    private fun isRecentPurchase(item: FridgeItem): Boolean {
        return runCatching {
            val date = item.purchaseDate?.take(10)?.let(java.time.LocalDate::parse)
            date != null && !date.isBefore(java.time.LocalDate.now().minusDays(7))
        }.getOrDefault(false)
    }

    private fun loadFridgeItems() {
        val revision=++loadGeneration
        val kitchen=com.familyrecipes.android.data.local.PreferenceManager.currentKitchenId
        loadJob?.cancel()
        loadJob=viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = ApiClient.getService().getFridgeItems()
                
                if(revision!=loadGeneration || kitchen!=com.familyrecipes.android.data.local.PreferenceManager.currentKitchenId)return@launch
                if (response.isSuccessful && response.body()?.code == 200) {
                    allItems.clear()
                    allItems.addAll(response.body()?.data ?: emptyList())
                    
                    // 应用分类筛选
                    filterItemsByCategory()
                } else {
                    Toast.makeText(context, UiStrings.s(com.familyrecipes.android.R.string.ui_866b795eae), Toast.LENGTH_SHORT).show()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, UiStrings.f(com.familyrecipes.android.R.string.network_error_value, e.message), Toast.LENGTH_SHORT).show()
            } finally {
                if(revision==loadGeneration) _binding?.swipeRefresh?.isRefreshing = false
            }
        }
    }
    
    private fun loadConsumedItems() {
        val revision=++loadGeneration
        val kitchen=com.familyrecipes.android.data.local.PreferenceManager.currentKitchenId
        loadJob?.cancel()
        loadJob=viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = ApiClient.getService().getConsumedItems()
                
                if(revision!=loadGeneration || kitchen!=com.familyrecipes.android.data.local.PreferenceManager.currentKitchenId)return@launch
                if (response.isSuccessful && response.body()?.code == 200) {
                    allItems.clear()
                    allItems.addAll(response.body()?.data ?: emptyList())
                    
                    // 应用分类筛选
                    filterItemsByCategory()
                } else {
                    Toast.makeText(context, UiStrings.s(com.familyrecipes.android.R.string.ui_866b795eae), Toast.LENGTH_SHORT).show()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, UiStrings.f(com.familyrecipes.android.R.string.network_error_value, e.message), Toast.LENGTH_SHORT).show()
            } finally {
                if(revision==loadGeneration) _binding?.swipeRefresh?.isRefreshing = false
            }
        }
    }

    private fun checkExpiringItems() {
        val expiringCount = allItems.count { it.status == FridgeItem.STATUS_EXPIRING }
        val expiredCount = allItems.count { it.status == FridgeItem.STATUS_EXPIRED }
        
        if (expiringCount > 0 || expiredCount > 0) {
            val message = buildString {
                if (expiredCount > 0) append(UiStrings.f(com.familyrecipes.android.R.string.fridge_expired_count, expiredCount)+"\n")
                if (expiringCount > 0) append(UiStrings.f(com.familyrecipes.android.R.string.fridge_expiring_count, expiringCount))
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun showItemActions(item:FridgeItem) {
        val consumed=item.status==FridgeItem.STATUS_CONSUMED
        val labels=listOf(if(consumed)UiStrings.s(com.familyrecipes.android.R.string.ui_9dea8b88dd) else UiStrings.s(com.familyrecipes.android.R.string.ui_4665781935),UiStrings.s(com.familyrecipes.android.R.string.ui_ff62d758ff),UiStrings.s(com.familyrecipes.android.R.string.ui_b2e3b9fa47),UiStrings.s(com.familyrecipes.android.R.string.ui_a87bc7d464),getString(com.familyrecipes.android.R.string.staple_from_stock))
        Ui.chooseSheet(requireContext(),item.ingredient?.name ?: item.displayName.orEmpty(),labels){picked->
            when(picked.firstOrNull()){0->changeStatus(item.id!!,if(consumed)"normal" else "consumed");1->navigateToRecipesByIngredient(item);2->changeStatus(item.id!!,"discarded");3->changeStatus(item.id!!,"deleted");4->startActivity(Intent(requireContext(),StaplesActivity::class.java).putExtra("new",true).putExtra("name",item.displayName?:item.ingredient?.name).putExtra("ingredient_id",item.ingredientId?:0L).putExtra("image",item.imageUrl))}
        }
    }
    private fun markAsConsumed(itemId:Long)=changeStatus(itemId,"consumed")
    private fun deleteItem(itemId:Long)=changeStatus(itemId,"deleted")
    private fun changeStatus(itemId:Long,status:String,undo:Boolean=false){
        val previous=allItems.find{it.id==itemId}?.status?:"normal"
        viewLifecycleOwner.lifecycleScope.launch{try{
            com.familyrecipes.android.ui.design.Ui.ok(ApiClient.getService().changeStockStatus(itemId,mapOf("status" to status)))
            loadData()
            if(!undo)com.google.android.material.snackbar.Snackbar.make(binding.root,when(status){"consumed"->UiStrings.s(com.familyrecipes.android.R.string.ui_339575cc1a);"discarded"->UiStrings.s(com.familyrecipes.android.R.string.ui_14f66fc55d);"deleted"->UiStrings.s(com.familyrecipes.android.R.string.ui_56c9087a99);else->UiStrings.s(com.familyrecipes.android.R.string.ui_19277580db)},8000)
                .setAction(UiStrings.s(com.familyrecipes.android.R.string.ui_bd9fcf46b4)){changeStatus(itemId,if(previous=="consumed")"consumed" else "normal",true)}.show()
        }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){fridgeAdapter.notifyDataSetChanged();com.familyrecipes.android.ui.design.Ui.toast(requireContext(),e)}}
    }
    override fun onHiddenChanged(hidden:Boolean){super.onHiddenChanged(hidden);if(!hidden && ::fridgeAdapter.isInitialized)loadData()}

    override fun performSearch(keyword: String) {
        // 库存页面：只搜索用户自己的库存（本地过滤）
        externalQuery = keyword
        filterItemsByCategory()
    }
    
    /**
     * 显示登录提示
     */
    private fun showLoginPrompt() {
        // 隐藏主要内容
        binding.recyclerView.visibility = View.GONE
        binding.swipeRefresh.visibility = View.GONE
        binding.inventoryFilters.visibility = View.GONE
        
        // 显示提示信息（可以用一个TextView或者空状态视图）
        android.widget.Toast.makeText(context, UiStrings.s(com.familyrecipes.android.R.string.ui_49eff504a4), android.widget.Toast.LENGTH_LONG).show()
        
        // 自动跳转到"我的"页面
        com.familyrecipes.android.util.AuthUtil.navigateToProfile(requireContext())
    }
    
    override fun onResume() {
        super.onResume()
        // 每次回到此页面时检查登录状态
        if (com.familyrecipes.android.util.AuthUtil.isLoggedIn()) {
            // 如果已登录但界面还未初始化，则初始化
            if (binding.recyclerView.visibility == View.GONE) {
                binding.recyclerView.visibility = View.VISIBLE
                binding.swipeRefresh.visibility = View.VISIBLE
                binding.inventoryFilters.visibility = View.VISIBLE
                
                setupCategoryFilter()
                setupRecyclerView()
                setupStatusFilter()
                setupListeners()
                loadCategories()
            }
            // 无论是否初始化过，都刷新数据（从添加库存页面返回时需要）
            loadData()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

