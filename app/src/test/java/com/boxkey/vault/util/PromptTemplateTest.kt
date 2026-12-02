package com.boxkey.vault.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PromptTemplate] 的纯 JVM 单测（JUnit 4）。
 *
 * 关键回归点：占位符提取要忽略空/跨行/嵌套花括号，渲染要「缺值不误删」，
 * 且替换值中的 `$` / `\` 必须按字面量落地（不能用未转义的 Regex replacement 字符串）。
 */
class PromptTemplateTest {

    // ---------- 1. 提取：中英文 / 数字 / 下划线 / 带空格 / 去重保序 ----------

    @Test
    fun `提取英文变量并按首次出现顺序去重`() {
        val text = "请用 {{language}} 写一段关于 {{topic}} 的介绍，再翻译成 {{ language }}。"
        assertEquals(listOf("language", "topic"), PromptTemplate.extractVariables(text))
    }

    @Test
    fun `提取中文变量名`() {
        assertEquals(
            listOf("主题", "风格"),
            PromptTemplate.extractVariables("以 {{ 主题 }} 为题，用 {{风格}} 写作。")
        )
    }

    @Test
    fun `提取数字与下划线变量名`() {
        assertEquals(
            listOf("var_1", "变量2", "a_b_c"),
            PromptTemplate.extractVariables("{{var_1}} {{变量2}} {{ a_b_c }}")
        )
    }

    @Test
    fun `重复变量只保留第一次出现`() {
        assertEquals(
            listOf("b", "a"),
            PromptTemplate.extractVariables("{{b}} {{a}} {{b}} {{ a }}")
        )
    }

    @Test
    fun `带空格的占位符被 trim`() {
        assertEquals(listOf("language"), PromptTemplate.extractVariables("{{ language }}"))
        assertEquals(listOf("topic"), PromptTemplate.extractVariables("{{   topic   }}"))
        assertEquals(listOf("x"), PromptTemplate.extractVariables("{{\tx\t}}"))
    }

    // ---------- 2. 提取：忽略非法占位符 ----------

    @Test
    fun `忽略空白占位符`() {
        assertTrue(PromptTemplate.extractVariables("{{}} 与 {{   }} 都不算变量").isEmpty())
        assertFalse(PromptTemplate.hasVariables("{{}}"))
        assertFalse(PromptTemplate.hasVariables("{{   }}"))
    }

    @Test
    fun `忽略跨行占位符`() {
        assertTrue(PromptTemplate.extractVariables("{{a\nb}}").isEmpty())
        assertTrue(PromptTemplate.extractVariables("{{a\r\nb}}").isEmpty())
    }

    @Test
    fun `忽略单花括号与嵌套花括号片段`() {
        assertTrue(PromptTemplate.extractVariables("{a} 不是占位符").isEmpty())
        assertTrue(PromptTemplate.extractVariables("{{a{{b}}c}}").isEmpty())
    }

    @Test
    fun `混合文本中只提取合法占位符`() {
        val text = "{{}} {x} {{ok}} {{a\nb}} {{   }}"
        assertEquals(listOf("ok"), PromptTemplate.extractVariables(text))
    }

    @Test
    fun `空文本没有任何变量`() {
        assertTrue(PromptTemplate.extractVariables("").isEmpty())
        assertFalse(PromptTemplate.hasVariables(""))
    }

    // ---------- 3. 渲染：完整替换 / 部分替换 / 带空格占位符 ----------

    @Test
    fun `完整替换所有变量`() {
        val text = "用 {{language}} 写一段关于 {{topic}} 的介绍。"
        val result = PromptTemplate.render(
            text,
            mapOf("language" to "Kotlin", "topic" to "协程")
        )
        assertEquals("用 Kotlin 写一段关于 协程 的介绍。", result)
    }

    @Test
    fun `部分替换时未提供的占位符原样保留`() {
        val text = "{{language}} / {{topic}} / {{tone}}"
        val result = PromptTemplate.render(text, mapOf("language" to "Kotlin"))
        assertEquals("Kotlin / {{topic}} / {{tone}}", result)
    }

    @Test
    fun `空字符串值不替换并保留原占位符`() {
        val text = "主题：{{topic}}"
        assertEquals("主题：{{topic}}", PromptTemplate.render(text, mapOf("topic" to "")))
    }

    @Test
    fun `带空格的占位符按 trim 后的 key 匹配`() {
        val text = "{{ topic }} 和 {{language}}"
        val result = PromptTemplate.render(
            text,
            mapOf("topic" to "离线密码管理", "language" to "中文")
        )
        assertEquals("离线密码管理 和 中文", result)
    }

    @Test
    fun `值为空白占位符时保留原文`() {
        assertEquals("{{topic}}", PromptTemplate.render("{{topic}}", mapOf("topic" to "")))
    }

    // ---------- 4. 渲染：正则特殊字符按字面量替换 ----------

    @Test
    fun `替换值包含美元符与反向引用形态不崩溃`() {
        val text = "价格 {{price}}，模式 {{pattern}}"
        val result = PromptTemplate.render(
            text,
            mapOf("price" to "\$1", "pattern" to "\$&")
        )
        assertEquals("价格 \$1，模式 \$&", result)
    }

    @Test
    fun `替换值包含反斜杠与美元符按字面量保留`() {
        val text = "{{a}}|{{b}}"
        val result = PromptTemplate.render(
            text,
            mapOf("a" to "\\\$", "b" to "C:\\Users\\BoxKey")
        )
        assertEquals("\\\$|C:\\Users\\BoxKey", result)
    }

    @Test
    fun `替换值仅反斜杠不崩溃`() {
        assertEquals("\\", PromptTemplate.render("{{path}}", mapOf("path" to "\\")))
    }

    @Test
    fun `替换值包含正则元字符按字面量保留`() {
        val value = "a.b*c+(d)[e]{f}^|?/"
        assertEquals(value, PromptTemplate.render("{{v}}", mapOf("v" to value)))
    }

    @Test
    fun `values 为空时原样返回`() {
        assertEquals("{{a}}", PromptTemplate.render("{{a}}", emptyMap()))
    }
}
