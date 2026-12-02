package com.boxkey.vault.crypto

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2FA 备用恢复码编解码与批量粘贴解析的纯 JVM 测试（无 Robolectric、无设备）。 */
class RecoveryCodeCodecTest {

    // ------------------------------------------------ 1. encode 结构 / trim / 过滤

    @Test
    fun `encode 输出对象数组并过滤空白 code`() {
        val json = RecoveryCodeCodec.encode(
            listOf(
                RecoveryCodeItem("  ABCD-1111  "),
                RecoveryCodeItem("   ", used = true),
                RecoveryCodeItem("EFGH-2222", used = true)
            )
        )
        val arr = JSONArray(json)
        assertEquals(2, arr.length())
        assertEquals("ABCD-1111", arr.getJSONObject(0).getString("code"))
        assertFalse(arr.getJSONObject(0).getBoolean("used"))
        assertEquals("EFGH-2222", arr.getJSONObject(1).getString("code"))
        assertTrue(arr.getJSONObject(1).getBoolean("used"))
    }

    // ------------------------------------------------ 2. encode → decode 往返

    @Test
    fun `encode decode 往返保留顺序与 used`() {
        val items = listOf(
            RecoveryCodeItem("AAAA-1111", used = false),
            RecoveryCodeItem("BBBB-2222", used = true),
            RecoveryCodeItem("CCCC-3333", used = false)
        )
        assertEquals(items, RecoveryCodeCodec.decode(RecoveryCodeCodec.encode(items)))
    }

    // ------------------------------------------------ 3. 旧格式纯字符串数组

    @Test
    fun `decode 兼容旧格式纯字符串数组`() {
        val decoded = RecoveryCodeCodec.decode("""["AAAA-1111", "  BBBB-2222  ", ""]""")
        assertEquals(
            listOf(
                RecoveryCodeItem("AAAA-1111"),
                RecoveryCodeItem("BBBB-2222")
            ),
            decoded
        )
    }

    // ------------------------------------------------ 4. null / 空串容错

    @Test
    fun `decode null 或空白返回空列表`() {
        assertTrue(RecoveryCodeCodec.decode(null).isEmpty())
        assertTrue(RecoveryCodeCodec.decode("").isEmpty())
        assertTrue(RecoveryCodeCodec.decode("   \n\t").isEmpty())
    }

    // ------------------------------------------------ 5. 坏 JSON / 非数组容错

    @Test
    fun `decode 坏 JSON 与非数组返回空列表`() {
        assertTrue(RecoveryCodeCodec.decode("{not-json").isEmpty())
        assertTrue(RecoveryCodeCodec.decode("""{"code":"X"}""").isEmpty())
        assertTrue(RecoveryCodeCodec.decode("[]").isEmpty())
    }

    // ------------------------------------------------ 6. 对象/字符串混合元素

    @Test
    fun `decode 混合对象与字符串并跳过非法元素`() {
        val decoded = RecoveryCodeCodec.decode(
            """[{"code":" A ","used":true},{"code":"   "},"B",42]"""
        )
        assertEquals(
            listOf(
                RecoveryCodeItem("A", used = true),
                RecoveryCodeItem("B")
            ),
            decoded
        )
    }

    // ------------------------------------------------ 7. bulk：多分隔符

    @Test
    fun `parseBulkInput 支持换行中英文逗号分号与制表符`() {
        val items = RecoveryCodeCodec.parseBulkInput(
            "AAAA-1\nBBBB-2,CCCC-3，DDDD-4;EEEE-5；FFFF-6\tGGGG-7"
        )
        assertEquals(
            listOf("AAAA-1", "BBBB-2", "CCCC-3", "DDDD-4", "EEEE-5", "FFFF-6", "GGGG-7"),
            items.map { it.code }
        )
        assertTrue(items.all { !it.used })
    }

    // ------------------------------------------------ 8. bulk：序号 / 项目符号

    @Test
    fun `parseBulkInput 剥离序号与项目符号前缀`() {
        val items = RecoveryCodeCodec.parseBulkInput(
            """
            1. AAAA-1111
             2) BBBB-2222
              3、CCCC-3333
            - DDDD-4444
              * EEEE-5555
               • FFFF-6666
            """.trimIndent()
        )
        assertEquals(
            listOf("AAAA-1111", "BBBB-2222", "CCCC-3333", "DDDD-4444", "EEEE-5555", "FFFF-6666"),
            items.map { it.code }
        )
    }

    // ------------------------------------------------ 9. bulk：忽略大小写去重

    @Test
    fun `parseBulkInput 忽略大小写并保序去重`() {
        val items = RecoveryCodeCodec.parseBulkInput(
            "AAAA-1111\nabcd-2222\nAAAA-1111\nAbCd-2222\nBBBB-3333"
        )
        assertEquals(
            listOf("AAAA-1111", "abcd-2222", "BBBB-3333"),
            items.map { it.code }
        )
    }

    // ------------------------------------------------ 10. bulk：空白 / 连续空格

    @Test
    fun `parseBulkInput 忽略空白项并按两个以上空格拆分`() {
        val items = RecoveryCodeCodec.parseBulkInput(
            "  AAAA-1111   BBBB-2222  \n , ; \n CCCC-3333 "
        )
        assertEquals(
            listOf("AAAA-1111", "BBBB-2222", "CCCC-3333"),
            items.map { it.code }
        )
        assertTrue(RecoveryCodeCodec.parseBulkInput("  \n ,，;；\t ").isEmpty())
        // 单个空格不是分隔符，必须原样保留在同一个 code 里
        assertEquals(
            listOf("AAAA BBBB"),
            RecoveryCodeCodec.parseBulkInput("AAAA BBBB").map { it.code }
        )
    }

    // ------------------------------------------------ 11. toggleUsed 正常翻转

    @Test
    fun `toggleUsed 翻转指定项且不修改原列表`() {
        val items = listOf(
            RecoveryCodeItem("AAAA", used = false),
            RecoveryCodeItem("BBBB", used = false),
            RecoveryCodeItem("CCCC", used = true)
        )
        val toggled = RecoveryCodeCodec.toggleUsed(items, 1)
        assertFalse(items[1].used)
        assertTrue(toggled[1].used)
        assertFalse(toggled[0].used)
        assertTrue(toggled[2].used)
        assertFalse(RecoveryCodeCodec.toggleUsed(toggled, 1)[1].used)
    }

    // ------------------------------------------------ 12. toggleUsed 越界

    @Test
    fun `toggleUsed 越界原样返回`() {
        val items = listOf(RecoveryCodeItem("AAAA"))
        assertSame(items, RecoveryCodeCodec.toggleUsed(items, -1))
        assertSame(items, RecoveryCodeCodec.toggleUsed(items, 1))
        assertSame(items, RecoveryCodeCodec.toggleUsed(items, 99))
    }

    // ------------------------------------------------ 13. unusedCount

    @Test
    fun `unusedCount 只统计未使用项`() {
        assertEquals(
            2,
            RecoveryCodeCodec.unusedCount(
                listOf(
                    RecoveryCodeItem("AAAA", used = true),
                    RecoveryCodeItem("BBBB"),
                    RecoveryCodeItem("CCCC", used = false)
                )
            )
        )
        assertEquals(0, RecoveryCodeCodec.unusedCount(emptyList()))
    }
}
