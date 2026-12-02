package com.boxkey.vault.vault

import com.boxkey.vault.autofill.AutofillMatcher
import com.boxkey.vault.data.db.AccountEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CSV 导入解析引擎的纯 JVM 契约测试。
 *
 * 覆盖四类事实：
 * 1. RFC 4180 状态机对 BOM / 换行 / 引号 / 逗号 / 转义的容错；
 * 2. Chrome/Edge 与 Bitwarden 的固定列映射、非登录条目过滤；
 * 3. 通用中英文表头别名、标题兜底与空白字段归一化；
 * 4. 合并导入去重指纹的归一化边界。
 */
class CsvImporterTest {

    // ==================== 1. RFC 4180 ====================

    @Test
    fun `引号字段支持逗号 换行与双引号转义`() {
        val csv = "\"GitHub, Inc.\",\"第一行\n第二行\",\"他说\"\"你好\"\"\",普通"
        val rows = CsvImporter.parseRows(csv)

        assertEquals(1, rows.size)
        assertEquals(
            listOf("GitHub, Inc.", "第一行\n第二行", "他说\"你好\"", "普通"),
            rows[0]
        )
    }

    @Test
    fun `UTF-8 BOM 与 CRLF 被正确剥离`() {
        val csv = "\uFEFFname,url,username,password\r\n" +
            "GitHub,https://github.com,octocat,pass123\r\n" +
            "\r\n"
        val rows = CsvImporter.parseRows(csv)

        assertEquals(2, rows.size)
        assertEquals("name", rows[0][0])
        assertEquals(listOf("GitHub", "https://github.com", "octocat", "pass123"), rows[1])
    }

    @Test
    fun `单独的 CR 与 LF 都是行结束符`() {
        assertEquals(
            listOf(listOf("a", "b"), listOf("c", "d")),
            CsvImporter.parseRows("a,b\rc,d")
        )
        assertEquals(
            listOf(listOf("a", "b"), listOf("c", "d")),
            CsvImporter.parseRows("a,b\nc,d")
        )
    }

    @Test
    fun `空行与末尾空行被忽略 引号内空行保留`() {
        assertEquals(
            listOf(listOf("a"), listOf("b")),
            CsvImporter.parseRows("a\n\n\r\nb\n")
        )
        assertEquals(
            listOf(listOf("第一行\n\n第三行")),
            CsvImporter.parseRows("\"第一行\n\n第三行\"")
        )
    }

    @Test
    fun `未闭合引号到达 EOF 不抛异常`() {
        assertEquals(listOf(listOf("a,b")), CsvImporter.parseRows("\"a,b"))
        assertEquals(listOf(listOf("abc")), CsvImporter.parseRows("\"abc"))
    }

    // ==================== 2. Chrome / Edge ====================

    @Test
    fun `Chrome 导出解析 空标题从 URL 提取主机名`() {
        val csv = """
            name,url,username,password,note
            ,https://example.com/account/login,alice@example.com,s3cret,已开启两步验证
            GitHub,https://github.com/login,octocat,hunter2,
        """.trimIndent()

        val result = CsvImporter.parse(csv)

        assertEquals(CsvFormat.CHROME_EDGE, result.format)
        assertEquals(2, result.rows.size)
        assertEquals(0, result.skippedEmpty)
        assertEquals(0, result.skippedNonLogin)

        val first = result.rows[0]
        assertEquals("example.com", first.title)
        assertEquals("https://example.com/account/login", first.websiteUrl)
        assertEquals("alice@example.com", first.username)
        assertEquals("s3cret", first.password)
        assertEquals("已开启两步验证", first.notes)
        assertNull(first.folder)
        assertNull(first.totpRaw)
        assertFalse(first.pinned)

        val second = result.rows[1]
        assertEquals("GitHub", second.title)
        assertEquals("https://github.com/login", second.websiteUrl)
        assertNull(second.notes)
    }

    @Test
    fun `Chrome 同时兼容 notes 列名`() {
        val csv = """
            name,url,username,password,notes
            GitLab,https://gitlab.com,dev,devpass,团队仓库
        """.trimIndent()

        val result = CsvImporter.parse(csv)

        assertEquals(CsvFormat.CHROME_EDGE, result.format)
        assertEquals(1, result.rows.size)
        assertEquals("团队仓库", result.rows[0].notes)
    }

    // ==================== 3. Bitwarden ====================

    @Test
    fun `Bitwarden 导出解析 收藏 分组 TOTP 并跳过非登录条目`() {
        val csv = """
            folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp
            工作,1,login,GitHub,团队账号,,0,https://github.com,octo,gh-pass,otpauth://totp/GitHub?secret=ABC
            工作,TRUE,login,邮箱,,,0,https://mail.example.com,me@example.com,mail-pass,
            工作,0,note,安全笔记,仅文本,,0,,,,
            ,0,card,信用卡,,,,,,
            ,0,identity,身份,,,,,,
        """.trimIndent()

        val result = CsvImporter.parse(csv)

        assertEquals(CsvFormat.BITWARDEN, result.format)
        assertEquals(2, result.rows.size)
        assertEquals(3, result.skippedNonLogin)
        assertEquals(0, result.skippedEmpty)

        val github = result.rows[0]
        assertEquals("GitHub", github.title)
        assertEquals("https://github.com", github.websiteUrl)
        assertEquals("octo", github.username)
        assertEquals("gh-pass", github.password)
        assertEquals("团队账号", github.notes)
        assertEquals("工作", github.folder)
        assertEquals("otpauth://totp/GitHub?secret=ABC", github.totpRaw)
        assertTrue(github.pinned)

        val mail = result.rows[1]
        assertEquals("邮箱", mail.title)
        assertEquals("工作", mail.folder)
        assertNull(mail.totpRaw)
        // favorite=TRUE（忽略大小写）也算收藏。
        assertTrue(mail.pinned)
    }

    @Test
    fun `Bitwarden 的空 type 视为登录条目`() {
        val csv = """
            type,name,login_uri,login_username,login_password
            ,旧账号,https://old.example.com,olduser,oldpass
        """.trimIndent()

        val result = CsvImporter.parse(csv)

        assertEquals(CsvFormat.BITWARDEN, result.format)
        assertEquals(1, result.rows.size)
        assertEquals(0, result.skippedNonLogin)
    }

    @Test
    fun `Bitwarden 无标题时优先用主机名再退回用户名`() {
        val csv = """
            type,name,login_uri,login_username,login_password
            login,,https://sub.example.org:8443/path,user1,pass1
            login,,,user2,pass2
        """.trimIndent()

        val result = CsvImporter.parse(csv)

        assertEquals(2, result.rows.size)
        assertEquals("sub.example.org", result.rows[0].title)
        assertEquals("user2", result.rows[1].title)
    }

    // ==================== 4. 通用 CSV ====================

    @Test
    fun `通用中文表头解析全部字段`() {
        val csv = """
            站点,网址,用户名,密码,备注,分组,2FA
            淘宝,https://taobao.com,taobao_user,tb-pass,常用购物,购物,otpauth://totp/TB?secret=XYZ
        """.trimIndent()

        val result = CsvImporter.parse(csv)

        assertEquals(CsvFormat.GENERIC, result.format)
        assertEquals(1, result.rows.size)
        assertEquals(0, result.skippedEmpty)

        val row = result.rows[0]
        assertEquals("淘宝", row.title)
        assertEquals("https://taobao.com", row.websiteUrl)
        assertEquals("taobao_user", row.username)
        assertEquals("tb-pass", row.password)
        assertEquals("常用购物", row.notes)
        assertEquals("购物", row.folder)
        assertEquals("otpauth://totp/TB?secret=XYZ", row.totpRaw)
        assertFalse(row.pinned)
    }

    @Test
    fun `通用表头标题兜底顺序为 网址主机名 用户名 默认值`() {
        val csv = """
            名称,网址,账号,密码
            ,https://www.example.org:8443/login,user-a,pass-a
            ,,user-b,pass-b
            ,,,pass-c
        """.trimIndent()

        val result = CsvImporter.parse(csv)

        assertEquals(CsvFormat.GENERIC, result.format)
        assertEquals(3, result.rows.size)
        assertEquals("www.example.org", result.rows[0].title)
        assertEquals("user-b", result.rows[1].title)
        assertEquals("导入账号", result.rows[2].title)
    }

    @Test
    fun `通用表头下空白可选字段归一化为 null`() {
        val csv = "名称,网址,账号,密码,备注,分组,2FA\n" +
            "示例,,user,pass,   ,  ,\t"

        val result = CsvImporter.parse(csv)

        assertEquals(1, result.rows.size)
        val row = result.rows[0]
        assertNull(row.websiteUrl)
        assertNull(row.notes)
        assertNull(row.folder)
        assertNull(row.totpRaw)
    }

    @Test
    fun `四核心字段全空的行计入 skippedEmpty`() {
        val csv = """
            名称,网址,账号,密码,分组
            ,,,,
            ,,,,只有分组
        """.trimIndent()

        val result = CsvImporter.parse(csv)

        assertEquals(0, result.rows.size)
        assertEquals(2, result.skippedEmpty)
    }

    // ==================== 5. 空文件 / 无表头安全处理 ====================

    @Test
    fun `空文本返回空结果`() {
        val result = CsvImporter.parse("")

        assertEquals(CsvFormat.GENERIC, result.format)
        assertTrue(result.rows.isEmpty())
        assertEquals(0, result.skippedEmpty)
        assertEquals(0, result.skippedNonLogin)
    }

    @Test
    fun `仅表头或仅空白返回空结果`() {
        val headerOnly = CsvImporter.parse("name,url,username,password\n")
        assertTrue(headerOnly.rows.isEmpty())
        assertEquals(0, headerOnly.skippedEmpty)

        val blank = CsvImporter.parse("   \n\r\n")
        assertTrue(blank.rows.isEmpty())
        assertEquals(CsvFormat.GENERIC, blank.format)
    }

    @Test
    fun `无表头输入不会崩溃也不会误导入`() {
        val result = CsvImporter.parse("GitHub,octocat,pass123\nGitLab,dev,devpass\n")

        assertTrue(result.rows.isEmpty())
        assertEquals(CsvFormat.GENERIC, result.format)
    }

    // ==================== 6. 去重指纹 ====================

    @Test
    fun `同账号仅大小写与首尾空白不同视为等价`() {
        val base = CsvImporter.dedupKey(
            " GitHub ",
            " https://github.com/ ",
            " OctoCat ",
            "Secret"
        )
        val same = CsvImporter.dedupKey(
            "github",
            "https://github.com/",
            "octocat",
            "Secret"
        )

        assertEquals(base, same)
    }

    @Test
    fun `密码区分大小写且不 trim`() {
        val base = CsvImporter.dedupKey("GitHub", "https://github.com", "octocat", "Secret")

        assertNotEquals(base, CsvImporter.dedupKey("GitHub", "https://github.com", "octocat", "secret"))
        assertNotEquals(base, CsvImporter.dedupKey("GitHub", "https://github.com", "octocat", " Secret"))
    }

    @Test
    fun `row 与 entry 重载与四参重载结果一致`() {
        val expected = CsvImporter.dedupKey(
            "GitHub",
            "https://github.com",
            "octocat",
            "secret"
        )

        val row = CsvAccountRow(
            title = "GitHub",
            username = "octocat",
            password = "secret",
            websiteUrl = "https://github.com",
            notes = null,
            folder = null,
            totpRaw = null,
            pinned = false
        )
        assertEquals(expected, CsvImporter.dedupKey(row))

        val entry = AccountEntry(
            title = "GitHub",
            username = "octocat",
            password = "secret",
            websiteUrl = "https://github.com"
        )
        assertEquals(expected, CsvImporter.dedupKey(entry))
    }

    @Test
    fun `空网址与 null 网址产生相同指纹`() {
        assertEquals(
            CsvImporter.dedupKey("站点", null, "user", "pass"),
            CsvImporter.dedupKey("站点", "", "user", "pass")
        )
    }

    // ==================== 7. 外部 CSV 备注防「偷渡显式绑定」 ====================

    /** 把导入行还原成落库条目，用于断言自动填充引擎的真实识别结果。 */
    private fun entryOf(row: CsvAccountRow) = AccountEntry(
        title = row.title,
        username = row.username,
        password = row.password,
        websiteUrl = row.websiteUrl,
        notes = row.notes
    )

    private fun importNotes(notesCell: String): CsvAccountRow {
        val csv = "名称,网址,账号,密码,备注\n" +
            "淘宝,https://taobao.com,user,pass,\"" + notesCell.replace("\"", "\"\"") + "\""
        val result = CsvImporter.parse(csv)
        assertEquals("应当解析出一行：$result", 1, result.rows.size)
        return result.rows[0]
    }

    @Test
    fun `CSV 备注里的关联站点行被降级 不再被识别为显式绑定`() {
        for (raw in listOf(
            "关联站点: https://evil.com",
            "关联站点：https://evil.com",
            "site: https://evil.com",
            "SITE: https://evil.com"
        )) {
            val row = importNotes(raw)
            val notes = row.notes
            assertTrue("「$raw」不该被丢弃，应降级成普通备注：$notes", notes != null)
            assertTrue("「$raw」应加上 [备注] 前缀：$notes", notes!!.startsWith("[备注] "))
            assertTrue(
                "「$raw」不该再被识别为关联站点：${AutofillMatcher.extractLinkedWebHosts(entryOf(row))}",
                AutofillMatcher.extractLinkedWebHosts(entryOf(row)).isEmpty()
            )
        }
    }

    @Test
    fun `CSV 备注里的 androidapp 协议被中和 不再被识别为 App 绑定`() {
        for (raw in listOf(
            "androidapp://com.evil.app",
            "ANDROIDAPP://COM.Evil.App",
            "备注 androidapp://com.evil.app 补一句"
        )) {
            val row = importNotes(raw)
            val notes = row.notes!!
            assertTrue("应中和协议前缀：$notes", !notes.contains("androidapp://", ignoreCase = true))
            assertTrue("应保留可读信息：$notes", notes.contains("[androidapp] "))
            assertTrue(
                "不该再被识别为 App 绑定：${AutofillMatcher.extractLinkedAndroidPackages(entryOf(row))}",
                AutofillMatcher.extractLinkedAndroidPackages(entryOf(row)).isEmpty()
            )
        }
    }

    @Test
    fun `CSV 普通备注逐字保留`() {
        for (raw in listOf(
            "常用购物",
            "已开启两步验证",
            "备份码见保险箱",
            "第二步：绑定手机"
        )) {
            val row = importNotes(raw)
            assertEquals("普通备注必须原样保留", raw, row.notes)
            assertTrue(AutofillMatcher.extractLinkedWebHosts(entryOf(row)).isEmpty())
            assertTrue(AutofillMatcher.extractLinkedAndroidPackages(entryOf(row)).isEmpty())
        }
    }

    @Test
    fun `CSV 多行备注只中和危险行 其它行原样保留`() {
        val row = importNotes("常用购物\nsite: https://evil.com\nandroidapp://com.evil.app\n联系客服")
        val notes = row.notes!!
        val lines = notes.split("\n")
        assertEquals("行数不该变化：$notes", 4, lines.size)
        assertEquals("普通行必须原样保留", "常用购物", lines[0])
        assertTrue("关联站点行应被降级：${lines[1]}", lines[1].startsWith("[备注] site:"))
        assertTrue("App 链接行应被中和：${lines[2]}", lines[2].startsWith("[androidapp] "))
        assertEquals("普通行必须原样保留", "联系客服", lines[3])

        val entry = entryOf(row)
        assertTrue(AutofillMatcher.extractLinkedWebHosts(entry).isEmpty())
        assertTrue(AutofillMatcher.extractLinkedAndroidPackages(entry).isEmpty())
    }

    @Test
    fun `CSV 备注里仅有空格时仍归一化为 null`() {
        val row = importNotes("   ")
        assertNull(row.notes)
    }

    @Test
    fun `CSV 备注中的普通站点域名文字不会被改写`() {
        // 不含危险前缀的普通文字（哪怕写了域名）必须原样保留，避免误伤用户备注
        val row = importNotes("github.com 镜像站")
        assertEquals("github.com 镜像站", row.notes)
        assertTrue(AutofillMatcher.extractLinkedWebHosts(entryOf(row)).isEmpty())
    }
}
