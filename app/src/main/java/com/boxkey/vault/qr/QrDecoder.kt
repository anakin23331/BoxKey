package com.boxkey.vault.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.Binarizer
import com.google.zxing.BinaryBitmap
import com.google.zxing.ChecksumException
import com.google.zxing.DecodeHintType
import com.google.zxing.FormatException
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer

/**
 * 纯 ZXing + 纯 JDK 的二维码解码引擎。
 *
 * 刻意不引用任何 `android.*`（不碰 `ImageProxy` / `Bitmap` / `YuvImage`）：
 * CameraX 的 `ImageProxy` 与相册 `Bitmap` 的解包都留在 UI 层，
 * 这里只接受「字节数组 + 尺寸」，因此整套识别逻辑可以直接在 JVM 单测里跑，
 * 不需要 Robolectric、不需要真机，也不会把相机相关类拖进单元测试。
 *
 * 识别策略（按顺序尝试，全部失败才返回 null）：
 * 1. `HybridBinarizer` —— 局部自适应阈值，正常光照/屏幕翻拍的主力；
 * 2. `GlobalHistogramBinarizer` —— 全局直方图阈值，暗光、低对比度、对焦不狠时常常能救回来；
 * 3. 上述两者各自的 `invert()` 版本 —— 深色网页/深色模式里的「白码黑底」反色二维码。
 *
 * 线程安全：`MultiFormatReader` 内部持有并复用 `Reader` 实例、并非线程安全，
 * 所以每次解码都新建一个局部 reader（reader 构造成本远低于一次图像二值化）。
 */
object QrDecoder {

    /** 所有解码尝试共享的提示：只认 QR、开启 TRY_HARDER、按 UTF-8 解释字节模式内容。 */
    private val HINTS: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.CHARACTER_SET to "UTF-8"
    )

    /**
     * 解码相机帧的灰度（Y 平面）数据。
     *
     * @param yBytes 已按行紧密排列（stride == width）或原始带行距的 Y 平面字节数组
     * @param width 图像宽度
     * @param height 图像高度
     * @param rowStride 每行字节跨度（>= width，若等于 width 则无 padding）
     * @param pixelStride 像素步长（通常为 1）
     * @return 解出的二维码文本；未识别返回 null（绝不抛异常）
     */
    fun decodeYPlane(
        yBytes: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int = width,
        pixelStride: Int = 1
    ): String? {
        if (width <= 0 || height <= 0 || rowStride < width || pixelStride <= 0) return null

        // 所需最小字节数用 Long 计算，避免超大尺寸下 width * height 整型溢出后误判为「够长」
        val needed = if (rowStride == width && pixelStride == 1) {
            width.toLong() * height
        } else {
            (height - 1L) * rowStride + (width - 1L) * pixelStride + 1
        }
        if (yBytes.size.toLong() < needed) return null

        val planar: ByteArray = if (rowStride == width && pixelStride == 1) {
            // 紧凑 Y 平面：零拷贝，直接交给 ZXing
            yBytes
        } else {
            // 带行末 padding（甚至带像素步长）的平面：先压成紧凑的 width * height
            val compact = ByteArray(width * height)
            if (pixelStride == 1) {
                for (row in 0 until height) {
                    System.arraycopy(yBytes, row * rowStride, compact, row * width, width)
                }
            } else {
                var src = 0
                var dst = 0
                for (row in 0 until height) {
                    src = row * rowStride
                    for (col in 0 until width) {
                        compact[dst++] = yBytes[src]
                        src += pixelStride
                    }
                }
            }
            compact
        }

        val source = try {
            PlanarYUVLuminanceSource(planar, width, height, 0, 0, width, height, false)
        } catch (e: IllegalArgumentException) {
            return null
        }
        return decodeSource(source)
    }

    /**
     * 解码 ARGB_8888 像素数组（用于相册选图识别二维码）。
     *
     * @return 解出的二维码文本；未识别返回 null（绝不抛异常）
     */
    fun decodeRgbPixels(
        pixels: IntArray,
        width: Int,
        height: Int
    ): String? {
        if (width <= 0 || height <= 0) return null
        // 同样用 Long 比较，杜绝 width * height 溢出导致的越界读取
        if (pixels.size.toLong() < width.toLong() * height) return null

        val source = try {
            RGBLuminanceSource(width, height, pixels)
        } catch (e: IllegalArgumentException) {
            return null
        }
        return decodeSource(source)
    }

    /**
     * 依次尝试 Hybrid → GlobalHistogram → 反色后的两者。
     *
     * `invert()` 结果只在前面全部失败时才创建，正常扫码路径不付这份拷贝成本。
     */
    private fun decodeSource(source: LuminanceSource): String? {
        decodeWith(source) { HybridBinarizer(it) }?.let { return it }
        decodeWith(source) { GlobalHistogramBinarizer(it) }?.let { return it }

        val inverted: LuminanceSource = try {
            source.invert()
        } catch (e: Exception) {
            return null
        }

        decodeWith(inverted) { HybridBinarizer(it) }?.let { return it }
        decodeWith(inverted) { GlobalHistogramBinarizer(it) }?.let { return it }
        return null
    }

    /** 单次「二值化 + 识别」；任何识别类异常（含畸形码导致的运行期异常）一律当作「没认出来」。 */
    private fun decodeWith(
        source: LuminanceSource,
        binarizer: (LuminanceSource) -> Binarizer
    ): String? {
        return try {
            val bitmap = BinaryBitmap(binarizer(source))
            // 每次新建局部 reader：MultiFormatReader / QRCodeReader 都不是线程安全的
            val result = MultiFormatReader().decode(bitmap, HINTS)
            val text = result.text
            if (text.isNullOrEmpty()) null else text
        } catch (e: NotFoundException) {
            null
        } catch (e: ChecksumException) {
            null
        } catch (e: FormatException) {
            null
        } catch (e: Exception) {
            null
        } catch (e: StackOverflowError) {
            // 极端畸形的帧在 finder pattern 搜索里可能递归过深，同样不能让扫码页崩溃
            null
        }
    }
}
