package com.boxkey.vault.qr

import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpGenerator
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLEncoder
import java.util.Random

/**
 * [QrDecoder] 的纯 JVM 测试（无 Robolectric、无设备、无 android.jar）。
 *
 * 用 ZXing 的 `QRCodeWriter` 生成真实的二维码矩阵，再铺成相机帧会给出的
 * Y 平面 / ARGB 像素，验证「扫码 → 解析 otpauth」这条链路在真实图像上成立：
 * 1. 紧凑 Y 平面精准解码，并且 [TotpGenerator.parseOtpAuthUri] 无损还原字段；
 * 2. `rowStride > width`（行末 padding）与 `pixelStride > 1` 的相机原始布局能正确压平；
 * 3. 反色（白码黑底）二维码能被 `invert()` 兜底救回；
 * 4. 相册 ARGB 像素解码，中文 issuer 不乱码；
 * 5. 噪声图与非法尺寸参数只返回 null，绝不抛异常。
 */
class QrDecoderTest {

    private val otpAuthUri =
        "otpauth://totp/GitHub:alice@example.com?secret=JBSWY3DPEHPK3PXP&issuer=GitHub"

    // ------------------------------------------------------------------ helpers

    /** 生成一张带 4 模块静区、按 `size × size` 放大的真实二维码矩阵。 */
    private fun qrMatrix(content: String, size: Int = 480): BitMatrix =
        QRCodeWriter().encode(
            content,
            BarcodeFormat.QR_CODE,
            size,
            size,
            mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")
        )

    /** 二维码矩阵 → 灰度 Y 平面（暗模块 0，亮模块 255）。 */
    private fun yPlane(matrix: BitMatrix, inverted: Boolean = false): ByteArray {
        val out = ByteArray(matrix.width * matrix.height)
        var i = 0
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                val dark = matrix.get(x, y)
                val isDark = if (inverted) !dark else dark
                out[i++] = if (isDark) 0x00.toByte() else 0xFF.toByte()
            }
        }
        return out
    }

    /** 二维码矩阵 → 不透明 ARGB_8888 像素（暗模块纯黑，亮模块纯白）。 */
    private fun rgbPixels(matrix: BitMatrix): IntArray {
        val out = IntArray(matrix.width * matrix.height)
        var i = 0
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                out[i++] = if (matrix.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
        }
        return out
    }

    private fun enc(raw: String): String = URLEncoder.encode(raw, "UTF-8")

    // ------------------------------------------------------- 1. 紧凑 Y 平面 + 契约

    @Test
    fun `紧凑 Y 平面可精准解码 otpauth 并还原 issuer account secret`() {
        val matrix = qrMatrix(otpAuthUri)
        val plane = yPlane(matrix)

        val text = QrDecoder.decodeYPlane(plane, matrix.width, matrix.height)
        assertEquals("紧凑 Y 平面应逐字节还原二维码内容", otpAuthUri, text)

        val parsed = requireNotNull(TotpGenerator.parseOtpAuthUri(requireNotNull(text))) {
            "otpauth URI 必须能被解析：$text"
        }
        assertEquals("GitHub", parsed.issuer)
        assertEquals("alice@example.com", parsed.account)
        assertEquals("JBSWY3DPEHPK3PXP", parsed.secret)
        assertEquals(6L, parsed.digits.toLong())
        assertEquals(30L, parsed.period.toLong())
    }

    @Test
    fun `行末带 padding 的 Y 平面仍可解码`() {
        val matrix = qrMatrix(otpAuthUri)
        val width = matrix.width
        val height = matrix.height
        val rowStride = width + 13 // 模拟 CameraX 对齐后的行跨度
        val rnd = Random(0x5EED)
        val padded = ByteArray(rowStride * height)
        val compact = yPlane(matrix)
        for (row in 0 until height) {
            System.arraycopy(compact, row * width, padded, row * rowStride, width)
            // 行末 padding 填中灰噪声：解码器必须完全忽略它
            for (col in width until rowStride) {
                padded[row * rowStride + col] = (0x60 + rnd.nextInt(0x40)).toByte()
            }
        }

        val text = QrDecoder.decodeYPlane(padded, width, height, rowStride, 1)
        assertEquals("padding 字节不能污染压平后的灰度数据", otpAuthUri, text)
    }

    @Test
    fun `pixelStride 大于 1 的交错平面可解码`() {
        val matrix = qrMatrix(otpAuthUri)
        val width = matrix.width
        val height = matrix.height
        val pixelStride = 2
        val rowStride = width * pixelStride
        val compact = yPlane(matrix)
        val interleaved = ByteArray(rowStride * height)
        for (row in 0 until height) {
            for (col in 0 until width) {
                // 每像素第 1 个字节是 Y，第 2 个字节是无关的 UV 占位
                interleaved[row * rowStride + col * pixelStride] = compact[row * width + col]
                interleaved[row * rowStride + col * pixelStride + 1] = 0x80.toByte()
            }
        }

        val text = QrDecoder.decodeYPlane(interleaved, width, height, rowStride, pixelStride)
        assertEquals("按 pixelStride 间隔取样必须还原出原二维码", otpAuthUri, text)
    }

    // ---------------------------------------------------------- 2. 反色二维码兜底

    @Test
    fun `反色二维码白码黑底可通过 invert 兜底解码`() {
        val matrix = qrMatrix(otpAuthUri)
        val invertedPlane = yPlane(matrix, inverted = true)
        // 深色网页截图：亮模块变黑、黑模块变白（整幅反相），常规阈值完全找不到 finder pattern
        assertEquals(
            "反色二维码必须靠 invert 兜底救回",
            otpAuthUri,
            QrDecoder.decodeYPlane(invertedPlane, matrix.width, matrix.height)
        )
    }

    // ------------------------------------------------------------ 3. ARGB 相册解码

    @Test
    fun `RGB 像素解码中文 issuer 无乱码`() {
        val issuer = "密钥管家"
        val account = "张三@例子.中国"
        val uri = "otpauth://totp/${enc("$issuer:$account")}" +
            "?secret=JBSWY3DPEHPK3PXP&issuer=${enc(issuer)}&algorithm=SHA1&digits=6&period=30"
        val matrix = qrMatrix(uri)

        val text = QrDecoder.decodeRgbPixels(rgbPixels(matrix), matrix.width, matrix.height)
        assertEquals("ARGB 像素应还原二维码原始文本", uri, text)

        val parsed = requireNotNull(TotpGenerator.parseOtpAuthUri(requireNotNull(text))) {
            "otpauth URI 必须能被解析：$text"
        }
        assertEquals("中文 issuer 必须按 UTF-8 解码，不能出现乱码", issuer, parsed.issuer)
        assertEquals("中文 account 必须按 UTF-8 解码", account, parsed.account)
        assertEquals("JBSWY3DPEHPK3PXP", parsed.secret)
    }

    @Test
    fun `二维码内容本身为中文时按 UTF-8 还原`() {
        val content = "密钥管家 · 张三 — 2FA 备份说明"
        val matrix = qrMatrix(content)
        assertEquals(
            "Y 平面解码必须按 UTF-8 还原中文内容",
            content,
            QrDecoder.decodeYPlane(yPlane(matrix), matrix.width, matrix.height)
        )
        assertEquals(
            "ARGB 像素解码必须按 UTF-8 还原中文内容",
            content,
            QrDecoder.decodeRgbPixels(rgbPixels(matrix), matrix.width, matrix.height)
        )
    }

    @Test
    fun `RGB 像素多余尾部元素不影响解码`() {
        val matrix = qrMatrix(otpAuthUri)
        val width = matrix.width
        val height = matrix.height
        val pixels = rgbPixels(matrix)
        // 复用一张更大的缓冲区：只读取前 width * height 个像素
        val oversized = IntArray(width * height + 64) { 0x7F7F7F7F }
        System.arraycopy(pixels, 0, oversized, 0, pixels.size)

        assertEquals(otpAuthUri, QrDecoder.decodeRgbPixels(oversized, width, height))
    }

    // --------------------------------------------------- 4. 噪声与非法参数只返回 null

    @Test
    fun `全白全黑与随机噪声返回 null 不抛异常`() {
        val size = 160
        val white = ByteArray(size * size) { 0xFF.toByte() }
        val black = ByteArray(size * size) { 0.toByte() }
        val rnd = Random(2024)
        val noise = ByteArray(size * size) { rnd.nextInt(256).toByte() }

        assertNull(QrDecoder.decodeYPlane(white, size, size))
        assertNull(QrDecoder.decodeYPlane(black, size, size))
        assertNull(QrDecoder.decodeYPlane(noise, size, size))

        assertNull(QrDecoder.decodeRgbPixels(IntArray(size * size) { 0xFFFFFFFF.toInt() }, size, size))
        assertNull(QrDecoder.decodeRgbPixels(IntArray(size * size) { 0xFF000000.toInt() }, size, size))
        assertNull(
            QrDecoder.decodeRgbPixels(
                IntArray(size * size) { rnd.nextInt() or 0xFF000000.toInt() },
                size,
                size
            )
        )
    }

    @Test
    fun `非法尺寸与过短数组返回 null 不抛异常`() {
        val matrix = qrMatrix(otpAuthUri)
        val plane = yPlane(matrix)
        val width = matrix.width
        val height = matrix.height

        // 尺寸非法
        assertNull(QrDecoder.decodeYPlane(plane, 0, height))
        assertNull(QrDecoder.decodeYPlane(plane, width, 0))
        assertNull(QrDecoder.decodeYPlane(plane, -width, height))
        assertNull(QrDecoder.decodeYPlane(plane, width, -height))
        assertNull(QrDecoder.decodeRgbPixels(rgbPixels(matrix), 0, height))
        assertNull(QrDecoder.decodeRgbPixels(rgbPixels(matrix), width, -height))

        // rowStride 小于宽度 / pixelStride 非正
        assertNull(QrDecoder.decodeYPlane(plane, width, height, width - 1, 1))
        assertNull(QrDecoder.decodeYPlane(plane, width, height, width, 0))
        assertNull(QrDecoder.decodeYPlane(plane, width, height, width, -1))

        // 数组过短（width * height 不够）
        assertNull(QrDecoder.decodeYPlane(ByteArray(width * height - 1), width, height))
        assertNull(QrDecoder.decodeYPlane(ByteArray(0), width, height))
        assertNull(QrDecoder.decodeYPlane(ByteArray(16), 1_000, 1_000))
        assertNull(QrDecoder.decodeRgbPixels(IntArray(width * height - 1), width, height))
        assertNull(QrDecoder.decodeRgbPixels(IntArray(0), width, height))
        assertNull(QrDecoder.decodeRgbPixels(IntArray(16), 1_000, 1_000))

        // 空数组 + 任意尺寸都必须安全
        assertNull(QrDecoder.decodeYPlane(ByteArray(0), 0, 0, 0, 0))
    }

    // ------------------------------------------- 5. 构造 → 编码 → 解码全链路

    @Test
    fun `英文 issuer 全链路 otpauth 二维码解码后无损往返`() {
        assertQrRoundTrip(
            issuer = "GitHub",
            account = "alice@example.com",
            algorithm = TotpAlgorithm.SHA1,
            digits = 6,
            period = 30
        )
    }

    @Test
    fun `中文 issuer 全链路 otpauth 二维码解码后无损往返`() {
        assertQrRoundTrip(
            issuer = "密盒测试",
            account = "张三@例子.中国",
            algorithm = TotpAlgorithm.SHA256,
            digits = 8,
            period = 60
        )
    }

    @Test
    fun `QR 编码空内容返回 null`() {
        assertNull(QrEncoder.encode(""))
        assertNull(QrEncoder.encode("", margin = 4))
    }

    @Test
    fun `QrMatrix 按尺寸与模块内容判等`() {
        val a = QrMatrix(2, booleanArrayOf(true, false, false, true))
        val b = QrMatrix(2, booleanArrayOf(true, false, false, true))
        val different = QrMatrix(2, booleanArrayOf(true, false, true, false))

        assertEquals(a, b)
        assertEquals("内容相同则哈希必须一致", a.hashCode(), b.hashCode())
        assertNotEquals(a, different)
        assertTrue("左上角模块应为黑", a.get(0, 0))
        assertFalse("右上角模块应为白", a.get(1, 0))
    }

    /** 构造 otpauth → 编码矩阵 → 放大像素 → 解码 → 解析，逐字段校验无损。 */
    private fun assertQrRoundTrip(
        issuer: String,
        account: String,
        algorithm: TotpAlgorithm,
        digits: Int,
        period: Int
    ) {
        val uri = TotpGenerator.buildOtpAuthUri(
            issuer = issuer,
            account = account,
            secret = "JBSWY3DPEHPK3PXP",
            algorithm = algorithm,
            digits = digits,
            period = period
        )

        val matrix = requireNotNull(QrEncoder.encode(uri)) { "QR 编码不应失败：$uri" }
        assertEquals(matrix.size.toLong() * matrix.size, matrix.modules.size.toLong())

        val (width, pixels) = QrEncoder.toRgbPixels(matrix, scale = 8)
        assertEquals(matrix.size * 8L, width.toLong())
        assertEquals(width.toLong() * width, pixels.size.toLong())

        val text = requireNotNull(QrDecoder.decodeRgbPixels(pixels, width, width)) {
            "编码后的像素必须能被解码：$uri"
        }
        assertEquals("解码文本必须与构造出的 Key URI 完全一致", uri, text)

        val parsed = requireNotNull(TotpGenerator.parseOtpAuthUri(text)) {
            "解码文本必须能解析为 otpauth：$text"
        }
        assertEquals(issuer, parsed.issuer)
        assertEquals(account, parsed.account)
        assertEquals("JBSWY3DPEHPK3PXP", parsed.secret)
        assertEquals(algorithm, parsed.algorithm)
        assertEquals(digits.toLong(), parsed.digits.toLong())
        assertEquals(period.toLong(), parsed.period.toLong())
    }
}
