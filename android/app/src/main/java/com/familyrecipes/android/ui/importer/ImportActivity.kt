package com.familyrecipes.android.ui.importer

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.LinearLayout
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

/** 批量导入：选一个 JSON/CSV/TSV/TXT → 解析成菜谱 → 导入历史。 */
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
        root.addView(Ui.back(this) { finish() })
        root.addView(Ui.text(this, UiStrings.s(R.string.import_title), 24f, true))
        root.addView(Ui.text(this, UiStrings.s(R.string.import_subtitle), 14f))
        root.addView(Ui.button(this, UiStrings.s(R.string.import_pick_file), true) {
            // 部分国产 ROM / 微信下载的 .json/.csv/.tsv 会带非标 MIME，使用 */* 确保文件不置灰，由后端识别内容
            picker.launch(arrayOf("*/*"))
        })
        root.addView(Ui.button(this, UiStrings.s(R.string.import_format_help)) { showFormatHelp() })
        root.addView(Ui.entry(this, UiStrings.s(R.string.import_history_title), UiStrings.s(R.string.import_history_subtitle),
            R.drawable.ic_book_outline) {
            startActivity(Intent(this, ImportHistoryActivity::class.java))
        })
        resultBox = Ui.box(this)
        root.addView(resultBox)
    }

    private fun upload(uri: Uri) {
        val name = displayName(uri)
        val file = File(cacheDir, "import-${System.currentTimeMillis()}-${name.replace(Regex("[^\\w.\\-一-龥]"), "_")}")
        try {
            contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } }
                ?: throw IllegalStateException("无法读取文件")
        } catch (e: Exception) {
            file.delete()
            Ui.toast(this, e); return
        }
        resultBox.removeAllViews()
        resultBox.addView(Ui.text(this, UiStrings.s(R.string.import_uploading), 14f))
        lifecycleScope.launch {
            try {
                val part = MultipartBody.Part.createFormData("file", name,
                    file.asRequestBody("application/octet-stream".toMediaTypeOrNull()))
                val response = ApiClient.getService().importRecipes(part)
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
        resultBox.addView(Ui.button(this, UiStrings.s(R.string.import_view_history), true) {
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
        AlertDialog.Builder(this)
            .setTitle(UiStrings.s(R.string.import_format_help))
            .setMessage(UiStrings.s(R.string.import_format_example))
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
