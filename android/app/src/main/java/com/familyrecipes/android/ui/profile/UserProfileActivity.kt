package com.familyrecipes.android.ui.profile

import android.os.Bundle
import android.text.InputFilter
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.LocalStore
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.SharedGroup
import com.familyrecipes.android.data.model.SharedPreferenceProfile
import com.familyrecipes.android.data.model.TagRequest
import com.familyrecipes.android.data.model.UserPreference
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.familyrecipes.android.ui.design.UserAvatar
import com.familyrecipes.android.util.AuthUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import retrofit2.HttpException

/** 另一位家庭成员的主页：只读展示共同群组内可见的口味偏好。 */
class UserProfileActivity : AppCompatActivity() {
    private val account = LocalStore.account
    private val api get() = ApiClient.getAccountService(account)
    private lateinit var content: LinearLayout
    private var loading = false
    private val userId get() = intent.getLongExtra(EXTRA_USER_ID, 0L)
    private val fallbackName get() = intent.getStringExtra(EXTRA_USERNAME).orEmpty()
    private val fallbackAvatar get() = intent.getStringExtra(EXTRA_AVATAR)

    companion object {
        const val EXTRA_USER_ID = "user_id"
        const val EXTRA_USERNAME = "username"
        const val EXTRA_AVATAR = "avatar"
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (!AuthUtil.requireLogin(this) || userId <= 0L) {
            finish()
            return
        }
        val root = Ui.box(this)
        root.addView(
            Ui.row(this).apply {
                addView(Ui.back(this@UserProfileActivity) { finish() })
                addView(Ui.text(this@UserProfileActivity, getString(R.string.shared_profile_title), 23f, true))
            })
        root.addView(
            Ui.text(this, getString(R.string.shared_profile_subtitle), 14f).apply {
                setTextColor(Ui.muted)
                setPadding(0, 0, 0, dp(8))
            })
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.bg)
        }
        root.addView(Ui.scroll(this, content), LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        load()
    }

    private fun load() {
        if (loading) return
        loading = true
        content.removeAllViews()
        content.addView(Ui.text(this, getString(R.string.chat_loading), 15f).apply { setTextColor(Ui.muted) })
        lifecycleScope.launch {
            try {
                val profile = Ui.data(api.sharedPreferences(userId))
                if (account != LocalStore.account) {
                    finish()
                    return@launch
                }
                render(profile)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                content.removeAllViews()
                if (e is HttpException && e.code() == 404) {
                    content.addView(Ui.text(this@UserProfileActivity, getString(R.string.shared_profile_no_access), 15f).apply {
                        setTextColor(Ui.muted)
                    })
                } else {
                    content.addView(Ui.button(this@UserProfileActivity, getString(R.string.shared_profile_load_failed)) { load() })
                }
            } finally {
                loading = false
            }
        }
    }

    private fun render(profile: SharedPreferenceProfile) {
        content.removeAllViews()
        val identity = Ui.card(this)
        val row = Ui.row(this)
        val name = profile.user.username.ifBlank { fallbackName }
        row.addView(
            UserAvatar.create(this, name, profile.user.avatar ?: fallbackAvatar),
            LinearLayout.LayoutParams(dp(72), dp(72)))
        val words = Ui.box(this, 0).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setPadding(dp(16), 0, 0, 0)
        }
        words.addView(Ui.text(this, name, 24f, true))
        val groups = profile.sharedGroups.joinToString(" · ") { it.name }
        words.addView(
            Ui.text(this, if (groups.isBlank()) getString(R.string.preferences_title) else groups, 13f).apply {
                setTextColor(Ui.muted)
                maxLines = 2
            })
        row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        identity.addView(row)
        content.addView(identity)
        tagsSection(profile)
        content.addView(Ui.text(this, getString(R.string.shared_profile_preferences), 21f, true))
        section(getString(R.string.preference_like), profile.preferences.filter { it.kind == "LIKE" }, getString(R.string.preference_empty_like))
        section(getString(R.string.preference_avoid), profile.preferences.filter { it.kind == "AVOID" }, getString(R.string.preference_empty_avoid))
        ProfileRecipes.render(this, content, profile.reactions)
    }

    private fun tagsSection(profile: SharedPreferenceProfile) {
        val card = Ui.card(this)
        val head = Ui.row(this)
        head.addView(Ui.text(this, getString(R.string.profile_tags_title), 18f, true), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(smallButton(getString(R.string.profile_tag_add)) { showTagDialog(profile) })
        card.addView(head)
        card.addView(Ui.text(this, getString(R.string.profile_tags_subtitle), 12f).apply {
            setTextColor(Ui.muted)
            setPadding(dp(1), dp(2), 0, dp(6))
        })
        val host = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (profile.tags.isEmpty()) {
            host.addView(Ui.text(this, getString(R.string.profile_tags_empty), 13f).apply {
                setTextColor(Ui.muted)
                setPadding(dp(2), dp(4), dp(2), dp(4))
            })
        } else {
            ProfileTags.attach(host, profile.tags)
        }
        card.addView(host)
        content.addView(card)
    }

    private fun smallButton(label: String, action: () -> Unit) =
        Ui.button(this, label) { action() }.apply {
            textSize = 12f
            minHeight = dp(34)
            minimumHeight = dp(34)
            insetTop = 0
            insetBottom = 0
            setPadding(dp(8), 0, dp(8), 0)
        }

    private fun showTagDialog(profile: SharedPreferenceProfile) {
        val groups = profile.sharedGroups
        if (groups.isEmpty()) return
        var selected: SharedGroup = groups.first()
        val box = Ui.box(this, 0).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setPadding(dp(20), dp(4), dp(20), 0)
        }
        if (groups.size > 1) {
            box.addView(Ui.text(this, getString(R.string.profile_tag_group), 13f).apply {
                setTextColor(Ui.muted)
                setPadding(0, 0, 0, dp(4))
            })
            box.addView(Ui.select(this, groups.map { it.name }) { selected = groups[it] })
        }
        val input = Ui.field(this, getString(R.string.profile_tag_hint)).apply {
            filters = arrayOf<InputFilter>(InputFilter.LengthFilter(40))
            setSingleLine(true)
        }
        box.addView(input, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.profile_tag_dialog_title, profile.user.username.ifBlank { fallbackName }))
            .setView(box)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(getString(R.string.profile_tag_save), null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val text = input.text.toString().trim()
                if (text.isEmpty()) {
                    input.error = getString(R.string.profile_tag_empty)
                    return@setOnClickListener
                }
                if (tagUnits(text) > 10) {
                    input.error = getString(R.string.profile_tag_too_long)
                    return@setOnClickListener
                }
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                lifecycleScope.launch {
                    try {
                        Ui.data(api.addUserTag(TagRequest(selected.id, userId, text)))
                        Toast.makeText(this@UserProfileActivity, getString(R.string.profile_tag_added), Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        load()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Ui.toast(this@UserProfileActivity, e)
                    } finally {
                        if (dialog.isShowing) dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                    }
                }
            }
        }
        dialog.show()
    }

    private fun tagUnits(value: String): Int =
        Regex("(\\p{IsHan})|(\\p{L}\\p{N}+)").findAll(value).count()

    private fun section(title: String, preferences: List<UserPreference>, emptyText: String) {
        val card = Ui.card(this)
        card.addView(Ui.text(this, title, 18f, true))
        if (preferences.isEmpty()) {
            card.addView(Ui.text(this, emptyText, 14f).apply { setTextColor(Ui.muted) })
        } else {
            preferences.forEach { preference ->
                val row = Ui.row(this)
                row.setPadding(0, dp(7), 0, dp(7))
                row.addView(kindBadge(preference.kind))
                val words = Ui.box(this, 0).apply {
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    setPadding(dp(10), 0, 0, 0)
                }
                val heading = preference.ingredientName.ifBlank { getString(R.string.preference_custom) }
                words.addView(Ui.text(this, heading, 16f, true).apply { setPadding(0, 0, 0, dp(2)) })
                if (preference.note.isNotBlank()) {
                    words.addView(Ui.text(this, preference.note, 14f).apply { setTextColor(Ui.muted); setPadding(0, 0, 0, dp(2)) })
                }
                if (preference.recipeName.isNotBlank()) {
                    words.addView(Ui.text(this, getString(R.string.preference_related, preference.recipeName), 12f).apply {
                        setTextColor(Ui.blue)
                        setPadding(0, 0, 0, 0)
                    })
                }
                row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
                card.addView(row)
            }
        }
        content.addView(card)
    }

    private fun kindBadge(kind: String): TextView {
        val like = kind == "LIKE"
        return TextView(this).apply {
            text = getString(if (like) R.string.preference_like else R.string.preference_avoid)
            textSize = 12f
            setTextColor(if (like) Ui.primaryDark else getColor(R.color.error))
            gravity = android.view.Gravity.CENTER
            setPadding(dp(9), dp(5), dp(9), dp(5))
            background = with(Ui) { this@UserProfileActivity.paperPill(if (like) Ui.pale else Ui.warm) }
            minWidth = dp(50)
        }
    }
}
