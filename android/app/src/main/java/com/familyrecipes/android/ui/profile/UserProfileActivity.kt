package com.familyrecipes.android.ui.profile

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.LocalStore
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.SharedPreferenceProfile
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
        if (!PreferenceManager.isLoggedIn()) {
            AuthUtil.navigateToProfile(this)
            finish()
            return
        }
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
                if ((e is HttpException && e.code() == 401) || !PreferenceManager.isLoggedIn()) {
                    showLoginExpired()
                } else if (e is HttpException && e.code() in listOf(403, 404)) {
                    content.removeAllViews()
                    content.addView(Ui.text(this@UserProfileActivity, getString(R.string.shared_profile_no_access), 15f).apply {
                        setTextColor(Ui.muted)
                    })
                } else {
                    content.removeAllViews()
                    content.addView(Ui.button(this@UserProfileActivity, getString(R.string.shared_profile_load_failed)) { load() })
                }
            } finally {
                loading = false
            }
        }
    }

    private fun showLoginExpired() {
        content.removeAllViews()
        content.addView(Ui.text(this, getString(R.string.session_expired), 15f).apply {
            setTextColor(Ui.muted)
        })
        content.addView(Ui.button(this, getString(R.string.login), true) {
            AuthUtil.navigateToProfile(this)
            finish()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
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
        val name = profile.user.username.ifBlank { fallbackName }
        head.addView(smallButton(getString(R.string.profile_tag_add)) {
            TagDialog.show(
                this,
                userId,
                getString(R.string.profile_tag_dialog_title, name),
                profile.sharedGroups) { load() }
        })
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
        Ui.pillButton(this, label, action)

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
                if (preference.authorName.isNotBlank()) {
                    words.addView(Ui.text(this, getString(R.string.member_preferences_recorded_by, preference.authorName), 11f).apply {
                        setTextColor(Ui.muted)
                        setPadding(0, dp(2), 0, 0)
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
