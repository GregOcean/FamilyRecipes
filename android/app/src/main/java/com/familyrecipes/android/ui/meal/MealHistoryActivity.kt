package com.familyrecipes.android.ui.meal

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.LocalStore
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.MealArrangement
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.familyrecipes.android.ui.design.UiStrings
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 往期与全部点菜/备菜记录（从冰箱门右上角「往期」进入，保留完整草稿与历史查阅）。 */
class MealHistoryActivity : AppCompatActivity() {
    private lateinit var listHost: LinearLayout
    private lateinit var draftsHost: LinearLayout
    private var filterKind: String = "all"
    private var job: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        filterKind = savedInstanceState?.getString("filter") ?: "all"
        val root = Ui.box(this)
        val top = Ui.row(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(Ui.back(this) { finish() })
        top.addView(
            Ui.text(this, getString(R.string.fridge_history_title), 19f, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        root.addView(top)

        val filterRow = Ui.row(this).apply { setPadding(0, dp(4), 0, dp(8)) }
        val tabs = listOf(
            "all" to getString(R.string.ui_a8b0c20416),
            "order" to getString(R.string.ui_d85522beda),
            "prep" to getString(R.string.ui_90e2746c75)
        )
        fun refreshTabs() {
            filterRow.removeAllViews()
            tabs.forEach { (key, label) ->
                val active = filterKind == key
                filterRow.addView(
                    Ui.button(this, label, active) {
                        if (filterKind != key) {
                            filterKind = key
                            refreshTabs()
                            load()
                        }
                    }.apply {
                        minHeight = dp(36)
                        minimumHeight = dp(36)
                        textSize = 13f
                    },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) }
                )
            }
        }
        refreshTabs()
        root.addView(filterRow)

        draftsHost = Ui.box(this, 0)
        listHost = Ui.box(this, 0)
        val body = Ui.box(this, 0).apply {
            addView(draftsHost)
            addView(listHost)
        }
        root.addView(Ui.scroll(this, body), LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("filter", filterKind)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        job?.cancel()
        val account = LocalStore.account
        val kitchen = PreferenceManager.currentKitchenId
        draftsHost.removeAllViews()
        listHost.removeAllViews()
        if (kitchen == null) {
            listHost.addView(Ui.text(this, getString(R.string.ui_eb006cd6f1)))
            return
        }
        listHost.addView(Ui.text(this, getString(R.string.ui_fb4ca1cf1b)))
        job = lifecycleScope.launch {
            launch { loadDrafts(account, kitchen) }
            try {
                val all = Ui.data(ApiClient.getService().meals(kitchen))
                val rows = if (filterKind == "all") all else all.filter { it.kind == filterKind }
                listHost.removeAllViews()
                if (rows.isEmpty()) {
                    listHost.addView(Ui.text(this@MealHistoryActivity, getString(R.string.menu_empty)))
                } else {
                    rows.forEach { meal ->
                        val card = Ui.card(this@MealHistoryActivity).apply {
                            isClickable = true
                            isFocusable = true
                            setOnClickListener {
                                startActivity(
                                    Intent(this@MealHistoryActivity, MealEditorActivity::class.java)
                                        .putExtra("meal_id", meal.id)
                                )
                            }
                        }
                        val kindBadge = if (meal.kind == "prep") getString(R.string.ui_90e2746c75) else getString(R.string.ui_d85522beda)
                        val whenLabel = listOfNotNull(
                            meal.mealDate?.takeIf { it.isNotBlank() },
                            meal.meal?.takeIf { it.isNotBlank() }?.let { UiStrings.domain(it) }
                        ).joinToString(" · ")
                        card.addView(
                            Ui.text(
                                this@MealHistoryActivity,
                                "[$kindBadge] ${meal.title}" + if (whenLabel.isNotBlank()) " ($whenLabel)" else "",
                                16f,
                                true
                            )
                        )
                        val dishNames = meal.dishes.joinToString("、") {
                            if (it.cooked) "${it.name} ✓" else it.name
                        }
                        if (dishNames.isNotBlank()) {
                            card.addView(Ui.text(this@MealHistoryActivity, dishNames, 14f).apply {
                                setTextColor(Ui.muted)
                            })
                        }
                        if (meal.kind == "prep" && meal.id != null) {
                            val actions = Ui.row(this@MealHistoryActivity).apply { gravity = Gravity.END }
                            actions.addView(Ui.pillButton(this@MealHistoryActivity, getString(R.string.meal_share_family)) {
                                sharePublic(meal.id, meal.title)
                            })
                            card.addView(actions)
                        }
                        listHost.addView(card)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                listHost.removeAllViews()
                listHost.addView(Ui.text(this@MealHistoryActivity, Ui.errorMessage(this@MealHistoryActivity, e)))
            }
        }
    }

    private suspend fun loadDrafts(account: String, kitchen: Long) {
        val gson = Gson()
        val items = LocalStore.instance.records().list(account, "draft")
            .filter { it.key.startsWith("meal:") }
            .mapNotNull { record ->
                val parsed = runCatching { gson.fromJson(record.json, MealArrangement::class.java) }.getOrNull()
                if (parsed == null) null else record to parsed
            }
            .filter { (_, m) ->
                (m.kitchenId == null || m.kitchenId == kitchen) &&
                    (filterKind == "all" || m.kind == filterKind) &&
                    (m.dishes.isNotEmpty() || m.shopping.isNotEmpty())
            }
        draftsHost.removeAllViews()
        if (items.isEmpty()) return
        draftsHost.addView(Ui.sectionHeader(this, getString(R.string.ui_22b4334f91)))
        items.forEach { (record, m) ->
            draftsHost.addView(
                Ui.entry(
                    this,
                    m.title.ifBlank { getString(R.string.ui_91b34afa6c) },
                    m.dishes.joinToString("、") { it.name },
                    R.drawable.ic_ui_draft
                ) {
                    startActivity(
                        Intent(this, MealEditorActivity::class.java).putExtra("draft_key", record.key)
                    )
                }
            )
        }
    }

    private fun sharePublic(mealId: Long, title: String) {
        lifecycleScope.launch {
            try {
                val share = Ui.data(ApiClient.getService().publicShareMeal(mealId))
                val url = ApiClient.publicShareUrl(share.path)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, title)
                    putExtra(Intent.EXTRA_TEXT, getString(R.string.meal_share_family_message, title, url))
                }
                startActivity(Intent.createChooser(send, getString(R.string.meal_share_family)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@MealHistoryActivity, Ui.errorMessage(this@MealHistoryActivity, e), Toast.LENGTH_SHORT).show()
            }
        }
    }
}
