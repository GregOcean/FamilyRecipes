package com.familyrecipes.android.ui.settings

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.BuildConfig
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.FeedbackItem
import com.familyrecipes.android.data.model.FeedbackSubmitRequest
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File

/**
 * 用户问题反馈与 Bug 上报页：
 * - 支持已登录用户与未登录访客提交（自动附带版本号与设备环境）；
 * - 已登录用户可附最多 3 张截图，并可在此直接查看自己的历史反馈与开发者回复。
 */
class FeedbackActivity : AppCompatActivity() {

    private var selectedCategory: String = "bug"
    private val uploadedScreenshots = mutableListOf<String>()
    private lateinit var categoryRow: LinearLayout
    private lateinit var contentField: EditText
    private lateinit var contactField: EditText
    private lateinit var screenshotInfo: TextView
    private lateinit var submitBtn: Button
    private lateinit var historyHost: LinearLayout

    private val imagePicker =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) uploadScreenshot(uri)
        }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        selectedCategory = state?.getString("cat") ?: "bug"
        state?.getStringArrayList("shots")?.let {
            uploadedScreenshots.clear()
            uploadedScreenshots.addAll(it)
        }

        val root = Ui.box(this)
        val header = Ui.row(this).apply {
            addView(Ui.back(this@FeedbackActivity) { finish() })
            addView(
                Ui.text(this@FeedbackActivity, getString(R.string.feedback_title), 20f, true),
                LinearLayout.LayoutParams(0, -2, 1f)
            )
        }
        root.addView(header)

        val formCard = Ui.card(this)

        // 1. 反馈类型胶囊
        categoryRow = Ui.row(this).apply { setPadding(0, 0, 0, dp(10)) }
        renderCategoryPills()
        formCard.addView(categoryRow, LinearLayout.LayoutParams(-1, -2))

        // 2. 问题描述多行框
        formCard.addView(
            Ui.text(this, getString(R.string.feedback_desc_label), 13.5f, true).apply {
                setTextColor(Ui.muted)
            }
        )
        contentField = EditText(this).apply {
            hint = getString(R.string.feedback_desc_hint)
            setText(state?.getString("content").orEmpty())
            textSize = 15f
            setTextColor(Ui.ink)
            setHintTextColor(Ui.muted)
            gravity = Gravity.TOP or Gravity.START
            minLines = 5
            maxLines = 10
            filters = arrayOf(InputFilter.LengthFilter(2000))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(Ui.surfaceAlt)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Ui.outline)
            }
        }
        formCard.addView(contentField, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        // 3. 可选截图（已登录时支持直接上传附图）
        screenshotInfo = Ui.text(this, "", 12.5f).apply {
            setTextColor(Ui.primaryDark)
            visibility = View.GONE
        }
        if (PreferenceManager.isLoggedIn()) {
            val shotRow = Ui.row(this).apply { setPadding(0, 0, 0, dp(8)) }
            val addShotBtn = Ui.pillButton(this, getString(R.string.feedback_add_screenshot)) {
                if (uploadedScreenshots.size < 3) {
                    imagePicker.launch("image/*")
                }
            }
            shotRow.addView(addShotBtn, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            shotRow.addView(screenshotInfo, LinearLayout.LayoutParams(0, -2, 1f))
            formCard.addView(shotRow)
            refreshScreenshotLabel()
        }

        // 4. 联系方式（已登录默认预填邮箱，未登录也可留邮箱/微信）
        formCard.addView(
            Ui.text(this, getString(R.string.feedback_contact_label), 13.5f, true).apply {
                setTextColor(Ui.muted)
            }
        )
        val defaultContact = state?.getString("contact") ?: PreferenceManager.userEmail.orEmpty()
        contactField = Ui.field(this, getString(R.string.feedback_contact_hint), defaultContact).apply {
            filters = arrayOf(InputFilter.LengthFilter(120))
        }
        formCard.addView(contactField, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        // 5. 自动附带的诊断信息透明提示
        val deviceSummary = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
        val versionSummary = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
        formCard.addView(
            Ui.text(
                this,
                getString(R.string.feedback_diag_note, versionSummary, deviceSummary),
                12f
            ).apply {
                setTextColor(Ui.muted)
                setPadding(0, 0, 0, dp(10))
            }
        )

        submitBtn = Ui.button(this, getString(R.string.feedback_submit_btn), true) {
            submitFeedback(versionSummary, deviceSummary)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        formCard.addView(submitBtn)
        root.addView(formCard)

        // 6. 我的历史反馈与回复（已登录时展示）
        historyHost = Ui.box(this, 0).apply { setBackgroundColor(Color.TRANSPARENT) }
        root.addView(historyHost, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        setContentView(Ui.scroll(this, root))
        if (PreferenceManager.isLoggedIn()) {
            loadMyFeedbackHistory()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("cat", selectedCategory)
        outState.putStringArrayList("shots", ArrayList(uploadedScreenshots))
        if (::contentField.isInitialized) outState.putString("content", contentField.text?.toString().orEmpty())
        if (::contactField.isInitialized) outState.putString("contact", contactField.text?.toString().orEmpty())
    }

    private fun renderCategoryPills() {
        categoryRow.removeAllViews()
        val cats = listOf(
            "bug" to getString(R.string.feedback_cat_bug),
            "suggestion" to getString(R.string.feedback_cat_suggestion),
            "other" to getString(R.string.feedback_cat_other)
        )
        cats.forEachIndexed { idx, (key, label) ->
            val active = selectedCategory == key
            val pill = TextView(this).apply {
                text = label
                textSize = 12.5f
                gravity = Gravity.CENTER
                paint.isFakeBoldText = true
                setPadding(dp(10), dp(7), dp(10), dp(7))
                setTextColor(if (active) Ui.onBlue else Ui.ink)
                background = GradientDrawable().apply {
                    cornerRadius = dp(15).toFloat()
                    setColor(if (active) Ui.blue else Ui.surface)
                    if (!active) setStroke(dp(1), Ui.outline)
                }
                setOnClickListener {
                    if (selectedCategory != key) {
                        selectedCategory = key
                        renderCategoryPills()
                    }
                }
            }
            categoryRow.addView(
                pill,
                LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (idx < cats.lastIndex) marginEnd = dp(6)
                }
            )
        }
    }

    private fun refreshScreenshotLabel() {
        if (!::screenshotInfo.isInitialized) return
        if (uploadedScreenshots.isEmpty()) {
            screenshotInfo.visibility = View.GONE
        } else {
            screenshotInfo.visibility = View.VISIBLE
            screenshotInfo.text = getString(R.string.feedback_screenshot_count, uploadedScreenshots.size)
        }
    }

    private fun uploadScreenshot(uri: Uri) {
        val temp = File(cacheDir, "feedback-${System.currentTimeMillis()}.jpg")
        try {
            contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            } ?: return
        } catch (e: Exception) {
            Ui.toast(this, e)
            return
        }
        lifecycleScope.launch {
            try {
                val part = MultipartBody.Part.createFormData(
                    "file",
                    temp.name,
                    temp.asRequestBody("image/jpeg".toMediaType())
                )
                val url = Ui.data(ApiClient.getService().uploadImage(part, "other"))
                if (uploadedScreenshots.size < 3) {
                    uploadedScreenshots.add(url)
                    refreshScreenshotLabel()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@FeedbackActivity, e)
            } finally {
                temp.delete()
            }
        }
    }

    private fun submitFeedback(versionSummary: String, deviceSummary: String) {
        val body = contentField.text?.toString()?.trim().orEmpty()
        if (body.length < 4) {
            contentField.error = getString(R.string.feedback_empty_error)
            contentField.requestFocus()
            return
        }
        submitBtn.isEnabled = false
        submitBtn.text = getString(R.string.feedback_submitting)
        val req = FeedbackSubmitRequest(
            category = selectedCategory,
            content = body,
            images = uploadedScreenshots.toList(),
            contact = contactField.text?.toString()?.trim()?.takeIf { it.isNotEmpty() },
            appVersion = versionSummary,
            deviceInfo = deviceSummary
        )
        lifecycleScope.launch {
            try {
                Ui.data(ApiClient.getService().submitFeedback(req))
                Toast.makeText(this@FeedbackActivity, R.string.feedback_submitted_toast, Toast.LENGTH_LONG).show()
                contentField.setText("")
                uploadedScreenshots.clear()
                refreshScreenshotLabel()
                if (PreferenceManager.isLoggedIn()) {
                    loadMyFeedbackHistory()
                } else {
                    finish()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@FeedbackActivity, e)
            } finally {
                submitBtn.isEnabled = true
                submitBtn.text = getString(R.string.feedback_submit_btn)
            }
        }
    }

    private fun loadMyFeedbackHistory() {
        lifecycleScope.launch {
            try {
                val rows = Ui.data(ApiClient.getService().myFeedback())
                renderHistory(rows)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private fun renderHistory(rows: List<FeedbackItem>) {
        historyHost.removeAllViews()
        if (rows.isEmpty()) return
        historyHost.addView(Ui.sectionHeader(this, getString(R.string.feedback_history_heading)))
        rows.forEach { item ->
            val card = Ui.card(this)
            val head = Ui.row(this)
            val catLabel = when (item.category) {
                "suggestion" -> getString(R.string.feedback_cat_suggestion)
                "other" -> getString(R.string.feedback_cat_other)
                else -> getString(R.string.feedback_cat_bug)
            }
            val timeStr = item.createdAt?.replace("T", " ")?.take(16).orEmpty()
            head.addView(
                Ui.text(this, "$catLabel  $timeStr", 13f, true).apply { setTextColor(Ui.muted) },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            val resolved = item.status == "resolved"
            head.addView(TextView(this).apply {
                text = getString(if (resolved) R.string.feedback_status_resolved else R.string.feedback_status_open)
                textSize = 11.5f
                paint.isFakeBoldText = true
                setPadding(dp(8), dp(2), dp(8), dp(2))
                setTextColor(
                    ContextCompat.getColor(
                        this@FeedbackActivity,
                        if (resolved) R.color.icon_kitchen else R.color.icon_plan
                    )
                )
                background = GradientDrawable().apply {
                    setColor(
                        ContextCompat.getColor(
                            this@FeedbackActivity,
                            if (resolved) R.color.icon_kitchen_soft else R.color.icon_plan_soft
                        )
                    )
                    cornerRadius = dp(10).toFloat()
                }
            })
            card.addView(head)
            card.addView(Ui.text(this, item.content, 14.5f).apply { setPadding(0, dp(4), 0, dp(2)) })
            item.adminReply?.takeIf { it.isNotBlank() }?.let { reply ->
                card.addView(
                    Ui.text(this, getString(R.string.feedback_admin_reply_prefix, reply), 13.5f, true).apply {
                        setTextColor(Ui.primaryDark)
                        setPadding(dp(10), dp(7), dp(10), dp(7))
                        background = GradientDrawable().apply {
                            setColor(Ui.pale)
                            cornerRadius = dp(10).toFloat()
                        }
                    },
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }
                )
            }
            historyHost.addView(card)
        }
    }
}
