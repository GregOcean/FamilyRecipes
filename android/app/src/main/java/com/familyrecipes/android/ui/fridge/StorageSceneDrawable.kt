package com.familyrecipes.android.ui.fridge

import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.Drawable
import com.familyrecipes.android.R
import kotlin.math.max

/**
 * 「库存」静态三态空间背景：
 * - 外框采用与「安排」页 BrushedSilverDoorDrawable 1:1 完全相同的银灰拉丝金属渐变、3.5dp 横向拉丝纹与 4.5dp 锐利圆角；
 * - 内腔采用三幅写实插画级背景（冷藏：射灯+4层玻璃架满载鲜奶鸡蛋果蔬保鲜盒；冷冻：冰柱积雪+满载速冻水饺包子牛排冰淇淋虾盒；储藏间：4层实木货架满载杂粮玻璃罐食用油罐头与土豆洋葱筐），
 *   叠加柔和的深浅色可读性蒙层，既一眼看清丰富真实的食物，又保证前景食材卡片清晰易读。
 */
class StorageSceneDrawable(
    private val context: Context,
    mode: Mode = Mode.PANTRY
) : Drawable() {

    enum class Mode { CHILL, FREEZE, PANTRY }

    var sceneMode: Mode = mode
        set(value) {
            if (field != value) {
                field = value
                invalidateSelf()
            }
        }

    private val density = context.resources.displayMetrics.density
    private val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        // 降低背景插画饱和度（保留约 48% 柔和色彩），让背景退后不抢实际食材卡片风头
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0.48f) })
        alpha = if (night) 145 else 155
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val brushLightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (night) 0x10FFFFFF else 0x14FFFFFF
        strokeWidth = 1f
    }
    private val brushDarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (night) 0x14000000 else 0x0B000000
        strokeWidth = 1f
    }
    private val rect = RectF()
    private val innerRect = RectF()
    private val clipPath = Path()
    private val imgMatrix = Matrix()

    companion object {
        private val bitmapCache = HashMap<Int, Bitmap>()

        @Synchronized
        private fun loadSceneBitmap(context: Context, resId: Int): Bitmap? {
            bitmapCache[resId]?.takeIf { !it.isRecycled }?.let { return it }
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bmp = runCatching { BitmapFactory.decodeResource(context.resources, resId, opts) }.getOrNull()
            if (bmp != null) bitmapCache[resId] = bmp
            return bmp
        }
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        when (sceneMode) {
            Mode.CHILL -> drawSilverFridgeWithArtwork(canvas, b, R.drawable.bg_scene_chill, freeze = false)
            Mode.FREEZE -> drawSilverFridgeWithArtwork(canvas, b, R.drawable.bg_scene_freeze, freeze = true)
            Mode.PANTRY -> drawPantryWithArtwork(canvas, b, R.drawable.bg_scene_pantry)
        }
    }

    private fun drawSilverFridgeWithArtwork(canvas: Canvas, b: Rect, artRes: Int, freeze: Boolean) {
        val d = density
        val inset = 0.7f * d
        val outerR = 4.5f * d
        rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)

        // 1. 与「安排」页完全一致的银灰拉丝金属外箱壁
        val metalColors = if (night) {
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
            metalColors, floatArrayOf(0f, 0.35f, 0.75f, 1f), Shader.TileMode.CLAMP
        )

        clipPath.reset()
        clipPath.addRoundRect(rect, outerR, outerR, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawPath(clipPath, fillPaint)
        fillPaint.shader = null

        val step = (3.5f * d).coerceAtLeast(3f)
        var by = rect.top + step
        var toggle = false
        while (by < rect.bottom) {
            canvas.drawLine(rect.left, by, rect.right, by, if (toggle) brushLightPaint else brushDarkPaint)
            toggle = !toggle
            by += step
        }
        canvas.restore()

        strokePaint.color = if (night) 0x33FFFFFF else 0xAAFFFFFF.toInt()
        strokePaint.strokeWidth = 1.1f * d
        canvas.drawLine(rect.left + outerR, rect.top + d, rect.right - outerR, rect.top + d, strokePaint)
        canvas.drawLine(rect.left + d, rect.top + outerR, rect.left + d, rect.bottom - outerR, strokePaint)

        strokePaint.color = if (night) 0xFF1F242B.toInt() else 0xFF969FA9.toInt()
        strokePaint.strokeWidth = 1.3f * d
        canvas.drawPath(clipPath, strokePaint)

        // 2. 橡胶密封槽 + 内腔写实美食插画
        val wall = 8.5f * d
        innerRect.set(rect.left + wall, rect.top + wall, rect.right - wall, rect.bottom - wall)
        val innerR = 3.5f * d

        // 密封圈暗线
        strokePaint.color = if (night) 0xFF1A1F25.toInt() else 0xFF7B8591.toInt()
        strokePaint.strokeWidth = 1.8f * d
        canvas.drawRoundRect(
            RectF(innerRect.left - 1.5f * d, innerRect.top - 1.5f * d, innerRect.right + 1.5f * d, innerRect.bottom + 1.5f * d),
            innerR + d,
            innerR + d,
            strokePaint
        )

        canvas.save()
        clipPath.reset()
        clipPath.addRoundRect(innerRect, innerR, innerR, Path.Direction.CW)
        canvas.clipPath(clipPath)

        val bmp = loadSceneBitmap(context, artRes)
        // 先铺一层干净内胆底色，再叠加降饱和半透明插画与柔雾蒙层，既看清食物轮廓又绝不喧宾夺主
        fillPaint.color = if (night) {
            if (freeze) 0xFF14212D.toInt() else 0xFF161E26.toInt()
        } else {
            if (freeze) 0xFFEAF4FC.toInt() else 0xFFF4F9FC.toInt()
        }
        canvas.drawRect(innerRect, fillPaint)

        if (bmp != null) {
            drawCenterCropBitmap(canvas, bmp, innerRect)
        }

        fillPaint.color = if (night) {
            if (freeze) 0x9E101B26.toInt() else 0x9E121920.toInt()
        } else {
            if (freeze) 0x7AEEF6FC else 0x7AF7FAFC
        }
        canvas.drawRect(innerRect, fillPaint)
        canvas.restore()

        strokePaint.color = if (night) 0xFF2B3742.toInt() else 0xFFB0BECB.toInt()
        strokePaint.strokeWidth = 1f * d
        canvas.drawRoundRect(innerRect, innerR, innerR, strokePaint)
    }

    private fun drawPantryWithArtwork(canvas: Canvas, b: Rect, artRes: Int) {
        val d = density
        val inset = 0.7f * d
        val outerR = 4.5f * d
        rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)

        canvas.save()
        clipPath.reset()
        clipPath.addRoundRect(rect, outerR, outerR, Path.Direction.CW)
        canvas.clipPath(clipPath)

        val bmp = loadSceneBitmap(context, artRes)
        fillPaint.color = if (night) 0xFF1B1612.toInt() else 0xFFFAF5EE.toInt()
        canvas.drawRect(rect, fillPaint)
        if (bmp != null) {
            drawCenterCropBitmap(canvas, bmp, rect)
        }

        fillPaint.color = if (night) 0xA217130F.toInt() else 0x7CFCF8F2
        canvas.drawRect(rect, fillPaint)
        canvas.restore()

        strokePaint.color = if (night) 0xFF47372B.toInt() else 0xFFB59774.toInt()
        strokePaint.strokeWidth = 1.4f * d
        canvas.drawRoundRect(rect, outerR, outerR, strokePaint)
    }

    private fun drawCenterCropBitmap(canvas: Canvas, bmp: Bitmap, dst: RectF) {
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        if (bw <= 0f || bh <= 0f) return
        val scale = max(dst.width() / bw, dst.height() / bh)
        val dx = dst.left + (dst.width() - bw * scale) * 0.5f
        val dy = dst.top + (dst.height() - bh * scale) * 0.5f
        imgMatrix.reset()
        imgMatrix.postScale(scale, scale)
        imgMatrix.postTranslate(dx, dy)
        canvas.drawBitmap(bmp, imgMatrix, bitmapPaint)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}
