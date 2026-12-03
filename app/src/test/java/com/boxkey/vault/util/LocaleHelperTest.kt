package com.boxkey.vault.util

import com.boxkey.vault.data.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 语言解析 / Locale 映射的纯 JVM 单测，以及中英文 `strings.xml` 的强一致校验。
 *
 * 资源一致性测试直接解析 XML（不依赖 Android 运行时），因此可以在无设备环境下拦住：
 * - 漏翻 / 多翻（`MissingTranslation` / `ExtraTranslation` 的等价检查）；
 * - 空白文案；
 * - 中英文格式化占位符数量或序号漂移（`StringFormatMatches` 的等价检查）。
 */
class LocaleHelperTest {

    /* ============================== 语言解析 ============================== */

    @Test
    fun `parseLanguage 识别已持久化的枚举名`() {
        assertEquals(AppLanguage.SYSTEM, LocaleHelper.parseLanguage("SYSTEM"))
        assertEquals(AppLanguage.ZH_CN, LocaleHelper.parseLanguage("ZH_CN"))
        assertEquals(AppLanguage.EN, LocaleHelper.parseLanguage("EN"))
    }

    @Test
    fun `parseLanguage 对空值与非法值回退跟随系统`() {
        assertEquals(AppLanguage.SYSTEM, LocaleHelper.parseLanguage(null))
        assertEquals(AppLanguage.SYSTEM, LocaleHelper.parseLanguage(""))
        assertEquals(AppLanguage.SYSTEM, LocaleHelper.parseLanguage("   "))
        assertEquals(AppLanguage.SYSTEM, LocaleHelper.parseLanguage("INVALID"))
    }

    @Test
    fun `parseLanguage 兼容 BCP-47 语言标签与大小写`() {
        assertEquals(AppLanguage.ZH_CN, LocaleHelper.parseLanguage("zh-CN"))
        assertEquals(AppLanguage.ZH_CN, LocaleHelper.parseLanguage("zh-Hans"))
        assertEquals(AppLanguage.EN, LocaleHelper.parseLanguage("en-US"))
        assertEquals(AppLanguage.ZH_CN, LocaleHelper.parseLanguage(" zh_cn "))
    }

    /* ============================== Locale 映射 ============================== */

    @Test
    fun `resolveLocale 把跟随系统映射为 null`() {
        assertNull(LocaleHelper.resolveLocale(AppLanguage.SYSTEM))
    }

    @Test
    fun `resolveLocale 映射简体中文与英文`() {
        assertEquals(Locale.SIMPLIFIED_CHINESE, LocaleHelper.resolveLocale(AppLanguage.ZH_CN))
        assertEquals(Locale.ENGLISH, LocaleHelper.resolveLocale(AppLanguage.EN))
    }

    /* ============================== XML 资源一致性 ============================== */

    @Test
    fun `中英文资源键集合完全一致且无重复定义`() {
        val enFiles = stringsFiles("values")
        val zhFiles = stringsFiles("values-zh")
        assertEquals(
            "values/ and values-zh/ must contain matching strings*.xml files",
            enFiles.map { it.name },
            zhFiles.map { it.name }
        )

        val en = parseAllStrings(enFiles)
        val zh = parseAllStrings(zhFiles)

        assertTrue("values/strings*.xml must declare at least one string", en.isNotEmpty())
        assertTrue("values-zh/strings*.xml must declare at least one string", zh.isNotEmpty())

        val missingInZh = (en.keys - zh.keys).sorted()
        val extraInZh = (zh.keys - en.keys).sorted()
        assertTrue("Missing Chinese translations: $missingInZh", missingInZh.isEmpty())
        assertTrue("Extra Chinese translations not present in default values: $extraInZh", extraInZh.isEmpty())
    }

    @Test
    fun `中英文资源均无空白文案`() {
        for (dir in LOCALE_DIRS) {
            val entries = parseAllStrings(stringsFiles(dir))
            val blank = entries.filterValues { it.isBlank() }.keys.sorted()
            assertTrue("$dir/strings*.xml has blank string values: $blank", blank.isEmpty())
        }
    }

    @Test
    fun `中英文格式化占位符逐键一致`() {
        val en = parseAllStrings(stringsFiles("values"))
        val zh = parseAllStrings(stringsFiles("values-zh"))

        for ((name, enValue) in en) {
            val zhValue = zh[name] ?: continue // 缺失键由上一个测试专门报告
            // 位置化占位符允许中英文语序不同，因此按排序后的多重集严格比对数量、序号与类型。
            assertEquals(
                "Format specifiers differ for string '$name'",
                formatSpecifiers(enValue).sorted(),
                formatSpecifiers(zhValue).sorted()
            )
        }
    }

    /** 合并解析某个 locale 目录下全部 `strings*.xml`，同时拦截同名键重复声明。 */
    private fun parseAllStrings(files: List<File>): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val duplicates = mutableListOf<String>()
        for (file in files) {
            for ((name, value) in parseStrings(file)) {
                if (result.containsKey(name)) duplicates += "$name (${file.name})"
                result[name] = value
            }
        }
        assertTrue("Duplicate string keys detected: $duplicates", duplicates.isEmpty())
        return result
    }

    /** 解析单个 XML 中的 `<string name="...">` 条目。 */
    private fun parseStrings(file: File): List<Pair<String, String>> {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        // 只读本地受信任资源：禁用外部实体，规避 XXE 风险。
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        val document = factory.newDocumentBuilder().parse(file)
        val nodes = document.getElementsByTagName("string")
        val result = ArrayList<Pair<String, String>>(nodes.length)
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            val name = element.getAttribute("name")
            if (name.isBlank()) continue
            result += name to element.textContent.orEmpty()
        }
        return result
    }

    /** 抽取 `%1$s` / `%2$d` 形式的格式化占位符。 */
    private fun formatSpecifiers(value: String): List<String> =
        FORMAT_SPECIFIER.findAll(value).map { it.value }.toList()

    private fun stringsFiles(localeDir: String): List<File> {
        val relative = "src/main/res/$localeDir"
        val dir = listOf(File(relative), File("app/$relative")).firstOrNull { it.isDirectory }
            ?: error("$relative not found (cwd=${File(".").absolutePath})")
        val files = dir.listFiles { f ->
            f.isFile && f.name.startsWith("strings") && f.name.endsWith(".xml")
        }?.sortedBy { it.name }.orEmpty()
        assertTrue("No strings*.xml found in $relative", files.isNotEmpty())
        return files
    }

    private companion object {
        val LOCALE_DIRS = listOf("values", "values-zh")

        /** 仅匹配位置化格式化：裸 `%s` / `%d` 会被忽略，由 Android Lint 的 StringFormatMatches 拦截。 */
        val FORMAT_SPECIFIER = Regex("%[0-9]+\\\$[sd]")
    }
}
