package com.boxkey.vault.vault

import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.TotpEntry

/**
 * 待导出的单条账号载荷（纯数据快照，不依赖 Android）。
 *
 * [groupName] 为所属分组名称（未分组传 null）；
 * [linkedTotp] 为严格匹配到该账号自身的 2FA 条目（无精确关联时传 null，绝不跨账号串入）。
 */
data class CsvExportAccount(
    val entry: AccountEntry,
    val groupName: String? = null,
    val linkedTotp: TotpEntry? = null
)

/**
 * 离线明文 CSV 账号导出引擎（纯 JVM，可直接放进单元测试覆盖）。
 *
 * ## 设计原则
 * - **RFC 4180 合规**：含逗号、双引号、换行符或首尾空白敏感场景统一双引号包裹，内部 `"` 转义为 `""`，
 *   行尾使用 `\r\n`（CRLF）；
 * - **Excel / WPS 零乱码**：文件头写入 UTF-8 BOM (`\uFEFF`)，Windows / macOS Excel 双击即可正常显示中文；
 * - **与 Chrome / Edge / BoxKey 自身完全互通**：前 5 列严格采用 `name,url,username,password,note` 标准列，
 *   后续追加 `folder,email,phone,totp` 扩展列，既可直接导入主流浏览器，也能无损回导密盒自身；
 * - **密码原样保留**：绝不 trim 或改写密码内容。
 */
object CsvExporter {

    private const val UTF8_BOM = "\uFEFF"
    private const val CRLF = "\r\n"

    /** 标准表头：前 5 列对齐 Chrome/Edge，后 4 列保留分组、邮箱、手机号与 otpauth:// 2FA URI。 */
    val HEADERS: List<String> = listOf(
        "name",
        "url",
        "username",
        "password",
        "note",
        "folder",
        "email",
        "phone",
        "totp"
    )

    private val INVALID_FILE_CHARS = Regex("""[\\/:*?"<>|\s]+""")

    /** 将账号快照列表编码为完整 CSV 文本（含 UTF-8 BOM 与表头）。 */
    fun export(accounts: List<CsvExportAccount>): String {
        val sb = StringBuilder(accounts.size * 128 + 96)
        sb.append(UTF8_BOM)
        sb.append(HEADERS.joinToString(","))
        sb.append(CRLF)

        for (item in accounts) {
            val e = item.entry
            val totpUri = item.linkedTotp?.let { buildSafeOtpAuthUri(it) }.orEmpty()
            val row = listOf(
                e.title,
                e.websiteUrl.orEmpty(),
                e.username,
                e.password,
                e.notes.orEmpty(),
                item.groupName.orEmpty(),
                e.email.orEmpty(),
                e.phone.orEmpty(),
                totpUri
            )
            row.forEachIndexed { idx, cell ->
                if (idx > 0) sb.append(',')
                sb.append(escapeCell(cell))
            }
            sb.append(CRLF)
        }
        return sb.toString()
    }

    /** RFC 4180 单格转义：出现逗号 / 双引号 / 换行时用双引号包裹并把内部 `"` 翻倍。 */
    fun escapeCell(value: String): String {
        if (value.isEmpty()) return ""
        val needsQuote = value.any { it == ',' || it == '"' || it == '\r' || it == '\n' }
        if (!needsQuote) return value
        val sb = StringBuilder(value.length + 4)
        sb.append('"')
        for (ch in value) {
            if (ch == '"') sb.append("\"\"") else sb.append(ch)
        }
        sb.append('"')
        return sb.toString()
    }

    /**
     * 生成安全、可读的 CSV 导出文件名（始终以 `.csv` 结尾）。
     *
     * 过滤所有文件系统非法字符与空白，避免 SAF 在不同机型上报错或生成奇怪文件名。
     */
    fun buildFileName(
        platformTitle: String,
        accountCount: Int,
        timestamp: String
    ): String {
        val cleanTitle = platformTitle
            .trim()
            .replace(INVALID_FILE_CHARS, "_")
            .trim('_')
            .take(24)
            .ifEmpty { "account" }
        val cleanTs = timestamp.trim().replace(INVALID_FILE_CHARS, "").ifEmpty { "export" }
        return if (accountCount > 1) {
            "boxkey-${cleanTitle}-${accountCount}accounts-${cleanTs}.csv"
        } else {
            "boxkey-${cleanTitle}-${cleanTs}.csv"
        }
    }

    private fun buildSafeOtpAuthUri(totp: TotpEntry): String = runCatching {
        TotpGenerator.buildOtpAuthUri(
            issuer = totp.issuer,
            account = totp.account,
            secret = totp.secret,
            algorithm = TotpAlgorithm.from(totp.algorithm),
            digits = totp.digits,
            period = totp.period
        )
    }.getOrDefault("")
}
