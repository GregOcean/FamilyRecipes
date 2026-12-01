package com.familyrecipes.android.ui.profile

import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.LocalStore
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.TrashEntry
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.familyrecipes.android.util.MediaImages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 24-hour undo for recipes, preferences, inventory, staples and images. */
class RecentlyDeletedActivity : AppCompatActivity() {
    private val account = LocalStore.account
    private val api get() = ApiClient.getAccountService(account)
    private lateinit var content: LinearLayout
    private var loading = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = Ui.box(this)
        val header = Ui.row(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        header.addView(Ui.back(this) { finish() })
        header.addView(Ui.text(this, getString(R.string.trash_title), 23f, true), LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(header)
        root.addView(Ui.text(this, getString(R.string.trash_subtitle), 13f).apply {
            setTextColor(Ui.muted)
            setPadding(0, 0, 0, dp(10))
        })
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(Ui.scroll(this, content), LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        load()
    }

    private fun load() {
        if (loading) return
        loading = true
        content.removeAllViews()
        content.addView(Ui.text(this, getString(R.string.ui_fb4ca1cf1b), 14f).apply { setTextColor(Ui.muted) })
        lifecycleScope.launch {
            try {
                render(com.familyrecipes.android.ui.design.Ui.data(api.getTrash()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                content.removeAllViews()
                content.addView(Ui.button(this@RecentlyDeletedActivity, getString(R.string.ui_867f270c2e)) { loading = false; load() })
            } finally {
                loading = false
            }
        }
    }

    private fun render(entries: List<TrashEntry>) {
        content.removeAllViews()
        if (entries.isEmpty()) {
            content.addView(Ui.card(this).apply {
                addView(Ui.text(this@RecentlyDeletedActivity, getString(R.string.trash_empty), 15f).apply {
                    setTextColor(Ui.muted)
                    setPadding(dp(2), dp(8), dp(2), dp(8))
                })
            })
            return
        }
        val labels = mapOf(
            "recipe" to R.string.trash_group_recipe,
            "preference" to R.string.trash_group_preference,
            "fridge" to R.string.trash_group_fridge,
            "staple" to R.string.trash_group_staple,
            "image" to R.string.trash_group_image)
        entries.groupBy { it.type }.forEach { (type, group) ->
            val card = Ui.card(this).apply { setPadding(dp(14), dp(12), dp(14), dp(8)) }
            card.addView(Ui.row(this).apply {
                addView(Ui.text(this@RecentlyDeletedActivity, getString(labels[type] ?: R.string.trash_title), 18f, true),
                    LinearLayout.LayoutParams(0, -2, 1f))
                addView(Ui.text(this@RecentlyDeletedActivity, group.size.toString(), 12f).apply { setTextColor(Ui.muted) })
            })
            group.forEach { entry ->
                val row = Ui.row(this).apply {
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    minimumHeight = dp(58)
                    setPadding(0, dp(5), 0, dp(5))
                }
                val photo = entry.imageUrl?.takeIf { it.isNotBlank() }?.let { url ->
                    ImageView(this).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        background = android.graphics.drawable.GradientDrawable().apply {
                            setColor(Ui.pale)
                            cornerRadius = dp(12).toFloat()
                        }
                        clipToOutline = true
                    }.also { image -> Glide.with(image).load(imageModel(url)).into(image) }
                }
                if (photo != null) row.addView(photo, LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginEnd = dp(10) })
                val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val title = if (entry.type == "image") getString(R.string.trash_group_image) else entry.title.ifBlank { entry.subtitle }
                body.addView(Ui.text(this@RecentlyDeletedActivity, title, 15f, true).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                val meta = buildString {
                    if (entry.subtitle.isNotBlank() && entry.subtitle != entry.title) append(entry.subtitle)
                    val left = hoursLeft(entry.deletedAt)
                    if (left.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(left)
                    }
                }
                if (meta.isNotBlank()) body.addView(Ui.text(this@RecentlyDeletedActivity, meta, 12f).apply {
                    setTextColor(Ui.muted)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                row.addView(body, LinearLayout.LayoutParams(0, -2, 1f))
                lateinit var restore: android.widget.TextView
                restore = Ui.pillButton(this, getString(R.string.trash_restore)) {
                    restore.isEnabled = false
                    lifecycleScope.launch {
                        try {
                            Ui.ok(api.restoreTrash(entry.type, entry.id))
                            Toast.makeText(this@RecentlyDeletedActivity, R.string.trash_restored, Toast.LENGTH_SHORT).show()
                            load()
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { Ui.toast(this@RecentlyDeletedActivity, e); restore.isEnabled = true }
                    }
                }
                row.addView(restore)
                card.addView(row, LinearLayout.LayoutParams(-1, -2))
                card.addView(View(this).apply { setBackgroundColor(Ui.outlineSoft) }, LinearLayout.LayoutParams(-1, dp(1)))
            }
            content.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
    }

    private fun hoursLeft(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return try {
            val parsed = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).parse(raw.take(19)) ?: return ""
            val left = parsed.time + 24L * 60 * 60 * 1000 - Date().time
            if (left <= 0) getString(R.string.trash_less_hour)
            else getString(R.string.trash_hours_left, ((left + 3599999) / 3600000).toInt().coerceIn(1, 24))
        } catch (_: Exception) { "" }
    }

    private fun imageModel(url: String): Any? {
        if (!url.startsWith("/")) return MediaImages.model(url)
        val base = PreferenceManager.baseUrl
        val origin = if (base.contains("://")) base.substringBefore("/api") else base
        return MediaImages.model(origin + url)
    }
}
