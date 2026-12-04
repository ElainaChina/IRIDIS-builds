package com.iris.localai.floating

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.iris.localai.R
import com.iris.localai.data.BallColorMode
import com.iris.localai.data.BallColorSpec
import com.iris.localai.data.BallColorStop
import com.iris.localai.data.FloatingBallColorConfig
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 悬浮球渲染（v325）：悬浮窗自绘 View 与设置面板实时预览共用这一份实现。
 * 三层 = 背景圆 → 身体描边蒙版 → 眼睛蒙版；每层按 [BallColorSpec] 填纯色或渐变。
 * 蒙版是白色 alpha PNG（由小海兔 Logo 原图按颜色拆分：中性暗色→身体、青色→眼睛，
 * 描边核心按最暗值归一化到不透明），渐变着色用 DST_IN，
 * 保留原图全部细节（顶部双耳、描边左下缺口、柔和边缘）。
 */
object BallRender {

    // ---------------------------------------------------------------- masks

    private var cached: Pair<Bitmap, Bitmap>? = null

    /** (身体描边蒙版, 眼睛蒙版)，各 192x192 白色 alpha 图。 */
    fun masks(ctx: Context): Pair<Bitmap, Bitmap> {
        cached?.let { return it }
        val decode: (Int) -> Bitmap = { res ->
            BitmapFactory.decodeResource(ctx.resources, res)
                ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        }
        val pair = decode(R.drawable.ball_body_mask) to decode(R.drawable.ball_eyes_mask)
        cached = pair
        return pair
    }

    // ---------------------------------------------------------------- colors

    /** 渐变实际色标：stops ≥2 时用多色标（补齐首尾），否则 colorA → colorB。 */
    fun effectiveStops(spec: BallColorSpec): List<BallColorStop> {
        val src = spec.stops.filter { it.color in 0L..0xFFFFFFFFL }.sortedBy { it.pos }
        if (src.size < 2) return listOf(BallColorStop(0f, spec.colorA), BallColorStop(1f, spec.colorB))
        val out = src.toMutableList()
        if (out.first().pos > 0f) out.add(0, BallColorStop(0f, out.first().color))
        if (out.last().pos < 1f) out.add(BallColorStop(1f, out.last().color))
        return out
    }

    /** 按 [spec] 配置画笔：纯色 → color；渐变 → [bounds] 内的 shader。 */
    fun applyPaint(p: Paint, spec: BallColorSpec, bounds: RectF) {
        if (spec.mode == BallColorMode.SOLID) {
            p.shader = null
            p.color = spec.color.toInt()
        } else {
            p.color = 0xFFFFFFFF.toInt()
            p.shader = gradientShader(spec, bounds)
        }
    }

    /** 渐变 shader。线性角度为 CSS 约定（0°=向上、顺时针），径向半径取中心到最远角（CSS farthest-corner）。 */
    fun gradientShader(spec: BallColorSpec, bounds: RectF): Shader {
        val stops = effectiveStops(spec)
        val colors = IntArray(stops.size) { stops[it].color.toInt() }
        val positions = FloatArray(stops.size) { stops[it].pos }
        val w = bounds.width().coerceAtLeast(1f)
        val h = bounds.height().coerceAtLeast(1f)
        return if (spec.gradientType == com.iris.localai.data.BallGradientType.RADIAL) {
            val cx = bounds.left + spec.centerX.coerceIn(0f, 1f) * w
            val cy = bounds.top + spec.centerY.coerceIn(0f, 1f) * h
            val r = maxOf(hypot(cx - bounds.left, cy - bounds.top), hypot(bounds.right - cx, cy - bounds.top),
                hypot(cx - bounds.left, bounds.bottom - cy), hypot(bounds.right - cx, bounds.bottom - cy))
                .coerceAtLeast(1f)
            RadialGradient(cx, cy, r, colors, positions, Shader.TileMode.CLAMP)
        } else {
            val rad = Math.toRadians(spec.angle.toDouble())
            val dx = kotlin.math.sin(rad).toFloat()
            val dy = -kotlin.math.cos(rad).toFloat()
            // CSS 渐变线长度：|w·sinθ| + |h·cosθ|
            val len = (abs(w * dx) + abs(h * dy)).coerceAtLeast(1f)
            val cx = bounds.centerX()
            val cy = bounds.centerY()
            LinearGradient(cx - dx * len / 2f, cy - dy * len / 2f, cx + dx * len / 2f, cy + dy * len / 2f, colors, positions, Shader.TileMode.CLAMP)
        }
    }

    // ---------------------------------------------------------------- draw

    /**
     * 画悬浮球（[px]×[px] 正方形画布）。
     * [cfg] null = 从未自定义；[legacyColor] = 旧版背景纯色（仅 cfg 为 null 时生效，0 = 无背景）；
     * [icon] = 自选图案（圆形裁剪 PNG），存在时图案整体由图片承担，眼睛/图标颜色不参与。
     */
    fun drawBall(canvas: Canvas, px: Float, cfg: FloatingBallColorConfig?, legacyColor: Long?, icon: Bitmap?, maskPair: Pair<Bitmap, Bitmap>) {
        val bgSpec: BallColorSpec? = when {
            cfg != null -> cfg.background
            legacyColor != null && legacyColor != 0L -> BallColorSpec(color = legacyColor)
            legacyColor != null -> null // 旧「无背景」（0x00000000）：透明
            icon == null -> BallColorSpec.Brand
            else -> null
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (bgSpec != null) {
            val full = RectF(0f, 0f, px, px)
            applyPaint(p, bgSpec, full)
            canvas.drawOval(full, p)
        }
        if (icon != null) {
            val pad = px / 10f
            p.shader = null; p.xfermode = null; p.color = 0xFFFFFFFF.toInt(); p.isFilterBitmap = true
            canvas.drawBitmap(icon, null, RectF(pad, pad, px - pad, px - pad), p)
            return
        }
        val pad = px / 4f
        val box = RectF(pad, pad, px - pad, px - pad)
        tintMask(canvas, box, maskPair.first, cfg?.iconColor ?: BallColorSpec.White, p)
        tintMask(canvas, box, maskPair.second, cfg?.eyeColor ?: BallColorSpec.White, p)
    }

    /** 渐变着色蒙版：临时层 → spec 颜色矩形 → DST_IN 压入蒙版 alpha。 */
    private fun tintMask(canvas: Canvas, box: RectF, mask: Bitmap, spec: BallColorSpec, p: Paint) {
        val save = canvas.saveLayer(box, null)
        p.shader = null; p.xfermode = null; p.color = 0xFFFFFFFF.toInt()
        applyPaint(p, spec, box)
        canvas.drawRect(box, p)
        p.shader = null
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        p.isFilterBitmap = true
        canvas.drawBitmap(mask, null, box, p)
        p.xfermode = null
        canvas.restoreToCount(save)
    }

    // ---------------------------------------------------------------- css

    /** 生成 CSS 颜色/渐变代码（#RRGGBB，角度与中心点与配置一一对应）。 */
    fun css(spec: BallColorSpec, prop: String = "background"): String {
        val stops = effectiveStops(spec)
        val cols = stops.joinToString(", ") { "${hex6(it.color)} ${(it.pos * 100).roundToInt().coerceIn(0, 100)}%" }
        return when {
            spec.mode == BallColorMode.SOLID -> "$prop: ${hex6(spec.color)};"
            spec.gradientType == com.iris.localai.data.BallGradientType.RADIAL ->
                "$prop: radial-gradient(circle at ${(spec.centerX * 100).roundToInt().coerceIn(0, 100)}% ${(spec.centerY * 100).roundToInt().coerceIn(0, 100)}%, $cols);"
            else -> "$prop: linear-gradient(${spec.angle.roundToInt().mod(360)}deg, $cols);"
        }
    }

    /** #RRGGBB（不含 alpha）。 */
    fun hex6(color: Long): String = String.format("#%06X", color and 0xFFFFFFL)

    // ---------------------------------------------------------------- 颜色换算（面板 HEX / RGB / HSL 双向同步用）

    /** ARGB → HSV（h 0..360，s/v 0..1）。 */
    fun rgbToHsv(rgb: Int): FloatArray {
        val out = FloatArray(3)
        android.graphics.Color.RGBToHSV((rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF, out)
        out[0] = out[0].mod(360f)
        return out
    }

    /** HSV → ARGB Long（alpha=FF）。 */
    fun hsvToColor(h: Float, s: Float, v: Float): Long =
        android.graphics.Color.HSVToColor(floatArrayOf(h.mod(360f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))).toLong() and 0xFFFFFFFFL

    /** ARGB Int → HSL（h 0..360，s/l 0..100）。 */
    fun rgbToHsl(rgb: Int): Triple<Int, Int, Int> {
        val r = ((rgb shr 16) and 0xFF) / 255f
        val g = ((rgb shr 8) and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f
        val max = maxOf(r, g, b); val min = minOf(r, g, b)
        val l = (max + min) / 2f
        val h0: Float; val s: Float
        if (max == min) { h0 = 0f; s = 0f } else {
            val d = max - min
            s = d / (1f - abs(2f * l - 1f))
            h0 = when (max) {
                r -> 60f * (((g - b) / d) % 6f)
                g -> 60f * ((b - r) / d + 2f)
                else -> 60f * ((r - g) / d + 4f)
            }
        }
        val h = if (h0 < 0f) h0 + 360f else h0
        return Triple(h.roundToInt().mod(360), (s * 100).roundToInt(), (l * 100).roundToInt())
    }

    /** HSL（h 0..360，s/l 0..100）→ ARGB Int。 */
    fun hslToRgb(h: Int, s: Int, l: Int): Int {
        val hh = h.mod(360) / 360f
        val ss = (s.coerceIn(0, 100)) / 100f
        val ll = (l.coerceIn(0, 100)) / 100f
        if (ss == 0f) { val g = (ll * 255f).roundToInt(); return (g shl 16) or (g shl 8) or g }
        fun hue2(p: Float, q: Float, t0: Float): Float {
            var t = t0
            if (t < 0f) t += 1f
            if (t > 1f) t -= 1f
            return when {
                t < 1f / 6f -> p + (q - p) * 6f * t
                t < 1f / 2f -> q
                t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
                else -> p
            }
        }
        val q = if (ll < 0.5f) ll * (1f + ss) else ll + ss - ll * ss
        val pp = 2f * ll - q
        val r = (hue2(pp, q, hh + 1f / 3f) * 255f).roundToInt()
        val g = (hue2(pp, q, hh) * 255f).roundToInt()
        val b = (hue2(pp, q, hh - 1f / 3f) * 255f).roundToInt()
        return (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    }

    /** 解析 HEX 文本（#RGB / #RRGGBB / 裸值），失败返回 null。 */
    fun parseHex(text: String): Long? {
        val t = text.trim().removePrefix("#")
        val v = when (t.length) {
            6 -> t.toLongOrNull(16)
            3 -> t.map { "$it$it" }.joinToString("").toLongOrNull(16)
            else -> null
        }
        return v?.let { it and 0xFFFFFFL }
    }
}
