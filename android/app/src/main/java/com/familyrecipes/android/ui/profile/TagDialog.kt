package com.familyrecipes.android.ui.profile

import android.text.InputFilter
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.LocalStore
import com.familyrecipes.android.data.model.SharedGroup
import com.familyrecipes.android.data.model.TagRequest
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 贴标签弹窗：共同群、10 字/单词校验、提交后刷新。 */
object TagDialog {
    fun show(
        activity: AppCompatActivity,
        targetUserId: Long,
        title: String,
        groups: List<SharedGroup>,
        onAdded: () -> Unit
    ) {
        if (groups.isEmpty() || targetUserId <= 0L) return
        var selected: SharedGroup = groups.first()
        val box = Ui.box(activity, 0).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setPadding(activity.dp(20), activity.dp(4), activity.dp(20), 0)
        }
        if (groups.size > 1) {
            box.addView(Ui.text(activity, activity.getString(R.string.profile_tag_group), 13f).apply {
                setTextColor(Ui.muted)
                setPadding(0, 0, 0, activity.dp(4))
            })
            box.addView(Ui.select(activity, groups.map { it.name }) { selected = groups[it] })
        }
        val input = Ui.field(activity, activity.getString(R.string.profile_tag_hint)).apply {
            filters = arrayOf<InputFilter>(InputFilter.LengthFilter(40))
            setSingleLine(true)
        }
        box.addView(input, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(12) })
        val dialog = AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(box)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(activity.getString(R.string.profile_tag_save), null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val text = input.text.toString().trim()
                if (text.isEmpty()) {
                    input.error = activity.getString(R.string.profile_tag_empty)
                    return@setOnClickListener
                }
                if (units(text) > 10) {
                    input.error = activity.getString(R.string.profile_tag_too_long)
                    return@setOnClickListener
                }
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                val account = LocalStore.account
                activity.lifecycleScope.launch {
                    try {
                        Ui.data(
                            ApiClient.getAccountService(account)
                                .addUserTag(TagRequest(selected.id, targetUserId, text)))
                        Toast.makeText(activity, activity.getString(R.string.profile_tag_added), Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        onAdded()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Ui.toast(activity, e)
                    } finally {
                        if (dialog.isShowing) dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                    }
                }
            }
        }
        dialog.show()
    }

    private fun units(value: String): Int =
        Regex("(\\p{IsHan})|(\\p{L}\\p{N}+)").findAll(value).count()
}
