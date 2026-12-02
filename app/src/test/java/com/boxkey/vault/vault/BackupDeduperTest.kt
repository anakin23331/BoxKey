package com.boxkey.vault.vault

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 备份时间戳回退 + 合并导入去重指纹（v0.13）。
 *
 * 这两组纯函数直接决定两件用户可感知的事实：
 * 1. 老版本（v0.11/v0.12）备份恢复后不会把「最近使用 / 最近更新」排序清成一片；
 * 2. 合并导入既不能漏掉新条目，也不能把已存在的条目重复插入一份。
 *
 * 因此把它们抽在 [BackupPayloadHelper] 里，用纯 JVM 测试锁死边界行为。
 */
class BackupDeduperTest {

    private val now = 1_800_000_000_000L

    private fun resolve(json: String) = BackupPayloadHelper.resolveTimestamps(JSONObject(json), now)

    // ---------- 时间戳保留与回退 ----------

    @Test
    fun `完整时间戳精确还原`() {
        val ts = resolve("""{"createdAt":100,"updatedAt":200,"lastUsedAt":300}""")
        assertEquals(100L, ts.createdAt)
        assertEquals(200L, ts.updatedAt)
        assertEquals(300L, ts.lastUsedAt)
    }

    @Test
    fun `老版本备份缺三个时间戳时回退为 now now 0`() {
        val ts = resolve("""{"title":"老备份里的账号","username":"u","password":"p"}""")
        assertEquals(now, ts.createdAt)
        assertEquals(now, ts.updatedAt)
        assertEquals(0L, ts.lastUsedAt)
    }

    @Test
    fun `只有 createdAt 时 updatedAt 回退为 createdAt`() {
        val ts = resolve("""{"createdAt":5000}""")
        assertEquals(5000L, ts.createdAt)
        assertEquals(5000L, ts.updatedAt)
        assertEquals(0L, ts.lastUsedAt)
    }

    @Test
    fun `负数 lastUsedAt 被夹到 0`() {
        val ts = resolve("""{"createdAt":1,"updatedAt":2,"lastUsedAt":-9}""")
        assertEquals(1L, ts.createdAt)
        assertEquals(2L, ts.updatedAt)
        assertEquals(0L, ts.lastUsedAt)
    }

    // ---------- 账号指纹 ----------

    @Test
    fun `账号同标题同用户名同密码命中并忽略首尾空白`() {
        val a = BackupPayloadHelper.accountKey("  GitHub ", " octocat ", "S3cret!")
        val b = BackupPayloadHelper.accountKey("GitHub", "octocat", "S3cret!")
        assertEquals(a, b)
    }

    @Test
    fun `账号密码大小写不同不误判为重复`() {
        val a = BackupPayloadHelper.accountKey("GitHub", "octocat", "S3cret!")
        val b = BackupPayloadHelper.accountKey("GitHub", "octocat", "s3cret!")
        assertNotEquals(a, b)
    }

    // ---------- AI 配置指纹 ----------

    @Test
    fun `AI 配置忽略 BaseURL 末尾斜杠与 Key 顺序`() {
        val a = BackupPayloadHelper.aiConfigKey(
            "OpenAI",
            "https://api.example.com/v1/",
            listOf("sk-aaa", "sk-bbb")
        )
        val b = BackupPayloadHelper.aiConfigKey(
            "  OpenAI ",
            "https://api.example.com/v1",
            listOf(" sk-bbb ", "sk-aaa")
        )
        assertEquals(a, b)
    }

    @Test
    fun `AI 配置 Key 不同则指纹不同`() {
        val a = BackupPayloadHelper.aiConfigKey("OpenAI", "https://api.example.com/v1", listOf("sk-aaa"))
        val b = BackupPayloadHelper.aiConfigKey("OpenAI", "https://api.example.com/v1", listOf("sk-bbb"))
        assertNotEquals(a, b)
    }

    // ---------- 提示词指纹 ----------

    @Test
    fun `提示词同标题同类型同内容命中`() {
        val a = BackupPayloadHelper.promptKey(
            "写文案",
            "regular",
            listOf("开场" to "你好", "结尾" to "谢谢"),
            listOf("风格" to "正式")
        )
        val b = BackupPayloadHelper.promptKey(
            " 写文案 ",
            " REGULAR ",
            listOf("结尾" to "谢谢", "开场" to "你好"),
            listOf("风格" to "正式")
        )
        assertEquals(a, b)
    }

    @Test
    fun `提示词内容不同不误判为重复`() {
        val a = BackupPayloadHelper.promptKey(
            "写文案",
            "REGULAR",
            listOf("开场" to "你好"),
            emptyList()
        )
        val b = BackupPayloadHelper.promptKey(
            "写文案",
            "REGULAR",
            listOf("开场" to "再见"),
            emptyList()
        )
        assertNotEquals(a, b)
    }

    // ---------- TOTP 指纹 ----------

    @Test
    fun `TOTP 密钥带空格横杠小写与填充仍命中同一指纹`() {
        val a = BackupPayloadHelper.totpKey(
            "GitHub",
            "User@Example.com",
            "JBSW Y3DP-EHPK 3PXP===="
        )
        val b = BackupPayloadHelper.totpKey(
            " github ",
            "user@example.com",
            "JBSWY3DPEHPK3PXP"
        )
        assertEquals(a, b)
    }

    @Test
    fun `TOTP 密钥不同则指纹不同`() {
        val a = BackupPayloadHelper.totpKey("GitHub", "user", "JBSWY3DPEHPK3PXP")
        val b = BackupPayloadHelper.totpKey("GitHub", "user", "KRSXG5CTMVRXEZLU")
        assertNotEquals(a, b)
    }

    // ---------- 兼容性 ----------

    @Test
    fun `ImportSummary 老的四参数构造仍然可用且 skipped 默认 0`() {
        val summary = BackupManager.ImportSummary(
            accounts = 1,
            aiConfigs = 2,
            prompts = 3,
            totps = 4
        )
        assertEquals(0, summary.skipped)
    }
}
