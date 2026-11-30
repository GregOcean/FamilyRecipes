package com.familyrecipes.android.ui.meal

import com.familyrecipes.android.ui.design.UiStrings
import android.content.Intent
import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.data.local.*
import com.familyrecipes.android.data.model.*
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.google.gson.Gson
import kotlinx.coroutines.*

class MealFragment : Fragment() {
    private lateinit var list: LinearLayout
    private lateinit var drafts: LinearLayout
    private lateinit var heading: TextView
    private lateinit var composer: LinearLayout
    private lateinit var quickTitle: TextView
    private lateinit var quickInput: EditText
    private lateinit var quickSend: com.google.android.material.button.MaterialButton
    private var quickBusy = false
    private var tab = "prep"
    private var job: Job? = null

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        tab = if ((s?.getString("tab") ?: tab) == "order") "order" else "prep"
        val swipe = com.familyrecipes.android.ui.design.SwipeTabLayout(requireContext())
        val root = Ui.box(requireContext(),12)
        swipe.addView(root, FrameLayout.LayoutParams(-1, -1))
        swipe.onSwipeLeft = { if (tab == "prep") switchBySwipe("order") }
        swipe.onSwipeRight = { if (tab == "order") switchBySwipe("prep") }
        composer = buildOrderComposer()
        root.addView(composer)
        val section=Ui.row(requireContext())
        heading=Ui.text(requireContext(),UiStrings.s(com.familyrecipes.android.R.string.ui_e92d29c51a),17f,true)
        section.addView(heading,LinearLayout.LayoutParams(0,-2,1f))
        root.addView(section)
        list = Ui.box(requireContext(), 0)
        drafts = Ui.box(requireContext(), 0)
        val content=Ui.box(requireContext(),0)
        content.addView(list);content.addView(drafts)
        root.addView(Ui.scroll(requireContext(), content), LinearLayout.LayoutParams(-1, 0, 1f))
        return swipe
    }

    private fun switchBySwipe(value: String) {
        if (tab == value) return
        val host = activity as? com.familyrecipes.android.ui.MainActivity
        if (host != null) host.switchMealTab(value) else showTab(value)
    }

    /**
     * 点菜默认只保留一个自由输入框，输入后即可转发到群。
     */
    private fun buildOrderComposer(): LinearLayout {
        val ctx = requireContext()
        return Ui.card(ctx).apply {
            val topRow = Ui.row(ctx)
            quickTitle = Ui.text(ctx, getString(if (tab == "prep") com.familyrecipes.android.R.string.meal_quick_prep_title else com.familyrecipes.android.R.string.meal_quick_order_title), 20f, true)
            topRow.addView(
                quickTitle,
                LinearLayout.LayoutParams(0, -2, 1f))
            topRow.addView(
                Ui.button(ctx, getString(com.familyrecipes.android.R.string.menu_detail_edit), false) { openDetails() }.apply {
                    textSize = 13f
                    minHeight = ctx.dp(36)
                    minimumHeight = ctx.dp(36)
                    insetTop = 0
                    insetBottom = 0
                    setPadding(ctx.dp(8), 0, ctx.dp(8), 0)
                },
                LinearLayout.LayoutParams(-2, ctx.dp(40)))
            addView(topRow)
            quickInput = Ui.field(ctx, getString(if (tab == "prep") com.familyrecipes.android.R.string.meal_quick_prep_hint else com.familyrecipes.android.R.string.meal_quick_order_hint), multi = true).apply {
                minLines = 2
                maxLines = 4
                setPadding(ctx.dp(12), ctx.dp(10), ctx.dp(12), ctx.dp(10))
            }
            addView(quickInput, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(8) })
            quickSend = Ui.button(ctx, getString(com.familyrecipes.android.R.string.meal_quick_send), true) { sendQuickOrder() }
            val actions=Ui.row(ctx)
            actions.addView(
                Ui.button(ctx,getString(com.familyrecipes.android.R.string.menu_save)){sendQuickOrder(false)},
                LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd = ctx.dp(4) })
            actions.addView(quickSend,LinearLayout.LayoutParams(0,-2,1f).apply { marginStart = ctx.dp(4) })
            addView(actions, LinearLayout.LayoutParams(-1,-2).apply { topMargin = ctx.dp(8) })
        }
    }

    private fun openDetails() {
        val text = if (::quickInput.isInitialized) quickInput.text.toString().trim() else ""
        startActivity(Intent(requireContext(), MealEditorActivity::class.java).apply {
            putExtra("kind", tab)
            if (text.isNotBlank()) putExtra("prefill_text", text)
        })
    }

    private fun sendQuickOrder(share:Boolean=true) {
        if (quickBusy) return
        val text = quickInput.text.toString().trim()
        if (text.isBlank()) {
            Toast.makeText(requireContext(), getString(com.familyrecipes.android.R.string.meal_quick_empty), Toast.LENGTH_SHORT).show()
            return
        }
        val kitchen = PreferenceManager.currentKitchenId
        if (kitchen == null) {
            Toast.makeText(requireContext(), getString(com.familyrecipes.android.R.string.ui_eb006cd6f1), Toast.LENGTH_SHORT).show()
            return
        }
        val dishes = parseQuickDishes(text)
        val title = text.lineSequence().firstOrNull()?.trim().orEmpty().take(80).ifBlank { text.take(80) }
        val next = MealDefaults.next(java.time.LocalDateTime.now())
        quickBusy = true
        quickSend.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val saved = Ui.data(
                    ApiClient.getService().saveMeal(
                        MealArrangement(
                            kitchenId = kitchen,
                            kind = tab,
                            title = title,
                            mealDate = next.date.toString(),
                            meal = next.meal,
                            dishes = dishes)))
                if(!share){quickInput.setText("");load();return@launch}
                val groups = Ui.data(ApiClient.getService().getGroupsList())
                when {
                    groups.isEmpty() -> Toast.makeText(
                        requireContext(), getString(com.familyrecipes.android.R.string.review_saved_no_group), Toast.LENGTH_LONG).show()
                    groups.size == 1 -> shareAndFinish(saved.id!!, groups.first().id!!)
                    else -> androidx.appcompat.app.AlertDialog.Builder(requireContext())
                        .setTitle(getString(com.familyrecipes.android.R.string.meal_group_pick))
                        .setItems(groups.map { it.name }.toTypedArray()) { _, index ->
                            viewLifecycleOwner.lifecycleScope.launch {
                                try { shareAndFinish(saved.id!!, groups[index].id!!) }
                                catch (e: CancellationException) { throw e }
                                catch (e: Exception) { Ui.toast(requireContext(), e) }
                            }
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
                if (groups.isNotEmpty()) load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(requireContext(), e)
            } finally {
                quickBusy = false
                if (::quickSend.isInitialized) quickSend.isEnabled = true
            }
        }
    }

    private suspend fun shareAndFinish(mealId: Long, groupId: Long) {
        Ui.data(ApiClient.getService().shareMeal(mealId, ChatShareRequest(groupId)))
        if (!isAdded) return
        Toast.makeText(requireContext(), getString(com.familyrecipes.android.R.string.ui_54bba45c94), Toast.LENGTH_SHORT).show()
        quickInput.setText("")
    }

    /** 发给没装 App、没注册的家人：打开就是菜单和采购清单。 */
    private fun shareWithFamily(mealId: Long, title: String) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val share = Ui.data(ApiClient.getService().publicShareMeal(mealId))
                if (!isAdded) return@launch
                val url = publicWebUrl() + share.path
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, title)
                    putExtra(
                        Intent.EXTRA_TEXT,
                        getString(com.familyrecipes.android.R.string.meal_share_family_message, title, url))
                }
                startActivity(Intent.createChooser(send, getString(com.familyrecipes.android.R.string.meal_share_family)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(requireContext(), Ui.errorMessage(requireContext(), e), Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** 生产环境 API 是 api.familyrecipes.live，分享页在 familyrecipes.live；本地调试保持原地址。 */
    private fun publicWebUrl(): String {
        var base = PreferenceManager.baseUrl.trimEnd('/')
        if (base.endsWith("/api")) base = base.dropLast(4)
        return base.replace("://api.", "://")
    }

    /** 把自由输入拆成菜品：支持换行、顿号、逗号和分号分隔。 */
    private fun parseQuickDishes(text: String): List<MealDish> {
        val names = text.lines()
            .flatMap { line -> line.split('、', '，', ',', '；', ';') }
            .map { it.trim().removePrefix("-").trim() }
            .filter { it.isNotBlank() }
            .map { it.take(100) }
            .distinct()
            .take(30)
        return (if (names.isEmpty()) listOf(text.take(80)) else names).map { MealDish(name = it) }
    }

    override fun onSaveInstanceState(b: Bundle) {
        super.onSaveInstanceState(b)
        b.putString("tab", tab)
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) load()
    }

    fun currentTab(): String = tab

    fun showTab(value:String) { tab=if(value=="prep")"prep" else "order";load() }

    private fun refreshComposerCopy() {
        if (!::quickTitle.isInitialized) return
        val prep = tab == "prep"
        quickTitle.text = getString(
            if (prep) com.familyrecipes.android.R.string.meal_quick_prep_title
            else com.familyrecipes.android.R.string.meal_quick_order_title)
        quickInput.hint = getString(
            if (prep) com.familyrecipes.android.R.string.meal_quick_prep_hint
            else com.familyrecipes.android.R.string.meal_quick_order_hint)
    }

    private fun load() {
        if (!::list.isInitialized) return
        refreshComposerCopy()
        composer.visibility = View.VISIBLE
        heading.text=getString(com.familyrecipes.android.R.string.menu_list)
        job?.cancel()
        val kind=tab
        val account=LocalStore.account
        val kitchen=PreferenceManager.currentKitchenId
        drafts.removeAllViews()
        job =
            viewLifecycleOwner.lifecycleScope.launch {
                launch { loadDrafts(kind,account,kitchen) }
                try {
                    list.removeAllViews()
                    list.addView(Ui.text(requireContext(), UiStrings.s(com.familyrecipes.android.R.string.ui_fb4ca1cf1b)))
                    run {
                        val rows =
                            Ui.data(ApiClient.getService().meals(kitchen ?: error(UiStrings.s(com.familyrecipes.android.R.string.ui_eb006cd6f1))))
                        if(account!=LocalStore.account || kitchen!=PreferenceManager.currentKitchenId)return@launch
                        list.removeAllViews()
                        val visible = rows.filter { it.kind == kind }
                        visible.forEach { m ->
                            val ctx = requireContext()
                            val card = Ui.card(ctx).apply { setPadding(ctx.dp(14), ctx.dp(10), ctx.dp(14), ctx.dp(10)) }
                            val head = Ui.row(ctx)
                            head.addView(
                                Ui.text(ctx, m.title, 17f, true).apply {
                                    maxLines = 1
                                    ellipsize = android.text.TextUtils.TruncateAt.END
                                },
                                LinearLayout.LayoutParams(0, -2, 1f))
                            if (m.ownerId == PreferenceManager.userId) {
                                head.addView(
                                    Ui.button(ctx, getString(com.familyrecipes.android.R.string.meal_share_family), false) {
                                        shareWithFamily(m.id!!, m.title)
                                    }.apply {
                                        textSize = 12f
                                        minHeight = ctx.dp(32)
                                        minimumHeight = ctx.dp(32)
                                        insetTop = 0
                                        insetBottom = 0
                                        setPadding(ctx.dp(8), 0, ctx.dp(8), 0)
                                    },
                                    LinearLayout.LayoutParams(-2, ctx.dp(34)).apply { marginStart = ctx.dp(8) })
                            }
                            card.addView(head)
                            val meta = listOfNotNull(
                                m.mealDate,
                                m.meal?.takeIf { it.isNotBlank() }?.let { UiStrings.domain(it) },
                                if (kind == "prep" && m.shopping.isNotEmpty())
                                    UiStrings.f(com.familyrecipes.android.R.string.my_shopping_count, m.shopping.size)
                                else null
                            ).joinToString(" · ")
                            if (meta.isNotBlank())
                                card.addView(Ui.text(ctx, meta, 12f).apply {
                                    setTextColor(Ui.muted)
                                    setPadding(0, 0, 0, 2)
                                })
                            val extraDishes = m.dishes.map { it.name }.filterNot { it.equals(m.title, ignoreCase = true) }
                            if (extraDishes.isNotEmpty())
                                card.addView(Ui.text(ctx, extraDishes.joinToString("、"), 14f).apply {
                                    maxLines = 2
                                    ellipsize = android.text.TextUtils.TruncateAt.END
                                    setPadding(0, 2, 0, 0)
                                })
                            card.setOnClickListener {
                                startActivity(
                                    Intent(ctx, MealEditorActivity::class.java)
                                        .putExtra("meal_id", m.id)
                                        .putExtra("kind", m.kind))
                            }
                            list.addView(card)
                        }
                        if (visible.isEmpty())
                            list.addView(
                                Ui.text(
                                    requireContext(),
                                    getString(com.familyrecipes.android.R.string.menu_empty)))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    list.removeAllViews()
                    list.addView(Ui.button(requireContext(), Ui.errorMessage(requireContext(),e)) { load() })
                }
            }
    }

    private suspend fun loadDrafts(kind:String,account:String,kitchen:Long?) {
        try {
            DraftWrites.flush()
            val records=LocalStore.instance.records().list(account,"draft").filter { d ->
                d.key.startsWith("meal:") && runCatching {
                    val meal=Gson().fromJson(d.json,MealArrangement::class.java)
                    (meal.kitchenId==null || meal.kitchenId==kitchen) && (meal.kind ?: "order")==kind
                }.getOrDefault(false)
            }
            if(account!=LocalStore.account || kitchen!=PreferenceManager.currentKitchenId)return
            if(records.isNotEmpty())drafts.addView(Ui.text(requireContext(),getString(com.familyrecipes.android.R.string.ui_22b4334f91)+" · "+records.size,15f,true).apply{setPadding(0,requireContext().dp(8),0,requireContext().dp(4))})
            records.forEach { d ->
                val title=runCatching {Gson().fromJson(d.json,com.google.gson.JsonObject::class.java).get("title")?.asString}.getOrNull().orEmpty()
                val card=Ui.card(requireContext()).apply {setPadding(requireContext().dp(14),requireContext().dp(2),requireContext().dp(8),requireContext().dp(2))}
                val row=Ui.row(requireContext())
                val entry=LinearLayout(requireContext()).apply {orientation=LinearLayout.VERTICAL;setPadding(requireContext().dp(2),0,requireContext().dp(8),0);isFocusable=true}
                entry.addView(Ui.text(requireContext(),title.ifBlank{getString(com.familyrecipes.android.R.string.ui_91b34afa6c)},15f,true).apply{setPadding(0,requireContext().dp(2),0,0);maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END})
                entry.addView(Ui.text(requireContext(),getString(com.familyrecipes.android.R.string.meal_continue_draft)+" ›",12f).apply{setTextColor(Ui.blue);setPadding(0,0,0,requireContext().dp(2))})
                entry.setOnClickListener {startActivity(Intent(requireContext(),MealEditorActivity::class.java).putExtra("draft_key",d.key))}
                row.addView(entry,LinearLayout.LayoutParams(0,-2,1f))
                val remove=Ui.text(requireContext(),getString(com.familyrecipes.android.R.string.draft_delete),13f).apply{
                    setTextColor(Ui.muted)
                    gravity=android.view.Gravity.CENTER
                    setPadding(requireContext().dp(12),requireContext().dp(8),requireContext().dp(6),requireContext().dp(8))
                    minimumHeight=requireContext().dp(40)
                    isClickable=true
                    contentDescription=getString(com.familyrecipes.android.R.string.draft_delete)
                    setOnClickListener {
                        androidx.appcompat.app.AlertDialog.Builder(requireContext()).setMessage(com.familyrecipes.android.R.string.draft_delete_confirm)
                            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok){_,_->
                                viewLifecycleOwner.lifecycleScope.launch {DraftWrites.clear(account,d.key);if(account==LocalStore.account)load()}
                            }.show()
                    }
                }
                row.addView(remove,LinearLayout.LayoutParams(-2,-2).apply{gravity=android.view.Gravity.CENTER_VERTICAL})
                card.addView(row)
                drafts.addView(card)
            }
        }catch(e:CancellationException){throw e}catch(e:Exception){drafts.addView(Ui.button(requireContext(),Ui.errorMessage(requireContext(),e)){load()})}
    }

    override fun onDestroyView() {
        job?.cancel()
        super.onDestroyView()
    }
}
