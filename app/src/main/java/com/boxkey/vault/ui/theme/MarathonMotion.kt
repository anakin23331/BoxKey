package com.boxkey.vault.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.composed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.Stable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

/* ============================================================================
 * MARATHON // UESC-UI v2.0 — 1:1 MOTION PRIMITIVES & GRAPHIC REALISM WIDGETS
 *
 * 严格对应 marathon-ui.html 的 8 套动效原语 + 工业组件：
 *   1. MarathonScrambleText     (26ms 步进字符解码, 字符集 `01/+-_#XY▀▄■◥◢`)
 *   2. MarathonNumberTicker     (460ms cubic ease-out + 260ms 锁定高光)
 *   3. MarathonReticleFrame     (四角 11dp 磁吸瞄准括弧 + 压按内收 + 右上 HUD 读数)
 *   4. MarathonScanSweep        (垂直 / 水平 / 斜向激光扫描带)
 *   5. MarathonClickBurst       (点击处 4 枚直角三角碎片 / 扩散方框准星 / 十字轴)
 *   6. MarathonCrtViewport      (纯黑 CRT 视口 + 3px 扫描线 + 右上角 `+` 准星)
 *   7. MarathonSwitch / Checkbox / Slider (0dp 工业方轨 + 弹簧滑块 + 锁定脉冲)
 *   8. MarathonThemeShutterOverlay (290ms 全屏垂直 CRT 主题切换快门扫描)
 *   9. MarathonBackgroundGrid   (48dp 建筑十字网格背景)
 * ============================================================================ */

/** 1:1 复刻 `--ease-snap: cubic-bezier(0.16, 1, 0.3, 1)`。 */
val MarathonSnapEasing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/** 1:1 复刻 `--ease-out: cubic-bezier(0.22, 1, 0.36, 1)`。 */
val MarathonOutEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

private const val SCRAMBLE_GLYPHS = "01/+-_#XY▀▄■◥◢"

/* ============ 1. 全局 48dp 建筑网格线背景 ============ */

@Composable
fun MarathonBackgroundGrid(
    gridColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val step = 48.dp.toPx()
        val stroke = 1f
        var x = 0f
        while (x < size.width) {
            drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = stroke)
            x += step
        }
        var y = 0f
        while (y < size.height) {
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = stroke)
            y += step
        }
    }
}

/* ============ 2. 全局 290ms CRT 主题切换快门扫描（1:1 `.mui-theme-shutter`） ============ */

@Composable
fun MarathonThemeShutterOverlay(
    triggerKey: Any,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val progress = remember { Animatable(1f) }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(triggerKey) {
        if (!initialized) {
            initialized = true
            return@LaunchedEffect
        }
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 290, easing = MarathonSnapEasing)
        )
    }

    val p = progress.value
    if (p in 0.001f..0.999f) {
        Canvas(modifier = modifier.fillMaxSize()) {
            val barH = size.height * 0.14f
            val top = -barH + (size.height + barH * 1.6f) * p
            val alpha = when {
                p < 0.82f -> 0.92f
                else -> (1f - (p - 0.82f) / 0.18f).coerceIn(0f, 1f) * 0.92f
            }
            drawRect(
                brush = Brush.verticalGradient(
                    0.0f to Color.Transparent,
                    0.68f to accentColor.copy(alpha = 0.28f * alpha),
                    1.0f to accentColor.copy(alpha = alpha),
                    startY = top,
                    endY = top + barH
                ),
                topLeft = Offset(0f, top),
                size = Size(size.width, barH)
            )
            // 底部 2px 锐利磷光扫描前沿
            drawRect(
                color = accentColor.copy(alpha = alpha),
                topLeft = Offset(0f, top + barH - 2.dp.toPx()),
                size = Size(size.width, 2.dp.toPx())
            )
        }
    }
}

/* ============ 3. ScrambleText 字符解码动效（1:1 `ka`） ============ */

@Composable
fun MarathonScrambleText(
    text: String,
    modifier: Modifier = Modifier,
    replayKey: Any = text,
    stepMs: Long = 26L,
    color: Color = BkTheme.colors.textPrimary,
    activeColor: Color = BkTheme.colors.accent,
    fontSize: TextUnit = 16.sp,
    fontWeight: FontWeight = FontWeight.Bold,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = 0.sp,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    textAlign: TextAlign? = null
) {
    var displayed by remember(text) { mutableStateOf(text) }
    var active by remember { mutableStateOf(false) }

    LaunchedEffect(text, replayKey) {
        if (text.isEmpty()) {
            displayed = ""
            active = false
            return@LaunchedEffect
        }
        val chars = text.toCharArray()
        val len = chars.size
        val totalSteps = (len + 7).coerceIn(8, 22)
        active = true
        for (step in 1..totalSteps) {
            val locked = floor((step.toFloat() / totalSteps) * len).toInt()
            val sb = StringBuilder(len)
            for (i in 0 until len) {
                val ch = chars[i]
                if (i < locked || ch == ' ' || ch == '\n' || ch == '·' || ch == '/' || ch == '-') {
                    sb.append(ch)
                } else {
                    val idx = (step * 7 + i * 13 + Random.nextInt(SCRAMBLE_GLYPHS.length)) % SCRAMBLE_GLYPHS.length
                    sb.append(SCRAMBLE_GLYPHS[idx])
                }
            }
            displayed = sb.toString()
            delay(stepMs)
        }
        displayed = text
        active = false
    }

    Text(
        text = displayed,
        modifier = modifier,
        color = if (active) activeColor else color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        letterSpacing = letterSpacing,
        maxLines = maxLines,
        overflow = overflow,
        textAlign = textAlign
    )
}

/* ============ 4. NumberTicker 遥测数字滚轮（1:1 `Ha`） ============ */

@Composable
fun MarathonNumberTicker(
    targetValue: Int,
    modifier: Modifier = Modifier,
    prefix: String = "",
    suffix: String = "",
    padZero: Int = 0,
    durationMs: Int = 460,
    color: Color = BkTheme.colors.textPrimary,
    flashColor: Color = BkTheme.colors.accent,
    fontSize: TextUnit = 24.sp,
    fontWeight: FontWeight = FontWeight.Bold
) {
    val c = BkTheme.colors
    val animated = remember { Animatable(0f) }
    var flashing by remember { mutableStateOf(false) }

    LaunchedEffect(targetValue) {
        animated.animateTo(
            targetValue = targetValue.toFloat(),
            animationSpec = tween(
                durationMillis = durationMs,
                easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
            )
        )
        flashing = true
        delay(260)
        flashing = false
    }

    val rounded = animated.value.roundToInt()
    val numText = if (padZero > 0) {
        val neg = rounded < 0
        val digits = abs(rounded).toString().padStart(padZero, '0')
        if (neg) "-$digits" else digits
    } else {
        rounded.toString()
    }
    val textColor by animateColorAsState(
        targetValue = if (flashing) flashColor else color,
        animationSpec = tween(140),
        label = "tickerFlash"
    )

    Text(
        text = "$prefix$numText$suffix",
        modifier = modifier,
        color = textColor,
        fontSize = fontSize,
        fontWeight = fontWeight,
        fontFamily = c.monoFamily
    )
}

/* ============ 5. Pitch-Black CRT Dot-Matrix Viewport（1:1 `.mui-crt-viewport`） ============ */

@Composable
fun MarathonCrtViewport(
    modifier: Modifier = Modifier,
    borderColor: Color = BkTheme.colors.borderStrong,
    showCornerPlus: Boolean = true,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .background(Color.Black)
            .border(1.dp, borderColor)
            .clipToBounds()
            .drawWithContent {
                drawContent()
                // 3px 暗屏扫描线覆层
                val step = 3.dp.toPx()
                val lineH = 1.dp.toPx()
                val col = Color.White.copy(alpha = 0.035f)
                var y = 0f
                while (y < size.height) {
                    drawRect(col, Offset(0f, y), Size(size.width, lineH))
                    y += step
                }
            },
        contentAlignment = contentAlignment
    ) {
        content()
        if (showCornerPlus) {
            Text(
                text = "+",
                fontSize = 11.sp,
                fontFamily = MonoFamily,
                color = Color.White.copy(alpha = 0.36f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 3.dp, end = 6.dp)
            )
        }
    }
}

/* ============ 6. ReticleFrame 四角磁吸瞄准括弧框（1:1 `Lu`） ============ */

@Composable
fun MarathonReticleFrame(
    modifier: Modifier = Modifier,
    accentColor: Color = BkTheme.colors.accent,
    active: Boolean = false,
    hudCode: String? = null,
    backgroundColor: Color = BkTheme.colors.surface,
    content: @Composable BoxScope.() -> Unit
) {
    val c = BkTheme.colors
    val inset by animateDpAsState(
        targetValue = if (active) 4.dp else 8.dp,
        animationSpec = tween(180, easing = MarathonSnapEasing),
        label = "reticleInset"
    )
    val bracketAlpha by animateFloatAsState(
        targetValue = if (active) 1f else 0.42f,
        animationSpec = tween(160),
        label = "reticleAlpha"
    )
    val borderCol by animateColorAsState(
        targetValue = if (active) accentColor else c.borderStrong,
        animationSpec = tween(160),
        label = "reticleBorder"
    )

    Box(
        modifier = modifier
            .background(backgroundColor)
            .border(1.dp, borderCol)
            .drawWithContent {
                drawContent()
                val arm = 10.dp.toPx()
                val stroke = 2.dp.toPx()
                val pad = inset.toPx()
                val col = accentColor.copy(alpha = bracketAlpha)
                val w = size.width
                val h = size.height
                // 左上
                drawLine(col, Offset(pad, pad), Offset(pad + arm, pad), stroke)
                drawLine(col, Offset(pad, pad), Offset(pad, pad + arm), stroke)
                // 右上
                drawLine(col, Offset(w - pad - arm, pad), Offset(w - pad, pad), stroke)
                drawLine(col, Offset(w - pad, pad), Offset(w - pad, pad + arm), stroke)
                // 左下
                drawLine(col, Offset(pad, h - pad - arm), Offset(pad, h - pad), stroke)
                drawLine(col, Offset(pad, h - pad), Offset(pad + arm, h - pad), stroke)
                // 右下
                drawLine(col, Offset(w - pad - arm, h - pad), Offset(w - pad, h - pad), stroke)
                drawLine(col, Offset(w - pad, h - pad - arm), Offset(w - pad, h - pad), stroke)
            }
    ) {
        content()
        if (hudCode != null) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 8.dp)
                    .background(Color.Black.copy(alpha = 0.82f))
                    .border(1.dp, accentColor.copy(alpha = 0.55f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = hudCode,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = c.monoFamily,
                    letterSpacing = 0.8.sp,
                    color = if (c.isDark) accentColor else Color(0xFFC5F82A)
                )
            }
        }
    }
}

/* ============ 7. ScanSweep 激光扫描带（1:1 `$s`） ============ */

enum class ScanDirection { VERTICAL, HORIZONTAL, DIAGONAL }

@Composable
fun MarathonScanSweepBox(
    modifier: Modifier = Modifier,
    direction: ScanDirection = ScanDirection.VERTICAL,
    color: Color = BkTheme.colors.accent,
    loop: Boolean = false,
    triggerKey: Int = 0,
    content: @Composable BoxScope.() -> Unit
) {
    val oneShot = remember { Animatable(1f) }
    LaunchedEffect(triggerKey) {
        if (triggerKey > 0) {
            oneShot.snapTo(0f)
            oneShot.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 600, easing = MarathonSnapEasing)
            )
        }
    }

    val loopProgress = if (loop) {
        val inf = rememberInfiniteTransition(label = "scanSweepLoop")
        inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "scanSweepPos"
        ).value
    } else {
        -1f
    }

    val activeP = if (loop) loopProgress else if (oneShot.value in 0.001f..0.999f) oneShot.value else -1f

    Box(
        modifier = modifier
            .clipToBounds()
            .drawWithContent {
                drawContent()
                if (activeP in 0f..1f) {
                    val alpha = when {
                        activeP < 0.12f -> (activeP / 0.12f) * 0.88f
                        activeP > 0.88f -> ((1f - activeP) / 0.12f) * 0.88f
                        else -> 0.88f
                    }
                    when (direction) {
                        ScanDirection.VERTICAL -> {
                            val beamH = size.height * 0.36f
                            val y = -beamH + (size.height + beamH * 1.2f) * activeP
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    0.78f to color.copy(alpha = 0.18f * alpha),
                                    1f to color.copy(alpha = alpha),
                                    startY = y,
                                    endY = y + beamH
                                ),
                                topLeft = Offset(0f, y),
                                size = Size(size.width, beamH)
                            )
                        }
                        ScanDirection.HORIZONTAL, ScanDirection.DIAGONAL -> {
                            val beamW = size.width * 0.34f
                            val x = -beamW + (size.width + beamW * 1.4f) * activeP
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    0f to Color.Transparent,
                                    0.76f to color.copy(alpha = 0.20f * alpha),
                                    1f to color.copy(alpha = alpha),
                                    startX = x,
                                    endX = x + beamW
                                ),
                                topLeft = Offset(x, 0f),
                                size = Size(beamW, size.height)
                            )
                        }
                    }
                }
            },
        content = content
    )
}

/* ============ 8. ClickBurst 点击几何碎片 / 准星爆发（1:1 `Fs` + 精确指尖触点坐标追踪） ============ */

enum class BurstVariant { SHARDS, RETICLE, CROSSHAIR }

@Stable
class MarathonBurstState {
    var trigger by mutableIntStateOf(0)
        private set
    var lastTouchOffset by mutableStateOf<Offset?>(null)
        internal set

    fun fire(explicitOrigin: Offset? = null) {
        if (explicitOrigin != null) {
            lastTouchOffset = explicitOrigin
        }
        trigger++
    }
}

@Composable
fun rememberMarathonBurstState(): MarathonBurstState = remember { MarathonBurstState() }

/**
 * 在不拦截、不消耗任何点击/长按/滚动事件的前提下（PointerEventPass.Initial），
 * 记录用户手指按下的精确局部坐标，使 ClickBurst 每次都从真实指尖原点爆发！
 */
fun Modifier.trackMarathonTouch(state: MarathonBurstState): Modifier = this.pointerInput(state) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Press) {
                event.changes.firstOrNull()?.let { change ->
                    state.lastTouchOffset = change.position
                }
            }
        }
    }
}

private class BurstParticle(
    val id: Int,
    val origin: Offset,
    val progress: Animatable<Float, *> = Animatable(0f)
)

/**
 * 纯绘制阶段 ClickBurst 修饰符（零布局参与，绝对不可能改变按钮/卡片/弹窗尺寸！）：
 * 在原有内容之上、严格裁剪在组件自身边界内，从真实指尖坐标原地爆发 4 枚直角三角形碎片 / 方框准星 / 十字轴。
 */
fun Modifier.marathonClickBurst(
    state: MarathonBurstState,
    variant: BurstVariant = BurstVariant.SHARDS,
    color: Color
): Modifier = composed {
    val particles = remember(state) { mutableStateListOf<BurstParticle>() }
    val path = remember { Path() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(state.trigger) {
        if (state.trigger <= 0) return@LaunchedEffect
        val item = BurstParticle(state.trigger, state.lastTouchOffset ?: Offset.Unspecified)
        if (particles.size >= 4) particles.removeAt(0)
        particles.add(item)
        scope.launch {
            item.progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 340, easing = MarathonSnapEasing)
            )
            particles.remove(item)
        }
    }

    this
        .trackMarathonTouch(state)
        .drawWithContent {
            drawContent()
            if (particles.isNotEmpty()) {
                clipRect(0f, 0f, size.width, size.height) {
                    for (p in particles) {
                        val t = p.progress.value
                        val alpha = (1f - t).coerceIn(0f, 1f)
                        val center = if (p.origin == Offset.Unspecified) {
                            Offset(size.width * 0.5f, size.height * 0.5f)
                        } else {
                            p.origin
                        }
                        when (variant) {
                            BurstVariant.SHARDS -> drawShardsBurst(center, t, alpha, color, path)
                            BurstVariant.RETICLE -> drawReticleBurst(center, t, alpha, color)
                            BurstVariant.CROSSHAIR -> {
                                drawCrosshairBurst(center, t, alpha, color)
                                drawReticleBurst(center, t, alpha, color)
                            }
                        }
                    }
                }
            }
        }
}

/**
 * BoxScope 专用 ClickBurst 覆盖层：严格使用 `matchParentSize()`（绝不用 `fillMaxSize()`），
 * 绝不参与父容器测量，点击瞬间绝不撑大按钮或容器尺寸。
 */
@Composable
fun BoxScope.MarathonClickBurstOverlay(
    burstTrigger: Int,
    origin: Offset?,
    variant: BurstVariant = BurstVariant.SHARDS,
    color: Color = BkTheme.colors.accent,
    modifier: Modifier = Modifier
) {
    val particles = remember { mutableStateListOf<BurstParticle>() }
    val path = remember { Path() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(burstTrigger) {
        if (burstTrigger <= 0) return@LaunchedEffect
        val item = BurstParticle(burstTrigger, origin ?: Offset.Unspecified)
        if (particles.size >= 4) particles.removeAt(0)
        particles.add(item)
        scope.launch {
            item.progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 340, easing = MarathonSnapEasing)
            )
            particles.remove(item)
        }
    }

    if (particles.isNotEmpty()) {
        Canvas(modifier = modifier.matchParentSize().clipToBounds()) {
            for (p in particles) {
                val t = p.progress.value
                val alpha = (1f - t).coerceIn(0f, 1f)
                val center = if (p.origin == Offset.Unspecified) {
                    Offset(size.width * 0.5f, size.height * 0.5f)
                } else {
                    p.origin
                }
                when (variant) {
                    BurstVariant.SHARDS -> drawShardsBurst(center, t, alpha, color, path)
                    BurstVariant.RETICLE -> drawReticleBurst(center, t, alpha, color)
                    BurstVariant.CROSSHAIR -> {
                        drawCrosshairBurst(center, t, alpha, color)
                        drawReticleBurst(center, t, alpha, color)
                    }
                }
            }
        }
    }
}

@Composable
fun BoxScope.MarathonClickBurstLayer(
    state: MarathonBurstState,
    variant: BurstVariant = BurstVariant.SHARDS,
    color: Color = BkTheme.colors.accent,
    modifier: Modifier = Modifier
) {
    MarathonClickBurstOverlay(
        burstTrigger = state.trigger,
        origin = state.lastTouchOffset,
        variant = variant,
        color = color,
        modifier = modifier
    )
}

private fun DrawScope.drawShardsBurst(center: Offset, t: Float, alpha: Float, color: Color, path: Path) {
    val dx = 24.dp.toPx() * t
    val dy = 22.dp.toPx() * t
    val baseSize = 8.dp.toPx() * (1f - 0.65f * t)
    val c = color.copy(alpha = alpha)
    val dirs = arrayOf(
        Triple(-dx, -dy, -90f * t),
        Triple(dx, -dy, 90f + 90f * t),
        Triple(-dx, dy, -90f - 90f * t),
        Triple(dx, dy, 180f + 90f * t)
    )
    for ((ox, oy, rot) in dirs) {
        withTransform({
            translate(center.x + ox, center.y + oy)
            rotate(rot, pivot = Offset.Zero)
        }) {
            val half = baseSize * 0.5f
            path.reset()
            path.moveTo(-half, -half)
            path.lineTo(half, -half)
            path.lineTo(half, half)
            path.close()
            drawPath(path, c)
        }
    }
}

private fun DrawScope.drawReticleBurst(center: Offset, t: Float, alpha: Float, color: Color) {
    val sizePx = 14.dp.toPx() * (0.5f + 2.9f * t)
    val half = sizePx * 0.5f
    drawRect(
        color = color.copy(alpha = alpha),
        topLeft = Offset(center.x - half, center.y - half),
        size = Size(sizePx, sizePx),
        style = Stroke(width = 2.dp.toPx())
    )
}

private fun DrawScope.drawCrosshairBurst(center: Offset, t: Float, alpha: Float, color: Color) {
    val len = 44.dp.toPx() * (0.2f + 1.1f * t)
    val half = len * 0.5f
    val c = color.copy(alpha = alpha)
    val stroke = 1.2.dp.toPx()
    drawLine(c, Offset(center.x - half, center.y), Offset(center.x + half, center.y), stroke)
    drawLine(c, Offset(center.x, center.y - half), Offset(center.x, center.y + half), stroke)
}

/* ============ 9. Marathon 0dp Switch（1:1 `.mui-switch` + 方形锁定脉冲） ============ */

@Composable
fun MarathonSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current
    val ping = remember { Animatable(1f) }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(checked) {
        if (!initialized) {
            initialized = true
            return@LaunchedEffect
        }
        if (checked) {
            ping.snapTo(0f)
            ping.animateTo(1f, animationSpec = tween(280, easing = MarathonSnapEasing))
        }
    }

    val trackBg by animateColorAsState(
        targetValue = if (checked) c.accent else c.background,
        animationSpec = tween(180, easing = MarathonSnapEasing),
        label = "mSwitchTrack"
    )
    val trackBorder by animateColorAsState(
        targetValue = if (checked) c.accent else c.borderStrong,
        animationSpec = tween(180),
        label = "mSwitchBorder"
    )
    val thumbBg by animateColorAsState(
        targetValue = if (checked) c.onAccent else c.textSecondary,
        animationSpec = tween(180),
        label = "mSwitchThumb"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 18.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 520f),
        label = "mSwitchOffset"
    )

    Box(
        modifier = modifier
            .size(width = 42.dp, height = 24.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f }
            .drawBehind {
                val p = ping.value
                if (p in 0.001f..0.999f) {
                    val expand = 6.dp.toPx() * p
                    drawRect(
                        color = c.accent.copy(alpha = (1f - p) * 0.9f),
                        topLeft = Offset(-expand, -expand),
                        size = Size(size.width + expand * 2f, size.height + expand * 2f),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
            }
            .background(trackBg)
            .border(1.dp, trackBorder)
            .then(
                if (onCheckedChange != null && enabled) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCheckedChange(!checked)
                    }
                } else Modifier
            )
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            Modifier
                .offset(x = thumbOffset)
                .size(16.dp)
                .background(thumbBg)
        )
    }
}

/* ============ 10. Marathon 0dp Checkbox（1:1 `.mui-check-box` + 方形脉冲） ============ */

@Composable
fun MarathonCheckbox(
    checked: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp
) {
    val c = BkTheme.colors
    val ping = remember { Animatable(1f) }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(checked) {
        if (!initialized) {
            initialized = true
            return@LaunchedEffect
        }
        if (checked) {
            ping.snapTo(0f)
            ping.animateTo(1f, animationSpec = tween(280, easing = MarathonSnapEasing))
        }
    }

    val bg by animateColorAsState(if (checked) c.accent else c.background, tween(140), label = "mChkBg")
    val stroke by animateColorAsState(if (checked) c.accent else c.borderStrong, tween(140), label = "mChkBorder")

    Box(
        modifier = modifier
            .size(size)
            .drawBehind {
                val p = ping.value
                if (p in 0.001f..0.999f) {
                    val expand = 6.dp.toPx() * p
                    drawRect(
                        color = c.accent.copy(alpha = (1f - p) * 0.9f),
                        topLeft = Offset(-expand, -expand),
                        size = Size(this.size.width + expand * 2f, this.size.height + expand * 2f),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
            }
            .background(bg)
            .border(1.5.dp, stroke),
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = c.onAccent,
                modifier = Modifier.size(size * 0.68f)
            )
        }
    }
}

/* ============ 11. Marathon 0dp 刻度滑块（1:1 `.mui-slider`） ============ */

@Composable
fun MarathonSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    unitSuffix: String = ""
) {
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    var dragging by remember { mutableStateOf(false) }
    val fillColor = if (c.isDark) c.accent else Color(0xFFC5F82A)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 24.dp, bottom = 6.dp)
    ) {
        val totalPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val thumbW = 16.dp
        val thumbH = 22.dp
        val thumbOffsetX = ((maxWidth - thumbW) * fraction).coerceIn(0.dp, (maxWidth - thumbW).coerceAtLeast(0.dp))

        fun emitFromX(px: Float) {
            val f = (px / totalPx).coerceIn(0f, 1f)
            val next = valueRange.start + f * span
            if (next.roundToInt() != value.roundToInt()) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            onValueChange(next)
        }

        // 悬浮反白读数气泡
        Box(
            Modifier
                .offset(x = (thumbOffsetX - 10.dp).coerceIn(0.dp, (maxWidth - 40.dp).coerceAtLeast(0.dp)), y = (-24).dp)
                .background(c.textPrimary)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                text = "${value.roundToInt()}$unitSuffix",
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = c.monoFamily,
                color = c.background
            )
        }

        // 纯黑槽轨 + 节段竖纹填充 + 16×22dp 工业矩形滑块
        Box(
            Modifier
                .fillMaxWidth()
                .height(thumbH)
                .pointerInput(valueRange) {
                    detectTapGestures { offset -> emitFromX(offset.x) }
                }
                .pointerInput(valueRange) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragging = true },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            emitFromX(change.position.x)
                        }
                    )
                },
            contentAlignment = Alignment.CenterStart
        ) {
            // 8dp 纯黑底轨 + 细格纹填充
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .border(1.dp, c.borderStrong)
            ) {
                drawRect(Color.Black)
                val fillW = size.width * fraction
                if (fillW > 0f) {
                    drawRect(fillColor, Offset.Zero, Size(fillW, size.height))
                    val stripeStep = 5.dp.toPx()
                    val stripeW = 2.dp.toPx()
                    var sx = 0f
                    while (sx < fillW) {
                        drawRect(
                            Color.Black.copy(alpha = 0.24f),
                            Offset(sx, 0f),
                            Size(min(stripeW, fillW - sx), size.height)
                        )
                        sx += stripeStep
                    }
                }
            }

            // 16×22dp 矩形滑块
            val thumbScale by animateFloatAsState(
                targetValue = if (dragging) 1.14f else 1f,
                animationSpec = tween(110, easing = MarathonSnapEasing),
                label = "mSliderThumb"
            )
            Box(
                Modifier
                    .offset(x = thumbOffsetX)
                    .size(width = thumbW, height = thumbH)
                    .graphicsLayer { scaleX = thumbScale; scaleY = thumbScale }
                    .background(if (dragging) c.textPrimary else c.accent)
                    .border(2.dp, c.background)
            )
        }
    }
}

/* ============ 12. 45° 工业斜纹警示带（1:1 `.mui-hatch-bar`） ============ */

@Composable
fun MarathonHatchBar(
    color: Color = BkTheme.colors.accent,
    height: Dp = 6.dp,
    animated: Boolean = false,
    modifier: Modifier = Modifier
) {
    val offset = if (animated) {
        val inf = rememberInfiniteTransition(label = "hatchMove")
        inf.animateFloat(
            initialValue = 0f,
            targetValue = 14f,
            animationSpec = infiniteRepeatable(
                animation = tween(1200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "hatchShift"
        ).value
    } else 0f

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clipToBounds()
    ) {
        val step = 10.dp.toPx()
        val stroke = 4.5.dp.toPx()
        val shift = offset.dp.toPx()
        var x = -size.height - step + (shift % step)
        while (x < size.width + size.height) {
            drawLine(
                color = color,
                start = Offset(x, size.height),
                end = Offset(x + size.height, 0f),
                strokeWidth = stroke
            )
            x += step
        }
    }
}

/* ============ 13. Marathon 按钮对角闪光扫描 + ClickBurst 封装 ============ */

@Composable
fun MarathonActionSlab(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    backgroundColor: Color = BkTheme.colors.accent,
    borderColor: Color = backgroundColor,
    burstColor: Color = BkTheme.colors.onAccent,
    burstVariant: BurstVariant = BurstVariant.SHARDS,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val burstState = rememberMarathonBurstState()
    var sweepTrigger by remember { mutableIntStateOf(0) }
    val sweepAnim = remember { Animatable(1f) }

    LaunchedEffect(sweepTrigger) {
        if (sweepTrigger > 0) {
            sweepAnim.snapTo(0f)
            sweepAnim.animateTo(1f, animationSpec = tween(360, easing = MarathonSnapEasing))
        }
    }

    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.985f else 1f,
        animationSpec = tween(85, easing = MarathonSnapEasing),
        label = "slabScale"
    )
    val translateY by animateDpAsState(
        targetValue = if (pressed && enabled) 1.dp else 0.dp,
        animationSpec = tween(85),
        label = "slabY"
    )

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationY = translateY.toPx()
                alpha = if (enabled) 1f else 0.36f
            }
            .background(backgroundColor)
            .border(1.dp, borderColor)
            .clipToBounds()
            .marathonClickBurst(burstState, burstVariant, burstColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                sweepTrigger++
                burstState.fire()
                onClick()
            }
            .drawWithContent {
                drawContent()
                val p = sweepAnim.value
                if (p in 0.001f..0.999f) {
                    val beamW = size.width * 0.34f
                    val x = -beamW + (size.width + beamW * 1.8f) * p
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.Transparent,
                            0.5f to Color.White.copy(alpha = 0.34f * (1f - p * 0.6f)),
                            1f to Color.Transparent,
                            startX = x,
                            endX = x + beamW
                        ),
                        topLeft = Offset(x, 0f),
                        size = Size(beamW, size.height)
                    )
                }
            },
        contentAlignment = contentAlignment
    ) {
        content()
    }
}

/* ============ 14. MarathonReveal 进场动效原语（1:1 `Zs` — WIPE / SHUTTER / PIXEL_LATCH / SLIDE_SNAP / SCALE_SNAP） ============ */

enum class MarathonRevealMode {
    /** 1:1 `.mui-reveal--wipe`：左→右硬切裁切展开 + 3dp 高亮荧光前沿激光条。 */
    WIPE,
    /** 1:1 `.mui-reveal--shutter`：下→上垂直机械快门裁切展开。 */
    SHUTTER,
    /** 1:1 `.mui-reveal--pixel-latch`：4 阶离散步进 `steps(4, end)` 像素锁存落位。 */
    PIXEL_LATCH,
    /** 1:1 `.mui-reveal--slide-snap`：18dp 急停滑入。 */
    SLIDE_SNAP,
    /** 1:1 `.mui-reveal--scale-snap`：0.94→1.0 弹簧锁入。 */
    SCALE_SNAP
}

@Composable
fun MarathonReveal(
    modifier: Modifier = Modifier,
    mode: MarathonRevealMode = MarathonRevealMode.WIPE,
    replayKey: Any = Unit,
    durationMs: Int = when (mode) {
        MarathonRevealMode.WIPE -> 380
        MarathonRevealMode.SHUTTER -> 360
        MarathonRevealMode.PIXEL_LATCH -> 320
        MarathonRevealMode.SLIDE_SNAP -> 320
        MarathonRevealMode.SCALE_SNAP -> 290
    },
    delayMs: Int = 0,
    edgeColor: Color = BkTheme.colors.accent,
    content: @Composable BoxScope.() -> Unit
) {
    val progress = remember { Animatable(0f) }

    LaunchedEffect(replayKey, mode) {
        progress.snapTo(0f)
        if (delayMs > 0) delay(delayMs.toLong())
        when (mode) {
            MarathonRevealMode.SCALE_SNAP -> {
                progress.animateTo(1f, animationSpec = spring(dampingRatio = 0.72f, stiffness = 460f))
            }
            MarathonRevealMode.PIXEL_LATCH -> {
                progress.animateTo(1f, animationSpec = tween(durationMs, easing = LinearEasing))
            }
            else -> {
                progress.animateTo(1f, animationSpec = tween(durationMs, easing = MarathonSnapEasing))
            }
        }
    }

    val rawP = progress.value.coerceIn(0f, 1f)
    val density = LocalDensity.current

    val revealModifier = when (mode) {
        MarathonRevealMode.WIPE -> Modifier.drawWithContent {
            val rightClip = size.width * rawP
            if (rawP < 0.999f) {
                clipRect(left = 0f, top = 0f, right = rightClip, bottom = size.height) {
                    this@drawWithContent.drawContent()
                }
                // 1:1 `.mui-reveal-edge` 3dp 荧光裁切前沿条（0%..88% 满亮，88%..100% 迅速淡出）
                val edgeW = 3.dp.toPx()
                val edgeAlpha = if (rawP < 0.88f) 1f else ((1f - rawP) / 0.12f).coerceIn(0f, 1f)
                val edgeX = (rightClip - edgeW).coerceIn(0f, max(0f, size.width - edgeW))
                drawRect(
                    color = edgeColor.copy(alpha = edgeAlpha),
                    topLeft = Offset(edgeX, 0f),
                    size = Size(edgeW, size.height)
                )
            } else {
                drawContent()
            }
        }.graphicsLayer {
            alpha = 0.35f + 0.65f * rawP
        }

        MarathonRevealMode.SHUTTER -> Modifier.drawWithContent {
            if (rawP < 0.999f) {
                val topClip = size.height * (1f - rawP)
                clipRect(left = 0f, top = topClip, right = size.width, bottom = size.height) {
                    this@drawWithContent.drawContent()
                }
                val edgeH = 2.dp.toPx()
                val edgeAlpha = if (rawP < 0.86f) 0.9f else ((1f - rawP) / 0.14f).coerceIn(0f, 1f)
                drawRect(
                    color = edgeColor.copy(alpha = edgeAlpha),
                    topLeft = Offset(0f, topClip),
                    size = Size(size.width, edgeH)
                )
            } else {
                drawContent()
            }
        }.graphicsLayer {
            alpha = (rawP * 1.4f).coerceIn(0f, 1f)
        }

        MarathonRevealMode.PIXEL_LATCH -> {
            // 1:1 `@keyframes mui-pixel-latch` 4 阶离散量化阶梯（steps(4, end)）
            val step = when {
                rawP < 0.25f -> 0
                rawP < 0.55f -> 1
                rawP < 0.85f -> 2
                else -> 3
            }
            val stepAlpha = when (step) {
                0 -> 0.12f
                1 -> 0.52f
                2 -> 0.86f
                else -> 1f
            }
            val stepYDp = when (step) {
                0 -> 8f
                1 -> 4f
                2 -> 1.5f
                else -> 0f
            }
            Modifier.graphicsLayer {
                alpha = stepAlpha
                translationY = with(density) { stepYDp.dp.toPx() }
            }
        }

        MarathonRevealMode.SLIDE_SNAP -> Modifier.graphicsLayer {
            alpha = rawP
            translationY = with(density) { (18f * (1f - rawP)).dp.toPx() }
        }

        MarathonRevealMode.SCALE_SNAP -> Modifier.graphicsLayer {
            alpha = rawP.coerceIn(0f, 1f)
            val s = 0.94f + 0.06f * rawP
            scaleX = s
            scaleY = s
        }
    }

    Box(modifier = modifier.then(revealModifier), content = content)
}

/* ============ 15. MarathonMarquee 工业遥测跑马灯条带（1:1 `Ei`） ============ */

enum class MarqueeVariant { VOLT, DARK, PAPER, VIOLET }

@Composable
fun MarathonMarquee(
    items: List<String>,
    modifier: Modifier = Modifier,
    variant: MarqueeVariant = MarqueeVariant.VOLT,
    speedDpPerSec: Float = 42f,
    reverse: Boolean = false
) {
    if (items.isEmpty()) return
    val c = BkTheme.colors
    val bgColor = when (variant) {
        MarqueeVariant.VOLT -> c.accent
        MarqueeVariant.DARK -> Color.Black
        MarqueeVariant.PAPER -> Color.White
        MarqueeVariant.VIOLET -> c.accentSecondary
    }
    val fgColor = when (variant) {
        MarqueeVariant.VOLT -> c.onAccent
        MarqueeVariant.DARK -> Color.White
        MarqueeVariant.PAPER -> Color.Black
        MarqueeVariant.VIOLET -> c.onAccentSecondary
    }
    val borderColor = when (variant) {
        MarqueeVariant.VOLT -> c.accent
        MarqueeVariant.DARK -> c.borderStrong
        MarqueeVariant.PAPER -> Color.Black
        MarqueeVariant.VIOLET -> c.accentSecondary
    }

    val density = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var scrollPx by remember { mutableFloatStateOf(0f) }
    val speedPxPerSec = with(density) { speedDpPerSec.dp.toPx() }

    LaunchedEffect(speedPxPerSec, reverse, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var lastNanos = -1L
            while (true) {
                withFrameNanos { now ->
                    if (lastNanos >= 0L) {
                        val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                        scrollPx += (if (reverse) -1f else 1f) * speedPxPerSec * dt
                    }
                    lastNanos = now
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(bgColor)
            .border(1.dp, borderColor)
            .clipToBounds()
    ) {
        SubcomposeLayout(modifier = Modifier.fillMaxWidth()) { constraints ->
            val groupPlaceables = subcompose("groupA") {
                MarqueeGroupRow(items = items, fgColor = fgColor)
            }.map { it.measure(Constraints(maxHeight = constraints.maxHeight)) }

            val groupW = groupPlaceables.maxOfOrNull { it.width }?.coerceAtLeast(1) ?: 1
            val height = groupPlaceables.maxOfOrNull { it.height } ?: 0
            val containerW = constraints.maxWidth
            val copiesNeeded = ((containerW / groupW) + 2).coerceIn(2, 6)

            val allCopies = List(copiesNeeded) { idx ->
                if (idx == 0) {
                    groupPlaceables
                } else {
                    subcompose("copy_$idx") {
                        MarqueeGroupRow(items = items, fgColor = fgColor)
                    }.map { it.measure(Constraints(maxHeight = constraints.maxHeight)) }
                }
            }

            layout(containerW, height) {
                val modOffset = ((scrollPx % groupW) + groupW) % groupW
                allCopies.forEachIndexed { idx, list ->
                    val x = (idx * groupW - modOffset).roundToInt()
                    list.forEach { p -> p.placeRelative(x, 0) }
                }
            }
        }
    }
}

@Composable
private fun MarqueeGroupRow(
    items: List<String>,
    fgColor: Color
) {
    val c = BkTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        items.forEach { text ->
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 1:1 `.mui-marquee-glyph` 8dp 右上直角三角 ◥
                Canvas(Modifier.size(8.dp)) {
                    val p = Path().apply {
                        moveTo(0f, 0f)
                        lineTo(size.width, 0f)
                        lineTo(size.width, size.height)
                        close()
                    }
                    drawPath(p, fgColor)
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = text,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = c.monoFamily,
                    letterSpacing = 1.2.sp,
                    color = fgColor,
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "//",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = c.monoFamily,
                    color = fgColor.copy(alpha = 0.45f),
                    maxLines = 1
                )
            }
        }
    }
}
