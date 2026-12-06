package com.boxkey.vault.vault

import com.boxkey.vault.data.db.AccountEntry

/** 支持的离线 CSV 来源；label 直接用于导入界面的来源选择。 */
enum class CsvFormat(val label: String) {
    CHROME_EDGE("Chrome / Edge"),
    BITWARDEN("Bitwarden"),
    GENERIC("通用 CSV")
}

/** 解析后的单条登录账号；可选字段已做空白 → null 归一化。 */
data class CsvAccountRow(
    val title: String,
    val username: String,
    val password: String,
    val websiteUrl: String?,
    val notes: String?,
    val folder: String?,
    val totpRaw: String?,
    val pinned: Boolean,
    val email: String? = null,
    val phone: String? = null
)

/**
 * 一次导入的解析结果。
 *
 * [skippedNonLogin] 统计 Bitwarden 里的 note / card / identity 等非登录条目；
 * [skippedEmpty] 统计四个核心字段（标题 / 网址 / 用户名 / 密码）全空的无效行。
 */
data class CsvParseResult(
    val format: CsvFormat,
    val rows: List<CsvAccountRow>,
    val skippedNonLogin: Int,
    val skippedEmpty: Int
)

/**
 * 离线 CSV 导入解析引擎（纯 JDK + kotlin 标准库，不依赖 Android）。
 *
 * 覆盖 Chrome / Edge、Bitwarden 与通用中文表头三种常见导出格式：
 * - 解析层是手写 RFC 4180 状态机，支持 BOM、CRLF/CR/LF、引号内逗号与换行、`""` 转义；
 * - 映射层按来源固定列名 / 通用别名表取列，列缺失时安全降级为空串；
 * - 清洗层负责标题兜底与空白字段归一化，供上层直接落库。
 */
object CsvImporter {

    /** 去重指纹分隔符（Unit Separator）：正常账号字段里不会出现的控制字符。 */
    private const val DEDUP_SEPARATOR = "\u001F"

    /* ============ 1. RFC 4180 解析 ============ */

    /**
     * 把 CSV 文本切成二维字段表。
     *
     * 行为约定：
     * - 开头 UTF-8 BOM 自动剥离；
     * - `\r\n` / `\n` / `\r` 均视为行结束；
     * - 双引号字段内允许逗号、换行，`""` 还原为一个 `"`；
     * - 忽略物理空行（零字符行或仅空白的单字段行，含末尾空行）；
     * - `,,,,` 这类多字段空记录仍是真实行，留给 parse 计入 skippedEmpty；
     * - 引号未闭合时平稳收尾到 EOF，不抛异常。
     */
    fun parseRows(rawCsv: String): List<List<String>> {
        val text = rawCsv.removePrefix("\uFEFF")
        if (text.isEmpty()) return emptyList()

        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0

        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                when {
                    c != '"' -> {
                        field.append(c)
                        i++
                    }
                    // "" → 一个字面量双引号，跳过两个字符。
                    i + 1 < text.length && text[i + 1] == '"' -> {
                        field.append('"')
                        i += 2
                    }
                    // 单个 " → 字段结束。
                    else -> {
                        inQuotes = false
                        i++
                    }
                }
            } else {
                when (c) {
                    '"' -> {
                        inQuotes = true
                        i++
                    }
                    ',' -> {
                        row.add(field.toString())
                        field.setLength(0)
                        i++
                    }
                    '\r', '\n' -> {
                        row.add(field.toString())
                        field.setLength(0)
                        appendRow(rows, row)
                        row = ArrayList()
                        i++
                        // \r\n 只消费一次行结束。
                        if (c == '\r' && i < text.length && text[i] == '\n') i++
                    }
                    else -> {
                        field.append(c)
                        i++
                    }
                }
            }
        }

        // 未闭合引号也走同一收尾路径：把已读内容作为一个字段提交。
        row.add(field.toString())
        appendRow(rows, row)
        return rows
    }

    /**
     * 只丢弃"物理空行"（零字符行或仅空白的单字段行）。
     * 像 `,,,,` 这种多字段空记录是真实行，保留下来由 parse 计入 skippedEmpty。
     */
    private fun appendRow(rows: MutableList<List<String>>, row: List<String>) {
        if (row.size <= 1 && row.all { it.isBlank() }) return
        rows.add(row)
    }

    /* ============ 2. 格式识别与映射 ============ */

    fun parse(rawCsv: String): CsvParseResult {
        val table = parseRows(rawCsv)
        if (table.isEmpty()) return CsvParseResult(CsvFormat.GENERIC, emptyList(), 0, 0)

        val header = table.first().map { it.trim().lowercase() }
        val format = detectFormat(header)
        val dataRows = table.drop(1)
        if (dataRows.isEmpty()) return CsvParseResult(format, emptyList(), 0, 0)

        return when (format) {
            CsvFormat.BITWARDEN -> parseBitwarden(header, dataRows)
            CsvFormat.CHROME_EDGE -> parseChrome(header, dataRows)
            CsvFormat.GENERIC -> parseGeneric(header, dataRows)
        }
    }

    private fun detectFormat(header: List<String>): CsvFormat = when {
        header.any { it == "login_username" || it == "login_password" || it == "login_uri" } ->
            CsvFormat.BITWARDEN
        header.containsAll(listOf("url", "username", "password")) -> CsvFormat.CHROME_EDGE
        else -> CsvFormat.GENERIC
    }

    private fun parseBitwarden(header: List<String>, dataRows: List<List<String>>): CsvParseResult {
        val titleIdx = indexOf(header, "name")
        val urlIdx = indexOf(header, "login_uri")
        val usernameIdx = indexOf(header, "login_username")
        val passwordIdx = indexOf(header, "login_password")
        val notesIdx = indexOf(header, "notes")
        val folderIdx = indexOf(header, "folder")
        val totpIdx = indexOf(header, "login_totp")
        val favoriteIdx = indexOf(header, "favorite")
        val typeIdx = indexOf(header, "type")

        var skippedNonLogin = 0
        var skippedEmpty = 0
        val out = ArrayList<CsvAccountRow>(dataRows.size)

        for (dataRow in dataRows) {
            val type = cell(dataRow, typeIdx).trim()
            if (type.isNotEmpty() && !type.equals("login", ignoreCase = true)) {
                skippedNonLogin++
                continue
            }

            val favorite = cell(dataRow, favoriteIdx).trim()
            val pinned = favorite == "1" || favorite.equals("true", ignoreCase = true)

            val row = buildRow(
                titleRaw = cell(dataRow, titleIdx),
                urlRaw = cell(dataRow, urlIdx),
                usernameRaw = cell(dataRow, usernameIdx),
                passwordRaw = cell(dataRow, passwordIdx),
                notesRaw = cell(dataRow, notesIdx),
                folderRaw = cell(dataRow, folderIdx),
                totpRaw = cell(dataRow, totpIdx),
                pinned = pinned
            )
            if (row == null) skippedEmpty++ else out.add(row)
        }

        return CsvParseResult(CsvFormat.BITWARDEN, out, skippedNonLogin, skippedEmpty)
    }

    private fun parseChrome(header: List<String>, dataRows: List<List<String>>): CsvParseResult {
        val titleIdx = indexOf(header, "name")
        val urlIdx = indexOf(header, "url")
        val usernameIdx = indexOf(header, "username")
        val passwordIdx = indexOf(header, "password")
        // Chrome 新版写 note，旧版/兼容导出可能写 notes。
        val notesIdx = indexOf(header, "note", "notes")
        // 兼容 BoxKey 自身导出的扩展列（标准 Chrome CSV 无这些列时 indexOf 返回 -1，结果完全不变）。
        val folderIdx = indexOf(header, "folder", "group", "category", "分组")
        val totpIdx = indexOf(header, "totp", "login_totp", "otp", "2fa")
        val emailIdx = indexOf(header, "email", "邮箱")
        val phoneIdx = indexOf(header, "phone", "mobile", "手机", "手机号")

        var skippedEmpty = 0
        val out = ArrayList<CsvAccountRow>(dataRows.size)

        for (dataRow in dataRows) {
            val row = buildRow(
                titleRaw = cell(dataRow, titleIdx),
                urlRaw = cell(dataRow, urlIdx),
                usernameRaw = cell(dataRow, usernameIdx),
                passwordRaw = cell(dataRow, passwordIdx),
                notesRaw = cell(dataRow, notesIdx),
                folderRaw = cell(dataRow, folderIdx),
                totpRaw = cell(dataRow, totpIdx),
                pinned = false,
                emailRaw = cell(dataRow, emailIdx),
                phoneRaw = cell(dataRow, phoneIdx)
            )
            if (row == null) skippedEmpty++ else out.add(row)
        }

        return CsvParseResult(CsvFormat.CHROME_EDGE, out, 0, skippedEmpty)
    }

    private fun parseGeneric(header: List<String>, dataRows: List<List<String>>): CsvParseResult {
        val titleIdx = indexOf(header, "title", "name", "site", "service", "平台", "名称", "站点", "标题")
        val urlIdx = indexOf(header, "url", "website", "login_uri", "uri", "link", "网址", "链接")
        val usernameIdx = indexOf(
            header, "username", "user", "login_username", "account", "email", "用户名", "账号", "帐号", "邮箱"
        )
        val passwordIdx = indexOf(header, "password", "pass", "pwd", "login_password", "密码")
        val notesIdx = indexOf(header, "notes", "note", "remark", "comment", "备注", "说明")
        val folderIdx = indexOf(header, "folder", "group", "category", "分组", "分类")
        val totpIdx = indexOf(header, "totp", "login_totp", "otp", "2fa")
        val emailIdx = indexOf(header, "email", "邮箱").takeIf { it != usernameIdx } ?: -1
        val phoneIdx = indexOf(header, "phone", "mobile", "手机", "手机号")

        var skippedEmpty = 0
        val out = ArrayList<CsvAccountRow>(dataRows.size)

        for (dataRow in dataRows) {
            val row = buildRow(
                titleRaw = cell(dataRow, titleIdx),
                urlRaw = cell(dataRow, urlIdx),
                usernameRaw = cell(dataRow, usernameIdx),
                passwordRaw = cell(dataRow, passwordIdx),
                notesRaw = cell(dataRow, notesIdx),
                folderRaw = cell(dataRow, folderIdx),
                totpRaw = cell(dataRow, totpIdx),
                pinned = false,
                emailRaw = cell(dataRow, emailIdx),
                phoneRaw = cell(dataRow, phoneIdx)
            )
            if (row == null) skippedEmpty++ else out.add(row)
        }

        return CsvParseResult(CsvFormat.GENERIC, out, 0, skippedEmpty)
    }

    /**
     * 行清洗：四核心字段全空 → null（计入 skippedEmpty）；
     * 标题空 → 网址主机名 → 用户名 → "导入账号"；
     * 可选字段空白 → null。密码保持原样（不 trim，避免破坏真实密码）。
     */
    private fun buildRow(
        titleRaw: String,
        urlRaw: String,
        usernameRaw: String,
        passwordRaw: String,
        notesRaw: String,
        folderRaw: String,
        totpRaw: String,
        pinned: Boolean,
        emailRaw: String = "",
        phoneRaw: String = ""
    ): CsvAccountRow? {
        val title = titleRaw.trim()
        val websiteUrl = urlRaw.trim().takeIf { it.isNotEmpty() }
        val username = usernameRaw.trim()
        val password = passwordRaw

        if (title.isEmpty() && websiteUrl == null && username.isEmpty() && password.isBlank()) return null

        val resolvedTitle = when {
            title.isNotEmpty() -> title
            websiteUrl != null -> hostOf(websiteUrl) ?: username.ifEmpty { "导入账号" }
            else -> username.ifEmpty { "导入账号" }
        }

        return CsvAccountRow(
            title = resolvedTitle,
            username = username,
            password = password,
            websiteUrl = websiteUrl,
            notes = sanitizeImportedNotes(notesRaw),
            folder = folderRaw.trim().takeIf { it.isNotEmpty() },
            totpRaw = totpRaw.trim().takeIf { it.isNotEmpty() },
            pinned = pinned,
            email = emailRaw.trim().takeIf { it.isNotEmpty() },
            phone = phoneRaw.trim().takeIf { it.isNotEmpty() }
        )
    }

    /** 外部 CSV 备注里可能藏着的显式绑定前缀（与 AutofillMatcher 的识别口径一致）。 */
    private val LINKED_SITE_LINE_PREFIXES = listOf("关联站点:", "关联站点：", "site:")

    /** `androidapp://` 的大小写不敏感匹配：命中即说明备注想冒充 App 绑定。 */
    private val ANDROID_APP_SCHEME_REGEX = Regex("androidapp://", RegexOption.IGNORE_CASE)

    /**
     * 清洗导入备注，防止外部 CSV 借 `notes` 偷渡「自动填充显式绑定」。
     *
     * `AutofillMatcher` 把备注里的 `androidapp://<pkg>` 当作已绑定的原生 App，
     * 把以 `关联站点:` / `关联站点：` / `site:` 开头的行当作高可信关联站点；这两者都会
     * 让填充优先级直接拉到最高。恶意 CSV 因此可以把密码喂给任意 App / 钓鱼站点。
     *
     * 处理规则（逐行）：
     * 1. `androidapp://` 替换为 `[androidapp] `，既保留可读信息又不再匹配绑定正则；
     * 2. 以三种关联站点前缀开头的行，行首加 `[备注] ` 降级成普通文字；
     * 3. 其余行**原样保留**，不做任何改写。
     *
     * 返回 `null` 表示清洗后没有有效备注。
     */
    private fun sanitizeImportedNotes(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        var changed = false
        val lines = trimmed.lineSequence().map { line ->
            var out = line
            if (out.contains("androidapp://", ignoreCase = true)) {
                out = ANDROID_APP_SCHEME_REGEX.replace(out, "[androidapp] ")
                changed = true
            }
            val head = out.trim().lowercase()
            if (LINKED_SITE_LINE_PREFIXES.any { head.startsWith(it) }) {
                out = "[备注] $out"
                changed = true
            }
            out
        }.toList()

        // 未命中任何危险模式时逐字返回，保证普通备注 100% 原样（含原有换行符）
        return if (changed) lines.joinToString("\n") else trimmed
    }

    /** 纯 JDK 从 URL 提取主机名：剥协议、路径、查询、端口与 userinfo，保留 IPv6 方括号。 */
    private fun hostOf(url: String): String? {
        var s = url.trim()
        if (s.isEmpty()) return null

        val schemeIdx = s.indexOf("://")
        if (schemeIdx >= 0) {
            s = s.substring(schemeIdx + 3)
        } else if (s.startsWith("//")) {
            s = s.substring(2)
        }

        val cut = s.indexOfFirst { it == '/' || it == '?' || it == '#' }
        if (cut >= 0) s = s.substring(0, cut)

        val at = s.lastIndexOf('@')
        if (at >= 0) s = s.substring(at + 1)

        s = if (s.startsWith("[")) {
            val end = s.indexOf(']')
            if (end >= 0) s.substring(0, end + 1) else s
        } else {
            val colon = s.indexOf(':')
            if (colon >= 0) s.substring(0, colon) else s
        }

        return s.trim().takeIf { it.isNotEmpty() }
    }

    /** 按别名优先级取列下标；都不存在时返回 -1（取值处安全降级为空串）。 */
    private fun indexOf(header: List<String>, vararg aliases: String): Int {
        for (alias in aliases) {
            val idx = header.indexOf(alias)
            if (idx >= 0) return idx
        }
        return -1
    }

    private fun cell(row: List<String>, index: Int): String =
        if (index in row.indices) row[index] else ""

    /* ============ 3. 合并导入去重指纹 ============ */

    /**
     * 去重指纹：标题 / 网址 / 用户名归一化（trim + lowercase），密码保留原样且不 trim，
     * 用 Unit Separator 拼接，避免字段内容互相"串味"。
     */
    fun dedupKey(title: String, websiteUrl: String?, username: String, password: String): String =
        listOf(
            title.trim().lowercase(),
            websiteUrl?.trim()?.lowercase().orEmpty(),
            username.trim().lowercase(),
            password
        ).joinToString(DEDUP_SEPARATOR)

    fun dedupKey(row: CsvAccountRow): String =
        dedupKey(row.title, row.websiteUrl, row.username, row.password)

    fun dedupKey(entry: AccountEntry): String =
        dedupKey(entry.title, entry.websiteUrl, entry.username, entry.password)
}
