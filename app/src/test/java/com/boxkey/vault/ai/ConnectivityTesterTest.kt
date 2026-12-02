package com.boxkey.vault.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 连通性测试的纯 JVM 单测（不依赖 Android 运行时）。
 *
 * 重点覆盖两类曾经会闪退/误判的边界：
 * 1. BaseURL 非法时必须在本地就被拦下（返回 Failure/Fail，不抛 IllegalArgumentException）；
 * 2. `/v1`、`/v1beta` 拼接只看路径部分，既不能拼出 `v1/v1`、`v1beta/v1beta`，
 *    也不能把 `/v10`、域名里的 `v1beta` 误判成已含前缀。
 *
 * P2 波次 1B 追加：Anthropic / Gemini 端点的本地校验（空模型、非法地址）与错误体解析。
 *
 * 注意：这些用例都不会真正发请求，因此不会触碰 `SystemClock`（它在纯 JVM 单测里是抛异常的桩）。
 */
class ConnectivityTesterTest {

    // ---------- joinUrl ----------

    @Test
    fun `普通域名正常补 v1`() {
        assertEquals(
            "https://api.openai.com/v1/models",
            ConnectivityTester.joinUrl("https://api.openai.com", "/v1/models")
        )
    }

    @Test
    fun `末尾带斜杠不会拼出双斜杠`() {
        assertEquals(
            "https://api.openai.com/v1/models",
            ConnectivityTester.joinUrl("https://api.openai.com/", "/v1/models")
        )
        // 多余空白也应被容忍
        assertEquals(
            "https://api.openai.com/v1/models",
            ConnectivityTester.joinUrl("  https://api.openai.com/  ", "/v1/models")
        )
    }

    @Test
    fun `已含 v1 时不再重复拼接`() {
        assertEquals(
            "https://proxy.example/v1/models",
            ConnectivityTester.joinUrl("https://proxy.example/v1", "/v1/models")
        )
        assertEquals(
            "https://proxy.example/v1/models",
            ConnectivityTester.joinUrl("https://proxy.example/v1/", "/v1/models")
        )
        assertEquals(
            "https://proxy.example/v1/chat/completions",
            ConnectivityTester.joinUrl("https://proxy.example/v1", "/v1/chat/completions")
        )
    }

    @Test
    fun `路径中间含 v1 也视为已含 v1`() {
        assertEquals(
            "https://proxy.example/openai/v1/models",
            ConnectivityTester.joinUrl("https://proxy.example/openai/v1", "/v1/models")
        )
        // 带端口 + 多级路径
        assertEquals(
            "https://proxy.example:8443/api/v1/models",
            ConnectivityTester.joinUrl("https://proxy.example:8443/api/v1/", "/v1/models")
        )
    }

    @Test
    fun `域名里的 v1 不算已含 v1`() {
        assertEquals(
            "https://v1.example.com/v1/models",
            ConnectivityTester.joinUrl("https://v1.example.com", "/v1/models")
        )
    }

    @Test
    fun `v1beta 与 v10 不被误判为 v1`() {
        assertEquals(
            "https://api.example.com/v1beta/v1/models",
            ConnectivityTester.joinUrl("https://api.example.com/v1beta", "/v1/models")
        )
        assertEquals(
            "https://api.example.com/v10/v1/models",
            ConnectivityTester.joinUrl("https://api.example.com/v10", "/v1/models")
        )
        // 相似前缀 + 子路径同样不能误判
        assertEquals(
            "https://api.example.com/v1beta/chat/v1/models",
            ConnectivityTester.joinUrl("https://api.example.com/v1beta/chat", "/v1/models")
        )
    }

    // ---------- run()：非法 BaseURL 不闪退 ----------

    private val invalidBaseUrls = listOf(
        "",
        "   ",
        "api.openai.com",            // 缺协议头
        "http://exa mple.com",       // 含空格
        "不是网址",                    // 纯中文
        "ftp://example.com",         // 非 http(s)
        "localhost:8080/v1"          // 没有 scheme
    )

    @Test
    fun `非法 BaseURL 返回 Failure 且不抛异常`() = runBlocking {
        for (base in invalidBaseUrls) {
            val r = ConnectivityTester.run(
                baseUrl = base,
                apiKey = "sk-test",
                model = "gpt-4o-mini",
                endpoint = ConnectivityTester.Endpoint.MODELS
            )
            assertTrue("「$base」应当返回 Failure，实际：$r", r is ConnectivityTester.Result.Failure)
            r as ConnectivityTester.Result.Failure
            assertNull("「$base」是本地校验失败，不应有 HTTP 码", r.code)
            assertEquals("「$base」未发请求，延迟应为 0", 0L, r.latencyMs)
            assertTrue("「$base」需要可读原因：${r.reason}", r.reason.isNotBlank())
        }
    }

    @Test
    fun `非法 BaseURL 对三种端点都返回 Failure`() = runBlocking {
        for (endpoint in ConnectivityTester.Endpoint.entries) {
            val r = ConnectivityTester.run("http://exa mple.com", "sk-test", "gpt-4o-mini", endpoint)
            assertTrue("$endpoint 应当返回 Failure，实际：$r", r is ConnectivityTester.Result.Failure)
            assertNull((r as ConnectivityTester.Result.Failure).code)
        }
    }

    @Test
    fun `请求头含非法字符时返回 Failure 而不是崩溃`() = runBlocking {
        // OkHttp 的 header 校验会抛 IllegalArgumentException（控制字符），必须被兜住
        val r = ConnectivityTester.run(
            baseUrl = "https://api.openai.com",
            apiKey = "sk-bad\nkey",
            model = "gpt-4o-mini",
            endpoint = ConnectivityTester.Endpoint.MODELS
        )
        assertTrue("应当返回 Failure，实际：$r", r is ConnectivityTester.Result.Failure)
        r as ConnectivityTester.Result.Failure
        assertNull(r.code)
        assertEquals(0L, r.latencyMs)
        assertTrue("原因应说明是请求参数问题：${r.reason}", r.reason.contains("请求参数不合法"))
    }

    // ---------- fetchModels()：非法 BaseURL 不闪退 ----------

    @Test
    fun `fetchModels 非法 BaseURL 返回 Fail 且不抛异常`() = runBlocking {
        for (base in invalidBaseUrls) {
            val r = ConnectivityTester.fetchModels(base, "sk-test")
            assertTrue("「$base」应当返回 Fail，实际：$r", r is ConnectivityTester.FetchResult.Fail)
            r as ConnectivityTester.FetchResult.Fail
            assertNull("「$base」是本地校验失败，不应有 HTTP 码", r.code)
            assertEquals("「$base」未发请求，延迟应为 0", 0L, r.latencyMs)
            assertTrue("「$base」需要可读原因：${r.reason}", r.reason.isNotBlank())
        }
    }

    @Test
    fun `fetchModels 请求头含非法字符时返回 Fail`() = runBlocking {
        val r = ConnectivityTester.fetchModels("https://api.openai.com", "sk-bad\nkey")
        assertTrue("应当返回 Fail，实际：$r", r is ConnectivityTester.FetchResult.Fail)
        r as ConnectivityTester.FetchResult.Fail
        assertNull(r.code)
        assertEquals(0L, r.latencyMs)
        assertTrue("原因应说明是请求参数问题：${r.reason}", r.reason.contains("请求参数不合法"))
    }

    // ---------- parseErrorBody() ----------

    @Test
    fun `解析 OpenAI JSON 错误体`() {
        val body = """
            {"error":{"message":"Incorrect API key provided: sk-***",
            "type":"invalid_request_error","code":"invalid_api_key"}}
        """.trimIndent()
        val msg = ConnectivityTester.parseErrorBody(body, 401)
        assertTrue("应带 HTTP 码：$msg", msg.startsWith("HTTP 401"))
        assertTrue("应带服务端 message：$msg", msg.contains("Incorrect API key provided"))
        assertTrue("应带 code：$msg", msg.contains("code=invalid_api_key"))
        assertTrue("应带 type：$msg", msg.contains("type=invalid_request_error"))
    }

    @Test
    fun `非 JSON 错误体回退为原文片段`() {
        val msg = ConnectivityTester.parseErrorBody("<html><body>502 Bad Gateway</body></html>", 502)
        assertTrue("应带 HTTP 码：$msg", msg.startsWith("HTTP 502"))
        assertTrue("应附原文片段：$msg", msg.contains("502 Bad Gateway"))
    }

    @Test
    fun `空错误体给出兜底文案`() {
        val msg = ConnectivityTester.parseErrorBody("   ", 500)
        assertTrue("应带 HTTP 码：$msg", msg.contains("HTTP 500"))
        assertTrue("应有兜底说明：$msg", msg.contains("未返回错误详情"))
    }

    // ---------- joinGeminiUrl ----------

    @Test
    fun `joinGeminiUrl 普通域名正常补 v1beta`() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models",
            ConnectivityTester.joinGeminiUrl(
                "https://generativelanguage.googleapis.com",
                "/v1beta/models"
            )
        )
        // 末尾斜杠与首尾空白同样要被容忍
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            ConnectivityTester.joinGeminiUrl(
                "  https://generativelanguage.googleapis.com/  ",
                "/v1beta/models/gemini-2.5-flash:generateContent"
            )
        )
    }

    @Test
    fun `joinGeminiUrl 已含 v1beta 时去重`() {
        assertEquals(
            "https://proxy.example/v1beta/models",
            ConnectivityTester.joinGeminiUrl("https://proxy.example/v1beta", "/v1beta/models")
        )
        assertEquals(
            "https://proxy.example/v1beta/models",
            ConnectivityTester.joinGeminiUrl("https://proxy.example/v1beta/", "/v1beta/models")
        )
        // 多级路径里的 v1beta 也算已含
        assertEquals(
            "https://proxy.example/api/v1beta/models/gemini-2.5-flash:generateContent",
            ConnectivityTester.joinGeminiUrl(
                "https://proxy.example/api/v1beta/",
                "/v1beta/models/gemini-2.5-flash:generateContent"
            )
        )
    }

    @Test
    fun `joinGeminiUrl 域名与相似前缀不误判`() {
        // 域名里带 v1beta 不算已含
        assertEquals(
            "https://v1beta.example.com/v1beta/models",
            ConnectivityTester.joinGeminiUrl("https://v1beta.example.com", "/v1beta/models")
        )
        // 只有 /v1 的 BaseURL 仍要补整段 /v1beta
        assertEquals(
            "https://api.example.com/v1/v1beta/models",
            ConnectivityTester.joinGeminiUrl("https://api.example.com/v1", "/v1beta/models")
        )
        // 相似前缀 v1beta2 不能当成 v1beta
        assertEquals(
            "https://api.example.com/v1beta2/v1beta/models",
            ConnectivityTester.joinGeminiUrl("https://api.example.com/v1beta2", "/v1beta/models")
        )
    }

    // ---------- Endpoint 枚举：6 个端点齐备 ----------

    @Test
    fun `六个端点顺序与模型要求标记正确`() {
        assertEquals(6, ConnectivityTester.Endpoint.entries.size)
        assertEquals(
            listOf(
                "MODELS", "CHAT", "RESPONSES",
                "ANTHROPIC_MESSAGES", "GEMINI_MODELS", "GEMINI_GENERATE"
            ),
            ConnectivityTester.Endpoint.entries.map { it.name }
        )
        // 列表类端点只验 Key，不要求模型；真实调用端点必须带模型
        assertEquals(
            listOf("MODELS", "GEMINI_MODELS"),
            ConnectivityTester.Endpoint.entries.filter { !it.requiresModel }.map { it.name }
        )
        assertEquals("/v1/messages", ConnectivityTester.Endpoint.ANTHROPIC_MESSAGES.path)
        assertTrue(ConnectivityTester.Endpoint.ANTHROPIC_MESSAGES.consumesQuota)
        assertEquals("/v1beta/models", ConnectivityTester.Endpoint.GEMINI_MODELS.path)
        assertTrue(!ConnectivityTester.Endpoint.GEMINI_MODELS.consumesQuota)
        assertEquals(
            "/v1beta/models/{model}:generateContent",
            ConnectivityTester.Endpoint.GEMINI_GENERATE.path
        )
    }

    @Test
    fun `六个端点的非法 BaseURL 都在本地拦截`() = runBlocking {
        for (endpoint in ConnectivityTester.Endpoint.entries) {
            for (base in invalidBaseUrls) {
                val r = ConnectivityTester.run(base, "sk-test", "gemini-2.5-flash", endpoint)
                assertTrue(
                    "$endpoint「$base」应当返回 Failure，实际：$r",
                    r is ConnectivityTester.Result.Failure
                )
                r as ConnectivityTester.Result.Failure
                assertNull("$endpoint「$base」是本地校验失败，不应有 HTTP 码", r.code)
                assertEquals("$endpoint「$base」未发请求，延迟应为 0", 0L, r.latencyMs)
                assertTrue("$endpoint「$base」需要可读原因：${r.reason}", r.reason.isNotBlank())
            }
        }
    }

    // ---------- Gemini 空模型本地拦截 ----------

    @Test
    fun `Gemini 生成端点空模型本地拦截`() = runBlocking {
        // 空串、纯空白、"models/" 剥完前缀后为空，都应命中同一条本地提示
        for (blank in listOf("", "   ", "models/")) {
            val r = ConnectivityTester.run(
                baseUrl = "https://generativelanguage.googleapis.com",
                apiKey = "AIza-test",
                model = blank,
                endpoint = ConnectivityTester.Endpoint.GEMINI_GENERATE
            )
            assertTrue("「$blank」应当返回 Failure，实际：$r", r is ConnectivityTester.Result.Failure)
            r as ConnectivityTester.Result.Failure
            assertNull("「$blank」是本地拦截，不应有 HTTP 码", r.code)
            assertEquals("「$blank」未发请求，延迟应为 0", 0L, r.latencyMs)
            assertEquals("请先选择或填写模型 ID", r.reason)
        }
    }

    @Test
    fun `非 Gemini 生成端点不会因空模型报模型错误`() = runBlocking {
        // 空 BaseURL 应先命中地址校验，不能被 Gemini 的模型提示抢走
        val r = ConnectivityTester.run(
            baseUrl = "",
            apiKey = "sk-test",
            model = "",
            endpoint = ConnectivityTester.Endpoint.MODELS
        )
        assertTrue("应当返回 Failure，实际：$r", r is ConnectivityTester.Result.Failure)
        r as ConnectivityTester.Result.Failure
        assertTrue("应是 BaseURL 校验文案：${r.reason}", r.reason.contains("BaseURL"))
    }

    // ---------- Anthropic / Gemini 错误体解析 ----------

    @Test
    fun `解析 Anthropic JSON 错误体`() {
        val body = """
            {"type":"error","error":{"type":"authentication_error",
            "message":"invalid x-api-key"}}
        """.trimIndent()
        val msg = ConnectivityTester.parseErrorBody(body, 401)
        assertTrue("应带 HTTP 码：$msg", msg.startsWith("HTTP 401"))
        assertTrue("应带服务端 message：$msg", msg.contains("invalid x-api-key"))
        assertTrue("应带 type：$msg", msg.contains("type=authentication_error"))
    }

    @Test
    fun `解析 Gemini JSON 错误体`() {
        val body = """
            {"error":{"code":400,
            "message":"API key not valid. Please pass a valid API key.",
            "status":"INVALID_ARGUMENT"}}
        """.trimIndent()
        val msg = ConnectivityTester.parseErrorBody(body, 400)
        assertTrue("应带 HTTP 码：$msg", msg.startsWith("HTTP 400"))
        assertTrue("应带服务端 message：$msg", msg.contains("API key not valid"))
        assertTrue("应带 code：$msg", msg.contains("code=400"))
        assertTrue("应带 status：$msg", msg.contains("status=INVALID_ARGUMENT"))
    }

    // ---------- 防重定向泄露 API Key（S1B） ----------

    @Test
    fun `默认客户端同时关闭普通与 SSL 重定向跟随`() {
        val client = ConnectivityTester.defaultClient()
        assertTrue(
            "必须关闭普通重定向跟随：3xx 会把 x-api-key / x-goog-api-key 带到第三方主机",
            !client.followRedirects
        )
        assertTrue(
            "必须关闭 SSL 重定向跟随：禁止 HTTPS → HTTP 明文降级",
            !client.followSslRedirects
        )
    }

    @Test
    fun `3xx 给出明确的重定向拒绝文案`() {
        val msg = ConnectivityTester.parseErrorBody("", 302)
        assertTrue("要含状态码：$msg", msg.contains("302"))
        assertTrue("要提示重定向：$msg", msg.contains("重定向"))
        // 即使响应体里伪装成正常错误 JSON，3xx 也必须优先走安全文案
        val disguise = ConnectivityTester.parseErrorBody(
            """{"error":{"message":"moved","type":"redirect"}}""",
            301
        )
        assertTrue("3xx 必须优先走安全文案：$disguise", disguise.contains("重定向"))
        assertTrue("要含状态码：$disguise", disguise.contains("301"))
    }

    // ---------- 公网明文 HTTP 拦截 ----------

    @Test
    fun `端点地址安全判定放行 HTTPS 与本机局域网 HTTP`() {
        for (ok in listOf(
            "https://api.openai.com",
            "https://generativelanguage.googleapis.com/v1beta/models",
            "http://127.0.0.1:11434",
            "http://localhost:8000",
            "http://192.168.1.5:11434",
            "http://10.0.0.7:8080/v1",
            "http://172.16.3.4:8080",
            "http://172.31.255.254",
            "http://[::1]:11434"
        )) {
            assertTrue("「$ok」应当放行", ConnectivityTester.isSafeEndpointUrl(ok))
        }
    }

    @Test
    fun `端点地址安全判定拒绝公网 HTTP 与 mDNS 域名`() {
        for (bad in listOf(
            "http://api.openai.com",
            "http://8.8.8.8/v1",
            "http://nas.local/v1",
            "http://my-nas.local/upload",
            "http://172.32.0.1",
            "ftp://example.com",
            "不是网址"
        )) {
            assertTrue("「$bad」应当被拒绝", !ConnectivityTester.isSafeEndpointUrl(bad))
        }
    }

    @Test
    fun `公网明文 BaseURL 在 run 中本地拦截且不发请求`() = runBlocking {
        val r = ConnectivityTester.run(
            baseUrl = "http://api.openai.com",
            apiKey = "sk-test",
            model = "gpt-4o-mini",
            endpoint = ConnectivityTester.Endpoint.MODELS
        )
        assertTrue("应当是 Failure：$r", r is ConnectivityTester.Result.Failure)
        r as ConnectivityTester.Result.Failure
        assertNull("本地拦截不应有 HTTP 码", r.code)
        assertEquals("本地拦截不该计入延迟", 0L, r.latencyMs)
        assertTrue("文案要提示改用 HTTPS：${r.reason}", r.reason.contains("HTTPS"))
    }

    @Test
    fun `公网明文 BaseURL 在 fetchModels 中本地拦截且不发请求`() = runBlocking {
        val r = ConnectivityTester.fetchModels("http://api.openai.com", "sk-test")
        assertTrue("应当是 Fail：$r", r is ConnectivityTester.FetchResult.Fail)
        r as ConnectivityTester.FetchResult.Fail
        assertNull("本地拦截不应有 HTTP 码", r.code)
        assertEquals("本地拦截不该计入延迟", 0L, r.latencyMs)
        assertTrue("文案要提示改用 HTTPS：${r.reason}", r.reason.contains("HTTPS"))
    }

    // ---------- Gemini 模型 ID 路径注入拦截 ----------

    @Test
    fun `模型 ID 路径片段校验允许合法值拒绝注入值`() {
        for (ok in listOf(
            "gemini-2.5-flash",
            "gemini-2.5-pro",
            "gemini_1.5",
            "models-tuned:latest"
        )) {
            assertTrue("「$ok」是合法模型 ID", ConnectivityTester.isSafeModelPathSegment(ok))
        }
        for (bad in listOf(
            "",
            "../other",
            "gemini?key=x",
            "gemini#frag",
            "gemini/sub",
            "gemini\\win",
            "gemini@evil.com",
            "gemini%2f..",
            "gemini 2.5",
            "gemini\u0000x"
        )) {
            assertTrue("「$bad」应当被拒绝", !ConnectivityTester.isSafeModelPathSegment(bad))
        }
    }

    @Test
    fun `Gemini 生成端点非法模型 ID 在构造 URL 之前本地拦截`() = runBlocking {
        for (bad in listOf("../other", "gemini?key=x", "gemini#frag", "gemini/sub")) {
            val r = ConnectivityTester.run(
                baseUrl = "https://generativelanguage.googleapis.com",
                apiKey = "AIza-test",
                model = bad,
                endpoint = ConnectivityTester.Endpoint.GEMINI_GENERATE
            )
            assertTrue("「$bad」应当返回 Failure，实际：$r", r is ConnectivityTester.Result.Failure)
            r as ConnectivityTester.Result.Failure
            assertNull("「$bad」是本地拦截，不应有 HTTP 码", r.code)
            assertEquals("「$bad」未发请求，延迟应为 0", 0L, r.latencyMs)
            assertEquals("模型 ID 包含非法字符", r.reason)
        }
    }
}
