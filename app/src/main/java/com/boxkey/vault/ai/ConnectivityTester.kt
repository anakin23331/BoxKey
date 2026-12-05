package com.boxkey.vault.ai

import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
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
 *
 * v2 波次追加「探测引擎」[probe]：用户不再需要背 6 条生僻路径，只需选择
 * [ProbeMode]（智能 / 仅验 Key / 真实测通），由引擎决定请求哪一个端点、
 * 是否回退到真实推理、以及 `max_tokens` 字段如何兼容。
 *
 * 纯 JVM 可测：类里**不再引用任何 `android.*`**，计时统一用 [System.nanoTime]
 * 换算毫秒（`SystemClock` 在纯 JVM 单测里是会抛异常的桩），因此单测可以
 * 直接起 `com.sun.net.httpserver.HttpServer` 跑真实 OkHttp 端到端回环。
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

    /** 推理探测专用客户端（见 [defaultProbeClient]）。 */
    private val probeClient: OkHttpClient = defaultProbeClient()

    /**
     * 推理探测专用客户端：把**读超时放宽到 20 秒**。
     *
     * `/v1/models` 这类列表请求 10 秒足够，但真实推理（尤其是思维链模型 / 中转站
     * 排队）首包经常超过 10 秒；继续复用 10 秒读超时会把「慢」误判成「不通」。
     * 重定向仍彻底关闭，理由同 [defaultClient]。
     */
    internal fun defaultProbeClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    /** BaseURL 不合法时的统一文案（不联网、不抛异常）。 */
    private const val INVALID_BASE_URL = "BaseURL 不是合法的 http(s) 地址"

    /** 单次探测请求携带的极小 token 上限：只验证通路，不产生有意义的生成量。 */
    private const val PROBE_MAX_TOKENS = 16

    /** Anthropic 必带的协议版本号。 */
    private const val ANTHROPIC_VERSION = "2023-06-01"

    /**
     * 拼接 BaseURL 与 /v1 路径：BaseURL 已含 /v1 时不再重复补，
     * 避免 …/v1 + /v1/models 拼出 v1/v1/models。
     *
     * 判断只看**路径部分**（协议头与域名之后），所以：
     * - `https://v1.example.com`（域名里带 v1）会正常补 `/v1/models`；
     * - `/v10`、`/v1beta` 这类前缀相似的路径不会被误判成 `v1`。
     * 设为 internal 以便 JVM 单测直接验证拼接边界。
     *
     * 注意：v2 探测引擎的「剥除完整接口后缀」逻辑在 [normalizeBaseUrlForProbe]，
     * **不修改**本函数的既有行为，避免影响 `AiSnippetGenerator` 等旧调用方。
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
        // 地址合法但协议不安全（公网明文 HTTP）：零网络请求直接拒绝，也不碰系统时钟
        if (!isSafeEndpointUrl(url)) {
            return@withContext Result.Failure(null, 0L, INSECURE_ENDPOINT_REASON)
        }

        // 构造阶段同样可能抛（如 apiKey 含控制字符导致 header 非法）；此时尚未发请求，延迟记 0
        // 计时放在真正发请求之前，非法入参路径完全不碰时钟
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
                        .header("anthropic-version", ANTHROPIC_VERSION)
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

        // 用 System.nanoTime 而非 android.os.SystemClock：后者在纯 JVM 单测里是抛异常的桩，
        // 无法用本地真实 HTTP Server 做端到端测试。nanoTime 在真机同样是单调时钟。
        val startNs = System.nanoTime()
        try {
            client.newCall(request).execute().use { resp ->
                val latency = (System.nanoTime() - startNs) / 1_000_000L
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
            Result.Failure(
                null,
                (System.nanoTime() - startNs) / 1_000_000L,
                describeNetworkError(e)
            )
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
                if (n >= 0) "服务端共 $n 个 Gemini 模型" else "Gemini 应答正常"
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

    /**
     * 探测引擎专用的网络异常描述：与 [describeNetworkError] 同一分类口径，
     * 只把超时文案改成推理探测实际使用的 20 秒读超时，避免详情页自相矛盾。
     */
    private fun describeProbeNetworkError(e: Exception): String =
        if (e is SocketTimeoutException) {
            "连接/响应超时（连接 10 秒 / 读取 20 秒）：服务器无响应、BaseURL 路径错误或网络不通"
        } else {
            describeNetworkError(e)
        }

    /** 拉取模型结果（ADR-005 v3：编辑页「从 /models 获取」）。 */
    sealed interface FetchResult {
        data class Ok(val models: List<String>, val latencyMs: Long) : FetchResult
        data class Fail(val code: Int?, val latencyMs: Long, val reason: String) : FetchResult
    }

    /**
     * 两参重载：保持 `fetchModels(baseUrl, apiKey)` 签名不变（默认 [AiProtocol.OPENAI]），
     * 旧调用方（[com.boxkey.vault.ui.edit.EditViewModels] 等）零改动即可编译。
     */
    suspend fun fetchModels(baseUrl: String, apiKey: String): FetchResult =
        fetchModels(baseUrl, apiKey, AiProtocol.OPENAI)

    /**
     * GET {baseUrl}/v1/models（BaseURL 已含 /v1 时直接拼 /models），解析 data[].id 列表。
     *
     * v2 增强：
     * - 支持三协议（Anthropic 同样是 `GET /v1/models` + `x-api-key`；Gemini 是
     *   `GET /v1beta/models` + `x-goog-api-key`，解析 `models[].name` 并剥 `models/` 前缀）；
     * - `apiKey.trim()`：用户从密码管理器复制时常带首尾空格/换行，不 trim 会拼出
     *   `Bearer  sk-xxx ` 这种非法头，表现为「明明 Key 正确却 401」。
     */
    suspend fun fetchModels(baseUrl: String, apiKey: String, protocol: AiProtocol): FetchResult =
        withContext(Dispatchers.IO) {
            val key = apiKey.trim()
            // 与 run() 一致：先校验地址，非法地址/构造失败都转成 Fail，绝不向上抛
            if (baseUrl.isBlank()) {
                return@withContext FetchResult.Fail(null, 0L, INVALID_BASE_URL)
            }
            if (key.isEmpty()) {
                return@withContext FetchResult.Fail(null, 0L, "API Key 为空")
            }
            // 保持旧行为：只做 joinUrl / joinGeminiUrl 拼接，不做 v2 的「剥接口尾缀」规范化
            val url = when (protocol) {
                AiProtocol.GEMINI -> joinGeminiUrl(baseUrl, probeModelsPath(protocol))
                else -> joinUrl(baseUrl, probeModelsPath(protocol))
            }
            val httpUrl = url.toHttpUrlOrNull()
                ?: return@withContext FetchResult.Fail(null, 0L, INVALID_BASE_URL)
            // 与 run() 一致：公网明文 HTTP 一律本地拒绝，零网络请求
            if (!isSafeEndpointUrl(url)) {
                return@withContext FetchResult.Fail(null, 0L, INSECURE_ENDPOINT_REASON)
            }
            val request = try {
                Request.Builder()
                    .url(httpUrl)
                    .apply {
                        when (protocol) {
                            AiProtocol.OPENAI -> header("Authorization", "Bearer $key")
                            AiProtocol.ANTHROPIC -> {
                                header("x-api-key", key)
                                header("anthropic-version", ANTHROPIC_VERSION)
                            }

                            AiProtocol.GEMINI -> header("x-goog-api-key", key)
                        }
                    }
                    .get()
                    .build()
            } catch (e: Exception) {
                return@withContext FetchResult.Fail(null, 0L, "请求参数不合法：${e.message}")
            }
            val startNs = System.nanoTime()
            try {
                client.newCall(request).execute().use { resp ->
                    val latency = (System.nanoTime() - startNs) / 1_000_000L
                    val text = try {
                        resp.body?.string().orEmpty()
                    } catch (e: Exception) {
                        ""
                    }
                    if (!resp.isSuccessful) {
                        return@use FetchResult.Fail(resp.code, latency, parseErrorBody(text, resp.code))
                    }
                    val ids = parseModelCatalog(protocol, text)
                    if (ids.isEmpty()) {
                        FetchResult.Fail(resp.code, latency, "服务端返回的模型列表为空")
                    } else {
                        FetchResult.Ok(ids, latency)
                    }
                }
            } catch (e: Exception) {
                FetchResult.Fail(
                    null,
                    (System.nanoTime() - startNs) / 1_000_000L,
                    describeNetworkError(e)
                )
            }
        }

    /* =====================================================================
     * v2 探测引擎（Probe Engine）
     * ===================================================================== */

    /** 连通性测试模式（取代原来直接让用户背 6 条生僻路径的设计）。 */
    enum class ProbeMode(val label: String, val shortDesc: String, val consumesQuota: Boolean) {
        /** 智能探测（默认推荐）：先零额度验 Key 与拉取模型目录；若网关禁用 /models 且已指定模型，则自动回退到轻量推理测通。 */
        SMART("智能探测", "优先不耗额验 Key，不支持列表时自动测模型", false),

        /** 仅验 Key：只请求模型列表端点，不消耗推理额度（OpenAI / Anthropic / Gemini 均支持）。 */
        KEY_ONLY("仅验 Key", "只验证密钥有效性，不消耗对话额度", false),

        /** 真实推理测通：向指定模型发送极短测试消息，真实校验 Key + 路由 + 模型配额。 */
        INFERENCE("真实测通", "发送极短消息验证模型实际可用（极少额度）", true)
    }

    /** OpenAI 协议下的推理接口风格（仅 OpenAI + INFERENCE / SMART 回退时可选）。 */
    enum class OpenAiApiStyle(val label: String, val path: String) {
        CHAT_COMPLETIONS("Chat Completions", "/v1/chat/completions"),
        RESPONSES("Responses API", "/v1/responses")
    }

    /** 一次探测请求（UI 只填这些，路径选择与回退策略全部交给引擎）。 */
    data class ProbeRequest(
        val baseUrl: String,
        val apiKey: String,
        val protocol: AiProtocol,
        val mode: ProbeMode = ProbeMode.SMART,
        val model: String = "",
        val openAiApiStyle: OpenAiApiStyle = OpenAiApiStyle.CHAT_COMPLETIONS,
        val keyName: String = ""
    )

    /** 探测过程中的单个步骤（用于 UI 逐步展示排查链路）。 */
    data class ProbeStep(
        val title: String,
        val ok: Boolean,
        val detail: String,
        val latencyMs: Long? = null
    )

    /** 一次探测的完整结论（比 [Result] 更结构化，含步骤与模型目录）。 */
    data class ProbeReport(
        val success: Boolean,
        val protocol: AiProtocol,
        val mode: ProbeMode,
        val endpointPath: String,
        val finalUrl: String,
        val httpCode: Int?,
        val latencyMs: Long,
        val headline: String,
        val detail: String,
        val suggestion: String?,
        val testedKeyName: String,
        val testedModel: String?,
        val responseModel: String?,
        val discoveredModelCount: Int?,
        val discoveredModels: List<String>,
        val modelMatchedInCatalog: Boolean?,
        val steps: List<ProbeStep>,
        val testedAtMs: Long
    ) {
        /** 写入数据库 `lastTestStatus` 的简明状态摘要。 */
        fun toCompactStatus(): String {
            val state = if (success) "OK" else "FAIL"
            val httpPart = httpCode?.let { " HTTP $it" }.orEmpty()
            val modelPart = testedModel?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            val countPart = discoveredModelCount?.takeIf { it > 0 }?.let { " · $it 个模型" }.orEmpty()
            val reasonPart = if (success) "" else " · $headline"
            val text = "$state$httpPart · ${latencyMs}ms · ${mode.label}$modelPart$countPart$reasonPart"
            return if (text.length <= 180) text else text.take(179) + "…"
        }
    }

    /* ---------- 输入规范化（仅探测引擎使用，不动 joinUrl / joinGeminiUrl） ---------- */

    /**
     * 把用户误粘贴的**完整接口地址**剥回 BaseURL：
     * `https://api.openai.com/v1/chat/completions` → `https://api.openai.com/v1`；
     * `https://api.anthropic.com/v1/messages` → `https://api.anthropic.com/v1`；
     * `…/v1beta/models/gemini-2.5-flash:generateContent` → `…/v1beta`。
     *
     * 只剥已知末段，不碰查询串，也不改 [joinUrl] / [joinGeminiUrl] 的既有行为。
     */
    internal fun normalizeBaseUrlForProbe(baseUrl: String): String {
        var base = baseUrl.trim().trimEnd('/')
        if (base.isEmpty()) return base
        var guard = 0
        while (guard++ < 6) {
            val before = base
            base = stripGeminiModelSuffix(base).trimEnd('/')
            base = stripTrailingPathSuffix(base, "/chat/completions").trimEnd('/')
            base = stripTrailingPathSuffix(base, "/responses").trimEnd('/')
            base = stripTrailingPathSuffix(base, "/messages").trimEnd('/')
            base = stripTrailingPathSuffix(base, "/models").trimEnd('/')
            if (base == before) break
        }
        return base
    }

    private fun stripTrailingPathSuffix(value: String, suffix: String): String {
        if (value.length <= suffix.length) return value
        if (!value.endsWith(suffix, ignoreCase = true)) return value
        val head = value.dropLast(suffix.length)
        // 剥完必须还剩 host，避免把 `https://models` 这类地址剥成 `https:/`
        if (head.substringAfter("://", "").isEmpty()) return value
        return head
    }

    /** 剥掉 Gemini 的 `/{model}:generateContent` 末段（含模型名本身）。 */
    private fun stripGeminiModelSuffix(value: String): String {
        for (marker in listOf(":generateContent", ":streamGenerateContent")) {
            if (!value.endsWith(marker, ignoreCase = true)) continue
            val head = value.dropLast(marker.length)
            val modelsIdx = head.lastIndexOf("/models/", ignoreCase = true)
            if (modelsIdx <= 0) return value
            return head.substring(0, modelsIdx)
        }
        return value
    }

    /** 协议对应的零额度模型列表路径。 */
    internal fun probeModelsPath(protocol: AiProtocol): String = when (protocol) {
        AiProtocol.GEMINI -> "/v1beta/models"
        else -> "/v1/models"
    }

    /** 零额度模型列表地址（已做 BaseURL 规范化）。 */
    internal fun resolveModelsUrl(baseUrl: String, protocol: AiProtocol): String {
        val base = normalizeBaseUrlForProbe(baseUrl)
        return when (protocol) {
            AiProtocol.GEMINI -> joinGeminiUrl(base, probeModelsPath(protocol))
            else -> joinUrl(base, probeModelsPath(protocol))
        }
    }

    /** 真实推理地址（已做 BaseURL 规范化）；Gemini 的模型 ID 直接嵌在路径里。 */
    internal fun resolveInferenceUrl(req: ProbeRequest): String = buildInferenceUrl(
        base = normalizeBaseUrlForProbe(req.baseUrl),
        protocol = req.protocol,
        style = req.openAiApiStyle,
        model = req.model.trim().removePrefix("models/").trim()
    )

    /**
     * 探测引擎「第一条将发出的请求」的 URL：INFERENCE 是推理地址，其余模式是零额度
     * 模型列表地址（SMART 也先打列表，404 才回退）。
     */
    internal fun resolveProbeUrl(req: ProbeRequest): String =
        if (req.mode == ProbeMode.INFERENCE) {
            resolveInferenceUrl(req)
        } else {
            resolveModelsUrl(req.baseUrl, req.protocol)
        }

    private fun buildInferenceUrl(
        base: String,
        protocol: AiProtocol,
        style: OpenAiApiStyle,
        model: String
    ): String = when (protocol) {
        AiProtocol.OPENAI -> joinUrl(base, style.path)
        AiProtocol.ANTHROPIC -> joinUrl(base, "/v1/messages")
        AiProtocol.GEMINI ->
            joinGeminiUrl(base, "/v1beta/models/${model.ifBlank { "{model}" }}:generateContent")
    }

    /**
     * 纯函数：返回 `(httpMethod, previewUrl)`，供 UI 在点击测试前实时展示精确地址。
     * 地址非法时也返回「尽力而为」的预览串（仅做本地字符串拼接，不做网络请求、不校验连通性），
     * **永不抛异常**。
     */
    fun buildProbePreview(req: ProbeRequest): Pair<String, String> {
        val method = if (req.mode == ProbeMode.INFERENCE) "POST" else "GET"
        return try {
            val normalized = normalizeBaseUrlForProbe(req.baseUrl)
            if (normalized.isEmpty()) {
                method to ""
            } else if (normalized.toHttpUrlOrNull() == null) {
                // 非法地址：仍按同一套拼接规则展示「将要请求」的样子，便于用户发现拼写问题
                method to buildBestEffortUrl(req, normalized)
            } else {
                method to resolveProbeUrl(req)
            }
        } catch (e: Exception) {
            // 预览绝不能让 UI 崩溃
            "GET" to ""
        }
    }

    /** 非法 BaseURL 的预览：纯字符串拼接，绝不解析、绝不抛异常。 */
    private fun buildBestEffortUrl(req: ProbeRequest, base: String): String = try {
        if (req.mode == ProbeMode.INFERENCE) {
            buildInferenceUrl(
                base = base,
                protocol = req.protocol,
                style = req.openAiApiStyle,
                model = req.model.trim().removePrefix("models/").trim()
            )
        } else {
            val modelsPath = probeModelsPath(req.protocol)
            when (req.protocol) {
                AiProtocol.GEMINI -> joinGeminiUrl(base, modelsPath)
                else -> joinUrl(base, modelsPath)
            }
        }
    } catch (e: Exception) {
        base
    }

    /* ---------- 模型目录与推理模型判定 ---------- */

    /**
     * 解析模型目录：
     * - OpenAI / Anthropic：`data[].id`；
     * - Gemini：`models[].name`，并剥掉 `models/` 前缀。
     * 非 JSON / 结构不符一律返回空列表（2xx 但无目录仍算 Key 有效）。
     */
    private fun parseModelCatalog(protocol: AiProtocol, body: String): List<String> = try {
        val root = JSONObject(body)
        val ids = mutableListOf<String>()
        if (protocol == AiProtocol.GEMINI) {
            val arr = root.optJSONArray("models")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val name = arr.optJSONObject(i)?.optString("name").orEmpty().trim()
                    if (name.isNotEmpty()) ids += name.removePrefix("models/")
                }
            }
        } else {
            val arr = root.optJSONArray("data")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val id = arr.optJSONObject(i)?.optString("id").orEmpty().trim()
                    if (id.isNotEmpty()) ids += id
                }
            }
        }
        ids.distinct()
    } catch (e: Exception) {
        emptyList()
    }

    /** 从推理响应里取实际应答的模型名（Gemini 在 `modelVersion`）。 */
    private fun parseResponseModel(protocol: AiProtocol, body: String): String? = try {
        val obj = JSONObject(body)
        val raw = when (protocol) {
            AiProtocol.GEMINI -> obj.optString("modelVersion")
            else -> obj.optString("model")
        }
        raw.trim().ifBlank { null }
    } catch (e: Exception) {
        null
    }

    /**
     * 是否思维链 / 新一代推理模型：`o1` / `o3` / `o4` / `gpt-5` 开头
     * （忽略大小写，且忽略 `openai/o3-mini` 这类 provider 前缀）。
     * 这类模型普遍拒绝 `max_tokens`，必须用 `max_completion_tokens`。
     */
    internal fun isReasoningModel(model: String): Boolean {
        val clean = model.trim()
            .removePrefix("models/")
            .substringAfterLast('/')
            .trim()
            .lowercase()
        if (clean.isEmpty()) return false
        return clean.startsWith("o1") ||
            clean.startsWith("o3") ||
            clean.startsWith("o4") ||
            clean.startsWith("gpt-5")
    }

    /** 统一模型 ID 口径（忽略大小写、`models/` 前缀与 provider 前缀）后比对目录。 */
    internal fun modelInCatalog(model: String, catalog: List<String>): Boolean {
        val target = normalizeModelId(model)
        if (target.isEmpty()) return false
        return catalog.any { normalizeModelId(it) == target }
    }

    private fun normalizeModelId(raw: String): String = raw.trim()
        .removePrefix("models/")
        .substringAfterLast('/')
        .trim()
        .lowercase()

    /** 服务端错误体是否在抱怨 token 参数（用于 `max_tokens` ↔ `max_completion_tokens` 自动重试）。 */
    private fun mentionsTokenField(body: String): Boolean {
        val lower = body.lowercase()
        return lower.contains("max_tokens") || lower.contains("max_completion_tokens")
    }

    /* ---------- 故障诊断 ---------- */

    /** 一次失败的「人话标题 + 可操作建议」。 */
    data class Diagnosis(val headline: String, val suggestion: String)

    /**
     * 按 HTTP 状态码 / 网络异常给出清晰标题与排查建议。
     * 传入 `code = null` 时才看 `error`；两者都为空返回兜底文案。
     *
     * 失败归因的**唯一口径**：探测引擎的 `headline` / `suggestion` 也由这里产出，
     * 保证详情页与探测报告说同一套话术。
     */
    fun diagnoseFailure(code: Int?, error: Exception? = null): Diagnosis {
        if (code != null) {
            return when (code) {
                401 -> Diagnosis(
                    "API Key 无效或已过期",
                    "请检查 Key 是否完整、未被撤销，并确认协议选择正确（OpenAI / Anthropic / Gemini）"
                )

                403 -> Diagnosis(
                    "权限不足或地区/余额受限",
                    "请检查 Key 是否具备该接口/模型权限、是否配置了 IP 限制，或账户余额与地区限制"
                )

                404 -> Diagnosis(
                    "接口路径或模型不存在",
                    "请检查 BaseURL 是否多写或少写了 /v1，并核对模型 ID 拼写"
                )

                429 -> Diagnosis(
                    "触发限流或额度不足",
                    "请检查账户余额与并发限制（通常说明 Key 认证已通过）"
                )

                in 300..399 -> Diagnosis(
                    "服务端返回重定向（已拦截防泄露）",
                    "为防止 API Key 泄露已拒绝跟随跳转，请改为最终 HTTPS 地址"
                )

                in 500..599 -> Diagnosis(
                    "服务端内部错误",
                    "上游服务暂时异常，请稍后重试；若持续失败请更换 BaseURL 或联系网关管理员"
                )

                in 400..499 -> Diagnosis(
                    "请求被服务端拒绝",
                    "请检查模型 ID、BaseURL 路径与请求参数（HTTP $code）"
                )

                else -> Diagnosis("服务端返回异常状态", "HTTP $code，请检查 BaseURL 与网关状态")
            }
        }
        if (error != null) {
            return when (error) {
                is SocketTimeoutException -> Diagnosis(
                    "请求超时",
                    "服务器响应过慢或网络不通：请检查 BaseURL 路径与网络环境，稍后重试"
                )

                is UnknownHostException -> Diagnosis(
                    "域名解析失败",
                    "BaseURL 域名不存在，或设备当前无网络：请检查拼写与网络连接"
                )

                is ConnectException -> Diagnosis(
                    "连接被拒绝",
                    "主机可达但端口未开放：请确认推理服务已启动、端口与协议前缀（http/https）正确"
                )

                is SSLException -> Diagnosis(
                    "SSL/TLS 证书校验失败",
                    "请检查证书是否有效；使用明文反代时确认 BaseURL 用 http:// 且仅限本机/局域网"
                )

                is SocketException -> Diagnosis(
                    "连接异常断开",
                    "网络中断或被服务端重置：请检查网络与代理设置后重试"
                )

                else -> Diagnosis("网络错误", "请检查设备网络、代理与 BaseURL 后重试")
            }
        }
        return Diagnosis("未知错误", "请检查 BaseURL、API Key 与网络后重试")
    }

    /* ---------- 请求构造 ---------- */

    private fun buildModelsRequest(protocol: AiProtocol, httpUrl: HttpUrl, key: String): Request =
        Request.Builder()
            .url(httpUrl)
            .apply {
                when (protocol) {
                    AiProtocol.OPENAI -> header("Authorization", "Bearer $key")
                    AiProtocol.ANTHROPIC -> {
                        header("x-api-key", key)
                        header("anthropic-version", ANTHROPIC_VERSION)
                    }

                    AiProtocol.GEMINI -> header("x-goog-api-key", key)
                }
            }
            .get()
            .build()

    /**
     * 构造推理请求。
     *
     * `openAiTokenField` 仅对 OpenAI Chat Completions 有效：
     * - `max_tokens` / `max_completion_tokens`（16，而非 1——很多网关与思维链模型拒绝 1）；
     * - Responses API 用 `max_output_tokens`；
     * - Anthropic 用 `max_tokens`；Gemini 用 `generationConfig.maxOutputTokens`。
     */
    private fun buildInferenceRequest(
        protocol: AiProtocol,
        style: OpenAiApiStyle,
        httpUrl: HttpUrl,
        key: String,
        model: String,
        openAiTokenField: String
    ): Request = when (protocol) {
        AiProtocol.OPENAI -> when (style) {
            OpenAiApiStyle.CHAT_COMPLETIONS -> {
                val field = openAiTokenField.ifBlank { "max_tokens" }
                val body = JSONObject()
                    .put("model", model)
                    .put("stream", false)
                    .put(field, PROBE_MAX_TOKENS)
                    .put(
                        "messages",
                        JSONArray().put(
                            JSONObject().put("role", "user").put("content", "ping")
                        )
                    )
                Request.Builder()
                    .url(httpUrl)
                    .header("Authorization", "Bearer $key")
                    .post(body.toString().toRequestBody(jsonMedia))
                    .build()
            }

            OpenAiApiStyle.RESPONSES -> {
                val body = JSONObject()
                    .put("model", model)
                    .put("input", "ping")
                    .put("max_output_tokens", PROBE_MAX_TOKENS)
                Request.Builder()
                    .url(httpUrl)
                    .header("Authorization", "Bearer $key")
                    .post(body.toString().toRequestBody(jsonMedia))
                    .build()
            }
        }

        AiProtocol.ANTHROPIC -> {
            val body = JSONObject()
                .put("model", model)
                .put("max_tokens", PROBE_MAX_TOKENS)
                .put(
                    "messages",
                    JSONArray().put(
                        JSONObject().put("role", "user").put("content", "ping")
                    )
                )
            Request.Builder()
                .url(httpUrl)
                .header("x-api-key", key)
                .header("anthropic-version", ANTHROPIC_VERSION)
                .post(body.toString().toRequestBody(jsonMedia))
                .build()
        }

        AiProtocol.GEMINI -> {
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
                .put(
                    "generationConfig",
                    JSONObject().put("maxOutputTokens", PROBE_MAX_TOKENS)
                )
            Request.Builder()
                .url(httpUrl)
                .header("x-goog-api-key", key)
                .post(body.toString().toRequestBody(jsonMedia))
                .build()
        }
    }

    /* ---------- 网络执行（协程可取消） ---------- */

    /** 一次 HTTP 往返的结果；`error != null` 表示网络层失败（拿到响应时 code 非空）。 */
    private class HttpOutcome(
        val code: Int?,
        val body: String,
        val latencyMs: Long,
        val error: Exception?
    )

    /**
     * 执行 OkHttp 请求，并把底层 [okhttp3.Call] 与协程生命周期绑定：
     * 外部取消（关闭测试面板 / 点「取消测试」）时 `invokeOnCancellation` 立即
     * `call.cancel()`，阻塞中的 `execute()` 会抛出 `IOException` 而立刻返回，
     * 不会让用户等满 20 秒读超时。
     *
     * 网络异常全部收进 [HttpOutcome] 返回，只有协程取消会向上抛 `CancellationException`。
     */
    private suspend fun executeCall(request: Request): HttpOutcome {
        val startNs = System.nanoTime()
        return suspendCancellableCoroutine { cont ->
            val call = probeClient.newCall(request)
            cont.invokeOnCancellation {
                try {
                    call.cancel()
                } catch (_: Throwable) {
                    // 取消失败不影响主流程
                }
            }
            fun elapsedMs(): Long = (System.nanoTime() - startNs) / 1_000_000L
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                    if (cont.isActive) {
                        cont.resume(HttpOutcome(null, "", elapsedMs(), e))
                    }
                }

                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    val outcome = try {
                        response.use { resp ->
                            val text = try {
                                resp.body?.string().orEmpty()
                            } catch (_: Exception) {
                                ""
                            }
                            HttpOutcome(resp.code, text, elapsedMs(), null)
                        }
                    } catch (e: Exception) {
                        HttpOutcome(null, "", elapsedMs(), e)
                    }
                    if (cont.isActive) {
                        cont.resume(outcome)
                    }
                }
            })
        }
    }

    /* ---------- 探测主流程 ---------- */

    /**
     * 运行一次 v2 探测。**永不抛异常**（协程取消除外），所有失败都转成
     * [ProbeReport] 里的 `headline` / `detail` / `suggestion`。
     *
     * 规则概要：
     * - 本地先拦：空 Key、空/非法/不安全 BaseURL、真实测通缺模型、Gemini 模型路径注入；
     * - SMART：先打零额度 `/models`；2xx → 成功；401/403 → 直接失败（不浪费额度）；
     *   404/405/501 且已有模型 → 记录后自动回退真实推理；404/405/501 且无模型 → 提示补模型；
     * - KEY_ONLY：只打 `/models`；
     * - INFERENCE：直接打推理端点，OpenAI Chat 在 400 提到 token 字段时自动换字段重试一次。
     */
    suspend fun probe(req: ProbeRequest): ProbeReport = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        val steps = mutableListOf<ProbeStep>()
        val key = req.apiKey.trim()
        val model = req.model.trim().removePrefix("models/").trim()
        val protocol = req.protocol

        fun elapsedMs(): Long = (System.nanoTime() - startNs) / 1_000_000L

        fun localFail(headline: String, detail: String, suggestion: String?): ProbeReport {
            steps += ProbeStep("本地安全校验", false, detail)
            return buildReport(
                req = req,
                success = false,
                endpointPath = "",
                finalUrl = "",
                httpCode = null,
                latencyMs = elapsedMs(),
                headline = headline,
                detail = detail,
                suggestion = suggestion,
                steps = steps.toList()
            )
        }

        fun failWith(
            stepTitle: String,
            stepDetail: String,
            code: Int?,
            headline: String,
            detail: String,
            suggestion: String?,
            endpointPath: String,
            finalUrl: String,
            latencyMs: Long?
        ): ProbeReport {
            steps += ProbeStep(stepTitle, false, stepDetail, latencyMs)
            return buildReport(
                req = req,
                success = false,
                endpointPath = endpointPath,
                finalUrl = finalUrl,
                httpCode = code,
                latencyMs = elapsedMs(),
                headline = headline,
                detail = detail,
                suggestion = suggestion,
                steps = steps.toList()
            )
        }

        /** 真实推理测通（SMART 回退时复用，会追加到同一份 steps）。 */
        suspend fun inferenceProbe(): ProbeReport {
            val path = when (protocol) {
                AiProtocol.OPENAI -> req.openAiApiStyle.path
                AiProtocol.ANTHROPIC -> "/v1/messages"
                AiProtocol.GEMINI -> "/v1beta/models/$model:generateContent"
            }
            val stepTitle = "真实推理（POST $path）"
            val url = buildInferenceUrl(
                base = normalizeBaseUrlForProbe(req.baseUrl),
                protocol = protocol,
                style = req.openAiApiStyle,
                model = model
            )
            val httpUrl = url.toHttpUrlOrNull()
                ?: return failWith(
                    stepTitle,
                    "无法构造推理地址：$url",
                    null,
                    INVALID_BASE_URL,
                    "无法构造推理地址：$url",
                    "请检查 BaseURL 是否包含空格或非法字符",
                    path,
                    "",
                    null
                )

            // OpenAI Chat Completions 的 token 字段：推理模型优先 max_completion_tokens
            var tokenField = if (
                protocol == AiProtocol.OPENAI &&
                req.openAiApiStyle == OpenAiApiStyle.CHAT_COMPLETIONS
            ) {
                if (isReasoningModel(model)) "max_completion_tokens" else "max_tokens"
            } else {
                ""
            }

            fun build(): Request = buildInferenceRequest(
                protocol = protocol,
                style = req.openAiApiStyle,
                httpUrl = httpUrl,
                key = key,
                model = model,
                openAiTokenField = tokenField
            )

            var outcome: HttpOutcome = try {
                executeCall(build())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return failWith(
                    stepTitle,
                    "请求构造失败：${e.message}",
                    null,
                    "请求参数不合法",
                    "请求构造失败：${e.message}",
                    "请检查 API Key 是否包含换行等非法字符",
                    path,
                    url,
                    null
                )
            }

            // 100% 兼容：HTTP 400 且错误体提到 token 字段 → 换字段重试一次（仅 OpenAI Chat）
            if (
                tokenField.isNotEmpty() &&
                outcome.error == null &&
                outcome.code == 400 &&
                mentionsTokenField(outcome.body)
            ) {
                val nextField = if (tokenField == "max_tokens") "max_completion_tokens" else "max_tokens"
                steps += ProbeStep(
                    "调整 max_tokens 字段",
                    true,
                    "服务端拒绝 $tokenField（HTTP 400），已自动改用 $nextField 重试",
                    outcome.latencyMs
                )
                tokenField = nextField
                try {
                    outcome = executeCall(build())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return failWith(
                        stepTitle,
                        "请求构造失败：${e.message}",
                        null,
                        "请求参数不合法",
                        "请求构造失败：${e.message}",
                        "请检查 API Key 是否包含换行等非法字符",
                        path,
                        url,
                        null
                    )
                }
            }

            val networkError = outcome.error
            if (networkError != null) {
                val reason = describeProbeNetworkError(networkError)
                val diag = diagnoseFailure(null, networkError)
                return failWith(
                    stepTitle,
                    reason,
                    null,
                    diag.headline,
                    reason,
                    diag.suggestion,
                    path,
                    url,
                    outcome.latencyMs
                )
            }

            val code = outcome.code ?: 0
            val responseModel = parseResponseModel(protocol, outcome.body)
            if (code in 200..299) {
                val detail = "模型 ${responseModel ?: model} 应答正常（HTTP $code）"
                steps += ProbeStep(stepTitle, true, detail, outcome.latencyMs)
                return buildReport(
                    req = req,
                    success = true,
                    endpointPath = path,
                    finalUrl = url,
                    httpCode = code,
                    latencyMs = elapsedMs(),
                    headline = "真实推理通过",
                    detail = detail,
                    suggestion = null,
                    steps = steps.toList(),
                    responseModel = responseModel
                )
            }
            val reason = parseErrorBody(outcome.body, code)
            val diag = diagnoseFailure(code, null)
            return failWith(
                stepTitle,
                reason,
                code,
                diag.headline,
                reason,
                diag.suggestion,
                path,
                url,
                outcome.latencyMs
            )
        }

        /* ---------- 步骤 1：本地安全校验（零网络请求） ---------- */

        if (key.isEmpty()) {
            return@withContext localFail(
                "API Key 为空",
                "未发出任何网络请求：API Key 为空。",
                "请先在编辑页填写有效的 API Key"
            )
        }
        if (req.baseUrl.isBlank()) {
            return@withContext localFail(
                "BaseURL 为空",
                "未发出任何网络请求：BaseURL 为空。",
                "请填写服务商 BaseURL，例如 https://api.openai.com"
            )
        }
        val base = normalizeBaseUrlForProbe(req.baseUrl)
        if (base.toHttpUrlOrNull() == null) {
            return@withContext localFail(
                INVALID_BASE_URL,
                "未发出任何网络请求：BaseURL 不是合法的 http(s) 地址。",
                "请填写完整地址（含 https://），例如 https://api.openai.com"
            )
        }
        if (!isSafeEndpointUrl(base)) {
            return@withContext localFail(
                "BaseURL 不安全（公网明文 HTTP）",
                INSECURE_ENDPOINT_REASON,
                "公网地址请改用 https://；仅本机或局域网的推理服务允许 http://"
            )
        }
        if (req.mode == ProbeMode.INFERENCE) {
            if (model.isEmpty()) {
                return@withContext localFail(
                    "请先填写模型 ID",
                    "未发出任何网络请求：真实测通需要指定模型。",
                    "请填写或从模型列表中选择一个模型 ID，再切换为「真实测通」验证"
                )
            }
            if (protocol == AiProtocol.GEMINI && !isSafeModelPathSegment(model)) {
                return@withContext localFail(
                    UNSAFE_MODEL_REASON,
                    "未发出任何网络请求：模型 ID 会被拼进 URL 路径，但$UNSAFE_MODEL_REASON。",
                    "模型 ID 只能包含字母、数字、点、横线、下划线与冒号"
                )
            }
        }

        /* ---------- INFERENCE：直接真实测通 ---------- */

        if (req.mode == ProbeMode.INFERENCE) {
            steps += ProbeStep("本地安全校验", true, "BaseURL / API Key / 协议检查通过")
            return@withContext inferenceProbe()
        }

        /* ---------- KEY_ONLY / SMART：零额度模型列表 ---------- */

        val modelsPath = probeModelsPath(protocol)
        val modelsUrl = resolveModelsUrl(base, protocol)
        val modelsHttpUrl = modelsUrl.toHttpUrlOrNull()
            ?: return@withContext localFail(
                INVALID_BASE_URL,
                "无法构造模型列表地址：$modelsUrl",
                "请检查 BaseURL 是否包含空格或非法字符"
            )
        // 请求构造可能因 Key 含控制字符抛 IllegalArgumentException：必须在本地兜住
        val modelsRequest = try {
            buildModelsRequest(protocol, modelsHttpUrl, key)
        } catch (e: Exception) {
            return@withContext localFail(
                "请求参数不合法",
                "未发出任何网络请求：${e.message}",
                "请检查 API Key 是否包含换行等非法字符"
            )
        }
        steps += ProbeStep("本地安全校验", true, "BaseURL / API Key / 协议检查通过")

        val keyStepTitle = "验证 Key（GET $modelsPath）"
        val outcome = executeCall(modelsRequest)

        val networkError = outcome.error
        if (networkError != null) {
            val reason = describeProbeNetworkError(networkError)
            val diag = diagnoseFailure(null, networkError)
            return@withContext failWith(
                keyStepTitle,
                reason,
                null,
                diag.headline,
                reason,
                diag.suggestion,
                modelsPath,
                modelsUrl,
                outcome.latencyMs
            )
        }

        val code = outcome.code ?: 0

        /* ---------- 2xx：Key 有效（零额度） ---------- */

        if (code in 200..299) {
            val catalog = parseModelCatalog(protocol, outcome.body)
            val count = catalog.size
            val matched = if (count > 0 && model.isNotEmpty()) modelInCatalog(model, catalog) else null
            steps += ProbeStep(
                keyStepTitle,
                true,
                buildString {
                    append("HTTP $code")
                    if (count > 0) {
                        append(" · 解析到 $count 个模型")
                    } else {
                        append(" · 服务端未返回模型目录")
                    }
                },
                outcome.latencyMs
            )

            if (req.mode == ProbeMode.KEY_ONLY) {
                val headline = if (count > 0) "Key 有效 · 发现 $count 个模型" else "Key 有效"
                val detail = if (count > 0) {
                    "零额度校验通过：Key 有效，服务端共 $count 个模型。"
                } else {
                    "零额度校验通过：Key 有效（服务端未返回模型列表）。"
                }
                return@withContext buildReport(
                    req = req,
                    success = true,
                    endpointPath = modelsPath,
                    finalUrl = modelsUrl,
                    httpCode = code,
                    latencyMs = elapsedMs(),
                    headline = headline,
                    detail = detail,
                    suggestion = null,
                    steps = steps.toList(),
                    discoveredModels = catalog,
                    discoveredModelCount = count,
                    modelMatchedInCatalog = matched
                )
            }

            val headline = when {
                count > 0 && model.isNotEmpty() && matched == true ->
                    "Key 有效 · 发现 $count 个模型（含所选模型）"

                count > 0 && model.isNotEmpty() ->
                    "Key 有效 · 发现 $count 个模型（注意：列表中未直接包含该模型，建议用「真实测通」验证）"

                count > 0 -> "Key 有效 · 发现 $count 个模型"
                else -> "Key 有效 · 服务端未返回模型列表"
            }
            val detail = buildString {
                append("零额度校验通过（GET $modelsPath，HTTP $code），未消耗推理额度。")
                when {
                    model.isEmpty() ->
                        append("未指定模型；如需确认真实可用性，请填写模型并切换「真实测通」。")

                    matched == true -> append("所选模型 $model 在模型列表中。")
                    else -> append("注意：列表中未直接包含该模型，建议用「真实测通」验证。")
                }
            }
            return@withContext buildReport(
                req = req,
                success = true,
                endpointPath = modelsPath,
                finalUrl = modelsUrl,
                httpCode = code,
                latencyMs = elapsedMs(),
                headline = headline,
                detail = detail,
                suggestion = null,
                steps = steps.toList(),
                discoveredModels = catalog,
                discoveredModelCount = count,
                modelMatchedInCatalog = matched
            )
        }

        /* ---------- 401 / 403：认证失败，绝不盲目重试消耗额度 ---------- */

        if (code == 401 || code == 403) {
            val reason = parseErrorBody(outcome.body, code)
            val diag = diagnoseFailure(code, null)
            return@withContext failWith(
                keyStepTitle,
                reason,
                code,
                diag.headline,
                reason,
                diag.suggestion,
                modelsPath,
                modelsUrl,
                outcome.latencyMs
            )
        }

        /* ---------- SMART：网关禁用 /models → 有模型就回退真实推理 ---------- */

        if (req.mode == ProbeMode.SMART && (code == 404 || code == 405 || code == 501)) {
            if (model.isEmpty()) {
                return@withContext failWith(
                    keyStepTitle,
                    "网关不支持 $modelsPath（HTTP $code），且未指定模型",
                    code,
                    "网关不支持模型列表接口",
                    "HTTP $code：服务端未提供 $modelsPath，且未指定模型，无法回退到真实推理。",
                    "请在下方填写或选择一个模型 ID，然后切换为「真实测通」验证",
                    modelsPath,
                    modelsUrl,
                    outcome.latencyMs
                )
            }
            if (protocol == AiProtocol.GEMINI && !isSafeModelPathSegment(model)) {
                return@withContext failWith(
                    keyStepTitle,
                    "模型 ID 无法安全嵌入 URL，已跳过回退",
                    code,
                    UNSAFE_MODEL_REASON,
                    "网关禁用了 $modelsPath，但模型 ID 无法安全拼进 Gemini 推理路径。",
                    "模型 ID 只能包含字母、数字、点、横线、下划线与冒号",
                    modelsPath,
                    modelsUrl,
                    outcome.latencyMs
                )
            }
            steps += ProbeStep(
                keyStepTitle,
                false,
                "网关不支持 $modelsPath（HTTP $code），自动改用真实推理测通",
                outcome.latencyMs
            )
            return@withContext inferenceProbe()
        }

        /* ---------- 其它 HTTP 错误：精准诊断 ---------- */

        val reason = parseErrorBody(outcome.body, code)
        val diag = diagnoseFailure(code, null)
        return@withContext failWith(
            keyStepTitle,
            reason,
            code,
            diag.headline,
            reason,
            diag.suggestion,
            modelsPath,
            modelsUrl,
            outcome.latencyMs
        )
    }

    /** 组装 [ProbeReport]（统一处理 key 名 / 模型名 / 时间戳等派生字段）。 */
    private fun buildReport(
        req: ProbeRequest,
        success: Boolean,
        endpointPath: String,
        finalUrl: String,
        httpCode: Int?,
        latencyMs: Long,
        headline: String,
        detail: String,
        suggestion: String?,
        steps: List<ProbeStep>,
        responseModel: String? = null,
        discoveredModels: List<String> = emptyList(),
        discoveredModelCount: Int? = null,
        modelMatchedInCatalog: Boolean? = null
    ): ProbeReport = ProbeReport(
        success = success,
        protocol = req.protocol,
        mode = req.mode,
        endpointPath = endpointPath,
        finalUrl = finalUrl,
        httpCode = httpCode,
        latencyMs = latencyMs,
        headline = headline,
        detail = detail,
        suggestion = suggestion,
        testedKeyName = req.keyName.trim(),
        testedModel = req.model.trim().removePrefix("models/").trim().ifBlank { null },
        responseModel = responseModel,
        discoveredModelCount = discoveredModelCount,
        discoveredModels = discoveredModels,
        modelMatchedInCatalog = modelMatchedInCatalog,
        steps = steps,
        testedAtMs = System.currentTimeMillis()
    )
}
