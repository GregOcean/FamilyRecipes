package com.familyrecipes.android.ui.importer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.model.ImportResult
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.UiStrings
import com.familyrecipes.android.ui.recipe.RecipeDetailActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File

/** 批量导入：仅导入标准 JSON 文件；提供一键复制 AI 转换提示词将任意表格/笔记转为 JSON。 */
class ImportActivity : AppCompatActivity() {
    private lateinit var root: LinearLayout
    private lateinit var resultBox: LinearLayout
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { upload(it) }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        draw()
    }

    private fun draw() {
        root = Ui.box(this)
        setContentView(Ui.scroll(this, root))
        val header = Ui.row(this)
        header.addView(Ui.back(this) { finish() })
        header.addView(Ui.text(this, UiStrings.s(R.string.import_title), 20f, true),
            LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(header)

        val mainCard = Ui.card(this)
        mainCard.addView(Ui.text(this, UiStrings.s(R.string.import_subtitle), 13.5f).apply {
            setTextColor(Ui.muted)
            setPadding(0, 0, 0, (10 * resources.displayMetrics.density).toInt())
        })
        mainCard.addView(Ui.button(this, UiStrings.s(R.string.import_pick_file), true) {
            picker.launch(arrayOf("*/*"))
        })
        val promptRow = Ui.row(this)
        val gap = (8 * resources.displayMetrics.density).toInt()
        promptRow.addView(
            Ui.tonalButton(this, UiStrings.s(R.string.import_copy_prompt)) { copyAiPrompt() }
                .apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = gap / 2 } }
        )
        promptRow.addView(
            Ui.button(this, UiStrings.s(R.string.import_format_help)) { showFormatHelp() }
                .apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = gap / 2 } }
        )
        mainCard.addView(promptRow)
        root.addView(mainCard)

        val historyCard = Ui.groupCard(this).apply {
            addView(Ui.groupRow(this@ImportActivity, UiStrings.s(R.string.import_history_title), "", R.drawable.ic_history, showDivider = false) {
                startActivity(Intent(this@ImportActivity, ImportHistoryActivity::class.java))
            })
        }
        root.addView(historyCard)

        resultBox = Ui.box(this, 0)
        root.addView(resultBox)
    }

    private fun copyAiPrompt() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("recipe_import_ai_prompt", UiStrings.s(R.string.import_ai_prompt)))
        Toast.makeText(this, UiStrings.s(R.string.import_prompt_copied), Toast.LENGTH_LONG).show()
    }

    private fun upload(uri: Uri) {
        val name = displayName(uri)
        val file = File(cacheDir, "import-${System.currentTimeMillis()}-${name.replace(Regex("[^\\w.\\-一-龥]"), "_")}")
        try {
            contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } }
                ?: throw IllegalStateException(UiStrings.s(R.string.file_read_failed))
        } catch (e: Exception) {
            file.delete()
            Ui.toast(this, e); return
        }
        resultBox.removeAllViews()
        resultBox.addView(Ui.text(this, UiStrings.s(R.string.import_uploading), 14f))
        lifecycleScope.launch {
            try {
                val part = MultipartBody.Part.createFormData("file", name,
                    file.asRequestBody("application/json".toMediaTypeOrNull()))
                val currentKitchenId = com.familyrecipes.android.data.local.PreferenceManager.currentKitchenId
                val response = ApiClient.getService().importRecipes(part, currentKitchenId)
                val result = Ui.data(response)
                render(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                resultBox.removeAllViews()
                resultBox.addView(Ui.text(this@ImportActivity, Ui.errorMessage(this@ImportActivity, e), 14f))
            } finally {
                file.delete()
            }
        }
    }

    private fun render(result: ImportResult) {
        resultBox.removeAllViews()
        resultBox.addView(Ui.text(this,
            UiStrings.f(R.string.import_result_summary, result.imported, result.skipped, result.failed),
            16f, true))
        if (result.items.isEmpty()) {
            resultBox.addView(Ui.text(this, UiStrings.s(R.string.import_result_empty), 14f)); return
        }
        resultBox.addView(Ui.text(this, UiStrings.s(R.string.import_result_detail), 14f))
        result.items.take(60).forEach { item ->
            val label = when (item.status) {
                "imported" -> UiStrings.s(R.string.import_status_imported)
                "skipped" -> UiStrings.s(R.string.import_status_skipped)
                else -> UiStrings.f(R.string.import_status_failed, item.error ?: "")
            }
            resultBox.addView(Ui.entry(this, item.name.ifBlank { UiStrings.s(R.string.import_untitled) }, label, R.drawable.ic_book_outline) {
                if (item.recipeId != null) startActivity(
                    Intent(this, RecipeDetailActivity::class.java)
                        .putExtra("recipe_id", item.recipeId))
                else AlertDialog.Builder(this).setMessage(
                    if (item.status == "skipped") UiStrings.s(R.string.import_skip_message) else (item.error ?: label))
                    .setPositiveButton(android.R.string.ok, null).show()
            })
        }
        if (!result.batchId.isNullOrBlank()) {
            resultBox.addView(Ui.button(this, UiStrings.s(R.string.import_view_this_batch), true) {
                startActivity(Intent(this, ImportHistoryActivity::class.java)
                    .putExtra(ImportHistoryActivity.EXTRA_BATCH_ID, result.batchId))
            })
        }
        resultBox.addView(Ui.button(this, UiStrings.s(R.string.import_view_history)) {
            startActivity(Intent(this, ImportHistoryActivity::class.java))
        })
    }

    private fun displayName(uri: Uri): String {
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0)
            }
        }
        return "import.json"
    }

    private fun showFormatHelp() {
        val box = Ui.box(this, 8)
        val promptText = Ui.text(this, UiStrings.s(R.string.import_ai_prompt), 13f).apply {
            setTextIsSelectable(true)
        }
        box.addView(promptText)
        AlertDialog.Builder(this)
            .setTitle(UiStrings.s(R.string.import_format_help))
            .setView(Ui.scroll(this, box))
            .setPositiveButton(UiStrings.s(R.string.import_copy_prompt)) { _, _ -> copyAiPrompt() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
