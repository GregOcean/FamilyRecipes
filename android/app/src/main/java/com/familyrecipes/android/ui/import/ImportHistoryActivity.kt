package com.familyrecipes.android.ui.import

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.UiStrings
import com.familyrecipes.android.ui.recipe.RecipeDetailActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 导入历史：只看自己导入过的菜谱，点开可继续修改，也可标记已看过。 */
class ImportHistoryActivity : AppCompatActivity() {
    private var onlyPending = false
    override fun onCreate(state: Bundle?) { super.onCreate(state) }
    override fun onResume() { super.onResume(); draw() }

    private fun draw() {
        val root = Ui.box(this)
        setContentView(Ui.scroll(this, root))
        root.addView(Ui.back(this) { finish() })
        root.addView(Ui.text(this, UiStrings.s(R.string.import_history_title), 24f, true))
        root.addView(Ui.text(this, UiStrings.s(R.string.import_history_subtitle), 14f))
        root.addView(Ui.button(this, UiStrings.s(if (onlyPending) R.string.import_filter_all else R.string.import_filter_pending)) {
            onlyPending = !onlyPending; draw()
        })
        lifecycleScope.launch {
            try {
                val rows = Ui.data(ApiClient.getService().importHistory(if (onlyPending) "imported" else null))
                if (rows.isEmpty()) {
                    root.addView(Ui.text(this@ImportHistoryActivity, UiStrings.s(R.string.import_history_empty)))
                    return@launch
                }
                rows.forEach { row ->
                    val status = when (row.status) {
                        "imported" -> UiStrings.s(R.string.import_status_imported)
                        "reviewed" -> UiStrings.s(R.string.import_status_reviewed)
                        "skipped" -> UiStrings.s(R.string.import_status_skip_short)
                        else -> UiStrings.s(R.string.import_status_failed_short)
                    }
                    val time = (row.createdAt ?: "").replace("T", " ").take(16)
                    root.addView(Ui.entry(this@ImportHistoryActivity,
                        row.name.ifBlank { UiStrings.s(R.string.import_untitled) }, "$status · $time",
                        if (row.recipeId != null) R.drawable.ic_book_outline else R.drawable.ic_history) {
                        if (row.recipeId != null) {
                            lifecycleScope.launch {
                                runCatching { ApiClient.getService().markImportReviewed(row.id) }
                            }
                            startActivity(Intent(this@ImportHistoryActivity, RecipeDetailActivity::class.java)
                                .putExtra("recipe_id", row.recipeId))
                        } else {
                            AlertDialog.Builder(this@ImportHistoryActivity)
                                .setMessage(if (row.status == "skipped") UiStrings.s(R.string.import_skip_message) else (row.error ?: status))
                                .setPositiveButton(android.R.string.ok, null).show()
                        }
                    })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                root.addView(Ui.text(this@ImportHistoryActivity, Ui.errorMessage(this@ImportHistoryActivity, e), 14f))
            }
        }
    }
}
