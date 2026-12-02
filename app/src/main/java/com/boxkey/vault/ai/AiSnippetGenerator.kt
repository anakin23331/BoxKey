package com.boxkey.vault.ai

/*
 * AI 配置片段生成器（P2 波次 1B）。
 *
 * 纯 JDK 实现，不依赖 `android.*`，因此可在 JVM 单测里直接断言输出文本。
 * 生成的是给用户抄进终端 / `.env` 文件的片段，所以：
 * - Shell 格式一律走 AiSnippetGenerator.shellSingleQuote，$、反引号、双引号、单引号都退化为字面量；
 * - JSON body 走内部 jsonString 转义，避免模型名里的引号破坏请求体。
 */

/** 片段要适配的协议；`label` 供 UI 直接展示。 */
enum class AiProtocol(val label: String) {
    OPENAI("OpenAI 兼容"),
    ANTHROPIC("Anthropic"),
    GEMINI("Gemini")
}

/** 片段格式；`label` 供 UI 直接展示。 */
enum class SnippetFormat(val label: String) {
    DOT_ENV(".env"),
    SHELL_EXPORT("export"),
    CURL("curl")
}

/** 按协议与格式生成可复制的配置片段（.env / export / curl）。 */
object AiSnippetGenerator {

    private const val DEFAULT_OPENAI_MODEL = "gpt-4o-mini"
    private const val DEFAULT_ANTHROPIC_MODEL = "claude-3-5-sonnet-latest"
    private const val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash"

    /**
     * 推断协议：先看 BaseURL（更可靠的信号），未命中再看模型名前缀。
     * URL 与模型名都统一转小写比较，避免 `Claude` / `GEMINI` 之类大小写漏判。
     */
    fun detectProtocol(baseUrl: String, model: String? = null): AiProtocol {
        val url = baseUrl.lowercase()
        if (url.contains("anthropic.com") || url.contains("claude")) return AiProtocol.ANTHROPIC
        if (
            url.contains("generativelanguage.googleapis.com") ||
            url.contains("aiplatform.googleapis.com") ||
            url.contains("gemini")
        ) {
            return AiProtocol.GEMINI
        }
        val m = model?.trim()?.lowercase().orEmpty()
        return when {
            m.startsWith("claude") -> AiProtocol.ANTHROPIC
            m.startsWith("gemini") -> AiProtocol.GEMINI
            else -> AiProtocol.OPENAI
        }
    }

    /**
     * POSIX Shell 单引号转义：`abc` → `'abc'`，内部单引号 → `'\''`。
     * 单引号内除 `'` 外一切字符（`$`、`` ` ``、`"`、`\`、`;`、空格）都是字面量，
     * 因此这种包裹方式对任意用户输入都安全。
     */
    fun shellSingleQuote(raw: String): String = "'" + raw.replace("'", "'\\''") + "'"

    /**
     * 把用户输入压成**单行**：丢弃所有 `\r`、`\n` 及其它 ISO 控制字符后 `trim()`。
     *
     * 片段最终会落进 `.env` 文件或终端命令行。若 `apiKey`/`model`/`baseUrl` 里夹带换行，
     * `.env` 会多出一行任意变量（`sk-xxx\nEVIL=1` → 注入 `EVIL=1`），curl 的 `-H`
     * 参数也会被拆成额外头部，因此一律按「同一个值」处理，而不是保留换行。
     */
    private fun sanitizeSingleLine(raw: String): String = buildString {
        for (ch in raw) {
            if (ch == '\r' || ch == '\n' || ch.isISOControl()) continue
            append(ch)
        }
    }.trim()

    /**
     * `.env` 值的格式化：值里出现空白、`#`、`"`、`'`、`$` 或 `=` 时用双引号包裹
     * （内部 `\` 与 `"` 转义），否则原样输出。
     *
     * 不加引号时，`#` 之后会被 dotenv 当成注释截断（`sk-xxx#prod` 直接丢半截 Key），
     * 含 `=` / 空格也会让某些解析器截断值；加引号后仍是常见的 `.env` 写法。
     * 普通 URL、`sk-xxx`、模型名不含这些字符，输出与之前逐字一致。
     */
    private fun formatEnvValue(v: String): String {
        val needsQuote = v.any { it.isWhitespace() || it == '#' || it == '"' || it == '\'' || it == '$' || it == '=' }
        if (!needsQuote) return v
        return buildString {
            append('"')
            for (ch in v) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    else -> append(ch)
                }
            }
            append('"')
        }
    }

    fun generate(
        baseUrl: String,
        apiKey: String,
        model: String? = null,
        protocol: AiProtocol = detectProtocol(baseUrl, model),
        format: SnippetFormat = SnippetFormat.DOT_ENV
    ): String {
        // 先把三段用户输入压成单行：片段是要被粘贴进 .env / 终端的文本，
        // 一旦夹带 \n 就能凭空多出一行 `EVIL=1`，或在 curl 头里注入额外头部。
        val base = sanitizeSingleLine(baseUrl).trimEnd('/')
        val key = sanitizeSingleLine(apiKey)
        val m = sanitizeSingleLine(model ?: "").takeIf { it.isNotEmpty() }
        // 三个协议的环境变量前缀与枚举名一致：OPENAI / ANTHROPIC / GEMINI
        val prefix = protocol.name
        return when (format) {
            SnippetFormat.DOT_ENV -> buildString {
                append(prefix).append("_BASE_URL=").append(formatEnvValue(base)).append('\n')
                append(prefix).append("_API_KEY=").append(formatEnvValue(key))
                if (m != null) {
                    append('\n').append(prefix).append("_MODEL=").append(formatEnvValue(m))
                }
            }

            SnippetFormat.SHELL_EXPORT -> buildString {
                append("export ").append(prefix).append("_BASE_URL=")
                    .append(shellSingleQuote(base)).append('\n')
                append("export ").append(prefix).append("_API_KEY=")
                    .append(shellSingleQuote(key))
                if (m != null) {
                    append('\n').append("export ").append(prefix).append("_MODEL=")
                        .append(shellSingleQuote(m))
                }
            }

            SnippetFormat.CURL -> when (protocol) {
                AiProtocol.OPENAI -> curl(
                    url = ConnectivityTester.joinUrl(base, "/v1/chat/completions"),
                    headers = listOf(
                        "Content-Type: application/json",
                        "Authorization: Bearer $key"
                    ),
                    body = openAiBody(m ?: DEFAULT_OPENAI_MODEL)
                )

                AiProtocol.ANTHROPIC -> curl(
                    url = ConnectivityTester.joinUrl(base, "/v1/messages"),
                    headers = listOf(
                        "Content-Type: application/json",
                        "x-api-key: $key",
                        "anthropic-version: 2023-06-01"
                    ),
                    body = anthropicBody(m ?: DEFAULT_ANTHROPIC_MODEL)
                )

                AiProtocol.GEMINI -> {
                    val effectiveModel = (m ?: DEFAULT_GEMINI_MODEL).removePrefix("models/")
                    curl(
                        url = ConnectivityTester.joinGeminiUrl(
                            base,
                            "/v1beta/models/$effectiveModel:generateContent"
                        ),
                        headers = listOf(
                            "Content-Type: application/json",
                            "x-goog-api-key: $key"
                        ),
                        body = GEMINI_BODY
                    )
                }
            }
        }
    }

    /** 组装一条可直接粘贴执行的 curl：URL / 每个 Header / body 全部单独做 Shell 转义。 */
    private fun curl(url: String, headers: List<String>, body: String): String = buildString {
        append("curl -sS ").append(shellSingleQuote(url))
        headers.forEach { h ->
            append(" \\\n  -H ").append(shellSingleQuote(h))
        }
        append(" \\\n  -d ").append(shellSingleQuote(body))
    }

    private fun openAiBody(model: String): String =
        """{"model":${jsonString(model)},"messages":[{"role":"user","content":"ping"}],"max_tokens":16}"""

    private fun anthropicBody(model: String): String =
        """{"model":${jsonString(model)},"max_tokens":64,"messages":[{"role":"user","content":"ping"}]}"""

    private val GEMINI_BODY: String =
        """{"contents":[{"parts":[{"text":"ping"}]}],"generationConfig":{"maxOutputTokens":1}}"""

    /** 最小 JSON 字符串转义（纯 JDK，不引 org.json，避免单测依赖 Android 实现）。 */
    private fun jsonString(raw: String): String = buildString {
        append('"')
        for (ch in raw) {
            when {
                ch == '"' -> append("\\\"")
                ch == '\\' -> append("\\\\")
                ch == '\n' -> append("\\n")
                ch == '\r' -> append("\\r")
                ch == '\t' -> append("\\t")
                ch < ' ' -> append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                else -> append(ch)
            }
        }
        append('"')
    }
}
