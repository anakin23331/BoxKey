package com.boxkey.vault.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * 一张最小分辨率的方形二维码矩阵：1 个元素 = 1 个模块，不含任何缩放。
 *
 * 之所以用 `BooleanArray` 而不是 `BitMatrix`：矩阵要跨线程交给 UI 的 Canvas 绘制，
 * 不可变、可判等、可安全缓存的纯数据结构比 ZXing 内部可变对象更合适。
 */
data class QrMatrix(
    val size: Int,
    val modules: BooleanArray
) {
    fun get(x: Int, y: Int): Boolean = modules[y * size + x]

    // BooleanArray 默认是引用相等，这里按「尺寸 + 逐模块内容」实现值语义
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is QrMatrix) return false
        return size == other.size && modules.contentEquals(other.modules)
    }

    override fun hashCode(): Int = 31 * size + modules.contentHashCode()
}

/**
 * 纯 JDK + ZXing 的二维码编码器（零 `android.*`，可直接在 JVM 单测里跑）。
 *
 * 只负责「文本 → 模块矩阵」与「矩阵 → ARGB 像素」两步：
 * UI 层拿到矩阵后用 Canvas 矢量化绘制，不产生 Bitmap；
 * 单测则用 [toRgbPixels] 放大成真实像素，交给 [QrDecoder] 做编码 → 解码闭环校验。
 */
object QrEncoder {

    /**
     * 将 UTF-8 文本编码为最小模块分辨率的方形 QR 矩阵（1 bit = 1 模块，不放大浪费内存）。
     * 使用 ErrorCorrectionLevel.M 与 CHARACTER_SET=UTF-8；空内容或异常返回 null。
     */
    fun encode(content: String, margin: Int = 2): QrMatrix? {
        if (content.isEmpty()) return null

        return runCatching {
            val hints: Map<EncodeHintType, Any> = mapOf(
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to margin.coerceAtLeast(0)
            )
            // width/height 传 0：让 QRCodeWriter 按「模块数 + 静区」取最小值，不做整数倍放大
            val bitMatrix = QRCodeWriter().encode(
                content,
                BarcodeFormat.QR_CODE,
                0,
                0,
                hints
            )
            val size = bitMatrix.width
            if (size <= 0 || bitMatrix.width != bitMatrix.height) {
                null
            } else {
                val modules = BooleanArray(size * size)
                for (y in 0 until size) {
                    for (x in 0 until size) {
                        modules[y * size + x] = bitMatrix.get(x, y)
                    }
                }
                QrMatrix(size = size, modules = modules)
            }
        }.getOrNull()
    }

    /**
     * 将 [QrMatrix] 按整数倍率放大为 ARGB_8888 像素数组（供纯 JVM 单测做编码→解码闭环校验）。
     * 返回 Pair(pixelWidth, pixels)。
     */
    fun toRgbPixels(
        matrix: QrMatrix,
        scale: Int = 8,
        darkColor: Int = 0xFF000000.toInt(),
        lightColor: Int = 0xFFFFFFFF.toInt()
    ): Pair<Int, IntArray> {
        val safeScale = scale.coerceAtLeast(1)
        val pixelSize = matrix.size.coerceAtLeast(0) * safeScale
        val pixels = IntArray(pixelSize * pixelSize)

        for (y in 0 until matrix.size) {
            val startY = y * safeScale
            for (x in 0 until matrix.size) {
                val startX = x * safeScale
                val color = if (matrix.get(x, y)) darkColor else lightColor
                for (dy in 0 until safeScale) {
                    val rowOffset = (startY + dy) * pixelSize
                    for (dx in 0 until safeScale) {
                        pixels[rowOffset + startX + dx] = color
                    }
                }
            }
        }
        return pixelSize to pixels
    }
}
