package com.boxkey.vault.ai

import android.os.SystemClock
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * OpenAI 兼容连通性测试（PRD 3.6，M2），P2 扩展 Anthropic / Gemini。
 * 六种端点：OpenAI 的 /v1/models、/v1/chat/completions、/v1/responses，
 * Anthropic 的 /v1/messages，Gemini 的 /v1beta/models 与 :generateContent。
 * 失败时给出详细原因：HTTP 状态码 + 服务端错误消息，或网络层分类错误。
 */
object ConnectivityTester {

    /**
     * @param consumesQuota 真实调用会消耗（极少）额度；GET 列表类端点只验 Key。
     * @param requiresModel 必须携带模型 ID 才能发请求（列表类端点为 false）。
     */
    enum class Endpoint(
        val label: String,
        val path: String,
        val consumesQuota: Boolean,
        val requiresModel: Boolean
    ) {
        MODELS("GET /v1/models（OpenAI · 仅验 Key 不耗额）", "/v1/models", false, false),
        CHAT("POST /v1/chat/completions（OpenAI · 消耗极少额度）", "/v1/chat/completions", true, true),
        RESPONSES("POST /v1/responses（OpenAI Responses · 消耗极少额度）", "/v1/responses", true, true),
        ANTHROPIC_MESSAGES("POST /v1/messages（Anthropic · 消耗极少额度）", "/v1/messages", true, true),
        GEMINI_MODELS("GET /v1beta/models（Gemini · 仅验 Key 不耗额）", "/v1beta/models", false, false),
        GEMINI_GENERATE(
            "POST /v1beta/models/{model}:generateContent（Gemini · 消耗极少额度）",
            "/v1beta/models/{model}:generateContent",
            true,
            true
        )
    }

    sealed interface Result {
        /** 测试通过：HTTP 状态码 + 延迟 + 摘要（chat/responses 返回的模型名，models 返回模型数）。 */
        data class Success(val code: Int, val latencyMs: Long, val summary: String) : Result

        /** 测试失败：详细原因。code=null 表示网络层失败（未拿到 HTTP 响应）。 */
        data class Failure(val code: Int?, val latencyMs: Long, val reason: String) : Result
    }

    /** 连通性测试专用客户端（配置见 [defaultClient]）。 */
    private val client: OkHttpClient = defaultClient()

    /**
     * 连通性测试专用客户端（internal 便于 JVM 单测直接断言配置）。
     *
     * `followRedirects(false)` + `followSslRedirects(false)`：**彻底关闭 3xx 跟随**。
     * OkHttp 默认会跟随跳转，且跨主机时仍可能把 `Authorization: Bearer <apiKey>` /
     * `x-api-key` / `x-goog-api-key` 复制到新请求上——服务端一旦返回 302 指向外部地址，
     * Key 就会泄露；HTTPS → HTTP 的降级跳转还会让 Key 走明文信道。
     * 这里让 3xx 直接以响应结束并交给 [parseErrorBody] 给出明确安全提示。
     */
    internal fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    /** BaseURL 不合法时的统一文案（不联网、不抛异常）。 */
    private const val INVALID_BASE_URL = "BaseURL 不是合法的 http(s) 地址"

    /**
     * 拼接 BaseURL 与 /v1 路径：BaseURL 已含 /v1 时不再重复补，
     * 避免 …/v1 + /v1/models 拼出 v1/v1/models。
     *
     * 判断只看**路径部分**（协议头与域名之后），所以：
     * - `https://v1.example.com`（域名里带 v1）会正常补 `/v1/models`；
     * - `/v10`、`/v1beta` 这类前缀相似的路径不会被误判成 `v1`。
     * 设为 internal 以便 JVM 单测直接验证拼接边界。
     */
    internal fun joinUrl(baseUrl: String, path: String): String {
        val base = baseUrl.trim().trimEnd('/')
        val afterScheme = base.substringAfter("://", base)
        // afterScheme 形如 host[:port][/path]；取第一段 '/' 之后的部分即路径
        val pathPart = afterScheme.substringAfter('/', "")
        val baseHasV1 = pathPart == "v1" ||
            pathPart.endsWith("/v1") ||
            pathPart.contains("/v1/") ||
            pathPart.startsWith("v1/")
        return if (baseHasV1) base + path.removePrefix("/v1") else base + path
    }

    /**
     * 拼接 Gemini BaseURL 与 `/v1beta/...` 路径，规则与 [joinUrl] 完全对称：
     * BaseURL 路径部分已含 `/v1beta` 时去掉 path 的前缀 `/v1beta`，避免拼出 `v1beta/v1beta`。
     *
     * 只看路径部分，所以 `https://v1beta.example.com` 这类域名不受影响；
     * `/v1`、`/v10` 也不会被误当成已含 `/v1beta`。
     * internal 以便 JVM 单测直接验证拼接边界。
     */
    internal fun joinGeminiUrl(baseUrl: String, path: String): String {
        val base = baseUrl.trim().trimEnd('/')
        val afterScheme = base.substringAfter("://", base)
        val pathPart = afterScheme.substringAfter('/', "")
        val baseHasV1Beta = pathPart == "v1beta" ||
            pathPart.endsWith("/v1beta") ||
            pathPart.contains("/v1beta/") ||
            pathPart.startsWith("v1beta/")
        return if (baseHasV1Beta) base + path.removePrefix("/v1beta") else base + path
    }

    /* ============ 端点地址与模型 ID 的本地安全校验 ============ */

    /** 公网明文 HTTP 的统一拦截文案（含 Key 的请求绝不能走公网明文信道）。 */
    internal const val INSECURE_ENDPOINT_REASON =
        "公网地址必须使用 HTTPS，仅本机与局域网私网 IP 允许 HTTP"

    /** 模型 ID 非法（会被嵌进 URL 路径，必须防路径穿越/参数注入）的文案。 */
    internal const val UNSAFE_MODEL_REASON = "模型 ID 包含非法字符"

    /** 模型 ID 里一律禁止的字符：路径分隔符、查询/片段分隔符、userinfo 分隔符与百分号编码。 */
    private const val MODEL_FORBIDDEN_CHARS = "/\\?#@%"

    /**
     * 端点地址安全判定，规则与 `BackupUploader.isSafeUploadUrl` 完全一致：
     * - `https` → 放行；
     * - `http` → 仅放行 `localhost` / `::1` / `[::1]` 与严格四段十进制私网、回环 IPv4
     *   （`127.*`、`10.*`、`192.168.*`、`172.16.*`..`172.31.*`）；
     * - 其它协议、非法 URL → 拒绝。
     *
     * 必须拒绝公网 `http://`：请求头里带 `Authorization: Bearer …` / `x-api-key` /
     * `x-goog-api-key`，明文信道会被同网段嗅探。也**不**放行 `*.local` 这类 mDNS 域名：
     * 公用 Wi-Fi 下同网段恶意设备可以抢注该名字，把 Key 引到攻击者主机。
     * 本机 / 局域网 HTTP 是 Ollama、vLLM 等自建推理服务的常态，必须保留。
     */
    fun isSafeEndpointUrl(url: String): Boolean {
        val parsed = url.trim().toHttpUrlOrNull() ?: return false
        when (parsed.scheme) {
            "https" -> return true
            "http" -> Unit
            else -> return false
        }
        val host = parsed.host.lowercase()
        if (host == "localhost" || host == "::1" || host == "[::1]") return true
        return isPrivateIpv4(host)
    }

    /** 私网/回环 IPv4 判定（仅接受严格四段十进制，避免域名误判）。 */
    private fun isPrivateIpv4(host: String): Boolean {
        val parts = host.split(".")
        if (parts.size != 4) return false
        val nums = parts.map { it.toIntOrNull() ?: return false }
        if (nums.any { it !in 0..255 }) return false
        return when {
            nums[0] == 127 -> true                      // 回环 127.0.0.0/8
            nums[0] == 10 -> true                       // 10.0.0.0/8
            nums[0] == 192 && nums[1] == 168 -> true    // 192.168.0.0/16
            nums[0] == 172 && nums[1] in 16..31 -> true // 172.16.0.0/12
            else -> false
        }
    }

    /**
     * Gemini 模型 ID 是否可安全嵌入 URL 路径。
     *
     * 模型 ID 来自用户输入，`/v1beta/models/{model}:generateContent` 是直接字符串替换，
     * 不校验就可能被 `../` 穿越路径、被 `?` / `#` 截断或改写查询串、被 `@` 改写 authority。
     * 因此这里只接受「单段、无空白、无控制字符」的 ID（`gemini-2.5-flash` 这类合法值仍通过）。
     */
    internal fun isSafeModelPathSegment(cleanModel: String): Boolean {
        if (cleanModel.isEmpty()) return false
        if (cleanModel.contains("..")) return false
        for (ch in cleanModel) {
            if (ch.isWhitespace() || ch.isISOControl()) return false
            if (ch in MODEL_FORBIDDEN_CHARS) return false
        }
        return true
    }

    suspend fun run(
        baseUrl: String,
        apiKey: String,
        model: String,
        endpoint: Endpoint
    ): Result = withContext(Dispatchers.IO) {
        // 先判空 + 校验 URL：非法地址直接给出结论，不让 OkHttp 抛 IllegalArgumentException 闪退
        if (baseUrl.isBlank()) {
            return@withContext Result.Failure(null, 0L, INVALID_BASE_URL)
        }
        // Gemini 生成端点的模型 ID 要嵌进 URL：空模型没有可替换值，本地直接拦下
        val cleanModel = model.trim().removePrefix("models/")
        if (endpoint == Endpoint.GEMINI_GENERATE && cleanModel.isBlank()) {
            return@withContext Result.Failure(null, 0L, "请先选择或填写模型 ID")
        }
        // 模型 ID 会被拼进 URL 路径：必须在构造 URL 之前拦下路径穿越 / 查询串注入
        if (endpoint == Endpoint.GEMINI_GENERATE && !isSafeModelPathSegment(cleanModel)) {
            return@withContext Result.Failure(null, 0L, UNSAFE_MODEL_REASON)
        }
        val path = if (endpoint == Endpoint.GEMINI_GENERATE) {
            endpoint.path.replace("{model}", cleanModel)
        } else {
            endpoint.path
        }
        val url = when (endpoint) {
            Endpoint.GEMINI_MODELS, Endpoint.GEMINI_GENERATE -> joinGeminiUrl(baseUrl, path)
            else -> joinUrl(baseUrl, path)
        }
        val httpUrl = url.toHttpUrlOrNull()
            ?: return@withContext Result.Failure(null, 0L, INVALID_BASE_URL)
        // 地址合法但协议不安全（公网明文 HTTP）：零网络请求直接拒绝，也不碰 SystemClock
        if (!isSafeEndpointUrl(url)) {
            return@withContext Result.Failure(null, 0L, INSECURE_ENDPOINT_REASON)
        }

        // 构造阶段同样可能抛（如 apiKey 含控制字符导致 header 非法）；此时尚未发请求，延迟记 0
        // 计时放在真正发请求之前，非法入参路径完全不碰 SystemClock
        val request = try {
            when (endpoint) {
                Endpoint.MODELS -> Request.Builder()
                    .url(httpUrl)
                    .header("Authorization", "Bearer $apiKey")
                    .get()
                    .build()

                Endpoint.CHAT -> {
                    val body = JSONObject()
                        .put("model", model)
                        .put("stream", false)
                        .put("max_tokens", 1)
                        .put(
                            "messages",
                            JSONArray().put(
                                JSONObject().put("role", "user").put("content", "ping")
                            )
                        )
                    Request.Builder()
                        .url(httpUrl)
                        .header("Authorization", "Bearer $apiKey")
                        .post(body.toString().toRequestBody(jsonMedia))
                        .build()
                }

                Endpoint.RESPONSES -> {
                    val body = JSONObject()
                        .put("model", model)
                        .put("input", "ping")
                        .put("max_output_tokens", 16)
                    Request.Builder()
                        .url(httpUrl)
                        .header("Authorization", "Bearer $apiKey")
                        .post(body.toString().toRequestBody(jsonMedia))
                        .build()
                }

                Endpoint.ANTHROPIC_MESSAGES -> {
                    // Anthropic 用 x-api-key（不是 Bearer），且必须带 anthropic-version
                    val body = JSONObject()
                        .put("model", model)
                        .put("max_tokens", 1)
                        .put(
                            "messages",
                            JSONArray().put(
                                JSONObject().put("role", "user").put("content", "ping")
                            )
                        )
                    Request.Builder()
                        .url(httpUrl)
                        .header("x-api-key", apiKey)
                        .header("anthropic-version", "2023-06-01")
                        .post(body.toString().toRequestBody(jsonMedia))
                        .build()
                }

                Endpoint.GEMINI_MODELS -> Request.Builder()
                    .url(httpUrl)
                    .header("x-goog-api-key", apiKey)
                    .get()
                    .build()

                Endpoint.GEMINI_GENERATE -> {
                    // Gemini 用 x-goog-api-key；模型 ID 已在 URL 中，body 只放内容
                    val body = JSONObject()
                        .put(
                            "contents",
                            JSONArray().put(
                                JSONObject().put(
                                    "parts",
                                    JSONArray().put(JSONObject().put("text", "ping"))
                                )
                            )
                        )
                        .put("generationConfig", JSONObject().put("maxOutputTokens", 1))
                    Request.Builder()
                        .url(httpUrl)
                        .header("x-goog-api-key", apiKey)
                        .post(body.toString().toRequestBody(jsonMedia))
                        .build()
                }
            }
        } catch (e: Exception) {
            return@withContext Result.Failure(null, 0L, "请求参数不合法：${e.message}")
        }

        val start = SystemClock.elapsedRealtime()
        try {
            client.newCall(request).execute().use { resp ->
                val latency = SystemClock.elapsedRealtime() - start
                val text = try {
                    resp.body?.string().orEmpty()
                } catch (e: Exception) {
                    ""
                }
                if (resp.isSuccessful) {
                    Result.Success(resp.code, latency, summarize(endpoint, text))
                } else {
                    Result.Failure(resp.code, latency, parseErrorBody(text, resp.code))
                }
            }
        } catch (e: Exception) {
            Result.Failure(null, SystemClock.elapsedRealtime() - start, describeNetworkError(e))
        }
    }

    private fun summarize(endpoint: Endpoint, body: String): String = try {
        when (endpoint) {
            Endpoint.MODELS -> {
                val n = JSONObject(body).optJSONArray("data")?.length() ?: -1
                if (n >= 0) "服务端共 ${n} 个模型" else "通过"
            }

            Endpoint.CHAT -> {
                val obj = JSONObject(body)
                val model = obj.optString("model").ifBlank { null }
                (model?.let { "模型 $it 应答正常" } ?: "应答正常")
            }

            Endpoint.RESPONSES -> {
                val obj = JSONObject(body)
                val model = obj.optString("model").ifBlank { null }
                (model?.let { "模型 $it 应答正常" } ?: "应答正常")
            }

            Endpoint.ANTHROPIC_MESSAGES -> {
                val obj = JSONObject(body)
                val model = obj.optString("model").ifBlank { null }
                model?.let { "模型 $it 应答正常" } ?: "Anthropic 应答正常"
            }

            Endpoint.GEMINI_MODELS -> {
                val n = JSONObject(body).optJSONArray("models")?.length() ?: -1
                if (n >= 0) "服务端共 ${n} 个 Gemini 模型" else "Gemini 应答正常"
            }

            Endpoint.GEMINI_GENERATE -> {
                val obj = JSONObject(body)
                val version = obj.optString("modelVersion").ifBlank { null }
                val candidates = obj.optJSONArray("candidates")?.length() ?: 0
                when {
                    version != null -> "Gemini 应答正常（$version）"
                    candidates > 0 -> "Gemini 应答正常"
                    else -> "Gemini 应答正常（未返回 candidates）"
                }
            }
        }
    } catch (e: Exception) {
        "通过（响应非标准 JSON，但 HTTP 正常）"
    }

    /**
     * 解析错误体，兼容三类服务端：
     * - OpenAI：`{"error":{"message","type","code"}}`
     * - Anthropic：`{"type":"error","error":{"type","message"}}`（同一结构，无 code）
     * - Gemini：`{"error":{"code","message","status"}}`
     * 非 JSON 时附原始片段。
     */
    fun parseErrorBody(text: String, code: Int): String {
        val head = "HTTP $code"
        // 客户端已彻底关闭 3xx 跟随（见 defaultClient）：把重定向当成明确的安全拒绝，
        // 而不是当成普通错误体解析，否则用户只会看到「服务端未返回错误详情」这种无用文案。
        if (code in 300..399) {
            return "$head：服务端返回重定向，为防止 API Key 泄露已拒绝自动跟随，请填写最终 HTTPS 地址"
        }
        try {
            val err = JSONObject(text).optJSONObject("error")
            if (err != null) {
                val msg = err.optString("message")
                val type = err.optString("type")
                val codeStr = err.optString("code")
                val status = err.optString("status")
                return buildString {
                    append(head)
                    if (msg.isNotBlank()) append("：").append(msg.take(200))
                    if (codeStr.isNotBlank() && codeStr != "null") append("（code=").append(codeStr).append("）")
                    if (type.isNotBlank() && type != "null") append("（type=").append(type).append("）")
                    if (status.isNotBlank() && status != "null") append("（status=").append(status).append("）")
                }
            }
        } catch (e: Exception) {
            // 非 JSON 响应体
        }
        return if (text.isNotBlank()) "$head：${text.take(160)}" else "$head（服务端未返回错误详情）"
    }

    /** 网络层异常分类 → 人话。 */
    fun describeNetworkError(e: Exception): String = when (e) {
        is SocketTimeoutException ->
            "连接/响应超时（10 秒）：服务器无响应、BaseURL 路径错误或网络不通"
        is UnknownHostException ->
            "域名解析失败：BaseURL 域名不存在，或设备当前无网络"
        is ConnectException ->
            "连接被拒绝：主机可达但端口未开放（服务未启动或端口写错）"
        is SSLException ->
            "SSL/TLS 错误：${e.message?.take(140) ?: "证书校验失败"}（http 明文地址请使用 http:// 前缀）"
        is SocketException ->
            "连接异常断开：${e.message?.take(140)}"
        else ->
            "网络错误：${e.message?.take(160) ?: e.javaClass.simpleName}"
    }

    /** 拉取模型结果（ADR-005 v3：编辑页「从 /models 获取」）。 */
    sealed interface FetchResult {
        data class Ok(val models: List<String>, val latencyMs: Long) : FetchResult
        data class Fail(val code: Int?, val latencyMs: Long, val reason: String) : FetchResult
    }

    /** GET {baseUrl}/v1/models（BaseURL 已含 /v1 时直接拼 /models），解析 data[].id 列表。 */
    suspend fun fetchModels(baseUrl: String, apiKey: String): FetchResult =
        withContext(Dispatchers.IO) {
            // 与 run() 一致：先校验地址，非法地址/构造失败都转成 Fail，绝不向上抛
            if (baseUrl.isBlank()) {
                return@withContext FetchResult.Fail(null, 0L, INVALID_BASE_URL)
            }
            val url = joinUrl(baseUrl, "/v1/models")
            val httpUrl = url.toHttpUrlOrNull()
                ?: return@withContext FetchResult.Fail(null, 0L, INVALID_BASE_URL)
            // 与 run() 一致：公网明文 HTTP 一律本地拒绝，零网络请求
            if (!isSafeEndpointUrl(url)) {
                return@withContext FetchResult.Fail(null, 0L, INSECURE_ENDPOINT_REASON)
            }
            val request = try {
                Request.Builder()
                    .url(httpUrl)
                    .header("Authorization", "Bearer $apiKey")
                    .get()
                    .build()
            } catch (e: Exception) {
                return@withContext FetchResult.Fail(null, 0L, "请求参数不合法：${e.message}")
            }
            val start = SystemClock.elapsedRealtime()
            try {
                client.newCall(request).execute().use { resp ->
                    val latency = SystemClock.elapsedRealtime() - start
                    val text = try {
                        resp.body?.string().orEmpty()
                    } catch (e: Exception) {
                        ""
                    }
                    if (!resp.isSuccessful) {
                        return@use FetchResult.Fail(resp.code, latency, parseErrorBody(text, resp.code))
                    }
                    val ids = mutableListOf<String>()
                    val arr = JSONObject(text).optJSONArray("data") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val id = arr.optJSONObject(i)?.optString("id")
                        if (!id.isNullOrBlank()) ids.add(id)
                    }
                    if (ids.isEmpty()) {
                        FetchResult.Fail(resp.code, latency, "服务端返回的模型列表为空")
                    } else {
                        FetchResult.Ok(ids.distinct(), latency)
                    }
                }
            } catch (e: Exception) {
                FetchResult.Fail(null, SystemClock.elapsedRealtime() - start, describeNetworkError(e))
            }
        }
}
