package com.familyrecipes.android.ui.fridge

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.LocalStore
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.IngredientEntriesRequest
import com.familyrecipes.android.data.model.IngredientEntry
import com.familyrecipes.android.data.model.IngredientEstimateRequest
import com.familyrecipes.android.data.model.ReceiptImportRequest
import com.familyrecipes.android.data.model.ReceiptItem
import com.familyrecipes.android.data.model.ReceiptTextRequest
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.familyrecipes.android.ui.design.UiStrings
import com.google.gson.Gson
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody

/**
 * 扫小票入库（与扫好友名片统一逻辑）：
 * - 无未提交草稿时，进入即直接开启全屏相机取景页，同屏提供「快门拍照」「从相册选」「补光灯」；
 * - 未拍直接返回则一级退出，不残留多余空白中转页；
 * - 拍照或选图识别后自动切为食材核对清单页，支持修改数量、存储位置与保质期后一键入库。
 */
class ReceiptActivity : AppCompatActivity() {
    private data class Row(
        var name: String = "",
        var quantity: String = "",
        var storage: String = "",
        var days: String = "",
        var ingredientId: Long? = null,
        var expiry: String = ""
    )

    private data class Draft(
        var rows: MutableList<Row> = mutableListOf(),
        var image: String? = null,
        var pending: ReceiptImportRequest? = null
    )

    private val mode get() = if (intent.getStringExtra("mode") == "item") "item" else "receipt"
    private val scopeAccount = LocalStore.account
    private val account = PreferenceManager.userId
    private val server = PreferenceManager.baseUrl.trimEnd('/')
    private var kitchen = PreferenceManager.currentKitchenId
    private val json = Gson()
    private val prefs by lazy { getSharedPreferences("receipt_drafts", MODE_PRIVATE) }
    private val key get() = "receipt:$server:$account:$kitchen:$mode"
    private var draft = Draft()
    private var busy = false
    private var expandedRow: Int? = null
    private var ocr: ReceiptOcr? = null

    // 相机取景状态
    private var showingCamera = false
    private var torchOn = false
    private var imageCapture: ImageCapture? = null
    private var boundCamera: Camera? = null
    private var cameraProvider: ProcessCameraProvider? = null

    private val cameraPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (showingCamera) render()
            if (!granted) {
                Toast.makeText(this, R.string.receipt_camera_permission, Toast.LENGTH_LONG).show()
            }
        }

    private val gallery =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                showingCamera = false
                prepare(uri)
            }
        }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (account <= 0 || !com.familyrecipes.android.util.AuthUtil.requireLogin(this)) {
            finish()
            return
        }
        kitchen = state?.getLong("receipt_kitchen")?.takeIf { it > 0 } ?: kitchen
        showingCamera = state?.getBoolean("showing_camera") ?: false

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (showingCamera && (draft.rows.isNotEmpty() || draft.pending != null)) {
                    // 从草稿核对页点了“重新拍摄”进入相机时，按返回回到草稿核对页
                    unbindCamera()
                    showingCamera = false
                    render()
                } else {
                    finish()
                }
            }
        })

        initialize(state)
    }

    private fun loading(state: Bundle?, failed: Boolean = false) {
        val root = Ui.box(this)
        root.addView(Ui.back(this) { finish() })
        root.addView(Ui.text(this, getString(if (failed) R.string.inventory_loading_failed else R.string.inventory_loading), 18f))
        if (failed) root.addView(Ui.button(this, getString(R.string.social_retry), true) { initialize(state) })
        else root.addView(ProgressBar(this))
        setContentView(root)
    }

    private fun initialize(state: Bundle?) {
        loading(state)
        lifecycleScope.launch {
            if (kitchen == null) {
                try {
                    kitchen = Ui.data(ApiClient.getAccountService(scopeAccount).getKitchens()).firstOrNull()?.id
                    PreferenceManager.currentKitchenId = kitchen
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    loading(state, true)
                    return@launch
                }
            }
            if (!currentAccount()) {
                finish()
                return@launch
            }
            if (kitchen == null) {
                loading(state, true)
                return@launch
            }
            draft = runCatching { json.fromJson(prefs.getString(key, null), Draft::class.java) }.getOrNull()
                ?: if (mode == "receipt") {
                    runCatching { json.fromJson(prefs.getString("receipt:$account:$kitchen", null), Draft::class.java) }.getOrNull()
                        ?: Draft()
                } else Draft()
            persist()
            // 没有待确认草稿时，与扫好友名片一样直接进入全屏相机页！
            if (state == null && draft.rows.isEmpty() && draft.pending == null) {
                showingCamera = true
            }
            render()
        }
    }

    override fun onSaveInstanceState(state: Bundle) {
        kitchen?.let { state.putLong("receipt_kitchen", it) }
        state.putBoolean("showing_camera", showingCamera)
        super.onSaveInstanceState(state)
    }

    override fun onDestroy() {
        unbindCamera()
        ocr?.close()
        super.onDestroy()
    }

    private fun persist() {
        prefs.edit().putString(key, json.toJson(draft)).apply()
    }

    private fun currentAccount() =
        account == PreferenceManager.userId &&
            server == PreferenceManager.baseUrl.trimEnd('/') &&
            PreferenceManager.isLoggedIn()

    private fun render() {
        if (showingCamera && !busy) {
            renderCameraScreen()
        } else {
            unbindCamera()
            renderReviewScreen()
        }
    }

    // ==================== 1. 全屏小票相机取景页（同屏支持快门拍照 + 从相册选 + 补光灯） ====================

    private fun renderCameraScreen() {
        val hasPerm =
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        val previewView = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
        root.addView(previewView, FrameLayout.LayoutParams(-1, -1))

        // 中央小票对齐引导虚框
        if (hasPerm) {
            val guideFrame = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(2), 0x66FFFFFF, dp(8).toFloat(), dp(6).toFloat())
                }
            }
            root.addView(
                guideFrame,
                FrameLayout.LayoutParams(
                    (resources.displayMetrics.widthPixels * 0.80f).toInt(),
                    (resources.displayMetrics.heightPixels * 0.58f).toInt(),
                    Gravity.CENTER
                )
            )
        }

        // 顶部悬浮返回按钮 + 标题胶囊
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(12))
        }
        val backBtn = ImageButton(this).apply {
            setImageResource(R.drawable.ic_arrow_back)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            contentDescription = UiStrings.s(R.string.ui_5f411223ca)
            setPadding(dp(11), dp(11), dp(11), dp(11))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x88000000.toInt())
                setStroke(dp(1), 0x44FFFFFF)
            }
            setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        }
        topBar.addView(backBtn, LinearLayout.LayoutParams(dp(44), dp(44)))

        val titlePill = TextView(this).apply {
            text = getString(if (mode == "item") R.string.inventory_item_scan else R.string.receipt_title)
            textSize = 16f
            setTextColor(Color.WHITE)
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = GradientDrawable().apply {
                setColor(0x77000000)
                cornerRadius = dp(18).toFloat()
            }
        }
        topBar.addView(
            titlePill,
            LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginStart = dp(12)
                marginEnd = dp(56)
            }
        )
        root.addView(topBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        // 未授权相机引导层
        if (!hasPerm) {
            val permBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(28), dp(28), dp(28), dp(28))
                addView(TextView(this@ReceiptActivity).apply {
                    text = getString(R.string.receipt_camera_permission)
                    textSize = 15f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    setPadding(0, 0, 0, dp(16))
                })
                addView(Ui.button(this@ReceiptActivity, getString(R.string.scan_grant_camera), true) {
                    cameraPermission.launch(Manifest.permission.CAMERA)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(-2, -2)
                })
            }
            root.addView(permBox, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
            cameraPermission.launch(Manifest.permission.CAMERA)
        }

        // 底部操控台：左侧「从相册选」 + 中间大号双环拍照快门 + 右侧「补光灯」
        val bottomDock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22), dp(14), dp(22), dp(34))
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(0xAA000000.toInt(), 0x00000000)
            )
        }

        val galleryChip = buildCameraDockPill("🖼️ " + getString(R.string.scan_gallery_short)) {
            gallery.launch("image/*")
        }
        bottomDock.addView(galleryChip, LinearLayout.LayoutParams(0, dp(42), 1f))

        // 中央白色双环拍照快门键
        val shutterOuter = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x33FFFFFF)
                setStroke(dp(3), Color.WHITE)
            }
            isClickable = hasPerm
            isFocusable = hasPerm
            alpha = if (hasPerm) 1f else 0.4f
            contentDescription = getString(R.string.inventory_camera)
            val inner = View(this@ReceiptActivity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.WHITE)
                }
            }
            addView(inner, FrameLayout.LayoutParams(dp(54), dp(54), Gravity.CENTER))
            setOnClickListener { capturePhotoFromPreview() }
        }
        bottomDock.addView(
            shutterOuter,
            LinearLayout.LayoutParams(dp(70), dp(70)).apply {
                marginStart = dp(16)
                marginEnd = dp(16)
            }
        )

        lateinit var torchChip: TextView
        torchChip = buildCameraDockPill("🔦 " + getString(R.string.receipt_torch_label)) {
            val cam = boundCamera ?: return@buildCameraDockPill
            if (cam.cameraInfo.hasFlashUnit()) {
                torchOn = !torchOn
                cam.cameraControl.enableTorch(torchOn)
                (torchChip.background as? GradientDrawable)?.setColor(
                    if (torchOn) 0xCCDF8A1E.toInt() else 0xAA1F2429.toInt()
                )
            }
        }
        bottomDock.addView(torchChip, LinearLayout.LayoutParams(0, dp(42), 1f))
        root.addView(bottomDock, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        setContentView(root)
        if (hasPerm) {
            startCameraPreview(previewView)
        }
    }

    private fun buildCameraDockPill(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            paint.isFakeBoldText = true
            maxLines = 1
            background = GradientDrawable().apply {
                setColor(0xAA1F2429.toInt())
                cornerRadius = dp(21).toFloat()
                setStroke(dp(1), 0x55FFFFFF)
            }
            setPadding(dp(8), 0, dp(8), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    private fun startCameraPreview(previewView: PreviewView) {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (isFinishing || isDestroyed || !showingCamera) return@addListener
            try {
                val provider = future.get()
                cameraProvider = provider
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .build()
                imageCapture = capture
                provider.unbindAll()
                boundCamera = provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    capture
                )
                if (torchOn && boundCamera?.cameraInfo?.hasFlashUnit() == true) {
                    boundCamera?.cameraControl?.enableTorch(true)
                }
            } catch (e: Exception) {
                Ui.toast(this, e)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun unbindCamera() {
        torchOn = false
        runCatching { cameraProvider?.unbindAll() }
        boundCamera = null
        imageCapture = null
    }

    private fun capturePhotoFromPreview() {
        val capture = imageCapture ?: return
        if (busy) return
        val outFile = runCatching { File.createTempFile("receipt-camera-", ".jpg", cacheDir) }.getOrNull() ?: return
        val outputOptions = ImageCapture.OutputFileOptions.Builder(outFile).build()
        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    unbindCamera()
                    showingCamera = false
                    prepare(Uri.fromFile(outFile))
                }

                override fun onError(exception: ImageCaptureException) {
                    outFile.delete()
                    Ui.toast(this@ReceiptActivity, exception)
                }
            }
        )
    }

    // ==================== 2. 识别结果与食材核对入库页 ====================

    private fun renderReviewScreen() {
        val root = Ui.box(this)
        root.addView(Ui.row(this).apply {
            addView(Ui.back(this@ReceiptActivity) { finish() })
            addView(Ui.text(this@ReceiptActivity, getString(if (mode == "item") R.string.inventory_item_scan else R.string.receipt_title), 22f, true))
        })
        val body = Ui.box(this, 0)
        body.addView(Ui.text(this, getString(if (mode == "item") R.string.inventory_item_help else R.string.receipt_help), 14f).apply {
            setTextColor(Ui.muted)
            setPadding(0, 0, 0, dp(8))
        })
        if (draft.pending != null) body.addView(Ui.text(this, getString(R.string.receipt_pending)))
        if (draft.pending == null) {
            val captureRow = Ui.row(this).apply { setPadding(0, dp(2), 0, dp(8)) }
            captureRow.addView(
                Ui.button(this, getString(R.string.receipt_rescan_camera), false) {
                    replace {
                        showingCamera = true
                        render()
                    }
                }.apply { isEnabled = !busy },
                LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (draft.image?.let { File(it).length() > 0 } == true) marginEnd = dp(6)
                }
            )
            if (draft.image?.let { File(it).length() > 0 } == true) {
                captureRow.addView(
                    Ui.button(this, getString(R.string.receipt_retry_scan), false) { replace { recognize() } }.apply {
                        isEnabled = !busy
                    },
                    LinearLayout.LayoutParams(0, -2, 0.85f).apply { marginStart = dp(6) }
                )
            }
            body.addView(captureRow)
        }
        if (busy) {
            val loadingCard = Ui.card(this).apply {
                val r = Ui.row(this@ReceiptActivity).apply { gravity = Gravity.CENTER_VERTICAL }
                r.addView(ProgressBar(this@ReceiptActivity), LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(12) })
                r.addView(Ui.text(this@ReceiptActivity, getString(if (draft.pending == null) R.string.receipt_working else R.string.receipt_saving), 15f, true))
                addView(r)
            }
            body.addView(loadingCard)
        }
        val locked = busy || draft.pending != null
        draft.rows.toList().forEachIndexed { index, row ->
            val card = Ui.card(this)
            val heading = Ui.row(this)
            heading.addView(Ui.field(this, getString(R.string.receipt_name), row.name).apply {
                isEnabled = !locked
                doAfterTextChanged {
                    if (row.name != it.toString()) {
                        row.name = it.toString()
                        row.ingredientId = null
                        persist()
                    }
                }
            }, LinearLayout.LayoutParams(0, -2, 2f))
            heading.addView(Ui.field(this, getString(R.string.receipt_quantity), row.quantity).apply {
                isEnabled = !locked
                doAfterTextChanged { row.quantity = it.toString(); persist() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(heading)

            val storageLabels = mapOf("常温" to R.string.receipt_room, "冷藏" to R.string.receipt_cold, "冷冻" to R.string.receipt_frozen)
            val label = storageLabels[row.storage]?.let { getString(it) } ?: getString(R.string.receipt_unspecified)
            card.addView(Ui.button(this, "$label · ${row.expiry.ifBlank { row.days.ifBlank { getString(R.string.inventory_unknown_expiry) } }} ▾") {
                expandedRow = if (expandedRow == index) null else index
                render()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            })
            if (expandedRow == index) {
                val values = listOf("", "常温", "冷藏", "冷冻")
                card.addView(
                    Ui.select(
                        this,
                        listOf(R.string.receipt_unspecified, R.string.receipt_room, R.string.receipt_cold, R.string.receipt_frozen).map { getString(it) },
                        values.indexOf(row.storage).coerceAtLeast(0)
                    ) { i ->
                        if (row.storage != values[i]) {
                            row.storage = values[i]
                            row.days = ""
                            persist()
                            estimate(row)
                        }
                    }.apply { isEnabled = !locked }
                )
                card.addView(Ui.field(this, getString(R.string.inventory_optional_expiry), row.days).apply {
                    isEnabled = !locked
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    doAfterTextChanged { row.days = it.toString(); persist() }
                })
                card.addView(Ui.field(this, getString(R.string.inventory_date_optional), row.expiry).apply {
                    isEnabled = !locked
                    doAfterTextChanged { row.expiry = it.toString(); persist() }
                })
                if (!locked) {
                    val rowActions = Ui.row(this).apply { setPadding(0, dp(6), 0, 0) }
                    rowActions.addView(
                        Ui.button(this, getString(R.string.inventory_select_match), false) { match(row) },
                        LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) }
                    )
                    rowActions.addView(
                        Ui.button(this, getString(R.string.receipt_remove), false) {
                            draft.rows.remove(row)
                            expandedRow = null
                            persist()
                            render()
                        },
                        LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(6) }
                    )
                    card.addView(rowActions)
                }
            }
            body.addView(card)
        }
        if (draft.rows.isNotEmpty()) {
            val submitRow = Ui.row(this).apply { setPadding(0, dp(8), 0, dp(6)) }
            if (!locked) {
                submitRow.addView(
                    Ui.button(this, getString(R.string.receipt_clear), false) {
                        replace {
                            draft.rows.clear()
                            persist()
                            showingCamera = true
                            render()
                        }
                    },
                    LinearLayout.LayoutParams(0, -2, 0.85f).apply { marginEnd = dp(8) }
                )
            }
            submitRow.addView(
                Ui.button(this, getString(if (draft.pending == null) R.string.receipt_save else R.string.receipt_retry), true) { save() }.apply {
                    isEnabled = !busy
                },
                LinearLayout.LayoutParams(0, -2, 1.25f)
            )
            body.addView(submitRow)
        }
        root.addView(Ui.scroll(this, body), LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun replace(action: () -> Unit) {
        if (busy) return
        if (draft.rows.isEmpty()) action()
        else AlertDialog.Builder(this)
            .setMessage(R.string.receipt_replace)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> action() }
            .show()
    }

    private fun prepare(uri: Uri) {
        if (busy) return
        showingCamera = false
        busy = true
        render()
        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    contentResolver.openInputStream(uri).use { android.graphics.BitmapFactory.decodeStream(it, null, options) }
                    require(options.outWidth > 0 && options.outHeight > 0) { getString(R.string.receipt_image_error) }
                    options.inSampleSize = 1
                    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 4096 ||
                        (options.outWidth / options.inSampleSize).toLong() * (options.outHeight / options.inSampleSize) > 16_000_000L
                    ) {
                        options.inSampleSize *= 2
                    }
                    options.inJustDecodeBounds = false
                    var bitmap = contentResolver.openInputStream(uri).use {
                        android.graphics.BitmapFactory.decodeStream(it, null, options)
                    } ?: error(getString(R.string.receipt_image_error))
                    val orientation = contentResolver.openInputStream(uri).use { input ->
                        if (input == null) 1 else runCatching {
                            android.media.ExifInterface(input).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)
                        }.getOrDefault(1)
                    }
                    val matrix = android.graphics.Matrix().apply {
                        when (orientation) {
                            2 -> setScale(-1f, 1f)
                            3 -> setRotate(180f)
                            4 -> setScale(1f, -1f)
                            5 -> { setRotate(90f); postScale(-1f, 1f) }
                            6 -> setRotate(90f)
                            7 -> { setRotate(-90f); postScale(-1f, 1f) }
                            8 -> setRotate(-90f)
                        }
                    }
                    if (orientation in 2..8) {
                        val rotated = android.graphics.Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                        if (rotated !== bitmap) bitmap.recycle()
                        bitmap = rotated
                    }
                    val dest = File.createTempFile("receipt-", ".jpg", cacheDir)
                    try {
                        dest.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
                    } finally {
                        bitmap.recycle()
                    }
                    require(dest.length() <= 8 * 1024 * 1024) { getString(R.string.receipt_image_error) }
                    dest
                }
                draft.image?.let { if (it != file.absolutePath) File(it).delete() }
                draft.image = file.absolutePath
                persist()
                if (uri.scheme == "file" && uri.path?.let {
                        File(it).parentFile == cacheDir && File(it).name.startsWith("receipt-camera-")
                    } == true
                ) {
                    File(uri.path!!).delete()
                }
                busy = false
                recognize()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                busy = false
                if (draft.rows.isEmpty()) showingCamera = true
                render()
                Ui.toast(this@ReceiptActivity, e)
            }
        }
    }

    private fun recognize() {
        if (busy || !currentAccount()) return
        val file = draft.image?.let { File(it) } ?: return
        busy = true
        render()
        lifecycleScope.launch {
            try {
                val items = if (mode == "receipt") recognizeText(file) else recognizeImage(file)
                if (!currentAccount()) return@launch
                draft.rows = items.map {
                    Row(
                        it.name.orEmpty(),
                        it.quantity.orEmpty(),
                        it.storage.orEmpty(),
                        it.estimatedDays?.toString().orEmpty(),
                        it.ingredientId,
                        it.expiryDate.orEmpty()
                    )
                }.toMutableList()
                persist()
                if (items.isEmpty()) {
                    Toast.makeText(this@ReceiptActivity, R.string.receipt_empty, Toast.LENGTH_LONG).show()
                    showingCamera = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@ReceiptActivity, e)
            } finally {
                busy = false
                render()
            }
        }
    }

    private suspend fun recognizeText(file: File): List<ReceiptItem> {
        val text = try {
            (ocr ?: ReceiptOcr(this).also { ocr = it }).read(file)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ""
        }
        if (text.isBlank()) return recognizeImage(file)
        return try {
            Ui.data(ApiClient.getAccountVisionService(scopeAccount).recognizeReceiptText(ReceiptTextRequest(kitchen!!, text, mode)))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Toast.makeText(this, R.string.receipt_ocr_fallback, Toast.LENGTH_SHORT).show()
            recognizeImage(file)
        }
    }

    private suspend fun recognizeImage(file: File): List<ReceiptItem> {
        val part = MultipartBody.Part.createFormData("image", "receipt.jpg", file.asRequestBody("image/jpeg".toMediaType()))
        return Ui.data(ApiClient.getAccountVisionService(scopeAccount).recognizeReceipt(kitchen!!, part, mode))
    }

    private fun match(row: Row) {
        lifecycleScope.launch {
            try {
                val result = Ui.data(
                    ApiClient.getAccountService(scopeAccount).resolveIngredientEntries(
                        IngredientEntriesRequest(listOf(IngredientEntry(row.name)), false, row.storage)
                    )
                ).first()
                val choices = (listOfNotNull(result.ingredient) + result.candidates).distinctBy { it.id }
                val current = choices.indexOfFirst { it.id == row.ingredientId }
                Ui.chooseSheet(
                    this@ReceiptActivity,
                    getString(R.string.inventory_select_match),
                    choices.map { it.name } + getString(R.string.inventory_keep_name),
                    setOfNotNull(current.takeIf { it >= 0 })
                ) { picked ->
                    val i = picked.firstOrNull() ?: return@chooseSheet
                    row.ingredientId = choices.getOrNull(i)?.id
                    persist()
                    render()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@ReceiptActivity, e)
            }
        }
    }

    private fun estimate(row: Row) {
        val storage = row.storage
        val name = row.name
        lifecycleScope.launch {
            try {
                val result = Ui.data(
                    ApiClient.getAccountService(scopeAccount).estimateIngredient(
                        IngredientEstimateRequest(row.ingredientId, name, storage)
                    )
                )
                if (currentAccount() && !busy && draft.pending == null && draft.rows.contains(row) && row.storage == storage && row.name == name) {
                    row.days = result.estimatedDays?.toString().orEmpty()
                    persist()
                    render()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@ReceiptActivity, e)
            }
        }
    }

    private fun save() {
        if (busy || !currentAccount()) return
        if (draft.pending == null) {
            if (draft.rows.isEmpty() || draft.rows.any {
                    it.name.isBlank() ||
                        it.name.length > 50 ||
                        it.quantity.length > 50 ||
                        it.storage !in listOf("", "常温", "冷藏", "冷冻") ||
                        (it.days.isNotBlank() && (it.days.toIntOrNull() ?: 0) !in 1..3650) ||
                        (it.expiry.isNotBlank() && runCatching { LocalDate.parse(it.expiry) }.isFailure)
                }
            ) {
                Toast.makeText(this, R.string.inventory_receipt_optional, Toast.LENGTH_LONG).show()
                return
            }
            draft.pending = ReceiptImportRequest(
                UUID.randomUUID().toString(),
                kitchen!!,
                draft.rows.map {
                    ReceiptItem(
                        it.name.trim(),
                        it.quantity.trim().ifBlank { null },
                        it.storage.ifBlank { null },
                        it.days.toIntOrNull(),
                        it.ingredientId,
                        it.expiry.ifBlank { null }
                    )
                }
            )
            persist()
        }
        busy = true
        render()
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    check(prefs.edit().putString(key, json.toJson(draft)).commit()) { "Unable to save draft" }
                }
                val response = ApiClient.getAccountService(scopeAccount).importReceipt(draft.pending!!)
                if (response.code() in listOf(400, 403, 404)) {
                    draft.pending = null
                    persist()
                }
                val count = Ui.data(response)
                prefs.edit().remove(key).remove("receipt:$account:$kitchen").apply()
                draft.image?.let { File(it).delete() }
                Toast.makeText(this@ReceiptActivity, getString(R.string.receipt_success, count), Toast.LENGTH_LONG).show()
                finish()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@ReceiptActivity, e)
            } finally {
                busy = false
                if (!isFinishing) render()
            }
        }
    }
}
