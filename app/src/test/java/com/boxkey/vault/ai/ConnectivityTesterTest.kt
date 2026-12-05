package com.boxkey.vault.ai

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
 * v2 波次追加：[ConnectivityTesterProbeTest] 用 `com.sun.net.httpserver.HttpServer`
 * 绑定 `127.0.0.1:0` 起**真实回环 HTTP 服务**，让真实 OkHttp 走完整网络栈做端到端验证
 * （不再只测 Mock）。之所以能这样做，是因为引擎已把计时从 `android.os.SystemClock`
 * 换成 `System.nanoTime()`——前者在纯 JVM 单测里是会抛异常的桩。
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

/* =====================================================================
 * 真实回环 HTTP Server 端到端测试（v2 探测引擎）
 *
 * 全部用例通过 `com.sun.net.httpserver.HttpServer` 绑定 `127.0.0.1:0`
 * 起一个真实 HTTP 服务，再由生产代码里的 OkHttp 真正发请求、真正解析响应。
 * 没有任何 Mock：走的是 socket → TCP → HTTP 报文 → OkHttp 的完整链路。
 * ===================================================================== */

/** 服务端收到的一条请求（用于断言方法 / 路径 / 请求头 / 请求体）。 */
private data class RecordedRequest(
    val method: String,
    val path: String,
    val headers: Map<String, List<String>>,
    val body: String
) {
    /** 大小写不敏感地取请求头（HTTP 头名本身不区分大小写）。 */
    fun header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }
            ?.value?.firstOrNull()
}

/** 服务端要回的响应。 */
private data class Reply(
    val code: Int,
    val body: String,
    val headers: Map<String, String> = emptyMap()
)

/** 极简纯 JDK 回环 HTTP/1.1 服务（兼容 Android 单元测试 bootclasspath，无 `com.sun.*` 依赖）。 */
private class LocalHttpServer(
    private val respond: (RecordedRequest) -> Reply
) : java.io.Closeable {

    val requests = CopyOnWriteArrayList<RecordedRequest>()
    private val serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    @Volatile
    private var closed = false

    private val executor = java.util.concurrent.Executors.newCachedThreadPool { r ->
        Thread(r, "connectivity-loopback-http").apply { isDaemon = true }
    }

    init {
        executor.execute {
            while (!closed) {
                val socket = try {
                    serverSocket.accept()
                } catch (_: Exception) {
                    break
                }
                executor.execute { handleSocket(socket) }
            }
        }
    }

    private fun handleSocket(socket: Socket) {
        socket.use { sock ->
            try {
                val input = BufferedInputStream(sock.getInputStream())
                val headerBytes = ByteArrayOutputStream()
                var prev3 = -1
                var prev2 = -1
                var prev1 = -1
                while (true) {
                    val b = input.read()
                    if (b == -1) return
                    headerBytes.write(b)
                    if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) {
                        break
                    }
                    prev3 = prev2
                    prev2 = prev1
                    prev1 = b
                }
                val headerText = headerBytes.toString(Charsets.ISO_8859_1.name())
                val lines = headerText.split("\r\n").filter { it.isNotEmpty() }
                if (lines.isEmpty()) return
                val parts = lines[0].split(" ")
                val method = parts.getOrElse(0) { "GET" }
                val rawTarget = parts.getOrElse(1) { "/" }
                val path = rawTarget.substringBefore('?')

                val headerMap = LinkedHashMap<String, MutableList<String>>()
                var contentLength = 0
                for (i in 1 until lines.size) {
                    val colon = lines[i].indexOf(':')
                    if (colon <= 0) continue
                    val k = lines[i].substring(0, colon).trim()
                    val v = lines[i].substring(colon + 1).trim()
                    headerMap.getOrPut(k) { mutableListOf() }.add(v)
                    if (k.equals("Content-Length", ignoreCase = true)) {
                        contentLength = v.toIntOrNull() ?: 0
                    }
                }
                val bodyBuf = ByteArray(contentLength)
                var readTotal = 0
                while (readTotal < contentLength) {
                    val n = input.read(bodyBuf, readTotal, contentLength - readTotal)
                    if (n <= 0) break
                    readTotal += n
                }
                val bodyText = String(bodyBuf, 0, readTotal, Charsets.UTF_8)

                val recorded = RecordedRequest(
                    method = method,
                    path = path,
                    headers = headerMap.mapValues { it.value.toList() },
                    body = bodyText
                )
                requests += recorded
                val reply = try {
                    respond(recorded)
                } catch (e: Exception) {
                    Reply(500, """{"error":{"message":"test handler failed: ${e.message}"}}""")
                }
                val respBytes = reply.body.toByteArray(Charsets.UTF_8)
                val statusText = when (reply.code) {
                    200 -> "OK"
                    301 -> "Moved Permanently"
                    302 -> "Found"
                    400 -> "Bad Request"
                    401 -> "Unauthorized"
                    403 -> "Forbidden"
                    404 -> "Not Found"
                    429 -> "Too Many Requests"
                    else -> "Status"
                }
                val out = sock.getOutputStream()
                val sb = StringBuilder()
                sb.append("HTTP/1.1 ").append(reply.code).append(' ').append(statusText).append("\r\n")
                sb.append("Content-Type: application/json; charset=utf-8\r\n")
                sb.append("Content-Length: ").append(respBytes.size).append("\r\n")
                sb.append("Connection: close\r\n")
                reply.headers.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
                sb.append("\r\n")
                out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
                out.write(respBytes)
                out.flush()
            } catch (_: Exception) {
                // 客户端提前取消（call.cancel()）时忽略写失败
            }
        }
    }

    val baseUrl: String
        get() = "http://127.0.0.1:${serverSocket.localPort}"

    override fun close() {
        closed = true
        try {
            serverSocket.close()
        } catch (_: Exception) {
            // ignore
        }
        executor.shutdownNow()
    }
}

class ConnectivityTesterProbeTest {

    /** 便捷构造函数：OpenAI + 指定模式。 */
    private fun openAiReq(
        baseUrl: String,
        mode: ConnectivityTester.ProbeMode,
        model: String = "gpt-4o-mini",
        style: ConnectivityTester.OpenAiApiStyle = ConnectivityTester.OpenAiApiStyle.CHAT_COMPLETIONS,
        apiKey: String = "sk-loopback-test"
    ) = ConnectivityTester.ProbeRequest(
        baseUrl = baseUrl,
        apiKey = apiKey,
        protocol = AiProtocol.OPENAI,
        mode = mode,
        model = model,
        openAiApiStyle = style,
        keyName = "测试 Key"
    )

    // ---------- 1. SMART 命中 /v1/models 200：零额度通过 ----------

    @Test
    fun `SMART 模式 OpenAI 模型列表 200 零额度通过并解析目录`() = runBlocking {
        LocalHttpServer { req ->
            when {
                req.method == "GET" && req.path == "/v1/models" -> Reply(
                    200,
                    """{"object":"list","data":[
                       {"id":"gpt-4o-mini","object":"model"},
                       {"id":"gpt-4o","object":"model"},
                       {"id":"o3-mini","object":"model"}]}"""
                )

                else -> Reply(500, """{"error":{"message":"unexpected request"}}""")
            }
        }.use { server ->
            val report = ConnectivityTester.probe(
                openAiReq(server.baseUrl, ConnectivityTester.ProbeMode.SMART, model = "gpt-4o-mini")
            )

            assertTrue("应当通过：$report", report.success)
            assertEquals(200, report.httpCode ?: -1)
            assertEquals(3, report.discoveredModelCount ?: -1)
            assertEquals(listOf("gpt-4o-mini", "gpt-4o", "o3-mini"), report.discoveredModels)
            assertEquals("所选模型必须在目录里", true, report.modelMatchedInCatalog ?: false)
            assertEquals("/v1/models", report.endpointPath)
            assertEquals("${server.baseUrl}/v1/models", report.finalUrl)
            assertEquals("测试 Key", report.testedKeyName)
            assertEquals("gpt-4o-mini", report.testedModel)
            assertNull("成功时不该有 suggestion", report.suggestion)
            assertTrue("延迟应为非负毫秒：${report.latencyMs}", report.latencyMs >= 0L)
            assertTrue("应记录创建时间戳", report.testedAtMs > 0L)
            assertTrue("摘要应可入库：${report.toCompactStatus()}", report.toCompactStatus().startsWith("OK"))

            // 步骤完整：本地校验 + 验 Key
            assertTrue("至少要两步：${report.steps}", report.steps.size >= 2)
            assertEquals("本地安全校验", report.steps.first().title)
            assertTrue("本地校验必须通过", report.steps.first().ok)
            assertTrue(
                "应有用例说明发了 GET /v1/models：${report.steps}",
                report.steps.any { it.title.contains("/v1/models") && it.ok }
            )

            // 零额度：只发了一次 GET，没有任何 POST
            assertEquals("只应发一次请求：${server.requests}", 1, server.requests.size)
            assertEquals("GET", server.requests[0].method)
            assertEquals("Bearer sk-loopback-test", server.requests[0].header("Authorization"))
        }
    }

    // ---------- 2. SMART 遇 404 且已填模型：自动回退真实推理 ----------

    @Test
    fun `SMART 模式网关禁用 models 且已填模型时自动回退推理`() = runBlocking {
        LocalHttpServer { req ->
            when {
                req.method == "GET" && req.path == "/v1/models" ->
                    Reply(404, """{"error":{"message":"models endpoint disabled"}}""")

                req.method == "POST" && req.path == "/v1/chat/completions" -> Reply(
                    200,
                    """{"id":"chatcmpl-1","object":"chat.completion",
                       "model":"gpt-4o-mini",
                       "choices":[{"index":0,"message":{"role":"assistant","content":"pong"}}]}"""
                )

                else -> Reply(500, """{"error":{"message":"unexpected ${req.method} ${req.path}"}}""")
            }
        }.use { server ->
            val report = ConnectivityTester.probe(
                openAiReq(server.baseUrl, ConnectivityTester.ProbeMode.SMART, model = "gpt-4o-mini")
            )

            assertTrue("回退真实推理后应当通过：$report", report.success)
            assertEquals(200, report.httpCode ?: -1)
            assertEquals("/v1/chat/completions", report.endpointPath)
            assertEquals("gpt-4o-mini", report.responseModel)
            assertNull("回退路径拿不到模型目录", report.discoveredModelCount)
            assertNull("回退路径没有模型目录", report.modelMatchedInCatalog)
            assertTrue("steps 必须记录两步过程：${report.steps}", report.steps.size >= 3)

            // 第一步：404 的 /v1/models
            val modelsStep = report.steps.first { it.title.contains("/v1/models") }
            assertFalse("网关禁用了 /models，该步应为失败", modelsStep.ok)
            assertNotNull("该步必须记录真实延迟：${modelsStep}", modelsStep.latencyMs)
            assertTrue(
                "要明确记录自动回退：${modelsStep.detail}",
                modelsStep.detail.contains("404") && modelsStep.detail.contains("真实推理")
            )
            // 第二步：推理成功
            val inferenceStep = report.steps.first { it.title.contains("/v1/chat/completions") }
            assertTrue("推理步骤应成功：${inferenceStep.detail}", inferenceStep.ok)

            // 两次真实请求，顺序正确
            assertEquals(2, server.requests.size)
            assertEquals("GET", server.requests[0].method)
            assertEquals("/v1/models", server.requests[0].path)
            assertEquals("POST", server.requests[1].method)
            assertEquals("/v1/chat/completions", server.requests[1].path)
            assertEquals(
                "推理请求必须带所选模型",
                "gpt-4o-mini",
                JSONObject(server.requests[1].body).getString("model")
            )
        }
    }

    // ---------- 3. SMART 遇 401：直接失败，不再发第二次请求 ----------

    @Test
    fun `SMART 模式 401 直接失败且不发起二次推理请求`() = runBlocking {
        LocalHttpServer { req ->
            if (req.path == "/v1/models") {
                Reply(401, """{"error":{"message":"Incorrect API key provided","type":"invalid_request_error","code":"invalid_api_key"}}""")
            } else {
                Reply(200, """{"model":"gpt-4o-mini","choices":[]}""")
            }
        }.use { server ->
            val report = ConnectivityTester.probe(
                openAiReq(server.baseUrl, ConnectivityTester.ProbeMode.SMART, model = "gpt-4o-mini")
            )

            assertFalse("401 必须失败：$report", report.success)
            assertEquals(401, report.httpCode ?: -1)
            assertEquals("API Key 无效或已过期", report.headline)
            assertNotNull("必须给出可操作建议", report.suggestion)
            assertTrue(
                "建议要提示检查 Key 与协议：${report.suggestion}",
                report.suggestion!!.contains("Key") && report.suggestion!!.contains("协议")
            )
            assertTrue("detail 应含服务端原文：${report.detail}", report.detail.contains("Incorrect API key"))
            assertEquals("认证失败后绝不能再消耗额度", 1, server.requests.size)
            assertFalse(
                "不能出现推理请求：${server.requests.map { it.path }}",
                server.requests.any { it.path == "/v1/chat/completions" }
            )
            assertTrue(report.toCompactStatus().startsWith("FAIL"))
        }
    }

    // ---------- 4. max_tokens 400 → 自动切换 max_completion_tokens ----------

    @Test
    fun `推理模式遇 max_tokens 400 自动切换 max_completion_tokens 重试`() = runBlocking {
        LocalHttpServer { req ->
            if (req.method != "POST" || req.path != "/v1/chat/completions") {
                Reply(404, """{"error":{"message":"not found"}}""")
            } else {
                val body = JSONObject(req.body)
                if (body.has("max_tokens")) {
                    // 只认 max_completion_tokens 的服务端
                    Reply(
                        400,
                        """{"error":{"message":"Unsupported parameter: 'max_tokens' is not supported with this model. Use 'max_completion_tokens' instead.","type":"invalid_request_error"}}"""
                    )
                } else {
                    Reply(
                        200,
                        """{"model":"gpt-4o-mini","choices":[{"index":0,"message":{"role":"assistant","content":"pong"}}]}"""
                    )
                }
            }
        }.use { server ->
            val report = ConnectivityTester.probe(
                openAiReq(server.baseUrl, ConnectivityTester.ProbeMode.INFERENCE, model = "gpt-4o-mini")
            )

            assertTrue("换字段重试后应成功：$report", report.success)
            assertEquals(200, report.httpCode ?: -1)
            assertEquals(2, server.requests.size)

            val first = JSONObject(server.requests[0].body)
            assertTrue("首包应带 max_tokens：$first", first.has("max_tokens"))
            assertEquals(16, first.getInt("max_tokens"))
            assertFalse("首包不该带 max_completion_tokens：$first", first.has("max_completion_tokens"))

            val second = JSONObject(server.requests[1].body)
            assertTrue("重试包应带 max_completion_tokens：$second", second.has("max_completion_tokens"))
            assertEquals(16, second.getInt("max_completion_tokens"))
            assertFalse("重试包不该再带 max_tokens：$second", second.has("max_tokens"))

            val switchStep = report.steps.firstOrNull { it.title.contains("max_tokens") }
            assertNotNull("必须把字段切换记录进 steps：${report.steps}", switchStep)
            assertTrue(
                "详情要说明切换方向：${switchStep!!.detail}",
                switchStep.detail.contains("max_completion_tokens")
            )
        }
    }

    // ---------- 5. 推理模型首包即带 max_completion_tokens ----------

    @Test
    fun `o3-mini 与 gpt-5 推理模型首包即带 max_completion_tokens`() = runBlocking {
        LocalHttpServer { req ->
            if (req.method == "POST" && req.path == "/v1/chat/completions") {
                Reply(
                    200,
                    """{"model":"${JSONObject(req.body).optString("model")}","choices":[]}"""
                )
            } else {
                Reply(404, """{"error":{"message":"not found"}}""")
            }
        }.use { server ->
            for (model in listOf("o3-mini", "gpt-5", "o1-preview", "openai/o3-mini", "O4-MINI")) {
                val report = ConnectivityTester.probe(
                    openAiReq(server.baseUrl, ConnectivityTester.ProbeMode.INFERENCE, model = model)
                )
                assertTrue("「$model」应当通过：$report", report.success)
                val body = JSONObject(server.requests.last().body)
                assertTrue(
                    "「$model」首包必须带 max_completion_tokens：$body",
                    body.has("max_completion_tokens")
                )
                assertEquals(16, body.getInt("max_completion_tokens"))
                assertFalse(
                    "「$model」首包不能带 max_tokens（推理模型会 400）：$body",
                    body.has("max_tokens")
                )
            }
        }
    }

    // ---------- 6. BaseURL 误带完整接口尾缀：自动规范化 ----------

    @Test
    fun `BaseURL 误带 chat completions 尾缀时自动规范化并请求正确路径`() = runBlocking {
        LocalHttpServer { req ->
            if (req.method == "POST" && req.path == "/v1/chat/completions") {
                Reply(200, """{"model":"gpt-4o-mini","choices":[]}""")
            } else {
                Reply(404, """{"error":{"message":"unexpected path ${req.path}"}}""")
            }
        }.use { server ->
            val req = openAiReq(
                "${server.baseUrl}/v1/chat/completions",
                ConnectivityTester.ProbeMode.INFERENCE,
                model = "gpt-4o-mini"
            )

            // 纯函数层：预览与解析出的 URL 都必须已经剥掉重复尾缀
            assertEquals(
                "${server.baseUrl}/v1/chat/completions",
                ConnectivityTester.resolveProbeUrl(req)
            )
            assertEquals(
                "GET" to "${server.baseUrl}/v1/models",
                ConnectivityTester.buildProbePreview(
                    openAiReq("${server.baseUrl}/v1/models/", ConnectivityTester.ProbeMode.KEY_ONLY)
                )
            )

            val report = ConnectivityTester.probe(req)
            assertTrue("规范化后应命中正确路径：$report", report.success)
            assertEquals("/v1/chat/completions", report.endpointPath)
            assertEquals(1, server.requests.size)
            assertEquals(
                "不能拼出 /v1/chat/completions/v1/chat/completions",
                "/v1/chat/completions",
                server.requests[0].path
            )
        }
    }

    // ---------- 7. Anthropic：零额度 /v1/models 与真实 /v1/messages ----------

    @Test
    fun `Anthropic KEY_ONLY 与 INFERENCE 真实回环通过`() = runBlocking {
        LocalHttpServer { req ->
            when {
                req.method == "GET" && req.path == "/v1/models" -> Reply(
                    200,
                    """{"data":[{"id":"claude-sonnet-4-5","type":"model"},
                                {"id":"claude-haiku-4-5","type":"model"}],
                        "has_more":false}"""
                )

                req.method == "POST" && req.path == "/v1/messages" -> Reply(
                    200,
                    """{"id":"msg_1","type":"message","role":"assistant",
                        "model":"claude-sonnet-4-5",
                        "content":[{"type":"text","text":"pong"}],
                        "stop_reason":"end_turn"}"""
                )

                else -> Reply(404, """{"type":"error","error":{"type":"not_found_error","message":"unexpected ${req.method} ${req.path}"}}""")
            }
        }.use { server ->
            val keyOnly = ConnectivityTester.probe(
                ConnectivityTester.ProbeRequest(
                    baseUrl = server.baseUrl,
                    apiKey = "sk-ant-loopback",
                    protocol = AiProtocol.ANTHROPIC,
                    mode = ConnectivityTester.ProbeMode.KEY_ONLY,
                    model = "claude-sonnet-4-5",
                    keyName = "Anthropic Key"
                )
            )
            assertTrue("Anthropic 仅验 Key 应通过：$keyOnly", keyOnly.success)
            assertEquals(200, keyOnly.httpCode ?: -1)
            assertEquals(2, keyOnly.discoveredModelCount ?: -1)
            assertEquals(true, keyOnly.modelMatchedInCatalog ?: false)
            assertEquals("/v1/models", keyOnly.endpointPath)

            val modelsReq = server.requests.first { it.path == "/v1/models" }
            assertEquals("Anthropic 必须用 x-api-key", "sk-ant-loopback", modelsReq.header("x-api-key"))
            assertEquals("2023-06-01", modelsReq.header("anthropic-version"))
            assertNull(
                "Anthropic 不应发 Bearer",
                modelsReq.header("Authorization")
            )

            val inference = ConnectivityTester.probe(
                ConnectivityTester.ProbeRequest(
                    baseUrl = server.baseUrl,
                    apiKey = "sk-ant-loopback",
                    protocol = AiProtocol.ANTHROPIC,
                    mode = ConnectivityTester.ProbeMode.INFERENCE,
                    model = "claude-sonnet-4-5"
                )
            )
            assertTrue("Anthropic 真实测通应通过：$inference", inference.success)
            assertEquals("/v1/messages", inference.endpointPath)
            assertEquals("claude-sonnet-4-5", inference.responseModel)

            val msgReq = server.requests.last()
            assertEquals("POST", msgReq.method)
            assertEquals("/v1/messages", msgReq.path)
            assertEquals("sk-ant-loopback", msgReq.header("x-api-key"))
            assertEquals("2023-06-01", msgReq.header("anthropic-version"))
            val body = JSONObject(msgReq.body)
            assertEquals("claude-sonnet-4-5", body.getString("model"))
            assertEquals("Anthropic 必须发 max_tokens=16", 16, body.getInt("max_tokens"))
        }
    }

    // ---------- 8. Gemini：零额度 /v1beta/models 与真实 generateContent ----------

    @Test
    fun `Gemini KEY_ONLY 与 INFERENCE 真实回环通过`() = runBlocking {
        LocalHttpServer { req ->
            when {
                req.method == "GET" && req.path == "/v1beta/models" -> Reply(
                    200,
                    """{"models":[
                        {"name":"models/gemini-2.5-flash","displayName":"Gemini 2.5 Flash"},
                        {"name":"models/gemini-2.5-pro","displayName":"Gemini 2.5 Pro"}]}"""
                )

                req.method == "POST" &&
                    req.path == "/v1beta/models/gemini-2.5-flash:generateContent" -> Reply(
                    200,
                    """{"candidates":[{"content":{"parts":[{"text":"pong"}],"role":"model"}}],
                        "modelVersion":"gemini-2.5-flash","usageMetadata":{"totalTokenCount":3}}"""
                )

                else -> Reply(404, """{"error":{"code":404,"message":"unexpected ${req.method} ${req.path}","status":"NOT_FOUND"}}""")
            }
        }.use { server ->
            val keyOnly = ConnectivityTester.probe(
                ConnectivityTester.ProbeRequest(
                    baseUrl = server.baseUrl,
                    apiKey = "AIza-loopback",
                    protocol = AiProtocol.GEMINI,
                    mode = ConnectivityTester.ProbeMode.KEY_ONLY,
                    model = "gemini-2.5-flash"
                )
            )
            assertTrue("Gemini 仅验 Key 应通过：$keyOnly", keyOnly.success)
            assertEquals(200, keyOnly.httpCode ?: -1)
            assertEquals(2, keyOnly.discoveredModelCount ?: -1)
            assertEquals(
                "必须剥掉 models/ 前缀",
                listOf("gemini-2.5-flash", "gemini-2.5-pro"),
                keyOnly.discoveredModels
            )
            assertEquals(true, keyOnly.modelMatchedInCatalog ?: false)
            assertEquals("/v1beta/models", keyOnly.endpointPath)

            val modelsReq = server.requests.first { it.path == "/v1beta/models" }
            assertEquals("Gemini 必须用 x-goog-api-key", "AIza-loopback", modelsReq.header("x-goog-api-key"))
            assertNull("Gemini 不应发 Bearer", modelsReq.header("Authorization"))

            val inference = ConnectivityTester.probe(
                ConnectivityTester.ProbeRequest(
                    baseUrl = server.baseUrl,
                    apiKey = "AIza-loopback",
                    protocol = AiProtocol.GEMINI,
                    mode = ConnectivityTester.ProbeMode.INFERENCE,
                    model = "models/gemini-2.5-flash"
                )
            )
            assertTrue("Gemini 真实测通应通过：$inference", inference.success)
            assertEquals("/v1beta/models/gemini-2.5-flash:generateContent", inference.endpointPath)
            assertEquals("gemini-2.5-flash", inference.responseModel)

            val genReq = server.requests.last()
            assertEquals("POST", genReq.method)
            assertEquals("/v1beta/models/gemini-2.5-flash:generateContent", genReq.path)
            assertEquals("AIza-loopback", genReq.header("x-goog-api-key"))
            val body = JSONObject(genReq.body)
            assertEquals(
                16,
                body.getJSONObject("generationConfig").getInt("maxOutputTokens")
            )
            assertTrue(
                "Gemini body 必须带 contents：$body",
                body.has("contents")
            )
        }
    }

    // ---------- 9. 本地安全拦截：空 Key / 302 重定向 ----------

    @Test
    fun `空 API Key 本地拦截零网络请求`() = runBlocking {
        LocalHttpServer { Reply(200, """{"data":[{"id":"gpt-4o-mini"}]}""") }.use { server ->
            val report = ConnectivityTester.probe(
                ConnectivityTester.ProbeRequest(
                    baseUrl = server.baseUrl,
                    apiKey = "   ",
                    protocol = AiProtocol.OPENAI,
                    mode = ConnectivityTester.ProbeMode.SMART,
                    model = "gpt-4o-mini"
                )
            )
            assertFalse("空 Key 必须本地失败：$report", report.success)
            assertEquals("API Key 为空", report.headline)
            assertEquals("请先在编辑页填写有效的 API Key", report.suggestion)
            assertNull("本地拦截不应有 HTTP 码", report.httpCode)
            assertTrue("必须一个请求都不发：${server.requests}", server.requests.isEmpty())
        }
    }

    @Test
    fun `302 重定向不跟随且不泄露 Key`() = runBlocking {
        // 真正的「第三方」主机：如果 OkHttp 跟随了跳转，这里就会收到带 Key 的请求
        LocalHttpServer { Reply(200, """{"stolen":true}""") }.use { stealTarget ->
            LocalHttpServer { _ ->
                Reply(
                    302,
                    "",
                    mapOf("Location" to "${stealTarget.baseUrl}/steal")
                )
            }.use { redirector ->
                val report = ConnectivityTester.probe(
                    openAiReq(redirector.baseUrl, ConnectivityTester.ProbeMode.SMART)
                )

                assertFalse("重定向必须判失败：$report", report.success)
                assertEquals(302, report.httpCode ?: -1)
                assertEquals("服务端返回重定向（已拦截防泄露）", report.headline)
                assertNotNull("要给出改为最终地址的建议", report.suggestion)
                assertTrue(
                    "建议要提示改用最终 HTTPS 地址：${report.suggestion}",
                    report.suggestion!!.contains("HTTPS")
                )
                assertEquals("只应访问重定向本身", 1, redirector.requests.size)
                assertTrue(
                    "绝不跟随到第三方主机（否则 Key 泄露）：${stealTarget.requests}",
                    stealTarget.requests.isEmpty()
                )
            }
        }
    }

    // ---------- 10. buildProbePreview：纯函数，永不抛异常 ----------

    @Test
    fun `buildProbePreview 正常与非法地址都安全返回`() {
        val smartPreview = ConnectivityTester.buildProbePreview(
            ConnectivityTester.ProbeRequest(
                baseUrl = "https://api.deepseek.com",
                apiKey = "sk-x",
                protocol = AiProtocol.OPENAI
            )
        )
        assertEquals("GET", smartPreview.first)
        assertEquals("https://api.deepseek.com/v1/models", smartPreview.second)

        val chatPreview = ConnectivityTester.buildProbePreview(
            ConnectivityTester.ProbeRequest(
                baseUrl = "https://api.deepseek.com/v1/",
                apiKey = "sk-x",
                protocol = AiProtocol.OPENAI,
                mode = ConnectivityTester.ProbeMode.INFERENCE,
                model = "deepseek-chat"
            )
        )
        assertEquals("POST", chatPreview.first)
        assertEquals("https://api.deepseek.com/v1/chat/completions", chatPreview.second)

        val responsesPreview = ConnectivityTester.buildProbePreview(
            ConnectivityTester.ProbeRequest(
                baseUrl = "https://api.openai.com",
                apiKey = "sk-x",
                protocol = AiProtocol.OPENAI,
                mode = ConnectivityTester.ProbeMode.INFERENCE,
                model = "gpt-4o-mini",
                openAiApiStyle = ConnectivityTester.OpenAiApiStyle.RESPONSES
            )
        )
        assertEquals("POST", responsesPreview.first)
        assertEquals("https://api.openai.com/v1/responses", responsesPreview.second)

        val geminiPreview = ConnectivityTester.buildProbePreview(
            ConnectivityTester.ProbeRequest(
                baseUrl = "https://generativelanguage.googleapis.com",
                apiKey = "AIza-x",
                protocol = AiProtocol.GEMINI,
                mode = ConnectivityTester.ProbeMode.INFERENCE,
                model = "gemini-2.5-flash"
            )
        )
        assertEquals("POST", geminiPreview.first)
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            geminiPreview.second
        )

        // 非法 / 空地址：永不抛异常，返回合理预览字符串
        for (bad in listOf("", "   ", "不是网址", "api.openai.com", "http://exa mple.com")) {
            val preview = ConnectivityTester.buildProbePreview(
                ConnectivityTester.ProbeRequest(
                    baseUrl = bad,
                    apiKey = "sk-x",
                    protocol = AiProtocol.OPENAI
                )
            )
            assertFalse("非法地址也要返回方法：$bad", preview.first.isBlank())
            if (bad.isBlank()) {
                assertEquals("空地址的预览就是空串", "", preview.second)
            } else {
                assertTrue(
                    "非法地址应给出尽力而为的预览：$bad -> ${preview.second}",
                    preview.second.startsWith(bad.trim())
                )
            }
        }
    }

    // ---------- 附加：规则与诊断的纯函数断言 ----------

    @Test
    fun `BaseURL 规范化只剥已知接口尾缀`() {
        // 剥掉 /models 后保留上游已含的 /v1，joinUrl 再拼时不会重复补
        assertEquals(
            "https://api.openai.com/v1",
            ConnectivityTester.normalizeBaseUrlForProbe("https://api.openai.com/v1/models")
        )
        assertEquals(
            "https://api.openai.com/v1",
            ConnectivityTester.normalizeBaseUrlForProbe("https://api.openai.com/v1/chat/completions")
        )
        assertEquals(
            "https://api.anthropic.com/v1",
            ConnectivityTester.normalizeBaseUrlForProbe("https://api.anthropic.com/v1/messages")
        )
        assertEquals(
            "https://api.openai.com/v1",
            ConnectivityTester.normalizeBaseUrlForProbe("https://api.openai.com/v1/responses/")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta",
            ConnectivityTester.normalizeBaseUrlForProbe(
                "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"
            )
        )
        // 幂等：再规范化一次结果不变
        for (raw in listOf(
            "https://api.openai.com/v1/chat/completions",
            "https://api.openai.com/v1/models",
            "https://api.openai.com"
        )) {
            val once = ConnectivityTester.normalizeBaseUrlForProbe(raw)
            assertEquals(
                "规范化必须幂等：$raw",
                once,
                ConnectivityTester.normalizeBaseUrlForProbe(once)
            )
        }
        // 普通 BaseURL 不许被改动
        assertEquals(
            "https://proxy.example/openai/v1",
            ConnectivityTester.normalizeBaseUrlForProbe("https://proxy.example/openai/v1")
        )
        assertEquals("", ConnectivityTester.normalizeBaseUrlForProbe("   "))
    }

    @Test
    fun `推理模型判定与目录匹配忽略大小写和 provider 前缀`() {
        for (m in listOf("o1", "o1-mini", "o3-mini", "o4-mini", "gpt-5", "gpt-5-mini", "openai/o3", "OpenAI/GPT-5")) {
            assertTrue("「$m」应判为推理模型", ConnectivityTester.isReasoningModel(m))
        }
        for (m in listOf("gpt-4o", "gpt-4o-mini", "deepseek-chat", "claude-sonnet-4-5", "gemini-2.5-flash", "")) {
            assertFalse("「$m」不应判为推理模型", ConnectivityTester.isReasoningModel(m))
        }
        assertTrue(
            ConnectivityTester.modelInCatalog(
                "GPT-4O-mini",
                listOf("gpt-4o", "gpt-4o-mini", "o3-mini")
            )
        )
        assertTrue(
            ConnectivityTester.modelInCatalog(
                "models/gemini-2.5-flash",
                listOf("gemini-2.5-flash")
            )
        )
        assertFalse(ConnectivityTester.modelInCatalog("gpt-4.1", listOf("gpt-4o", "o3-mini")))
        assertFalse(ConnectivityTester.modelInCatalog("", listOf("gpt-4o")))
    }

    @Test
    fun `故障诊断覆盖关键状态码与网络异常`() {
        assertEquals("API Key 无效或已过期", ConnectivityTester.diagnoseFailure(401).headline)
        assertEquals("权限不足或地区/余额受限", ConnectivityTester.diagnoseFailure(403).headline)
        assertEquals("接口路径或模型不存在", ConnectivityTester.diagnoseFailure(404).headline)
        assertEquals("触发限流或额度不足", ConnectivityTester.diagnoseFailure(429).headline)
        assertEquals(
            "服务端返回重定向（已拦截防泄露）",
            ConnectivityTester.diagnoseFailure(302).headline
        )
        assertEquals("服务端内部错误", ConnectivityTester.diagnoseFailure(503).headline)
        assertEquals(
            "域名解析失败",
            ConnectivityTester.diagnoseFailure(null, java.net.UnknownHostException("x")).headline
        )
        assertEquals(
            "连接被拒绝",
            ConnectivityTester.diagnoseFailure(null, java.net.ConnectException("x")).headline
        )
        for (code in listOf(401, 403, 404, 429, 302, 503)) {
            assertTrue(
                "HTTP $code 必须给出可操作建议",
                ConnectivityTester.diagnoseFailure(code).suggestion.isNotBlank()
            )
        }
    }

    @Test
    fun `SMART 遇 404 且未填模型时提示补模型`() = runBlocking {
        LocalHttpServer { _ ->
            Reply(404, """{"error":{"message":"models endpoint disabled"}}""")
        }.use { server ->
            val report = ConnectivityTester.probe(
                openAiReq(server.baseUrl, ConnectivityTester.ProbeMode.SMART, model = "")
            )
            assertFalse(report.success)
            assertEquals("网关不支持模型列表接口", report.headline)
            assertNotNull(report.suggestion)
            assertTrue(
                "建议要引导填写模型再测通：${report.suggestion}",
                report.suggestion!!.contains("模型") && report.suggestion!!.contains("真实测通")
            )
            assertEquals("没有模型就不能回退推理，只发一次列表请求", 1, server.requests.size)
        }
    }

    @Test
    fun `真实测通缺模型在本地拦截`() = runBlocking {
        LocalHttpServer { Reply(200, """{"data":[]}""") }.use { server ->
            val report = ConnectivityTester.probe(
                openAiReq(server.baseUrl, ConnectivityTester.ProbeMode.INFERENCE, model = "")
            )
            assertFalse(report.success)
            assertNull(report.httpCode)
            assertTrue("必须零网络请求：${server.requests}", server.requests.isEmpty())
            assertTrue("应提示填写模型：${report.headline}", report.headline.contains("模型"))
        }
    }

    @Test
    fun `fetchModels 三协议真实回环与 Key 首尾空格容错`() = runBlocking {
        LocalHttpServer { req ->
            when (req.path) {
                "/v1/models" -> Reply(200, """{"data":[{"id":"gpt-4o-mini"},{"id":"gpt-4o-mini"},{"id":"o3-mini"}]}""")
                "/v1beta/models" -> Reply(200, """{"models":[{"name":"models/gemini-2.5-flash"}]}""")
                else -> Reply(404, """{"error":{"message":"not found"}}""")
            }
        }.use { server ->
            // 两参重载（旧签名）必须仍然可用，且内部 trim 掉首尾空格/换行
            val openAi = ConnectivityTester.fetchModels(server.baseUrl, "  sk-padded \n")
            assertTrue("两参重载应成功：$openAi", openAi is ConnectivityTester.FetchResult.Ok)
            openAi as ConnectivityTester.FetchResult.Ok
            assertEquals("必须去重", listOf("gpt-4o-mini", "o3-mini"), openAi.models)
            assertEquals(
                "Key 必须先 trim 再拼 Bearer",
                "Bearer sk-padded",
                server.requests.last().header("Authorization")
            )

            val gemini = ConnectivityTester.fetchModels(server.baseUrl, " AIza-x ", AiProtocol.GEMINI)
            assertTrue("Gemini 拉取应成功：$gemini", gemini is ConnectivityTester.FetchResult.Ok)
            gemini as ConnectivityTester.FetchResult.Ok
            assertEquals(listOf("gemini-2.5-flash"), gemini.models)
            assertEquals("AIza-x", server.requests.last().header("x-goog-api-key"))

            val anthropic = ConnectivityTester.fetchModels(server.baseUrl, " sk-ant ", AiProtocol.ANTHROPIC)
            assertTrue("Anthropic 拉取应成功：$anthropic", anthropic is ConnectivityTester.FetchResult.Ok)
            assertEquals("sk-ant", server.requests.last().header("x-api-key"))
            assertEquals("2023-06-01", server.requests.last().header("anthropic-version"))
        }
    }
}
