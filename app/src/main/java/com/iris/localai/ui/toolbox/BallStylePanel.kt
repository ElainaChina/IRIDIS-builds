package com.iris.localai.ui.toolbox

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.iris.localai.I18n
import com.iris.localai.R
import com.iris.localai.data.BallColorMode
import com.iris.localai.data.BallColorSpec
import com.iris.localai.data.BallColorStop
import com.iris.localai.data.BallGradientType
import com.iris.localai.data.FloatingBallColorConfig
import com.iris.localai.floating.BallRender
import com.iris.localai.ui.components.IrisButton
import com.iris.localai.ui.theme.Iris
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * v325 悬浮球颜色自定义面板：背景 / 图标（描边）/ 眼睛三层独立，每层纯色或渐变。
 * 色盘 = 色相环 + 明度饱和度面板 + HEX/RGB/HSL 双向同步（无预置色卡）；
 * 渐变 = A/B 色盘、线性/径向、8 预设方向 + 0-360° 角度环与数值（1° 精度）、径向中心点可拖可输、可选多色标；
 * 顶部实时预览，底部 CSS 代码可复制；改动 120ms 防抖实时写回设置，悬浮球即时生效。
 */

private data class Hsv(val h: Float, val s: Float, val v: Float)

private fun FloatingBallColorConfig.specAt(i: Int) = when (i) { 0 -> background; 1 -> iconColor; else -> eyeColor }
private fun FloatingBallColorConfig.withSpecAt(i: Int, s: BallColorSpec) = when (i) {
    0 -> copy(background = s); 1 -> copy(iconColor = s); else -> copy(eyeColor = s)
}

private fun rgbToLong(r: Int, g: Int, b: Int): Long =
    0xFF000000L or (r.coerceIn(0, 255).toLong() shl 16) or (g.coerceIn(0, 255).toLong() shl 8) or b.coerceIn(0, 255).toLong()

/** 拆出文本里的 3 个数字（HEX 之外的 RGB / HSL 输入），失败返回 null。 */
private fun parseNumbers(t: String): List<Int>? {
    val parts = t.split(Regex("[^0-9]+")).filter { it.isNotBlank() }
    if (parts.size != 3) return null
    return parts.map { it.toIntOrNull() ?: return null }.takeIf { it.size == 3 }
}

/** 颜色线性插值（ARGB Long，不含 alpha 分量）。 */
private fun lerpColor(a: Long, b: Long, t: Float): Long {
    val k = t.coerceIn(0f, 1f)
    val r = (1 - k) * ((a shr 16) and 0xFF) + k * ((b shr 16) and 0xFF)
    val g = (1 - k) * ((a shr 8) and 0xFF) + k * ((b shr 8) and 0xFF)
    val bl = (1 - k) * (a and 0xFF) + k * (b and 0xFF)
    return 0xFF000000L or (r.roundToInt().toLong() shl 16) or (g.roundToInt().toLong() shl 8) or bl.roundToInt().toLong()
}

/** 在最大间隙的中点插入新色标，颜色取两端插值。 */
private fun addStops(spec: BallColorSpec): List<BallColorStop> {
    val s = spec.stops.sortedBy { it.pos }
    if (s.size < 2) return listOf(BallColorStop(0f, spec.colorA), BallColorStop(1f, spec.colorB))
    val pts = listOf(0f) + s.map { it.pos } + listOf(1f)
    var best = 0; var gap = -1f
    for (i in 0 until pts.size - 1) { val d = pts[i + 1] - pts[i]; if (d > gap) { gap = d; best = i } }
    val cLeft = if (best == 0) spec.colorA else s[best - 1].color
    val cRight = if (best == s.size) spec.colorB else s[best].color
    val mid = (pts[best] + pts[best + 1]) / 2f
    val t = ((mid - pts[best]) / gap.coerceAtLeast(1e-6f))
    val out = s.toMutableList()
    out.add(best.coerceIn(0, out.size), BallColorStop(mid, lerpColor(cLeft, cRight, t)))
    return out
}

/** 点按 + 拖动统一取点（返回触点与控件尺寸）。 */
private fun Modifier.pointTo(onPoint: (Offset, Size) -> Unit): Modifier =
    pointerInput(Unit) {
        fun sz() = Size(size.width.toFloat(), size.height.toFloat())
        detectTapGestures(onTap = { onPoint(it, sz()) })
    }.pointerInput(Unit) {
        fun sz() = Size(size.width.toFloat(), size.height.toFloat())
        detectDragGestures(
            onDragStart = { onPoint(it, sz()) },
            onDrag = { c, _ -> if (c.pressed) onPoint(c.position, sz()) },
        )
    }

/** 从触点算角度：CSS 约定 0° = 向上、顺时针 0..360。 */
private fun angleAt(o: Offset, sz: Size): Float {
    val dx = o.x - sz.width / 2f
    val dy = o.y - sz.height / 2f
    var a = Math.toDegrees(atan2(dx, -dy).toDouble()).toFloat()
    if (a < 0f) a += 360f
    return a
}

@Composable
fun BallStyleDialog(config: FloatingBallColorConfig, onApply: (FloatingBallColorConfig) -> Unit, onDismiss: () -> Unit) {
    var cur by remember { mutableStateOf(config) }
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    fun push(c: FloatingBallColorConfig) {
        cur = c
        job?.cancel()
        job = scope.launch { delay(120); onApply(c) }
    }
    fun flush() { job?.cancel(); job = null; onApply(cur) }

    Dialog(onDismissRequest = { flush(); onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(24.dp), color = Iris.colors.surfaceElevated, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(I18n.s(R.string.v325_style_title), color = Iris.colors.text, style = MaterialTheme.typography.titleMedium)
                BallPreview(cur, 92.dp)
                var sel by rememberSaveable { mutableIntStateOf(0) }
                ItemTabs(cur, sel) { sel = it }
                ItemEditor(
                    spec = cur.specAt(sel),
                    default = FloatingBallColorConfig().specAt(sel),
                    onChange = { s -> push(cur.withSpecAt(sel, s)) },
                    onReset = { push(cur.withSpecAt(sel, FloatingBallColorConfig().specAt(sel))) },
                )
                CssBar(cur.specAt(sel), if (sel == 0) "background" else "color")
                IrisButton(I18n.s(R.string.v325_done), { flush(); onDismiss() }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

// ---------------------------------------------------------------- 预览

/** 悬浮球实时预览（与悬浮窗共用 BallRender.drawBall）。 */
@Composable
private fun BallPreview(cfg: FloatingBallColorConfig, diameter: Dp) {
    val ctx = LocalContext.current
    val masks = remember(ctx) { BallRender.masks(ctx) }
    Canvas(Modifier.size(diameter)) {
        drawIntoCanvas { c -> BallRender.drawBall(c.nativeCanvas, size.width, cfg, null, null, masks) }
    }
}

/** 一个颜色层的预览条/块（纯色或渐变）。 */
@Composable
private fun SpecPreview(spec: BallColorSpec, modifier: Modifier = Modifier, radius: Dp = 5.dp) {
    Canvas(modifier) {
        val rect = android.graphics.RectF(0f, 0f, size.width, size.height)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        BallRender.applyPaint(p, spec, rect)
        drawIntoCanvas { c -> c.nativeCanvas.drawRoundRect(rect, radius.toPx(), radius.toPx(), p) }
    }
}

// ---------------------------------------------------------------- 结构

@Composable
private fun ItemTabs(cur: FloatingBallColorConfig, sel: Int, onSel: (Int) -> Unit) {
    val names = listOf(I18n.s(R.string.v325_item_bg), I18n.s(R.string.v325_item_icon), I18n.s(R.string.v325_item_eye))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEachIndexed { i, name ->
            val active = i == sel
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .background(if (active) Iris.colors.accentContainer else Iris.colors.surfaceVariant)
                    .clickable { onSel(i) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SpecPreview(cur.specAt(i), Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text(name, style = MaterialTheme.typography.labelMedium, color = if (active) Iris.colors.onAccentContainer else Iris.colors.text, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ItemEditor(spec: BallColorSpec, default: BallColorSpec, onChange: (BallColorSpec) -> Unit, onReset: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 原色对比（默认 vs 当前）+ 重置默认
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(I18n.s(R.string.v325_default_label), style = MaterialTheme.typography.labelSmall, color = Iris.colors.textSecondary)
                SpecPreview(default, Modifier.fillMaxWidth().height(16.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(I18n.s(R.string.v325_current_label), style = MaterialTheme.typography.labelSmall, color = Iris.colors.textSecondary)
                SpecPreview(spec, Modifier.fillMaxWidth().height(16.dp))
            }
            Text(I18n.s(R.string.v325_reset_this), style = MaterialTheme.typography.labelMedium, color = Iris.colors.accent,
                modifier = Modifier.clickable(onClick = onReset))
        }
        Segmented(listOf(I18n.s(R.string.v325_mode_solid), I18n.s(R.string.v325_mode_gradient)), if (spec.mode == BallColorMode.GRADIENT) 1 else 0) { i ->
            onChange(spec.copy(mode = if (i == 1) BallColorMode.GRADIENT else BallColorMode.SOLID))
        }
        if (spec.mode == BallColorMode.SOLID) {
            ColorPicker(spec.color) { c -> onChange(spec.copy(color = c)) }
        } else {
            GradientEditor(spec, onChange)
        }
    }
}

/** 两段式切换（纯色/渐变、线性/径向）。 */
@Composable
private fun Segmented(options: List<String>, sel: Int, onSel: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Iris.colors.surfaceVariant)) {
        options.forEachIndexed { i, label ->
            Box(
                Modifier.weight(1f).padding(4.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (i == sel) Iris.colors.segmentThumb else Color.Transparent)
                    .clickable { onSel(i) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (i == sel) Iris.colors.text else Iris.colors.textSecondary, maxLines = 1)
            }
        }
    }
}

// ---------------------------------------------------------------- 渐变编辑

@Composable
private fun GradientEditor(spec: BallColorSpec, onChange: (BallColorSpec) -> Unit) {
    var expanded by remember { mutableStateOf<String?>(null) } // null / "A" / "B" / "s<i>"
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SlotRow(I18n.s(R.string.v325_stop_a), spec.colorA, expanded == "A") { expanded = if (expanded == "A") null else "A" }
        if (expanded == "A") ColorPicker(spec.colorA) { c -> onChange(spec.copy(colorA = c)) }
        SlotRow(I18n.s(R.string.v325_stop_b), spec.colorB, expanded == "B") { expanded = if (expanded == "B") null else "B" }
        if (expanded == "B") ColorPicker(spec.colorB) { c -> onChange(spec.copy(colorB = c)) }
        Segmented(listOf(I18n.s(R.string.v325_linear), I18n.s(R.string.v325_radial)), if (spec.gradientType == BallGradientType.LINEAR) 0 else 1) { i ->
            onChange(spec.copy(gradientType = if (i == 0) BallGradientType.LINEAR else BallGradientType.RADIAL))
        }
        if (spec.gradientType == BallGradientType.LINEAR) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PresetDirs(spec.angle) { a -> onChange(spec.copy(angle = a)) }
                AngleDial(spec.angle) { a -> onChange(spec.copy(angle = a)) }
                NumField(I18n.s(R.string.v325_angle), spec.angle.roundToInt(), 0..360) { v -> onChange(spec.copy(angle = v.toFloat())) }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CenterPad(spec) { x, y -> onChange(spec.copy(centerX = x, centerY = y)) }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    NumField("X %", (spec.centerX * 100).roundToInt(), 0..100) { v -> onChange(spec.copy(centerX = v / 100f)) }
                    NumField("Y %", (spec.centerY * 100).roundToInt(), 0..100) { v -> onChange(spec.copy(centerY = v / 100f)) }
                }
            }
        }
        StopsSection(spec, onChange) { expanded = null }
    }
}

@Composable
private fun SlotRow(label: String, color: Long, expanded: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Iris.colors.surfaceVariant)
            .clickable(onClick = onToggle).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(Color(color)).border(1.dp, Iris.colors.outline, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = Iris.colors.text, modifier = Modifier.weight(1f))
        Text(if (expanded) "▾" else "▸", color = Iris.colors.textTertiary, style = MaterialTheme.typography.labelMedium)
    }
}

/** 8 预设方向（CSS 角度）3x3 排布，中心空位。 */
@Composable
private fun PresetDirs(angle: Float, onAngle: (Float) -> Unit) {
    val dirs = listOf("↖" to 315f, "↑" to 0f, "↗" to 45f, "←" to 270f, "" to 0f, "→" to 90f, "↙" to 225f, "↓" to 180f, "↘" to 135f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        dirs.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { (g, a) ->
                    val active = g.isNotEmpty() && angle.roundToInt().mod(360) == a.roundToInt()
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(8.dp))
                            .background(if (active) Iris.colors.accentContainer else Iris.colors.surfaceVariant)
                            .then(if (g.isEmpty()) Modifier else Modifier.clickable { onAngle(a) }),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (g.isNotEmpty()) Text(g, color = if (active) Iris.colors.onAccentContainer else Iris.colors.text, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

/** 0-360° 自由角度环（CSS 约定：0° 向上、顺时针）。 */
@Composable
private fun AngleDial(angle: Float, onAngle: (Float) -> Unit) {
    // DrawScope 内不能读 CompositionLocal，先在 Composable 上下文取出
    val track = Iris.colors.surfaceVariant
    val needle = Iris.colors.accent
    val hub = Iris.colors.text
    Canvas(
        Modifier.size(64.dp).pointTo { o, sz -> onAngle(angleAt(o, sz)) },
    ) {
        val r = size.minDimension / 2f
        val cx = size.width / 2f; val cy = size.height / 2f
        drawCircle(track, radius = r)
        val rad = Math.toRadians(angle.toDouble())
        val dx = sin(rad).toFloat(); val dy = -cos(rad).toFloat()
        drawLine(needle, Offset(cx, cy), Offset(cx + dx * r * 0.82f, cy + dy * r * 0.82f), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(needle, radius = 5.dp.toPx(), center = Offset(cx + dx * r * 0.82f, cy + dy * r * 0.82f))
        drawCircle(hub, radius = 3.dp.toPx(), center = Offset(cx, cy))
    }
}

/** 径向渐变中心点（可拖可点，实时渲染径向预览）。 */
@Composable
private fun CenterPad(spec: BallColorSpec, onCenter: (Float, Float) -> Unit) {
    val dot = Iris.colors.accent
    Canvas(
        Modifier.size(84.dp).clip(RoundedCornerShape(12.dp)).pointTo { o, sz ->
            onCenter((o.x / sz.width).coerceIn(0f, 1f), (o.y / sz.height).coerceIn(0f, 1f))
        },
    ) {
        val rect = android.graphics.RectF(0f, 0f, size.width, size.height)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.shader = BallRender.gradientShader(spec, rect)
        drawIntoCanvas { c -> c.nativeCanvas.drawRoundRect(rect, 12.dp.toPx(), 12.dp.toPx(), p) }
        val cx = spec.centerX * size.width; val cy = spec.centerY * size.height
        drawCircle(Color.White, radius = 6.dp.toPx(), center = Offset(cx, cy), style = Stroke(width = 2.dp.toPx()))
        drawCircle(dot, radius = 3.dp.toPx(), center = Offset(cx, cy))
    }
}

@Composable
private fun NumField(label: String, value: Int, range: IntRange, onValue: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t
            t.toIntOrNull()?.let { v -> if (v in range) onValue(v) }
        },
        label = { Text(label) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.width(88.dp),
    )
}

/** 可选多色标：≥2 项时优先于 A/B 渐变。 */
@Composable
private fun StopsSection(spec: BallColorSpec, onChange: (BallColorSpec) -> Unit, onMutated: () -> Unit) {
    val multi = spec.stops.size >= 2
    var expandedIdx by remember { mutableStateOf<Int?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(I18n.s(R.string.v325_stops_switch), style = MaterialTheme.typography.labelLarge, color = Iris.colors.text, modifier = Modifier.weight(1f))
            Switch(checked = multi, onCheckedChange = { on ->
                onChange(if (on) spec.copy(stops = listOf(BallColorStop(0f, spec.colorA), BallColorStop(1f, spec.colorB))) else spec.copy(stops = emptyList()))
                onMutated()
            })
        }
        if (multi) {
            spec.stops.forEachIndexed { i, stop ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            Modifier.size(26.dp).clip(CircleShape).background(Color(stop.color))
                                .border(if (expandedIdx == i) 2.dp else 1.dp, if (expandedIdx == i) Iris.colors.accent else Iris.colors.outline, CircleShape)
                                .clickable { expandedIdx = if (expandedIdx == i) null else i },
                        )
                        Slider(
                            value = stop.pos,
                            onValueChange = { p -> onChange(spec.copy(stops = spec.stops.mapIndexed { j, s -> if (j == i) s.copy(pos = p) else s })) },
                            valueRange = 0f..1f,
                            modifier = Modifier.weight(1f),
                        )
                        Text("${(stop.pos * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium, color = Iris.colors.textSecondary)
                        Text("✕", style = MaterialTheme.typography.labelLarge, color = Iris.colors.danger,
                            modifier = Modifier.clickable {
                                onChange(spec.copy(stops = spec.stops.filterIndexed { j, _ -> j != i }))
                                expandedIdx = null; onMutated()
                            })
                    }
                    if (expandedIdx == i) ColorPicker(stop.color) { c ->
                        onChange(spec.copy(stops = spec.stops.mapIndexed { j, s -> if (j == i) s.copy(color = c) else s }))
                    }
                }
            }
            Text(I18n.s(R.string.v325_stop_add), style = MaterialTheme.typography.labelLarge, color = Iris.colors.accent,
                modifier = Modifier.clickable { onChange(spec.copy(stops = addStops(spec))) })
        }
    }
}

// ---------------------------------------------------------------- 色盘

/** 完整色盘：色相环 + 明度饱和度面板 + HEX/RGB/HSL 双向同步。 */
@Composable
private fun ColorPicker(color: Long, onColor: (Long) -> Unit) {
    val h0 = BallRender.rgbToHsv(color.toInt())
    var hsv by remember { mutableStateOf(Hsv(h0[0], h0[1], h0[2])) }
    // 外部颜色变化（代码输入 / 切换目标 / 重置）时重同步 HSV；自更新时数值闭环相等，不会打断
    LaunchedEffect(color) {
        val now = BallRender.hsvToColor(hsv.h, hsv.s, hsv.v)
        if (now != color) { val a = BallRender.rgbToHsv(color.toInt()); hsv = Hsv(a[0], a[1], a[2]) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HueRing(hsv.h, color) { h ->
            hsv = hsv.copy(h = h)
            onColor(BallRender.hsvToColor(h, hsv.s, hsv.v))
        }
        SvPanel(hsv) { s, v ->
            hsv = hsv.copy(s = s, v = v)
            onColor(BallRender.hsvToColor(hsv.h, s, v))
        }
        CodeFields(color, onColor)
    }
}

/** 色相环：外环 36 段色相，中心圆显示当前颜色，指示点可拖可点。 */
@Composable
private fun HueRing(hue: Float, current: Long, onHue: (Float) -> Unit) {
    Box(contentAlignment = Alignment.Center) {
        Canvas(
            Modifier.size(148.dp).pointTo { o, sz -> onHue(angleAt(o, sz)) },
        ) {
            val stroke = 24.dp.toPx()
            val r = (size.minDimension - stroke) / 2f
            val seg = 36
            val topLeft = Offset(size.width / 2f - r, size.height / 2f - r)
            val arcSize = Size(r * 2f, r * 2f)
            for (i in 0 until seg) {
                drawArc(
                    color = Color(BallRender.hsvToColor(i * 360f / seg, 1f, 1f)),
                    startAngle = i * 360f / seg - 90f,
                    sweepAngle = 360f / seg + 1.2f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke),
                )
            }
            val rad = Math.toRadians(hue.toDouble())
            val px = size.width / 2f + sin(rad).toFloat() * r
            val py = size.height / 2f - cos(rad).toFloat() * r
            drawCircle(Color.White, radius = stroke / 2f + 2.dp.toPx(), center = Offset(px, py))
            drawCircle(Color(BallRender.hsvToColor(hue, 1f, 1f)), radius = stroke / 2f, center = Offset(px, py))
        }
        Box(Modifier.size(64.dp).clip(CircleShape).background(Color(current)).border(2.dp, Iris.colors.outline, CircleShape))
    }
}

/** 明度饱和度面板：横轴饱和度、纵轴明度，指示点可拖可点。 */
@Composable
private fun SvPanel(hsv: Hsv, onSv: (Float, Float) -> Unit) {
    Canvas(
        Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(12.dp))
            .pointTo { o, sz -> onSv((o.x / sz.width).coerceIn(0f, 1f), (1f - o.y / sz.height).coerceIn(0f, 1f)) },
    ) {
        val base = Color(BallRender.hsvToColor(hsv.h, 1f, 1f))
        drawRect(Brush.horizontalGradient(listOf(Color.White, base)))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        val cx = hsv.s * size.width
        val cy = (1f - hsv.v) * size.height
        drawCircle(Color.Black.copy(alpha = 0.25f), radius = 11.dp.toPx(), center = Offset(cx, cy), style = Stroke(width = 1.dp.toPx()))
        drawCircle(Color.White, radius = 9.dp.toPx(), center = Offset(cx, cy), style = Stroke(width = 2.dp.toPx()))
    }
}

@Composable
private fun CodeFields(color: Long, onColor: (Long) -> Unit) {
    val ci = color.toInt()
    var hex by remember(color) { mutableStateOf(BallRender.hex6(color)) }
    var rgb by remember(color) { mutableStateOf("${(ci shr 16) and 0xFF}, ${(ci shr 8) and 0xFF}, ${ci and 0xFF}") }
    val hsl = BallRender.rgbToHsl(ci)
    var hslText by remember(color) { mutableStateOf("${hsl.first}, ${hsl.second}%, ${hsl.third}%") }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = hex,
            onValueChange = { t ->
                hex = t
                BallRender.parseHex(t)?.let { c -> onColor(c or 0xFF000000L) }
            },
            label = { Text("HEX") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = rgb,
            onValueChange = { t ->
                rgb = t
                parseNumbers(t)?.let { (r, g, b) -> onColor(rgbToLong(r, g, b)) }
            },
            label = { Text("RGB") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = hslText,
            onValueChange = { t ->
                hslText = t
                parseNumbers(t)?.let { (h, s, l) -> onColor((BallRender.hslToRgb(h, s, l).toLong() and 0xFFFFFFFFL) or 0xFF000000L) }
            },
            label = { Text("HSL") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
    }
}

// ---------------------------------------------------------------- CSS

@Composable
private fun CssBar(spec: BallColorSpec, prop: String) {
    val clip = LocalClipboardManager.current
    val ctx = LocalContext.current
    val code = BallRender.css(spec, prop)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(I18n.s(R.string.v325_css_hint), style = MaterialTheme.typography.labelMedium, color = Iris.colors.textSecondary, modifier = Modifier.weight(1f))
            Text(I18n.s(R.string.v325_copy), style = MaterialTheme.typography.labelMedium, color = Iris.colors.accent,
                modifier = Modifier.clickable {
                    clip.setText(AnnotatedString(code))
                    Toast.makeText(ctx, I18n.s(R.string.v325_copied), Toast.LENGTH_SHORT).show()
                })
        }
        Surface(color = Iris.colors.codeBackground, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
            SelectionContainer {
                Text(code, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = Iris.colors.text, modifier = Modifier.padding(10.dp))
            }
        }
    }
}
