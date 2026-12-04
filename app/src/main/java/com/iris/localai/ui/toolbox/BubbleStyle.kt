package com.iris.localai.ui.toolbox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.RectF
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.iris.localai.I18n
import com.iris.localai.R
import com.iris.localai.ui.components.IrisButton
import com.iris.localai.ui.components.IrisButtonStyle
import com.iris.localai.ui.theme.Iris
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 3.2.4 悬浮球自定义（简约模式）：圆形裁剪自选图片。
 * 裁剪在应用内完成，输出 256px 圆形透明 PNG 存到 filesDir/floating/bubble.png；
 * FloatingService 直接按路径解码显示，失败自动回退默认品牌图标。
 * （v325 起颜色自定义迁往 [BallStyleDialog]：背景/图标/眼睛三层独立纯色或渐变。）
 */

/** 悬浮球图案圆形裁剪。完成返回落盘路径（null = 取消）。[src] 已在页面侧解码完成（含透明通道）。 */
@Composable
fun BubbleCropDialog(src: Bitmap, onDone: (String?) -> Unit) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val bitmap = src.asImageBitmap()

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val boxDp = 280.dp
    val dPx = with(density) { boxDp.toPx() }
    val base = max(dPx / src.width, dPx / src.height)

    Dialog(onDismissRequest = { onDone(null) }) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Iris.colors.surfaceElevated,
        ) {
            Column(
                Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    I18n.s(R.string.v323_crop_title),
                    color = Iris.colors.text,
                    style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(14.dp))
                Canvas(
                    Modifier
                        .size(boxDp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF121417))
                        .pointerInput(src) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(1f, 8f)
                                offset += pan
                            }
                        },
                ) {
                    val s = base * scale
                    val maxX = ((bitmap.width * s - size.width) / 2f).coerceAtLeast(0f)
                    val maxY = ((bitmap.height * s - size.height) / 2f).coerceAtLeast(0f)
                    offset = Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
                    val left = size.width / 2f - bitmap.width * s / 2f + offset.x
                    val top = size.height / 2f - bitmap.height * s / 2f + offset.y
                    drawImage(
                        bitmap,
                        dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                        dstSize = IntSize((bitmap.width * s).roundToInt(), (bitmap.height * s).roundToInt()),
                    )
                    // 圆外压暗，圆内即悬浮球可见区域
                    val ring = Path().apply {
                        fillType = PathFillType.EvenOdd
                        addRect(Rect(0f, 0f, size.width, size.height))
                        addOval(Rect(Offset(size.width / 2f, size.height / 2f), size.width / 2f))
                    }
                    drawPath(ring, Color.Black.copy(alpha = 0.55f))
                    drawCircle(
                        Color.White.copy(alpha = 0.8f),
                        radius = size.width / 2f,
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    I18n.s(R.string.v323_crop_hint),
                    color = Iris.colors.textSecondary,
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IrisButton(
                        I18n.s(R.string.v323_cancel),
                        { onDone(null) },
                        modifier = Modifier.weight(1f),
                        style = IrisButtonStyle.Tonal,
                    )
                    IrisButton(
                        I18n.s(R.string.v323_crop_done),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onDone(exportCircleCrop(ctx, src, dPx, base, scale, offset))
                        },
                    )
                }
            }
        }
    }
}

/**
 * 系统相册图 → 解码为软件位图（ImageDecoder 自动应用 EXIF 旋转，兼容 HEIC 等；限制到 ≤2048px
 * 避免 OOM；ALLOCATOR_SOFTWARE 保证后续可用 Bitmap.createBitmap 做像素裁剪）。失败返回 null。
 * 透明通道：自带 alpha 的图原样保留；被压平成白底的无 alpha 图（JPEG、聊天工具转存的 PNG 等）
 * 自动抠除与边缘连通的近白背景——透明图案不再显示成白方块。
 */
suspend fun decodeBubbleSource(ctx: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
    val bmp = runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { dec, info, _ ->
            val m = maxOf(info.size.width, info.size.height)
            if (m > 2048) {
                val k = 2048f / m
                dec.setTargetSize((info.size.width * k).roundToInt().coerceAtLeast(1), (info.size.height * k).roundToInt().coerceAtLeast(1))
            }
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }.getOrNull() ?: return@withContext null
    if (bmp.hasAlpha()) bmp else runCatching { removeWhiteBackdrop(bmp) }.getOrDefault(bmp)
}

/**
 * 抠除与边缘连通的近白背景（仅用于完全不含 alpha 通道的压平图，带 alpha 的不动）：
 * 1) 从四边出发泛洪所有近白像素置透明；2) 与白底区相邻的过渡像素按亮度恢复软边——
 * 前景-白底混合下 α = 255 − min(R,G,B) 对中性色精确、对彩色近似。描边缺口连通的内部
 * 白色随泛洪一并抠掉（与真透明原图行为一致）；实心图案内部的白色不与边缘连通，不受影响。
 */
private fun removeWhiteBackdrop(src: Bitmap): Bitmap {
    val out = src.copy(Bitmap.Config.ARGB_8888, true) ?: return src
    val w = out.width; val h = out.height
    val px = IntArray(w * h)
    out.getPixels(px, 0, w, 0, 0, w, h)
    val state = ByteArray(w * h) // 0=前景未访问 1=白底(透明)
    val stack = IntArray(w * h)
    var sp = 0
    fun nearWhite(c: Int): Boolean {
        val r = c shr 16 and 0xFF; val g = c shr 8 and 0xFF; val b = c and 0xFF
        return r >= 242 && g >= 242 && b >= 242
    }
    fun seed(i: Int) { if (state[i].toInt() == 0 && nearWhite(px[i])) { state[i] = 1; stack[sp++] = i } }
    for (x in 0 until w) { seed(x); seed((h - 1) * w + x) }
    for (y in 0 until h) { seed(y * w); seed(y * w + w - 1) }
    val seeds = sp // 泛洪会清零栈指针，先快照：0 = 四边全无近白像素（如照片）——不动
    while (sp > 0) {
        val i = stack[--sp]
        val x = i % w; val y = i / w
        if (x > 0) seed(i - 1)
        if (x < w - 1) seed(i + 1)
        if (y > 0) seed(i - w)
        if (y < h - 1) seed(i + w)
    }
    if (seeds == 0) return out
    // 白底置透明 + 软边：与白底区相邻（含对角）的前景像素按亮度定 alpha；紧邻的 JPEG 振铃噪声并入白底
    for (y in 0 until h) for (x in 0 until w) {
        val i = y * w + x
        if (state[i].toInt() == 1) { px[i] = px[i] and 0x00FFFFFF; continue }
        var adj = false
        outer@ for (dy in -1..1) for (dx in -1..1) {
            val nx = x + dx; val ny = y + dy
            if (nx in 0 until w && ny in 0 until h && state[ny * w + nx].toInt() == 1) { adj = true; break@outer }
        }
        if (!adj) continue
        val c = px[i]
        val mn = minOf(c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF)
        if (mn >= 242) { state[i] = 1; px[i] = px[i] and 0x00FFFFFF }
        else px[i] = (c and 0x00FFFFFF) or ((255 - mn).coerceIn(0, 255) shl 24)
    }
    out.setPixels(px, 0, w, 0, 0, w, h)
    return out
}

/**
 * 把当前圆框区域导出为 256px 圆形透明 PNG。与 Canvas 同一套映射：
 * 源中心 = 图中心 − offset/s，源边长 = 圆框直径 / s（base·scale）。
 */
private fun exportCircleCrop(ctx: Context, src: Bitmap, dPx: Float, base: Float, scale: Float, offset: Offset): String? = runCatching {
    val s = base * scale
    val side = (dPx / s).roundToInt().coerceAtMost(minOf(src.width, src.height)).coerceAtLeast(1)
    val half = side / 2
    val cx = (src.width / 2f - offset.x / s).roundToInt().coerceIn(half, src.width - half)
    val cy = (src.height / 2f - offset.y / s).roundToInt().coerceIn(half, src.height - half)
    val left = (cx - half).coerceIn(0, src.width - side)
    val top = (cy - half).coerceIn(0, src.height - side)
    val square = Bitmap.createBitmap(src, left, top, side, side)
    val out = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(out)
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    val circle = android.graphics.Path().apply { addCircle(128f, 128f, 128f, android.graphics.Path.Direction.CW) }
    c.save(); c.clipPath(circle)
    c.drawBitmap(square, null, RectF(0f, 0f, 256f, 256f), p)
    c.restore()
    val dir = File(ctx.filesDir, "floating").apply { mkdirs() }
    val f = File(dir, "bubble.png")
    f.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    f.absolutePath
}.getOrNull()
