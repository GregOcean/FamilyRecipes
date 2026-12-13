package com.familyrecipes.android.ui.meal

import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.familyrecipes.android.R
import org.json.JSONArray
import org.json.JSONObject

/** 圆润中英文白板手写字体（小赖字体 SIL OFL 1.1 子集）加载与缓存。 */
object HandwritingFont {
    @Volatile
    private var cached: Typeface? = null

    fun get(context: Context): Typeface {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val tf = runCatching {
                Typeface.createFromAsset(context.applicationContext.assets, "fonts/handwriting_rounded.ttf")
            }.getOrElse { Typeface.DEFAULT }
            cached = tf
            return tf
        }
    }

    fun apply(tv: TextView, lineMult: Float = 1.12f) {
        tv.typeface = get(tv.context)
        tv.setLineSpacing(0f, lineMult)
    }
}

/** 冰箱门上吸附的 5 支彩色白板马克笔。 */
enum class FridgePen(
    val key: String,
    val labelRes: Int,
    val lightInk: Int,
    val darkInk: Int,
    val capColor: Int
) {
    CHARCOAL("charcoal", R.string.fridge_pen_charcoal, 0xFF232629.toInt(), 0xFFF2F4F7.toInt(), 0xFF2B2E33.toInt()),
    TERRACOTTA("terracotta", R.string.fridge_pen_terracotta, 0xFFD13B28.toInt(), 0xFFFF8573.toInt(), 0xFFE0432E.toInt()),
    AMBER("amber", R.string.fridge_pen_amber, 0xFFC77408.toInt(), 0xFFFFBE55.toInt(), 0xFFF09018.toInt()),
    FOREST("forest", R.string.fridge_pen_forest, 0xFF1F7D4C.toInt(), 0xFF6EE0A0.toInt(), 0xFF299E60.toInt()),
    INDIGO("indigo", R.string.fridge_pen_indigo, 0xFF2858C4.toInt(), 0xFF88ADFF.toInt(), 0xFF356BE0.toInt());

    fun ink(context: Context): Int {
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return if (night) darkInk else lightInk
    }

    companion object {
        fun fromKey(key: String?): FridgePen =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: CHARCOAL
    }
}

/** 携带笔色 key 的文字颜色 Span，深浅色模式下都能自动映射高对比度墨水色。 */
class PenColorSpan(val penKey: String, color: Int) : ForegroundColorSpan(color)

/** 公告板多色手写笔迹的序列化、反序列化与实时输入染色。 */
object MemoSpanCodec {
    fun buildStyledText(
        context: Context,
        content: String,
        spansJson: String?,
        fallbackPenKey: String?
    ): SpannableStringBuilder {
        val builder = SpannableStringBuilder(content)
        if (content.isEmpty()) return builder
        val fallbackPen = FridgePen.fromKey(fallbackPenKey)
        var appliedAny = false
        if (!spansJson.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(spansJson)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val s = obj.optInt("s", 0).coerceIn(0, content.length)
                    val e = obj.optInt("e", 0).coerceIn(0, content.length)
                    if (e > s) {
                        val pen = FridgePen.fromKey(obj.optString("p", fallbackPen.key))
                        builder.setSpan(
                            PenColorSpan(pen.key, pen.ink(context)),
                            s,
                            e,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                        appliedAny = true
                    }
                }
            }
        }
        if (!appliedAny) {
            builder.setSpan(
                PenColorSpan(fallbackPen.key, fallbackPen.ink(context)),
                0,
                content.length,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return builder
    }

    fun encodeSpans(editable: CharSequence, defaultPen: FridgePen): String {
        val len = editable.length
        if (len == 0) return "[]"
        val charPens = Array(len) { defaultPen.key }
        if (editable is Spannable) {
            val spans = editable.getSpans(0, len, PenColorSpan::class.java)
            for (span in spans) {
                val s = editable.getSpanStart(span).coerceIn(0, len)
                val e = editable.getSpanEnd(span).coerceIn(0, len)
                for (idx in s until e) {
                    charPens[idx] = span.penKey
                }
            }
        }
        val arr = JSONArray()
        var runStart = 0
        var runPen = charPens[0]
        for (i in 1..len) {
            val cur = if (i < len) charPens[i] else null
            if (cur != runPen) {
                arr.put(JSONObject().put("s", runStart).put("e", i).put("p", runPen))
                if (cur != null) {
                    runStart = i
                    runPen = cur
                }
            }
        }
        return arr.toString()
    }

    fun attachLivePenWatcher(editText: EditText, activePen: () -> FridgePen) {
        var guard = false
        var lastStart = 0
        var lastCount = 0
        editText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                lastStart = start
                lastCount = count
            }
            override fun afterTextChanged(s: Editable?) {
                if (guard || s == null || lastCount <= 0) return
                val end = (lastStart + lastCount).coerceAtMost(s.length)
                val start = lastStart.coerceIn(0, end)
                if (end <= start) return
                guard = true
                try {
                    val pen = activePen()
                    s.setSpan(
                        PenColorSpan(pen.key, pen.ink(editText.context)),
                        start,
                        end,
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                } finally {
                    guard = false
                }
            }
        })
    }

    fun applyPenToSelection(editText: EditText, pen: FridgePen): Boolean {
        val text = editText.text ?: return false
        val start = minOf(editText.selectionStart, editText.selectionEnd).coerceAtLeast(0)
        val end = maxOf(editText.selectionStart, editText.selectionEnd).coerceAtMost(text.length)
        if (end <= start) return false
        text.setSpan(
            PenColorSpan(pen.key, pen.ink(editText.context)),
            start,
            end,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        return true
    }
}

/**
 * 银灰色拉丝金属冰箱门面板（极小锐利倒角 4dp，体现现代银灰金属冰箱硬朗质感）。
 * upperDoor = true 为上方冷藏室门，false 为下方冷冻室门。
 */
class BrushedSilverDoorDrawable(
    context: Context,
    private val upperDoor: Boolean
) : Drawable() {
    private val density = context.resources.displayMetrics.density
    private val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val brushPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (night) 0x10FFFFFF else 0x14FFFFFF
        strokeWidth = 1f
    }
    private val brushShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (night) 0x14000000 else 0x0B000000
        strokeWidth = 1f
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (night) 0xFF1F242B.toInt() else 0xFF969FA9.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.3f * density
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (night) 0x33FFFFFF else 0xAAFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.1f * density
    }
    private val path = Path()
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        val inset = 0.7f * density
        rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)

        val outerR = 4.5f * density
        val seamR = 1.5f * density
        val radii = if (upperDoor) {
            floatArrayOf(outerR, outerR, outerR, outerR, seamR, seamR, seamR, seamR)
        } else {
            floatArrayOf(seamR, seamR, seamR, seamR, outerR, outerR, outerR, outerR)
        }

        val colors = if (night) {
            intArrayOf(
                0xFF454C56.toInt(),
                0xFF373D46.toInt(),
                0xFF2E333B.toInt(),
                0xFF394049.toInt()
            )
        } else {
            intArrayOf(
                0xFFE3E7EC.toInt(),
                0xFFD1D7DF.toInt(),
                0xFFC3CAD3.toInt(),
                0xFFD4DAE1.toInt()
            )
        }
        fillPaint.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom * 0.6f,
            colors, floatArrayOf(0f, 0.35f, 0.75f, 1f), Shader.TileMode.CLAMP
        )

        path.reset()
        path.addRoundRect(rect, radii, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(path)
        canvas.drawPath(path, fillPaint)

        // 细腻横向金属拉丝纹理
        val step = (3.5f * density).coerceAtLeast(3f)
        var y = rect.top + step
        var toggle = false
        while (y < rect.bottom) {
            canvas.drawLine(rect.left, y, rect.right, y, if (toggle) brushPaint else brushShadowPaint)
            toggle = !toggle
            y += step
        }
        canvas.restore()

        // 顶部与左侧金属倒角高光 + 外框锐利边线
        canvas.drawLine(rect.left + outerR, rect.top + density, rect.right - outerR, rect.top + density, highlightPaint)
        canvas.drawLine(rect.left + density, rect.top + outerR, rect.left + density, rect.bottom - outerR, highlightPaint)
        canvas.drawPath(path, borderPaint)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

/** 上冷藏门与下冷冻门之间的横向深凹门缝分隔槽（一眼区分冷藏区与冷冻区）。 */
class FridgeDoorSeamView(context: Context) : View(context) {
    private val density = context.resources.displayMetrics.density
    private val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    private val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (night) 0xFF15181D.toInt() else 0xFF6B737D.toInt()
        style = Paint.Style.FILL
    }
    private val topShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (night) 0xAA000000.toInt() else 0x55000000
        strokeWidth = 1.6f * density
    }
    private val bottomHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (night) 0x38FFFFFF else 0xCCFFFFFF.toInt()
        strokeWidth = 1.2f * density
    }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val insetX = 2.5f * density
        rect.set(insetX, density, w - insetX, h - density)
        canvas.drawRoundRect(rect, 1.5f * density, 1.5f * density, groovePaint)
        canvas.drawLine(insetX, density, w - insetX, density, topShadowPaint)
        canvas.drawLine(insetX, h - 0.8f * density, w - insetX, h - 0.8f * density, bottomHighlightPaint)
    }
}

/** 纯金属立体冰箱竖拉手（无任何文字，带上下金属支座、圆柱铬面高光与门板投影）。 */
class MetallicFridgeHandleView(context: Context) : View(context) {
    private val density = context.resources.displayMetrics.density
    private val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (night) 0x66000000 else 0x36000000
        style = Paint.Style.FILL
    }
    private val mountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (night) 0xFF252A31.toInt() else 0xFF8C95A0.toInt()
        style = Paint.Style.FILL
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (night) 0xFF1A1E24.toInt() else 0xFF7B8490.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 0.9f * density
    }
    private val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (night) 0xFF1D2229.toInt() else 0xFF9EA7B2.toInt()
        style = Paint.Style.FILL
    }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val barW = (8.5f * density).coerceAtMost(w * 0.62f)
        val left = (w - barW) * 0.5f
        val right = left + barW
        val top = 4f * density
        val bottom = h - 4f * density
        val r = 2.2f * density

        // 内凹扣手阴影槽
        rect.set(left - 2.2f * density, top + 6f * density, left + 1.5f * density, bottom - 6f * density)
        canvas.drawRoundRect(rect, r, r, groovePaint)

        // 右下门板投影
        rect.set(left + 1.8f * density, top + 2f * density, right + 2.2f * density, bottom + 2f * density)
        canvas.drawRoundRect(rect, r, r, shadowPaint)

        // 上下金属底座支脚
        val mountH = 5.5f * density
        rect.set(left - 1.5f * density, top + 3f * density, right + 0.5f * density, top + 3f * density + mountH)
        canvas.drawRoundRect(rect, 1.2f * density, 1.2f * density, mountPaint)
        rect.set(left - 1.5f * density, bottom - 3f * density - mountH, right + 0.5f * density, bottom - 3f * density)
        canvas.drawRoundRect(rect, 1.2f * density, 1.2f * density, mountPaint)

        // 竖向拉丝银铬主拉手杆
        barPaint.shader = LinearGradient(
            left, 0f, right, 0f,
            if (night) intArrayOf(0xFF67707D.toInt(), 0xFF4A525D.toInt(), 0xFF333942.toInt())
            else intArrayOf(0xFFF7F9FB.toInt(), 0xFFD7DDE4.toInt(), 0xFFA5AEBA.toInt()),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        rect.set(left, top, right, bottom)
        canvas.drawRoundRect(rect, r, r, barPaint)
        canvas.drawRoundRect(rect, r, r, strokePaint)
    }
}

/** 贴在银灰冰箱门上的黑框磁吸手写白板（锐利利落的 6dp 圆角 + 磁板投影 + 细横线）。 */
class RuledWhiteboardDrawable(
    context: Context,
    private val showRules: Boolean = true,
    private val magnetLeftColor: Int = 0xFFE26D5A.toInt(),
    private val magnetRightColor: Int = 0xFF4E89AE.toInt()
) : Drawable() {
    private val density = context.resources.displayMetrics.density
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x26000000
        style = Paint.Style.FILL
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.fridge_whiteboard_bg)
        style = Paint.Style.FILL
    }
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF24272B.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * density
    }
    private val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.fridge_whiteboard_rule)
        style = Paint.Style.STROKE
        strokeWidth = 0.9f * density
    }
    private val magnetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val magnetHighlight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66FFFFFF
        style = Paint.Style.FILL
    }
    private val rect = RectF()
    private val shadowRect = RectF()

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        val inset = 1.8f * density
        val radius = 6f * density
        shadowRect.set(b.left + inset + 1.5f * density, b.top + inset + 2.2f * density, b.right - inset + 1.5f * density, b.bottom.toFloat())
        canvas.drawRoundRect(shadowRect, radius, radius, shadowPaint)

        rect.set(b.left + inset, b.top + inset, b.right - inset - 1.2f * density, b.bottom - inset - 1.5f * density)
        canvas.drawRoundRect(rect, radius, radius, bgPaint)

        if (showRules) {
            val step = 21f * density
            var y = rect.top + 34f * density
            val left = rect.left + 10f * density
            val right = rect.right - 10f * density
            while (y < rect.bottom - 10f * density) {
                canvas.drawLine(left, y, right, y, rulePaint)
                y += step
            }
        }

        canvas.drawRoundRect(rect, radius, radius, framePaint)

        // 左右两颗小圆磁钉
        val r = 3.8f * density
        val my = rect.top + 10f * density
        val lx = rect.left + 10.5f * density
        val rx = rect.right - 10.5f * density
        magnetPaint.color = magnetLeftColor
        canvas.drawCircle(lx, my, r, magnetPaint)
        canvas.drawCircle(lx - r * 0.25f, my - r * 0.25f, r * 0.35f, magnetHighlight)
        magnetPaint.color = magnetRightColor
        canvas.drawCircle(rx, my, r, magnetPaint)
        canvas.drawCircle(rx - r * 0.25f, my - r * 0.25f, r * 0.35f, magnetHighlight)
    }

    override fun setAlpha(alpha: Int) {
        bgPaint.alpha = alpha
        framePaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        bgPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * 写实白板马克笔控件（竖直吸附在冷冻门银灰金属面 / 放大公告板笔槽）：
 * 具有：顶部深灰磁吸海绵擦头 + 较粗彩色笔帽 + 侧面凸出笔夹 + 笔帽分界暗槽 + 略细的圆柱高光白笔杆 + 笔身色标条与尾塞 + 门面投影。
 */
class MarkerPenView(
    context: Context,
    val pen: FridgePen
) : View(context) {
    private val density = context.resources.displayMetrics.density
    private var active = false

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x34000000
        style = Paint.Style.FILL
    }
    private val eraserPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF25272A.toInt()
        style = Paint.Style.FILL
    }
    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = pen.capColor
        style = Paint.Style.FILL
    }
    private val barrelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55FFFFFF
        style = Paint.Style.FILL
    }
    private val seamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55000000
        strokeWidth = 1f * density
    }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x30000000
        style = Paint.Style.STROKE
        strokeWidth = 0.8f * density
    }
    private val activeRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = pen.capColor
        style = Paint.Style.FILL
    }
    private val rect = RectF()

    init {
        isClickable = true
        isFocusable = true
        contentDescription = context.getString(pen.labelRes)
    }

    fun setActivePen(selected: Boolean, animateChange: Boolean = true) {
        if (active == selected && animateChange) return
        active = selected
        val targetY = if (selected) -7f * density else 0f
        val scale = if (selected) 1.07f else 1f
        if (animateChange) {
            animate()
                .translationY(targetY)
                .scaleX(scale)
                .scaleY(scale)
                .setDuration(190)
                .setInterpolator(OvershootInterpolator(1.7f))
                .start()
        } else {
            translationY = targetY
            scaleX = scale
            scaleY = scale
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // 留出右侧笔夹和投影空间
        val clipW = 2.0f * density
        val capW = (w - clipW - 3.2f * density).coerceAtLeast(6f * density)
        val capLeft = 1.4f * density
        val capRight = capLeft + capW
        val barrelInset = (capW * 0.09f).coerceAtLeast(0.8f * density)
        val barrelLeft = capLeft + barrelInset
        val barrelRight = capRight - barrelInset

        val topY = 2.5f * density
        val bottomY = h - 4.5f * density
        val totalH = (bottomY - topY).coerceAtLeast(20f * density)

        val eraserBottom = topY + totalH * 0.075f
        val capBottom = topY + totalH * 0.39f
        val plugTop = bottomY - totalH * 0.06f

        // 0. 门板立体投影
        rect.set(capLeft + 1.5f * density, topY + 1.8f * density, capRight + 1.8f * density, bottomY + 1.8f * density)
        canvas.drawRoundRect(rect, 2.5f * density, 2.5f * density, shadowPaint)

        // 1. 顶部黑色磁吸白板擦头
        rect.set(barrelLeft + 0.4f * density, topY, barrelRight - 0.4f * density, eraserBottom + 1.5f * density)
        canvas.drawRoundRect(rect, 2f * density, 2f * density, eraserPaint)

        // 2. 下半段修长圆柱白笔杆（比笔帽略细一圈，才有真实马克笔结构！）
        barrelPaint.shader = LinearGradient(
            barrelLeft, 0f, barrelRight, 0f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFF4F6F8.toInt(), 0xFFDCE1E7.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        rect.set(barrelLeft, capBottom - 1f * density, barrelRight, bottomY)
        canvas.drawRoundRect(rect, 2f * density, 2f * density, barrelPaint)
        canvas.drawRoundRect(rect, 2f * density, 2f * density, outlinePaint)

        // 笔杆中段印刷色标条
        val stripeTop = capBottom + totalH * 0.12f
        val stripeBottom = plugTop - totalH * 0.12f
        val stripeW = ((barrelRight - barrelLeft) * 0.36f).coerceAtLeast(1.8f * density)
        val cx = (barrelLeft + barrelRight) * 0.5f
        rect.set(cx - stripeW * 0.5f, stripeTop, cx + stripeW * 0.5f, stripeBottom)
        canvas.drawRoundRect(rect, stripeW * 0.5f, stripeW * 0.5f, capPaint)

        // 笔尾同色尾塞
        rect.set(barrelLeft + 0.5f * density, plugTop, barrelRight - 0.5f * density, bottomY)
        canvas.drawRoundRect(rect, 1.6f * density, 1.6f * density, capPaint)

        // 3. 彩色笔帽 + 右侧笔夹（Pocket Clip）
        rect.set(capLeft, eraserBottom, capRight, capBottom)
        canvas.drawRoundRect(rect, 2.2f * density, 1.2f * density, capPaint)

        // 右侧外凸笔夹
        val clipTop = eraserBottom + totalH * 0.05f
        val clipBottom = capBottom - totalH * 0.04f
        rect.set(capRight - 0.5f * density, clipTop, capRight + clipW, clipBottom)
        canvas.drawRoundRect(rect, 1.2f * density, 1.2f * density, capPaint)

        // 笔帽圆柱竖向高光条
        val hlLeft = capLeft + capW * 0.20f
        rect.set(hlLeft, eraserBottom + 1.5f * density, hlLeft + (1.4f * density).coerceAtLeast(capW * 0.16f), capBottom - 1.5f * density)
        canvas.drawRoundRect(rect, density, density, highlightPaint)

        // 笔帽与笔杆咬合接缝暗线
        canvas.drawLine(capLeft, capBottom, capRight, capBottom, seamPaint)

        // 4. 选中态底部小圆点指示
        if (active) {
            canvas.drawCircle(cx, h - 1.6f * density, 1.8f * density, activeRingPaint)
        }
    }
}
