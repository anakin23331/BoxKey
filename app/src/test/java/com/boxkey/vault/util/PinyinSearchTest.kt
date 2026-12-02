package com.boxkey.vault.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PinyinSearch] 的纯 JVM 单测（JUnit 4）。
 *
 * 覆盖跨 Tab 全局搜索依赖的三类能力：汉字全拼/声母、英文驼峰首字母、
 * 多字段多词 AND 评分与标题优先。
 */
class PinyinSearchTest {

    // ---------- 1. 单字全拼 ----------

    @Test
    fun `常见汉字全拼映射`() {
        assertEquals("zhi", PinyinSearch.pinyinOf('支'))
        assertEquals("fu", PinyinSearch.pinyinOf('付'))
        assertEquals("bao", PinyinSearch.pinyinOf('宝'))
        assertEquals("teng", PinyinSearch.pinyinOf('腾'))
        assertEquals("xun", PinyinSearch.pinyinOf('讯'))
        assertEquals("yun", PinyinSearch.pinyinOf('云'))
        assertEquals("a", PinyinSearch.pinyinOf('阿'))
        assertEquals("li", PinyinSearch.pinyinOf('里'))
        assertEquals("wei", PinyinSearch.pinyinOf('微'))
        assertEquals("xin", PinyinSearch.pinyinOf('信'))
    }

    @Test
    fun `二级字多音字与品牌补丁映射`() {
        assertEquals("bi", PinyinSearch.pinyinOf('哔'))
        assertEquals("li", PinyinSearch.pinyinOf('哩'))
        assertEquals("zhe", PinyinSearch.pinyinOf('喆'))
        assertEquals("xin", PinyinSearch.pinyinOf('鑫'))
        assertEquals("sheng", PinyinSearch.pinyinOf('昇'))
        assertEquals("hang", PinyinSearch.pinyinOf('行'))
    }

    @Test
    fun `声母与 ASCII 首字母`() {
        assertEquals('z', PinyinSearch.initialOf('支'))
        assertEquals('a', PinyinSearch.initialOf('阿'))
        assertEquals('a', PinyinSearch.initialOf('A'))
        assertEquals('7', PinyinSearch.initialOf('7'))
        assertNull(PinyinSearch.initialOf('!'))
    }

    @Test
    fun `非汉字或无法映射返回 null`() {
        assertNull(PinyinSearch.pinyinOf('A'))
        assertNull(PinyinSearch.pinyinOf('，'))
        assertNull(PinyinSearch.pinyinOf('①'))
    }

    // ---------- 2. 整串转换 ----------

    @Test
    fun `整串全拼忽略空白与标点`() {
        assertEquals("zhifubaoalipay", PinyinSearch.toFullPinyin("支付宝 Alipay"))
        assertEquals("weixin123", PinyinSearch.toFullPinyin("微信 123!"))
        assertEquals("tengxunyun", PinyinSearch.toFullPinyin("腾讯云"))
    }

    @Test
    fun `中文首字母`() {
        assertEquals("zfb", PinyinSearch.toInitials("支付宝"))
        assertEquals("txy", PinyinSearch.toInitials("腾讯云"))
        assertEquals("alybl", PinyinSearch.toInitials("阿里云百炼"))
    }

    @Test
    fun `英文驼峰首字母`() {
        assertEquals("ds", PinyinSearch.toInitials("DeepSeek"))
        assertEquals("gh", PinyinSearch.toInitials("GitHub"))
        assertEquals("oa", PinyinSearch.toInitials("OpenAI"))
        assertEquals("g4", PinyinSearch.toInitials("GPT-4o"))
    }

    @Test
    fun `中英混排首字母`() {
        assertEquals("zfba", PinyinSearch.toInitials("支付宝 Alipay"))
        assertEquals("alyds", PinyinSearch.toInitials("阿里云 DashScope"))
    }

    // ---------- 3. 中文首字母 / 全拼检索 ----------

    @Test
    fun `按中文首字母检索`() {
        assertTrue(PinyinSearch.matches("zfb", "支付宝"))
        assertTrue(PinyinSearch.matches("txy", "腾讯云"))
        assertTrue(PinyinSearch.matches("aly", "阿里云"))
        assertTrue(PinyinSearch.matches("wx", "微信"))
        assertTrue(PinyinSearch.matches("jd", "京东"))
        assertTrue(PinyinSearch.matches("tb", "淘宝"))
        assertTrue(PinyinSearch.matches("blbl", "哔哩哔哩"))
        assertTrue(PinyinSearch.matches("bd", "百度"))
        assertTrue(PinyinSearch.matches("wyy", "网易云"))
        assertTrue(PinyinSearch.matches("gj", "工具"))
        assertTrue(PinyinSearch.matches("mm", "密码"))
        assertTrue(PinyinSearch.matches("fs", "飞书"))
        assertTrue(PinyinSearch.matches("dd", "钉钉"))
        assertTrue(PinyinSearch.matches("zpqy", "智谱清言"))
        assertTrue(PinyinSearch.matches("zp", "智谱清言"))
    }

    @Test
    fun `按全拼检索`() {
        assertTrue(PinyinSearch.matches("zhifubao", "支付宝"))
        assertTrue(PinyinSearch.matches("tengxun", "腾讯云"))
        assertTrue(PinyinSearch.matches("aliyun", "阿里云"))
        assertTrue(PinyinSearch.matches("weixin", "微信"))
        assertTrue(PinyinSearch.matches("deepseek", "DeepSeek"))
    }

    @Test
    fun `按英文驼峰首字母检索`() {
        assertTrue(PinyinSearch.matches("ds", "DeepSeek"))
        assertTrue(PinyinSearch.matches("gh", "GitHub"))
        assertTrue(PinyinSearch.matches("oa", "OpenAI"))
    }

    @Test
    fun `AI 平台首字母检索`() {
        assertTrue(PinyinSearch.matches("db", "豆包"))
        assertTrue(PinyinSearch.matches("tyqw", "通义千问"))
        assertTrue(PinyinSearch.matches("wxyy", "文心一言"))
    }

    // ---------- 4. 多字段多词与评分 ----------

    @Test
    fun `多词 AND 命中`() {
        assertEquals(
            160,
            PinyinSearch.matchScore("tx cloud", "腾讯云", "cloud.tencent.com")
        )
        assertEquals(
            130,
            PinyinSearch.matchScore("ali key", "阿里云百炼", "主力 key")
        )
        assertEquals(0, PinyinSearch.matchScore("ali missing", "阿里云百炼", "主力 key"))
    }

    @Test
    fun `标题字段优先于备注字段`() {
        assertTrue(
            PinyinSearch.matchScore("tx", "腾讯云", "") >
                PinyinSearch.matchScore("tx", "其他服务", "腾讯云账号")
        )
    }

    @Test
    fun `评分层级从精确到子序列`() {
        assertEquals(110, PinyinSearch.matchScore("支付宝", "支付宝"))
        assertEquals(95, PinyinSearch.matchScore("支付", "支付宝"))
        assertEquals(80, PinyinSearch.matchScore("付宝", "支付宝"))
        assertEquals(75, PinyinSearch.matchScore("zfb", "支付宝"))
        assertEquals(60, PinyinSearch.matchScore("zhifubao", "支付宝"))
        assertEquals(100, PinyinSearch.matchScore("支付宝", "其他", "支付宝"))
    }

    @Test
    fun `声母顺序子序列命中`() {
        assertEquals(38, PinyinSearch.matchScore("txy", "腾讯企业云"))
        assertTrue(PinyinSearch.matches("zfb", "支付宝"))
    }

    // ---------- 5. 边界 ----------

    @Test
    fun `空查询返回 1`() {
        assertEquals(1, PinyinSearch.matchScore("", "支付宝"))
        assertEquals(1, PinyinSearch.matchScore("   ", "支付宝"))
        assertEquals(1, PinyinSearch.matchScore("\t\n", "支付宝"))
        assertTrue(PinyinSearch.matches("", "支付宝"))
    }

    @Test
    fun `特殊符号与完全不匹配返回 0`() {
        assertEquals(0, PinyinSearch.matchScore("@@@", "支付宝"))
        assertEquals(0, PinyinSearch.matchScore("zzz", "支付宝"))
        assertEquals(0, PinyinSearch.matchScore("notfound", "腾讯云"))
        assertFalse(PinyinSearch.matches("zzz", "支付宝"))
    }

    @Test
    fun `中英混排字段可分别用拼音与英文首字母命中`() {
        assertTrue(PinyinSearch.matches("aly", "阿里云 DashScope"))
        assertTrue(PinyinSearch.matches("ds", "阿里云 DashScope"))
        assertEquals(0, PinyinSearch.matchScore("aly xyz", "阿里云 DashScope"))
    }

    @Test
    fun `空字段不会产生命中`() {
        assertEquals(0, PinyinSearch.matchScore("tx", "", null))
    }

    @Test
    fun `查询最多取前 8 个词元`() {
        assertTrue(PinyinSearch.matchScore("a b c d e f g h zzz", "abcdefgh") > 0)
    }
}
