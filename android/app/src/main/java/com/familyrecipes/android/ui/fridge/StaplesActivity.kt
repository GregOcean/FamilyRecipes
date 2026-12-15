package com.familyrecipes.android.ui.fridge

import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatImageButton
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.*
import com.familyrecipes.android.data.model.*
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.util.*
import com.google.gson.Gson
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody

class StaplesActivity : AppCompatActivity() {
    private val account = LocalStore.account
    private val api get() = ApiClient.getAccountService(account)
    private var kitchen = PreferenceManager.currentKitchenId
    private lateinit var root: LinearLayout
    private var model: KitchenStaple? = null
    private var editing = false
    private var busy = false
    private var draftKey = ""
    private var selecting = false
    private val selected = linkedSetOf<Long>()
    private val density get() = resources.displayMetrics.density
    private fun dp(n: Int) = (density * n).toInt()

    private val gallery = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) runTask {
            val file = InventoryImages.copy(this@StaplesActivity, uri)
            try {
                val url = Ui.data(
                    api.uploadImage(
                        MultipartBody.Part.createFormData(
                            "file",
                            file.name,
                            file.asRequestBody("image/jpeg".toMediaType())
                        ),
                        "inventory"
                    )
                )
                model = model!!.copy(images = model!!.images + url)
                persist()
                editor()
            } finally {
                file.delete()
            }
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (!AuthUtil.requireLogin(this)) {
            finish()
            return
        }
        root = Ui.box(this)
        setContentView(Ui.scroll(this, root))
        kitchen = state?.getLong("kitchen")?.takeIf { it > 0 } ?: kitchen
        runTask {
            if (kitchen == null) kitchen = Ui.data(api.getKitchens()).firstOrNull()?.id
            val id = intent.getLongExtra("staple_id", 0)
            draftKey = "staple:$kitchen:$id"
            val saved = LocalStore.instance.records().get(account, "draft", draftKey)
            if (state?.getBoolean("editing") == true || intent.getBooleanExtra("new", false)) {
                model = saved?.let { Gson().fromJson(it, KitchenStaple::class.java) }
                    ?: KitchenStaple(
                        kitchenId = kitchen,
                        name = intent.getStringExtra("name").orEmpty(),
                        ingredientId = intent.getLongExtra("ingredient_id", 0).takeIf { it > 0 },
                        images = listOfNotNull(intent.getStringExtra("image"))
                    )
                editor()
            } else if (id > 0) {
                model = Ui.data(api.staple(id))
                detail()
            } else {
                listing()
            }
        }
    }

    override fun onSaveInstanceState(s: Bundle) {
        s.putBoolean("editing", editing)
        kitchen?.let { s.putLong("kitchen", it) }
        super.onSaveInstanceState(s)
    }

    private fun persist() {
        if (editing && model != null) DraftWrites.put(account, draftKey, Gson().toJson(model))
    }

    override fun onStop() {
        persist()
        super.onStop()
    }

    private fun header(title: Int, trailing: View? = null, onBack: (() -> Unit)? = null) {
        root.removeAllViews()
        root.addView(Ui.row(this).apply {
            addView(Ui.back(this@StaplesActivity) { onBack?.invoke() ?: finish() })
            addView(
                Ui.text(this@StaplesActivity, getString(title), 21f, true),
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            trailing?.let { addView(it) }
        })
    }

    private fun runTask(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        lifecycleScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@StaplesActivity, e)
                if (root.childCount == 0) {
                    root.addView(Ui.button(this@StaplesActivity, getString(R.string.social_retry)) { recreate() })
                }
            } finally {
                busy = false
            }
        }
    }

    private fun selectionBar() {
        val bar = Ui.row(this).apply { setPadding(0, dp(4), 0, dp(8)) }
        bar.addView(
            Ui.text(this, getString(R.string.batch_selected, selected.size), 14f, true)
                .apply { setPadding(0, 0, dp(8), 0) },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        bar.addView(
            Ui.pillButton(
                this,
                getString(
                    if (selected.size == currentIds().size && currentIds().isNotEmpty()) R.string.batch_clear_all
                    else R.string.batch_select_all
                )
            ) {
                if (selected.size == currentIds().size) selected.clear() else selected.addAll(currentIds())
                reload()
            },
            LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
        )
        bar.addView(
            Ui.pillButton(this, getString(R.string.batch_share)) { shareSelected() },
            LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
        )
        val delete = Ui.pillButton(this, getString(R.string.batch_delete)) { deleteSelected() }
            .apply { setTextColor(Color.rgb(179, 38, 30)) }
        bar.addView(delete)
        root.addView(bar, LinearLayout.LayoutParams(-1, -2))
    }

    private fun reload(fetch: Boolean = false) {
        lifecycleScope.launch { listing(fetch) }
    }

    private var loaded: List<KitchenStaple> = emptyList()
    private fun currentIds() = loaded.mapNotNull { it.id }

    private suspend fun listing(fetch: Boolean = true) {
        editing = false
        val scrollY = (root.parent as? ScrollView)?.scrollY ?: 0
        header(
            R.string.staples_title,
            if (selecting) Ui.pillButton(this, getString(R.string.batch_cancel)) {
                selecting = false; selected.clear(); reload()
            } else Ui.pillButton(this, getString(R.string.batch_select)) {
                selecting = true; selected.clear(); reload()
            }
        )
        root.addView(Ui.button(this, getString(R.string.staple_new), true) {
            selecting = false
            selected.clear()
            runTask {
                draftKey = "staple:$kitchen:0"
                model = LocalStore.instance.records().get(account, "draft", draftKey)
                    ?.let { Gson().fromJson(it, KitchenStaple::class.java) }
                    ?: KitchenStaple(kitchenId = kitchen)
                editor()
            }
        })
        if (selecting) selectionBar()
        if (fetch || loaded.isEmpty()) loaded = Ui.data(api.staples(requireNotNull(kitchen)))
        if (loaded.isEmpty()) root.addView(Ui.text(this, getString(R.string.staple_empty)).apply { setTextColor(Ui.muted) })
        loaded.forEach { s ->
            val card = Ui.card(this)
            val row = Ui.row(this)
            if (selecting) {
                val check = CheckBox(this).apply {
                    isChecked = selected.contains(s.id)
                    isClickable = false
                    isFocusable = false
                }
                row.addView(check, LinearLayout.LayoutParams(dp(36), dp(48)).apply { gravity = Gravity.CENTER_VERTICAL })
            }
            val thumb = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = s.name
                background = GradientDrawable().apply {
                    setColor(getColor(R.color.primary_light))
                    cornerRadius = dp(12).toFloat()
                }
                clipToOutline = true
            }
            val size = dp(84)
            row.addView(thumb, LinearLayout.LayoutParams(size, size))
            Glide.with(this)
                .load(MediaImages.model(s.images.firstOrNull()))
                .placeholder(R.drawable.placeholder_recipe)
                .error(R.drawable.placeholder_recipe)
                .centerCrop()
                .into(thumb)

            val text = Ui.box(this, 0).apply { setBackgroundColor(Color.TRANSPARENT) }
            text.addView(Ui.text(this, s.name, 17f, true).apply { setPadding(0, 0, 0, dp(2)) })
            if (s.brand.isNotBlank()) {
                text.addView(Ui.text(this, getString(R.string.staple_inline_brand, s.brand), 13.5f).apply {
                    setTextColor(Ui.primaryDark)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, 0, 0, dp(2))
                })
            }
            if (s.notes.isNotBlank()) {
                text.addView(Ui.text(this, getString(R.string.staple_inline_notes, s.notes), 12.5f).apply {
                    setTextColor(Ui.muted)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, 0, 0, dp(2))
                })
            }
            val photoMeta = resources.getQuantityString(R.plurals.staple_photo_count, s.images.size, s.images.size)
            val linkCount = s.purchaseLinks.orEmpty().size
            val metaLine = if (linkCount > 0) {
                "$photoMeta · ${getString(R.string.staple_purchase_link_inline_count, linkCount)}"
            } else {
                photoMeta
            }
            text.addView(
                Ui.text(
                    this,
                    metaLine,
                    12f
                ).apply {
                    setTextColor(if (linkCount > 0) Ui.blue else Ui.muted)
                    setPadding(0, 0, 0, 0)
                }
            )
            row.addView(text, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
            if (!selecting) {
                val more = AppCompatImageButton(this).apply {
                    setImageResource(R.drawable.ic_more_vert)
                    imageTintList = android.content.res.ColorStateList.valueOf(Ui.ink)
                    contentDescription = getString(R.string.batch_more)
                    setBackgroundColor(Color.TRANSPARENT)
                    setPadding(dp(9), dp(9), dp(9), dp(9))
                    setOnClickListener { itemActions(s) }
                }
                row.addView(more, LinearLayout.LayoutParams(dp(40), dp(40)).apply { gravity = Gravity.CENTER_VERTICAL })
            }
            card.addView(row)
            card.setOnClickListener {
                if (selecting) {
                    s.id?.let { id -> if (!selected.remove(id)) selected.add(id) }
                    reload()
                } else {
                    selecting = false
                    selected.clear()
                    model = s
                    detail()
                }
            }
            root.addView(card)
        }
        if (scrollY > 0) root.post { (root.parent as? ScrollView)?.scrollTo(0, scrollY) }
    }

    private fun itemActions(s: KitchenStaple) {
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        s.purchaseLinks.orEmpty().firstOrNull()?.let { firstLink ->
            actions.add(getString(R.string.staple_purchase_link_open) to {
                openPurchaseUrl(firstLink.url)
            })
        }
        actions.add(getString(R.string.staple_stock) to {
            startActivity(Intent(this, AddIngredientActivity::class.java).putExtra("staple_id", s.id))
        })
        actions.add(getString(R.string.staple_share) to { chooseGroup(listOf(s)) })
        actions.add(getString(R.string.staple_share_external) to { shareExternal(s) })
        if (s.editable) {
            actions.add(getString(R.string.staple_edit) to {
                selecting = false; selected.clear(); draftKey = "staple:${s.kitchenId}:${s.id}"; model = s; editor()
            })
            actions.add(getString(R.string.staple_delete) to {
                AlertDialog.Builder(this)
                    .setMessage(R.string.staple_delete_confirm)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        runTask {
                            Ui.ok(api.deleteStaple(s.id!!))
                            if (intent.getLongExtra("staple_id", 0L) > 0L) finish() else listing()
                        }
                    }
                    .show()
            })
        } else {
            actions.add(getString(R.string.staple_copy) to {
                runTask { model = Ui.data(api.copyStaple(s.id!!, requireNotNull(kitchen))); detail() }
            })
        }
        Ui.chooseSheet(this, s.name, actions.map { it.first }) { picked ->
            picked.firstOrNull()?.let { actions.getOrNull(it)?.second?.invoke() }
        }
    }

    private fun shareSelected() {
        if (selected.isEmpty()) {
            Toast.makeText(this, R.string.batch_nothing_selected, Toast.LENGTH_SHORT).show()
            return
        }
        val items = loaded.filter { it.id != null && selected.contains(it.id) }
        chooseGroup(items)
    }

    private fun chooseGroup(items: List<KitchenStaple>) {
        runTask {
            if (items.isEmpty()) return@runTask
            val groups = Ui.data(api.getGroupsList())
            if (groups.isEmpty()) {
                Toast.makeText(this@StaplesActivity, R.string.staple_no_group, Toast.LENGTH_SHORT).show()
                return@runTask
            }
            Ui.chooseSheet(
                this@StaplesActivity,
                if (items.size == 1) getString(R.string.staple_share) else getString(R.string.batch_share_confirm, items.size),
                groups.map { it.name }
            ) { picked ->
                val i = picked.firstOrNull() ?: return@chooseSheet
                runTask {
                    var ok = 0
                    var fail = 0
                    items.forEach { s ->
                        runCatching {
                            Ui.data(
                                api.shareStaple(
                                    requireNotNull(s.id),
                                    ChatShareRequest(requireNotNull(groups[i].id), java.util.UUID.randomUUID().toString())
                                )
                            )
                        }.onSuccess { ok++ }.onFailure { fail++ }
                    }
                    Toast.makeText(
                        this@StaplesActivity,
                        getString(if (fail == 0) R.string.batch_done_count else R.string.batch_failed_count, if (fail == 0) ok else fail),
                        Toast.LENGTH_SHORT
                    ).show()
                    selecting = false
                    selected.clear()
                    if (model != null && items.size == 1) detail() else reload(true)
                }
            }
        }
    }

    private fun deleteSelected() {
        if (selected.isEmpty()) {
            Toast.makeText(this, R.string.batch_nothing_selected, Toast.LENGTH_SHORT).show()
            return
        }
        val ids = selected.toList()
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.batch_delete_confirm, ids.size))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                runTask {
                    var ok = 0
                    var fail = 0
                    ids.forEach { id ->
                        runCatching { Ui.ok(api.deleteStaple(id)) }.onSuccess { ok++ }.onFailure { fail++ }
                    }
                    Toast.makeText(
                        this@StaplesActivity,
                        getString(if (fail == 0) R.string.batch_done_count else R.string.batch_failed_count, if (fail == 0) ok else fail),
                        Toast.LENGTH_SHORT
                    ).show()
                    selecting = false
                    selected.clear()
                    listing()
                }
            }
            .show()
    }

    private fun shareExternal(s: KitchenStaple) {
        runTask {
            val share = Ui.data(api.publicShareStaple(requireNotNull(s.id)))
            val url = ApiClient.publicShareUrl(share.path)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, s.name)
                putExtra(Intent.EXTRA_TEXT, getString(R.string.staple_share_public_message, s.name, url))
            }
            startActivity(Intent.createChooser(send, getString(R.string.staple_share_external)))
        }
    }

    /** 点击照片弹出全屏完整原图预览（完整看清包装正面、配料表与规格，不被裁切）。 */
    private fun showFullImagePreview(url: String) {
        val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val container = FrameLayout(this).apply {
            setBackgroundColor(0xEE000000.toInt())
            setOnClickListener { dialog.dismiss() }
        }
        val iv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = model?.name
            setOnClickListener { dialog.dismiss() }
        }
        Glide.with(this).load(MediaImages.model(url)).into(iv)
        container.addView(iv, FrameLayout.LayoutParams(-1, -1).apply {
            setMargins(dp(12), dp(24), dp(12), dp(24))
        })
        val closeBtn = TextView(this).apply {
            text = "✕"
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(0x66000000)
                cornerRadius = dp(18).toFloat()
            }
            setOnClickListener { dialog.dismiss() }
        }
        container.addView(closeBtn, FrameLayout.LayoutParams(dp(36), dp(36)).apply {
            gravity = Gravity.TOP or Gravity.END
            setMargins(dp(16), dp(20), dp(16), dp(16))
        })
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.setContentView(container, ViewGroup.LayoutParams(-1, -1))
        dialog.show()
    }

    private fun buildPhotoPreviewCard(url: String?, maxHeightDp: Int = 240): View? {
        if (url.isNullOrBlank()) return null
        val frame = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Ui.surfaceAlt)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Ui.outlineSoft)
            }
            clipToOutline = true
            isClickable = true
            isFocusable = true
            setOnClickListener { showFullImagePreview(url) }
        }
        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            maxHeight = dp(maxHeightDp)
            minimumHeight = dp(140)
            contentDescription = model?.name
        }
        frame.addView(image, FrameLayout.LayoutParams(-1, -2))
        Glide.with(this)
            .load(MediaImages.model(url))
            .placeholder(R.drawable.placeholder_recipe)
            .error(R.drawable.placeholder_recipe)
            .into(image)
        return frame
    }

    /**
     * 结构化常备用品详情页：
     * 每一项均带明确的字段名、含义说明、未填状态与完整不截断照片，并直接提供补入库存/分享/编辑操作。
     */
    private fun detail() {
        editing = false
        selecting = false
        selected.clear()
        val s = model!!

        val trailingRow = Ui.row(this)
        if (s.editable) {
            trailingRow.addView(
                Ui.pillButton(this, getString(R.string.edit)) {
                    draftKey = "staple:${s.kitchenId}:${s.id}"
                    editor()
                },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(4) }
            )
        }
        if (s.id != null) {
            trailingRow.addView(
                AppCompatImageButton(this).apply {
                    setImageResource(R.drawable.ic_more_vert)
                    imageTintList = android.content.res.ColorStateList.valueOf(Ui.ink)
                    contentDescription = getString(R.string.batch_more)
                    setBackgroundColor(Color.TRANSPARENT)
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    setOnClickListener { itemActions(s) }
                },
                LinearLayout.LayoutParams(dp(38), dp(38))
            )
        }
        val openedDirectly = intent.getLongExtra("staple_id", 0L) > 0L || intent.getBooleanExtra("new", false)
        header(
            R.string.staples_title,
            trailingRow,
            onBack = {
                if (openedDirectly) finish() else reload(true)
            }
        )

        // 1. 顶部温情档案用途提示条
        root.addView(
            Ui.text(this, getString(R.string.staple_detail_banner), 12.5f, true).apply {
                setTextColor(Ui.primaryDark)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = GradientDrawable().apply {
                    setColor(Ui.pale)
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), Ui.outlineSoft)
                }
            },
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        )

        // 2. 结构化字段信息卡（每项清楚标出字段名称、用途含义与填写值）
        val infoCard = Ui.card(this)
        fun addLabeledBlock(
            fieldTitle: String,
            helperDesc: String?,
            valueText: String,
            isEmptyValue: Boolean = false,
            largeValue: Boolean = false,
            showTopDivider: Boolean = true
        ): TextView {
            if (showTopDivider) {
                infoCard.addView(
                    View(this).apply { setBackgroundColor(Ui.outlineSoft) },
                    LinearLayout.LayoutParams(-1, 1).apply {
                        topMargin = dp(10)
                        bottomMargin = dp(10)
                    }
                )
            }
            infoCard.addView(
                Ui.text(this, fieldTitle, 12.5f, true).apply {
                    setTextColor(Ui.primaryDark)
                    setPadding(0, 0, 0, dp(2))
                }
            )
            if (!helperDesc.isNullOrBlank()) {
                infoCard.addView(
                    Ui.text(this, helperDesc, 11.5f).apply {
                        setTextColor(Ui.muted)
                        setPadding(0, 0, 0, dp(4))
                    }
                )
            }
            val valTv = Ui.text(this, valueText, if (largeValue) 20f else 15.5f, largeValue).apply {
                setTextColor(if (isEmptyValue) Ui.muted else Ui.ink)
                setPadding(0, dp(2), 0, 0)
                setLineSpacing(dp(2).toFloat(), 1.05f)
            }
            infoCard.addView(valTv)
            return valTv
        }

        addLabeledBlock(
            fieldTitle = getString(R.string.staple_field_name),
            helperDesc = null,
            valueText = s.name,
            largeValue = true,
            showTopDivider = false
        )

        addLabeledBlock(
            fieldTitle = getString(R.string.staple_brand),
            helperDesc = getString(R.string.staple_brand_desc),
            valueText = s.brand.ifBlank { getString(R.string.staple_brand_empty) },
            isEmptyValue = s.brand.isBlank()
        )

        val linkedTv = addLabeledBlock(
            fieldTitle = getString(R.string.staple_field_ingredient),
            helperDesc = getString(R.string.staple_link_explain),
            valueText = if (s.ingredientId != null) "#${s.ingredientId}" else getString(R.string.staple_link_none),
            isEmptyValue = s.ingredientId == null
        )
        s.ingredientId?.let { id ->
            lifecycleScope.launch {
                try {
                    val ingredient = Ui.data(api.getIngredient(id))
                    if (model?.ingredientId == id) {
                        val cat = ingredient.category?.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
                        linkedTv.text = "${ingredient.name}$cat"
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }

        addLabeledBlock(
            fieldTitle = getString(R.string.staple_notes),
            helperDesc = getString(R.string.staple_notes_desc),
            valueText = s.notes.ifBlank { getString(R.string.staple_notes_empty) },
            isEmptyValue = s.notes.isBlank()
        )
        root.addView(infoCard)

        // 2.5 外卖 / 店铺 / 网购链接卡（可一键跳转购买或复制链接）
        val linksCard = Ui.card(this)
        linksCard.addView(
            Ui.text(this, getString(R.string.staple_purchase_links_title), 13f, true).apply {
                setTextColor(Ui.primaryDark)
                setPadding(0, 0, 0, dp(2))
            }
        )
        linksCard.addView(
            Ui.text(this, getString(R.string.staple_purchase_links_desc), 11.5f).apply {
                setTextColor(Ui.muted)
                setPadding(0, 0, 0, dp(8))
            }
        )
        val links = s.purchaseLinks.orEmpty().filter { it.url.isNotBlank() }
        if (links.isEmpty()) {
            linksCard.addView(
                Ui.text(this, getString(R.string.staple_purchase_links_empty), 14.5f).apply {
                    setTextColor(Ui.muted)
                }
            )
        } else {
            links.forEachIndexed { idx, lk ->
                val platform = LinkPlatform.fromUrl(lk.url)
                val badgeText = lk.source?.takeIf { it.isNotBlank() } ?: platform.label
                val itemBox = Ui.box(this, 0).apply {
                    setPadding(dp(11), dp(9), dp(11), dp(9))
                    background = GradientDrawable().apply {
                        setColor(Ui.surfaceAlt)
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(1), Ui.outlineSoft)
                    }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { openPurchaseUrl(lk.url) }
                }
                val topRow = Ui.row(this)
                topRow.addView(
                    Ui.text(this, "🏪 " + lk.title.ifBlank { lk.url }, 14.5f, true).apply {
                        setTextColor(Ui.ink)
                        setPadding(0, 0, dp(6), 0)
                    },
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                topRow.addView(
                    Ui.text(this, badgeText, 11f, true).apply {
                        setTextColor(Color.WHITE)
                        setPadding(dp(8), dp(2), dp(8), dp(2))
                        background = GradientDrawable().apply {
                            setColor(platform.background.toInt())
                            cornerRadius = dp(10).toFloat()
                        }
                    }
                )
                itemBox.addView(topRow)
                if (!lk.notes.isNullOrBlank()) {
                    itemBox.addView(
                        Ui.text(this, lk.notes, 12.5f).apply {
                            setTextColor(Ui.ink)
                            setPadding(0, dp(4), 0, 0)
                        }
                    )
                }
                itemBox.addView(
                    Ui.text(this, lk.url, 11.5f).apply {
                        setTextColor(Ui.muted)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.MIDDLE
                        setPadding(0, dp(3), 0, dp(6))
                    }
                )
                val actionRow = Ui.row(this)
                actionRow.addView(
                    Ui.pillButton(this, getString(R.string.staple_purchase_link_open)) {
                        openPurchaseUrl(lk.url)
                    },
                    LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
                )
                actionRow.addView(
                    Ui.pillButton(this, getString(R.string.staple_purchase_link_copy)) {
                        copyPurchaseUrl(lk.url)
                    },
                    LinearLayout.LayoutParams(-2, -2)
                )
                itemBox.addView(actionRow)
                linksCard.addView(
                    itemBox,
                    LinearLayout.LayoutParams(-1, -2).apply {
                        if (idx < links.lastIndex) bottomMargin = dp(8)
                    }
                )
            }
        }
        root.addView(linksCard)

        // 3. 包装与实物照片卡（完整比例展示瓶身/包装，支持点击全屏看大图）
        if (s.images.isNotEmpty()) {
            val photoCard = Ui.card(this)
            photoCard.addView(
                Ui.text(
                    this,
                    "${getString(R.string.staple_field_photos)} · ${
                        resources.getQuantityString(R.plurals.staple_photo_count, s.images.size, s.images.size)
                    }",
                    13f,
                    true
                ).apply {
                    setTextColor(Ui.primaryDark)
                    setPadding(0, 0, 0, dp(8))
                }
            )
            s.images.forEachIndexed { idx, url ->
                buildPhotoPreviewCard(url, maxHeightDp = 260)?.let { pv ->
                    photoCard.addView(
                        pv,
                        LinearLayout.LayoutParams(-1, -2).apply {
                            if (idx < s.images.lastIndex) bottomMargin = dp(10)
                        }
                    )
                }
            }
            root.addView(photoCard)
        }

        // 4. 底部高频快捷动作区（一键补入实时库存 / 发到群聊 / 分享给家人）
        if (s.id != null) {
            root.addView(
                Ui.button(this, "＋ " + getString(R.string.staple_stock), true) {
                    startActivity(Intent(this, AddIngredientActivity::class.java).putExtra("staple_id", s.id))
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
                }
            )
            val shareRow = Ui.row(this).apply { setPadding(0, dp(6), 0, dp(8)) }
            shareRow.addView(
                Ui.button(this, getString(R.string.staple_share), false) { chooseGroup(listOf(s)) },
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) }
            )
            shareRow.addView(
                Ui.button(this, getString(R.string.staple_share_external), false) { shareExternal(s) },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            root.addView(shareRow)
        }
    }

    /**
     * 结构化新建/编辑表单：
     * 每个输入框上方都有常驻标题与填写示例，输入文字后也不会丢失字段含义。
     */
    private fun editor() {
        editing = true
        val s = model!!
        val hasSavedId = (s.id ?: 0L) > 0L
        header(
            if (hasSavedId) R.string.staple_edit else R.string.staple_new,
            onBack = {
                if (hasSavedId) detail() else finish()
            }
        )

        root.addView(
            Ui.text(this, getString(R.string.staple_editor_intro), 13f).apply {
                setTextColor(Ui.muted)
                setPadding(dp(2), 0, dp(2), dp(8))
            }
        )

        val formCard = Ui.card(this)
        fun addLabeledInput(
            titleRes: Int,
            descRes: Int?,
            placeholderRes: Int,
            value: String,
            multi: Boolean = false,
            topGap: Int = 10,
            change: (String) -> Unit
        ) {
            formCard.addView(
                Ui.text(this, getString(titleRes), 13.5f, true).apply {
                    setTextColor(Ui.primaryDark)
                    setPadding(0, if (topGap > 0) dp(topGap) else 0, 0, dp(2))
                }
            )
            if (descRes != null) {
                formCard.addView(
                    Ui.text(this, getString(descRes), 12f).apply {
                        setTextColor(Ui.muted)
                        setPadding(0, 0, 0, dp(4))
                    }
                )
            }
            val f = Ui.field(this, getString(placeholderRes), value, multi)
            formCard.addView(f)
            f.doAfterTextChanged {
                change(it.toString())
                persist()
            }
        }

        addLabeledInput(
            titleRes = R.string.staple_field_name_req,
            descRes = null,
            placeholderRes = R.string.staple_name_placeholder,
            value = s.name,
            topGap = 0
        ) { model = model!!.copy(name = it) }

        addLabeledInput(
            titleRes = R.string.staple_brand,
            descRes = R.string.staple_brand_desc,
            placeholderRes = R.string.staple_brand_placeholder,
            value = s.brand
        ) { model = model!!.copy(brand = it) }

        addLabeledInput(
            titleRes = R.string.staple_notes,
            descRes = R.string.staple_notes_desc,
            placeholderRes = R.string.staple_notes_placeholder,
            value = s.notes,
            multi = true
        ) { model = model!!.copy(notes = it) }

        // 关联标准食材区块
        formCard.addView(
            Ui.text(this, getString(R.string.staple_field_ingredient_opt), 13.5f, true).apply {
                setTextColor(Ui.primaryDark)
                setPadding(0, dp(12), 0, dp(2))
            }
        )
        formCard.addView(
            Ui.text(this, getString(R.string.staple_link_explain), 12f).apply {
                setTextColor(Ui.muted)
                setPadding(0, 0, 0, dp(6))
            }
        )
        val linkRow = Ui.row(this).apply {
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(Ui.surfaceAlt)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Ui.outlineSoft)
            }
        }
        val linkLabel = Ui.text(this, getString(R.string.staple_link_none), 14f, true).apply {
            setTextColor(if (s.ingredientId != null) Ui.ink else Ui.muted)
        }
        linkRow.addView(linkLabel, LinearLayout.LayoutParams(0, -2, 1f))
        linkRow.addView(
            Ui.pillButton(this, getString(R.string.staple_link_ingredient)) { pickIngredient() },
            LinearLayout.LayoutParams(-2, -2).apply { if (s.ingredientId != null) marginEnd = dp(6) }
        )
        if (s.ingredientId != null) {
            linkRow.addView(
                Ui.pillButton(this, getString(R.string.staple_link_clear)) {
                    model = model!!.copy(ingredientId = null)
                    persist()
                    editor()
                }
            )
        }
        formCard.addView(linkRow)
        s.ingredientId?.let { id ->
            linkLabel.text = getString(R.string.staple_link_value, "#$id")
            lifecycleScope.launch {
                try {
                    val ingredient = Ui.data(api.getIngredient(id))
                    if (model?.ingredientId == id) {
                        linkLabel.text = getString(R.string.staple_link_value, ingredient.name)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
        root.addView(formCard)

        // 外卖 / 店铺 / 网购链接编辑区块
        val linksEditCard = Ui.card(this)
        linksEditCard.addView(
            Ui.text(this, getString(R.string.staple_purchase_links_opt), 13.5f, true).apply {
                setTextColor(Ui.primaryDark)
                setPadding(0, 0, 0, dp(2))
            }
        )
        linksEditCard.addView(
            Ui.text(this, getString(R.string.staple_purchase_links_desc), 12f).apply {
                setTextColor(Ui.muted)
                setPadding(0, 0, 0, dp(8))
            }
        )
        val currentLinks = s.purchaseLinks.orEmpty()
        currentLinks.forEachIndexed { idx, lk ->
            val platform = LinkPlatform.fromUrl(lk.url)
            val badge = lk.source?.takeIf { it.isNotBlank() } ?: platform.label
            val rowCard = Ui.box(this, 0).apply {
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = GradientDrawable().apply {
                    setColor(Ui.surfaceAlt)
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), Ui.outlineSoft)
                }
            }
            val headRow = Ui.row(this)
            headRow.addView(
                Ui.text(this, "🏪 ${lk.title.ifBlank { lk.url }}", 14f, true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            headRow.addView(
                Ui.text(this, badge, 11f, true).apply {
                    setTextColor(Ui.primaryDark)
                    setPadding(dp(6), dp(1), dp(6), dp(1))
                    background = GradientDrawable().apply {
                        setColor(Ui.pale)
                        cornerRadius = dp(8).toFloat()
                    }
                }
            )
            rowCard.addView(headRow)
            if (!lk.notes.isNullOrBlank()) {
                rowCard.addView(
                    Ui.text(this, lk.notes, 12f).apply {
                        setTextColor(Ui.muted)
                        setPadding(0, dp(2), 0, 0)
                    }
                )
            }
            rowCard.addView(
                Ui.text(this, lk.url, 11.5f).apply {
                    setTextColor(Ui.muted)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.MIDDLE
                    setPadding(0, dp(2), 0, dp(6))
                }
            )
            val btnRow = Ui.row(this)
            btnRow.addView(
                Ui.pillButton(this, getString(R.string.edit)) {
                    showPurchaseLinkDialog(idx)
                },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
            )
            btnRow.addView(
                Ui.pillButton(this, getString(R.string.staple_purchase_link_remove)) {
                    val updated = model!!.purchaseLinks.orEmpty().filterIndexed { j, _ -> j != idx }
                    model = model!!.copy(purchaseLinks = updated)
                    persist()
                    editor()
                }.apply { setTextColor(Color.rgb(179, 38, 30)) },
                LinearLayout.LayoutParams(-2, -2)
            )
            rowCard.addView(btnRow)
            linksEditCard.addView(rowCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
        if (currentLinks.size < 20) {
            linksEditCard.addView(
                Ui.button(this, "＋ " + getString(R.string.staple_purchase_link_add)) {
                    showPurchaseLinkDialog(-1)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(-1, -2)
                }
            )
        }
        root.addView(linksEditCard)

        // 照片区块
        val photoCard = Ui.card(this)
        photoCard.addView(
            Ui.text(this, getString(R.string.staple_field_photos_req), 13.5f, true).apply {
                setTextColor(Ui.primaryDark)
                setPadding(0, 0, 0, dp(2))
            }
        )
        photoCard.addView(
            Ui.text(this, getString(R.string.staple_photo_explain), 12f).apply {
                setTextColor(Ui.muted)
                setPadding(0, 0, 0, dp(8))
            }
        )
        s.images.forEachIndexed { i, url ->
            buildPhotoPreviewCard(url, maxHeightDp = 210)?.let { pv ->
                photoCard.addView(pv, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
            }
            photoCard.addView(
                Ui.button(this, getString(R.string.staple_remove_photo)) {
                    model = model!!.copy(images = model!!.images.filterIndexed { j, _ -> i != j })
                    persist()
                    editor()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
                }
            )
        }
        if (s.images.size < 6) {
            photoCard.addView(
                Ui.button(this, "＋ " + getString(R.string.staple_photos)) {
                    gallery.launch("image/*")
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(-1, -2)
                }
            )
        }
        root.addView(photoCard)

        root.addView(
            Ui.button(this, getString(R.string.staple_save), true) {
                if (model!!.name.isBlank() || model!!.images.isEmpty()) {
                    Toast.makeText(this, R.string.staple_required, Toast.LENGTH_SHORT).show()
                    return@button
                }
                runTask {
                    val payload = model!!.copy(purchaseLinks = model!!.purchaseLinks.orEmpty())
                    model = Ui.data(api.saveStaple(payload))
                    DraftWrites.clear(account, draftKey)
                    detail()
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(12) }
            }
        )
    }

    private fun pickIngredient() {
        val search = Ui.field(this, getString(R.string.staple_link_search), "")
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(results, LinearLayout.LayoutParams(-1, -2)) }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(search)
            addView(scroll, LinearLayout.LayoutParams(-1, dp(300)))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.staple_link_title)
            .setView(content)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        var job: Job? = null
        fun searchNow(keyword: String) {
            job?.cancel()
            job = lifecycleScope.launch {
                results.removeAllViews()
                results.addView(Ui.text(this@StaplesActivity, getString(R.string.loading), 14f))
                try {
                    val list = Ui.data(api.searchIngredients(keyword.trim())).take(20)
                    results.removeAllViews()
                    if (list.isEmpty()) {
                        results.addView(
                            Ui.text(this@StaplesActivity, getString(R.string.staple_link_empty), 14f)
                                .apply { setTextColor(Ui.muted) }
                        )
                    }
                    list.forEach { ingredient ->
                        val row = Ui.row(this@StaplesActivity).apply {
                            setPadding(0, dp(9), 0, dp(9))
                            isClickable = true
                            isFocusable = true
                            addView(
                                Ui.text(this@StaplesActivity, ingredient.name, 16f),
                                LinearLayout.LayoutParams(0, -2, 1f)
                            )
                            ingredient.category?.takeIf { it.isNotBlank() }?.let {
                                addView(Ui.text(this@StaplesActivity, it, 12f).apply { setTextColor(Ui.muted) })
                            }
                            setOnClickListener {
                                model = model?.copy(ingredientId = ingredient.id)
                                persist()
                                dialog.dismiss()
                                editor()
                            }
                        }
                        results.addView(row)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    results.removeAllViews()
                    results.addView(
                        Ui.text(this@StaplesActivity, Ui.errorMessage(this@StaplesActivity, e), 13f)
                            .apply { setTextColor(Ui.muted) }
                    )
                }
            }
        }
        search.doAfterTextChanged { searchNow(it.toString()) }
        dialog.setOnDismissListener { job?.cancel() }
        dialog.show()
        searchNow("")
    }

    private fun extractPurchaseUrlAndTitle(raw: String): Pair<String?, String?> {
        val text = raw.trim()
        if (text.isEmpty()) return null to null
        val match = Regex("https?://[^\\s<>\"，。！？；（）]+", RegexOption.IGNORE_CASE).find(text) ?: return null to null
        val cleanUrl = match.value.trimEnd('.', ',', '!', ';', ':', '）', ')')
        val uri = runCatching { java.net.URI(cleanUrl) }.getOrNull() ?: return null to null
        if (uri.scheme?.lowercase() !in listOf("http", "https") || uri.host.isNullOrBlank()) {
            return null to null
        }
        val remainder = text.replace(match.value, " ")
            .replace(Regex("[【】\\[\\]「」]"), " ")
            .lines()
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() && !it.contains("复制") && !it.contains("打开") }
            ?.take(120)
        return cleanUrl to remainder
    }

    private fun showPurchaseLinkDialog(editIndex: Int) {
        val curList = model?.purchaseLinks.orEmpty()
        if (editIndex < 0 && curList.size >= 20) {
            Toast.makeText(this, R.string.staple_purchase_link_limit, Toast.LENGTH_SHORT).show()
            return
        }
        val existing = curList.getOrNull(editIndex)
        val box = Ui.box(this)
        val urlInput = Ui.field(this, getString(R.string.staple_purchase_link_url_hint), existing?.url.orEmpty(), true).apply {
            minLines = 2
            filters = arrayOf(android.text.InputFilter.LengthFilter(1500))
        }
        val titleInput = Ui.field(this, getString(R.string.staple_purchase_link_title_hint), existing?.title.orEmpty()).apply {
            filters = arrayOf(android.text.InputFilter.LengthFilter(200))
        }
        val notesInput = Ui.field(this, getString(R.string.staple_purchase_link_notes_hint), existing?.notes.orEmpty(), true).apply {
            minLines = 2
            filters = arrayOf(android.text.InputFilter.LengthFilter(500))
        }
        box.addView(Ui.text(this, getString(R.string.staple_purchase_link_url_label), 13.5f, true))
        box.addView(urlInput)
        box.addView(Ui.text(this, getString(R.string.staple_purchase_link_title_label), 13.5f, true).apply { setPadding(0, dp(8), 0, 0) })
        box.addView(titleInput)
        box.addView(Ui.text(this, getString(R.string.staple_purchase_link_notes_label), 13.5f, true).apply { setPadding(0, dp(8), 0, 0) })
        box.addView(notesInput)

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (editIndex >= 0) R.string.staple_purchase_link_edit else R.string.staple_purchase_link_add)
            .setView(Ui.scroll(this, box))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val (cleanUrl, extractedTitle) = extractPurchaseUrlAndTitle(urlInput.text?.toString().orEmpty())
                if (cleanUrl == null) {
                    urlInput.error = getString(R.string.restaurant_link_url_invalid)
                    return@setOnClickListener
                }
                val platform = LinkPlatform.fromUrl(cleanUrl)
                val typedTitle = titleInput.text?.toString().orEmpty().trim()
                val baseName = model?.name.orEmpty().trim()
                val finalTitle = when {
                    typedTitle.isNotEmpty() -> typedTitle.take(200)
                    !extractedTitle.isNullOrBlank() -> extractedTitle
                    platform != LinkPlatform.WEB && baseName.isNotEmpty() -> "${platform.label} · $baseName"
                    baseName.isNotEmpty() -> baseName
                    else -> platform.label
                }
                val newLink = StaplePurchaseLink(
                    title = finalTitle,
                    url = cleanUrl,
                    source = platform.label,
                    notes = notesInput.text?.toString().orEmpty().trim().takeIf { it.isNotEmpty() }
                )
                val next = curList.toMutableList()
                if (editIndex in next.indices) next[editIndex] = newLink else next.add(newLink)
                model = model!!.copy(purchaseLinks = next)
                persist()
                dialog.dismiss()
                editor()
            }
        }
        dialog.show()
    }

    private fun openPurchaseUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        } catch (e: Exception) {
            copyPurchaseUrl(url)
        }
    }

    private fun copyPurchaseUrl(url: String) {
        val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("purchase_link", url))
        Toast.makeText(this, R.string.staple_purchase_link_copied, Toast.LENGTH_SHORT).show()
    }
}
