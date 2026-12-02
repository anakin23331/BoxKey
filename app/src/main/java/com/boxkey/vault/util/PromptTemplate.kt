package com.boxkey.vault.util

/**
 * 提示词变量模板引擎（纯 JDK，可被 JVM 单测直接覆盖）。
 *
 * 约定占位符形如 `{{变量名}}`：
 * - 变量名允许中英文、数字、下划线、空格等，但不得包含花括号与换行；
 * - 提取时按首次出现顺序去重，变量名两侧空白自动 trim；
 * - 渲染时未提供或值为空串的占位符原样保留，避免用户没填完就复制出残缺提示词。
 */
object PromptTemplate {

    /** 一个合法占位符在原文中的位置与 trim 后的变量名。 */
    private class Placeholder(val start: Int, val end: Int, val name: String)

    /**
     * 按首次出现顺序提取文本中所有 `{{变量名}}` 占位符。
     *
     * 变量名会 trim 首尾空白；空白占位符（如 `{{}}`、`{{   }}`）被忽略，
     * 同一变量名重复出现只保留第一次（`LinkedHashSet` 保序去重）。
     */
    fun extractVariables(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val variables = LinkedHashSet<String>()
        for (placeholder in scan(text)) variables.add(placeholder.name)
        return variables.toList()
    }

    /** 文本是否包含至少一个合法 `{{变量名}}` 占位符。 */
    fun hasVariables(text: String): Boolean = extractVariables(text).isNotEmpty()

    /**
     * 用 [values] 渲染模板。
     *
     * 每个 `{{varName}}` 以 trim 后的变量名在 [values] 中查找；未提供或值为空串时
     * 保留原占位符文本（含内部空格），防止未填完就导出残缺提示词。
     *
     * 采用「扫描 + StringBuilder 拼接」而不是 `Regex.replace(text, replacement)`：
     * 替换值中的 `$` / `\` 一律按字面量写入，不会被当成反向引用而抛异常或产生错误结果。
     */
    fun render(text: String, values: Map<String, String>): String {
        if (text.isEmpty() || values.isEmpty()) return text
        val placeholders = scan(text)
        if (placeholders.isEmpty()) return text
        val builder = StringBuilder(text.length)
        var last = 0
        for (placeholder in placeholders) {
            val value = values[placeholder.name]
            if (value.isNullOrEmpty()) continue
            builder.append(text, last, placeholder.start)
            builder.append(value)
            last = placeholder.end
        }
        if (last == 0) return text
        builder.append(text, last, text.length)
        return builder.toString()
    }

    /**
     * 从左到右扫描文本，返回所有合法占位符。
     *
     * 规则：
     * - `{{` 之后只接受非花括号、非换行字符，直到最近的 `}}`；
     * - 若中途遇到 `{`、`}`、`\r`、`\n`，该片段整体判为非法，并跳过到最近的 `}}`
     *   之后继续，避免把 `{{a{{b}}c}}` 的内层 `{{b}}` 误当成独立变量；
     * - trim 后为空的变量名直接丢弃；
     * - 找不到闭合 `}}` 时结束扫描（后续不可能再有完整占位符）。
     */
    private fun scan(text: String): List<Placeholder> {
        val result = ArrayList<Placeholder>()
        var i = 0
        while (i + 1 < text.length) {
            if (text[i] != '{' || text[i + 1] != '{') {
                i++
                continue
            }
            val close = text.indexOf("}}", i + 2)
            if (close < 0) return result
            var valid = true
            for (j in i + 2 until close) {
                val c = text[j]
                if (c == '{' || c == '}' || c == '\r' || c == '\n') {
                    valid = false
                    break
                }
            }
            if (valid) {
                val name = text.substring(i + 2, close).trim()
                if (name.isNotEmpty()) result.add(Placeholder(i, close + 2, name))
            }
            i = close + 2
        }
        return result
    }
}
