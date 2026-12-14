package com.familyrecipes.android.ui.recipe

import com.familyrecipes.android.ui.design.UiStrings
import android.app.Activity
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.data.local.*
import com.familyrecipes.android.data.model.*
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.SearchableFragment
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.google.gson.Gson
import kotlinx.coroutines.*

class RecipeListFragment : Fragment(), SearchableFragment {
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var search: EditText
        private set
    private var sources = ""
    private var scene = ""
    private var smartStripRow: LinearLayout? = null
    private var times = ""
    private var stocks = ""
    private lateinit var refresh: androidx.swiperefreshlayout.widget.SwipeRefreshLayout
    private lateinit var scroll: ScrollView
    private lateinit var more: TextView
    private var loadedParams: BrowserParams? = null
    private lateinit var confirm: Button
    private var scope = "discovery"
    private var origin = "all"
    private var taste = ""
    private var minutes: Int? = null
    private var missing: Int? = null
    private var known = false
    private var keyword = ""
    private val likedUserIds = linkedSetOf<Long>()
    private var likeMatchMode = "any" // "any" (并集/任一爱吃) | "all" (交集/共同爱吃)
    private var likeMembers: List<GroupLikeMember> = emptyList()
    private var memberBar: LinearLayout? = null
    private var sessionBar: LinearLayout? = null
    private var seed = "0"
    private var page = 1
    private var total = 0L
    private var job: Job? = null
    private var generation = 0
    private var scrollPosition = 0
    private var loadedContext: String? = null
    private var selecting = false
    private val selectedRecipes = linkedSetOf<Long>()
    private lateinit var selectionBar: LinearLayout
    private lateinit var selectionCount: TextView
    private var viewMode: String = "grid"
    private lateinit var totalLabel: TextView
    private val viewModeButtons = mutableMapOf<String, TextView>()
    private val contextKey get() = "${LocalStore.account}:${PreferenceManager.currentKitchenId}:${ApiClient.contentLanguage()}"
    private val detail = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        val deletedId=result.data?.getLongExtra("deleted_recipe_id",0L) ?: 0L
        if(result.resultCode == Activity.RESULT_OK && deletedId>0L) {
            rows.removeAll{it.id==deletedId}
            if(::list.isInitialized)draw()
            return@registerForActivityResult
        }
        if(result.resultCode == Activity.RESULT_OK) {
            val updated=runCatching {Gson().fromJson(result.data?.getStringExtra("updated_recipe"),Recipe::class.java)}.getOrNull()
            if(updated!=null) {
                val index=rows.indexOfFirst{it.id==updated.id}
                if(index>=0){
                    rows[index]=updated
                    if(sources.isNotEmpty())load()
                    if(::list.isInitialized)draw()
                }
            }
        }
    }

    private data class BrowserParams(
        val scope: String,
        val origin: String,
        val keyword: String,
        val taste: String,
        val minutes: Int?,
        val missing: Int?,
        val known: Boolean,
        val seed: String,
        val sources: String? = null,
        val times: String? = null,
        val stocks: String? = null,
        val likedByUserId: Long? = null,
        val scene: String? = null,
        val likedByUserIds: String? = null,
        val likeMatchMode: String? = null
    )

    private data class BrowserCache(
        val params: BrowserParams,
        val rows: List<Recipe>,
        val total: Long,
        val page: Int
    )

    private fun likedUserIdsCsv(): String = likedUserIds.joinToString(",")

    private fun params() =
        BrowserParams(
            scope,
            origin,
            keyword,
            taste,
            minutes,
            missing,
            known,
            seed,
            sources,
            times,
            stocks,
            likedUserIds.singleOrNull(),
            scene,
            likedUserIdsCsv(),
            likeMatchMode
        )

    private val cacheKey
        get() = "${PreferenceManager.currentKitchenId}:${if(picking)"picker" else "main"}:${ApiClient.contentLanguage()}"

    private var cacheReady = false
    private val rows = mutableListOf<Recipe>()
    private val picked = linkedMapOf<Long, MealDish>()
    private val picking
        get() = arguments?.getBoolean("picker") == true
    private val pickSingle
        get() = arguments?.getBoolean("pick_one") == true

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        viewMode = if (picking) (state?.getString("picker_view_mode") ?: "list") else PreferenceManager.recipeViewMode
        scope = state?.getString("scope") ?: arguments?.getString("scope") ?: "discovery"
        origin = state?.getString("origin") ?: arguments?.getString("origin") ?: "all"
        known = state?.getBoolean("known") ?: arguments?.getBoolean("known") ?: false
        keyword = state?.getString("query") ?: arguments?.getString("query").orEmpty()
        taste = state?.getString("taste").orEmpty()
        minutes = state?.getInt("minutes")?.takeIf { it > 0 || it == -60 }
        missing = state?.getInt("missing", -999)?.takeIf { it >= -1 }
        times=state?.getString("times") ?: minutes?.toString().orEmpty()
        stocks=state?.getString("stocks") ?: missing?.toString().orEmpty()
        seed = state?.getString("seed") ?: "0"
        scene = state?.getString("scene").orEmpty()
        likeMatchMode = if (state?.getString("like_match_mode") == "all") "all" else "any"
        likedUserIds.clear()
        state?.getString("liked_user_ids")?.split(",")?.mapNotNull { it.trim().toLongOrNull() }?.filter { it > 0L }?.let {
            likedUserIds.addAll(it)
        }
        state?.getLong("liked_by_user_id", 0L)?.takeIf { it > 0L }?.let { likedUserIds.add(it) }
        scrollPosition=state?.getInt("scroll_y") ?: 0
        sources=state?.getString("sources") ?: arguments?.getString("sources") ?: RecipeSources.fromLegacy(scope,origin,known)
        if (state == null && arguments == null) {
            val raw =
                requireContext()
                    .getSharedPreferences("recipe-browser", 0)
                    .getString(LocalStore.account + cacheKey, null)
            runCatching { Gson().fromJson(raw, BrowserParams::class.java) }
                .getOrNull()
                ?.let { p ->
                    scope = p.scope
                    origin = p.origin
                    sources=p.sources ?: RecipeSources.fromLegacy(p.scope,p.origin,p.known)
                    keyword = p.keyword
                    scene = p.scene.orEmpty()
                    likeMatchMode = if (p.likeMatchMode == "all") "all" else "any"
                    p.likedByUserIds?.split(",")?.mapNotNull { it.trim().toLongOrNull() }?.filter { it > 0L }?.let {
                        likedUserIds.addAll(it)
                    }
                    p.likedByUserId?.takeIf { it > 0L }?.let { likedUserIds.add(it) }
                    known = p.known
                    seed = p.seed
                }
        }
        // 清理旧版残留的口味/死板耗时/死板库存筛选项，避免无入口隐藏过滤导致漏菜
        taste = ""; times = ""; stocks = ""
        scope="discovery";origin="all";known=false;minutes=null;missing=null
        state?.getString("picked")?.let {
            Gson().fromJson(it, Array<MealDish>::class.java).forEach { d ->
                d.recipeId?.let { id -> picked[id] = d }
            }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("times",times)
        out.putString("stocks",stocks)
        out.putString("sources",sources)
        out.putString("scene", scene)
        out.putString("liked_user_ids", likedUserIdsCsv())
        out.putString("like_match_mode", likeMatchMode)
        out.putString("scope", scope)
        out.putString("origin", origin)
        out.putString("query", keyword)
        if (picking) out.putString("picker_view_mode", viewMode)
        out.putString("taste", taste)
        out.putInt("minutes", minutes ?: 0)
        out.putInt("missing", missing ?: -999)
        out.putBoolean("known", known)
        out.putString("seed", seed)
        out.putString("picked", Gson().toJson(picked.values))
        out.putInt("scroll_y",if(::scroll.isInitialized)scroll.scrollY else scrollPosition)
    }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        val ctx = requireContext()
        val root = Ui.box(ctx,8)
        search = Ui.field(ctx, UiStrings.s(com.familyrecipes.android.R.string.ui_5981cc43fb), keyword)
        search.filters=arrayOf(android.text.InputFilter.LengthFilter(100))
        if(activity !is com.familyrecipes.android.ui.MainActivity)root.addView(search)

        // 单行紧凑智能场景与来源胶囊条（砍掉低频鸡肋的四宫格双行大框与独立成员行，省出大片首屏空间）
        val stripScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        val stripRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        smartStripRow = stripRow
        stripScroll.addView(stripRow)
        root.addView(stripScroll, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(6) })
        renderSmartFilterStrip()

        val sessionBarView = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(ctx.dp(12), ctx.dp(9), ctx.dp(12), ctx.dp(9))
            background = GradientDrawable().apply {
                cornerRadius = ctx.dp(16).toFloat()
                setColor(Ui.pale)
                setStroke(ctx.dp(1), Ui.outlineSoft)
            }
            setOnClickListener {
                startActivity(Intent(ctx, CookingModeActivity::class.java))
            }
        }
        sessionBar = sessionBarView
        root.addView(sessionBarView, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(8) })
        status = Ui.text(ctx, UiStrings.s(com.familyrecipes.android.R.string.ui_37dc7bfce2), 13f).apply { setPadding(0,ctx.dp(2),0,ctx.dp(2)) }
        status.visibility=View.GONE
        totalLabel = Ui.text(ctx, "", 12.5f).apply {
            setTextColor(Ui.muted)
            setPadding(ctx.dp(4), 0, ctx.dp(8), 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val viewModeBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(2), ctx.dp(2), ctx.dp(2), ctx.dp(2))
            background = GradientDrawable().apply {
                setColor(Ui.surface)
                cornerRadius = ctx.dp(16).toFloat()
                setStroke(ctx.dp(1), Ui.outline)
            }
        }
        viewModeButtons.clear()
        listOf(
            "grid" to getString(com.familyrecipes.android.R.string.recipe_view_grid),
            "list" to getString(com.familyrecipes.android.R.string.recipe_view_list),
            "compact" to getString(com.familyrecipes.android.R.string.recipe_view_compact)
        ).forEach { (mode, label) ->
            val btn = Ui.text(ctx, label, 12f, true).apply {
                gravity = Gravity.CENTER
                setPadding(ctx.dp(10), ctx.dp(5), ctx.dp(10), ctx.dp(5))
                isClickable = true
                isFocusable = true
                contentDescription = label
                setOnClickListener {
                    if (viewMode != mode) {
                        viewMode = mode
                        if (!picking) PreferenceManager.recipeViewMode = mode
                        styleViewModeBar()
                        scrollPosition = 0
                        if (::scroll.isInitialized) scroll.scrollTo(0, 0)
                        draw()
                    }
                }
            }
            viewModeButtons[mode] = btn
            viewModeBar.addView(btn)
        }
        styleViewModeBar()
        root.addView(Ui.row(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, ctx.dp(6))
            addView(totalLabel, LinearLayout.LayoutParams(0, -2, 1f))
            addView(viewModeBar, LinearLayout.LayoutParams(-2, -2))
        }, LinearLayout.LayoutParams(-1, -2))
        root.addView(status, LinearLayout.LayoutParams(-1, -2))
        selectionBar=Ui.row(ctx).apply{visibility=View.GONE;setPadding(0,ctx.dp(2),0,ctx.dp(6));gravity=Gravity.CENTER_VERTICAL}
        val close=androidx.appcompat.widget.AppCompatImageButton(ctx).apply{
            setImageResource(com.familyrecipes.android.R.drawable.ic_close)
            imageTintList=android.content.res.ColorStateList.valueOf(Ui.muted)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setPadding(ctx.dp(6),ctx.dp(6),ctx.dp(6),ctx.dp(6))
            contentDescription=UiStrings.s(com.familyrecipes.android.R.string.batch_cancel)
            setOnClickListener{exitSelection()}
        }
        selectionBar.addView(close,LinearLayout.LayoutParams(ctx.dp(32),ctx.dp(32)).apply{marginEnd=ctx.dp(2)})
        selectionCount=Ui.text(ctx,"",13f,true).apply{setPadding(0,0,ctx.dp(6),0);maxLines=1}
        selectionBar.addView(selectionCount,LinearLayout.LayoutParams(0,-2,1f))
        selectionBar.addView(Ui.pillButton(ctx,UiStrings.s(com.familyrecipes.android.R.string.batch_select_all)){toggleSelectAll()},
            LinearLayout.LayoutParams(-2,-2).apply{marginEnd=ctx.dp(5)})
        selectionBar.addView(Ui.pillButton(ctx,getString(com.familyrecipes.android.R.string.batch_family_likes)){batchMarkFamilyLikes(true)}.apply{
            setTextColor(Ui.primaryDark)
        }, LinearLayout.LayoutParams(-2,-2).apply{marginEnd=ctx.dp(5)})
        selectionBar.addView(Ui.pillButton(ctx,getString(com.familyrecipes.android.R.string.batch_add_meal)){batchAddToMeal()},
            LinearLayout.LayoutParams(-2,-2).apply{marginEnd=ctx.dp(5)})
        selectionBar.addView(Ui.pillButton(ctx,getString(com.familyrecipes.android.R.string.batch_more)){showBatchMoreSheet()})
        root.addView(selectionBar,LinearLayout.LayoutParams(-1,-2))
        list = Ui.box(ctx, 0)
        scroll=com.familyrecipes.android.ui.design.LoadMoreScrollView(ctx).apply {
            isVerticalScrollBarEnabled=false
            addView(list)
            onLoadMore={
                val ready=job?.isActive!=true && rows.isNotEmpty() && rows.size<total && loadedContext==contextKey && loadedParams==params()
                if(ready)load(true)
                ready
            }
        }
        refresh=androidx.swiperefreshlayout.widget.SwipeRefreshLayout(ctx).apply {
            setColorSchemeColors(Ui.blue)
            addView(scroll)
            setOnChildScrollUpCallback { _,_->scroll.canScrollVertically(-1) }
            setOnRefreshListener {seed=java.util.UUID.randomUUID().toString();scrollPosition=0;scroll.scrollTo(0,0);load()}
        }
        root.addView(refresh, LinearLayout.LayoutParams(-1, 0, 1f))
        more = Ui.text(ctx,getString(com.familyrecipes.android.R.string.feed_swipe_more),13f).apply {gravity=Gravity.CENTER;setTextColor(Ui.muted)}

        confirm =
            Ui.button(ctx, UiStrings.f(com.familyrecipes.android.R.string.selected_count, picked.size), true) {
                requireActivity()
                    .setResult(
                        Activity.RESULT_OK,
                        Intent().putExtra("dishes", Gson().toJson(picked.values)))
                requireActivity().finish()
            }
        confirm.visibility = if (picking && !pickSingle) View.VISIBLE else View.GONE
        root.addView(confirm)
        search.doAfterTextChanged {
            keyword = it.toString()
            (activity as? com.familyrecipes.android.ui.MainActivity)?.setRecipeSearchQuery(keyword)
            load()
        }
        root.post {(activity as? com.familyrecipes.android.ui.MainActivity)?.setRecipeSearchQuery(keyword)}
        if(rows.isNotEmpty())draw()
        return root
    }

    override fun onViewCreated(v: View, s: Bundle?) {
        val revision = generation
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val raw =
                    LocalStore.instance
                        .records()
                        .get(LocalStore.account, "recipe_browser", cacheKey)
                val cache =
                    runCatching { Gson().fromJson(raw, BrowserCache::class.java) }.getOrNull()
                if (revision == generation && cache?.params == params()) {
                    rows.clear()
                    rows.addAll(cache.rows)
                    total = cache.total
                    page = cache.page
                    loadedContext=contextKey
                    loadedParams=cache.params
                    draw()
                    status.text = UiStrings.s(com.familyrecipes.android.R.string.ui_2df6c46856)
                }
            } finally {
                cacheReady = true
                // 先用本地缓存秒开，同时拉一次服务端，避免已删除菜谱长期停留在缓存里。
                load()
                loadLikeMembers()
            }
        }
    }

    /** 外部入口（如“我的菜谱”）切换来源筛选并重新加载。 */
    fun applySources(value: String) {
        if (sources == value) return
        sources = value
        renderSmartFilterStrip()
        if (::list.isInitialized) load()
    }

    /** 首次冷启动异步拿到厨房 ID 后，立即补拉家庭成员爱吃列表并在必要时刷新菜谱流。 */
    fun onKitchenReady() {
        if (!isAdded) return
        loadLikeMembers()
        if (::list.isInitialized && cacheReady && loadedContext != contextKey) {
            load()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshSessionBar()
        if (!picking) {
            val savedMode = PreferenceManager.recipeViewMode
            if (savedMode != viewMode) {
                viewMode = savedMode
                styleViewModeBar()
                if (::list.isInitialized) draw()
            }
        }
        if (::list.isInitialized && cacheReady) {
            // 从详情页喜欢/收藏回来时，列表和成员喜欢数都可能变化。
            if (loadedContext != contextKey) load() else loadLikeMembers()
        }
    }

    private fun styleViewModeBar() {
        val ctx = context ?: return
        viewModeButtons.forEach { (mode, btn) ->
            val active = mode == viewMode
            btn.setTextColor(if (active) Ui.onBlue else Ui.muted)
            btn.background = GradientDrawable().apply {
                cornerRadius = ctx.dp(14).toFloat()
                setColor(if (active) Ui.blue else android.graphics.Color.TRANSPARENT)
            }
        }
    }

    private fun loadLikeMembers() {
        if (!isAdded || !PreferenceManager.isLoggedIn()) return
        val account = LocalStore.account
        val kitchen = PreferenceManager.currentKitchenId ?: return
        val requestContext = contextKey
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val list = Ui.data(
                    ApiClient.getAccountService(account).groupLikeMembers(kitchen))
                if (!isAdded || requestContext != contextKey) return@launch
                likeMembers = list
                val validIds = list.map { it.id }.toSet()
                val removedInvalid = likedUserIds.retainAll(validIds)
                if (removedInvalid && likedUserIds.isEmpty()) {
                    renderMemberFilters()
                    // 被筛选成员已经没有任何可见喜欢，回到“不限喜好”并重新拉列表，避免标题与内容不一致。
                    if (::list.isInitialized) load()
                    return@launch
                }
                renderMemberFilters()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (!isAdded) return@launch
                likeMembers = emptyList()
                renderMemberFilters()
            }
        }
    }

    private fun refreshSessionBar() {
        val bar = sessionBar ?: return
        val ctx = context ?: return
        val items = CookingSessionStore.items(ctx)
        if (items.isEmpty()) {
            bar.visibility = View.GONE
            return
        }
        bar.visibility = View.VISIBLE
        bar.removeAllViews()
        val selected = items.firstOrNull { it.recipeId == CookingSessionStore.selectedId(ctx) } ?: items.last()
        bar.addView(Ui.text(ctx, "🍳", 22f, true).apply {
            setPadding(0, 0, ctx.dp(10), 0)
        })
        val copy = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        copy.addView(Ui.text(
            ctx,
            UiStrings.f(com.familyrecipes.android.R.string.cooking_session_resume_n, items.size),
            15f,
            true
        ).apply { setTextColor(Ui.primaryDark) })
        copy.addView(Ui.text(ctx, selected.recipeName, 12f).apply {
            setTextColor(Ui.muted)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        bar.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(Ui.text(ctx, "→", 20f, true).apply {
            setTextColor(Ui.primaryDark)
            gravity = Gravity.CENTER
            setPadding(ctx.dp(8), 0, 0, 0)
        })
    }

    private fun renderMemberFilters() {
        renderSmartFilterStrip()
    }

    /**
     * 单行紧凑智能场景与来源胶囊栏：
     * 1. [全部来源 ▾]（我创建的 / 我会做 / 收藏 / 家人分享）
     * 2. [❤️ 家人喜好 ▾]（整合原本独立占一行的家人成员筛选）
     * 3. [🧊 冰箱有材]（只看生鲜主料、自动忽略油盐葱姜底料的柔性匹配）
     * 4. [⚡ 快手家常]（包含 <=30 分钟及未填耗时的私房家常菜，不再误杀用户菜谱）
     * 5. [🍲 久未翻牌]（唤醒超过两周没做过的收藏/爱吃拿手菜）
     * 6. [🎲 换一批]（一键刷新随机灵感种子）
     */
    private fun renderSmartFilterStrip() {
        val bar = smartStripRow ?: return
        if (!isAdded) return
        val ctx = requireContext()
        bar.removeAllViews()

        fun addCapsule(label: String, active: Boolean, solid: Boolean = false, onClick: () -> Unit) {
            val tv = TextView(ctx).apply {
                text = label
                textSize = 12.5f
                gravity = Gravity.CENTER
                paint.isFakeBoldText = true
                setPadding(ctx.dp(11), ctx.dp(6), ctx.dp(11), ctx.dp(6))
                when {
                    solid -> {
                        setTextColor(Ui.onBlue)
                        background = GradientDrawable().apply {
                            cornerRadius = ctx.dp(16).toFloat()
                            setColor(Ui.blue)
                        }
                    }
                    active -> {
                        setTextColor(Ui.primaryDark)
                        background = GradientDrawable().apply {
                            cornerRadius = ctx.dp(16).toFloat()
                            setColor(Ui.selectedSurface)
                            setStroke(ctx.dp(1), Ui.blue)
                        }
                    }
                    else -> {
                        setTextColor(Ui.ink)
                        background = GradientDrawable().apply {
                            cornerRadius = ctx.dp(16).toFloat()
                            setColor(Ui.surface)
                            setStroke(ctx.dp(1), Ui.outline)
                        }
                    }
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }
            bar.addView(tv, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ctx.dp(6) })
        }

        // 1. 来源下拉胶囊
        val sourceChoices = RecipeSources.keys.zip(
            listOf(
                getString(com.familyrecipes.android.R.string.source_created),
                getString(com.familyrecipes.android.R.string.source_known),
                getString(com.familyrecipes.android.R.string.source_favorites),
                getString(com.familyrecipes.android.R.string.source_shared)
            )
        )
        val activeSourceLabels = sourceChoices.filter { it.first in sources.split(",") }.map { it.second.trim() }
        val sourceSummary = when (activeSourceLabels.size) {
            0 -> getString(com.familyrecipes.android.R.string.recipe_pill_all_sources)
            1 -> activeSourceLabels.first()
            else -> getString(com.familyrecipes.android.R.string.source_selected_count, activeSourceLabels.size)
        }
        addCapsule("$sourceSummary ▾", active = activeSourceLabels.isNotEmpty()) {
            if (!com.familyrecipes.android.util.AuthUtil.requireLogin(ctx)) return@addCapsule
            val selectedSet = sources.split(",").filter { it.isNotBlank() }.toSet()
            val checked = sourceChoices.mapIndexedNotNull { idx, pair -> idx.takeIf { pair.first in selectedSet } }.toSet()
            Ui.chooseSheet(
                ctx,
                getString(com.familyrecipes.android.R.string.filter_source),
                sourceChoices.map { it.second },
                checked,
                multi = true,
                allLabel = getString(com.familyrecipes.android.R.string.source_all)
            ) { picked ->
                sources = sourceChoices.filterIndexed { index, _ -> index in picked }.joinToString(",") { it.first }
                scrollPosition = 0
                renderSmartFilterStrip()
                load()
            }
        }

        // 2. 家人喜好下拉胶囊（支持多人勾选 + 并集/交集切换，彻底区分“不限喜好”与“全选家人”）
        if (likeMembers.isNotEmpty()) {
            val activeMembers = likeMembers.filter { it.id in likedUserIds }
            val isCommon = likeMatchMode == "all"
            val likeLabel = when {
                activeMembers.isEmpty() ->
                    getString(com.familyrecipes.android.R.string.recipe_pill_family_likes) + " ▾"
                activeMembers.size == 1 ->
                    "❤️ ${activeMembers[0].displayName} ▾"
                activeMembers.size == likeMembers.size && likeMembers.size >= 2 ->
                    getString(
                        if (isCommon) com.familyrecipes.android.R.string.family_like_pill_all_common
                        else com.familyrecipes.android.R.string.family_like_pill_all_any
                    ) + " ▾"
                activeMembers.size == 2 -> {
                    val sep = if (isCommon) " & " else " / "
                    "❤️ ${activeMembers[0].displayName}$sep${activeMembers[1].displayName} ▾"
                }
                else ->
                    getString(
                        if (isCommon) com.familyrecipes.android.R.string.family_like_pill_n_common
                        else com.familyrecipes.android.R.string.family_like_pill_n_any,
                        activeMembers.size
                    ) + " ▾"
            }
            addCapsule(likeLabel, active = activeMembers.isNotEmpty()) {
                openFamilyLikesFilterSheet(ctx)
            }
        }

        // 3. 三个零录入智能场景一键胶囊
        listOf(
            "fridge" to getString(com.familyrecipes.android.R.string.recipe_scene_fridge),
            "quick" to getString(com.familyrecipes.android.R.string.recipe_scene_quick),
            "nostalgia" to getString(com.familyrecipes.android.R.string.recipe_scene_nostalgia)
        ).forEach { (key, label) ->
            val selected = scene == key
            addCapsule(label, active = selected, solid = selected) {
                if (key in setOf("fridge", "nostalgia") && !com.familyrecipes.android.util.AuthUtil.requireLogin(ctx)) {
                    return@addCapsule
                }
                scene = if (scene == key) "" else key
                scrollPosition = 0
                renderSmartFilterStrip()
                load()
            }
        }

        // 4. 换一批随机灵感
        addCapsule(getString(com.familyrecipes.android.R.string.recipe_scene_shuffle), active = false) {
            seed = java.util.UUID.randomUUID().toString()
            scrollPosition = 0
            if (::scroll.isInitialized) scroll.scrollTo(0, 0)
            load()
        }
    }

    /**
     * 专属「家人喜好」筛选面板：
     * - 彻底拆开「不限喜好（清除过滤，看全部菜谱）」与「全选家人（看家人标过爱吃的菜）」；
     * - 支持勾选多位家人，并自由切换「任一爱吃（并集 /）」或「共同爱吃（交集 &）」。
     */
    private fun openFamilyLikesFilterSheet(ctx: android.content.Context) {
        if (likeMembers.isEmpty()) return
        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(ctx)
        val root = Ui.box(ctx, 18)

        val pendingIds = likedUserIds.toMutableSet()
        var pendingMode = likeMatchMode

        // 1. 顶部标题 + 右侧「全选家人」快捷按钮
        val header = Ui.row(ctx)
        header.addView(
            Ui.text(ctx, getString(com.familyrecipes.android.R.string.family_like_sheet_title), 19f, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        val rowViews = mutableListOf<Pair<LinearLayout, CheckBox>>()
        fun syncMemberRowStyles() {
            likeMembers.forEachIndexed { idx, member ->
                val (rowView, cb) = rowViews.getOrNull(idx) ?: return@forEachIndexed
                val checked = member.id in pendingIds
                cb.isChecked = checked
                rowView.background = with(Ui) {
                    ctx.paperCard(
                        if (checked) Ui.pale else Ui.surface,
                        14,
                        if (checked) Ui.blue else Ui.outlineSoft
                    )
                }
            }
        }
        val selectAllBtn = Ui.pillButton(
            ctx,
            getString(com.familyrecipes.android.R.string.family_like_select_all_members)
        ) {
            pendingIds.clear()
            pendingIds.addAll(likeMembers.map { it.id })
            syncMemberRowStyles()
        }
        header.addView(selectAllBtn)
        root.addView(header, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(10) })

        // 2. 多人关系切换器：[ 任一爱吃（并集） | 共同爱吃（交集） ] + 一句话直白解释
        val modeSwitch = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(ctx.dp(3), ctx.dp(3), ctx.dp(3), ctx.dp(3))
            background = GradientDrawable().apply {
                setColor(Ui.surfaceAlt)
                cornerRadius = ctx.dp(14).toFloat()
                setStroke(ctx.dp(1), Ui.outline)
            }
        }
        val anyTab = TextView(ctx)
        val allTab = TextView(ctx)
        val modeDesc = Ui.text(ctx, "", 12f).apply {
            setTextColor(Ui.muted)
            setPadding(ctx.dp(4), ctx.dp(5), ctx.dp(4), ctx.dp(10))
        }
        fun refreshModeSwitch() {
            listOf(
                Triple(anyTab, "any", getString(com.familyrecipes.android.R.string.family_like_mode_any)),
                Triple(allTab, "all", getString(com.familyrecipes.android.R.string.family_like_mode_all))
            ).forEach { (tv, key, label) ->
                val active = pendingMode == key
                tv.text = label
                tv.textSize = 13f
                tv.paint.isFakeBoldText = true
                tv.gravity = Gravity.CENTER
                tv.setPadding(ctx.dp(10), ctx.dp(8), ctx.dp(10), ctx.dp(8))
                tv.setTextColor(if (active) Ui.onBlue else Ui.ink)
                tv.background = if (active) {
                    GradientDrawable().apply {
                        setColor(Ui.blue)
                        cornerRadius = ctx.dp(11).toFloat()
                    }
                } else null
                tv.setOnClickListener {
                    if (pendingMode != key) {
                        pendingMode = key
                        refreshModeSwitch()
                    }
                }
            }
            modeDesc.text = getString(
                if (pendingMode == "all") com.familyrecipes.android.R.string.family_like_mode_all_desc
                else com.familyrecipes.android.R.string.family_like_mode_any_desc
            )
        }
        modeSwitch.addView(anyTab, LinearLayout.LayoutParams(0, -2, 1f))
        modeSwitch.addView(allTab, LinearLayout.LayoutParams(0, -2, 1f))
        refreshModeSwitch()
        root.addView(modeSwitch, LinearLayout.LayoutParams(-1, -2))
        root.addView(modeDesc, LinearLayout.LayoutParams(-1, -2))

        // 3. 家庭成员多选列表
        val memberList = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        likeMembers.forEach { member ->
            val rView = Ui.row(ctx).apply {
                minimumHeight = ctx.dp(48)
                setPadding(ctx.dp(12), ctx.dp(6), ctx.dp(10), ctx.dp(6))
                isClickable = true
                isFocusable = true
            }
            val nameText = if (member.id == PreferenceManager.userId) {
                getString(com.familyrecipes.android.R.string.batch_self_label, member.displayName)
            } else {
                member.displayName
            }
            rView.addView(
                Ui.text(ctx, nameText, 15f, true).apply { setPadding(0, 0, 0, 0) },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            rView.addView(
                Ui.text(
                    ctx,
                    getString(com.familyrecipes.android.R.string.recipe_like_count_compact, member.likeCount),
                    13f,
                    true
                ).apply {
                    setTextColor(Ui.primaryDark)
                    setPadding(0, 0, ctx.dp(8), 0)
                }
            )
            val cb = CheckBox(ctx).apply {
                isClickable = false
                isFocusable = false
                buttonTintList = android.content.res.ColorStateList.valueOf(Ui.blue)
                minWidth = 0
                minimumWidth = 0
            }
            rView.addView(cb, LinearLayout.LayoutParams(ctx.dp(32), ctx.dp(32)))
            rView.setOnClickListener {
                if (member.id in pendingIds) pendingIds.remove(member.id) else pendingIds.add(member.id)
                syncMemberRowStyles()
            }
            rowViews.add(rView to cb)
            memberList.addView(rView, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(5) })
        }
        syncMemberRowStyles()
        val scrollBox = ScrollView(ctx).apply {
            isFillViewport = false
            addView(memberList)
        }
        val maxListHeight = ctx.dp(280)
        root.addView(
            scrollBox,
            LinearLayout.LayoutParams(-1, minOf(likeMembers.size * ctx.dp(54) + ctx.dp(4), maxListHeight))
        )

        // 4. 底部操作栏：左侧「不限喜好」（重置筛选看全部菜谱） + 右侧「确定筛选」
        val footer = Ui.row(ctx).apply { setPadding(0, ctx.dp(12), 0, 0) }
        val clearBtn = Ui.button(
            ctx,
            getString(com.familyrecipes.android.R.string.family_like_clear_filter),
            false
        ) {
            likedUserIds.clear()
            likeMatchMode = "any"
            scrollPosition = 0
            renderSmartFilterStrip()
            load()
            dialog.dismiss()
        }.apply {
            minHeight = ctx.dp(44)
            minimumHeight = ctx.dp(44)
        }
        val applyBtn = Ui.button(
            ctx,
            getString(com.familyrecipes.android.R.string.family_like_apply_btn),
            true
        ) {
            likedUserIds.clear()
            likedUserIds.addAll(pendingIds)
            likeMatchMode = pendingMode
            scrollPosition = 0
            renderSmartFilterStrip()
            load()
            dialog.dismiss()
        }.apply {
            minHeight = ctx.dp(44)
            minimumHeight = ctx.dp(44)
        }
        footer.addView(clearBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = ctx.dp(6) })
        footer.addView(applyBtn, LinearLayout.LayoutParams(0, -2, 1.3f))
        root.addView(footer, LinearLayout.LayoutParams(-1, -2))

        dialog.setContentView(root)
        dialog.show()
    }

    private fun load(append: Boolean = false) {
        if (!::list.isInitialized) return
        if(append && (job?.isActive==true || loadedParams!=params() || loadedContext!=contextKey || rows.size>=total))return
        job?.cancel()
        val revision = ++generation
        val kitchen = if (PreferenceManager.isLoggedIn()) PreferenceManager.currentKitchenId else null
        val account = LocalStore.account
        val requestContext = contextKey
        val requestParams=params()
        status.setOnClickListener(null)
        status.visibility=View.GONE
        refresh.isRefreshing=!append
        if(append)more.text=getString(com.familyrecipes.android.R.string.ui_fb4ca1cf1b)
        job =
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    delay(180)
                    val next = if (append) page + 1 else 1
                    val result =
                        Ui.data(
                            ApiClient.getService()
                                .browseRecipes(
                                    kitchen,
                                    scope,
                                    if (scope == "mine") origin else "all",
                                    keyword,
                                    "",
                                    null,
                                    null,
                                    scope == "mine" && known,
                                    seed,
                                    next, "", sources, taste, "", times, stocks,
                                    likedUserIds.singleOrNull(),
                                    scene,
                                    likedUserIdsCsv(),
                                    likeMatchMode))
                    if (revision != generation || requestContext!=contextKey)
                        return@launch
                    if (!append) rows.clear()
                    rows.addAll(result.list)
                    page = next
                    total = if(result.list.isEmpty())rows.size.toLong() else result.total
                    loadedContext=requestContext
                    loadedParams=requestParams
                    if(!append) {scrollPosition=0;scroll.scrollTo(0,0)}
                    draw()
                    val snapshot = BrowserCache(requestParams, rows.toList(), total, page)
                    LocalStore.instance
                        .records()
                        .put(
                            LocalRecord(
                                account,
                                "recipe_browser",
                                cacheKey,
                                Gson().toJson(snapshot)))
                    if (!picking && arguments == null)
                        requireContext()
                            .getSharedPreferences("recipe-browser", 0)
                            .edit()
                            .putString(LocalStore.account + cacheKey, Gson().toJson(params()))
                            .apply()
                    if (revision != generation) return@launch
                    status.visibility=View.GONE
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if(revision!=generation)return@launch
                    if(append) {more.text=getString(com.familyrecipes.android.R.string.feed_retry_swipe);return@launch}
                    status.visibility=View.VISIBLE
                    status.text = Ui.errorMessage(requireContext(),e) + if (rows.isNotEmpty()) UiStrings.s(com.familyrecipes.android.R.string.ui_57bcca8c05) else ""
                    status.setOnClickListener { load() }
                } finally {
                    if(revision==generation)refresh.isRefreshing=false
                }
            }
    }

    private fun ingredientLine(r: Recipe): String? {
        val preview = r.ingredientPreview?.trim()?.takeIf { it.isNotEmpty() }
            ?: r.ingredients?.mapNotNull { it.ingredient?.name?.trim()?.takeIf(String::isNotEmpty) }
                ?.distinct()?.take(6)?.joinToString(" · ")?.takeIf { it.isNotEmpty() }
        return preview
    }

    private fun summaryLine(r: Recipe): String? {
        val raw = r.summaryText?.takeIf { it.isNotBlank() } ?: r.description?.takeIf { it.isNotBlank() } ?: return null
        return com.familyrecipes.android.util.RecipeText.clean(raw)
            .replace(Regex("[#*_`>]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .takeIf { it.isNotEmpty() }
    }

    private fun displayTags(r: Recipe, limit: Int = 5): List<Pair<String, Boolean>> {
        val valid = r.tags.orEmpty()
            .filter { it.tagValue.trim().removePrefix("#").trim() !in setOf("", "待确认") }
            .sortedBy {
                when (it.tagType) {
                    "cuisine" -> 0
                    "taste" -> 1
                    "dish_type" -> 2
                    "meal_time" -> 3
                    else -> 4
                }
            }
            .distinctBy { (it.displayValue ?: it.tagValue).trim().removePrefix("#").lowercase(java.util.Locale.ROOT) }
            .take(limit)
        return valid.map { tag ->
            val rawLabel = UiStrings.domain((tag.displayValue ?: tag.tagValue).trim().removePrefix("#").trim())
            val isPrimary = tag.tagType == "cuisine" || tag.tagType == "taste"
            val label = if (tag.tagType == "custom" || tag.tagType == "special") "#$rawLabel" else rawLabel
            label to isPrimary
        }
    }

    private fun attachCardInteractions(c: android.content.Context, view: View, r: Recipe) {
        view.setOnLongClickListener {
            if (!selecting) { selecting = true; selectedRecipes.clear() }
            r.id?.let { id -> if (!selectedRecipes.remove(id)) selectedRecipes.add(id) }
            refreshSelection(); true
        }
        view.setOnClickListener {
            if (selecting) {
                r.id?.let { id -> if (!selectedRecipes.remove(id)) selectedRecipes.add(id) }
                refreshSelection()
                return@setOnClickListener
            }
            if (pickSingle) {
                requireActivity().setResult(
                    Activity.RESULT_OK,
                    Intent().putExtra("recipe_id", r.id ?: 0L).putExtra("recipe_name", r.name))
                requireActivity().finish()
            } else {
                detail.launch(Intent(c, RecipeDetailActivity::class.java).putExtra("recipe_id", r.id))
            }
        }
    }

    private fun buildPickerCheckbox(c: android.content.Context, r: Recipe): CheckBox =
        CheckBox(c).apply {
            text = UiStrings.s(com.familyrecipes.android.R.string.ui_153fa67a7f)
            isChecked = picked.containsKey(r.id)
            setOnCheckedChangeListener { _, v ->
                r.id?.let {
                    if (v) picked[it] = MealDish(it, r.name) else picked.remove(it)
                }
                confirm.text = UiStrings.f(com.familyrecipes.android.R.string.selected_count, picked.size)
            }
        }

    private fun draw() {
        val c = requireContext()
        val previousScroll=if(list.childCount>0)scroll.scrollY else scrollPosition
        list.removeAllViews()
        if (::totalLabel.isInitialized) {
            val shownTotal = if (total > 0L) total else rows.size.toLong()
            totalLabel.text = if (shownTotal > 0L) getString(com.familyrecipes.android.R.string.recipe_total_count, shownTotal) else ""
        }
        if (rows.isEmpty()) {
            val emptyBox = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                setPadding(c.dp(24), c.dp(32), c.dp(24), c.dp(32))
            }
            val isEmptyCommonIntersection = likedUserIds.size >= 2 && likeMatchMode == "all"
            val message = when {
                isEmptyCommonIntersection -> getString(com.familyrecipes.android.R.string.family_like_empty_common)
                scene == "fridge" -> getString(com.familyrecipes.android.R.string.recipe_empty_scene_fridge)
                scene == "nostalgia" -> getString(com.familyrecipes.android.R.string.recipe_empty_scene_nostalgia)
                sources == "created" -> getString(com.familyrecipes.android.R.string.recipe_empty_created)
                sources.split(",").contains("shared") -> getString(com.familyrecipes.android.R.string.recipe_empty_shared)
                else -> getString(com.familyrecipes.android.R.string.recipe_empty_add)
            }
            emptyBox.addView(Ui.text(c, message, 14f).apply {
                gravity = android.view.Gravity.CENTER
                setTextColor(Ui.muted)
                setPadding(0, 0, 0, c.dp(12))
            })
            if (isEmptyCommonIntersection) {
                emptyBox.addView(
                    Ui.pillButton(c, getString(com.familyrecipes.android.R.string.family_like_switch_to_any_btn)) {
                        likeMatchMode = "any"
                        scrollPosition = 0
                        renderSmartFilterStrip()
                        load()
                    },
                    LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = c.dp(8) }
                )
            }
            if (scene == "fridge" && !picking) {
                emptyBox.addView(Ui.pillButton(c, getString(com.familyrecipes.android.R.string.recipe_empty_scene_fridge_btn)) {
                    (activity as? com.familyrecipes.android.ui.MainActivity)?.showPage("stock")
                })
            } else if (scene.isNotEmpty() || keyword.isNotEmpty() || sources.isNotEmpty() || likedUserIds.isNotEmpty()) {
                emptyBox.addView(Ui.pillButton(c, getString(com.familyrecipes.android.R.string.recipe_empty_scene_reset_btn)) {
                    scene = ""
                    keyword = ""
                    sources = ""
                    likedUserIds.clear()
                    likeMatchMode = "any"
                    if (::search.isInitialized) search.setText("")
                    (activity as? com.familyrecipes.android.ui.MainActivity)?.setRecipeSearchQuery("")
                    renderSmartFilterStrip()
                    load()
                })
            }
            list.addView(emptyBox)
        } else {
            when (viewMode) {
                "list" -> drawDetailedList(c)
                "compact" -> drawCompactList(c)
                else -> drawGrid(c)
            }
        }
        if(more.parent==null) list.addView(more)
        more.text=getString(com.familyrecipes.android.R.string.feed_swipe_more)
        more.visibility = if (rows.size < total) View.VISIBLE else View.GONE
        scroll.post {if(isAdded){scroll.scrollTo(0,previousScroll);scrollPosition=previousScroll}}
    }

    /** 模式 1：双列图文卡片 */
    private fun drawGrid(c: android.content.Context) {
        rows.chunked(2).forEach { pair ->
            val line = Ui.row(c)
            pair.forEach { r ->
                val card = Ui.card(c).apply { setPadding(0,0,0,0); clipToOutline=true }
                val headerHeight = (100 * resources.displayMetrics.density).toInt()
                val header = FrameLayout(c)
                val image =
                    ImageView(c).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setImageResource(com.familyrecipes.android.R.drawable.placeholder_recipe)
                    }
                if (r.coverImage.isNullOrBlank()) {
                    val art =
                        Ui.text(
                                c,
                                when {
                                    r.name.contains("汤") || r.name.contains("羹") -> "🥣"
                                    r.name.contains("意面") || r.name.contains("意大利面") -> "🍝"
                                    r.name.contains("番茄") -> "🍅"
                                    r.name.contains("虾") -> "🦐"
                                    r.name.contains("鸡") -> "🍗"
                                    r.name.contains("豆腐") -> "🥘"
                                    r.name.contains("西兰花") -> "🥦"
                                    r.name.contains("面") -> "🍜"
                                    r.name.contains("土豆") -> "🥔"
                                    r.name.contains("腊肉") -> "🥓"
                                    r.name.contains("紫菜") || r.name.contains("海带") -> "🌿"
                                    r.name.contains("蛋") -> "🥚"
                                    r.name.contains("香菇") || r.name.contains("蘑菇") -> "🍄"
                                    r.name.contains("鱼") -> "🐟"
                                    r.name.contains("味噌") || r.name.contains("味增") -> "🥣"
                                    else -> "🍲"
                                },
                                48f)
                            .apply {
                                gravity = android.view.Gravity.CENTER
                                setBackgroundColor(Ui.pale)
                            }
                    header.addView(art, FrameLayout.LayoutParams(-1, headerHeight))
                } else {
                    header.addView(image, FrameLayout.LayoutParams(-1, headerHeight))
                    com.bumptech.glide.Glide.with(this)
                        .load(com.familyrecipes.android.util.MediaImages.model(r.coverImage))
                        .placeholder(com.familyrecipes.android.R.drawable.placeholder_recipe)
                        .error(com.familyrecipes.android.R.drawable.placeholder_recipe)
                        .into(image)
                }
                if (selecting)
                    header.addView(
                        CheckBox(c).apply {
                            text = ""
                            isClickable = false
                            isFocusable = false
                            isChecked = r.id != null && selectedRecipes.contains(r.id)
                            gravity = android.view.Gravity.CENTER
                            setPadding(c.dp(8), c.dp(8), c.dp(8), c.dp(8))
                            background = android.graphics.drawable.GradientDrawable().apply {
                                setColor(0xE6FFFFFF.toInt()); cornerRadius = c.dp(20).toFloat()
                            }
                        },
                        FrameLayout.LayoutParams(c.dp(40), c.dp(40), android.view.Gravity.TOP or android.view.Gravity.END).apply {
                            topMargin = c.dp(8); marginEnd = c.dp(8)
                        })
                card.addView(header, LinearLayout.LayoutParams(-1, headerHeight))
                card.addView(
                    Ui.text(c, r.name, 17f, true).apply {
                        setPadding(c.dp(10), c.dp(8), c.dp(10), c.dp(2))
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    })
                r.recommendReason?.takeIf { it.isNotBlank() }?.let { reason ->
                    card.addView(
                        Ui.text(c, reason, 11.5f, true).apply {
                            setTextColor(Ui.primaryDark)
                            setPadding(c.dp(8), c.dp(2), c.dp(8), c.dp(2))
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            background = GradientDrawable().apply {
                                cornerRadius = c.dp(9).toFloat()
                                setColor(Ui.pale)
                            }
                        },
                        LinearLayout.LayoutParams(-2, -2).apply {
                            marginStart = c.dp(10)
                            marginEnd = c.dp(10)
                            topMargin = c.dp(2)
                        }
                    )
                }
                val tagText = displayTags(r, 2).joinToString(" · ") { it.first }.takeIf { it.isNotBlank() }
                card.addView(
                    Ui.text(
                        c,
                        listOfNotNull(
                                r.cookingTime?.let { UiStrings.f(com.familyrecipes.android.R.string.minutes_value, it) },
                                r.likeCount?.takeIf { it > 0 }?.let { UiStrings.f(com.familyrecipes.android.R.string.recipe_like_count_compact, it) },
                                tagText,
                                if (r.isFavorite == true) UiStrings.s(com.familyrecipes.android.R.string.ui_934ebd87e6) else null)
                            .joinToString(" · "),
                        13.5f).apply { setPadding(c.dp(10),c.dp(2),c.dp(10),c.dp(8));setTextColor(Ui.muted);maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END })
                attachCardInteractions(c, card, r)
                if (picking && !pickSingle) card.addView(buildPickerCheckbox(c, r))
                line.addView(
                    card, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(c.dp(6),c.dp(4),c.dp(6),c.dp(8)) })
            }
            if (pair.size == 1) line.addView(Space(c), LinearLayout.LayoutParams(0, 1, 1f))
            list.addView(line)
        }
    }

    /** 模式 2：详细列表（无实际图片时不放任何占位块，全宽展示食材、简介与多维标签；有真图时右侧配精巧缩略图） */
    private fun drawDetailedList(c: android.content.Context) {
        rows.forEach { r ->
            val card = Ui.card(c).apply {
                setPadding(c.dp(14), c.dp(12), c.dp(14), c.dp(12))
            }
            val outer = Ui.row(c).apply { gravity = Gravity.TOP }
            if (selecting) {
                outer.addView(
                    CheckBox(c).apply {
                        isClickable = false
                        isFocusable = false
                        isChecked = r.id != null && selectedRecipes.contains(r.id)
                        buttonTintList = android.content.res.ColorStateList.valueOf(Ui.blue)
                        minWidth = 0
                        minimumWidth = 0
                    },
                    LinearLayout.LayoutParams(-2, -2).apply { marginEnd = c.dp(8); topMargin = c.dp(2) }
                )
            }

            val body = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            val titleRow = Ui.row(c).apply { gravity = Gravity.CENTER_VERTICAL }
            titleRow.addView(
                Ui.text(c, r.name, 17f, true).apply {
                    setPadding(0, 0, c.dp(8), 0)
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            val metaParts = listOfNotNull(
                r.cookingTime?.let { UiStrings.f(com.familyrecipes.android.R.string.minutes_value, it) },
                r.likeCount?.takeIf { it > 0 }?.let { "♥ $it" },
                if (r.isFavorite == true) "★" else null
            ).joinToString("  ")
            if (metaParts.isNotEmpty()) {
                titleRow.addView(
                    Ui.text(c, metaParts, 12.5f, true).apply {
                        setTextColor(Ui.primaryDark)
                        setPadding(0, 0, 0, 0)
                    }
                )
            }
            body.addView(titleRow)

            ingredientLine(r)?.let { ing ->
                body.addView(
                    Ui.text(c, getString(com.familyrecipes.android.R.string.recipe_ingredients_prefix, ing), 13.5f).apply {
                        setTextColor(Ui.ink)
                        setPadding(0, c.dp(5), 0, 0)
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    }
                )
            }

            summaryLine(r)?.let { desc ->
                body.addView(
                    Ui.text(c, desc, 13f).apply {
                        setTextColor(Ui.muted)
                        setPadding(0, c.dp(4), 0, 0)
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setLineSpacing(c.dp(2).toFloat(), 1.04f)
                    }
                )
            }

            val tags = buildList {
                r.recommendReason?.takeIf { it.isNotBlank() }?.let { add(it to true) }
                addAll(displayTags(r, 4))
            }
            if (tags.isNotEmpty()) {
                val tagRow = HorizontalScrollView(c).apply {
                    isHorizontalScrollBarEnabled = false
                    setPadding(0, c.dp(7), 0, 0)
                }
                val chips = Ui.row(c)
                tags.forEach { (label, primary) ->
                    chips.addView(
                        Ui.text(c, label, 11.5f, primary).apply {
                            setTextColor(if (primary) Ui.primaryDark else Ui.muted)
                            setPadding(c.dp(9), c.dp(3), c.dp(9), c.dp(3))
                            background = GradientDrawable().apply {
                                cornerRadius = c.dp(12).toFloat()
                                setColor(if (primary) Ui.pale else Ui.surfaceAlt)
                                setStroke(c.dp(1), Ui.outlineSoft)
                            }
                        },
                        LinearLayout.LayoutParams(-2, -2).apply { marginEnd = c.dp(6) }
                    )
                }
                // HorizontalScrollView intercepts taps unless children forward click to card
                chips.setOnClickListener { card.performClick() }
                chips.setOnLongClickListener { card.performLongClick() }
                tagRow.addView(chips)
                body.addView(tagRow)
            }

            if (picking && !pickSingle) {
                body.addView(buildPickerCheckbox(c, r), LinearLayout.LayoutParams(-2, -2).apply { topMargin = c.dp(4) })
            }

            outer.addView(body, LinearLayout.LayoutParams(0, -2, 1f))

            if (!r.coverImage.isNullOrBlank()) {
                val thumbSize = c.dp(68)
                val thumb = ImageView(c).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = GradientDrawable().apply {
                        cornerRadius = c.dp(14).toFloat()
                        setColor(Ui.surfaceAlt)
                    }
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: android.graphics.Outline) {
                            outline.setRoundRect(0, 0, view.width, view.height, c.dp(14).toFloat())
                        }
                    }
                    clipToOutline = true
                }
                com.bumptech.glide.Glide.with(this)
                    .load(com.familyrecipes.android.util.MediaImages.model(r.coverImage))
                    .placeholder(com.familyrecipes.android.R.drawable.placeholder_recipe)
                    .error(com.familyrecipes.android.R.drawable.placeholder_recipe)
                    .into(thumb)
                outer.addView(thumb, LinearLayout.LayoutParams(thumbSize, thumbSize).apply { marginStart = c.dp(12) })
            }

            card.addView(outer)
            attachCardInteractions(c, card, r)
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                setMargins(c.dp(4), 0, c.dp(4), c.dp(8))
            })
        }
    }

    /** 模式 3：紧凑简表（纯文字高密度目录，一屏可看十几道菜，适合大批量无图菜谱扫视与点菜） */
    private fun drawCompactList(c: android.content.Context) {
        rows.forEach { r ->
            val card = Ui.card(c).apply {
                setPadding(c.dp(13), c.dp(9), c.dp(13), c.dp(9))
            }
            val topRow = Ui.row(c)
            if (selecting) {
                topRow.addView(
                    CheckBox(c).apply {
                        isClickable = false
                        isFocusable = false
                        isChecked = r.id != null && selectedRecipes.contains(r.id)
                        buttonTintList = android.content.res.ColorStateList.valueOf(Ui.blue)
                        minWidth = 0
                        minimumWidth = 0
                    },
                    LinearLayout.LayoutParams(-2, -2).apply { marginEnd = c.dp(8) }
                )
            } else if (picking && !pickSingle) {
                topRow.addView(
                    CheckBox(c).apply {
                        isChecked = picked.containsKey(r.id)
                        minWidth = 0
                        minimumWidth = 0
                        setOnCheckedChangeListener { _, v ->
                            r.id?.let {
                                if (v) picked[it] = MealDish(it, r.name) else picked.remove(it)
                            }
                            confirm.text = UiStrings.f(com.familyrecipes.android.R.string.selected_count, picked.size)
                        }
                    },
                    LinearLayout.LayoutParams(-2, -2).apply { marginEnd = c.dp(6) }
                )
            }
            topRow.addView(
                Ui.text(c, r.name, 15.5f, true).apply {
                    setPadding(0, 0, c.dp(8), 0)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            val rightMeta = listOfNotNull(
                r.recommendReason?.takeIf { it.isNotBlank() }
                    ?: displayTags(r, 2).joinToString("·") { it.first }.takeIf { it.isNotEmpty() },
                r.cookingTime?.let { UiStrings.f(com.familyrecipes.android.R.string.minutes_value, it) },
                r.likeCount?.takeIf { it > 0 }?.let { "♥$it" },
                if (r.isFavorite == true) "★" else null
            ).joinToString("  ")
            if (rightMeta.isNotEmpty()) {
                topRow.addView(
                    Ui.text(c, rightMeta, 12f).apply {
                        setTextColor(Ui.muted)
                        setPadding(0, 0, 0, 0)
                        maxLines = 1
                    }
                )
            }
            card.addView(topRow)

            val sub = ingredientLine(r)?.let { getString(com.familyrecipes.android.R.string.recipe_ingredients_prefix, it) }
                ?: summaryLine(r)
            if (!sub.isNullOrBlank()) {
                card.addView(
                    Ui.text(c, sub, 12.5f).apply {
                        setTextColor(Ui.muted)
                        setPadding(0, c.dp(3), 0, 0)
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    }
                )
            }

            attachCardInteractions(c, card, r)
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                setMargins(c.dp(4), 0, c.dp(4), c.dp(5))
            })
        }
    }

    private fun toggleSelectAll() {
        val ids = rows.mapNotNull { it.id }
        if (ids.isNotEmpty() && ids.all { selectedRecipes.contains(it) }) selectedRecipes.clear()
        else selectedRecipes.addAll(ids)
        refreshSelection()
    }

    fun exitSelection(): Boolean {
        if (!selecting) return false
        selecting = false
        selectedRecipes.clear()
        refreshSelection()
        return true
    }

    private fun refreshSelection() {
        if (!::selectionBar.isInitialized) return
        selectionBar.visibility = if (selecting) View.VISIBLE else View.GONE
        selectionCount.text = UiStrings.f(com.familyrecipes.android.R.string.batch_selected, selectedRecipes.size)
        draw()
    }

    private fun selectedRows() = rows.filter { it.id != null && selectedRecipes.contains(it.id) }

    /** 批量给本人或多位家庭成员标记/取消「爱吃」 */
    private fun batchMarkFamilyLikes(markLiked: Boolean) {
        val chosen = selectedRows()
        if (chosen.isEmpty()) {
            Toast.makeText(requireContext(), com.familyrecipes.android.R.string.batch_nothing_selected, Toast.LENGTH_SHORT).show()
            return
        }
        if (!com.familyrecipes.android.util.AuthUtil.requireLogin(requireContext())) return
        val ids = chosen.mapNotNull { it.id }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val members = Ui.data(ApiClient.getService().recipeFamilyMembers(PreferenceManager.currentKitchenId))
                if (members.isEmpty()) {
                    Toast.makeText(requireContext(), com.familyrecipes.android.R.string.family_likes_none, Toast.LENGTH_LONG).show()
                    return@launch
                }
                val labels = members.map { m ->
                    if (m.id == PreferenceManager.userId) getString(com.familyrecipes.android.R.string.batch_self_label, m.displayName)
                    else m.displayName
                }
                val sheetTitle = getString(
                    if (markLiked) com.familyrecipes.android.R.string.batch_family_likes_title
                    else com.familyrecipes.android.R.string.batch_family_unmark_title,
                    ids.size
                )
                Ui.chooseSheet(
                    requireContext(),
                    sheetTitle,
                    labels,
                    checked = emptySet(),
                    multi = true,
                    showAll = false,
                    validate = { picked ->
                        if (picked.isEmpty()) {
                            Toast.makeText(requireContext(), com.familyrecipes.android.R.string.preference_select_one, Toast.LENGTH_SHORT).show()
                            false
                        } else true
                    }
                ) { picked ->
                    val targetIds = picked.mapNotNull { members.getOrNull(it)?.id }
                    if (targetIds.isEmpty()) return@chooseSheet
                    viewLifecycleOwner.lifecycleScope.launch {
                        try {
                            val res = Ui.data(ApiClient.getService().batchRecipeAction(
                                BatchRecipeActionRequest(ids, "like_for", targetIds, markLiked)
                            ))
                            Toast.makeText(requireContext(),
                                getString(com.familyrecipes.android.R.string.batch_done_count, res["updated"] ?: ids.size),
                                Toast.LENGTH_SHORT).show()
                            selecting = false
                            selectedRecipes.clear()
                            refreshSelection()
                            loadLikeMembers()
                            load()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Ui.toast(requireContext(), e)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(requireContext(), e)
            }
        }
    }

    /** 批量把选中的菜谱带入点菜或备菜菜单 */
    private fun batchAddToMeal() {
        val chosen = selectedRows()
        if (chosen.isEmpty()) {
            Toast.makeText(requireContext(), com.familyrecipes.android.R.string.batch_nothing_selected, Toast.LENGTH_SHORT).show()
            return
        }
        if (!com.familyrecipes.android.util.AuthUtil.requireLogin(requireContext())) return
        val dishesJson = Gson().toJson(chosen.map { MealDish(it.id, it.name) })
        val options = listOf(
            getString(com.familyrecipes.android.R.string.batch_action_add_order) to "order",
            getString(com.familyrecipes.android.R.string.batch_action_add_prep) to "prep"
        )
        Ui.chooseSheet(requireContext(), getString(com.familyrecipes.android.R.string.batch_add_meal), options.map { it.first }) { picked ->
            val kind = options.getOrNull(picked.firstOrNull() ?: return@chooseSheet)?.second ?: return@chooseSheet
            selecting = false
            selectedRecipes.clear()
            refreshSelection()
            startActivity(
                Intent(requireContext(), com.familyrecipes.android.ui.meal.MealEditorActivity::class.java)
                    .putExtra("kind", kind)
                    .putExtra("prefill_dishes", dishesJson)
            )
        }
    }

    /** 批量更多操作面板：收藏、会做、取消爱吃、分享群/好友、删除 */
    private fun showBatchMoreSheet() {
        val chosen = selectedRows()
        if (chosen.isEmpty()) {
            Toast.makeText(requireContext(), com.familyrecipes.android.R.string.batch_nothing_selected, Toast.LENGTH_SHORT).show()
            return
        }
        val ctx = requireContext()
        val sheet = com.google.android.material.bottomsheet.BottomSheetDialog(ctx)
        val box = Ui.box(ctx, 16)
        box.addView(Ui.text(ctx, UiStrings.f(com.familyrecipes.android.R.string.batch_selected, chosen.size), 18f, true).apply {
            setPadding(ctx.dp(4), 0, ctx.dp(4), ctx.dp(8))
        })
        val group = Ui.groupCard(ctx)
        fun addOp(labelRes: Int, icon: Int, divider: Boolean = true, danger: Boolean = false, run: () -> Unit) {
            group.addView(Ui.groupRow(
                ctx,
                getString(labelRes),
                "",
                icon,
                showDivider = divider,
                iconTint = if (danger) ctx.getColor(com.familyrecipes.android.R.color.error) else null,
                iconBackground = if (danger) ctx.getColor(com.familyrecipes.android.R.color.icon_danger_soft) else null
            ) {
                sheet.dismiss()
                run()
            })
        }
        addOp(com.familyrecipes.android.R.string.batch_action_favorite, com.familyrecipes.android.R.drawable.ic_star_border) {
            performSimpleBatchAction("favorite", true)
        }
        addOp(com.familyrecipes.android.R.string.batch_action_unfavorite, com.familyrecipes.android.R.drawable.ic_star_border) {
            performSimpleBatchAction("favorite", false)
        }
        addOp(com.familyrecipes.android.R.string.batch_action_known, com.familyrecipes.android.R.drawable.ic_check) {
            performSimpleBatchAction("known", true)
        }
        addOp(com.familyrecipes.android.R.string.batch_action_unknown, com.familyrecipes.android.R.drawable.ic_close) {
            performSimpleBatchAction("known", false)
        }
        addOp(com.familyrecipes.android.R.string.batch_action_unmark_likes, com.familyrecipes.android.R.drawable.ic_heart_border) {
            batchMarkFamilyLikes(false)
        }
        addOp(com.familyrecipes.android.R.string.batch_action_share_group, com.familyrecipes.android.R.drawable.ic_groups) {
            shareSelected()
        }
        addOp(com.familyrecipes.android.R.string.batch_action_share_friend, com.familyrecipes.android.R.drawable.ic_friends) {
            shareSelectedToFriend()
        }
        addOp(com.familyrecipes.android.R.string.batch_delete, com.familyrecipes.android.R.drawable.ic_delete, divider = false, danger = true) {
            deleteSelected()
        }
        box.addView(group)
        sheet.setContentView(Ui.scroll(ctx, box))
        sheet.show()
    }

    private fun performSimpleBatchAction(action: String, value: Boolean) {
        val chosen = selectedRows()
        if (chosen.isEmpty()) return
        if (!com.familyrecipes.android.util.AuthUtil.requireLogin(requireContext())) return
        val ids = chosen.mapNotNull { it.id }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val res = Ui.data(ApiClient.getService().batchRecipeAction(
                    BatchRecipeActionRequest(ids, action, null, value)
                ))
                Toast.makeText(requireContext(),
                    getString(com.familyrecipes.android.R.string.batch_done_count, res["updated"] ?: ids.size),
                    Toast.LENGTH_SHORT).show()
                selecting = false
                selectedRecipes.clear()
                refreshSelection()
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(requireContext(), e)
            }
        }
    }

    private fun shareSelectedToFriend() {
        val chosen = selectedRows()
        if (chosen.isEmpty()) return
        if (!com.familyrecipes.android.util.AuthUtil.requireLogin(requireContext())) return
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val friends = Ui.data(ApiClient.getService().getFriendsList()).mapNotNull { fr ->
                    val friend = fr.friend ?: return@mapNotNull null
                    (fr.nickname?.takeIf { it.isNotBlank() } ?: friend.username) to friend.id
                }
                if (friends.isEmpty()) {
                    Toast.makeText(requireContext(), com.familyrecipes.android.R.string.share_no_friends, Toast.LENGTH_LONG).show()
                    return@launch
                }
                Ui.chooseSheet(requireContext(), getString(com.familyrecipes.android.R.string.batch_action_share_friend), friends.map { it.first }) { picked ->
                    val (_, friendId) = friends.getOrNull(picked.firstOrNull() ?: return@chooseSheet) ?: return@chooseSheet
                    viewLifecycleOwner.lifecycleScope.launch {
                        var ok = 0; var fail = 0
                        chosen.forEach { recipe ->
                            runCatching {
                                ApiClient.getService().shareRecipeToUser(requireNotNull(recipe.id), mapOf("user_id" to friendId))
                            }.onSuccess { ok++ }.onFailure { fail++ }
                        }
                        Toast.makeText(requireContext(),
                            getString(if (fail == 0) com.familyrecipes.android.R.string.batch_done_count else com.familyrecipes.android.R.string.batch_failed_count, if (fail == 0) ok else fail),
                            Toast.LENGTH_SHORT).show()
                        selecting = false; selectedRecipes.clear(); refreshSelection()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(requireContext(), e)
            }
        }
    }

    private fun shareSelected() {
        shareRecipes(selectedRows(), true)
    }

    private fun shareRecipes(chosen: List<Recipe>, clearSelection: Boolean) {
        if (chosen.isEmpty()) { Toast.makeText(requireContext(), com.familyrecipes.android.R.string.batch_nothing_selected, Toast.LENGTH_SHORT).show(); return }
        if (!com.familyrecipes.android.util.AuthUtil.requireLogin(requireContext())) return
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val groups = Ui.data(ApiClient.getAccountService(LocalStore.account).getGroupsList())
                if (groups.isEmpty()) { Toast.makeText(requireContext(), com.familyrecipes.android.R.string.staple_no_group, Toast.LENGTH_SHORT).show(); return@launch }
                Ui.chooseSheet(requireContext(),
                    if (chosen.size == 1) getString(com.familyrecipes.android.R.string.recipe_action_share) else getString(com.familyrecipes.android.R.string.batch_share_confirm, chosen.size),
                    groups.map { it.name }) { picked ->
                        val index = picked.firstOrNull() ?: return@chooseSheet
                        val groupId = groups.getOrNull(index)?.id ?: return@chooseSheet
                        viewLifecycleOwner.lifecycleScope.launch {
                            var ok = 0; var fail = 0
                            chosen.forEach { recipe ->
                                runCatching {
                                    Ui.data(ApiClient.getAccountService(LocalStore.account).shareRecipeChat(
                                        requireNotNull(recipe.id),
                                        ChatShareRequest(groupId, java.util.UUID.randomUUID().toString())))
                                }.onSuccess { ok++ }.onFailure { fail++ }
                            }
                            val count = if (fail == 0) ok else fail
                            Toast.makeText(requireContext(), getString(if (fail == 0) com.familyrecipes.android.R.string.batch_done_count else com.familyrecipes.android.R.string.batch_failed_count, count), Toast.LENGTH_SHORT).show()
                            if (clearSelection) { selecting = false; selectedRecipes.clear(); refreshSelection() }
                        }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(requireContext(), e)
            }
        }
    }

    private fun deleteSelected() {
        val chosen = selectedRows()
        if (chosen.isEmpty()) { Toast.makeText(requireContext(), com.familyrecipes.android.R.string.batch_nothing_selected, Toast.LENGTH_SHORT).show(); return }
        val owned = chosen.filter { it.canDelete && it.id != null }
        val skipped = chosen.size - owned.size
        if (owned.isEmpty()) { Toast.makeText(requireContext(), getString(com.familyrecipes.android.R.string.batch_delete_skipped, skipped), Toast.LENGTH_SHORT).show(); return }
        androidx.appcompat.app.AlertDialog.Builder(requireContext())
            .setMessage(getString(com.familyrecipes.android.R.string.batch_delete_confirm, owned.size))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    var ok = 0; var fail = 0
                    owned.forEach { recipe ->
                        runCatching { Ui.ok(ApiClient.getService().deleteRecipe(requireNotNull(recipe.id))) }
                            .onSuccess { ok++ }.onFailure { fail++ }
                    }
                    selecting = false; selectedRecipes.clear()
                    val count = if (fail == 0) ok else fail
                    Toast.makeText(requireContext(), getString(if (fail == 0) com.familyrecipes.android.R.string.batch_done_count else com.familyrecipes.android.R.string.batch_failed_count, count), Toast.LENGTH_SHORT).show()
                    if (skipped > 0) Toast.makeText(requireContext(), getString(com.familyrecipes.android.R.string.batch_delete_skipped, skipped), Toast.LENGTH_LONG).show()
                    refreshSelection(); load()
                }
            }.show()
    }

    fun currentQuery():String=keyword

    override fun performSearch(keyword: String) {
        search.setText(keyword)
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && ::list.isInitialized && cacheReady && loadedContext!=contextKey) load()
    }

    override fun onDestroyView() {
        if(::scroll.isInitialized)scrollPosition=scroll.scrollY
        job?.cancel()
        super.onDestroyView()
    }
}
