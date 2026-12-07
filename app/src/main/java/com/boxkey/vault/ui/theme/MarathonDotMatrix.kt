package com.boxkey.vault.ui.theme

import android.graphics.BlurMaskFilter
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.RectF as AndroidRectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/* ============================================================================
 * MARATHON // UESC-UI v2.0 — 1:1 NATIVE JETPACK COMPOSE DOT-MATRIX ENGINE
 *
 * 完整 1:1 复刻 marathon-ui.html 的两套工业点阵引擎：
 *   1) Full CRT Dot-Matrix Engine（8 种变体 + 4x4 Bayer 有序抖动 + 5 种几何点形 + 3px CRT 扫描线）
 *   2) Mobile Coarse-Grid Micro Dot-Matrix Engine（6 种移动端粗栅格微点阵 + 92ms 步进时钟）
 *
 * 性能与工程约束：
 *   - 随 Lifecycle 自动启停（退后台零 CPU / 零帧调度）；
 *   - 复用 Path 实例，绘制热路径零堆分配；
 *   - 遵循 SPEC（纸白）下进入黑底 CRT 视口自动切换酸性伏特高光规则（a2）。
 * ============================================================================ */

enum class DotMatrixVariant {
    MEMORY,
    BOOT_MESH,
    DITHER_RING,
    SHARD,
    NOTCHED,
    COLUMN,
    PULSE_BAR,
    CHECK_DISC
}

enum class DotMatrixShape {
    SQUARE,
    TRIANGLE,
    NOTCHED,
    PLUS,
    DOT
}

enum class DotMatrixDensity {
    LOW,
    MEDIUM,
    HIGH
}

enum class DotMatrixTone {
    PRIMARY,
    SECONDARY,
    COBALT,
    EMERALD,
    VOLT,
    SUCCESS,
    WARNING,
    DANGER,
    NEUTRAL
}

enum class MicroMatrixVariant {
    MICRO_3X3,
    ORBIT_4,
    EQUALIZER,
    SIGNAL_BAR,
    PULL_RING,
    BEACON_2X4
}

enum class MicroMatrixShape {
    SQUARE,
    TRIANGLE,
    CHAMFER
}

/** 内部色板三元组：主磷光色 / 次色 / 高光闪白 / 暗底幽灵点。 */
data class DotMatrixPalette(
    val primary: Color,
    val secondary: Color,
    val flash: Color,
    val ghost: Color
)

/** 4×4 Bayer 有序抖动矩阵（1:1 对应 marathon-ui.html `Si`）。 */
private val BAYER_4X4: Array<FloatArray> = arrayOf(
    floatArrayOf(0f / 16f, 8f / 16f, 2f / 16f, 10f / 16f),
    floatArrayOf(12f / 16f, 4f / 16f, 14f / 16f, 6f / 16f),
    floatArrayOf(3f / 16f, 11f / 16f, 1f / 16f, 9f / 16f),
    floatArrayOf(15f / 16f, 7f / 16f, 13f / 16f, 5f / 16f)
)

/** 7×7 3D 挤出记忆矩阵区块定义（1:1 对应 `e2`）。 */
private enum class MemoryBlockKind { FINDER, CORE_TOP, CORE_BOT, CHIP_NOTCH, CHIP_FRAME }

private data class MemoryBlock(
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
    val kind: MemoryBlockKind,
    val order: Float,
    val hash: Int
)

private val MEMORY_BLOCKS: List<MemoryBlock> = run {
    val occ = Array(7) { BooleanArray(7) }
    val out = ArrayList<MemoryBlock>(36)
    fun add(x: Int, y: Int, w: Int, h: Int, kind: MemoryBlockKind) {
        for (ry in y until y + h) {
            for (rx in x until x + w) {
                occ[ry][rx] = true
            }
        }
        val order = (x + w * 0.45f) / 7f + y * 0.026f + ((x * 11 + y * 5) % 4) * 0.015f
        out.add(MemoryBlock(x, y, w, h, kind, order, (x * 17 + y * 31) % 97))
    }
    add(0, 0, 2, 2, MemoryBlockKind.FINDER)
    add(5, 0, 2, 2, MemoryBlockKind.FINDER)
    add(2, 2, 2, 2, MemoryBlockKind.CORE_TOP)
    add(2, 4, 2, 2, MemoryBlockKind.CORE_BOT)
    for (y in 0 until 7) {
        for (x in 0 until 7) {
            if (!occ[y][x]) {
                val kind = if ((x + y) % 2 == 0) MemoryBlockKind.CHIP_NOTCH else MemoryBlockKind.CHIP_FRAME
                add(x, y, 1, 1, kind)
            }
        }
    }
    out
}

/** 6×6 与 4×4 几何碎片矩阵 4 帧形态表（1:1 对应 `t2` 与 `l2`）。 */
private val SHARD_FRAMES_6: Array<Array<IntArray>> = arrayOf(
    arrayOf(
        intArrayOf(1, 3, 0, 2, 1, 4),
        intArrayOf(4, 1, 2, 0, 3, 1),
        intArrayOf(0, 5, 6, 1, 4, 0),
        intArrayOf(2, 1, 1, 6, 0, 3),
        intArrayOf(1, 0, 4, 3, 1, 2),
        intArrayOf(5, 2, 0, 1, 5, 1)
    ),
    arrayOf(
        intArrayOf(3, 1, 4, 0, 6, 2),
        intArrayOf(0, 6, 1, 3, 2, 0),
        intArrayOf(1, 2, 5, 4, 1, 3),
        intArrayOf(4, 0, 3, 1, 5, 1),
        intArrayOf(6, 1, 0, 2, 4, 0),
        intArrayOf(2, 4, 1, 5, 0, 6)
    ),
    arrayOf(
        intArrayOf(0, 1, 2, 3, 1, 0),
        intArrayOf(1, 5, 0, 0, 4, 1),
        intArrayOf(2, 0, 6, 6, 0, 3),
        intArrayOf(5, 0, 6, 6, 0, 4),
        intArrayOf(1, 3, 0, 0, 2, 1),
        intArrayOf(0, 1, 5, 4, 1, 0)
    ),
    arrayOf(
        intArrayOf(4, 0, 1, 6, 2, 1),
        intArrayOf(1, 3, 4, 0, 1, 5),
        intArrayOf(0, 2, 1, 3, 0, 4),
        intArrayOf(3, 1, 0, 5, 2, 1),
        intArrayOf(5, 6, 2, 1, 3, 0),
        intArrayOf(1, 4, 3, 0, 6, 2)
    )
)

private val SHARD_FRAMES_4: Array<Array<IntArray>> = arrayOf(
    arrayOf(
        intArrayOf(1, 3, 2, 1),
        intArrayOf(4, 0, 0, 5),
        intArrayOf(3, 0, 0, 2),
        intArrayOf(1, 5, 4, 1)
    ),
    arrayOf(
        intArrayOf(3, 1, 4, 0),
        intArrayOf(1, 6, 2, 3),
        intArrayOf(5, 4, 6, 1),
        intArrayOf(0, 2, 1, 5)
    ),
    arrayOf(
        intArrayOf(0, 2, 3, 0),
        intArrayOf(2, 1, 1, 3),
        intArrayOf(5, 1, 1, 4),
        intArrayOf(0, 5, 4, 0)
    ),
    arrayOf(
        intArrayOf(1, 0, 3, 4),
        intArrayOf(2, 5, 1, 0),
        intArrayOf(0, 1, 3, 5),
        intArrayOf(4, 2, 0, 1)
    )
)

/** 移动端粗栅格微点阵几何表（1:1 对应 `y2`, `g2`, `Jp`, `N2`）。 */
private val MICRO_3X3_RING = arrayOf(
    0 to 0, 1 to 0, 2 to 0, 2 to 1,
    2 to 2, 1 to 2, 0 to 2, 0 to 1
)

private data class OrbitQuad(val c: Int, val r: Int, val orient: Int)
private val ORBIT_4_QUADS = arrayOf(
    OrbitQuad(0, 0, 3),
    OrbitQuad(1, 0, 0),
    OrbitQuad(1, 1, 1),
    OrbitQuad(0, 1, 2)
)

private val EQUALIZER_FRAMES: Array<IntArray> = arrayOf(
    intArrayOf(2, 4, 3, 1, 2),
    intArrayOf(3, 3, 4, 2, 1),
    intArrayOf(4, 2, 3, 4, 2),
    intArrayOf(2, 1, 2, 3, 4),
    intArrayOf(1, 3, 4, 2, 3),
    intArrayOf(2, 4, 2, 1, 3)
)

private val PULL_RING_COORDS: Array<Pair<Float, Float>> = arrayOf(
    12f to 1f,
    20f to 4f,
    23f to 12f,
    20f to 20f,
    12f to 23f,
    4f to 20f,
    1f to 12f,
    4f to 4f
)

/** 解析点阵色板：严格遵循原版 `a2()` 在暗底 CRT 视口下将黑墨主色自动提升为酸性伏特的规则。 */
@Composable
fun resolveDotMatrixPalette(
    tone: DotMatrixTone,
    onDarkViewport: Boolean = true,
    customColor: Color? = null
): DotMatrixPalette {
    val c = BkTheme.colors
    if (customColor != null) {
        return DotMatrixPalette(
            primary = customColor,
            secondary = Color(0xFF1366FF),
            flash = Color.White,
            ghost = Color(0x38B4CDFF)
        )
    }
    val accentPrimary = if (onDarkViewport) c.crtAccent else c.accent
    val accentSecondary = c.accentSecondary
    val ghost = if (onDarkViewport) Color(0x30FFFFFF) else c.borderStrong.copy(alpha = 0.32f)

    return when (tone) {
        DotMatrixTone.PRIMARY -> DotMatrixPalette(accentPrimary, accentSecondary, Color.White, ghost)
        DotMatrixTone.SECONDARY -> DotMatrixPalette(accentSecondary, accentPrimary, Color(0xFFE8F4FF), ghost)
        DotMatrixTone.COBALT -> DotMatrixPalette(Color(0xFF146EFF), Color(0xFF00E8FF), Color(0xFFDFF2FF), ghost)
        DotMatrixTone.EMERALD -> DotMatrixPalette(Color(0xFF36FF5C), Color(0xFF00D4B8), Color(0xFFE4FFEA), ghost)
        DotMatrixTone.VOLT -> DotMatrixPalette(Color(0xFFC8FE0E), Color(0xFF146EFF), Color.White, ghost)
        DotMatrixTone.SUCCESS -> DotMatrixPalette(c.ok, Color(0xFF00E0C6), Color.White, ghost)
        DotMatrixTone.WARNING -> DotMatrixPalette(c.warn, Color(0xFFFF3324), Color.White, ghost)
        DotMatrixTone.DANGER -> DotMatrixPalette(c.danger, Color(0xFF1032D6), Color(0xFFFFE8EA), ghost)
        DotMatrixTone.NEUTRAL -> DotMatrixPalette(
            if (onDarkViewport) Color(0xFFF4F6F0) else c.textPrimary,
            accentPrimary,
            Color.White,
            ghost
        )
    }
}

/* ============================================================================
 * 1. FULL CRT DOT-MATRIX ENGINE (1:1 `Re`)
 * ============================================================================ */

@Composable
fun MarathonDotMatrix(
    variant: DotMatrixVariant = DotMatrixVariant.MEMORY,
    modifier: Modifier = Modifier,
    size: Dp = 86.dp,
    width: Dp? = null,
    height: Dp? = null,
    tone: DotMatrixTone = DotMatrixTone.PRIMARY,
    customColor: Color? = null,
    shape: DotMatrixShape = DotMatrixShape.TRIANGLE,
    speed: Float = 1f,
    density: DotMatrixDensity = DotMatrixDensity.MEDIUM,
    progress: Float? = null,
    paused: Boolean = false,
    crt: Boolean = true,
    onDarkViewport: Boolean = true
) {
    val targetWidth = width ?: when (variant) {
        DotMatrixVariant.PULSE_BAR -> size * 2.6f
        DotMatrixVariant.COLUMN -> size * 1.4f
        else -> size
    }
    val targetHeight = height ?: when (variant) {
        DotMatrixVariant.PULSE_BAR -> size * 0.46f
        else -> size
    }

    val palette = resolveDotMatrixPalette(tone, onDarkViewport = onDarkViewport, customColor = customColor)
    val lifecycleOwner = LocalLifecycleOwner.current
    var elapsed by remember { mutableFloatStateOf(0f) }
    val reusablePath = remember { Path() }
    val glowScratch = remember { PhosphorGlowScratch() }

    LaunchedEffect(paused, speed, lifecycleOwner) {
        if (paused) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var lastNanos = -1L
            while (true) {
                withFrameNanos { frameNanos ->
                    if (lastNanos >= 0L) {
                        val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                        elapsed += dt * speed.coerceAtLeast(0.05f)
                    }
                    lastNanos = frameNanos
                }
            }
        }
    }

    Canvas(
        modifier = modifier.size(width = targetWidth, height = targetHeight)
    ) {
        val w = this.size.width
        val h = this.size.height
        if (w <= 1f || h <= 1f) return@Canvas
        val t = elapsed

        when (variant) {
            DotMatrixVariant.MEMORY -> drawMemoryMatrix(w, h, t, palette, progress, onDarkViewport, glowScratch)
            DotMatrixVariant.BOOT_MESH -> drawBootMesh(w, h, t, palette, density, shape, progress, reusablePath, glowScratch)
            DotMatrixVariant.DITHER_RING -> drawDitherRing(w, h, t, palette, density, progress, glowScratch)
            DotMatrixVariant.SHARD -> drawShardMatrix(w, h, t, palette, progress, reusablePath, glowScratch)
            DotMatrixVariant.NOTCHED -> drawNotchedField(w, h, t, palette, density, progress, reusablePath, glowScratch)
            DotMatrixVariant.COLUMN -> drawOrbitalColumns(w, h, t, palette, density, progress, glowScratch)
            DotMatrixVariant.PULSE_BAR -> drawPulseBar(w, h, t, palette, density, shape, progress, reusablePath, glowScratch)
            DotMatrixVariant.CHECK_DISC -> drawCheckDisc(w, h, t, palette, reusablePath)
        }

        if (crt && min(w, h) >= 44f && variant != DotMatrixVariant.SHARD) {
            val scanAlpha = if (variant == DotMatrixVariant.MEMORY) 0.16f else 0.20f
            drawCrtScanlines(w, h, scanAlpha, onDarkViewport)
        }
    }
}

/**
 * 零分配单通道 GPU CRT 磷光辉光缓存：
 * 将单帧内所有高亮像素合并进复用 Android Path，每帧仅发起 1 次原生 BlurMaskFilter 光晕绘制，
 * 1:1 复刻 HTML5 Canvas `shadowColor` + `shadowBlur` 荧光漫射，同时保持 60/120fps 零卡顿。
 */
private class PhosphorGlowScratch {
    val primaryPath = AndroidPath()
    val secondaryPath = AndroidPath()
    val strokePath = AndroidPath()
    val rectF = AndroidRectF()
    val fillPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.FILL
    }
    val strokePaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.STROKE
        strokeCap = AndroidPaint.Cap.BUTT
    }
    private var lastFillBlur = -1f
    private var lastStrokeBlur = -1f

    fun flushFill(drawScope: DrawScope, path: AndroidPath, color: Color, alpha: Float, blurPx: Float) {
        if (path.isEmpty || blurPx < 0.8f || alpha <= 0.01f) return
        val clampedBlur = blurPx.coerceIn(1f, 28f)
        if (abs(clampedBlur - lastFillBlur) > 0.4f) {
            fillPaint.maskFilter = BlurMaskFilter(clampedBlur, BlurMaskFilter.Blur.NORMAL)
            lastFillBlur = clampedBlur
        }
        fillPaint.color = color.copy(alpha = alpha.coerceIn(0f, 1f)).toArgb()
        drawScope.drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawPath(path, fillPaint)
        }
    }

    fun flushStroke(drawScope: DrawScope, path: AndroidPath, color: Color, alpha: Float, strokeWidth: Float, blurPx: Float) {
        if (path.isEmpty || blurPx < 0.8f || alpha <= 0.01f) return
        val clampedBlur = blurPx.coerceIn(1f, 24f)
        if (abs(clampedBlur - lastStrokeBlur) > 0.4f) {
            strokePaint.maskFilter = BlurMaskFilter(clampedBlur, BlurMaskFilter.Blur.NORMAL)
            lastStrokeBlur = clampedBlur
        }
        strokePaint.strokeWidth = strokeWidth
        strokePaint.color = color.copy(alpha = alpha.coerceIn(0f, 1f)).toArgb()
        drawScope.drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawPath(path, strokePaint)
        }
    }

    fun addShardToPath(target: AndroidPath, x: Float, y: Float, s: Float, code: Int) {
        when (code) {
            1 -> target.addRect(x, y, x + s, y + s, AndroidPath.Direction.CW)
            2 -> { target.moveTo(x, y); target.lineTo(x + s, y); target.lineTo(x, y + s); target.close() }
            3 -> { target.moveTo(x, y); target.lineTo(x + s, y); target.lineTo(x + s, y + s); target.close() }
            4 -> { target.moveTo(x + s, y); target.lineTo(x + s, y + s); target.lineTo(x, y + s); target.close() }
            5 -> { target.moveTo(x, y); target.lineTo(x + s, y + s); target.lineTo(x, y + s); target.close() }
            6 -> {
                val half = s * 0.5f
                target.addRect(x, y, x + half, y + half, AndroidPath.Direction.CW)
                target.addRect(x + half, y + half, x + s, y + s, AndroidPath.Direction.CW)
            }
        }
    }
}

/* ---- 几何图元绘制（1:1 对应 `Ds` & `fn`） ---- */

private fun DrawScope.drawShardTile(
    x: Float,
    y: Float,
    s: Float,
    code: Int,
    color: Color,
    alpha: Float,
    path: Path
) {
    if (code == 0 || s <= 0.4f || alpha <= 0.01f) return
    val c = color.copy(alpha = alpha.coerceIn(0f, 1f))
    when (code) {
        1 -> drawRect(c, Offset(x, y), Size(s, s))
        2 -> {
            path.reset()
            path.moveTo(x, y)
            path.lineTo(x + s, y)
            path.lineTo(x, y + s)
            path.close()
            drawPath(path, c)
        }
        3 -> {
            path.reset()
            path.moveTo(x, y)
            path.lineTo(x + s, y)
            path.lineTo(x + s, y + s)
            path.close()
            drawPath(path, c)
        }
        4 -> {
            path.reset()
            path.moveTo(x + s, y)
            path.lineTo(x + s, y + s)
            path.lineTo(x, y + s)
            path.close()
            drawPath(path, c)
        }
        5 -> {
            path.reset()
            path.moveTo(x, y)
            path.lineTo(x + s, y + s)
            path.lineTo(x, y + s)
            path.close()
            drawPath(path, c)
        }
        6 -> {
            val half = s * 0.5f
            drawRect(c, Offset(x, y), Size(half, half))
            drawRect(c, Offset(x + half, y + half), Size(half, half))
        }
    }
}

private fun DrawScope.drawDotShape(
    cx: Float,
    cy: Float,
    s: Float,
    shape: DotMatrixShape,
    orient: Int,
    color: Color,
    alpha: Float,
    path: Path
) {
    if (s <= 0.4f || alpha <= 0.01f) return
    val x = cx - s * 0.5f
    val y = cy - s * 0.5f
    val c = color.copy(alpha = alpha.coerceIn(0f, 1f))
    when (shape) {
        DotMatrixShape.TRIANGLE -> drawShardTile(x, y, s, 2 + (orient and 3), color, alpha, path)
        DotMatrixShape.NOTCHED -> {
            val cut = s * 0.24f
            path.reset()
            path.moveTo(x + cut, y)
            path.lineTo(x + s - cut, y)
            path.lineTo(x + s, y + cut)
            path.lineTo(x + s, y + s - cut)
            path.lineTo(x + s - cut, y + s)
            path.lineTo(x + cut, y + s)
            path.lineTo(x, y + s - cut)
            path.lineTo(x, y + cut)
            path.close()
            drawPath(path, c)
        }
        DotMatrixShape.PLUS -> {
            val bar = max(1.2f, s * 0.32f)
            drawRect(c, Offset(cx - s * 0.5f, cy - bar * 0.5f), Size(s, bar))
            drawRect(c, Offset(cx - bar * 0.5f, cy - s * 0.5f), Size(bar, s))
        }
        DotMatrixShape.DOT -> drawCircle(c, radius = s * 0.48f, center = Offset(cx, cy))
        DotMatrixShape.SQUARE -> drawRect(c, Offset(x, y), Size(s, s))
    }
}

private fun DrawScope.drawCrtScanlines(w: Float, h: Float, alpha: Float, onDarkViewport: Boolean) {
    if (h < 34f || alpha <= 0f) return
    val step = max(2.5f, 1.dp.toPx() * 3f)
    val lineH = max(1f, 1.dp.toPx())
    val scanColor = if (onDarkViewport) Color.Black.copy(alpha = alpha) else Color.Black.copy(alpha = alpha * 0.35f)
    var y = 0f
    while (y < h) {
        drawRect(scanColor, Offset(0f, y), Size(w, lineH))
        y += step
    }
}

/* ---- Variant 1: MEMORY — 7×7 3D 挤出记忆矩阵（1:1 `Zp`） ---- */

private fun DrawScope.drawMemoryMatrix(
    w: Float,
    h: Float,
    time: Float,
    pal: DotMatrixPalette,
    progress: Float?,
    onDarkViewport: Boolean,
    glow: PhosphorGlowScratch
) {
    val cutColor = if (onDarkViewport) Color.Black else Color(0xFFF3F4F0)
    val pad = max(4f, min(w, h) * 0.055f)
    val box = min(w, h) - pad * 2f
    val ox = (w - box) * 0.5f
    val oy = (h - box) * 0.5f
    val cell = box / 7f
    val gap = max(2f, cell * 0.14f)
    val extrude = max(1.5f, cell * 0.13f)
    val stepped = floor(time * 18f) / 18f

    var wave = 0f
    var dissolve = 0f
    var pulse = 0f
    if (progress != null) {
        val p = (progress / 100f).coerceIn(0f, 1f)
        wave = p * 1.18f
        if (progress >= 100f) {
            pulse = 0.5f + 0.5f * sin(time * 7f)
        }
    } else {
        val cycle = (stepped * 0.36f) % 1f
        when {
            cycle < 0.62f -> wave = (cycle / 0.62f) * 1.18f
            cycle < 0.85f -> {
                wave = 1.25f
                pulse = if ((floor(time * 8f).toInt() % 2) == 0) 1f else 0.4f
            }
            else -> {
                wave = 1.25f
                dissolve = (cycle - 0.85f) / 0.15f
            }
        }
    }

    val strokeW = max(1f, box * 0.008f)
    val wireStroke = Stroke(width = strokeW)

    // Pass 1: 收集本帧所有高亮芯片与跃迁芯片的辉光轮廓，单次 GPU BlurMaskFilter 渲染真实 CRT 磷光漫射
    if (onDarkViewport) {
        glow.primaryPath.reset()
        glow.secondaryPath.reset()
        for (blk in MEMORY_BLOCKS) {
            val bx = ox + blk.x * cell + gap * 0.5f
            val by = oy + blk.y * cell + gap * 0.5f
            val bw = blk.w * cell - gap
            val bh = blk.h * cell - gap
            val bayer = BAYER_4X4[blk.y and 3][blk.x and 3]
            val dissolved = dissolve > 0f && dissolve > bayer * 0.92f
            if (dissolved) continue
            val delta = wave - blk.order
            when {
                delta > 0.10f -> glow.primaryPath.addRect(bx, by, bx + bw, by + bh, AndroidPath.Direction.CW)
                delta > -0.14f -> {
                    val jitter = if ((floor(time * 24f).toInt() + blk.hash) % 3 == 0) {
                        if (blk.hash % 2 == 0) 2.5f else -2.5f
                    } else 0f
                    glow.secondaryPath.addRect(bx + jitter, by, bx + jitter + bw, by + bh, AndroidPath.Direction.CW)
                }
            }
        }
        val primaryBlur = min(11.dp.toPx(), box * 0.055f)
        glow.flushFill(this, glow.primaryPath, pal.primary, 0.78f, primaryBlur)
        glow.flushFill(this, glow.secondaryPath, pal.secondary, 0.86f, 8.dp.toPx())
    }

    for (blk in MEMORY_BLOCKS) {
        val bx = ox + blk.x * cell + gap * 0.5f
        val by = oy + blk.y * cell + gap * 0.5f
        val bw = blk.w * cell - gap
        val bh = blk.h * cell - gap
        val bayer = BAYER_4X4[blk.y and 3][blk.x and 3]
        val dissolved = dissolve > 0f && dissolve > bayer * 0.92f
        val delta = wave - blk.order

        // 3D 挤出后框 + 斜边连线 + 前框 + 内框
        drawRect(
            color = pal.primary.copy(alpha = if (dissolved) 0.12f else 0.28f),
            topLeft = Offset(bx + extrude, by + extrude),
            size = Size(bw, bh),
            style = wireStroke
        )
        if (bw > 10f) {
            val lineCol = pal.primary.copy(alpha = if (dissolved) 0.12f else 0.28f)
            drawLine(lineCol, Offset(bx + bw, by), Offset(bx + bw + extrude, by + extrude), strokeW)
            drawLine(lineCol, Offset(bx, by + bh), Offset(bx + extrude, by + bh + extrude), strokeW)
        }
        drawRect(
            color = pal.primary.copy(alpha = if (dissolved) 0.18f else 0.42f),
            topLeft = Offset(bx, by),
            size = Size(bw, bh),
            style = wireStroke
        )
        if (bw > 10f) {
            val inset = bw * 0.2f
            drawRect(
                color = pal.primary.copy(alpha = if (dissolved) 0.08f else 0.22f),
                topLeft = Offset(bx + inset, by + inset),
                size = Size(bw - inset * 2f, bh - inset * 2f),
                style = wireStroke
            )
        }

        if (!dissolved) {
            when {
                delta > 0.10f -> {
                    val fillCol = pal.primary.copy(alpha = (0.92f + pulse * 0.08f).coerceIn(0f, 1f))
                    when (blk.kind) {
                        MemoryBlockKind.FINDER -> {
                            drawRect(fillCol, Offset(bx, by), Size(bw, bh))
                            val hole = bw * 0.44f
                            val hx = bx + (bw - hole) * 0.5f
                            val hy = by + (bh - hole) * 0.5f
                            drawRect(cutColor, Offset(hx, hy), Size(hole, hole))
                            drawRect(pal.primary.copy(alpha = 0.55f), Offset(hx, hy), Size(hole, hole), style = wireStroke)
                            drawRect(
                                pal.secondary.copy(alpha = 0.28f),
                                Offset(bx, by),
                                Size(bw, max(1.5f, bh * 0.09f))
                            )
                        }
                        MemoryBlockKind.CORE_TOP, MemoryBlockKind.CORE_BOT -> {
                            drawRect(fillCol, Offset(bx, by), Size(bw, bh))
                            val slotH = max(1.8f, bh * 0.09f)
                            drawRect(cutColor, Offset(bx + bw * 0.12f, by + bh - slotH * 2.2f), Size(bw * 0.76f, slotH))
                            drawRect(cutColor, Offset(bx + bw * 0.46f, by + bh - slotH * 1.1f), Size(bw * 0.08f, slotH * 1.1f))
                            val stripeStep = max(3f, bw * 0.14f)
                            var sx = bx + 2f
                            while (sx < bx + bw - 2f) {
                                drawRect(pal.flash.copy(alpha = 0.24f), Offset(sx, by + 1f), Size(1.2f, bh - 2f))
                                sx += stripeStep
                            }
                        }
                        MemoryBlockKind.CHIP_NOTCH -> {
                            drawRect(fillCol, Offset(bx, by), Size(bw, bh))
                            if (bw > 9f) {
                                val nw = bw * 0.46f
                                val nh = bh * 0.34f
                                drawRect(cutColor, Offset(bx + (bw - nw) * 0.5f, by + bh * 0.18f), Size(nw, nh))
                                drawRect(cutColor, Offset(bx + bw * 0.2f, by + bh * 0.76f), Size(bw * 0.6f, max(1.2f, bh * 0.1f)))
                            }
                        }
                        MemoryBlockKind.CHIP_FRAME -> {
                            drawRect(fillCol, Offset(bx, by), Size(bw, bh))
                            if (bw > 10f) {
                                val hole = bw * 0.34f
                                drawRect(cutColor, Offset(bx + (bw - hole) * 0.5f, by + (bh - hole) * 0.5f), Size(hole, hole))
                            }
                        }
                    }
                }
                delta > -0.14f -> {
                    val ratio = ((delta + 0.14f) / 0.24f).coerceIn(0f, 1f)
                    val jitter = if ((floor(time * 24f).toInt() + blk.hash) % 3 == 0) {
                        if (blk.hash % 2 == 0) 2.5f else -2.5f
                    } else 0f
                    val col = (if (ratio > 0.65f) pal.flash else pal.secondary).copy(alpha = 0.60f + ratio * 0.40f)
                    drawRect(col, Offset(bx + jitter, by), Size(bw, bh))
                    drawRect(cutColor, Offset(bx + jitter, by + bh * 0.42f), Size(bw, max(1.5f, bh * 0.16f)))
                }
                else -> {
                    if ((floor(time * 10f).toInt() + blk.hash) % 19 == 0) {
                        drawRect(
                            pal.primary.copy(alpha = 0.42f),
                            Offset(bx + bw * 0.22f, by + bh * 0.22f),
                            Size(bw * 0.56f, bh * 0.56f)
                        )
                    }
                }
            }
        }
    }
}

/* ---- Variant 2: BOOT_MESH — 20Hz 步进启动波场 + 水平裂帧干扰（1:1 `i2`） ---- */

private fun DrawScope.drawBootMesh(
    w: Float,
    h: Float,
    time: Float,
    pal: DotMatrixPalette,
    density: DotMatrixDensity,
    shape: DotMatrixShape,
    progress: Float?,
    path: Path,
    glow: PhosphorGlowScratch
) {
    val cols = when (density) {
        DotMatrixDensity.LOW -> 14
        DotMatrixDensity.MEDIUM -> 22
        DotMatrixDensity.HIGH -> 28
    }
    val rows = max(8, ((h / w) * cols).roundToInt())
    val cw = w / cols
    val ch = h / rows
    val base = min(cw, ch) * 0.92f
    val stepped = floor(time * 20f) / 20f
    val tearRow = ((floor(stepped * 6f).toInt() * 7) % rows + rows) % rows
    val hasTear = (floor(stepped * 12f).toInt() % 9) == 0
    val sizeScales = floatArrayOf(0.34f, 0.62f, 0.84f, 0.98f)
    val alphas = floatArrayOf(0.38f, 0.66f, 0.88f, 1.0f)

    // 先收集高能量梯队（tier >= 2）三角光点，单次 GPU 磷光漫射（1:1 `shadowBlur = 7`）
    glow.primaryPath.reset()
    for (r in 0 until rows) {
        val ny = r.toFloat() / max(1, rows - 1)
        val tearOffset = if (hasTear && abs(r - tearRow) <= 1) cw * 0.75f else 0f
        for (c in 0 until cols) {
            val nx = c.toFloat() / max(1, cols - 1)
            val cx = (c + 0.5f) * cw + tearOffset
            val cy = (r + 0.5f) * ch
            val dx = (nx - 0.5f) * 2f
            val dy = (ny - 0.46f) * 2f
            val dist = hypot(dx * (0.76f + ny * 0.42f), dy * 0.86f)
            val env = max(0f, 1f - dist * 0.86f)
            val wave = 0.5f + 0.5f * sin(ny * 7.8f - stepped * 3.8f + cos(nx * 5f + stepped * 1.9f))
            val bayer = BAYER_4X4[r and 3][c and 3]
            var energy = env * (0.52f + wave * 0.72f)
            if (r <= 1 && sin(nx * 16f + stepped * 4.5f) > -0.25f) {
                energy = max(energy, 0.58f + if (r == 1) 0.14f else 0f)
            }
            if (progress != null) {
                val p = (progress / 100f).coerceIn(0f, 1f)
                val mask = if (ny <= p) 1f else max(0f, 1f - (ny - p) * 7f)
                energy *= mask
                if (abs(ny - p) < 0.06f && p > 0f && p < 1f) {
                    energy = max(energy, 0.95f * env)
                }
            }
            if (energy > bayer * 0.62f + 0.14f && energy > 0.58f) {
                val tier = if (energy > 0.82f) 3 else 2
                val sz = base * sizeScales[tier]
                glow.primaryPath.addRect(cx - sz * 0.5f, cy - sz * 0.5f, cx + sz * 0.5f, cy + sz * 0.5f, AndroidPath.Direction.CW)
            }
        }
    }
    glow.flushFill(this, glow.primaryPath, pal.primary, 0.82f, 7.dp.toPx())

    for (r in 0 until rows) {
        val ny = r.toFloat() / max(1, rows - 1)
        val tearOffset = if (hasTear && abs(r - tearRow) <= 1) cw * 0.75f else 0f
        for (c in 0 until cols) {
            val nx = c.toFloat() / max(1, cols - 1)
            val cx = (c + 0.5f) * cw + tearOffset
            val cy = (r + 0.5f) * ch
            val dx = (nx - 0.5f) * 2f
            val dy = (ny - 0.46f) * 2f
            val dist = hypot(dx * (0.76f + ny * 0.42f), dy * 0.86f)
            val env = max(0f, 1f - dist * 0.86f)
            val wave = 0.5f + 0.5f * sin(ny * 7.8f - stepped * 3.8f + cos(nx * 5f + stepped * 1.9f))
            val bayer = BAYER_4X4[r and 3][c and 3]
            var energy = env * (0.52f + wave * 0.72f)

            if (r <= 1 && sin(nx * 16f + stepped * 4.5f) > -0.25f) {
                energy = max(energy, 0.58f + if (r == 1) 0.14f else 0f)
            }
            if (progress != null) {
                val p = (progress / 100f).coerceIn(0f, 1f)
                val mask = if (ny <= p) 1f else max(0f, 1f - (ny - p) * 7f)
                energy *= mask
                if (abs(ny - p) < 0.06f && p > 0f && p < 1f) {
                    energy = max(energy, 0.95f * env)
                }
            }
            if (energy > bayer * 0.62f + 0.14f) {
                val tier = when {
                    energy > 0.82f -> 3
                    energy > 0.58f -> 2
                    energy > 0.36f -> 1
                    else -> 0
                }
                val col = when (tier) {
                    3 -> pal.flash
                    2 -> pal.primary
                    else -> pal.secondary
                }
                val orient = if (shape == DotMatrixShape.TRIANGLE) 1 else (r + c) and 3
                drawDotShape(cx, cy, base * sizeScales[tier], shape, orient, col, alphas[tier], path)
            } else if (env > 0.06f) {
                drawRect(pal.primary.copy(alpha = 0.22f), Offset(cx - 0.8f, cy - 0.8f), Size(1.6f, 1.6f))
            }
        }
    }
}

/* ---- Variant 3: DITHER_RING — 14Hz 旋转 Bayer 抖动轨道环（1:1 `u2`） ---- */

private fun DrawScope.drawDitherRing(
    w: Float,
    h: Float,
    time: Float,
    pal: DotMatrixPalette,
    density: DotMatrixDensity,
    progress: Float?,
    glow: PhosphorGlowScratch
) {
    val cx = w * 0.5f
    val cy = h * 0.5f
    val dim = min(w, h)
    val outerR = dim * 0.455f
    val bandOuter = dim * 0.295f
    val bandInner = dim * 0.205f

    // 背景微点阵栅格
    val gridStep = max(12f, (dim * 0.12f).roundToInt().toFloat())
    val bgDot = pal.ghost.copy(alpha = 0.24f)
    var gy = gridStep * 0.5f
    while (gy < h) {
        var gx = gridStep * 0.5f
        while (gx < w) {
            drawRect(bgDot, Offset(gx, gy), Size(1.6f, 1.6f))
            gx += gridStep
        }
        gy += gridStep
    }

    // 旋转外轨道弧 + 磷光外晕（1:1 `shadowBlur = 6`）+ 内细环
    val startDeg = if (progress != null) -90f else ((time * 1.45f) * 180f / PI.toFloat()) - 90f
    val sweepDeg = if (progress != null) (progress.coerceIn(0f, 100f) / 100f) * 360f else 273.6f
    val outerStroke = max(1.6f, dim * 0.014f)
    glow.strokePath.reset()
    glow.rectF.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
    glow.strokePath.addArc(glow.rectF, startDeg, sweepDeg)
    glow.flushStroke(this, glow.strokePath, pal.primary, 0.82f, outerStroke * 1.6f, 6.dp.toPx())
    drawArc(
        color = pal.primary.copy(alpha = 0.96f),
        startAngle = startDeg,
        sweepAngle = sweepDeg,
        useCenter = false,
        topLeft = Offset(cx - outerR, cy - outerR),
        size = Size(outerR * 2f, outerR * 2f),
        style = Stroke(width = outerStroke, cap = StrokeCap.Butt)
    )
    val innerR = max(2f, bandInner - 1.5f)
    drawCircle(
        color = pal.primary.copy(alpha = 0.48f),
        radius = innerR,
        center = Offset(cx, cy),
        style = Stroke(width = max(1f, dim * 0.01f))
    )

    // 旋转量化 Bayer 抖动四象限环带 + 单次 GPU 磷光漫射（1:1 `shadowBlur = 7`）
    val gridN = when (density) {
        DotMatrixDensity.LOW -> 26
        DotMatrixDensity.MEDIUM -> 34
        DotMatrixDensity.HIGH -> 42
    }
    val cell = (bandOuter * 2.2f) / gridN
    val startX = cx - bandOuter * 1.1f
    val startY = cy - bandOuter * 1.1f
    val tick = floor(time * 14f).toInt()
    val rot = tick * 0.14f
    val cosR = cos(-rot)
    val sinR = sin(-rot)
    val twoPi = (PI * 2.0).toFloat()
    val halfPi = (PI * 0.5).toFloat()

    glow.primaryPath.reset()
    for (r in 0 until gridN) {
        for (c in 0 until gridN) {
            val px = startX + (c + 0.5f) * cell
            val py = startY + (r + 0.5f) * cell
            val dx = px - cx
            val dy = py - cy
            val dist = hypot(dx, dy)
            if (dist < bandInner || dist > bandOuter) continue
            val angle = atan2(dy, dx)
            val normProgress = ((angle + PI.toFloat() * 2.5f) % twoPi) / twoPi
            if (progress != null && normProgress > progress / 100f) continue
            val phaseAngle = ((angle - time * 0.9f) % twoPi + twoPi) % twoPi
            if ((phaseAngle % halfPi) < 0.13f) continue
            val rx = floor((dx * cosR - dy * sinR) / (cell * 1.15f) + 100f).toInt()
            val ry = floor((dx * sinR + dy * cosR) / (cell * 1.15f) + 100f).toInt()
            val bayer = BAYER_4X4[abs(ry) and 3][abs(rx) and 3]
            val valWave = 0.55f + 0.45f * sin(phaseAngle * 3f + (dist / bandOuter) * 6f - tick * 0.35f)
            if (valWave > bayer * 0.95f) {
                glow.primaryPath.addRect(px - cell * 0.48f, py - cell * 0.48f, px + cell * 0.48f, py + cell * 0.48f, AndroidPath.Direction.CW)
            }
        }
    }
    glow.flushFill(this, glow.primaryPath, pal.primary, 0.84f, 7.dp.toPx())

    for (r in 0 until gridN) {
        for (c in 0 until gridN) {
            val px = startX + (c + 0.5f) * cell
            val py = startY + (r + 0.5f) * cell
            val dx = px - cx
            val dy = py - cy
            val dist = hypot(dx, dy)
            if (dist < bandInner || dist > bandOuter) continue

            val angle = atan2(dy, dx)
            val normProgress = ((angle + PI.toFloat() * 2.5f) % twoPi) / twoPi
            if (progress != null && normProgress > progress / 100f) {
                drawRect(
                    pal.primary.copy(alpha = 0.14f),
                    Offset(px - cell * 0.42f, py - cell * 0.42f),
                    Size(cell * 0.84f, cell * 0.84f)
                )
                continue
            }

            val phaseAngle = ((angle - time * 0.9f) % twoPi + twoPi) % twoPi
            if ((phaseAngle % halfPi) < 0.13f) continue

            val rx = floor((dx * cosR - dy * sinR) / (cell * 1.15f) + 100f).toInt()
            val ry = floor((dx * sinR + dy * cosR) / (cell * 1.15f) + 100f).toInt()
            val bayer = BAYER_4X4[abs(ry) and 3][abs(rx) and 3]
            val valWave = 0.55f + 0.45f * sin(phaseAngle * 3f + (dist / bandOuter) * 6f - tick * 0.35f)
            if (valWave > bayer * 0.95f) {
                val hot = valWave > 0.90f
                drawRect(
                    color = (if (hot) pal.flash else pal.primary).copy(alpha = if (hot) 1f else 0.94f),
                    topLeft = Offset(px - cell * 0.48f, py - cell * 0.48f),
                    size = Size(cell * 0.96f, cell * 0.96f)
                )
            }
        }
    }

    // 底部 4 枚脉冲跳动刻度柱
    val barY = cy + bandOuter + dim * 0.08f
    val barW = max(2.2f, dim * 0.03f)
    val barSpacing = max(4.2f, dim * 0.052f)
    for (i in 0 until 4) {
        val active = ((tick + i) and 3) == 0
        drawRect(
            color = pal.primary.copy(alpha = if (active) 0.95f else 0.25f),
            topLeft = Offset(cx + (i - 1.5f) * barSpacing - barW * 0.5f, barY),
            size = Size(barW, if (active) dim * 0.072f else dim * 0.042f)
        )
    }
}

/* ---- Variant 4: SHARD — 4×4 / 6×6 几何碎片波浪形变（1:1 `o2`） ---- */

private fun DrawScope.drawShardMatrix(
    w: Float,
    h: Float,
    time: Float,
    pal: DotMatrixPalette,
    progress: Float?,
    path: Path,
    glow: PhosphorGlowScratch
) {
    val dim = min(w, h)
    val compact = dim <= 36f
    val n = if (compact) 4 else 6
    val frames = if (compact) SHARD_FRAMES_4 else SHARD_FRAMES_6
    val pad = if (compact) 1f else max(2f, dim * 0.04f)
    val box = dim - pad * 2f
    val ox = (w - box) * 0.5f
    val oy = (h - box) * 0.5f
    val step = box / n
    val gap = if (compact) 0.8f else max(1.4f, step * 0.08f)
    val rawFrame = max(0f, time * 4.2f)
    val idx = floor(rawFrame).toInt()
    val frac = rawFrame - idx
    val cur = frames[idx % frames.size]
    val next = frames[(idx + 1) % frames.size]

    if (!compact) {
        glow.primaryPath.reset()
        glow.secondaryPath.reset()
        for (r in 0 until n) {
            for (c in 0 until n) {
                val x = ox + c * step + gap * 0.5f
                val y = oy + r * step + gap * 0.5f
                val s = step - gap
                if (progress != null) {
                    val cellPos = (r * n + c).toFloat() / (n * n)
                    val p = (progress / 100f).coerceIn(0f, 1f)
                    if (cellPos < p) glow.addShardToPath(glow.primaryPath, x, y, s, cur[r][c].let { if (it == 0) 1 else it })
                    continue
                }
                val diag = ((r + c).toFloat() / (n * 2f)) * 0.55f
                val tile = if (frac >= diag) next[r][c] else cur[r][c]
                if (tile == 6) {
                    glow.addShardToPath(glow.secondaryPath, x, y, s, tile)
                } else if (tile != 0) {
                    glow.addShardToPath(glow.primaryPath, x, y, s, tile)
                }
            }
        }
        glow.flushFill(this, glow.primaryPath, pal.primary, 0.56f, 5.dp.toPx())
        glow.flushFill(this, glow.secondaryPath, pal.secondary, 0.65f, 5.dp.toPx())
    }

    for (r in 0 until n) {
        for (c in 0 until n) {
            val x = ox + c * step + gap * 0.5f
            val y = oy + r * step + gap * 0.5f
            val s = step - gap
            if (progress != null) {
                val cellPos = (r * n + c).toFloat() / (n * n)
                val p = (progress / 100f).coerceIn(0f, 1f)
                when {
                    cellPos < p -> drawShardTile(x, y, s, cur[r][c].let { if (it == 0) 1 else it }, pal.primary, 0.96f, path)
                    cellPos < p + 0.08f && p > 0f -> drawShardTile(x, y, s, 6, pal.flash, 1f, path)
                    else -> drawRect(pal.ghost.copy(alpha = 0.18f), Offset(x, y), Size(s, s), style = Stroke(width = 1f))
                }
                continue
            }
            val diag = ((r + c).toFloat() / (n * 2f)) * 0.55f
            val switched = frac >= diag
            val onEdge = abs(frac - diag) < 0.09f
            val tile = if (switched) next[r][c] else cur[r][c]
            if (tile != 0) {
                val col = when {
                    onEdge -> pal.flash
                    tile == 6 -> pal.secondary
                    else -> pal.primary
                }
                drawShardTile(x, y, s, tile, col, if (onEdge) 1f else 0.96f, path)
            } else {
                drawRect(
                    pal.ghost.copy(alpha = if (compact) 0.16f else 0.14f),
                    Offset(x + s * 0.35f, y + s * 0.35f),
                    Size(s * 0.3f, s * 0.3f)
                )
            }
        }
    }
}

/* ---- Variant 5: NOTCHED — 20Hz 切角八边形波浪点阵（1:1 `s2`） ---- */

private fun DrawScope.drawNotchedField(
    w: Float,
    h: Float,
    time: Float,
    pal: DotMatrixPalette,
    density: DotMatrixDensity,
    progress: Float?,
    path: Path,
    glow: PhosphorGlowScratch
) {
    val cols = when (density) {
        DotMatrixDensity.LOW -> 10
        DotMatrixDensity.MEDIUM -> 14
        DotMatrixDensity.HIGH -> 18
    }
    val rows = max(6, ((h / w) * cols).roundToInt())
    val cw = w / cols
    val ch = h / rows
    val base = min(cw, ch)
    val stepped = floor(time * 20f) / 20f

    // 收集高亮峰顶八边形与紫罗兰锚块，渲染单次 GPU 磷光光晕
    glow.primaryPath.reset()
    glow.secondaryPath.reset()
    for (r in 0 until rows) {
        val ny = r.toFloat() / max(1, rows - 1)
        for (c in 0 until cols) {
            val nx = c.toFloat() / max(1, cols - 1)
            val cx = (c + 0.5f) * cw
            val cy = (r + 0.5f) * ch
            val energy = if (progress != null) {
                val p = progress / 100f
                val diag = nx * 0.72f + (1f - ny) * 0.28f
                ((p - diag + 0.22f) * 2.8f).coerceIn(0f, 1f)
            } else {
                val w1 = 0.5f + 0.5f * sin(((nx * 2.2f - ny * 1.9f) * PI).toFloat() - stepped * 3.1f)
                val w2 = 0.5f + 0.5f * cos((nx + ny) * 6.5f - stepped * 2.2f)
                w1 * 0.7f + w2 * 0.3f
            }
            if ((c + r * 3 + floor(stepped * 2.5f).toInt()) % 17 == 0 && energy > 0.52f) {
                glow.secondaryPath.addRect(cx - base * 0.48f, cy - base * 0.48f, cx + base * 0.48f, cy + base * 0.48f, AndroidPath.Direction.CW)
            } else if (energy > 0.76f) {
                glow.primaryPath.addRect(cx - base * 0.48f, cy - base * 0.48f, cx + base * 0.48f, cy + base * 0.48f, AndroidPath.Direction.CW)
            }
        }
    }
    glow.flushFill(this, glow.primaryPath, pal.primary, 0.58f, 5.5.dp.toPx())
    glow.flushFill(this, glow.secondaryPath, pal.secondary, 0.65f, 5.5.dp.toPx())

    for (r in 0 until rows) {
        val ny = r.toFloat() / max(1, rows - 1)
        for (c in 0 until cols) {
            val nx = c.toFloat() / max(1, cols - 1)
            val cx = (c + 0.5f) * cw
            val cy = (r + 0.5f) * ch
            val energy = if (progress != null) {
                val p = progress / 100f
                val diag = nx * 0.72f + (1f - ny) * 0.28f
                ((p - diag + 0.22f) * 2.8f).coerceIn(0f, 1f)
            } else {
                val w1 = 0.5f + 0.5f * sin(((nx * 2.2f - ny * 1.9f) * PI).toFloat() - stepped * 3.1f)
                val w2 = 0.5f + 0.5f * cos((nx + ny) * 6.5f - stepped * 2.2f)
                w1 * 0.7f + w2 * 0.3f
            }
            val bayer = BAYER_4X4[r and 3][c and 3]
            if ((c + r * 3 + floor(stepped * 2.5f).toInt()) % 17 == 0 && energy > 0.52f) {
                drawRect(
                    pal.secondary.copy(alpha = 0.94f),
                    Offset(cx - base * 0.48f, cy - base * 0.48f),
                    Size(base * 0.96f, base * 0.96f)
                )
            } else if (energy > bayer * 0.55f + 0.22f) {
                val scale = when {
                    energy > 0.78f -> 1.02f
                    energy > 0.55f -> 0.90f
                    else -> 0.68f
                }
                val col = if (energy > 0.91f) pal.flash else pal.primary
                drawDotShape(cx, cy, base * scale, DotMatrixShape.NOTCHED, 0, col, if (energy > 0.85f) 1f else 0.94f, path)
            } else {
                val alpha = if ((c + r) % 2 == 0) 0.16f else 0.05f
                drawRect(
                    pal.ghost.copy(alpha = alpha),
                    Offset(cx - base * 0.22f, cy - base * 0.22f),
                    Size(base * 0.44f, base * 0.44f)
                )
            }
        }
    }
}

/* ---- Variant 6: COLUMN — 16Hz 轨道地平线穹顶 + 卫星追踪 + 纵柱信号（1:1 `c2`） ---- */

private fun DrawScope.drawOrbitalColumns(
    w: Float,
    h: Float,
    time: Float,
    pal: DotMatrixPalette,
    density: DotMatrixDensity,
    progress: Float?,
    glow: PhosphorGlowScratch
) {
    val cols = when (density) {
        DotMatrixDensity.LOW -> 18
        DotMatrixDensity.MEDIUM -> 26
        DotMatrixDensity.HIGH -> 34
    }
    val rows = when (density) {
        DotMatrixDensity.LOW -> 12
        DotMatrixDensity.MEDIUM -> 16
        DotMatrixDensity.HIGH -> 20
    }
    val padX = w * 0.07f
    val padY = h * 0.08f
    val innerW = w - padX * 2f
    val innerH = h - padY * 2f
    val cw = innerW / cols
    val ch = innerH / rows
    val cx = w * 0.5f
    val cy = h * 0.92f
    val domeR = min(innerW * 0.47f, innerH * 0.76f)
    val stepped = floor(time * 16f) / 16f

    // 双轨道弧线
    val orbitStroke = Stroke(width = max(1f, 1.dp.toPx()))
    val arcCol = pal.primary.copy(alpha = 0.28f)
    val r1 = domeR * 1.18f
    val r2 = domeR * 1.38f
    drawArc(arcCol, 190.8f, 158.4f, false, Offset(cx - r1, cy - r1), Size(r1 * 2f, r1 * 2f), style = orbitStroke)
    drawArc(arcCol, 207f, 126f, false, Offset(cx - r2, cy - r2), Size(r2 * 2f, r2 * 2f), style = orbitStroke)

    // 轨道运行卫星 + 磷光光晕 + 目标外圈
    val satAngle = (PI * 1.15 + ((time * 0.45) % 1.0) * PI * 0.7).toFloat()
    val satX = cx + cos(satAngle) * r1
    val satY = cy + sin(satAngle) * r1

    val scanPos = if (progress != null) progress / 100f else (stepped * 0.55f) % 1f
    glow.primaryPath.reset()
    glow.primaryPath.addCircle(satX, satY, max(3f, domeR * 0.08f), AndroidPath.Direction.CW)
    for (c in 0 until cols) {
        val nx = c.toFloat() / max(1, cols - 1)
        val px = padX + (c + 0.5f) * cw
        val normX = (px - cx) / domeR
        if (abs(normX) > 1.04f) continue
        val arch = sqrt(max(0f, 1f - normX * normX * 0.94f))
        val ripple = 0.08f * sin(c * 2.7f + stepped * 5.2f)
        val topY = cy - (arch + ripple) * domeR
        val distScan = abs(nx - scanPos)
        val inScan = if (progress != null) nx <= scanPos else distScan < 0.14f
        for (r in 0 until rows) {
            val py = padY + (r + 0.5f) * ch
            if (py < topY - ch * 1.4f || py > cy) continue
            val above = py < topY
            val depth = ((py - topY) / max(1f, domeR)).coerceIn(0f, 1f)
            val bayer = BAYER_4X4[r and 3][c and 3]
            if (above) {
                if ((c * 13 + r * 7 + floor(stepped * 8f).toInt()) % 9 == 0) {
                    val bw = max(1.6f, cw * 0.44f)
                    val bh = max(2.6f, ch * 0.64f)
                    glow.primaryPath.addRect(px - bw * 0.5f, py - bh * 0.5f, px + bw * 0.5f, py + bh * 0.5f, AndroidPath.Direction.CW)
                }
                continue
            }
            if (depth + 0.28f > bayer * 0.82f) {
                val hot = inScan && (depth > 0.55f || distScan < 0.06f)
                if (hot || depth > 0.62f) {
                    val bw = max(1.8f, cw * 0.52f)
                    val bh = max(2.8f, ch * 0.78f)
                    glow.primaryPath.addRect(px - bw * 0.5f, py - bh * 0.5f, px + bw * 0.5f, py + bh * 0.5f, AndroidPath.Direction.CW)
                }
            }
        }
    }
    glow.flushFill(this, glow.primaryPath, pal.primary, 0.76f, 6.5.dp.toPx())

    drawCircle(pal.primary.copy(alpha = 0.98f), max(2.5f, domeR * 0.065f), Offset(satX, satY))
    drawCircle(pal.primary.copy(alpha = 0.52f), max(6f, domeR * 0.14f), Offset(satX, satY), style = orbitStroke)

    // 3 枚十字星准星
    val starCol = pal.primary.copy(alpha = 0.48f)
    val stars = arrayOf(w * 0.18f to h * 0.20f, w * 0.82f to h * 0.24f, w * 0.34f to h * 0.14f)
    for ((sx, sy) in stars) {
        drawRect(starCol, Offset(sx - 3.5f, sy - 0.6f), Size(7f, 1.2f))
        drawRect(starCol, Offset(sx - 0.6f, sy - 3.5f), Size(1.2f, 7f))
    }

    // 穹顶纵柱信号点阵
    for (c in 0 until cols) {
        val nx = c.toFloat() / max(1, cols - 1)
        val px = padX + (c + 0.5f) * cw
        val normX = (px - cx) / domeR
        if (abs(normX) > 1.04f) continue
        val arch = sqrt(max(0f, 1f - normX * normX * 0.94f))
        val ripple = 0.08f * sin(c * 2.7f + stepped * 5.2f)
        val topY = cy - (arch + ripple) * domeR
        val distScan = abs(nx - scanPos)
        val inScan = if (progress != null) nx <= scanPos else distScan < 0.14f

        for (r in 0 until rows) {
            val py = padY + (r + 0.5f) * ch
            if (py < topY - ch * 1.4f || py > cy) continue
            val above = py < topY
            val depth = ((py - topY) / max(1f, domeR)).coerceIn(0f, 1f)
            val bayer = BAYER_4X4[r and 3][c and 3]
            if (above) {
                if ((c * 13 + r * 7 + floor(stepped * 8f).toInt()) % 9 == 0) {
                    val bw = max(1.6f, cw * 0.44f)
                    val bh = max(2.6f, ch * 0.64f)
                    drawRect(pal.primary.copy(alpha = 0.88f), Offset(px - bw * 0.5f, py - bh * 0.5f), Size(bw, bh))
                }
                continue
            }
            if (depth + 0.28f > bayer * 0.82f) {
                val hot = inScan && (depth > 0.55f || distScan < 0.06f)
                val col = if (hot && depth > 0.72f) pal.flash else pal.primary
                val alpha = if (hot) 1f else 0.48f + depth * 0.5f
                val bw = max(1.8f, cw * 0.52f)
                val bh = max(2.8f, ch * 0.78f)
                drawRect(col.copy(alpha = alpha.coerceIn(0f, 1f)), Offset(px - bw * 0.5f, py - bh * 0.5f), Size(bw, bh))
            }
        }
    }
}

/* ---- Variant 7: PULSE_BAR — 22Hz 多行点阵扫描/进度带（1:1 `r2`） ---- */

private fun DrawScope.drawPulseBar(
    w: Float,
    h: Float,
    time: Float,
    pal: DotMatrixPalette,
    density: DotMatrixDensity,
    shape: DotMatrixShape,
    progress: Float?,
    path: Path,
    glow: PhosphorGlowScratch
) {
    val rows = when {
        h < 20f -> 2
        density == DotMatrixDensity.HIGH -> 5
        density == DotMatrixDensity.LOW -> 3
        else -> 4
    }
    val idealCell = max(5f, h / rows)
    val cols = max(10, floor(w / idealCell).toInt())
    val cw = w / cols
    val ch = h / rows
    val dotSize = min(cw, ch) * 0.84f
    val stepped = floor(time * 22f) / 22f

    glow.primaryPath.reset()
    for (c in 0 until cols) {
        val nx = c.toFloat() / max(1, cols - 1)
        for (r in 0 until rows) {
            val cx = (c + 0.5f) * cw
            val cy = (r + 0.5f) * ch
            val bayer = BAYER_4X4[r and 3][c and 3]
            if (progress != null) {
                val p = (progress / 100f).coerceIn(0f, 1f)
                if (nx <= p && p > 0f) {
                    glow.primaryPath.addRect(cx - dotSize * 0.4f, cy - dotSize * 0.4f, cx + dotSize * 0.4f, cy + dotSize * 0.4f, AndroidPath.Direction.CW)
                }
            } else {
                val head1 = (stepped * 0.72f) % 1f
                val d = (head1 - nx + 1f) % 1f
                val e1 = if (d < 0.42f) (1f - d / 0.42f).pow(1.35f) else 0f
                if (e1 > bayer * 0.58f && e1 > 0.45f) {
                    glow.primaryPath.addRect(cx - dotSize * 0.42f, cy - dotSize * 0.42f, cx + dotSize * 0.42f, cy + dotSize * 0.42f, AndroidPath.Direction.CW)
                }
            }
        }
    }
    glow.flushFill(this, glow.primaryPath, pal.primary, 0.55f, 4.dp.toPx())

    for (c in 0 until cols) {
        val nx = c.toFloat() / max(1, cols - 1)
        for (r in 0 until rows) {
            val cx = (c + 0.5f) * cw
            val cy = (r + 0.5f) * ch
            val bayer = BAYER_4X4[r and 3][c and 3]
            if (progress != null) {
                val p = (progress / 100f).coerceIn(0f, 1f)
                val thresh = p + (bayer - 0.5f) * 0.085f
                val filled = nx <= thresh && p > 0f
                if (abs(nx - p) < 0.075f && p > 0f && p < 1f) {
                    val blink = ((c + r + floor(stepped * 16f).toInt()) and 1) == 0
                    val leadShape = if (shape == DotMatrixShape.SQUARE) DotMatrixShape.TRIANGLE else shape
                    drawDotShape(
                        cx, cy, dotSize, leadShape, (r + c) and 3,
                        if (blink) pal.flash else pal.secondary,
                        if (blink) 1f else 0.6f, path
                    )
                } else if (filled) {
                    val shimmer = 0.5f + 0.5f * sin(nx * 14f - stepped * 6.5f + r * 0.8f)
                    drawDotShape(
                        cx, cy, dotSize * (0.86f + shimmer * 0.14f),
                        shape, 1, pal.primary, 0.78f + shimmer * 0.22f, path
                    )
                } else {
                    drawDotShape(cx, cy, dotSize * 0.52f, DotMatrixShape.TRIANGLE, 1, pal.ghost, 0.16f, path)
                }
            } else {
                val head1 = (stepped * 0.72f) % 1f
                val head2 = (head1 + 0.48f) % 1f
                fun waveAt(head: Float, tail: Float, amp: Float): Float {
                    val d = (head - nx + 1f) % 1f
                    return when {
                        d < tail -> (1f - d / tail).pow(1.35f) * amp
                        d > 0.94f -> ((d - 0.94f) / 0.06f) * amp
                        else -> 0f
                    }
                }
                val energy = max(waveAt(head1, 0.42f, 1f), waveAt(head2, 0.26f, 0.6f))
                if (energy > bayer * 0.58f && energy > 0.09f) {
                    val col = when {
                        energy > 0.88f -> pal.flash
                        energy > 0.45f -> pal.primary
                        else -> pal.secondary
                    }
                    drawDotShape(
                        cx, cy, dotSize * (0.62f + energy * 0.40f),
                        shape, 1, col, min(1f, 0.45f + energy * 0.6f), path
                    )
                } else {
                    drawDotShape(cx, cy, dotSize * 0.45f, DotMatrixShape.TRIANGLE, 1, pal.ghost, 0.18f, path)
                }
            }
        }
    }
}

/* ---- Variant 8: CHECK_DISC — 14Hz 旋转棋盘光盘 + 对角锚块（1:1 `f2`） ---- */

private fun DrawScope.drawCheckDisc(
    w: Float,
    h: Float,
    time: Float,
    pal: DotMatrixPalette,
    path: Path
) {
    val dim = min(w, h)
    val cx = w * 0.5f
    val cy = h * 0.5f
    val radius = dim * 0.42f
    val anchor = dim * 0.24f

    drawRect(pal.primary.copy(alpha = 0.90f), Offset(0f, dim - anchor), Size(anchor, anchor))
    drawRect(pal.primary.copy(alpha = 0.90f), Offset(dim - anchor, 0f), Size(anchor, anchor))

    path.reset()
    path.addOval(Rect(cx - radius, cy - radius, cx + radius, cy + radius))
    val angleDeg = floor(time * 14f) * (180f / 16f)
    clipPath(path) {
        withTransform({
            translate(cx, cy)
            rotate(angleDeg, pivot = Offset.Zero)
        }) {
            val cell = radius * 0.48f
            for (r in -3..3) {
                for (c in -3..3) {
                    val even = ((r + c) and 1) == 0
                    val col = if (even) pal.primary.copy(alpha = 0.96f) else pal.secondary.copy(alpha = 0.20f)
                    drawRect(col, Offset(c * cell, r * cell), Size(cell, cell))
                }
            }
        }
    }
}

/* ============================================================================
 * 2. MOBILE COARSE-GRID MICRO DOT-MATRIX ENGINE (1:1 `Oe` — 92ms 步进)
 * ============================================================================ */

@Composable
fun MarathonMicroMatrix(
    variant: MicroMatrixVariant = MicroMatrixVariant.MICRO_3X3,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    width: Dp? = null,
    height: Dp? = null,
    color: Color = BkTheme.colors.accent,
    shape: MicroMatrixShape = MicroMatrixShape.SQUARE,
    speed: Float = 1f,
    paused: Boolean = false,
    progress: Float? = null
) {
    val targetW = width ?: when (variant) {
        MicroMatrixVariant.SIGNAL_BAR -> max(56f, size.value * 4.2f).dp
        MicroMatrixVariant.BEACON_2X4 -> (size.value * 1.94f).dp
        MicroMatrixVariant.EQUALIZER -> (size.value * 1.24f).dp
        else -> size
    }
    val targetH = height ?: when (variant) {
        MicroMatrixVariant.SIGNAL_BAR -> max(6f, size.value * 0.48f).dp
        else -> size
    }

    val isStaticProgress = progress != null && (progress <= 0f || progress >= 100f)
    val shouldRun = !paused && !isStaticProgress
    val lifecycleOwner = LocalLifecycleOwner.current
    var tick by remember { mutableIntStateOf(0) }
    val reusablePath = remember { Path() }

    LaunchedEffect(shouldRun, speed, lifecycleOwner) {
        if (!shouldRun) return@LaunchedEffect
        val intervalMs = (92f / speed.coerceIn(0.4f, 2.4f)).roundToInt().toLong().coerceAtLeast(36L)
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(intervalMs)
                tick = (tick + 1) % 10_000
            }
        }
    }

    Canvas(modifier = modifier.size(width = targetW, height = targetH)) {
        val w = this.size.width
        val h = this.size.height
        if (w <= 1f || h <= 1f) return@Canvas

        when (variant) {
            MicroMatrixVariant.MICRO_3X3 -> drawMicro3x3(w, h, tick, color, shape, progress, reusablePath)
            MicroMatrixVariant.ORBIT_4 -> drawOrbit4(w, h, tick, color, shape, progress, reusablePath)
            MicroMatrixVariant.EQUALIZER -> drawEqualizer(w, h, tick, color, shape, progress, reusablePath)
            MicroMatrixVariant.SIGNAL_BAR -> drawSignalBar(w, h, tick, color, shape, progress, reusablePath)
            MicroMatrixVariant.PULL_RING -> drawPullRing(w, h, tick, color, shape, progress, reusablePath)
            MicroMatrixVariant.BEACON_2X4 -> drawBeacon2x4(w, h, tick, color, shape, progress, reusablePath)
        }
    }
}

private fun DrawScope.drawMicroCell(
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    shape: MicroMatrixShape,
    alpha: Float,
    color: Color,
    orient: Int,
    path: Path
) {
    if (alpha <= 0.02f) return
    val c = color.copy(alpha = alpha.coerceIn(0f, 1f))
    when (shape) {
        MicroMatrixShape.TRIANGLE -> {
            path.reset()
            when (orient and 3) {
                0 -> { path.moveTo(x, y); path.lineTo(x + w, y); path.lineTo(x + w, y + h) }
                1 -> { path.moveTo(x + w, y); path.lineTo(x + w, y + h); path.lineTo(x, y + h) }
                2 -> { path.moveTo(x, y); path.lineTo(x + w, y + h); path.lineTo(x, y + h) }
                else -> { path.moveTo(x, y); path.lineTo(x + w, y); path.lineTo(x, y + h) }
            }
            path.close()
            drawPath(path, c)
        }
        MicroMatrixShape.CHAMFER -> {
            val cut = min(w, h) * 0.34f
            path.reset()
            path.moveTo(x, y)
            path.lineTo(x + w - cut, y)
            path.lineTo(x + w, y + cut)
            path.lineTo(x + w, y + h)
            path.lineTo(x + cut, y + h)
            path.lineTo(x, y + h - cut)
            path.close()
            drawPath(path, c)
        }
        MicroMatrixShape.SQUARE -> drawRect(c, Offset(x, y), Size(w, h))
    }
}

private fun DrawScope.drawMicro3x3(
    w: Float,
    h: Float,
    tick: Int,
    color: Color,
    shape: MicroMatrixShape,
    progress: Float?,
    path: Path
) {
    val sx = w / 24f
    val sy = h / 24f
    val head = tick % 8
    val filledCount = progress?.let { (it.coerceIn(0f, 100f) / 100f * 8f).roundToInt() }
    for (i in 0 until 8) {
        val (cx, cy) = MICRO_3X3_RING[i]
        val alpha = if (filledCount != null) {
            when {
                i < filledCount -> 1f
                i == filledCount && progress > 0f && progress < 100f -> 0.55f
                else -> 0.16f
            }
        } else {
            when ((head - i + 8) % 8) {
                0 -> 1f
                1 -> 0.72f
                2 -> 0.42f
                else -> 0.16f
            }
        }
        drawMicroCell((1f + cx * 8f) * sx, (1f + cy * 8f) * sy, 6f * sx, 6f * sy, shape, alpha, color, i, path)
    }
    val coreAlpha = if (filledCount != null) {
        if (progress >= 100f) 1f else 0.45f
    } else {
        if ((tick % 4) < 2) 0.95f else 0.32f
    }
    val coreShape = if (shape == MicroMatrixShape.TRIANGLE) MicroMatrixShape.SQUARE else shape
    drawMicroCell(9f * sx, 9f * sy, 6f * sx, 6f * sy, coreShape, coreAlpha, color, 0, path)
}

private fun DrawScope.drawOrbit4(
    w: Float,
    h: Float,
    tick: Int,
    color: Color,
    shape: MicroMatrixShape,
    progress: Float?,
    path: Path
) {
    val sx = w / 24f
    val sy = h / 24f
    val head = tick % 4
    val filledCount = progress?.let { (it.coerceIn(0f, 100f) / 100f * 4f).roundToInt() }
    val drawShape = if (shape == MicroMatrixShape.SQUARE) MicroMatrixShape.TRIANGLE else shape
    ORBIT_4_QUADS.forEachIndexed { idx, quad ->
        val alpha = if (filledCount != null) {
            if (idx < filledCount) 1f else 0.18f
        } else {
            when ((head - idx + 4) % 4) {
                0 -> 1f
                1 -> 0.62f
                else -> 0.18f
            }
        }
        drawMicroCell(
            (1f + quad.c * 12f) * sx,
            (1f + quad.r * 12f) * sy,
            10f * sx,
            10f * sy,
            drawShape,
            alpha,
            color,
            quad.orient,
            path
        )
    }
}

private fun DrawScope.drawEqualizer(
    w: Float,
    h: Float,
    tick: Int,
    color: Color,
    shape: MicroMatrixShape,
    progress: Float?,
    path: Path
) {
    val sx = w / 31f
    val sy = h / 25f
    val heights = if (progress != null) {
        IntArray(5) { col ->
            val maxH = min(4, col + 1)
            val hi = (col + 1) * 20f
            val lo = col * 20f
            when {
                progress >= hi -> maxH
                progress > lo -> max(1, ceil(((progress - lo) / 20f) * maxH).toInt())
                else -> 0
            }
        }
    } else {
        EQUALIZER_FRAMES[tick % EQUALIZER_FRAMES.size]
    }
    for (col in 0 until 5) {
        val barH = heights[col]
        for (row in 0 until 4) {
            val fromBottom = 3 - row
            val alpha = if (fromBottom < barH) {
                if (fromBottom == barH - 1) 1f else 0.72f
            } else 0.15f
            drawMicroCell(
                (1f + col * 6f) * sx,
                (1f + row * 6f) * sy,
                4.5f * sx,
                4.5f * sy,
                shape,
                alpha,
                color,
                col,
                path
            )
        }
    }
}

private fun DrawScope.drawSignalBar(
    w: Float,
    h: Float,
    tick: Int,
    color: Color,
    shape: MicroMatrixShape,
    progress: Float?,
    path: Path
) {
    val sx = w / 73f
    val sy = h / 9f
    val head = tick % 11
    for (i in 0 until 8) {
        val alpha = if (progress != null) {
            val units = (progress.coerceIn(0f, 100f) / 100f) * 8f
            val full = floor(units).toInt()
            when {
                i < full -> 1f
                i == full && units > 0f -> if ((tick and 1) == 0) 0.95f else 0.45f
                else -> 0.15f
            }
        } else {
            when (head - i) {
                0 -> 1f
                1 -> 0.72f
                2 -> 0.38f
                else -> 0.15f
            }
        }
        drawMicroCell((1f + i * 9f) * sx, 1f * sy, 7f * sx, 7f * sy, shape, alpha, color, 0, path)
    }
}

private fun DrawScope.drawPullRing(
    w: Float,
    h: Float,
    tick: Int,
    color: Color,
    shape: MicroMatrixShape,
    progress: Float?,
    path: Path
) {
    val sx = w / 28.5f
    val sy = h / 28.5f
    val head = tick % 8
    val filledCount = progress?.let { (it.coerceIn(0f, 100f) / 100f * 8f).roundToInt() }
    PULL_RING_COORDS.forEachIndexed { idx, (px, py) ->
        val alpha = if (filledCount != null) {
            if (idx < filledCount) 1f else 0.16f
        } else {
            when ((head - idx + 8) % 8) {
                0 -> 1f
                1 -> 0.74f
                2 -> 0.44f
                else -> 0.16f
            }
        }
        drawMicroCell(px * sx, py * sy, 4.5f * sx, 4.5f * sy, shape, alpha, color, idx, path)
    }
    val coreAlpha = if (filledCount != null) {
        if (progress >= 100f) 1f else 0.25f
    } else {
        if ((tick % 4) == 0) 0.85f else 0.28f
    }
    drawRect(color.copy(alpha = coreAlpha), Offset(12.2f * sx, 12.2f * sy), Size(4f * sx, 4f * sy))
}

private fun DrawScope.drawBeacon2x4(
    w: Float,
    h: Float,
    tick: Int,
    color: Color,
    shape: MicroMatrixShape,
    progress: Float?,
    path: Path
) {
    val sx = w / 33f
    val sy = h / 17f
    val head = tick % 6
    val filledCount = progress?.let { (it.coerceIn(0f, 100f) / 100f * 4f).roundToInt() }
    for (row in 0 until 2) {
        for (col in 0 until 4) {
            val alpha = if (filledCount != null) {
                if (col < filledCount) 1f else 0.16f
            } else {
                val trackPos = if (row == 0) col else 3 - col
                when ((head - trackPos + 6) % 6) {
                    0 -> 1f
                    1 -> 0.65f
                    else -> 0.16f
                }
            }
            drawMicroCell(
                (1f + col * 8f) * sx,
                (1f + row * 8f) * sy,
                6f * sx,
                6f * sy,
                shape,
                alpha,
                color,
                row + col,
                path
            )
        }
    }
}
