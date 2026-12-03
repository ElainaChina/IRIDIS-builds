package com.iris.localai.ui.toolbox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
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
import com.iris.localai.ui.components.IrisDialog
import com.iris.localai.ui.theme.Iris
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 3.2.4 悬浮球自定义（简约模式）：圆形裁剪自选图片 + 背景色选择。
 * 裁剪在应用内完成，输出 256px 圆形透明 PNG 存到 filesDir/floating/bubble.png；
 * FloatingService 直接按路径解码显示，失败自动回退默认品牌图标。
 */

/** 背景色候选（不含「默认渐变」与「无背景」两个特殊项）。 */
private val BUBBLE_COLORS = listOf(
    0xFFFFFFFFL, 0xFFF3F5FAL, 0xFF1A1D22L, 0xFF5660F0L,
    0xFF18B4D2L, 0xFF2E9E6BL, 0xFFE8A13AL, 0xFFE5646CL,
    0xFF9B6DE8L, 0xFF74A4F4L,
)

/** 悬浮球图案圆形裁剪。完成返回落盘路径（null = 取消或失败）。 */
@Composable
fun BubbleCropDialog(uri: Uri, onDone: (String?) -> Unit) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    var src by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(uri) {
        val b = withContext(Dispatchers.IO) { decodePicked(ctx, uri) }
        if (b == null) onDone(null) else src = b
    }
    val bitmap = src?.asImageBitmap() ?: return

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val boxDp = 280.dp
    val dPx = with(density) { boxDp.toPx() }
    val base = remember(src) { max(dPx / src!!.width, dPx / src!!.height) }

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
                            onDone(exportCircleCrop(ctx, src!!, dPx, base, scale, offset))
                        },
                    )
                }
            }
        }
    }
}

/** 悬浮球背景色选择：默认品牌渐变 / 无背景 / 一组预置色。 */
@Composable
fun BubbleColorDialog(current: Long?, onPick: (Long?) -> Unit, onDismiss: () -> Unit) {
    val entries = buildList {
        add((I18n.s(R.string.v323_color_default) to null) to (current == null))
        add((I18n.s(R.string.v323_color_none) to 0x00000000L) to (current == 0x00000000L))
        BUBBLE_COLORS.forEach { c -> add((null to c) to (current == c)) }
    }
    IrisDialog(
        onDismiss = onDismiss,
        title = I18n.s(R.string.v323_fl_color),
        confirmText = I18n.s(R.string.v323_crop_done),
        onConfirm = { onDismiss() },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            entries.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (entry, selected) ->
                        val (label, value) = entry
                        ColorSwatch(
                            label, value, selected,
                            Modifier.weight(1f),
                        ) { onPick(value); onDismiss() }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorSwatch(label: String?, value: Long?, selected: Boolean, modifier: Modifier = Modifier, onTap: () -> Unit) {
    val color = value?.let { Color(it) }
    val bg: Modifier = when {
        color != null -> Modifier.background(color)
        else -> Modifier.background(Brush.linearGradient(listOf(Color(0xFF5660F0), Color(0xFF18B4D2))))
    }
    Box(
        modifier
            .height(40.dp)
            .clip(CircleShape)
            .then(bg)
            .then(
                if (selected) Modifier.border(2.dp, Iris.colors.accent, CircleShape)
                else Modifier.border(1.dp, Iris.colors.text.copy(alpha = 0.15f), CircleShape)
            )
            .clickable(onClick = onTap),
        contentAlignment = Alignment.Center,
    ) {
        label?.let {
            val lum = color?.luminance() ?: 0.5f
            Text(
                it,
                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                color = if (lum > 0.6f) Color(0xFF22262C) else Color.White,
            )
        }
    }
}

/** 系统相册图 → 降采样解码（≤2048px），失败返回 null。 */
private fun decodePicked(ctx: Context, uri: Uri): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 2048) sample *= 2
    ctx.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}.getOrNull()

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
