package com.familyrecipes.android.ui.profile

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.LocalStore
import com.familyrecipes.android.data.model.PreferenceRequest
import com.familyrecipes.android.data.model.UserPreference
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.familyrecipes.android.util.AuthUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 群主代某个成员记录喜好与忌口。 */
class MemberPreferencesActivity : AppCompatActivity() {
    private val account = LocalStore.account
    private val api get() = ApiClient.getAccountService(account)
    private val groupId get() = intent.getLongExtra("group_id", 0L)
    private val targetUserId get() = intent.getLongExtra("user_id", 0L)
    private val targetName get() = intent.getStringExtra("user_name").orEmpty().ifBlank { targetUserId.toString() }
    private lateinit var content: LinearLayout
    private var rows: List<UserPreference> = emptyList()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (!AuthUtil.requireLogin(this) || groupId <= 0L || targetUserId <= 0L) {
            finish()
            return
        }
        val root = Ui.box(this)
        val header = Ui.row(this)
        header.addView(Ui.back(this) { finish() })
        header.addView(
            Ui.text(this, getString(R.string.member_preferences_title, targetName), 21f, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        root.addView(header)
        root.addView(Ui.text(this, getString(R.string.member_preferences_hint), 13f).apply {
            setTextColor(Ui.muted)
            setPadding(0, 0, 0, dp(8))
        })
        content = Ui.box(this, 0)
        root.addView(Ui.scroll(this, content), LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        load()
    }

    override fun onResume() {
        super.onResume()
        if (::content.isInitialized) load()
    }

    private fun load() {
        content.removeAllViews()
        content.addView(Ui.text(this, getString(R.string.ui_fb4ca1cf1b), 14f).apply { setTextColor(Ui.muted) })
        lifecycleScope.launch {
            try {
                rows = Ui.data(api.memberPreferences(targetUserId, groupId))
                render()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                content.removeAllViews()
                content.addView(Ui.button(this@MemberPreferencesActivity, Ui.errorMessage(this@MemberPreferencesActivity, e)) { load() })
            }
        }
    }

    private fun render() {
        content.removeAllViews()
        section("LIKE", getString(R.string.preference_like), getString(R.string.member_preferences_add_like))
        section("AVOID", getString(R.string.preference_avoid), getString(R.string.member_preferences_add_avoid))
        if (rows.isEmpty()) {
            content.addView(Ui.text(this, getString(R.string.member_preferences_empty), 14f).apply {
                setTextColor(Ui.muted)
                setPadding(dp(2), dp(4), dp(2), dp(4))
            })
        }
    }

    private fun section(kind: String, title: String, addLabel: String) {
        val items = rows.filter { it.kind == kind }
        val card = Ui.card(this)
        val head = Ui.row(this)
        head.addView(Ui.text(this, title, 18f, true), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(Ui.pillButton(this, addLabel) { editDialog(kind, null) })
        card.addView(head)
        if (items.isEmpty()) {
            card.addView(Ui.text(this, getString(R.string.member_preferences_empty), 13f).apply {
                setTextColor(Ui.muted)
                setPadding(0, dp(6), 0, 0)
            })
        }
        items.forEach { preference ->
            val row = Ui.row(this).apply {
                minimumHeight = dp(56)
                setPadding(0, dp(8), 0, dp(8))
                if (preference.canEdit) {
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { editDialog(kind, preference) }
                }
            }
            val body = Ui.box(this, 0).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
            }
            val main = preference.ingredientName.ifBlank { preference.note.ifBlank { getString(R.string.preference_custom) } }
            body.addView(Ui.text(this, main, 16f, true))
            if (preference.ingredientName.isNotBlank() && preference.note.isNotBlank()) {
                body.addView(Ui.text(this, preference.note, 13f).apply {
                    setTextColor(Ui.muted)
                    setPadding(0, dp(2), 0, 0)
                })
            }
            val attribution = if (preference.authorName.isBlank()) {
                getString(R.string.member_preferences_self_recorded)
            } else {
                getString(R.string.member_preferences_recorded_by, preference.authorName)
            }
            body.addView(Ui.text(this, attribution, 12f).apply {
                setTextColor(Ui.primaryDark)
                setPadding(0, dp(3), 0, 0)
            })
            row.addView(body, LinearLayout.LayoutParams(0, -2, 1f))
            if (preference.canEdit) {
                row.addView(androidx.appcompat.widget.AppCompatImageButton(this).apply {
                    setImageResource(R.drawable.ic_close)
                    imageTintList = android.content.res.ColorStateList.valueOf(Ui.muted)
                    contentDescription = getString(R.string.preference_delete)
                    background = null
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    setOnClickListener { confirmDelete(preference) }
                }, LinearLayout.LayoutParams(dp(36), dp(36)))
            }
            card.addView(row)
            card.addView(View(this).apply { setBackgroundColor(Ui.outlineSoft) }, LinearLayout.LayoutParams(-1, dp(1)))
        }
        content.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
    }

    private fun editDialog(kind: String, existing: UserPreference?) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(4))
        }
        val ingredient = Ui.field(this, getString(R.string.member_preferences_ingredient_hint), existing?.ingredientName.orEmpty())
        val note = Ui.field(this, getString(R.string.member_preferences_note_hint), existing?.note.orEmpty(), true).apply {
            minLines = 2
            maxLines = 5
        }
        box.addView(ingredient)
        box.addView(note, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        val titleRes = if (kind == "LIKE") R.string.member_preferences_add_like_title else R.string.member_preferences_add_avoid_title
        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(titleRes, targetName))
            .setView(box)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.preference_save, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val ingredientName = ingredient.text.toString().trim()
                val noteText = note.text.toString().trim()
                if (ingredientName.isBlank() && noteText.isBlank()) {
                    android.widget.Toast.makeText(this, getString(R.string.preference_ingredient_required), android.widget.Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val button = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                button.isEnabled = false
                lifecycleScope.launch {
                    try {
                        val request = PreferenceRequest(
                            kind = kind,
                            ingredientName = ingredientName,
                            note = noteText,
                            recipeId = existing?.recipeId
                        )
                        val saved = existing?.id?.let { id -> api.updateMemberPreference(targetUserId, id, groupId, request) }
                            ?: api.saveMemberPreference(targetUserId, groupId, request)
                        Ui.data(saved)
                        dialog.dismiss()
                        android.widget.Toast.makeText(this@MemberPreferencesActivity, getString(R.string.member_preferences_saved), android.widget.Toast.LENGTH_SHORT).show()
                        load()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Ui.toast(this@MemberPreferencesActivity, e)
                        if (dialog.isShowing) button.isEnabled = true
                    }
                }
            }
        }
        dialog.show()
        ingredient.requestFocus()
    }

    private fun confirmDelete(preference: UserPreference) {
        val id = preference.id ?: return
        AlertDialog.Builder(this)
            .setMessage(R.string.preference_delete_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                lifecycleScope.launch {
                    try {
                        Ui.data(api.deleteMemberPreference(targetUserId, id, groupId))
                        load()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Ui.toast(this@MemberPreferencesActivity, e)
                    }
                }
            }
            .show()
    }
}
