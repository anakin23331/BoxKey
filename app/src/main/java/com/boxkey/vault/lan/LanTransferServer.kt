package com.boxkey.vault.lan

import android.content.res.AssetManager
import android.os.SystemClock
import com.boxkey.vault.ai.AiSnippetGenerator
import com.boxkey.vault.ai.SnippetFormat
import com.boxkey.vault.crypto.RecoveryCodeCodec
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.data.AiKeyInput
import com.boxkey.vault.data.PromptRepository
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.data.db.AiConfigEntry
import com.boxkey.vault.data.db.PromptEntry
import com.boxkey.vault.data.db.PromptType
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.Base64
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore

/** 一条局域网访问审计记录（时间、客户端 IP、人类可读事件）。 */
data class LanAuditLog(
    val timeMs: Long,
    val clientIp: String,
    val message: String
)

/** 局域网服务对外暴露的不可变状态快照（UI 直接订阅 [LanTransferServer.state]）。 */
data class LanServerState(
    val running: Boolean = false,
    val url: String = "",
    val qrUrl: String = "",
    val pin: String = "",
    val port: Int = 0,
    val allowPush: Boolean = true,
    val expiresAtElapsedMs: Long = 0L,
    val connectedClientIp: String? = null,
    /** 等待本机审批的客户端 IP（配对握手成功但尚未授权）。 */
    val pendingClientIp: String? = null,
    /** 等待核对的安全指纹（`XXXX-XXXX`），与 [pendingClientIp] 同时出现。 */
    val pendingFingerprint: String? = null,
    /** 已授权连接的安全指纹徽标。 */
    val connectedFingerprint: String? = null,
    val failedPinAttempts: Int = 0,
    val lockedByBruteForce: Boolean = false,
    val logs: List<LanAuditLog> = emptyList(),
    val error: String? = null
)

/**
 * 局域网「扫码传密」嵌入式 HTTP 服务。
 *
 * 安全模型：
 * - 只绑定探测到的私网 IPv4，且每个连接再次校验来源 IP 必须是私网；
 * - 业务 API 全部走应用层 Encrypt-then-MAC（ChaCha20 + HMAC-SHA256），
 *   普通 `http://192.168.x.x` 无需证书，抓包只能看到密文；
 * - 配对码 6 位、5 次错误即锁定；配对成功后签发随机 token，后续请求必须携带；
 * - AAD 绑定「路径 + token」，防止把某个接口的密文重放到另一个接口；
 * - 到期自动停服并擦除会话密钥。
 */
class LanTransferServer(
    private val scope: CoroutineScope,
    private val assets: AssetManager
) {

    private data class LanHttpRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: ByteArray
    )

    private class BodyTooLargeException : Exception()

    private val _state = MutableStateFlow(LanServerState())
    val state: StateFlow<LanServerState> = _state

    /** 保护服务生命周期、状态快照与 token。 */
    private val stateLock = Any()

    /** 保护密钥材料（含 X25519 私钥）的读取/轮换/擦除，保证加解密期间不会被并发清零。 */
    private val keyLock = Any()

    private val connectionSlots = Semaphore(CONCURRENCY)
    private val clientSockets: MutableSet<Socket> =
        Collections.newSetFromMap(ConcurrentHashMap<Socket, Boolean>())
    private val logs = ArrayDeque<LanAuditLog>()

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var watchdogJob: Job? = null
    private var vaultSession: VaultSession? = null

    /** 本次会话的临时 X25519 静态密钥对（仅服务进程内存，停服即擦）。 */
    private var serverKeyPair: X25519KeyPair? = null
    private var serverPubBase64: String = ""
    private var currentPin: String = ""
    private var currentSalt: ByteArray? = null
    private var saltBase64: String = ""

    /** 已握手但尚未被本机批准的会话。 */
    private var pendingToken: String? = null
    private var pendingKeys: SessionKeys? = null
    private var pendingRejected: Boolean = false

    /** 已由本机明确授权的会话，只有它能访问业务接口。 */
    private var activeToken: String? = null
    private var activeKeys: SessionKeys? = null

    /* ============ 生命周期 ============ */

    /**
     * 启动服务。返回 false 表示没有可用的局域网地址或端口绑定失败，
     * 具体原因写入 [state] 的 `error`。
     */
    @Synchronized
    fun start(session: VaultSession, allowPush: Boolean = true): Boolean {
        stop()

        val bindAddress = findLanIpv4()
        if (bindAddress == null) {
            synchronized(stateLock) {
                _state.value = LanServerState(
                    error = "未检测到局域网 Wi-Fi 地址，请连接与电脑相同的 Wi-Fi 后重试"
                )
            }
            return false
        }

        val host = bindAddress.hostAddress
        if (host.isNullOrEmpty()) {
            synchronized(stateLock) {
                _state.value = LanServerState(error = "局域网地址无效，请检查 Wi-Fi 连接")
            }
            return false
        }

        val pin = LanCrypto.generatePin()
        val salt = LanCrypto.generateSalt()
        val keyPair = try {
            LanCrypto.generateX25519KeyPair()
        } catch (_: Exception) {
            salt.fill(0)
            synchronized(stateLock) {
                _state.value = LanServerState(error = "会话密钥派生失败，请重试")
            }
            return false
        }

        val socket = try {
            ServerSocket(0, 16, bindAddress)
        } catch (e: Exception) {
            salt.fill(0)
            keyPair.zero()
            synchronized(stateLock) {
                _state.value = LanServerState(
                    error = "局域网服务启动失败：${e.message ?: "端口不可用"}"
                )
            }
            return false
        }

        val port = socket.localPort
        val url = "http://$host:$port"
        val qrUrl = "$url/#p=$pin"
        val expiresAt = SystemClock.elapsedRealtime() + DEFAULT_DURATION_MS
        val encodedSalt = Base64.getEncoder().encodeToString(salt)
        val encodedServerPub = Base64.getEncoder().encodeToString(keyPair.publicKey)

        synchronized(keyLock) {
            serverKeyPair = keyPair
            currentPin = pin
            currentSalt = salt.copyOf()
        }
        synchronized(stateLock) {
            serverSocket = socket
            vaultSession = session
            saltBase64 = encodedSalt
            serverPubBase64 = encodedServerPub
            activeToken = null
            pendingToken = null
            pendingRejected = false
            logs.clear()
            _state.value = LanServerState(
                running = true,
                url = url,
                qrUrl = qrUrl,
                pin = pin,
                port = port,
                allowPush = allowPush,
                expiresAtElapsedMs = expiresAt,
                connectedClientIp = null,
                failedPinAttempts = 0,
                lockedByBruteForce = false,
                logs = emptyList()
            )
            appendLogLocked("本机", "局域网服务已启动，端口 $port")
        }
        salt.fill(0)

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val client = try {
                    socket.accept()
                } catch (_: Exception) {
                    break
                }
                clientSockets.add(client)
                if (!connectionSlots.tryAcquire()) {
                    clientSockets.remove(client)
                    runCatching { client.close() }
                    continue
                }
                launch {
                    try {
                        handleConnection(client)
                    } catch (_: Exception) {
                        // 单个连接的任何异常都不应影响 accept 循环。
                    } finally {
                        clientSockets.remove(client)
                        connectionSlots.release()
                        runCatching { client.close() }
                    }
                }
            }
        }

        watchdogJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(1_000L)
                val expired = synchronized(stateLock) {
                    _state.value.running &&
                        SystemClock.elapsedRealtime() >= _state.value.expiresAtElapsedMs
                }
                if (expired) {
                    stop()
                    break
                }
            }
        }
        return true
    }

    /** 延长有效期；从「当前到期时间与当前时刻的较大者」起加，且最多只到距今 30 分钟。 */
    @Synchronized
    fun extendMinutes(minutes: Int = 5) {
        if (minutes <= 0) return
        synchronized(stateLock) {
            val current = _state.value
            if (!current.running) return
            val now = SystemClock.elapsedRealtime()
            val base = maxOf(current.expiresAtElapsedMs, now)
            val cap = now + 30L * 60_000L
            val next = if (base >= cap) base else minOf(base + minutes.toLong() * 60_000L, cap)
            _state.value = current.copy(expiresAtElapsedMs = next)
            appendLogLocked("本机", "有效期延长 $minutes 分钟")
        }
    }

    /** 轮换配对码、盐与 X25519 密钥对，并让已配对/待审批浏览器立即失效。 */
    @Synchronized
    fun regeneratePin() {
        val pin = LanCrypto.generatePin()
        val salt = LanCrypto.generateSalt()
        val keyPair = try {
            LanCrypto.generateX25519KeyPair()
        } catch (_: Exception) {
            salt.fill(0)
            return
        }
        val encodedSalt = Base64.getEncoder().encodeToString(salt)
        val encodedServerPub = Base64.getEncoder().encodeToString(keyPair.publicKey)

        synchronized(stateLock) {
            val current = _state.value
            if (!current.running) {
                salt.fill(0)
                keyPair.zero()
                return
            }
            val previousPending: SessionKeys?
            val previousActive: SessionKeys?
            synchronized(keyLock) {
                previousPending = pendingKeys
                previousActive = activeKeys
                pendingKeys = null
                activeKeys = null
                serverKeyPair?.zero()
                serverKeyPair = keyPair
                currentPin = pin
                currentSalt?.fill(0)
                currentSalt = salt.copyOf()
            }
            previousPending?.zero()
            previousActive?.zero()
            salt.fill(0)

            saltBase64 = encodedSalt
            serverPubBase64 = encodedServerPub
            activeToken = null
            pendingToken = null
            pendingRejected = false
            _state.value = current.copy(
                pin = pin,
                qrUrl = "${current.url}/#p=$pin",
                connectedClientIp = null,
                connectedFingerprint = null,
                pendingClientIp = null,
                pendingFingerprint = null,
                failedPinAttempts = 0,
                lockedByBruteForce = false
            )
            appendLogLocked("本机", "已重新生成配对码，旧连接全部失效")
        }
    }

    /** 动态允许/禁止电脑推送。 */
    @Synchronized
    fun setAllowPush(allow: Boolean) {
        synchronized(stateLock) {
            val current = _state.value
            if (!current.running) return
            _state.value = current.copy(allowPush = allow)
            appendLogLocked("本机", if (allow) "已允许电脑推送" else "已禁止电脑推送")
        }
    }

    /** 幂等停服：关闭 socket / 协程，擦除密钥与令牌，状态回到初始值。 */
    @Synchronized
    fun stop() {
        var socketToClose: ServerSocket? = null
        val jobs = ArrayList<Job>(2)
        val clients = ArrayList<Socket>()
        synchronized(stateLock) {
            socketToClose = serverSocket
            serverSocket = null
            acceptJob?.let(jobs::add)
            watchdogJob?.let(jobs::add)
            acceptJob = null
            watchdogJob = null
            vaultSession = null
            activeToken = null
            pendingToken = null
            saltBase64 = ""
            serverPubBase64 = ""
            clients.addAll(clientSockets)
            clientSockets.clear()
            logs.clear()
            _state.value = LanServerState(running = false)
        }

        runCatching { socketToClose?.close() }
        jobs.forEach { it.cancel() }
        clients.forEach { runCatching { it.close() } }

        synchronized(keyLock) {
            activeKeys?.zero()
            activeKeys = null
            pendingKeys?.zero()
            pendingKeys = null
            pendingRejected = false
            serverKeyPair?.zero()
            serverKeyPair = null
            currentPin = ""
            currentSalt?.fill(0)
            currentSalt = null
        }
    }

    /* ============ 手机端审批 ============ */

    /**
     * 批准最近一次配对请求：`pendingKeys` 转正为 `activeKeys`，旧的活动会话先擦除。
     * 由 UI 在用户核对安全指纹后调用。
     */
    @Synchronized
    fun approvePendingClient() {
        var approvedFingerprint = ""
        synchronized(stateLock) {
            if (!_state.value.running) return
            var promoted = false
            synchronized(keyLock) {
                val keys = pendingKeys
                val token = pendingToken
                if (keys != null && !token.isNullOrEmpty()) {
                    activeKeys?.zero()
                    activeKeys = keys
                    activeToken = token
                    pendingKeys = null
                    pendingToken = null
                    pendingRejected = false
                    approvedFingerprint = keys.fingerprint
                    promoted = true
                }
            }
            if (!promoted) return
            _state.value = _state.value.copy(
                connectedClientIp = _state.value.pendingClientIp,
                connectedFingerprint = _state.value.pendingFingerprint,
                pendingClientIp = null,
                pendingFingerprint = null
            )
            appendLogLocked("本机", "已授权设备连接（指纹 $approvedFingerprint）")
        }
    }

    /** 拒绝最近一次配对请求：仍保留 pendingKeys 以便客户端下一次轮询拿到 rejected。 */
    @Synchronized
    fun rejectPendingClient() {
        synchronized(stateLock) {
            if (!_state.value.running) return
            val hasPending = synchronized(keyLock) {
                val exists = pendingKeys != null && pendingToken != null
                if (exists) pendingRejected = true
                exists
            }
            if (!hasPending) return
            _state.value = _state.value.copy(
                pendingClientIp = null,
                pendingFingerprint = null
            )
            appendLogLocked("本机", "已拒绝设备配对请求")
        }
    }

    /* ============ HTTP 入口 ============ */

    private suspend fun handleConnection(socket: Socket) {
        socket.soTimeout = SOCKET_TIMEOUT_MS
        socket.tcpNoDelay = true
        val clientIp = socket.inetAddress.hostAddress.orEmpty()
        val input = BufferedInputStream(socket.getInputStream())
        val output = socket.getOutputStream()

        if (!LanCrypto.isPrivateLanIpv4(clientIp)) {
            respond(output, 403, JSON_CONTENT_TYPE, errorJson("仅允许局域网设备访问"))
            return
        }

        val request = try {
            readRequest(input)
        } catch (_: BodyTooLargeException) {
            respond(output, 413, JSON_CONTENT_TYPE, errorJson("请求体超过 256 KiB 上限"))
            return
        } catch (_: Exception) {
            respond(output, 400, JSON_CONTENT_TYPE, errorJson("请求格式无效"))
            return
        }
        if (request == null) {
            respond(output, 400, JSON_CONTENT_TYPE, errorJson("请求格式无效"))
            return
        }

        try {
            when {
                request.method == "GET" && request.path == "/" -> handleIndex(output)
                request.method == "POST" && request.path == "/api/pair" ->
                    handlePair(clientIp, request.body, output)
                request.method == "POST" && request.path == "/api/status" ->
                    handleStatus(request, output)
                request.method == "POST" && request.path == "/api/vault" ->
                    handleVault(clientIp, request, output)
                request.method == "POST" && request.path == "/api/totp" ->
                    handleTotp(request, output)
                request.method == "POST" && request.path == "/api/push" ->
                    handlePush(clientIp, request, output)
                request.method == "POST" && request.path == "/api/logout" ->
                    handleLogout(clientIp, request, output)
                else -> respond(output, 404, JSON_CONTENT_TYPE, errorJson("接口不存在"))
            }
        } catch (_: Exception) {
            runCatching {
                respond(output, 500, JSON_CONTENT_TYPE, errorJson("服务器内部错误"))
            }
        }
    }

    private fun handleIndex(output: OutputStream) {
        val html = synchronized(stateLock) {
            if (!_state.value.running) {
                null
            } else {
                LanWebAssets.renderIndexHtml(
                    assets = assets,
                    saltBase64 = saltBase64,
                    serverPubBase64 = serverPubBase64,
                    iterations = LanCrypto.KDF_ITERATIONS,
                    allowPush = _state.value.allowPush
                )
            }
        }
        if (html == null) {
            respond(output, 503, JSON_CONTENT_TYPE, errorJson("局域网服务未启动"))
        } else {
            respond(output, 200, HTML_CONTENT_TYPE, html.toByteArray(Charsets.UTF_8))
        }
    }

    /**
     * v2 配对握手：`{"cp": <client X25519 pubkey b64>, "e": <sealed envelope>}`。
     *
     * 服务端用临时 X25519 私钥与客户端公钥算出共享秘密，再叠加 6 位 PIN 的 PBKDF2
     * 输出经 HKDF-SHA256 派生候选密钥；只有能打开信封且 `hello == "boxkey"` 才进入
     * 「待审批」状态。此时**不授予任何业务访问权**，必须等本机核对指纹后授权。
     */
    private fun handlePair(clientIp: String, body: ByteArray, output: OutputStream) {
        val snapshot = synchronized(stateLock) { _state.value }
        if (!snapshot.running) {
            respond(output, 503, JSON_CONTENT_TYPE, errorJson("局域网服务未启动"))
            return
        }
        if (snapshot.lockedByBruteForce) {
            respond(output, 429, JSON_CONTENT_TYPE, errorJson("配对尝试次数过多，请重新生成配对码"))
            return
        }

        val candidateToken = LanCrypto.generateToken()
        val outcome = runPairHandshake(body, snapshot, candidateToken)
        val accepted = outcome?.keys

        if (outcome == null || accepted == null) {
            synchronized(stateLock) {
                if (!_state.value.running) return
                val attempts = _state.value.failedPinAttempts + 1
                val locked = attempts >= MAX_PIN_FAILURES
                _state.value = _state.value.copy(
                    failedPinAttempts = attempts,
                    lockedByBruteForce = locked
                )
                appendLogLocked(
                    clientIp,
                    if (locked) {
                        "配对码连续错误 $attempts 次，已锁定"
                    } else {
                        "配对码错误（$attempts/$MAX_PIN_FAILURES）"
                    }
                )
            }
            respond(output, 401, JSON_CONTENT_TYPE, errorJson("配对码不正确"))
            return
        }

        synchronized(stateLock) {
            if (!_state.value.running) {
                accepted.zero()
                return
            }
            val replaced = synchronized(keyLock) {
                val previous = pendingKeys
                pendingKeys = accepted
                pendingToken = candidateToken
                pendingRejected = false
                previous
            }
            replaced?.zero()
            _state.value = _state.value.copy(
                pendingClientIp = clientIp,
                pendingFingerprint = accepted.fingerprint,
                failedPinAttempts = 0
            )
            appendLogLocked(
                clientIp,
                "新设备请求配对，等待本机核对指纹 ${accepted.fingerprint}"
            )
        }
        respond(output, 200, JSON_CONTENT_TYPE, outcome.sealed.toByteArray(Charsets.UTF_8))
    }

    /** 一次握手尝试的结果：候选密钥 + 已密封的响应信封。 */
    private class PairOutcome(val keys: SessionKeys, val sealed: String)

    /**
     * 校验外层 `cp` / `e` 并执行 ECDH + HKDF 派生与信封解封。
     *
     * 失败一律返回 null，且保证任何中途派生出的密钥材料都被擦除。
     */
    private fun runPairHandshake(
        body: ByteArray,
        snapshot: LanServerState,
        candidateToken: String
    ): PairOutcome? {
        return try {
            val request = JSONObject(String(body, Charsets.UTF_8))
            val clientPubBase64 = request.optString("cp")
            if (clientPubBase64.isEmpty()) return null
            val clientPub = try {
                Base64.getDecoder().decode(clientPubBase64)
            } catch (_: IllegalArgumentException) {
                return null
            }
            if (clientPub.size != LanCrypto.X25519_KEY_BYTES) return null

            val envelope = request.opt("e")
            val envelopeText = when (envelope) {
                is JSONObject -> envelope.toString()
                is String -> envelope
                else -> ""
            }
            if (envelopeText.isEmpty()) return null

            synchronized(keyLock) {
                val keyPair = serverKeyPair ?: return null
                val pin = currentPin
                val salt = currentSalt ?: return null
                if (pin.isEmpty()) return null

                val shared = LanCrypto.x25519(keyPair.privateKey, clientPub)
                try {
                    if (LanCrypto.isAllZero(shared)) return null

                    val keys = LanCrypto.deriveEcdhSessionKeys(
                        sharedSecret = shared,
                        pin = pin,
                        salt = salt,
                        clientPub = clientPub,
                        serverPub = keyPair.publicKey,
                        iterations = LanCrypto.KDF_ITERATIONS
                    )
                    try {
                        val aad = pairAad(clientPubBase64)
                        val plaintext = LanCrypto.open(keys, envelopeText, aad)
                        val hello = try {
                            JSONObject(String(plaintext, Charsets.UTF_8)).optString("hello")
                        } finally {
                            plaintext.fill(0)
                        }
                        if (hello != "boxkey") {
                            keys.zero()
                            return null
                        }
                        val response = JSONObject()
                            .put("hello", "boxkey")
                            .put("token", candidateToken)
                            .put("allowPush", snapshot.allowPush)
                            .put("expiresInSec", remainingSeconds(snapshot))
                            .put("fingerprint", keys.fingerprint)
                            .put("approved", false)
                        val sealed = LanCrypto.seal(
                            keys,
                            response.toString().toByteArray(Charsets.UTF_8),
                            aad
                        )
                        PairOutcome(keys, sealed)
                    } catch (e: Exception) {
                        keys.zero()
                        null
                    }
                } finally {
                    shared.fill(0)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 审批状态轮询：待审批与已授权会话都可用自己的 token 查询。
     *
     * 响应始终用请求方**自己那份**密钥密封，绝不复用另一侧的密钥。
     */
    private fun handleStatus(request: LanHttpRequest, output: OutputStream) {
        val token = request.headers[TOKEN_HEADER]
        if (token.isNullOrEmpty()) {
            respond(output, 401, JSON_CONTENT_TYPE, errorJson("未授权"))
            return
        }

        val snapshot = synchronized(stateLock) { _state.value }
        if (!snapshot.running) {
            respond(output, 503, JSON_CONTENT_TYPE, errorJson("局域网服务未启动"))
            return
        }

        val aad = "/api/status:$token"
        var responseText: String? = null
        var rejectedJustCleared = false

        synchronized(keyLock) {
            val active = activeToken
            val pending = pendingToken
            val approvedMatch = active != null && constantTimeEquals(active, token)
            val pendingMatch = pending != null && constantTimeEquals(pending, token)

            val keys = when {
                approvedMatch -> activeKeys
                pendingMatch -> pendingKeys
                else -> null
            }

            if (keys != null) {
                val approved = approvedMatch
                val rejected = !approved && pendingRejected
                val body = JSONObject()
                    .put("approved", approved)
                    .put("rejected", rejected)
                    .put("fingerprint", keys.fingerprint)
                    .put("allowPush", snapshot.allowPush)
                    .put("expiresInSec", remainingSeconds(snapshot))
                responseText = try {
                    LanCrypto.seal(
                        keys,
                        body.toString().toByteArray(Charsets.UTF_8),
                        aad.toByteArray(Charsets.UTF_8)
                    )
                } catch (_: Exception) {
                    null
                }

                // 拒绝结果已经交付给客户端：立刻清零这份待审批密钥，避免长期驻留内存。
                if (rejected) {
                    pendingKeys?.zero()
                    pendingKeys = null
                    pendingToken = null
                    pendingRejected = false
                    rejectedJustCleared = true
                }
            }
        }

        if (rejectedJustCleared) {
            synchronized(stateLock) {
                _state.value = _state.value.copy(
                    pendingClientIp = null,
                    pendingFingerprint = null
                )
            }
        }

        val sealedStatus = responseText
        if (sealedStatus == null) {
            respond(output, 401, JSON_CONTENT_TYPE, errorJson("未授权"))
        } else {
            respond(output, 200, JSON_CONTENT_TYPE, sealedStatus.toByteArray(Charsets.UTF_8))
        }
    }

    private suspend fun handleVault(
        clientIp: String,
        request: LanHttpRequest,
        output: OutputStream
    ) {
        val token = request.headers[TOKEN_HEADER]
        val keys = requireApprovedSession(token, output) ?: return
        val aad = "/api/vault:${token.orEmpty()}"
        if (openRequest(keys, request.body, aad) == null) {
            respond(output, 401, JSON_CONTENT_TYPE, errorJson("请求解密失败"))
            return
        }

        val session = synchronized(stateLock) { vaultSession }
        if (session == null) {
            respond(output, 503, JSON_CONTENT_TYPE, errorJson("手机端会话已关闭"))
            return
        }
        val payload = try {
            buildVaultPayload(session)
        } catch (_: Exception) {
            respond(output, 500, JSON_CONTENT_TYPE, errorJson("读取密盒数据失败"))
            return
        }
        val sealed = sealCurrent(keys, payload.toString(), aad)
        if (sealed == null) {
            respond(output, 500, JSON_CONTENT_TYPE, errorJson("加密响应失败"))
        } else {
            respond(output, 200, JSON_CONTENT_TYPE, sealed.toByteArray(Charsets.UTF_8))
        }
        synchronized(stateLock) {
            if (_state.value.connectedClientIp == null) {
                _state.value = _state.value.copy(connectedClientIp = clientIp)
            }
        }
    }

    private suspend fun handleTotp(request: LanHttpRequest, output: OutputStream) {
        val token = request.headers[TOKEN_HEADER]
        val keys = requireApprovedSession(token, output) ?: return
        val aad = "/api/totp:${token.orEmpty()}"
        if (openRequest(keys, request.body, aad) == null) {
            respond(output, 401, JSON_CONTENT_TYPE, errorJson("请求解密失败"))
            return
        }
        val session = synchronized(stateLock) { vaultSession }
        if (session == null) {
            respond(output, 503, JSON_CONTENT_TYPE, errorJson("手机端会话已关闭"))
            return
        }
        val payload = try {
            val groupMap = session.db.groupDao().getAll().associate { it.id to it.name }
            JSONObject().put("totps", buildTotps(session, groupMap))
        } catch (_: Exception) {
            respond(output, 500, JSON_CONTENT_TYPE, errorJson("读取 2FA 数据失败"))
            return
        }
        val sealed = sealCurrent(keys, payload.toString(), aad)
        if (sealed == null) {
            respond(output, 500, JSON_CONTENT_TYPE, errorJson("加密响应失败"))
        } else {
            respond(output, 200, JSON_CONTENT_TYPE, sealed.toByteArray(Charsets.UTF_8))
        }
    }

    private suspend fun handlePush(
        clientIp: String,
        request: LanHttpRequest,
        output: OutputStream
    ) {
        val token = request.headers[TOKEN_HEADER]
        val keys = requireApprovedSession(token, output) ?: return
        val allowPush = synchronized(stateLock) { _state.value.allowPush }
        if (!allowPush) {
            respond(output, 403, JSON_CONTENT_TYPE, errorJson("手机端已关闭电脑推送"))
            return
        }
        val aad = "/api/push:${token.orEmpty()}"
        val payload = openRequest(keys, request.body, aad)
        if (payload == null) {
            respond(output, 401, JSON_CONTENT_TYPE, errorJson("请求解密失败"))
            return
        }
        val session = synchronized(stateLock) { vaultSession }
        if (session == null) {
            respond(output, 503, JSON_CONTENT_TYPE, errorJson("手机端会话已关闭"))
            return
        }
        val result = processPush(payload, clientIp, session)
        val sealed = sealCurrent(keys, result.toString(), aad)
        if (sealed == null) {
            respond(output, 500, JSON_CONTENT_TYPE, errorJson("加密响应失败"))
        } else {
            respond(output, 200, JSON_CONTENT_TYPE, sealed.toByteArray(Charsets.UTF_8))
        }
    }

    /** 登出：待审批与已授权会话都可主动断开，各自清零自己那份密钥。 */
    private fun handleLogout(clientIp: String, request: LanHttpRequest, output: OutputStream) {
        val token = request.headers[TOKEN_HEADER]
        if (token.isNullOrEmpty()) {
            respond(output, 401, JSON_CONTENT_TYPE, errorJson("未授权"))
            return
        }

        var keys: SessionKeys? = null
        val wasActive: Boolean
        synchronized(keyLock) {
            val active = activeToken
            val pending = pendingToken
            wasActive = active != null && constantTimeEquals(active, token)
            keys = when {
                wasActive -> activeKeys
                pending != null && constantTimeEquals(pending, token) -> pendingKeys
                else -> null
            }
        }
        val currentKeys = keys
        if (currentKeys == null) {
            respond(output, 401, JSON_CONTENT_TYPE, errorJson("未授权"))
            return
        }

        val aad = "/api/logout:$token"
        if (openRequest(currentKeys, request.body, aad) == null) {
            respond(output, 401, JSON_CONTENT_TYPE, errorJson("请求解密失败"))
            return
        }
        val response = JSONObject().put("ok", true)
        val sealed = sealCurrent(currentKeys, response.toString(), aad)
        if (sealed == null) {
            respond(output, 500, JSON_CONTENT_TYPE, errorJson("加密响应失败"))
            return
        }
        respond(output, 200, JSON_CONTENT_TYPE, sealed.toByteArray(Charsets.UTF_8))

        synchronized(keyLock) {
            if (wasActive) {
                activeKeys?.zero()
                activeKeys = null
                activeToken = null
            } else {
                pendingKeys?.zero()
                pendingKeys = null
                pendingToken = null
                pendingRejected = false
            }
        }
        synchronized(stateLock) {
            _state.value = if (wasActive) {
                _state.value.copy(
                    connectedClientIp = null,
                    connectedFingerprint = null
                )
            } else {
                _state.value.copy(
                    pendingClientIp = null,
                    pendingFingerprint = null
                )
            }
            appendLogLocked(
                clientIp,
                if (wasActive) "电脑端主动断开连接" else "待审批设备已取消配对"
            )
        }
    }

    /* ============ 加解密辅助 ============ */

    /** 常量时间比较两段 token 文本。 */
    private fun constantTimeEquals(expected: String, provided: String): Boolean =
        MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            provided.toByteArray(Charsets.UTF_8)
        )

    /** token 是否等于当前**待审批**会话令牌。 */
    private fun pendingTokenMatches(provided: String?): Boolean {
        if (provided.isNullOrEmpty()) return false
        val expected = synchronized(stateLock) { pendingToken } ?: return false
        return constantTimeEquals(expected, provided)
    }

    /**
     * 业务接口的准入判定：只认 [activeToken] + [activeKeys]。
     *
     * 待审批会话即使 token 完全正确也只能拿到 403 + `PENDING_APPROVAL`，
     * 这样「握手成功」与「本机授权」在服务端严格两段式，中间人无法靠猜 PIN 直接读库。
     */
    private fun requireApprovedSession(token: String?, output: OutputStream): SessionKeys? {
        if (token.isNullOrEmpty()) {
            respond(output, 401, JSON_CONTENT_TYPE, errorJson("未授权"))
            return null
        }
        synchronized(keyLock) {
            val active = activeToken
            val keys = activeKeys
            if (active != null && keys != null && constantTimeEquals(active, token)) {
                return keys
            }
        }
        if (pendingTokenMatches(token)) {
            respond(
                output,
                403,
                JSON_CONTENT_TYPE,
                JSONObject()
                    .put("error", "等待手机端确认授权")
                    .put("code", "PENDING_APPROVAL")
                    .toString()
                    .toByteArray(Charsets.UTF_8)
            )
            return null
        }
        respond(output, 401, JSON_CONTENT_TYPE, errorJson("未授权"))
        return null
    }

    private fun openRequest(keys: SessionKeys, body: ByteArray, aad: String): JSONObject? {
        return try {
            val plaintext = LanCrypto.open(
                keys,
                String(body, Charsets.UTF_8),
                aad.toByteArray(Charsets.UTF_8)
            )
            val json = JSONObject(String(plaintext, Charsets.UTF_8))
            plaintext.fill(0)
            json
        } catch (_: Exception) {
            null
        }
    }

    private fun sealCurrent(keys: SessionKeys, plaintext: String, aad: String): String? {
        return try {
            LanCrypto.seal(
                keys,
                plaintext.toByteArray(Charsets.UTF_8),
                aad.toByteArray(Charsets.UTF_8)
            )
        } catch (_: Exception) {
            null
        }
    }

    /** 配对 AAD：`pair:<clientPubBase64>`，把信封牢绑到本次握手的客户端公钥。 */
    private fun pairAad(clientPubBase64: String): ByteArray =
        "pair:$clientPubBase64".toByteArray(Charsets.UTF_8)

    /* ============ 数据组装 ============ */

    /** 当前会话剩余秒数；未运行时为 0。 */
    private fun remainingSeconds(snapshot: LanServerState): Long {
        if (!snapshot.running) return 0L
        return ((snapshot.expiresAtElapsedMs - SystemClock.elapsedRealtime()) / 1_000L).coerceAtLeast(0L)
    }

    private suspend fun buildVaultPayload(session: VaultSession): JSONObject {
        val groupMap = session.db.groupDao().getAll().associate { it.id to it.name }
        val snapshot = synchronized(stateLock) { _state.value }
        val root = JSONObject()
        root.put("accounts", buildAccounts(session, groupMap))
        root.put("aiConfigs", buildAiConfigs(session, groupMap))
        root.put("prompts", buildPrompts(session, groupMap))
        root.put("totps", buildTotps(session, groupMap))
        root.put("allowPush", snapshot.allowPush)
        root.put("expiresInSec", remainingSeconds(snapshot))
        root.put("serverTimeMs", System.currentTimeMillis())
        return root
    }

    private suspend fun buildAccounts(
        session: VaultSession,
        groupMap: Map<Long, String>
    ): JSONArray {
        val result = JSONArray()
        for (row in session.accounts.observeAll("", null).first()) {
            val entry = row.entry
            val customFields = JSONArray()
            for (field in session.db.customFieldDao().allOf(entry.id)) {
                customFields.put(
                    JSONObject()
                        .put("name", field.name)
                        .put("value", field.value)
                        .put("sensitive", field.sensitive || isSensitiveFieldName(field.name))
                )
            }
            result.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("title", entry.title)
                    .put("username", entry.username)
                    .put("password", entry.password)
                    .put("email", entry.email.orEmpty())
                    .put("phone", entry.phone.orEmpty())
                    .put("websiteUrl", entry.websiteUrl.orEmpty())
                    .put("notes", entry.notes.orEmpty())
                    .put("customFields", customFields)
                    .put("pinned", entry.pinned)
                    .put("groupName", entry.groupId?.let(groupMap::get).orEmpty())
                    .put("tags", JSONArray(row.tags.map { it.name }))
                    .put("updatedAt", entry.updatedAt)
                    .put("lastUsedAt", entry.lastUsedAt)
            )
        }
        return result
    }

    private suspend fun buildAiConfigs(
        session: VaultSession,
        groupMap: Map<Long, String>
    ): JSONArray {
        val result = JSONArray()
        for (row in session.aiConfigs.observeAll("", null).first()) {
            val entry = row.entry
            val keys = JSONArray()
            for (key in row.keys) {
                val model = key.models.firstOrNull()
                keys.put(
                    JSONObject()
                        .put("name", key.name)
                        .put("apiKey", key.apiKey)
                        .put("models", JSONArray(key.models))
                        .put(
                            "envSnippet",
                            AiSnippetGenerator.generate(
                                baseUrl = entry.baseUrl,
                                apiKey = key.apiKey,
                                model = model,
                                format = SnippetFormat.DOT_ENV
                            )
                        )
                        .put(
                            "exportSnippet",
                            AiSnippetGenerator.generate(
                                baseUrl = entry.baseUrl,
                                apiKey = key.apiKey,
                                model = model,
                                format = SnippetFormat.SHELL_EXPORT
                            )
                        )
                        .put(
                            "curlSnippet",
                            AiSnippetGenerator.generate(
                                baseUrl = entry.baseUrl,
                                apiKey = key.apiKey,
                                model = model,
                                format = SnippetFormat.CURL
                            )
                        )
                )
            }
            result.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("title", entry.title)
                    .put("baseUrl", entry.baseUrl)
                    .put("notes", entry.notes.orEmpty())
                    .put(
                        "platform",
                        AiSnippetGenerator.detectProtocol(entry.baseUrl, row.keys.firstOrNull()?.models?.firstOrNull()).label
                    )
                    .put("keys", keys)
                    .put("pinned", entry.pinned)
                    .put("groupName", entry.groupId?.let(groupMap::get).orEmpty())
                    .put("tags", JSONArray(row.tags.map { it.name }))
                    .put("updatedAt", entry.updatedAt)
                    .put("lastUsedAt", entry.lastUsedAt)
            )
        }
        return result
    }

    /**
     * 提示词只取 `items` / `fields`，**不序列化 `images` BLOB**。
     * DAO 的 `observeAll` 本就会把图片读进投影，但绝不让它进入 JSON 和网络。
     */
    private suspend fun buildPrompts(
        session: VaultSession,
        groupMap: Map<Long, String>
    ): JSONArray {
        val result = JSONArray()
        for (full in session.db.promptDao().observeAll("").first()) {
            val items = JSONArray()
            for (item in full.items) {
                items.put(JSONObject().put("name", item.name).put("content", item.content))
            }
            val fields = JSONArray()
            for (field in full.fields) {
                fields.put(JSONObject().put("name", field.name).put("value", field.value))
            }
            result.put(
                JSONObject()
                    .put("id", full.entry.id)
                    .put("title", full.entry.title)
                    .put("type", full.entry.type)
                    .put("notes", full.entry.notes.orEmpty())
                    .put("items", items)
                    .put("fields", fields)
                    .put("pinned", full.entry.pinned)
                    .put("groupName", full.entry.groupId?.let(groupMap::get).orEmpty())
                    .put("tags", JSONArray(full.tags.map { it.name }))
                    .put("updatedAt", full.entry.updatedAt)
                    .put("lastUsedAt", full.entry.lastUsedAt)
            )
        }
        return result
    }

    private suspend fun buildTotps(
        session: VaultSession,
        groupMap: Map<Long, String> = emptyMap()
    ): JSONArray {
        val result = JSONArray()
        val now = System.currentTimeMillis()
        for (entry in session.totps.observeAll("").first()) {
            val code = runCatching {
                TotpGenerator.generateCode(
                    secret = entry.secret,
                    nowMs = now,
                    period = entry.period,
                    digits = entry.digits,
                    algorithm = TotpAlgorithm.from(entry.algorithm)
                )
            }.getOrNull() ?: continue
            val recoveryCodes = JSONArray()
            for (item in RecoveryCodeCodec.decode(entry.recoveryCodes)) {
                recoveryCodes.put(JSONObject().put("code", item.code).put("used", item.used))
            }
            result.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("issuer", entry.issuer)
                    .put("account", entry.account)
                    .put("code", code.code)
                    .put("formatted", code.formatted)
                    .put("remainingSeconds", code.remainingSeconds)
                    .put("period", entry.period.coerceAtLeast(1))
                    .put("pinned", entry.pinned)
                    .put("groupName", entry.groupId?.let(groupMap::get).orEmpty())
                    .put("digits", entry.digits)
                    .put("recoveryCodes", recoveryCodes)
            )
        }
        return result
    }

    /* ============ 推送入库 ============ */

    private suspend fun processPush(
        payload: JSONObject,
        clientIp: String,
        session: VaultSession
    ): JSONObject {
        val kind = payload.optString("kind").trim()
        return try {
            when (kind) {
                "account" -> savePushedAccount(payload, clientIp, session)
                "ai" -> savePushedAi(payload, clientIp, session)
                "prompt" -> savePushedPrompt(payload, clientIp, session)
                else -> pushFailure("未知的推送类型")
            }
        } catch (e: Exception) {
            pushFailure(e.message ?: "保存失败")
        }
    }

    private suspend fun savePushedAccount(
        payload: JSONObject,
        clientIp: String,
        session: VaultSession
    ): JSONObject {
        val title = payload.optString("title").trim()
        if (title.isEmpty()) return pushFailure("标题不能为空")
        val notes = sanitizeImportedNotes(payload.optString("notes"))
        session.accounts.save(
            AccountEntry(
                title = title,
                username = payload.optString("username"),
                password = payload.optString("password"),
                email = payload.optString("email").trim().ifEmpty { null },
                phone = payload.optString("phone").trim().ifEmpty { null },
                websiteUrl = payload.optString("websiteUrl").trim().ifEmpty { null },
                notes = notes
            ),
            emptyList(),
            emptyList()
        )
        logEvent(clientIp, "收到电脑推送：账号「${title.take(80)}」")
        return pushSuccess()
    }

    private suspend fun savePushedAi(
        payload: JSONObject,
        clientIp: String,
        session: VaultSession
    ): JSONObject {
        val title = payload.optString("title").trim()
        if (title.isEmpty()) return pushFailure("标题不能为空")
        val baseUrl = payload.optString("baseUrl").trim()
        if (baseUrl.isEmpty()) return pushFailure("BaseURL 不能为空")
        val apiKey = payload.optString("apiKey").trim()
        if (apiKey.isEmpty()) return pushFailure("API Key 不能为空")
        val keyName = payload.optString("keyName").trim().ifEmpty { "默认" }
        val notes = sanitizeImportedNotes(payload.optString("notes"))
        session.aiConfigs.save(
            AiConfigEntry(title = title, baseUrl = baseUrl, notes = notes),
            listOf(AiKeyInput(name = keyName, apiKey = apiKey, models = parseModels(payload))),
            emptyList()
        )
        logEvent(clientIp, "收到电脑推送：AI 配置「${title.take(80)}」")
        return pushSuccess()
    }

    private suspend fun savePushedPrompt(
        payload: JSONObject,
        clientIp: String,
        session: VaultSession
    ): JSONObject {
        val title = payload.optString("title").trim()
        if (title.isEmpty()) return pushFailure("标题不能为空")
        val content = payload.optString("content")
        if (content.isBlank()) return pushFailure("提示词正文不能为空")
        val itemName = payload.optString("itemName").trim().ifEmpty { "主提示词" }
        val notes = sanitizeImportedNotes(payload.optString("notes"))
        session.prompts.save(
            PromptRepository.PromptSave(
                entry = PromptEntry(title = title, type = PromptType.REGULAR.name, notes = notes),
                items = listOf(itemName to content),
                fields = emptyList(),
                images = emptyList(),
                tags = emptyList()
            )
        )
        logEvent(clientIp, "收到电脑推送：提示词「${title.take(80)}」")
        return pushSuccess()
    }

    private fun parseModels(payload: JSONObject): List<String> {
        val array = payload.optJSONArray("models")
        if (array != null) {
            val models = ArrayList<String>(array.length())
            for (i in 0 until array.length()) {
                val model = array.optString(i).trim()
                if (model.isNotEmpty()) models.add(model)
            }
            return models.distinct()
        }
        return payload.optString("models")
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    private fun pushSuccess(): JSONObject =
        JSONObject().put("ok", true).put("message", "已保存到手机密盒")

    private fun pushFailure(message: String): JSONObject =
        JSONObject().put("ok", false).put("message", message)

    /* ============ 网络与状态辅助 ============ */

    /**
     * 探测可绑定的局域网 IPv4：优先 wlan/wifi/eth/ap 接口，其次任意非回环私网地址。
     * 遍历网卡本身可能抛 [java.net.SocketException]，任何异常都安全降级为 null。
     */
    private fun findLanIpv4(): InetAddress? {
        return try {
            val preferred = ArrayList<InetAddress>()
            val fallback = ArrayList<InetAddress>()
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            while (interfaces.hasMoreElements()) {
                val networkInterface = interfaces.nextElement()
                if (!networkInterface.isUp || networkInterface.isLoopback) continue
                val name = networkInterface.name.lowercase()
                val isPreferred = name.contains("wlan") ||
                    name.contains("wifi") ||
                    name.contains("eth") ||
                    name.contains("ap")
                val addresses = networkInterface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (address !is Inet4Address) continue
                    if (!LanCrypto.isPrivateLanIpv4(address.hostAddress)) continue
                    if (isPreferred) preferred.add(address) else fallback.add(address)
                }
            }
            preferred.firstOrNull() ?: fallback.firstOrNull()
        } catch (_: Exception) {
            null
        }
    }

    private fun appendLogLocked(clientIp: String, message: String) {
        if (!_state.value.running) return
        logs.addLast(LanAuditLog(System.currentTimeMillis(), clientIp, message))
        while (logs.size > MAX_LOGS) {
            logs.removeFirst()
        }
        _state.value = _state.value.copy(logs = logs.toList())
    }

    private fun logEvent(clientIp: String, message: String) {
        synchronized(stateLock) {
            appendLogLocked(clientIp, message)
        }
    }

    /**
     * 推送备注净化：与 [com.boxkey.vault.vault.CsvImporter] 内部的私有实现保持同一口径，
     * 防止推送的 `notes` 借 `androidapp://` 或「关联站点:」偷渡自动填充绑定。
     */
    private fun sanitizeImportedNotes(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        var changed = false
        val lines = trimmed.lineSequence().map { line ->
            var out = line
            if (out.contains("androidapp://", ignoreCase = true)) {
                out = ANDROID_APP_SCHEME_REGEX.replace(out, "[androidapp] ")
                changed = true
            }
            val head = out.trim().lowercase()
            if (LINKED_SITE_LINE_PREFIXES.any { head.startsWith(it) }) {
                out = "[备注] $out"
                changed = true
            }
            out
        }.toList()

        return if (changed) lines.joinToString("\n") else trimmed
    }

    /** 按字段名粗判是否敏感，前端据此默认打码（密码、密钥、恢复码等）。 */
    private fun isSensitiveFieldName(name: String): Boolean {
        val normalized = name.lowercase()
        return SENSITIVE_FIELD_HINTS.any { normalized.contains(it) }
    }

    /* ============ HTTP 读写 ============ */

    private fun readRequest(input: InputStream): LanHttpRequest? {
        val requestLine = readLine(input, MAX_HEADER_BYTES) ?: return null
        if (requestLine.isEmpty()) return null
        val parts = requestLine.split(' ')
        if (parts.size != 3) return null

        val method = parts[0].uppercase()
        var path = parts[1]
        val queryIndex = path.indexOf('?')
        if (queryIndex >= 0) path = path.substring(0, queryIndex)

        val headers = HashMap<String, String>()
        var headerBytes = requestLine.length + 2
        while (true) {
            val line = readLine(input, MAX_HEADER_BYTES) ?: return null
            headerBytes += line.length + 2
            if (headerBytes > MAX_HEADER_BYTES) return null
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            headers[line.substring(0, colon).trim().lowercase()] =
                line.substring(colon + 1).trim()
        }

        val rawLength = headers["content-length"]
        val length = if (rawLength == null) 0L else rawLength.toLongOrNull() ?: return null
        if (length < 0L) return null
        if (length > MAX_BODY_BYTES) throw BodyTooLargeException()
        val contentLength = length.toInt()

        val body = ByteArray(contentLength)
        var read = 0
        while (read < contentLength) {
            val count = input.read(body, read, contentLength - read)
            if (count < 0) break
            read += count
        }
        if (read != contentLength) return null
        return LanHttpRequest(method, path, headers, body)
    }

    private fun readLine(input: InputStream, limit: Int): String? {
        val buffer = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val byte = input.read()
            if (byte < 0) {
                if (buffer.size() == 0) return null
                return String(buffer.toByteArray(), Charsets.UTF_8)
            }
            total++
            if (total > limit) return null
            if (byte == '\n'.code) {
                val raw = buffer.toByteArray()
                var length = raw.size
                if (length > 0 && raw[length - 1] == '\r'.code.toByte()) length--
                return String(raw, 0, length, Charsets.UTF_8)
            }
            buffer.write(byte)
        }
    }

    private fun respond(output: OutputStream, status: Int, contentType: String, body: ByteArray) {
        val header = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reasonPhrase(status)).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("Pragma: no-cache\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("X-Frame-Options: DENY\r\n")
            append("Content-Security-Policy: default-src 'self' 'unsafe-inline'\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        if (body.isNotEmpty()) output.write(body)
        output.flush()
    }

    private fun reasonPhrase(status: Int): String = when (status) {
        200 -> "OK"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        413 -> "Payload Too Large"
        429 -> "Too Many Requests"
        500 -> "Internal Server Error"
        503 -> "Service Unavailable"
        else -> "OK"
    }

    private fun errorJson(message: String): ByteArray =
        JSONObject().put("error", message).toString().toByteArray(Charsets.UTF_8)

    companion object {
        const val DEFAULT_DURATION_MS = 10L * 60L * 1000L
        const val MAX_PIN_FAILURES = 5

        private const val MAX_BODY_BYTES = 256 * 1024
        private const val SOCKET_TIMEOUT_MS = 5_000
        private const val MAX_HEADER_BYTES = 16 * 1024
        private const val MAX_LOGS = 200
        private const val CONCURRENCY = 8

        private const val TOKEN_HEADER = "x-boxkey-token"
        private const val HTML_CONTENT_TYPE = "text/html; charset=utf-8"
        private const val JSON_CONTENT_TYPE = "application/json; charset=utf-8"

        private val ANDROID_APP_SCHEME_REGEX = Regex("androidapp://", RegexOption.IGNORE_CASE)
        private val LINKED_SITE_LINE_PREFIXES = listOf("关联站点:", "关联站点：", "site:")
        private val SENSITIVE_FIELD_HINTS = listOf(
            "password", "passwd", "pwd", "secret", "token", "key",
            "recovery", "backup code", "pin", "密码", "密钥", "令牌", "恢复码", "私钥", "口令"
        )
    }
}
