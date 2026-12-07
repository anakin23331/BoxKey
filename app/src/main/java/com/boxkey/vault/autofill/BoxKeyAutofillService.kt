package com.boxkey.vault.autofill

import android.content.Context
import android.content.IntentSender
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Parcelable
import android.service.autofill.AutofillService
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.view.autofill.AutofillId
import android.view.inputmethod.InlineSuggestionsRequest
import androidx.annotation.RequiresApi
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.R
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.data.GroupFilter
import com.boxkey.vault.di.AppContainer
import com.boxkey.vault.util.LocaleHelper
import com.boxkey.vault.vault.VaultState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** 跨域 iframe 表单的兜底入口标题（下拉菜单版）：明示「这不是普通推荐，请先核对」。 */
private const val CROSS_ORIGIN_TITLE = "检测到跨域表单 · 核对后填充"

/** 跨域 iframe 表单的兜底入口短标题（键盘内联芯片只有一行位置）。 */
private const val CROSS_ORIGIN_TITLE_SHORT = "跨域核对"

/** 浏览器签名核验结果的缓存有效期（毫秒）。 */
private const val BROWSER_TRUST_TTL_MS = 30_000L

/** 缓存条目上限，超出时清理过期项。 */
private const val MAX_BROWSER_TRUST_CACHE = 32

/**
 * 密盒的自动填充服务（v0.14.0）。
 *
 * ## 职责边界
 *
 * 这个类只做**编排**，不含任何密码学逻辑：
 * 1. `AssistStructureParser` 把系统给的视图树转成「字段 id + 明文 + 来源」；
 * 2. `AutofillMatcher`（纯 JDK）决定哪些账号 / 2FA 排前面，是否允许匹配；
 * 3. `AutofillContract` 负责 `Dataset` / `PendingIntent` 的版本分支细节；
 * 4. 金库读写全部走 [VaultState.Unlocked] 里的会话，本类不碰 DEK。
 *
 * ## 五条安全约定
 *
 * - **绝不因为异常而崩系统服务**：`AutofillService` 跑在系统进程可见的 Binder 线程上，
 *   未捕获异常会被系统记成服务崩溃并可能被禁用自动填充。因此所有异步路径都有兜底，
 *   失败一律 `onSuccess(null)`。
 * - **锁屏态只给「解锁」入口，不给明文**：未解锁时只返回一条带 `setAuthentication`
 *   的 `Dataset`，密码永远不经过本服务的内存。
 * - **进程级重锁门禁**：每次读取金库状态前先 `enforceRelockIfExpired()`；即使
 *   `MainActivity` 从未回到前台，后台超时一到也立刻清零 DEK，绝不绕过锁屏吐明文。
 * - **来源可信分级**：免确认直出只走 `matchAccountsForAutoFill` / `matchTotpsForAutoFill`，
 *   公网明文 HTTP、普通 App 内嵌 WebView、危险协议（`javascript:` / `file:`）一律不给明文候选。
 *   在此之上还有两道 S1C 加固：① 浏览器包名必须通过 `BrowserSignatureVerifier` 的真伪核验
 *   （未安装 / 侧载的 OEM 包名一律降级为内嵌 WebView）；② 解析器报告 `crossOriginDetected`
 *   时直接清零候选，跨域 iframe 绝不直出明文。
 * - **保存要用户显式确认**：`onSaveRequest` 只把明文稿写进进程内一次性 token
 *   （`PendingSaveStore`），`PendingIntent` extras 里永远没有密码；且只有可信来源
 *   （`canOfferSave`）才挂 `SaveInfo`，避免在伪冒 / 明文 / 跨域来源上诱导用户误存。
 */
class BoxKeyAutofillService : AutofillService() {

    /**
     * 自动填充服务由系统绑定，生命周期独立于任何 Activity：必须自己套用界面语言，
     * 否则下拉候选与内联芯片会一直停留在系统语言。
     */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    /**
     * 服务自有作用域：与 `AppContainer.appScope` 隔离。
     *
     * 系统随时会销毁服务，若挂到应用级作用域上，一个已销毁服务的回调可能在几秒后
     * 打到已经失效的 `FillCallback` 上；`SupervisorJob` 保证单个请求失败不会连坐其它请求。
     */
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 浏览器签名核验结果的轻量 TTL 缓存。
     *
     * `BrowserSignatureVerifier.verifyBrowser` 需要查 PackageManager（签名 / 系统应用判定），
     * 在每次聚焦时都同步跑一遍会显著抬高首次响应延迟，导致响应晚到、与用户输入撞车
     * （Bug 2 的诱因之一）。这里缓存 30 秒，key 含包名 + 受信浏览器集合与证书指纹集合本身
     * （值相等语义，不用 `hashCode()`，彻底杜绝碰撞），配置一改 key 立即变化，不会用到过期结论。
     * `onDestroy()` 清空。
     */
    private val browserTrustCache =
        ConcurrentHashMap<BrowserTrustKey, Pair<Long, VerificationTier>>()

    /** 浏览器信任缓存的 key：用值相等语义，绝不依赖 `hashCode()` 防止碰撞。 */
    private data class BrowserTrustKey(
        val pkg: String,
        val extraBrowsers: Set<String>,
        val customCertPins: Map<String, String>
    )

    /* ============================== 填充 ============================== */

    override fun onFillRequest(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback
    ) {
        val structure = request.fillContexts.lastOrNull()?.structure
        if (structure == null) {
            callback.onSuccess(null)
            return
        }

        // 必须在 Binder 线程同步读完这些标志：`FillRequest` 在回调返回后即可被系统回收。
        val isManualRequest = (request.flags and FillRequest.FLAG_MANUAL_REQUEST) != 0
        val isCompatModeRequest =
            (request.flags and FillRequest.FLAG_COMPATIBILITY_MODE_REQUEST) != 0
        val fillContextCount = request.fillContexts.size

        val parsed = runCatching { AssistStructureParser.parse(structure, ignoreFocusFilter = false) }
            .getOrElse { ParsedAutofillStructure() }
        // 没有任何可填字段，或来源就是系统界面 / 我们自己 —— 直接静默，不弹任何填充条。
        if (isIgnoredPackage(parsed.appPackage) || parsed.isEmpty) {
            callback.onSuccess(null)
            return
        }

        // Bug 2：用户正在用户名/验证码框里连续打字时，抑制重新弹出与重建建议，
        // 避免抢焦点、打断输入法、吞掉首字。
        val suppressInteractive = AutofillFillPolicy.shouldSuppressInteractiveSuggestions(
            isManualRequest = isManualRequest,
            isCompatModeRequest = isCompatModeRequest,
            fillContextCount = fillContextCount,
            focusedRole = parsed.focusedRole,
            focusedText = parsed.focusedText
        )

        // Android 11+ 的内联建议槽位：必须在当前（Binder）线程同步构造并固定在本次请求上，
        // 不能把 `FillRequest` 带进协程 —— 系统在回调返回后即可回收它。
        val inlineChips = if (suppressInteractive) null else createInlineChipBuilder(request)

        val job = serviceScope.launch {
            val response: FillResponse? = try {
                buildFillResponse(parsed, inlineChips, suppressInteractive)
            } catch (e: CancellationException) {
                // 系统侧取消（用户切走 / 超时）：不要回调，也不要吞掉取消语义。
                throw e
            } catch (e: Exception) {
                null
            }
            if (isActive) callback.onSuccess(response)
        }
        // 系统放弃本次请求时立刻停手，别在后台把金库查询和白忙一场的 TOTP 计算跑完。
        cancellationSignal.setOnCancelListener { job.cancel() }
    }

    /**
     * 按当前金库状态构造填充响应；返回 `null` 表示「本次不打扰用户」。
     *
     * @param inlineChips 本次请求可用的内联建议槽位（API 30+ 且有输入法请求时才非空）；
     *        `null` 时所有 `Dataset` 都只带传统下拉菜单，行为与改造前完全一致。
     */
    private suspend fun buildFillResponse(
        parsed: ParsedAutofillStructure,
        inlineChips: InlineChipBuilder?,
        suppressInteractive: Boolean = false
    ): FillResponse? {
        val container = (applicationContext as BoxKeyApp).container

        // 进程级重锁门禁：系统可以在没有任何 Activity 回调的情况下直接拉起本服务，
        // 后台超时若只靠 MainActivity.onStart 才结算，这里就会拿到仍解锁的金库。
        container.enforceRelockIfExpired()

        // 进程冷启动可能只由 AutofillService 拉起（用户根本没打开过 App）：
        // 此时状态还停在 Loading，必须先初始化，否则会被误判成「未建库」。
        if (container.vaultManager.state.value == VaultState.Loading) {
            container.vaultManager.initialize()
        }

        // 用户在设置里显式添加的受信任浏览器：与内置浏览器包名同等对待。
        val extraBrowsers = container.settings.customBrowserPackages.value
        // 自定义浏览器的 TOFU 签名指纹：包名相同但签名被换掉的 APK 必须核验失败。
        val customCertPins = container.settings.customBrowserCertPins.value

        // 可信度必须经过「浏览器真伪核验」：光看包名是不是在浏览器表里，挡不住
        // 「把自己包名改成 com.vivo.browser 的侧载应用」伪造 webDomain 骗取免确认直出；
        // 也挡不住「包名改成 com.android.chrome、签名却是攻击者自己的」签名仿冒。
        val trust = assessVerifiedOriginTrust(parsed, extraBrowsers, customCertPins)
        // 危险协议（`javascript:` / `file:` / `data:` …）：不是网页，也没有可信来源，
        // 连「解锁密盒」入口都不该弹 —— 直接静默收场。
        if (isDangerousOrigin(parsed, trust)) return null

        val appLabel = loadAppLabel(parsed.appPackage)
        val sourceHint = parsed.webDomain?.takeIf { it.isNotBlank() }
            ?: appLabel?.takeIf { it.isNotBlank() }
            ?: "密盒离线金库"
        val savePromptEnabled = container.settings.autofillSavePrompt.value

        return when (val state = container.vaultManager.state.value) {
            // 还没建库：不引导、不打扰，用户可能只是想登录别的服务。
            VaultState.NeedsSetup -> null
            // initialize() 失败或并发中仍停在 Loading：按锁定态给「解锁」入口即可。
            VaultState.Loading -> buildLockedResponse(
                parsed, appLabel, savePromptEnabled, trust, inlineChips, suppressInteractive
            )
            is VaultState.Locked -> buildLockedResponse(
                parsed, appLabel, savePromptEnabled, trust, inlineChips, suppressInteractive
            )
            is VaultState.Unlocked -> buildUnlockedResponse(
                state,
                parsed,
                appLabel,
                sourceHint,
                savePromptEnabled,
                trust,
                extraBrowsers,
                inlineChips,
                suppressInteractive
            )
        }
    }

    /**
     * 是否属于「明确危险协议」的来源：有域名却拿不到合法 Web 主机（[AutofillMatcher.OriginTrust.BLOCKED]）
     * 且 scheme 不在白名单内。
     *
     * 注意与「浏览器空白页」区分：后者 `webDomain` 为空，仍保留锁定态解锁入口，也不静默。
     */
    private fun isDangerousOrigin(
        parsed: ParsedAutofillStructure,
        trust: AutofillMatcher.OriginTrust
    ): Boolean = trust == AutofillMatcher.OriginTrust.BLOCKED &&
        !parsed.webDomain.isNullOrBlank() &&
        !AutofillMatcher.isSafeWebScheme(parsed.webScheme)

    /**
     * 带**浏览器真伪核验**的来源可信度评估：填充 / 保存三条链路统一走这里。
     *
     * [AutofillMatcher.assessOriginTrust] 只判断「包名看起来是不是浏览器」，因此一个把自己
     * 包名改成 `com.vivo.browser`（在未预装该浏览器的机型上完全可行）的侧载应用，
     * 只要伪造 `webDomain=github.com` 就能拿到 [AutofillMatcher.OriginTrust.TRUSTED_BROWSER_HTTPS]，
     * 让密盒把 GitHub 密码**免确认直出**。
     *
     * 这里再加一道运行时证据（是否已安装 / 是否系统应用 / 是否真的能浏览 https），
     * 核验不通过就把「可信浏览器」降级为 [AutofillMatcher.OriginTrust.EMBEDDED_WEBVIEW_IN_APP]：
     * 既保证不直出明文，也让界面自动挂上琥珀色风险横幅。
     */
    private fun assessVerifiedOriginTrust(
        parsed: ParsedAutofillStructure,
        extraBrowsers: Set<String>,
        customCertPins: Map<String, String> = emptyMap()
    ): AutofillMatcher.OriginTrust {
        val raw = AutofillMatcher.assessOriginTrust(
            parsed.webDomain,
            parsed.webScheme,
            parsed.appPackage,
            extraBrowsers
        )
        val browserTrust = raw == AutofillMatcher.OriginTrust.TRUSTED_BROWSER_HTTPS ||
            raw == AutofillMatcher.OriginTrust.TRUSTED_BROWSER_LOCAL_HTTP
        if (!browserTrust) return raw

        val tier = verifiedBrowserTier(parsed.appPackage, extraBrowsers, customCertPins)
        return if (tier != VerificationTier.UNVERIFIED) {
            raw
        } else {
            AutofillMatcher.OriginTrust.EMBEDDED_WEBVIEW_IN_APP
        }
    }

    /**
     * 带 30 秒 TTL 缓存的浏览器签名核验。
     *
     * 缓存只对同一「包名 + 受信浏览器集合 + 证书指纹集合」组合有效：任何配置变化都会
     * 让 key 变化，绝不会复用旧结论把伪冒浏览器误判为已核验。
     */
    private fun verifiedBrowserTier(
        pkg: String?,
        extraBrowsers: Set<String>,
        customCertPins: Map<String, String>
    ): VerificationTier {
        val key = BrowserTrustKey(
            pkg = pkg.orEmpty(),
            extraBrowsers = extraBrowsers,
            customCertPins = customCertPins
        )
        val now = System.currentTimeMillis()
        browserTrustCache[key]?.let { (cachedAt, tier) ->
            if (now - cachedAt < BROWSER_TRUST_TTL_MS) return tier
        }
        val tier = BrowserSignatureVerifier.verifyBrowser(this, pkg, extraBrowsers, customCertPins)
        browserTrustCache[key] = now to tier
        // 顺手清理过期项，避免长生命周期服务里 key 无限堆积。
        if (browserTrustCache.size > MAX_BROWSER_TRUST_CACHE) {
            val iterator = browserTrustCache.entries.iterator()
            while (iterator.hasNext()) {
                if (now - iterator.next().value.first >= BROWSER_TRUST_TTL_MS) iterator.remove()
            }
        }
        return tier
    }

    /**
     * 是否允许「免确认直出」明文（密码 / 2FA 码）。
     *
     * 只有可信浏览器 HTTPS、可信浏览器本机 HTTP、原生 App 三类可以；其余来源
     * （公网明文 HTTP、内嵌 WebView、被降级的伪冒浏览器、非法协议）必须是空列表，
     * 用户只能进认证页手动选择。
     */
    private fun allowsUnconfirmedFill(trust: AutofillMatcher.OriginTrust): Boolean = when (trust) {
        AutofillMatcher.OriginTrust.TRUSTED_BROWSER_HTTPS,
        AutofillMatcher.OriginTrust.TRUSTED_BROWSER_LOCAL_HTTP,
        AutofillMatcher.OriginTrust.NATIVE_APP -> true

        AutofillMatcher.OriginTrust.UNTRUSTED_PUBLIC_HTTP,
        AutofillMatcher.OriginTrust.EMBEDDED_WEBVIEW_IN_APP,
        AutofillMatcher.OriginTrust.BLOCKED -> false
    }

    /**
     * 本次请求是否可以挂 [SaveInfo]（系统保存条）。
     *
     * 条件刻意写死成白名单：必须有密码字段、**不是**跨域 iframe、来源必须是可信浏览器
     * HTTPS / 本机 HTTP / 原生 App。公网明文 HTTP、内嵌 WebView、伪冒浏览器、跨域表单
     * 一律不挂 —— 保存条是「用户点一下就把密码记进金库」，在可疑来源上弹出即诱导误存。
     */
    private fun canOfferSave(
        parsed: ParsedAutofillStructure,
        trust: AutofillMatcher.OriginTrust
    ): Boolean {
        if (parsed.passwordId == null) return false
        if (parsed.crossOriginDetected) return false
        return when (trust) {
            AutofillMatcher.OriginTrust.TRUSTED_BROWSER_HTTPS,
            AutofillMatcher.OriginTrust.TRUSTED_BROWSER_LOCAL_HTTP,
            AutofillMatcher.OriginTrust.NATIVE_APP -> true

            AutofillMatcher.OriginTrust.UNTRUSTED_PUBLIC_HTTP,
            AutofillMatcher.OriginTrust.EMBEDDED_WEBVIEW_IN_APP,
            AutofillMatcher.OriginTrust.BLOCKED -> false
        }
    }

    /**
     * 锁定态：只提供一条「解锁密盒以自动填充」的认证入口。
     *
     * 这里刻意不返回任何明文 `Dataset`：金库没解锁时，本服务手里也没有密码。
     */
    private fun buildLockedResponse(
        parsed: ParsedAutofillStructure,
        appLabel: String?,
        savePromptEnabled: Boolean,
        trust: AutofillMatcher.OriginTrust,
        inlineChips: InlineChipBuilder?,
        suppressInteractive: Boolean = false
    ): FillResponse? {
        // 危险协议连解锁入口都不给：用户可能在钓鱼页被诱导解锁后再交密码。
        if (isDangerousOrigin(parsed, trust)) return null

        val isOtpMode = parsed.otpId != null &&
            (parsed.focusedRole == FieldRole.OTP || !parsed.hasCredentials)
        val fieldIds = if (isOtpMode) {
            listOfNotNull(parsed.otpId)
        } else {
            listOfNotNull(parsed.usernameId, parsed.passwordId)
        }

        val builder = FillResponse.Builder()

        // Bug 2：用户正在打字时不添加解锁 Dataset，只保留 ignoredIds + SaveInfo/clientState，
        // 避免下拉重新弹出抢焦点。没有任何保存价值时干脆返回 null。
        if (suppressInteractive) {
            val hasSaveInfo = attachSaveAndClientState(builder, parsed, savePromptEnabled, trust)
            return if (hasSaveInfo) builder.build() else null
        }

        if (fieldIds.isEmpty()) return null

        val subtitle = when (trust) {
            AutofillMatcher.OriginTrust.UNTRUSTED_PUBLIC_HTTP -> "明文 HTTP · 解锁并核对来源"
            AutofillMatcher.OriginTrust.EMBEDDED_WEBVIEW_IN_APP -> "应用内嵌网页 · 解锁并核对"
            else -> "验证指纹或主密码"
        }

        val dataset = AutofillContract.buildAuthDataset(
            this,
            title = "解锁密盒以自动填充",
            subtitle = subtitle,
            fieldIds = fieldIds,
            intentSender = buildPickIntentSender(parsed, appLabel, isOtpMode, locked = true),
            // 内联芯片最窄，标题只留动作，来源风险放进副标题（见「五条安全约定」）。
            // 锁屏态只有这唯一一枚芯片，不能设为 pinned=true：Android 11+ AOSP 在所有建议
            // 均为 pinned 时会把 hasSuggestionToShow 判为 false，导致输入法直接隐藏建议栏。
            inlinePresentation = inlineChips?.next(
                title = "解锁密盒",
                subtitle = trustWarning(trust),
                pinned = false
            )
        ) ?: return null

        builder.addDataset(dataset)
        // 高危来源与跨域表单不挂 SaveInfo：系统保存条本身就是一次「诱导确认」，
        // 在伪冒来源上点「保存」等于替用户记住一个假站点的凭据。
        attachSaveAndClientState(builder, parsed, savePromptEnabled, trust)
        return builder.build()
    }

    /**
     * 统一的 `ignoredIds` + `SaveInfo` + `clientState` 挂载点（Bug 1 + Bug 2）。
     *
     * - `setIgnoredIds`：屏蔽地址栏 / 搜索框等非凭据节点，减少无意义的
     *   `onFillRequest` 触发（Via 地址栏是打字期反复弹窗的主要来源）；
     * - `SaveInfo` 与 `clientState` 必须**成对**出现：`clientState` 记录填充时锁定的
     *   `usernameId` / `passwordId`，是 `onSaveRequest` 防串位的唯一可靠证据。
     *
     * @return 是否成功挂上 `SaveInfo`。
     */
    private fun attachSaveAndClientState(
        builder: FillResponse.Builder,
        parsed: ParsedAutofillStructure,
        savePromptEnabled: Boolean,
        trust: AutofillMatcher.OriginTrust
    ): Boolean {
        if (parsed.ignoredIds.isNotEmpty()) {
            runCatching { builder.setIgnoredIds(*parsed.ignoredIds.toTypedArray()) }
        }
        if (!savePromptEnabled || !canOfferSave(parsed, trust)) return false
        val saveInfo = buildSaveInfo(parsed) ?: return false
        builder.setSaveInfo(saveInfo)
        runCatching { builder.setClientState(buildClientState(parsed)) }
        return true
    }

    /**
     * 构造 `FillResponse#clientState`：**只含 `AutofillId` 与域名 / 协议**。
     *
     * 明文用户名与密码绝不进入 clientState —— 它会被系统 parcel 进 system_server
     * 并在提交前一直滞留。
     */
    private fun buildClientState(parsed: ParsedAutofillStructure): Bundle = Bundle().apply {
        parsed.usernameId?.let { putParcelable(AutofillContract.CLIENT_STATE_USERNAME_ID, it) }
        parsed.passwordId?.let { putParcelable(AutofillContract.CLIENT_STATE_PASSWORD_ID, it) }
        putBoolean(AutofillContract.CLIENT_STATE_PASSWORD_STRONG, parsed.passwordFromStrongSignal)
        parsed.webDomain?.takeIf { it.isNotBlank() }?.let {
            putString(AutofillContract.CLIENT_STATE_WEB_DOMAIN, it)
        }
        parsed.webScheme?.takeIf { it.isNotBlank() }?.let {
            putString(AutofillContract.CLIENT_STATE_WEB_SCHEME, it)
        }
    }

    /** 解锁态：2FA 动态码模式 或 账号密码模式。 */
    private suspend fun buildUnlockedResponse(
        state: VaultState.Unlocked,
        parsed: ParsedAutofillStructure,
        appLabel: String?,
        sourceHint: String,
        savePromptEnabled: Boolean,
        trust: AutofillMatcher.OriginTrust,
        extraBrowsers: Set<String>,
        inlineChips: InlineChipBuilder?,
        suppressInteractive: Boolean = false
    ): FillResponse? {
        // 只有 2FA 字段、或焦点明确停在验证码框上，才走动态码模式：
        // 登录页里那个「短信验证码」输入框不该让用户看到账号列表。
        val isOtpMode = parsed.otpId != null &&
            (parsed.focusedRole == FieldRole.OTP || !parsed.hasCredentials)

        return if (isOtpMode) {
            buildOtpResponse(
                state, parsed, appLabel, sourceHint, trust, extraBrowsers,
                inlineChips, suppressInteractive
            )
        } else {
            buildAccountResponse(
                state,
                parsed,
                appLabel,
                sourceHint,
                savePromptEnabled,
                trust,
                extraBrowsers,
                inlineChips,
                suppressInteractive
            )
        }
    }

    /** 2FA 模式：最多 5 条实时动态码 + 1 条「在密盒中选择 / 搜索其他」。 */
    private suspend fun buildOtpResponse(
        state: VaultState.Unlocked,
        parsed: ParsedAutofillStructure,
        appLabel: String?,
        sourceHint: String,
        trust: AutofillMatcher.OriginTrust,
        extraBrowsers: Set<String>,
        inlineChips: InlineChipBuilder?,
        suppressInteractive: Boolean = false
    ): FillResponse? {
        val otpId = parsed.otpId ?: return null

        // Bug 2：用户在验证码/邮箱框里连续打字时直接不返回任何建议，
        // 避免每敲一个数字就重弹一次验证码列表。
        if (suppressInteractive) return null

        val allTotps = state.vault.totps.observeAll("", GroupFilter.ALL).first()
        // 免确认直出：只认精确域名 / 精确包名，公网 HTTP、内嵌 WebView、伪冒浏览器一律空列表；
        // 跨域 iframe 更是直接清零 —— 一次性验证码被跨域页面拿走，等于第二因素当场失效。
        val matched = if (parsed.crossOriginDetected || !allowsUnconfirmedFill(trust)) {
            emptyList()
        } else {
            AutofillMatcher.matchTotpsForAutoFill(
                allTotps,
                parsed.webDomain,
                parsed.webScheme,
                parsed.appPackage,
                appLabel,
                extraBrowsers
            )
        }

        val builder = FillResponse.Builder()
        var datasetCount = 0

        // 只有 1 个内联槽位时优先把动态码直接嵌到键盘上；有 ≥2 个槽位时给兜底按钮留 1 格。
        val codeReserveTrailing = if (matched.size == 1) 0 else 1

        matched.take(5).forEach { entry ->
            // 单条密钥损坏（手输错 Base32）不能让整个填充列表消失，跳过即可。
            val code = runCatching {
                TotpGenerator.generateCode(
                    secret = entry.secret,
                    period = entry.period,
                    digits = entry.digits,
                    algorithm = TotpAlgorithm.from(entry.algorithm)
                )
            }.getOrNull() ?: return@forEach

            builder.addDataset(
                AutofillContract.buildOtpDataset(
                    this@BoxKeyAutofillService,
                    title = "${entry.issuer.ifBlank { "2FA" }} · ${code.formatted}",
                    subtitle = "2FA 动态码 · 剩余 ${code.remainingSeconds} 秒",
                    code = code.code,
                    otpId = otpId,
                    // 键盘窄条上第一时间看见 6 位验证码；发行方只作副标题。
                    // 无障碍描述必须是**脱敏**文案：`AccessibilityService` 读得到
                    // `contentDescription`，把实时动态码写进去等于把 2FA 广播出去。
                    inlinePresentation = inlineChips?.next(
                        title = code.formatted,
                        subtitle = entry.issuer.ifBlank { "2FA" },
                        iconRes = R.drawable.ic_shortcut_qr,
                        reserveTrailing = codeReserveTrailing,
                        contentDescription = "填充 ${entry.issuer.ifBlank { "2FA" }} 验证码"
                    )
                )
            )
            datasetCount++
        }

        val fallbackTitle = when {
            // 跨域 iframe：不写「推荐匹配」，明确要求用户核对后再填。
            parsed.crossOriginDetected -> CROSS_ORIGIN_TITLE
            trust == AutofillMatcher.OriginTrust.UNTRUSTED_PUBLIC_HTTP -> "不安全 HTTP 连接 · 核对后填 2FA"
            trust == AutofillMatcher.OriginTrust.EMBEDDED_WEBVIEW_IN_APP -> "应用内嵌网页 · 核对后填 2FA"
            else -> if (matched.isEmpty()) "在密盒中选择 2FA…" else "搜索其他 2FA…"
        }

        val fallback = AutofillContract.buildAuthDataset(
            this@BoxKeyAutofillService,
            title = fallbackTitle,
            subtitle = fallbackSubtitle(trust, parsed, appLabel, sourceHint),
            fieldIds = listOf(otpId),
            intentSender = buildPickIntentSender(parsed, appLabel, isOtpMode = true, locked = false),
            iconRes = R.drawable.ic_shortcut_qr,
            inlinePresentation = inlineChips?.next(
                title = when {
                    parsed.crossOriginDetected -> CROSS_ORIGIN_TITLE_SHORT
                    trust == AutofillMatcher.OriginTrust.UNTRUSTED_PUBLIC_HTTP -> "HTTP 核对 2FA"
                    trust == AutofillMatcher.OriginTrust.EMBEDDED_WEBVIEW_IN_APP -> "内嵌页核对 2FA"
                    else -> if (matched.isEmpty()) "选择 2FA" else "更多 2FA"
                },
                subtitle = "",
                iconRes = R.drawable.ic_shortcut_qr,
                // 仅当已有直接匹配的 2FA 芯片时才固定为尾部图标；否则作为普通芯片展示完整文案
                pinned = datasetCount > 0,
                reserveTrailing = 0
            )
        )
        if (fallback != null) {
            builder.addDataset(fallback)
            datasetCount++
        }

        // Bug 1：2FA 响应同样要屏蔽地址栏 / 搜索框等非凭据节点，
        // 否则地址栏打字仍会反复触发 onFillRequest 并重弹验证码列表。
        if (parsed.ignoredIds.isNotEmpty()) {
            runCatching { builder.setIgnoredIds(*parsed.ignoredIds.toTypedArray()) }
        }

        return if (datasetCount > 0) builder.build() else null
    }

    /** 账号密码模式：最多 5 条候选 + 1 条兜底选择项（可选 `SaveInfo`）。 */
    private suspend fun buildAccountResponse(
        state: VaultState.Unlocked,
        parsed: ParsedAutofillStructure,
        appLabel: String?,
        sourceHint: String,
        savePromptEnabled: Boolean,
        trust: AutofillMatcher.OriginTrust,
        extraBrowsers: Set<String>,
        inlineChips: InlineChipBuilder?,
        suppressInteractive: Boolean = false
    ): FillResponse? {
        val builder = FillResponse.Builder()

        // Bug 2：用户正在输入框内连续打字时**不添加任何 Dataset**（哪怕没有内联槽位）。
        // 没有 inlinePresentation 的 Dataset 会让系统在打字途中弹出 AutofillPopupWindow
        // 抢焦点。这里必须在查金库之前短路：系统会继续使用首次聚焦时已下发的建议过滤，
        // 绝不会重建/弹出新窗，同时响应延迟 < 1ms。
        if (suppressInteractive) {
            val hasSaveInfo = attachSaveAndClientState(builder, parsed, savePromptEnabled, trust)
            return if (hasSaveInfo) builder.build() else null
        }

        val allAccounts = state.vault.accounts
            .observeAll("", null, GroupFilter.ALL)
            .first()
            .map { it.entry }
        // 免确认直出：仅可信浏览器 HTTPS / 内网 HTTP 的 ≥85 精确匹配，以及原生 App 的
        // `androidapp://` 精确绑定；其余来源返回空列表，绝不直出明文密码。
        // 跨域 iframe 与「浏览器签名核验失败被降级」的来源同样清零：前者的页面主体不可信，
        // 后者的包名可能只是占位仿冒，两者都只能走认证页手动选择。
        val matched = if (parsed.crossOriginDetected || !allowsUnconfirmedFill(trust)) {
            emptyList()
        } else {
            AutofillMatcher.matchAccountsForAutoFill(
                allAccounts,
                parsed.webDomain,
                parsed.webScheme,
                parsed.appPackage,
                appLabel,
                extraBrowsers
            )
        }

        var addedCount = 0

        // 内联槽位只有 1 格时把首条匹配账号直接嵌到键盘上；≥2 格时给兜底按钮留 1 格。
        val accountReserveTrailing = if ((inlineChips?.capacity ?: 0) >= 2) 1 else 0

        matched.take(5).forEach { entry ->
            // 空值字段会被契约层过滤；全空时直接返回 null，不产生「点了没反应」的候选项。
            // 这里先做同样的判定，避免为一个注定为 null 的条目白占一个内联槽位。
            val hasUsername = parsed.usernameId != null && entry.username.isNotBlank()
            val hasPassword = parsed.passwordId != null && entry.password.isNotBlank()
            if (!hasUsername && !hasPassword) return@forEach

            val dataset = AutofillContract.buildAccountDataset(
                this@BoxKeyAutofillService,
                title = entry.title,
                username = entry.username,
                password = entry.password,
                usernameId = parsed.usernameId,
                passwordId = parsed.passwordId,
                // 副标题只放用户名，密码绝不进入内联文案（内联芯片可能长期停在键盘上）。
                inlinePresentation = inlineChips?.next(
                    title = entry.title,
                    subtitle = entry.username.trim(),
                    reserveTrailing = accountReserveTrailing
                )
            )
            if (dataset != null) {
                builder.addDataset(dataset)
                addedCount++
            }
        }

        // 打字期不挂兜底认证入口：它就是「重弹下拉」的来源。
        if (!suppressInteractive) {
            val fallbackTitle = when {
                // 跨域 iframe：页面主体与表单来源不一致，入口文案直接要求核对。
                parsed.crossOriginDetected -> CROSS_ORIGIN_TITLE
                trust == AutofillMatcher.OriginTrust.UNTRUSTED_PUBLIC_HTTP -> "不安全 HTTP 连接 · 核对后填充"
                trust == AutofillMatcher.OriginTrust.EMBEDDED_WEBVIEW_IN_APP -> "应用内嵌网页 · 核对后填充"
                else -> if (addedCount == 0) "在密盒中选择账号…" else "搜索密盒中的其他账号…"
            }

            val fallback = AutofillContract.buildAuthDataset(
                this@BoxKeyAutofillService,
                title = fallbackTitle,
                subtitle = fallbackSubtitle(trust, parsed, appLabel, sourceHint),
                fieldIds = listOfNotNull(parsed.usernameId, parsed.passwordId),
                intentSender = buildPickIntentSender(parsed, appLabel, isOtpMode = false, locked = false),
                inlinePresentation = inlineChips?.next(
                    title = when {
                        parsed.crossOriginDetected -> CROSS_ORIGIN_TITLE_SHORT
                        trust == AutofillMatcher.OriginTrust.UNTRUSTED_PUBLIC_HTTP -> "HTTP 核对填充"
                        trust == AutofillMatcher.OriginTrust.EMBEDDED_WEBVIEW_IN_APP -> "内嵌页核对填充"
                        else -> if (addedCount == 0) "在密盒中选择" else "更多账号"
                    },
                    subtitle = "",
                    // 仅当已有直接匹配的账号芯片时才固定为尾部图标；否则作为普通芯片展示完整文案
                    pinned = addedCount > 0,
                    reserveTrailing = 0
                )
            )
            if (fallback != null) {
                builder.addDataset(fallback)
                addedCount++
            }
        }

        // 只在这三类可信来源上挂保存条，且跨域表单永不挂：保存条是「用户点头即落库」，
        // 在伪冒 / 明文 / 内嵌来源上弹出，等于诱导用户把假站点的密码写进金库。
        val hasSaveInfo = attachSaveAndClientState(builder, parsed, savePromptEnabled, trust)

        return if (addedCount > 0 || hasSaveInfo) builder.build() else null
    }

    /**
     * 构造 `SaveInfo`：密码必填、用户名选填。
     *
     * 「必填」只影响系统在保存时要求哪些字段有值，不会让本服务提前读明文 ——
     * 真正的保存发生在用户点确认之后，由 `AutofillAuthActivity` 完成。
     */
    private fun buildSaveInfo(parsed: ParsedAutofillStructure): SaveInfo? {
        val passwordId = parsed.passwordId ?: return null
        val usernameId = parsed.usernameId

        val saveType = if (usernameId != null) {
            SaveInfo.SAVE_DATA_TYPE_USERNAME or SaveInfo.SAVE_DATA_TYPE_PASSWORD
        } else {
            SaveInfo.SAVE_DATA_TYPE_PASSWORD
        }

        val builder = SaveInfo.Builder(saveType, arrayOf(passwordId))
        if (usernameId != null) builder.setOptionalIds(arrayOf(usernameId))
        return builder.build()
    }

    /* ============================== 保存 ============================== */

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        // Bug 1：必须解析**全部** FillContext，而不是只看最后一个。
        // 两步登录 / 提交后跳转时，最后一个 Context 里的密码框往往已被站点清空，
        // 只看它就会把邮箱当密码保存。
        val contexts = request.fillContexts
        if (contexts.isEmpty()) {
            callback.onSuccess()
            return
        }

        val snapshots = contexts.map { context ->
            // 提交时焦点通常已经跳到「登录」按钮上，必须关闭焦点门禁才能找回字段；
            // includeFieldTexts = true 才能按 id 精确合并各字段值。
            val parsed = runCatching {
                AssistStructureParser.parse(
                    context.structure,
                    ignoreFocusFilter = true,
                    includeFieldTexts = true
                )
            }.getOrElse { ParsedAutofillStructure() }
            SaveContextSnapshot<AutofillId>(
                appPackage = parsed.appPackage,
                webDomain = parsed.webDomain,
                webScheme = parsed.webScheme,
                usernameId = parsed.usernameId,
                passwordId = parsed.passwordId,
                usernameText = parsed.usernameText,
                passwordText = parsed.passwordText,
                passwordFromStrongSignal = parsed.passwordFromStrongSignal,
                crossOriginDetected = parsed.crossOriginDetected,
                fieldTextsById = parsed.fieldTextsById
            )
        }

        // clientState 是填充时写下的固定绑定：只含 id 与站点信息，绝无明文。
        val clientStateIds = readClientStateIds(request)
        val resolved = AutofillSaveResolver.resolve(snapshots, clientStateIds) ?: run {
            // 防串位 / 掩码 / 包装节点重复等任何可疑情况：静默放弃，绝不把邮箱塞进密码栏。
            callback.onSuccess()
            return
        }

        val appPackage = resolved.appPackage ?: snapshots.lastOrNull()?.appPackage
        if (isIgnoredPackage(appPackage)) {
            callback.onSuccess()
            return
        }

        val parsed = ParsedAutofillStructure(
            appPackage = appPackage,
            webDomain = resolved.webDomain,
            webScheme = resolved.webScheme,
            usernameText = resolved.username,
            passwordText = resolved.password,
            crossOriginDetected = resolved.crossOriginDetected
        )

        serviceScope.launch {
            try {
                handleSaveRequest(parsed, resolved.password, callback)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 保存链路的任何失败都静默收场：宁可少存一次，也不能崩系统服务。
                callback.onSuccess()
            }
        }
    }

    /**
     * 解析 `FillResponse#clientState` 里的字段绑定。
     *
     * 只读 `AutofillId` 与域名/协议；即使 clientState 缺失或被污染，也只会导致
     * [AutofillSaveResolver] 走启发式通道，不会读到任何明文。
     */
    private fun readClientStateIds(request: SaveRequest): ClientStateIds<AutofillId>? {
        val state = runCatching { request.clientState }.getOrNull() ?: return null
        return ClientStateIds(
            usernameId = state.getAutofillIdCompat(AutofillContract.CLIENT_STATE_USERNAME_ID),
            passwordId = state.getAutofillIdCompat(AutofillContract.CLIENT_STATE_PASSWORD_ID),
            webDomain = state.getString(AutofillContract.CLIENT_STATE_WEB_DOMAIN),
            webScheme = state.getString(AutofillContract.CLIENT_STATE_WEB_SCHEME),
            passwordFromStrongSignal = state.getBoolean(
                AutofillContract.CLIENT_STATE_PASSWORD_STRONG,
                false
            )
        )
    }

    private suspend fun handleSaveRequest(
        parsed: ParsedAutofillStructure,
        password: String,
        callback: SaveCallback
    ) {
        val container = (applicationContext as BoxKeyApp).container

        // 与填充同样的进程级门禁：保存链路也会读金库，后台超时必须先落锁。
        container.enforceRelockIfExpired()

        val username = parsed.usernameText?.trim().orEmpty()

        // 保存链路必须与填充链路用同一份「受信任浏览器」配置：否则用户在自定义浏览器里
        // 保存的账号，下一次填充又会被判成「内嵌 WebView」而拿不到候选。
        val extraBrowsers = container.settings.customBrowserPackages.value
        val customCertPins = container.settings.customBrowserCertPins.value

        // 保存链路同样要过浏览器真伪核验：伪冒的 `com.vivo.browser` 提交上来的「密码」
        // 一旦进队列，认证页就会拿它去覆盖同名真实账号。
        val trust = assessVerifiedOriginTrust(parsed, extraBrowsers, customCertPins)
        // 高危来源 / 跨域表单提交上来的「密码」一律静默丢弃：
        // 公网明文 HTTP 可被中间人改写页面，内嵌 WebView 与伪冒浏览器（已被降级为
        // EMBEDDED_WEBVIEW_IN_APP）可能是恶意 App 伪造域名，非法协议（`javascript:` / `file:`）
        // 更是钓鱼页的诱饵；跨域 iframe 的表单主体同样不可信。宁可少存一次。
        val blockedTrust = trust == AutofillMatcher.OriginTrust.BLOCKED ||
            trust == AutofillMatcher.OriginTrust.UNTRUSTED_PUBLIC_HTTP ||
            trust == AutofillMatcher.OriginTrust.EMBEDDED_WEBVIEW_IN_APP
        if (blockedTrust || parsed.crossOriginDetected) {
            callback.onSuccess()
            return
        }

        if (container.vaultManager.state.value == VaultState.Loading) {
            container.vaultManager.initialize()
        }

        val state = container.vaultManager.state.value
        if (state == VaultState.NeedsSetup) {
            callback.onSuccess()
            return
        }

        val appLabel = loadAppLabel(parsed.appPackage)

        if (state is VaultState.Unlocked) {
            // 防重复打扰：用户只是用已有密码正常登录时，绝不再弹「保存到密盒」。
            // 去重同样只认同源 + 精确匹配（≥85），钓鱼站撞名不会被误判成「已保存」。
            val accounts = state.vault.accounts
                .observeAll("", null, GroupFilter.ALL)
                .first()
                .map { it.entry }
            val matched = AutofillMatcher.matchAccountsForAutoFill(
                accounts,
                parsed.webDomain,
                parsed.webScheme,
                parsed.appPackage,
                appLabel,
                extraBrowsers
            )
            val alreadySaved = matched.any { entry ->
                entry.password == password &&
                    (username.isEmpty() || entry.username.equals(username, ignoreCase = true))
            }
            if (alreadySaved) {
                callback.onSuccess()
                return
            }
        }

        // API 28+ 的保存流程：交给认证页展示标题 / 用户名 / 分组，用户确认后再落库。
        callback.onSuccess(buildSaveIntentSender(container, parsed, username, password, appLabel))
    }

    /* ============================== 生命周期 ============================== */

    override fun onDestroy() {
        // 服务销毁后所有在途请求都失去意义：取消协程，避免回调打到已释放的 callback 上。
        serviceScope.cancel()
        browserTrustCache.clear()
        super.onDestroy()
    }

    /* ============================== 内部工具 ============================== */

    /**
     * 兜底选择项的副标题：对不可信来源明确写出「这是哪儿」，让用户在点进认证页之前
     * 就意识到「http://」与「某 App 内嵌网页」不是同一个可信站点。
     */
    private fun fallbackSubtitle(
        trust: AutofillMatcher.OriginTrust,
        parsed: ParsedAutofillStructure,
        appLabel: String?,
        sourceHint: String
    ): String = when (trust) {
        AutofillMatcher.OriginTrust.UNTRUSTED_PUBLIC_HTTP ->
            "http://${parsed.webDomain ?: sourceHint}"
        AutofillMatcher.OriginTrust.EMBEDDED_WEBVIEW_IN_APP ->
            "${appLabel ?: parsed.appPackage ?: "应用"} → ${parsed.webDomain ?: ""}"
        else -> sourceHint
    }

    /**
     * 内联建议的来源风险副标题。
     *
     * 键盘上的芯片只有一行位置，因此只写最短结论（「明文 HTTP」/「内嵌网页」），
     * 让用户在点之前就知道这一条来自不可信链路。
     */
    private fun trustWarning(trust: AutofillMatcher.OriginTrust): String = when (trust) {
        AutofillMatcher.OriginTrust.UNTRUSTED_PUBLIC_HTTP -> "明文 HTTP"
        AutofillMatcher.OriginTrust.EMBEDDED_WEBVIEW_IN_APP -> "内嵌网页"
        else -> ""
    }

    /**
     * 键盘内联建议（Inline Suggestions，Android 11+）的槽位适配器。
     *
     * 刻意把 API 版本痕迹擦干净：`buildNext` 只返回 [Parcelable]（API 1 即存在），
     * 本类因此能出现在**未标注** `@RequiresApi` 的 `buildFillResponse` 与各响应分支签名里，
     * `minSdk = 29` 下不会产生任何 `NewApi` Lint 报错 —— API 30 的 `InlinePresentation` /
     * `InlinePresentationSpec` 只出现在 `@RequiresApi(R)` 的私有函数内部。
     *
     * 槽位是**一次性消耗品**：`next()` 成功一次就占一格；构造失败（不支持的输入法样式、
     * OEM 异常）时返回 `null` 且**不**消耗槽位。调用方无需关心分配细节，把它当成
     * 「能拿就拿，拿不到就走传统下拉菜单」即可。
     */
    private class InlineChipBuilder(
        /**
         * 输入法本次允许的最大建议条数（`SUGGESTION_COUNT_UNLIMITED` 已归一为 `Int.MAX_VALUE`）。
         *
         * 响应分支据此决定「是否给兜底按钮预留 1 格」：只有 1 格时把首条候选直接嵌到键盘上
         * 更划算，≥2 格时必须留一格给「更多…」入口。
         */
        val capacity: Int,
        private val buildNext: (
            title: String,
            subtitle: String,
            iconRes: Int,
            pinned: Boolean,
            reserveTrailing: Int,
            contentDescription: String?
        ) -> Parcelable?
    ) {
        /**
         * 申请一个内联槽位。
         *
         * @param reserveTrailing 需要给「后面的兜底按钮」预留的格数；剩余格数不够时直接放弃，
         *        绝不把兜底入口挤掉（用户永远能进认证页手动选）。
         * @param contentDescription 无障碍描述。2FA 芯片必须传脱敏文案
         *        （`"填充 X 验证码"`），绝不能把 6 位实时动态码交给 `AccessibilityService` 读取；
         *        传 `null` 时由契约层回退到「标题, 副标题」。
         * @return 可直接塞进 `Dataset` 的内联建议；输入法不支持 / 槽位耗尽 / 构造失败时为 `null`。
         */
        fun next(
            title: String,
            subtitle: String = "",
            iconRes: Int = R.drawable.ic_shortcut_key,
            pinned: Boolean = false,
            reserveTrailing: Int = 0,
            contentDescription: String? = null
        ): Parcelable? =
            buildNext(title, subtitle, iconRes, pinned, reserveTrailing, contentDescription)
    }

    /** 为本次填充请求构造内联槽位工厂：API 29 恒为 `null`（系统尚无内联建议通道）。 */
    private fun createInlineChipBuilder(request: FillRequest): InlineChipBuilder? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return createInlineChipBuilderApi30(request)
    }

    /**
     * API 30+：从 [FillRequest] 取出输入法给出的内联规格，建立槽位工厂。
     *
     * 只在 Binder 回调线程内同步读一次 `request`，绝不把请求对象带进协程 ——
     * 系统在 `onFillRequest` 返回后即可回收它。
     */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun createInlineChipBuilderApi30(request: FillRequest): InlineChipBuilder? {
        val inlineReq = request.inlineSuggestionsRequest ?: return null
        val specs = inlineReq.inlinePresentationSpecs
        if (specs.isEmpty()) return null
        val maxCount =
            if (inlineReq.maxSuggestionCount == InlineSuggestionsRequest.SUGGESTION_COUNT_UNLIMITED) {
                Int.MAX_VALUE
            } else {
                inlineReq.maxSuggestionCount
            }
        if (maxCount <= 0) return null

        var used = 0
        return InlineChipBuilder(
            capacity = maxCount
        ) { title, subtitle, iconRes, pinned, reserveTrailing, contentDescription ->
            if (used + reserveTrailing >= maxCount) {
                null
            } else {
                // 规格数量可能少于建议条数：多出来的建议复用最后一条规格的尺寸。
                val spec = specs[used.coerceAtMost(specs.lastIndex)]
                val presentation = AutofillContract.buildInlinePresentation(
                    context = this@BoxKeyAutofillService,
                    spec = spec,
                    title = title,
                    subtitle = subtitle,
                    iconRes = iconRes,
                    pinned = pinned,
                    contentDescription = contentDescription
                )
                if (presentation != null) used++
                presentation
            }
        }
    }

    /**
     * 指向认证页的选择 / 解锁入口（`MODE_PICK`），带上全部字段 id 与来源信息。
     *
     * `requestCode` 使用 [AutofillContract] 的固定槽位：配合 `FLAG_CANCEL_CURRENT`，
     * 每个场景在 AMS 里只保留一个句柄，不会随填充次数无限堆积。
     */
    private fun buildPickIntentSender(
        parsed: ParsedAutofillStructure,
        appLabel: String?,
        isOtpMode: Boolean,
        locked: Boolean
    ): IntentSender {
        val requestCode = when {
            locked -> AutofillContract.REQ_PICK_LOCKED
            isOtpMode -> AutofillContract.REQ_PICK_OTP
            else -> AutofillContract.REQ_PICK_ACCOUNT
        }
        return AutofillContract.buildAuthPendingIntent(this, requestCode) {
            putExtra(AutofillContract.EXTRA_MODE, AutofillContract.MODE_PICK)
            parsed.usernameId?.let { putExtra(AutofillContract.EXTRA_USERNAME_ID, it) }
            parsed.passwordId?.let { putExtra(AutofillContract.EXTRA_PASSWORD_ID, it) }
            parsed.otpId?.let { putExtra(AutofillContract.EXTRA_OTP_ID, it) }
            putExtra(AutofillContract.EXTRA_OTP_MODE, isOtpMode)
            parsed.webDomain?.let { putExtra(AutofillContract.EXTRA_WEB_DOMAIN, it) }
            parsed.webScheme?.let { putExtra(AutofillContract.EXTRA_WEB_SCHEME, it) }
            parsed.appPackage?.let { putExtra(AutofillContract.EXTRA_APP_PACKAGE, it) }
            appLabel?.let { putExtra(AutofillContract.EXTRA_APP_LABEL, it) }
        }.intentSender
    }

    /**
     * 指向认证页的保存确认入口（`MODE_SAVE`）。
     *
     * **明文密码绝不进入 `PendingIntent` extras**：extras 会被 parcel 进 system_server
     * 的内存并在句柄存活期间滞留。这里先把草稿放进进程内的 `PendingSaveStore`，
     * Intent 只带一次性随机 token，认证页消费一次即失效（重锁时还会被整表清空）。
     */
    private fun buildSaveIntentSender(
        container: AppContainer,
        parsed: ParsedAutofillStructure,
        username: String,
        password: String,
        appLabel: String?
    ): IntentSender {
        val token = container.pendingSaveStore.put(
            PendingSaveDraft(
                username = username,
                password = password,
                webDomain = parsed.webDomain,
                webScheme = parsed.webScheme,
                appPackage = parsed.appPackage,
                appLabel = appLabel
            )
        )
        return AutofillContract.buildAuthPendingIntent(this, AutofillContract.REQ_SAVE) {
            putExtra(AutofillContract.EXTRA_MODE, AutofillContract.MODE_SAVE)
            putExtra(AutofillContract.EXTRA_SAVE_TOKEN, token)
        }.intentSender
    }

    /**
     * 是否应当完全忽略来自该包名的请求。
     *
     * 三类必须自排除：
     * - 本应用：防止在密盒自己的「编辑账号」页里把输入框当成登录表单；
     * - `android`：系统框架的界面（权限弹窗等）；
     * - `com.android.systemui`：锁屏 / 通知栏 / 快捷设置，这些地方的输入框与登录无关。
     *
     * 拿不到包名时**不**当作忽略：部分 ROM 的 WebView 场景 `activityComponent` 为空，
     * 一律拒绝会让浏览器表单彻底无法填充；是否值得猜由后续域名匹配规则决定。
     */
    private fun isIgnoredPackage(pkg: String?): Boolean {
        val normalized = pkg?.trim()?.lowercase() ?: return false
        if (normalized.isEmpty()) return false
        return normalized == packageName.lowercase() ||
            normalized == "android" ||
            normalized == "com.android.systemui"
    }

    /** 安全读取应用展示名；包名非法 / 已卸载 / 权限异常时返回 `null`。 */
    @Suppress("DEPRECATION") // API 33 起 getApplicationInfo(String, Int) 有 ApplicationInfoFlags 重载，旧式写法仍兼容到 minSdk 29
    private fun loadAppLabel(pkg: String?): String? {
        val target = pkg?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(target, 0)).toString()
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }
}
