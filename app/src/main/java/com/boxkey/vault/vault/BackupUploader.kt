package com.boxkey.vault.vault

import com.boxkey.vault.ai.ConnectivityTester
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * 备份上传（ADR-008）：POST 到自建接收端点，`Authorization: Bearer <token>`，
 * 文件名走 `X-BoxKey-Filename`。
 *
 * 上传的正文本身就是 AES-256-GCM 密文（PBKDF2 600k），所以端点是 http 还是 https
 * 不影响备份内容的机密性；TLS 在这里的作用是完整性/防篡改与防窃取令牌。默认实现走
 * HTTPS（服务器上有公信证书），但地址完全由用户配置。
 *
 * 错误归因沿用 [ConnectivityTester.describeNetworkError] 的口径（HTTP 错误体逐字解析 +
 * 网络层分类），与连通性测试保持一致的排障体验。
 */
class BackupUploader(private val client: OkHttpClient = defaultClient()) {

    sealed interface Result {
        data class Success(
            val code: Int,
            val latencyMs: Long,
            val serverFile: String?,
            val sha256: String?
        ) : Result

        /** code = null 表示网络层失败（没拿到 HTTP 响应）。 */
        data class Failure(val code: Int?, val latencyMs: Long, val reason: String) : Result
    }

    suspend fun upload(url: String, token: String, fileName: String, data: ByteArray): Result =
        withContext(Dispatchers.IO) {
            val httpUrl = url.trim().toHttpUrlOrNull()
                ?: return@withContext Result.Failure(null, 0, "服务器地址不是合法的 http(s) URL")
            // v8：公网明文 HTTP 会泄露 Bearer 令牌与备份可篡改性，仅放行 HTTPS 与局域网/本机 HTTP
            if (!isSafeUploadUrl(url)) {
                return@withContext Result.Failure(null, 0, "公网备份地址必须使用 HTTPS（仅局域网允许 HTTP）")
            }
            if (data.isEmpty()) {
                return@withContext Result.Failure(null, 0, "备份内容为空，未上传")
            }
            if (data.size > MAX_UPLOAD_BYTES) {
                return@withContext Result.Failure(
                    null, 0,
                    "备份文件 ${data.size / 1024 / 1024}MB 超过上限 ${MAX_UPLOAD_BYTES / 1024 / 1024}MB"
                )
            }
            // 构造阶段可能抛（token 含换行/控制字符、fileName 含非 ASCII 非法字符时
            // OkHttp 会抛 IllegalArgumentException）：必须兜住，否则上传流程会崩掉整个界面
            val request = try {
                Request.Builder()
                    .url(httpUrl)
                    .header("Authorization", "Bearer ${token.trim()}")
                    .header("X-BoxKey-Filename", fileName)
                    .post(data.toRequestBody(OCTET_STREAM))
                    .build()
            } catch (e: Exception) {
                return@withContext Result.Failure(null, 0, "请求参数不合法：${e.message}")
            }
            val start = System.currentTimeMillis()
            try {
                client.newCall(request).execute().use { resp ->
                    val latency = System.currentTimeMillis() - start
                    val body = try {
                        resp.body?.string().orEmpty()
                    } catch (e: Exception) {
                        ""
                    }
                    if (resp.isSuccessful) {
                        val json = try {
                            JSONObject(body)
                        } catch (e: Exception) {
                            null
                        }
                        Result.Success(
                            code = resp.code,
                            latencyMs = latency,
                            serverFile = json?.optString("file")?.ifBlank { null },
                            sha256 = json?.optString("sha256")?.ifBlank { null }
                        )
                    } else {
                        Result.Failure(resp.code, latency, describeHttpError(resp.code, body))
                    }
                }
            } catch (e: Exception) {
                Result.Failure(null, System.currentTimeMillis() - start, ConnectivityTester.describeNetworkError(e))
            }
        }

    /** `HTTP 401：unauthorized` 这种口径；服务端 JSON 里带 error 字段时优先用它。 */
    fun describeHttpError(code: Int, body: String): String {
        val head = "HTTP $code"
        // v9：客户端已显式关闭重定向跟随（防止 Authorization 头被带到第三方地址），
        // 3xx 必须以「拒绝跟随」告终并提示用户填写真实目标地址，而不是当成普通错误体解析。
        if (code in 300..399) {
            return "$head：服务端返回重定向，为防止令牌泄露已拒绝自动跟随，请填写真实目标 HTTPS 地址"
        }
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return "$head（服务端未返回内容）"
        val msg = try {
            val o = JSONObject(trimmed)
            o.optString("error").ifBlank { null } ?: o.optString("message").ifBlank { null }
        } catch (e: Exception) {
            null
        }
        if (msg != null) return "$head：$msg"
        // nginx 的 413/502 是 HTML，取标题行，别把整页塞进 UI
        val title = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
            .find(trimmed)?.groupValues?.getOrNull(1)?.trim()
        if (!title.isNullOrBlank()) return "$head：$title"
        return "$head：${trimmed.take(160)}"
    }

    companion object {
        /** 本地兜底上限（服务端 40MB）：真实金库远小于此，设它是为了失败得早、理由清楚。 */
        const val MAX_UPLOAD_BYTES = 32 * 1024 * 1024

        private val OCTET_STREAM = "application/octet-stream".toMediaType()

        /**
         * 上传地址安全判定（v8）：只放行 HTTPS，以及局域网/本机回环 HTTP。
         *
         * 备份正文本身是密文，但 `Authorization: Bearer <token>` 是明文头：
         * 走公网 `http://` 会被人嗅探走令牌、进而往备份端点写文件，因此必须在本地拦下。
         * 允许的 HTTP 对端：`localhost`、`::1`、`[::1]`、私网/回环 IPv4
         * （`127.*`、`10.*`、`192.168.*`、`172.16.*`..`172.31.*`）。
         *
         * v10：**不再放行 `*.local` mDNS 域名**。公用 Wi-Fi 下同网段设备可以抢注该名字，
         * 把 Bearer 令牌引到攻击者主机；需要局域网访问请直接填私网 IP。
         */
        fun isSafeUploadUrl(url: String): Boolean {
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
                nums[0] == 127 -> true          // 回环 127.0.0.0/8
                nums[0] == 10 -> true           // 10.0.0.0/8
                nums[0] == 192 && nums[1] == 168 -> true // 192.168.0.0/16
                nums[0] == 172 && nums[1] in 16..31 -> true // 172.16.0.0/12
                else -> false
            }
        }

        /**
         * 上传专用客户端（internal 便于同包单测直接断言配置）。
         *
         * 显式关闭重定向跟随：OkHttp 默认会跟随 3xx，且在跨主机时仍可能把
         * `Authorization: Bearer <token>` 复制到新请求上——服务端一旦被改成 302 到外部地址，
         * 令牌就会泄露。这里宁可让 3xx 直接失败（见 [describeHttpError]）。
         */
        internal fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
}
