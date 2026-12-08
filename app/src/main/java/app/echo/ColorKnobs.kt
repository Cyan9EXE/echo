package app.echo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
internal const val BAND_SAMPLES = 61

/**
 * 色带样本：t∈(0,1) 处的颜色 = 「另外两个旋钮不动，只把当前这只转到这里」得到的底色。
 * 三条旋钮各自沿用同一套 Lightness.argbFor，色带与实时预览的底色完全同源。
 */
internal fun bandColors(samples: Int = BAND_SAMPLES, colorAt: (Float) -> Int): List<Color> =
    List(samples) { i -> Color(colorAt((i + 0.5f) / samples)) }

@Composable
internal fun KnobColumn(
    modifier: Modifier,
    label: String,
    valueText: String,
    fraction: Float,
    band: List<Color>,
    onFraction: (Float) -> Unit,
    onStep: (Int) -> Unit,
    onCommit: () -> Unit,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Dial(
            valueText = valueText,
            fraction = fraction,
            band = band,
            description = "调整${label}",
            onFraction = onFraction,
            onCommit = onCommit,
        )
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StepButton("−", "${label}减 1", -1, onStep)
            StepButton("+", "${label}加 1", 1, onStep)
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = C.Muted, fontSize = 12.sp)
    }
}

// 270° 环形旋钮：按下捕获后按圆心角累加，跨 0°/360° 解缠；手指可以移到旋钮外继续拖。
@Composable
private fun Dial(
    valueText: String,
    fraction: Float,
    band: List<Color>,
    description: String,
    onFraction: (Float) -> Unit,
    onCommit: () -> Unit,
) {
    val f = fraction.coerceIn(0f, 1f)
    val currentF = rememberUpdatedState(f)
    val currentOnFraction = rememberUpdatedState(onFraction)
    val currentOnCommit = rememberUpdatedState(onCommit)
    val stops = remember(band) {
        Array(band.size) { i ->
            (i.toFloat() / (band.size - 1).toFloat()) * 0.75f to band[i]
        }
    }
    Box(
        Modifier
            .size(88.dp)
            .semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(f, 0f..1f)
                setProgress { value ->
                    currentOnFraction.value(value.coerceIn(0f, 1f))
                    currentOnCommit.value()
                    true
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val center = Offset(size.width / 2f, size.height / 2f)
                    fun angleOf(p: Offset): Float = Math.toDegrees(
                        atan2((p.y - center.y).toDouble(), (p.x - center.x).toDouble()),
                    ).toFloat()
                    val base = currentF.value
                    var last = angleOf(down.position)
                    var total = 0f
                    var moved = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.changedToUpIgnoreConsumed()) break
                        if (!change.positionChanged()) continue
                        val a = angleOf(change.position)
                        var delta = a - last
                        if (delta > 180f) delta -= 360f
                        if (delta < -180f) delta += 360f
                        last = a
                        total += delta
                        if (abs(total) > 1.5f) moved = true
                        // 端点即终点：钳在 [0,1]；继续同方向拖不再前进，绝不回绕到另一端。
                        val nf = (base + total / 270f).coerceIn(0f, 1f)
                        currentOnFraction.value(nf)
                        change.consume()
                    }
                    if (moved) currentOnCommit.value()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // 极简扁平：细 270° 圆角色带 + 克制中性底轨 + 精准圆形指示点。
            val bandRadius = 31.dp.toPx()
            val bandWidth = 6.dp.toPx()
            val sweep = Brush.sweepGradient(colorStops = stops, center = center)
            val arcTopLeft = Offset(center.x - bandRadius, center.y - bandRadius)
            val arcSize = Size(bandRadius * 2f, bandRadius * 2f)
            // 1. 中性底轨：同宽极淡底轨，保持视觉干净。
            drawArc(
                color = C.ControlBorder.copy(alpha = 0.14f),
                startAngle = 135f, sweepAngle = 270f, useCenter = false,
                topLeft = arcTopLeft, size = arcSize,
                style = Stroke(width = bandWidth, cap = StrokeCap.Round),
            )
            // 2. 色带本体：270° 扫掠渐变，圆角收口。
            rotate(135f, center) {
                drawArc(
                    brush = sweep, startAngle = 0f, sweepAngle = 270f, useCenter = false,
                    topLeft = arcTopLeft, size = arcSize,
                    style = Stroke(width = bandWidth, cap = StrokeCap.Round),
                )
            }
            // 3. 当前值：极简圆形指示点，外圈留白描边以适应任意色带明度。
            val rad = Math.toRadians((135f + 270f * f).toDouble())
            val dir = Offset(cos(rad).toFloat(), sin(rad).toFloat())
            val dotCenter = center + dir * bandRadius
            drawCircle(
                color = C.Panel,
                radius = 5.dp.toPx(),
                center = dotCenter,
            )
            drawCircle(
                color = C.Ivory,
                radius = 3.2.dp.toPx(),
                center = dotCenter,
            )
        }
        Text(
            valueText,
            color = C.Ivory,
            fontSize = 14.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
        )
    }
}

// 单击 1 档；按住 380ms 后每 70ms 连发，松手立刻停。
@Composable
private fun StepButton(label: String, description: String, delta: Int, onStep: (Int) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val currentOnStep = rememberUpdatedState(onStep)
    var pressed by remember { mutableStateOf(false) }
    LaunchedEffect(pressed) {
        if (!pressed) return@LaunchedEffect
        delay(380)
        while (pressed) {
            currentOnStep.value(delta)
            delay(70)
        }
    }
    Box(
        Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(C.PanelHigh)
            .border(1.dp, C.Hair, CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val pressedAt = System.currentTimeMillis()
                    pressed = true
                    var held = true
                    while (held) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.changedToUpIgnoreConsumed()) {
                            held = false
                        } else if (change.positionChanged()) {
                            change.consume()
                        }
                    }
                    pressed = false
                    if (System.currentTimeMillis() - pressedAt < 380) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        currentOnStep.value(delta)
                    }
                }
            }
            .semantics {
                contentDescription = description
                onClick(label = description) {
                    currentOnStep.value(delta)
                    true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = C.Ivory, fontSize = 17.sp)
    }
}

internal fun hex(color: Color): String = "#%06X".format(0xFFFFFF and color.toArgb())

