package com.boxkey.vault.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AI 片段生成的纯 JVM 单测（不依赖 Android 运行时）。
 *
 * 覆盖三块：
 * 1. 协议推断：URL 优先、模型名前缀兜底、大小写不敏感；
 * 2. Shell 安全：单引号转义必须让 `$`、`` ` ``、`"`、`'` 全部退化为字面量；
 * 3. 3 协议 × 3 格式的输出内容（变量名 / URL / 鉴权头 / JSON body）。
 */
class AiSnippetGeneratorTest {

    // ---------- detectProtocol ----------

    @Test
    fun `Anthropic 域名与关键字推断`() {
        assertEquals(
            AiProtocol.ANTHROPIC,
            AiSnippetGenerator.detectProtocol("https://api.anthropic.com")
        )
        assertEquals(
            AiProtocol.ANTHROPIC,
            AiSnippetGenerator.detectProtocol("https://claude-proxy.example.com/v1")
        )
        // 大小写不敏感
        assertEquals(
            AiProtocol.ANTHROPIC,
            AiSnippetGenerator.detectProtocol("HTTPS://API.ANTHROPIC.COM/V1")
        )
    }

    @Test
    fun `Gemini 域名与关键字推断`() {
        assertEquals(
            AiProtocol.GEMINI,
            AiSnippetGenerator.detectProtocol("https://generativelanguage.googleapis.com")
        )
        assertEquals(
            AiProtocol.GEMINI,
            AiSnippetGenerator.detectProtocol("https://us-central1-aiplatform.googleapis.com")
        )
        assertEquals(
            AiProtocol.GEMINI,
            AiSnippetGenerator.detectProtocol("https://my-gemini-proxy.example/v1beta")
        )
    }

    @Test
    fun `URL 未命中时按模型名前缀推断`() {
        // 代理地址不带任何厂商标识，只靠模型名
        assertEquals(
            AiProtocol.ANTHROPIC,
            AiSnippetGenerator.detectProtocol("https://proxy.example", "claude-3-5-sonnet-latest")
        )
        assertEquals(
            AiProtocol.GEMINI,
            AiSnippetGenerator.detectProtocol("https://proxy.example", "gemini-2.5-flash")
        )
        assertEquals(
            AiProtocol.OPENAI,
            AiSnippetGenerator.detectProtocol("https://proxy.example", "gpt-4o-mini")
        )
    }

    @Test
    fun `URL 命中优先于模型名`() {
        // 地址是 Anthropic，模型写成 gemini 也应以地址为准
        assertEquals(
            AiProtocol.ANTHROPIC,
            AiSnippetGenerator.detectProtocol("https://api.anthropic.com", "gemini-2.5-flash")
        )
    }

    @Test
    fun `无法判断时默认 OpenAI`() {
        assertEquals(AiProtocol.OPENAI, AiSnippetGenerator.detectProtocol(""))
        assertEquals(AiProtocol.OPENAI, AiSnippetGenerator.detectProtocol("   "))
        assertEquals(AiProtocol.OPENAI, AiSnippetGenerator.detectProtocol("https://api.openai.com"))
    }

    // ---------- shellSingleQuote ----------

    @Test
    fun `普通字符串直接加单引号`() {
        assertEquals("'sk-abc123'", AiSnippetGenerator.shellSingleQuote("sk-abc123"))
        assertEquals("''", AiSnippetGenerator.shellSingleQuote(""))
    }

    @Test
    fun `Shell 特殊字符全部退化为字面量`() {
        // $ 与反引号在双引号里会被展开，单引号里必须原样保留
        assertEquals(
            "'\$HOME `id` \"quoted\"'",
            AiSnippetGenerator.shellSingleQuote("\$HOME `id` \"quoted\"")
        )
    }

    @Test
    fun `内部单引号转义为 单引号 反斜杠 单引号 单引号`() {
        assertEquals("'a'\\''b'", AiSnippetGenerator.shellSingleQuote("a'b"))
        // 典型注入尝试：闭合引号后执行命令
        assertEquals(
            "''\\''; rm -rf / #'",
            AiSnippetGenerator.shellSingleQuote("'; rm -rf / #")
        )
    }

    // ---------- 3 协议 × 3 格式 ----------

    private val openAiBase = "https://api.openai.com"
    private val anthropicBase = "https://api.anthropic.com"
    private val geminiBase = "https://generativelanguage.googleapis.com"

    @Test
    fun `dotenv 三种协议变量名正确`() {
        assertEquals(
            "OPENAI_BASE_URL=https://api.openai.com\n" +
                "OPENAI_API_KEY=sk-openai\n" +
                "OPENAI_MODEL=gpt-4o-mini",
            AiSnippetGenerator.generate(
                openAiBase, "sk-openai", "gpt-4o-mini",
                format = SnippetFormat.DOT_ENV
            )
        )
        assertEquals(
            "ANTHROPIC_BASE_URL=https://api.anthropic.com\n" +
                "ANTHROPIC_API_KEY=sk-ant\n" +
                "ANTHROPIC_MODEL=claude-3-5-sonnet-latest",
            AiSnippetGenerator.generate(
                anthropicBase, "sk-ant", "claude-3-5-sonnet-latest",
                format = SnippetFormat.DOT_ENV
            )
        )
        assertEquals(
            "GEMINI_BASE_URL=https://generativelanguage.googleapis.com\n" +
                "GEMINI_API_KEY=AIza-test\n" +
                "GEMINI_MODEL=gemini-2.5-flash",
            AiSnippetGenerator.generate(
                geminiBase, "AIza-test", "gemini-2.5-flash",
                format = SnippetFormat.DOT_ENV
            )
        )
    }

    @Test
    fun `dotenv 未填模型时省略 MODEL 行`() {
        assertEquals(
            "OPENAI_BASE_URL=https://api.openai.com\nOPENAI_API_KEY=sk-openai",
            AiSnippetGenerator.generate(openAiBase, "sk-openai", null)
        )
        // 空白模型同样视为未填；BaseURL 末尾斜杠与首尾空白都要归一
        assertEquals(
            "OPENAI_BASE_URL=https://api.openai.com\nOPENAI_API_KEY=sk-openai",
            AiSnippetGenerator.generate("  https://api.openai.com/  ", "  sk-openai  ", "   ")
        )
    }

    @Test
    fun `export 三种协议变量名与引号正确`() {
        assertEquals(
            "export OPENAI_BASE_URL='https://api.openai.com'\n" +
                "export OPENAI_API_KEY='sk-openai'\n" +
                "export OPENAI_MODEL='gpt-4o-mini'",
            AiSnippetGenerator.generate(
                openAiBase, "sk-openai", "gpt-4o-mini",
                format = SnippetFormat.SHELL_EXPORT
            )
        )
        assertEquals(
            "export ANTHROPIC_BASE_URL='https://api.anthropic.com'\n" +
                "export ANTHROPIC_API_KEY='sk-ant'",
            AiSnippetGenerator.generate(
                anthropicBase, "sk-ant", null,
                format = SnippetFormat.SHELL_EXPORT
            )
        )
        assertEquals(
            "export GEMINI_BASE_URL='https://generativelanguage.googleapis.com'\n" +
                "export GEMINI_API_KEY='AIza-test'",
            AiSnippetGenerator.generate(
                geminiBase, "AIza-test", "",
                format = SnippetFormat.SHELL_EXPORT
            )
        )
    }

    @Test
    fun `export 会转义 Key 里的单引号`() {
        val snippet = AiSnippetGenerator.generate(
            openAiBase, "sk-a'b", null,
            format = SnippetFormat.SHELL_EXPORT
        )
        assertTrue("Key 应整体单引号包裹并转义：$snippet", snippet.contains("export OPENAI_API_KEY='sk-a'\\''b'"))
        // 不应出现裸的、未闭合的 key
        assertTrue("不应出现未转义形式：$snippet", !snippet.contains("OPENAI_API_KEY='sk-a'b'"))
    }

    @Test
    fun `curl OpenAI 默认模型与 Bearer 头`() {
        val expected = """
            curl -sS 'https://api.openai.com/v1/chat/completions' \
              -H 'Content-Type: application/json' \
              -H 'Authorization: Bearer sk-openai' \
              -d '{"model":"gpt-4o-mini","messages":[{"role":"user","content":"ping"}],"max_tokens":16}'
        """.trimIndent()
        assertEquals(
            expected,
            AiSnippetGenerator.generate(
                openAiBase, "sk-openai", null,
                protocol = AiProtocol.OPENAI,
                format = SnippetFormat.CURL
            )
        )
    }

    @Test
    fun `curl Anthropic 使用 x-api-key 与版本头`() {
        val expected = """
            curl -sS 'https://api.anthropic.com/v1/messages' \
              -H 'Content-Type: application/json' \
              -H 'x-api-key: sk-ant' \
              -H 'anthropic-version: 2023-06-01' \
              -d '{"model":"claude-3-5-sonnet-latest","max_tokens":64,"messages":[{"role":"user","content":"ping"}]}'
        """.trimIndent()
        assertEquals(
            expected,
            AiSnippetGenerator.generate(
                anthropicBase, "sk-ant", null,
                protocol = AiProtocol.ANTHROPIC,
                format = SnippetFormat.CURL
            )
        )
    }

    @Test
    fun `curl Gemini 使用 x-goog-api-key 与 generateContent 路径`() {
        val expected = """
            curl -sS 'https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent' \
              -H 'Content-Type: application/json' \
              -H 'x-goog-api-key: AIza-test' \
              -d '{"contents":[{"parts":[{"text":"ping"}]}],"generationConfig":{"maxOutputTokens":1}}'
        """.trimIndent()
        assertEquals(
            expected,
            AiSnippetGenerator.generate(
                geminiBase, "AIza-test", null,
                protocol = AiProtocol.GEMINI,
                format = SnippetFormat.CURL
            )
        )
    }

    @Test
    fun `curl Gemini 去掉 models 前缀且 BaseURL 已含 v1beta 不重复拼`() {
        val snippet = AiSnippetGenerator.generate(
            "https://proxy.example/v1beta",
            "AIza-test",
            "models/gemini-2.5-pro",
            protocol = AiProtocol.GEMINI,
            format = SnippetFormat.CURL
        )
        assertTrue(
            "URL 应去重并剥掉 models/：$snippet",
            snippet.contains("'https://proxy.example/v1beta/models/gemini-2.5-pro:generateContent'")
        )
        assertTrue("不应出现 models/models：$snippet", !snippet.contains("models/models/"))
    }

    @Test
    fun `curl 对含单引号与美元的 Key 做安全转义`() {
        val snippet = AiSnippetGenerator.generate(
            openAiBase, "\$SECRET'`id`", null,
            protocol = AiProtocol.OPENAI,
            format = SnippetFormat.CURL
        )
        assertTrue(
            "鉴权头应整体安全转义：$snippet",
            snippet.contains("-H 'Authorization: Bearer \$SECRET'\\''`id`'")
        )
        // 每条 -H / -d 参数都应被单引号包裹，且行尾用反斜杠续行
        assertTrue("应使用续行符：$snippet", snippet.contains(" \\"))
        assertTrue("body 应单引号包裹：$snippet", snippet.contains("-d '{"))
    }

    @Test
    fun `显式 protocol 覆盖自动推断`() {
        // 地址像 Anthropic，但用户强制选 OpenAI 时变量前缀要跟随显式选择
        val snippet = AiSnippetGenerator.generate(
            anthropicBase, "sk-any", "gpt-4o-mini",
            protocol = AiProtocol.OPENAI,
            format = SnippetFormat.DOT_ENV
        )
        assertTrue(snippet.startsWith("OPENAI_BASE_URL="))
        assertTrue("不应混入 ANTHROPIC 变量：$snippet", !snippet.contains("ANTHROPIC_"))
    }

    @Test
    fun `枚举 label 面向 UI 保持稳定`() {
        assertEquals("OpenAI 兼容", AiProtocol.OPENAI.label)
        assertEquals("Anthropic", AiProtocol.ANTHROPIC.label)
        assertEquals("Gemini", AiProtocol.GEMINI.label)
        assertEquals(".env", SnippetFormat.DOT_ENV.label)
        assertEquals("export", SnippetFormat.SHELL_EXPORT.label)
        assertEquals("curl", SnippetFormat.CURL.label)
    }

    // ---------- S1B：多行注入与注释截断防护 ----------

    @Test
    fun `dotenv 剥离 Key 与模型里的换行注入`() {
        val snippet = AiSnippetGenerator.generate(
            openAiBase,
            "sk-abc\nEVIL=1",
            "gpt-4o-mini\r\nEVIL2=2",
            format = SnippetFormat.DOT_ENV
        )
        val lines = snippet.split("\n")
        assertEquals("换行被剥离后只应有三行变量：$snippet", 3, lines.size)
        assertTrue("不应凭空多出 EVIL 行：$snippet", lines.none { it.trim().startsWith("EVIL") })
        assertTrue("不应凭空多出 EVIL2 行：$snippet", lines.none { it.trim().startsWith("EVIL2") })
        // 换行被删除而不是保留，值仍是同一行里的一个字面量
        assertTrue("Key 必须是单行：$snippet", lines[1].startsWith("OPENAI_API_KEY="))
        assertTrue("Key 内容应被保留：$snippet", lines[1].contains("sk-abcEVIL=1"))
    }

    @Test
    fun `dotenv 剥离控制字符并 trim`() {
        val snippet = AiSnippetGenerator.generate(
            openAiBase,
            "  sk-a\u0000b  ",
            "  gpt-4o-mini  ",
            format = SnippetFormat.DOT_ENV
        )
        assertEquals(
            "OPENAI_BASE_URL=https://api.openai.com\n" +
                "OPENAI_API_KEY=sk-ab\n" +
                "OPENAI_MODEL=gpt-4o-mini",
            snippet
        )
    }

    @Test
    fun `dotenv 含井号或空白的值被安全加引号`() {
        // 不加引号时 `# comment` 之后会被 dotenv 当注释截断，Key 只剩前半截
        val snippet = AiSnippetGenerator.generate(openAiBase, "sk-a#b", "gpt 4o", format = SnippetFormat.DOT_ENV)
        assertTrue("含 # 的值必须加引号：$snippet", snippet.contains("OPENAI_API_KEY=\"sk-a#b\""))
        assertTrue("含空格的值必须加引号：$snippet", snippet.contains("OPENAI_MODEL=\"gpt 4o\""))
        // # 之后的内容不能被当注释丢掉
        assertTrue("注释后内容必须保留：$snippet", snippet.contains("#b"))

        // 典型形态：值后面跟空格 + # comment
        val withComment = AiSnippetGenerator.generate(openAiBase, "sk-abc # comment", null)
        assertTrue(
            "含空格与 # 的值必须整体加引号：$withComment",
            withComment.contains("OPENAI_API_KEY=\"sk-abc # comment\"")
        )
        assertTrue("不能被截断成 sk-abc：$withComment", withComment.contains("comment"))
    }

    @Test
    fun `dotenv 引号与反斜杠在双引号内正确转义`() {
        val snippet = AiSnippetGenerator.generate(openAiBase, "sk-a\"b\\c", null, format = SnippetFormat.DOT_ENV)
        assertTrue("双引号与反斜杠应转义：$snippet", snippet.contains("OPENAI_API_KEY=\"sk-a\\\"b\\\\c\""))
        // 只应有两行：注入的换行不会额外产生变量行
        assertEquals(2, snippet.split("\n").size)
    }

    @Test
    fun `dotenv 普通值保持原有不加引号格式`() {
        // 普通 URL / sk-xxx / 模型名不能因为本次加固被加引号（会破坏既有 19 条单测契约）
        val snippet = AiSnippetGenerator.generate(openAiBase, "sk-openai", "gpt-4o-mini")
        assertTrue(snippet.contains("OPENAI_BASE_URL=https://api.openai.com"))
        assertTrue(snippet.contains("OPENAI_API_KEY=sk-openai"))
        assertTrue(snippet.contains("OPENAI_MODEL=gpt-4o-mini"))
        assertTrue("普通值不该出现引号：$snippet", !snippet.contains("\""))
    }

    @Test
    fun `curl 头里不含裸换行注入`() {
        val snippet = AiSnippetGenerator.generate(
            openAiBase,
            "sk-abc\nX-Evil: 1",
            null,
            protocol = AiProtocol.OPENAI,
            format = SnippetFormat.CURL
        )
        // 注入的第二行不能变成独立的一行内容
        assertTrue("不应出现换行拼接出的注入头：$snippet", !snippet.contains("sk-abc\nX-Evil"))
        assertEquals("只应有两个 -H 参数：$snippet", 2, snippet.split("\n").count { it.trimStart().startsWith("-H") })
        assertTrue("Key 里的换行应被删除：$snippet", snippet.contains("-H 'Authorization: Bearer sk-abcX-Evil: 1'"))
    }

    @Test
    fun `curl 的 BaseURL 中的换行也被剥离`() {
        val snippet = AiSnippetGenerator.generate(
            "https://api.openai.com\n-Evil",
            "sk-openai",
            null,
            protocol = AiProtocol.OPENAI,
            format = SnippetFormat.CURL
        )
        val lines = snippet.split("\n")
        // 1 行 curl + 2 行 -H + 1 行 -d，注入换行不能多出第 5 行
        assertEquals("换行被剥离后仍是 4 行：$snippet", 4, lines.size)
        assertTrue(
            "不应凭空多出 -Evil 参数行：$snippet",
            lines.none { it.trimStart().startsWith("-Evil") }
        )
        assertTrue("URL 应压成单行：$snippet", !snippet.contains("com\n"))
    }
}
