package com.familyrecipes.android.ui.importer

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.LocalStore
import com.familyrecipes.android.data.model.ImportBatchSummary
import com.familyrecipes.android.data.model.ImportHistoryRow
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.familyrecipes.android.ui.design.UiStrings
import com.familyrecipes.android.ui.recipe.RecipeDetailActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 导入历史二级浏览：
 * - 一级（无 EXTRA_BATCH_ID）：每次历史导入的基本信息列表（文件名、时间、厨房、导入/跳过/失败统计、菜名预览），也可直接整批删除；
 * - 二级（带 EXTRA_BATCH_ID）：该次导入的基本信息 + 实际菜单列表，支持按待整理筛选、逐条查看编辑、或整批删除该次导入。
 */
class ImportHistoryActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_BATCH_ID = "batch_id"
    }

    private var batchId: String? = null
    private var onlyPending = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        batchId = intent.getStringExtra(EXTRA_BATCH_ID)?.takeIf { it.isNotBlank() }
    }

    override fun onResume() {
        super.onResume()
        draw()
    }

    private fun draw() {
        val id = batchId
        if (id == null) drawBatchList() else drawBatchDetail(id)
    }

    // ---------- 一级页面：每次导入批次列表 ----------

    private fun drawBatchList() {
        val root = Ui.box(this)
        setContentView(Ui.scroll(this, root))
        root.addView(Ui.back(this) { finish() })
        root.addView(Ui.text(this, UiStrings.s(R.string.import_history_title), 24f, true))
        root.addView(Ui.text(this, UiStrings.s(R.string.import_batches_subtitle), 14f).apply { setTextColor(Ui.muted) })

        lifecycleScope.launch {
            try {
                val batches = Ui.data(ApiClient.getService().importBatches())
                if (batches.isEmpty()) {
                    root.addView(Ui.text(this@ImportHistoryActivity, UiStrings.s(R.string.import_history_empty)))
                    return@launch
                }
                batches.forEach { batch ->
                    root.addView(buildBatchCard(batch), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                root.addView(Ui.text(this@ImportHistoryActivity, Ui.errorMessage(this@ImportHistoryActivity, e), 14f))
            }
        }
    }

    private fun buildBatchCard(batch: ImportBatchSummary): LinearLayout {
        val card = Ui.card(this).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener {
                startActivity(Intent(this@ImportHistoryActivity, ImportHistoryActivity::class.java)
                    .putExtra(EXTRA_BATCH_ID, batch.batchId))
            }
        }
        val header = Ui.row(this)
        val title = batch.sourceName?.takeIf { it.isNotBlank() } ?: UiStrings.s(R.string.import_batch_unnamed)
        header.addView(Ui.text(this, title, 17f, true).apply { setPadding(0, 0, 0, 0) },
            LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(Ui.pillButton(this, UiStrings.s(R.string.import_batch_delete_short)) {
            confirmDeleteBatch(batch, finishAfterDelete = false)
        }.apply {
            setTextColor(getColor(R.color.error))
        })
        card.addView(header)

        val timeAndKitchen = buildList {
            batch.createdAt?.takeIf { it.isNotBlank() }?.let { add(it) }
            batch.kitchenName?.takeIf { it.isNotBlank() }?.let { add(UiStrings.kitchenName(it)) }
        }.joinToString(" · ")
        if (timeAndKitchen.isNotEmpty()) {
            card.addView(Ui.text(this, timeAndKitchen, 13f).apply {
                setTextColor(Ui.muted)
                setPadding(0, dp(4), 0, 0)
            })
        }

        val statsText = UiStrings.f(
            R.string.import_batch_stats,
            batch.importedCount,
            batch.activeRecipeCount,
            batch.unreviewedCount,
            batch.skippedCount,
            batch.failedCount
        )
        card.addView(Ui.text(this, statsText, 14f).apply {
            setPadding(0, dp(6), 0, 0)
        })

        batch.sampleNames?.takeIf { it.isNotBlank() }?.let { names ->
            val preview = if (batch.totalCount > 3) {
                UiStrings.f(R.string.import_batch_preview_more, names, batch.totalCount)
            } else {
                UiStrings.f(R.string.import_batch_preview, names)
            }
            card.addView(Ui.text(this, preview, 13f).apply {
                setTextColor(Ui.muted)
                setPadding(0, dp(4), 0, 0)
            })
        }
        return card
    }

    // ---------- 二级页面：单次导入详情 + 实际菜单列表 ----------

    private fun drawBatchDetail(targetBatchId: String) {
        val root = Ui.box(this)
        setContentView(Ui.scroll(this, root))
        root.addView(Ui.back(this) { finish() })

        lifecycleScope.launch {
            try {
                val detail = Ui.data(ApiClient.getService().importBatchDetail(
                    targetBatchId,
                    if (onlyPending) "imported" else null
                ))
                val summary = detail.summary
                val title = summary.sourceName?.takeIf { it.isNotBlank() } ?: UiStrings.s(R.string.import_batch_unnamed)
                root.addView(Ui.text(this@ImportHistoryActivity, title, 22f, true))

                val infoCard = Ui.card(this@ImportHistoryActivity)
                val timeAndKitchen = buildList {
                    summary.createdAt?.takeIf { it.isNotBlank() }?.let { add(it) }
                    summary.kitchenName?.takeIf { it.isNotBlank() }?.let { add(UiStrings.kitchenName(it)) }
                }.joinToString(" · ")
                if (timeAndKitchen.isNotEmpty()) {
                    infoCard.addView(Ui.text(this@ImportHistoryActivity, timeAndKitchen, 13f).apply {
                        setTextColor(Ui.muted)
                        setPadding(0, 0, 0, dp(4))
                    })
                }
                infoCard.addView(Ui.text(this@ImportHistoryActivity,
                    UiStrings.f(
                        R.string.import_batch_stats,
                        summary.importedCount,
                        summary.activeRecipeCount,
                        summary.unreviewedCount,
                        summary.skippedCount,
                        summary.failedCount
                    ), 14f).apply { setPadding(0, 0, 0, dp(8)) })

                val actions = Ui.row(this@ImportHistoryActivity)
                actions.addView(Ui.button(this@ImportHistoryActivity,
                    UiStrings.s(if (onlyPending) R.string.import_filter_all else R.string.import_filter_pending)) {
                    onlyPending = !onlyPending
                    drawBatchDetail(targetBatchId)
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })

                val deleteBtn = Ui.button(this@ImportHistoryActivity, UiStrings.s(R.string.import_batch_delete_btn)) {
                    confirmDeleteBatch(summary, finishAfterDelete = true)
                }.apply {
                    val errColor = getColor(R.color.error)
                    setTextColor(errColor)
                    strokeColor = ColorStateList.valueOf(errColor)
                    backgroundTintList = ColorStateList.valueOf(Ui.warm)
                }
                actions.addView(deleteBtn, LinearLayout.LayoutParams(0, -2, 1f))
                infoCard.addView(actions)
                root.addView(infoCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(10) })

                root.addView(Ui.text(this@ImportHistoryActivity, UiStrings.s(R.string.import_batch_dishes_heading), 18f, true))

                if (detail.items.isEmpty()) {
                    root.addView(Ui.text(this@ImportHistoryActivity, UiStrings.s(R.string.import_batch_filter_empty), 14f).apply {
                        setTextColor(Ui.muted)
                    })
                    return@launch
                }

                detail.items.forEach { row ->
                    root.addView(buildDishEntry(row), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                root.addView(Ui.text(this@ImportHistoryActivity, Ui.errorMessage(this@ImportHistoryActivity, e), 14f))
            }
        }
    }

    private fun buildDishEntry(row: ImportHistoryRow) = run {
        val wasDeleted = row.recipeId == null && (row.status == "imported" || row.status == "reviewed")
        val statusLabel = when {
            wasDeleted -> UiStrings.s(R.string.import_status_deleted)
            row.status == "imported" -> UiStrings.s(R.string.import_status_imported)
            row.status == "reviewed" -> UiStrings.s(R.string.import_status_reviewed)
            row.status == "skipped" -> UiStrings.s(R.string.import_status_skipped)
            else -> UiStrings.f(R.string.import_status_failed, row.error ?: "")
        }
        Ui.entry(
            this,
            row.name.ifBlank { UiStrings.s(R.string.import_untitled) },
            statusLabel,
            if (row.recipeId != null) R.drawable.ic_book_outline else R.drawable.ic_history
        ) {
            if (row.recipeId != null) {
                lifecycleScope.launch {
                    runCatching { ApiClient.getService().markImportReviewed(row.id) }
                }
                startActivity(Intent(this, RecipeDetailActivity::class.java)
                    .putExtra("recipe_id", row.recipeId))
            } else {
                val msg = when {
                    wasDeleted -> UiStrings.s(R.string.import_deleted_message)
                    row.status == "skipped" -> row.error?.takeIf { it.isNotBlank() } ?: UiStrings.s(R.string.import_skip_message)
                    else -> row.error ?: statusLabel
                }
                AlertDialog.Builder(this)
                    .setMessage(msg)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }
    }

    private fun confirmDeleteBatch(batch: ImportBatchSummary, finishAfterDelete: Boolean) {
        val title = batch.sourceName?.takeIf { it.isNotBlank() } ?: UiStrings.s(R.string.import_batch_unnamed)
        AlertDialog.Builder(this)
            .setTitle(UiStrings.s(R.string.import_batch_delete_confirm_title))
            .setMessage(UiStrings.f(R.string.import_batch_delete_confirm_msg, title, batch.activeRecipeCount))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(UiStrings.s(R.string.import_batch_delete_btn)) { _, _ ->
                performDeleteBatch(batch.batchId, finishAfterDelete)
            }
            .show()
    }

    private fun performDeleteBatch(targetBatchId: String, finishAfterDelete: Boolean) {
        lifecycleScope.launch {
            try {
                val res = Ui.data(ApiClient.getService().deleteImportBatch(targetBatchId))
                val account = LocalStore.account
                val records = LocalStore.instance.records()
                val lang = ApiClient.contentLanguage()
                res.recipeIds.forEach { id ->
                    runCatching { records.delete(account, "recipe_detail", "$id:$lang") }
                    runCatching { records.delete(account, "recipe_history", id.toString()) }
                }
                Toast.makeText(
                    this@ImportHistoryActivity,
                    UiStrings.f(R.string.import_batch_deleted_toast, res.deletedRecipes),
                    Toast.LENGTH_LONG
                ).show()
                setResult(RESULT_OK)
                if (finishAfterDelete) finish() else draw()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@ImportHistoryActivity, e)
            }
        }
    }
}
