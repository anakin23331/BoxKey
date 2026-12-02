package com.boxkey.vault.crypto

import org.json.JSONArray
import org.json.JSONObject

/** 2FA 备用恢复码：code + 是否已使用。 */
data class RecoveryCodeItem(val code: String, val used: Boolean = false)

/**
 * 备用恢复码 JSON 编解码（纯 JDK，不依赖 `android.*`，业务与 JVM 单测共用）。
 *
 * 存储格式统一为 `[{"code":"XXXX-XXXX","used":false}, ...]`；
 * 解析同时兼容旧格式（纯字符串数组），并对坏 JSON / 空值一律返回空列表。
 */
object RecoveryCodeCodec {

    /** 序列化为对象数组；空白 code 会被过滤并 trim。 */
    fun encode(items: List<RecoveryCodeItem>): String {
        val arr = JSONArray()
        items.forEach { item ->
            val code = item.code.trim()
            if (code.isEmpty()) return@forEach
            arr.put(
                JSONObject()
                    .put("code", code)
                    .put("used", item.used)
            )
        }
        return arr.toString()
    }

    /**
     * 容错解析：空值 / 非合法 JSON / 非数组 JSON 返回空列表。
     * 数组元素既可以是 `{"code":...,"used":...}`，也可以是纯字符串 `"XXXX-XXXX"`。
     */
    fun decode(raw: String?): List<RecoveryCodeItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<RecoveryCodeItem>(arr.length())
            for (i in 0 until arr.length()) {
                when (val element = arr.opt(i)) {
                    is JSONObject -> {
                        val code = element.optString("code").trim()
                        if (code.isNotEmpty()) {
                            out.add(RecoveryCodeItem(code = code, used = element.optBoolean("used", false)))
                        }
                    }

                    is String -> {
                        val code = element.trim()
                        if (code.isNotEmpty()) out.add(RecoveryCodeItem(code = code))
                    }
                }
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * 批量粘贴解析：按换行、中英文逗号/分号、制表符或 2 个以上连续空格拆分，
     * 剥离 `1. ` / `1) ` / `1、` / `- ` / `* ` / `• ` 等常见前缀，
     * trim 后去空并按忽略大小写保序去重。
     */
    fun parseBulkInput(raw: String): List<RecoveryCodeItem> {
        if (raw.isBlank()) return emptyList()
        val prefix = Regex("""^(?:\d+[.)、]\s*|[-*•]\s*)""")
        val seen = HashSet<String>()
        val out = ArrayList<RecoveryCodeItem>()
        raw.split(Regex("""[\r\n,，;；\t]| {2,}""")).forEach { part ->
            val code = prefix.replace(part.trim(), "").trim()
            if (code.isEmpty()) return@forEach
            if (seen.add(code.lowercase())) {
                out.add(RecoveryCodeItem(code = code))
            }
        }
        return out
    }

    /** 翻转指定下标的 `used`；越界时原样返回。 */
    fun toggleUsed(items: List<RecoveryCodeItem>, index: Int): List<RecoveryCodeItem> {
        if (index !in items.indices) return items
        return items.mapIndexed { i, item ->
            if (i == index) item.copy(used = !item.used) else item
        }
    }

    /** 未使用恢复码数量。 */
    fun unusedCount(items: List<RecoveryCodeItem>): Int = items.count { !it.used }
}
