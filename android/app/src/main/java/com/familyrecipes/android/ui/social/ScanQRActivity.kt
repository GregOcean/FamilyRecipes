package com.familyrecipes.android.ui.social

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.LocalStore
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.familyrecipes.android.ui.design.UiStrings
import com.familyrecipes.android.util.InventoryImages
import com.familyrecipes.android.util.QRCodeUtil
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.client.android.Intents
import com.google.zxing.common.HybridBinarizer
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeResult
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 一体化好友名片扫码页（单层相机预览 + 同屏「从相册选码」与「我的名片码」）：
 * 退出即直接返回上一页，不再出现多余的二级中转页面。
 */
class ScanQRActivity : AppCompatActivity() {
    private val scopeAccount = LocalStore.account
    private val account = PreferenceManager.userId
    private val server = PreferenceManager.baseUrl
    private fun active() =
        PreferenceManager.isLoggedIn() && account == PreferenceManager.userId && server == PreferenceManager.baseUrl

    private lateinit var barcodeView: DecoratedBarcodeView
    private lateinit var permissionOverlay: LinearLayout
    private var hasCameraPermission = false
    private var busy = false
    private var handlingCode = false
    private var pendingId: Long? = null

    private val cameraPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            hasCameraPermission = granted
            updatePermissionUi()
            if (granted) resumeScannerIfIdle()
        }

    private val gallery =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null && !busy) {
                busy = true
                handlingCode = true
                pauseScanner()
                lifecycleScope.launch {
                    try {
                        val file = InventoryImages.copy(this@ScanQRActivity, uri)
                        val content = withContext(Dispatchers.Default) {
                            try {
                                val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: error("Invalid image")
                                try {
                                    val pixels = IntArray(bitmap.width * bitmap.height)
                                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                                    MultiFormatReader().decode(
                                        BinaryBitmap(HybridBinarizer(RGBLuminanceSource(bitmap.width, bitmap.height, pixels))),
                                        mapOf(
                                            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                                            DecodeHintType.TRY_HARDER to true
                                        )
                                    ).text
                                } finally {
                                    bitmap.recycle()
                                }
                            } finally {
                                file.delete()
                            }
                        }
                        busy = false
                        handleDecoded(content)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        busy = false
                        handlingCode = false
                        Toast.makeText(this@ScanQRActivity, R.string.scan_retry, Toast.LENGTH_LONG).show()
                        resumeScannerIfIdle()
                    }
                }
            }
        }

    private val barcodeCallback = object : BarcodeCallback {
        override fun barcodeResult(result: BarcodeResult?) {
            val text = result?.text?.takeIf { it.isNotBlank() } ?: return
            if (busy || handlingCode) return
            handlingCode = true
            pauseScanner()
            handleDecoded(text)
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (!com.familyrecipes.android.util.AuthUtil.requireLogin(this)) {
            finish()
            return
        }
        pendingId = state?.getLong("pending_id")?.takeIf { it > 0 }

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        // 1. 全屏相机二维码取景器
        barcodeView = DecoratedBarcodeView(this).apply {
            barcodeView.decoderFactory = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
            initializeFromIntent(Intent().apply {
                putExtra(Intents.Scan.PROMPT_MESSAGE, "")
            })
            setStatusText("")
            decodeContinuous(barcodeCallback)
        }
        root.addView(barcodeView, FrameLayout.LayoutParams(-1, -1))

        // 2. 顶部悬浮返回按钮 + 标题胶囊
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
            setOnClickListener { finish() }
        }
        topBar.addView(backBtn, LinearLayout.LayoutParams(dp(44), dp(44)))

        val titlePill = TextView(this).apply {
            text = getString(R.string.scan_friend_title)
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

        // 3. 未授权相机时的同屏柔和引导层
        permissionOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(28), dp(28), dp(28))
            visibility = View.GONE
            addView(TextView(this@ScanQRActivity).apply {
                text = getString(R.string.inventory_camera_denied)
                textSize = 15f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setPadding(0, 0, 0, dp(16))
            })
            addView(Ui.button(this@ScanQRActivity, getString(R.string.scan_grant_camera), true) {
                cameraPermission.launch(Manifest.permission.CAMERA)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(-2, -2)
            })
        }
        root.addView(permissionOverlay, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))

        // 4. 底部同屏工具栏：「从相册选码」 + 「我的名片码」并排，无需退回二级页！
        val bottomDock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(12), dp(20), dp(34))
        }
        bottomDock.addView(
            buildOverlayActionChip("🖼️  " + getString(R.string.scan_gallery_short)) {
                gallery.launch("image/*")
            },
            LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(8) }
        )
        bottomDock.addView(
            buildOverlayActionChip("🪪  " + getString(R.string.scan_my_qr_short)) {
                startActivity(Intent(this@ScanQRActivity, MyQRCodeActivity::class.java))
            },
            LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(8) }
        )
        root.addView(bottomDock, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        setContentView(root)

        hasCameraPermission =
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        updatePermissionUi()
        if (!hasCameraPermission) {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
        if (pendingId != null) {
            handlingCode = true
            showCard(pendingId!!)
        }
    }

    private fun buildOverlayActionChip(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            paint.isFakeBoldText = true
            background = GradientDrawable().apply {
                setColor(0xAA1F2429.toInt())
                cornerRadius = dp(23).toFloat()
                setStroke(dp(1), 0x55FFFFFF)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    private fun updatePermissionUi() {
        if (!::barcodeView.isInitialized) return
        barcodeView.visibility = if (hasCameraPermission) View.VISIBLE else View.INVISIBLE
        permissionOverlay.visibility = if (hasCameraPermission) View.GONE else View.VISIBLE
    }

    private fun resumeScannerIfIdle() {
        if (hasCameraPermission && !busy && !handlingCode && ::barcodeView.isInitialized) {
            runCatching { barcodeView.resume() }
        }
    }

    private fun pauseScanner() {
        if (::barcodeView.isInitialized) {
            runCatching { barcodeView.pause() }
        }
    }

    override fun onResume() {
        super.onResume()
        hasCameraPermission =
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        updatePermissionUi()
        resumeScannerIfIdle()
    }

    override fun onPause() {
        pauseScanner()
        super.onPause()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return (::barcodeView.isInitialized && barcodeView.onKeyDown(keyCode, event)) ||
            super.onKeyDown(keyCode, event)
    }

    override fun onSaveInstanceState(state: Bundle) {
        pendingId?.let { state.putLong("pending_id", it) }
        super.onSaveInstanceState(state)
    }

    private fun handleDecoded(content: String) {
        if (!active()) return
        val id = QRCodeUtil.parseUserCardContent(content)
        if (id == null) {
            Toast.makeText(this, R.string.scan_invalid, Toast.LENGTH_LONG).show()
            handlingCode = false
            resumeScannerIfIdle()
            return
        }
        if (id == PreferenceManager.userId) {
            Toast.makeText(this, R.string.scan_self, Toast.LENGTH_LONG).show()
            handlingCode = false
            resumeScannerIfIdle()
            return
        }
        pendingId = id
        showCard(id)
    }

    private fun showCard(id: Long) {
        if (!active()) return
        lifecycleScope.launch {
            try {
                val user = Ui.data(ApiClient.getAccountService(scopeAccount).searchFriends(id.toString()))
                    .firstOrNull { it.id == id }
                if (!active() || pendingId != id) return@launch
                if (user == null) {
                    Toast.makeText(this@ScanQRActivity, R.string.friend_not_found, Toast.LENGTH_LONG).show()
                    pendingId = null
                    handlingCode = false
                    resumeScannerIfIdle()
                    return@launch
                }
                AlertDialog.Builder(this@ScanQRActivity)
                    .setMessage(getString(R.string.scan_confirm_friend, user.username, id))
                    .setOnCancelListener {
                        pendingId = null
                        handlingCode = false
                        resumeScannerIfIdle()
                    }
                    .setNegativeButton(android.R.string.cancel) { _, _ ->
                        pendingId = null
                        handlingCode = false
                        resumeScannerIfIdle()
                    }
                    .setPositiveButton(R.string.friend_invite) { _, _ -> send(id) }
                    .show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@ScanQRActivity, e)
                pendingId = null
                handlingCode = false
                resumeScannerIfIdle()
            }
        }
    }

    private fun send(id: Long) {
        if (busy || !active()) return
        busy = true
        lifecycleScope.launch {
            try {
                Ui.ok(ApiClient.getAccountService(scopeAccount).addFriend(mapOf("friendId" to id)))
                Toast.makeText(this@ScanQRActivity, R.string.friend_pending, Toast.LENGTH_SHORT).show()
                pendingId = null
                setResult(Activity.RESULT_OK)
                finish()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@ScanQRActivity, e)
                pendingId = null
                handlingCode = false
                resumeScannerIfIdle()
            } finally {
                busy = false
            }
        }
    }
}
