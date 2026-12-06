package com.boxkey.vault.vault

import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.TotpEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [CsvExporter] 的纯 JVM 契约测试：
 * 1. UTF-8 BOM + 标准列头 + CRLF + RFC 4180 转义；
 * 2. 特殊字符（逗号 / 引号 / 多行备注 / 前后空格密码）原样保留；
 * 3. `CsvExporter.export` → `CsvImporter.parse` 全字段无损往返（含分组 / 邮箱 / 手机 / 2FA）；
 * 4. 导出文件名安全清洗。
 */
class CsvExporterTest {

    @Test
    fun `导出包含 UTF-8 BOM 标准列头与 CRLF 行尾`() {
        val account = AccountEntry(
            id = 1L,
            title = "GitHub",
            username = "octocat",
            password = "pass123",
            websiteUrl = "https://github.com"
        )
        val csv = CsvExporter.export(listOf(CsvExportAccount(account)))

        assertTrue("应以 UTF-8 BOM 开头方便 Excel 正确识别中文", csv.startsWith("\uFEFF"))
        val lines = csv.removePrefix("\uFEFF").split("\r\n")
        assertEquals("name,url,username,password,note,folder,email,phone,totp", lines[0])
        assertEquals("GitHub,https://github.com,octocat,pass123,,,,,", lines[1])
    }

    @Test
    fun `RFC 4180 转义处理逗号 双引号与多行文本且密码绝不 trim`() {
        val account = AccountEntry(
            id = 2L,
            title = "GitHub, Inc.",
            username = "alice",
            password = "  \"p,a\"ss\n123  ",
            email = "alice@example.com",
            phone = "13800138000",
            websiteUrl = "https://github.com/login",
            notes = "第一行\n第二行 \"说明\""
        )
        val totp = TotpEntry(
            id = 10L,
            issuer = "GitHub",
            account = "alice",
            secret = "JBSWY3DPEHPK3PXP",
            algorithm = "SHA1",
            digits = 6,
            period = 30
        )

        val csv = CsvExporter.export(
            listOf(
                CsvExportAccount(
                    entry = account,
                    groupName = "开发工具",
                    linkedTotp = totp
                )
            )
        )

        val parsed = CsvImporter.parse(csv)
        assertEquals(CsvFormat.CHROME_EDGE, parsed.format)
        assertEquals(1, parsed.rows.size)
        val row = parsed.rows.single()
        assertEquals("GitHub, Inc.", row.title)
        assertEquals("https://github.com/login", row.websiteUrl)
        assertEquals("alice", row.username)
        assertEquals("  \"p,a\"ss\n123  ", row.password)
        assertEquals("第一行\n第二行 \"说明\"", row.notes)
        assertEquals("开发工具", row.folder)
        assertEquals("alice@example.com", row.email)
        assertEquals("13800138000", row.phone)
        assertTrue(row.totpRaw!!.startsWith("otpauth://totp/"))
        assertTrue(row.totpRaw!!.contains("secret=JBSWY3DPEHPK3PXP"))
    }

    @Test
    fun `多账号批量导出往返保持顺序与独立关联 2FA`() {
        val a1 = AccountEntry(
            id = 1L,
            title = "网易邮箱",
            username = "work@163.com",
            password = "pw1",
            websiteUrl = "https://mail.163.com"
        )
        val a2 = AccountEntry(
            id = 2L,
            title = "网易邮箱 - 个人",
            username = "home@yeah.net",
            password = "pw2",
            websiteUrl = "https://yeah.net",
            notes = "常用小号"
        )
        val t1 = TotpEntry(
            id = 5L,
            issuer = "网易邮箱",
            account = "work@163.com",
            secret = "JBSWY3DPEHPK3PXP"
        )

        val csv = CsvExporter.export(
            listOf(
                CsvExportAccount(a1, groupName = "邮箱", linkedTotp = t1),
                CsvExportAccount(a2, groupName = "邮箱", linkedTotp = null)
            )
        )
        val parsed = CsvImporter.parse(csv)
        assertEquals(2, parsed.rows.size)
        assertEquals("work@163.com", parsed.rows[0].username)
        assertTrue(parsed.rows[0].totpRaw!!.contains("JBSWY3DPEHPK3PXP"))
        assertEquals("home@yeah.net", parsed.rows[1].username)
        assertNull(parsed.rows[1].totpRaw)
        assertEquals("常用小号", parsed.rows[1].notes)
    }

    @Test
    fun `损坏的 TOTP 密钥不会中断导出`() {
        val account = AccountEntry(id = 1L, title = "Demo", username = "u", password = "p")
        val badTotp = TotpEntry(id = 1L, issuer = "Demo", account = "u", secret = "!!!")

        val csv = CsvExporter.export(listOf(CsvExportAccount(account, linkedTotp = badTotp)))
        val parsed = CsvImporter.parse(csv)
        assertEquals(1, parsed.rows.size)
        assertNull(parsed.rows.single().totpRaw)
    }

    @Test
    fun `文件名清洗非法字符并区分单号与批量`() {
        assertEquals(
            "boxkey-网易邮箱_工作-20261206-143000.csv",
            CsvExporter.buildFileName("网易邮箱 / 工作:*?", 1, "20261206-143000")
        )
        assertEquals(
            "boxkey-GitHub-5accounts-20261206-143000.csv",
            CsvExporter.buildFileName("GitHub", 5, "20261206-143000")
        )
        assertEquals(
            "boxkey-account-20261206.csv",
            CsvExporter.buildFileName("   ", 1, "20261206")
        )
    }
}
