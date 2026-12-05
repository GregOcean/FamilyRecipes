package com.familyrecipes.android.ui.profile

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.LocalStore
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.*
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.familyrecipes.android.ui.recipe.RecipePickerActivity
import com.familyrecipes.android.util.AuthUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 我的偏好：喜欢/忌口食材、自由说明，并可选关联到具体菜谱。 */
class PreferencesActivity : AppCompatActivity() {
    private val account = LocalStore.account
    private val api get() = ApiClient.getAccountService(account)
    private lateinit var content: LinearLayout
    private var rows: List<UserPreference> = emptyList()
    private var extras: ProfileExtras? = null
    private var busy = false
    private var recipeTarget: ((Long, String) -> Unit)? = null

    private val recipePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val target = recipeTarget
            recipeTarget = null
            if (result.resultCode == Activity.RESULT_OK && target != null) {
                val id = result.data?.getLongExtra("recipe_id", 0L) ?: 0L
                val name = result.data?.getStringExtra("recipe_name").orEmpty()
                if (id > 0L) target(id, name)
            }
        }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (!AuthUtil.requireLogin(this)) {
            finish()
            return
        }
        val root = Ui.box(this)
        val header=Ui.row(this).apply{gravity=android.view.Gravity.CENTER_VERTICAL}
        header.addView(Ui.back(this@PreferencesActivity) { finish() })
        header.addView(Ui.text(this@PreferencesActivity, getString(R.string.preferences_title), 23f, true),
            LinearLayout.LayoutParams(0,-2,1f))
        header.addView(Ui.pillButton(this@PreferencesActivity,getString(R.string.preference_share)){sharePreferences()})
        root.addView(header)
        root.addView(
            Ui.text(this, getString(R.string.preferences_subtitle), 14f).apply {
                setTextColor(Ui.muted)
                setPadding(0, 0, 0, dp(6))
            })
        root.addView(
            Ui.text(this, getString(R.string.preferences_visibility_hint), 13f).apply {
                setTextColor(Ui.primaryDark)
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = with(Ui) { this@PreferencesActivity.paperCard(Ui.pale, 14) }
                setLineSpacing(dp(2).toFloat(), 1.05f)
            },
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.bg)
        }
        root.addView(Ui.scroll(this, content), LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        load()
    }

    override fun onResume() {
        super.onResume()
        if (::content.isInitialized) load()
    }

    private fun load() {
        if (busy) return
        busy = true
        content.removeAllViews()
        content.addView(Ui.text(this, getString(R.string.ui_fb4ca1cf1b), 14f).apply { setTextColor(Ui.muted) })
        lifecycleScope.launch {
            try {
                rows = Ui.data(api.preferences())
                extras = try {
                    Ui.data(api.profileExtras())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                render()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                content.removeAllViews()
                content.addView(Ui.button(this@PreferencesActivity, Ui.errorMessage(this@PreferencesActivity, e)) { load() })
            } finally {
                busy = false
            }
        }
    }

    private fun render() {
        content.removeAllViews()
        section("LIKE", rows.filter { it.kind == "LIKE" }, R.drawable.ic_favorite_border, Ui.green)
        section("AVOID", rows.filter { it.kind == "AVOID" }, R.drawable.ic_thumb_down_outline, Ui.warm)
        extras?.let { extra ->
            ProfileRecipes.render(this, content, extra.reactions)
            tagsSection(extra.tags, extra.groups)
        }
        content.addView(View(this), LinearLayout.LayoutParams(-1, dp(4)))
    }

    private fun section(kind: String, items: List<UserPreference>, icon: Int, tint: Int) {
        val card = Ui.card(this).apply {
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val head = Ui.row(this)
        head.addView(
            ImageView(this).apply {
                setImageResource(icon)
                imageTintList = android.content.res.ColorStateList.valueOf(tint)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(8) })
        head.addView(
            Ui.text(this, getString(if (kind == "LIKE") R.string.preference_like else R.string.preference_avoid), 19f, true)
                .apply { setPadding(0, 0, 0, 0) },
            LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(
            Ui.text(this, items.size.toString(), 12f).apply {
                setTextColor(Ui.muted)
                setPadding(0, 0, 0, 0)
            })
        card.addView(head)
        val actions = Ui.row(this).apply {
            clipChildren = false
            clipToPadding = false
            setPadding(0, dp(8), 0, 0)
        }
        actions.addView(
            smallButton(getString(R.string.preference_add_ingredient)) { addIngredient(kind) },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(4) })
        actions.addView(
            smallButton(getString(R.string.preference_add_note)) { editDialog(kind, null, "", null) },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
        card.addView(actions)

        if (items.isEmpty()) {
            card.addView(
                Ui.text(
                        this,
                        getString(if (kind == "LIKE") R.string.preference_empty_like else R.string.preference_empty_avoid),
                        13f)
                    .apply {
                        setTextColor(Ui.muted)
                        setPadding(dp(2), dp(8), dp(2), 0)
                    })
        } else {
            items.forEach { preference ->
                card.addView(
                    View(this).apply {
                        setBackgroundColor(Ui.outlineSoft)
                    },
                    LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(24); bottomMargin = dp(2) })
                card.addView(entry(preference))
            }
        }
        content.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
    }

    private fun tagsSection(tags: List<SharedTag>, groups: List<SharedGroup>) {
        val card = Ui.card(this)
        val head = Ui.row(this)
        head.addView(Ui.text(this, getString(R.string.profile_tags_received), 18f, true), LinearLayout.LayoutParams(0, -2, 1f))
        if (groups.isNotEmpty()) {
            head.addView(smallButton(getString(R.string.profile_tag_add)) {
                TagDialog.show(
                    this,
                    PreferenceManager.userId,
                    getString(R.string.profile_tag_self_title),
                    groups) { load() }
            })
        }
        card.addView(head)
        card.addView(Ui.text(this, getString(R.string.profile_tags_subtitle), 12f).apply {
            setTextColor(Ui.muted)
            setPadding(dp(1), dp(2), 0, dp(6))
        })
        val host = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (tags.isEmpty()) {
            host.addView(Ui.text(this, getString(R.string.profile_tags_empty), 13f).apply {
                setTextColor(Ui.muted)
                setPadding(dp(2), dp(4), dp(2), dp(4))
            })
        } else {
            ProfileTags.attach(host, tags)
        }
        card.addView(host)
        content.addView(card)
    }

    private fun entry(preference: UserPreference): LinearLayout {
        val row = Ui.row(this).apply {
            minimumHeight = dp(48)
            isFocusable = true
            setPadding(0, dp(6), 0, dp(4))
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }
        val main = Ui.text(
                this,
                preference.ingredientName.ifBlank {
                    preference.note.ifBlank { getString(R.string.preference_custom) }
                },
                15f,
                true)
            .apply {
                setPadding(0, 0, 0, 0)
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
        body.addView(main)
        if (preference.ingredientName.isNotBlank() && preference.note.isNotBlank()) {
            body.addView(
                Ui.text(this, preference.note, 12f).apply {
                    setTextColor(Ui.muted)
                    setPadding(0, dp(2), 0, 0)
                    maxLines = 3
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
        }
        if (preference.recipeName.isNotBlank()) {
            body.addView(
                Ui.text(this, getString(R.string.preference_related, preference.recipeName), 12f).apply {
                    setTextColor(Ui.primaryDark)
                    setPadding(0, dp(3), 0, 0)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
        }
        if (preference.authorName.isNotBlank()) {
            body.addView(
                Ui.text(this, getString(R.string.member_preferences_recorded_by, preference.authorName), 11f).apply {
                    setTextColor(Ui.muted)
                    setPadding(0, dp(3), 0, 0)
                })
        }
        row.addView(body, LinearLayout.LayoutParams(0, -2, 1f))
        val delete = androidx.appcompat.widget.AppCompatImageButton(this).apply {
            setImageResource(R.drawable.ic_close)
            imageTintList = android.content.res.ColorStateList.valueOf(Ui.muted)
            contentDescription = getString(R.string.preference_delete)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = null
            setOnClickListener { confirmDelete(preference) }
        }
        row.addView(delete, LinearLayout.LayoutParams(dp(36), dp(36)))
        row.setOnClickListener { editDialog(preference.kind, preference.ingredientId, preference.ingredientName, preference) }
        return row
    }

    private fun smallButton(label: String, action: () -> Unit) =
        Ui.pillButton(this, label, action)

    private fun addIngredient(kind: String) {
        val input = Ui.field(this, getString(R.string.preference_search_hint)).apply {
            setSingleLine(true)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        }
        val title = getString(
            if (kind == "LIKE") R.string.preference_add_like_title else R.string.preference_add_avoid_title)
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.preference_search_ingredient, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val query = input.text.toString().trim()
                if (query.isBlank()) {
                    input.error = getString(R.string.preference_search_hint)
                    return@setOnClickListener
                }
                val button = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                button.isEnabled = false
                lifecycleScope.launch {
                    try {
                        val results = Ui.data(api.searchIngredients(query))
                        dialog.dismiss()
                        if (results.isEmpty()) {
                            android.widget.Toast.makeText(this@PreferencesActivity, getString(R.string.preference_no_ingredient), android.widget.Toast.LENGTH_SHORT).show()
                        } else {
                            val checked=BooleanArray(results.size)
                            val pick=AlertDialog.Builder(this@PreferencesActivity)
                                .setTitle(title)
                                .setMultiChoiceItems(results.map{it.name}.toTypedArray(),checked){_,index,value->checked[index]=value}
                                .setNegativeButton(android.R.string.cancel,null)
                                .setNeutralButton(R.string.preference_select_all,null)
                                .setPositiveButton(R.string.preference_add_selected,null)
                                .create()
                            pick.setOnShowListener{
                                pick.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener{
                                    val all=checked.any{!it}
                                    for(i in checked.indices){checked[i]=all;pick.listView.setItemChecked(i,all)}
                                    pick.getButton(AlertDialog.BUTTON_NEUTRAL).text=getString(if(all)R.string.preference_select_none else R.string.preference_select_all)
                                }
                                pick.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
                                    val chosen=results.filterIndexed{i,_->checked[i]}
                                    if(chosen.isEmpty()){android.widget.Toast.makeText(this@PreferencesActivity,getString(R.string.preference_select_one),android.widget.Toast.LENGTH_SHORT).show();return@setOnClickListener}
                                    pick.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=false
                                    lifecycleScope.launch{
                                        try{
                                            chosen.forEach{ item-> Ui.data(api.savePreference(PreferenceRequest(kind=kind,ingredientId=item.id,ingredientName=item.name))) }
                                            pick.dismiss();android.widget.Toast.makeText(this@PreferencesActivity,getString(R.string.preference_added_many,chosen.size),android.widget.Toast.LENGTH_SHORT).show();load()
                                        }catch(e:CancellationException){throw e}catch(e:Exception){Ui.toast(this@PreferencesActivity,e);pick.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=true}
                                    }
                                }
                            }
                            pick.show()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Ui.toast(this@PreferencesActivity, e)
                        button.isEnabled = true
                    }
                }
            }
        }
        dialog.show()
        input.requestFocus()
    }

    private fun editDialog(
        kind: String,
        ingredientId: Long?,
        ingredientName: String,
        existing: UserPreference?
    ) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(4))
        }
        if (ingredientName.isNotBlank()) {
            box.addView(Ui.text(this, ingredientName, 18f, true))
        }
        val note = Ui.field(this, getString(R.string.preference_note_hint), existing?.note.orEmpty(), true).apply {
            minLines = 3
            maxLines = 6
        }
        box.addView(note, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        var recipeId: Long? = existing?.recipeId
        var recipeName: String = existing?.recipeName.orEmpty()
        fun recipeLabel() = if (recipeName.isBlank()) getString(R.string.preference_link_recipe_short)
        else getString(R.string.preference_related, recipeName)

        val kindLabel = getString(if (kind == "LIKE") R.string.preference_like else R.string.preference_avoid)
        val title = if (existing != null) getString(R.string.preference_edit)
        else "$kindLabel · ${ingredientName.ifBlank { getString(R.string.preference_custom) }}"
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setNeutralButton(recipeLabel(), null)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.preference_save, null)
            .create()
        dialog.setOnShowListener {
            val link = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
            link.setOnClickListener {
                recipeTarget = { id, name ->
                    recipeId = id
                    recipeName = name
                    link.text = recipeLabel()
                }
                recipePicker.launch(
                    Intent(this, RecipePickerActivity::class.java)
                        .putExtra("pick_one", true))
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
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
                            ingredientId = ingredientId,
                            ingredientName = ingredientName,
                            note = noteText,
                            recipeId = recipeId)
                        val saved = existing?.id?.let { id -> api.updatePreference(id, request) }
                            ?: api.savePreference(request)
                        Ui.data(saved)
                        dialog.dismiss()
                        android.widget.Toast.makeText(this@PreferencesActivity, getString(R.string.preference_saved), android.widget.Toast.LENGTH_SHORT).show()
                        load()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Ui.toast(this@PreferencesActivity, e)
                        if (dialog.isShowing) button.isEnabled = true
                    }
                }
            }
        }
        dialog.show()
    }

    private fun sharePreferences() {
        if (rows.isEmpty()) {
            android.widget.Toast.makeText(this, R.string.preference_empty_like, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val dialog = BottomSheetDialog(this)
        val sheet = Ui.box(this, 0).apply { setPadding(dp(18), dp(10), dp(18), dp(16)) }
        val head = Ui.row(this)
        head.addView(Ui.text(this, getString(R.string.preference_share_title), 21f, true), LinearLayout.LayoutParams(0, -2, 1f))
        val selectAll = Ui.pillButton(this, getString(R.string.preference_select_all)) {}
        head.addView(selectAll)
        sheet.addView(head)
        val hint = Ui.text(this, getString(R.string.preference_share_hint), 13f).apply { setTextColor(Ui.muted); setPadding(0, dp(4), 0, dp(6)) }
        sheet.addView(hint)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sheet.addView(body)
        val selected = mutableSetOf<Long>()
        val checks = mutableListOf<CheckBox>()
        var all = false
        lateinit var send: com.google.android.material.button.MaterialButton
        send = Ui.button(this, getString(R.string.preference_share_action), true) {
            if (selected.isEmpty()) return@button
            lifecycleScope.launch {
                try {
                    send.isEnabled = false
                    val share = Ui.data(api.sharePreferences(PreferenceShareRequest(selected.toList())))
                    dialog.dismiss()
                    sharePublicLink(share.path)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { Ui.toast(this@PreferencesActivity, e); send.isEnabled = true }
            }
        }.apply { isEnabled = false; alpha = 0.45f }
        fun update() {
            send.isEnabled = selected.isNotEmpty()
            send.alpha = if (selected.isEmpty()) 0.45f else 1f
            all = selected.size == rows.size
            checks.forEach { it.isChecked = it.tag as Long in selected }
            selectAll.text = getString(if (all) R.string.preference_select_none else R.string.preference_select_all)
        }
        rows.forEach { preference ->
            val label = preference.ingredientName.ifBlank { preference.note }.ifBlank { getString(R.string.preference_custom) }
            val check = CheckBox(this).apply {
                text = label + if (preference.kind == "AVOID") "  ·  ${getString(R.string.preference_avoid)}" else ""
                textSize = 15f
                setTextColor(Ui.ink)
                tag = preference.id
                setOnCheckedChangeListener { _, value ->
                    val id = preference.id ?: return@setOnCheckedChangeListener
                    if (value) selected.add(id) else selected.remove(id)
                    update()
                }
            }
            checks.add(check)
            body.addView(check, LinearLayout.LayoutParams(-1, -2))
        }
        selectAll.setOnClickListener {
            if (all) selected.clear() else rows.mapNotNull { it.id }.forEach { selected.add(it) }
            update()
        }
        sheet.addView(send, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        dialog.setContentView(Ui.scroll(this, sheet))
        dialog.setOnShowListener { update() }
        dialog.show()
    }

    private fun sharePublicLink(path: String) {
        val url = ApiClient.publicShareUrl(path)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.preference_share_subject))
            putExtra(Intent.EXTRA_TEXT, getString(R.string.preference_share_message, url))
        }
        startActivity(Intent.createChooser(send, getString(R.string.preference_share)))
    }

    /** Production API is api.familyrecipes.live; public pages live on familyrecipes.live. */

    private fun confirmDelete(preference: UserPreference) {
        AlertDialog.Builder(this)
            .setMessage(R.string.preference_delete_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val id = preference.id ?: return@setPositiveButton
                lifecycleScope.launch {
                    try {
                        Ui.data(api.deletePreference(id))
                        load()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Ui.toast(this@PreferencesActivity, e)
                    }
                }
            }
            .show()
    }
}
