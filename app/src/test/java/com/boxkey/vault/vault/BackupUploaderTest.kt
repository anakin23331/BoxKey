package com.boxkey.vault.vault

import java.io.BufferedInputStream
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 备份上传的成功/失败分类（ADR-008）。
 *
 * 用一个自写的微型 HTTP 服务（`java.net.ServerSocket`）当对端，而不是 MockWebServer 或
 * `com.sun.net.httpserver`：前者要加测试依赖，后者不在 Android 单测的编译类路径上。
 * 自写的好处是能直接断言**发出去的字节**（方法、鉴权头、文件名头、正文）。
 */
class BackupUploaderTest {

    private lateinit var server: TinyHttpServer
    private val uploader = BackupUploader()

    private val fileName = "boxkey-auto-20261011-130000.boxkey"
    private val envelope = """{"format":"boxkey-backup","version":1,"ciphertext":"AAAA"}""".toByteArray(Charsets.UTF_8)
    private val token = "d7d5c7883e9c11132a9e84a2a33f108d6646e7a3399a35be9e6c595f8c1518e5"

    @Before
    fun setUp() {
        server = TinyHttpServer(200, """{"ok":true}""")
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun url() = "http://127.0.0.1:${server.port}/boxkey/upload"

    // ---------- 成功路径 ----------

    @Test
    fun `上传成功并带上令牌与文件名`() = runBlocking {
        server.respondWith(200, """{"ok":true,"file":"$fileName","bytes":42,"sha256":"deadbeef"}""")

        val r = uploader.upload(url(), token, fileName, envelope)

        assertTrue("应当是成功：$r", r is BackupUploader.Result.Success)
        r as BackupUploader.Result.Success
        assertEquals(200, r.code)
        assertEquals(fileName, r.serverFile)
        assertEquals("deadbeef", r.sha256)

        // 请求侧：方法、鉴权头、文件名头、正文都必须按约定发出
        val req = server.awaitRequest()
        assertEquals("POST", req.method)
        assertEquals("/boxkey/upload", req.path)
        assertEquals("Bearer $token", req.headers["authorization"])
        assertEquals(fileName, req.headers["x-boxkey-filename"])
        assertEquals("application/octet-stream", req.headers["content-type"])
        assertArrayEquals(envelope, req.body)
    }

    @Test
    fun `服务端 200 但体不是 JSON 也算成功`() = runBlocking {
        server.respondWith(200, "OK")
        val r = uploader.upload(url(), token, fileName, envelope)
        assertTrue(r is BackupUploader.Result.Success)
        assertNull((r as BackupUploader.Result.Success).serverFile)
    }

    // ---------- 失败路径 ----------

    @Test
    fun `令牌错误是 401 且带服务端原因`() = runBlocking {
        server.respondWith(401, """{"ok":false,"error":"unauthorized"}""")
        val r = uploader.upload(url(), "wrong-token", fileName, envelope)

        assertTrue("应当是失败：$r", r is BackupUploader.Result.Failure)
        r as BackupUploader.Result.Failure
        assertEquals(401, r.code)
        assertTrue("原因要含服务端措辞：${r.reason}", r.reason.contains("unauthorized"))
        // 令牌确实被替换成了错误值
        assertEquals("Bearer wrong-token", server.awaitRequest().headers["authorization"])
    }

    @Test
    fun `413 这类 HTML 错误体只取标题不塞整页`() = runBlocking {
        server.respondWith(
            413,
            "<html>\n<head><title>413 Request Entity Too Large</title></head>\n<body>...</body>\n</html>",
            "text/html"
        )
        val r = uploader.upload(url(), token, fileName, envelope)

        r as BackupUploader.Result.Failure
        assertEquals(413, r.code)
        assertTrue(r.reason.contains("Request Entity Too Large"))
        assertTrue("不该把 HTML 全文塞进原因：${r.reason}", r.reason.length < 80)
    }

    @Test
    fun `服务端 500 判为失败`() = runBlocking {
        server.respondWith(500, """{"ok":false,"error":"internal"}""")
        val r = uploader.upload(url(), token, fileName, envelope)
        r as BackupUploader.Result.Failure
        assertEquals(500, r.code)
    }

    @Test
    fun `连不上时归因到网络层而不是 HTTP 码`() = runBlocking {
        val dead = closedPort()
        val r = uploader.upload("http://127.0.0.1:$dead/boxkey/upload", token, fileName, envelope)
        r as BackupUploader.Result.Failure
        assertNull("网络层失败不应有 HTTP 码", r.code)
        assertTrue("要有可读原因：${r.reason}", r.reason.isNotBlank())
    }

    @Test
    fun `非法服务器地址在本地就被拦下`() = runBlocking {
        val r = uploader.upload("不是网址", token, fileName, envelope)
        r as BackupUploader.Result.Failure
        assertTrue(r.reason.contains("URL"))
    }

    @Test
    fun `公网明文 HTTP 地址在本地被拦下且不发请求`() = runBlocking {
        val r = uploader.upload("http://example.com/boxkey/upload", token, fileName, envelope)

        assertTrue("应当是失败：$r", r is BackupUploader.Result.Failure)
        r as BackupUploader.Result.Failure
        assertNull("本地拦截不应有 HTTP 码", r.code)
        assertTrue("文案要提示改用 HTTPS：${r.reason}", r.reason.contains("HTTPS"))
        assertFalse("公网明文地址不该发出请求", server.gotRequest)
    }

    @Test
    fun `上传地址安全判定只放行 HTTPS 与局域网 HTTP`() {
        assertTrue(BackupUploader.isSafeUploadUrl("https://example.com"))
        assertTrue(BackupUploader.isSafeUploadUrl("http://127.0.0.1:8080"))
        assertTrue(BackupUploader.isSafeUploadUrl("http://192.168.1.10/upload"))
        assertTrue(BackupUploader.isSafeUploadUrl("http://10.0.0.2/upload"))
        assertTrue(BackupUploader.isSafeUploadUrl("http://172.20.0.1/upload"))
        assertFalse(BackupUploader.isSafeUploadUrl("http://8.8.8.8/upload"))
        assertFalse(BackupUploader.isSafeUploadUrl("http://example.com/upload"))
    }

    // ---------- S1B：mDNS `.local` 不再放行 ----------

    @Test
    fun `mDNS local 域名不再视为安全地址`() {
        // 公用 Wi-Fi 下同网段恶意设备可以抢注 nas.local，劫持 Bearer 令牌
        assertFalse(BackupUploader.isSafeUploadUrl("http://my-nas.local/upload"))
        assertFalse(BackupUploader.isSafeUploadUrl("http://nas.local"))
        // 大写同样不放行
        assertFalse(BackupUploader.isSafeUploadUrl("http://MY-NAS.LOCAL/upload"))
        // HTTPS 仍然放行（TLS 证书会校验主机名）
        assertTrue(BackupUploader.isSafeUploadUrl("https://my-nas.local/upload"))
    }

    @Test
    fun `local 域名在 upload 中被本地拦截且不发请求`() = runBlocking {
        val r = uploader.upload("http://my-nas.local:8080/upload", token, fileName, envelope)
        r as BackupUploader.Result.Failure
        assertNull("本地拦截不应有 HTTP 码", r.code)
        assertTrue("文案要提示改用 HTTPS：${r.reason}", r.reason.contains("HTTPS"))
        assertFalse("mDNS 地址不该发出请求", server.gotRequest)
    }

    // ---------- S1B：令牌含控制字符时不崩溃 ----------

    @Test
    fun `令牌含换行或控制字符时返回 Failure 而不抛异常`() = runBlocking {
        // 注意：不测 `\t`，OkHttp 的头值校验允许制表符（合法 HTTP 值），不会抛异常
        for (badToken in listOf("abc\ndef", "abc\r\ndef", "abc\u0000def", "abc\u001fdef")) {
            val r = uploader.upload(url(), badToken, fileName, envelope)
            assertTrue("「$badToken」应当是 Failure：$r", r is BackupUploader.Result.Failure)
            r as BackupUploader.Result.Failure
            assertNull("请求构造失败不应有 HTTP 码", r.code)
            assertEquals("未发出请求，延迟应为 0", 0L, r.latencyMs)
            assertTrue("原因应说明参数问题：${r.reason}", r.reason.contains("请求参数不合法"))
        }
        assertFalse("非法请求头不该发到服务端", server.gotRequest)
    }

    @Test
    fun `文件名含非法字符时返回 Failure 而不抛异常`() = runBlocking {
        val r = uploader.upload(url(), token, "bad\nname.boxkey", envelope)
        r as BackupUploader.Result.Failure
        assertNull(r.code)
        assertEquals(0L, r.latencyMs)
        assertTrue("原因应说明参数问题：${r.reason}", r.reason.contains("请求参数不合法"))
        assertFalse("非法请求头不该发到服务端", server.gotRequest)
    }

    @Test
    fun `空内容不上传`() = runBlocking {
        val r = uploader.upload(url(), token, fileName, ByteArray(0))
        r as BackupUploader.Result.Failure
        assertTrue(r.reason.contains("空"))
        assertFalse("不该发请求", server.gotRequest)
    }

    @Test
    fun `超过本地上限直接失败且不发请求`() = runBlocking {
        val big = ByteArray(BackupUploader.MAX_UPLOAD_BYTES + 1)
        val r = uploader.upload(url(), token, fileName, big)
        r as BackupUploader.Result.Failure
        assertTrue(r.reason.contains("超过上限"))
        assertFalse("超限不该发到服务端", server.gotRequest)
    }

    // ---------- 错误文案 ----------

    @Test
    fun `错误文案优先取服务端 error 字段`() {
        val msg = uploader.describeHttpError(400, """{"ok":false,"error":"format != boxkey-backup"}""")
        assertTrue(msg.contains("format != boxkey-backup"))
        assertTrue(msg.startsWith("HTTP 400"))
    }

    @Test
    fun `空响应体也有可读文案`() {
        assertTrue(uploader.describeHttpError(502, "").isNotBlank())
        assertTrue(uploader.describeHttpError(502, "   ").contains("502"))
    }

    // ---------- 防重定向泄露令牌（v9） ----------

    @Test
    fun `默认客户端关闭普通与 SSL 重定向跟随`() {
        val client = BackupUploader.defaultClient()
        assertFalse("必须关闭普通重定向跟随：3xx 会把 Bearer 令牌带到第三方地址", client.followRedirects)
        assertFalse("必须关闭 SSL 重定向跟随：禁止 HTTPS 降级", client.followSslRedirects)
    }

    @Test
    fun `3xx 文案明确提示重定向被拒绝`() {
        val msg = uploader.describeHttpError(302, "")
        assertTrue("要含状态码：$msg", msg.contains("302"))
        assertTrue("要提示重定向：$msg", msg.contains("重定向"))
    }

    @Test
    fun `服务端 302 时不跟随跳转且不回发令牌`() = runBlocking {
        // 陷阱对端：Location 指向它，一旦客户端跟随就是令牌泄露
        val trap = TinyHttpServer(200, """{"ok":true}""")
        try {
            server.respondWith(302, "", location = "http://127.0.0.1:${trap.port}/leak")
            val r = uploader.upload(url(), token, fileName, envelope)

            assertTrue("302 应当判为失败：$r", r is BackupUploader.Result.Failure)
            r as BackupUploader.Result.Failure
            assertEquals("必须保留原始 302 状态码", 302, r.code)
            assertTrue("原因要说明重定向被拒绝：${r.reason}", r.reason.contains("重定向"))
            assertTrue("原因要含状态码：${r.reason}", r.reason.contains("302"))

            // 只应有一次请求，且它确实带的是原目标的令牌
            assertEquals("Bearer $token", server.awaitRequest().headers["authorization"])
            Thread.sleep(300)
            assertEquals("302 之后不该再向同一主机发请求", 1, server.requestCount)
            assertFalse("令牌绝不能被带到重定向目标地址", trap.gotRequest)
        } finally {
            trap.close()
        }
    }

    private fun closedPort(): Int {
        val s = ServerSocket(0)
        val p = s.localPort
        s.close()
        return p
    }

    // ---------- 微型 HTTP 对端 ----------

    data class Recorded(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: ByteArray
    )

    private class TinyHttpServer(
        code: Int,
        body: String,
        contentType: String = "application/json; charset=utf-8",
        location: String? = null
    ) : AutoCloseable {

        @Volatile
        private var code = code

        @Volatile
        private var body = body

        @Volatile
        private var contentType = contentType

        /** 非空时在响应里加 `Location:`，用于构造 3xx 重定向对端。 */
        @Volatile
        private var location = location

        private val socket = ServerSocket(0)
        private val running = AtomicBoolean(true)
        private val seen = CopyOnWriteArrayList<Recorded>()

        val gotRequest: Boolean get() = seen.isNotEmpty()

        /** 收到的请求条数：用来断言「没有发生第二次跟随请求」。 */
        val requestCount: Int get() = seen.size

        val port: Int get() = socket.localPort

        private val thread = Thread {
            while (running.get()) {
                try {
                    socket.accept().use { handle(it) }
                } catch (e: Exception) {
                    if (!running.get()) break
                }
            }
        }.apply {
            isDaemon = true
            name = "tiny-http"
            start()
        }

        fun respondWith(
            code: Int,
            body: String,
            contentType: String = "application/json; charset=utf-8",
            location: String? = null
        ) {
            this.code = code
            this.body = body
            this.contentType = contentType
            this.location = location
        }

        /** 等第一条请求（最多 5 秒），没有就抛异常。 */
        fun awaitRequest(): Recorded {
            val deadline = System.currentTimeMillis() + 5_000
            while (System.currentTimeMillis() < deadline) {
                seen.firstOrNull()?.let { return it }
                Thread.sleep(10)
            }
            throw AssertionError("对端没有收到任何请求")
        }

        private fun handle(client: Socket) {
            val input = BufferedInputStream(client.getInputStream())
            val headerBytes = readHeaders(input) ?: return
            val text = String(headerBytes, Charsets.ISO_8859_1)
            val lines = text.split("\r\n").filter { it.isNotEmpty() }
            val start = lines.firstOrNull().orEmpty().split(" ")
            val headers = lines.drop(1)
                .filter { it.contains(":") }
                .associate { it.substringBefore(":").trim().lowercase() to it.substringAfter(":").trim() }
            val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
            val bodyBytes = readN(input, contentLength)

            seen += Recorded(
                method = start.getOrElse(0) { "" },
                path = start.getOrElse(1) { "" },
                headers = headers,
                body = bodyBytes
            )

            val payload = body.toByteArray(Charsets.UTF_8)
            val loc = location
            val head = buildString {
                append("HTTP/1.1 $code ${reason(code)}\r\n")
                append("Content-Type: $contentType\r\n")
                append("Content-Length: ${payload.size}\r\n")
                if (loc != null) append("Location: $loc\r\n")
                append("Connection: close\r\n\r\n")
            }
            client.getOutputStream().apply {
                write(head.toByteArray(Charsets.ISO_8859_1))
                write(payload)
                flush()
            }
        }

        private fun reason(code: Int): String = when (code) {
            200 -> "OK"
            302 -> "Found"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            413 -> "Request Entity Too Large"
            500 -> "Internal Server Error"
            502 -> "Bad Gateway"
            else -> "Status"
        }

        /** 读到空行为止（含 \r\n\r\n）。 */
        private fun readHeaders(input: InputStream): ByteArray? {
            val out = java.io.ByteArrayOutputStream()
            var last4 = 0
            while (true) {
                val b = input.read()
                if (b < 0) return if (out.size() == 0) null else out.toByteArray()
                out.write(b)
                last4 = ((last4 shl 8) or b) and 0xFFFFFFFF.toInt()
                if (last4 == 0x0D0A0D0A) return out.toByteArray() // \r\n\r\n
            }
        }

        private fun readN(input: InputStream, n: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var remaining = n
            while (remaining > 0) {
                val read = input.read(buf, 0, minOf(buf.size, remaining))
                if (read < 0) break
                out.write(buf, 0, read)
                remaining -= read
            }
            return out.toByteArray()
        }

        override fun close() {
            running.set(false)
            try {
                socket.close()
            } catch (e: Exception) {
                // 忽略
            }
        }
    }
}
