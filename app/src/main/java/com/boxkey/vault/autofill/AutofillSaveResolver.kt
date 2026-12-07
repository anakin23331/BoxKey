package com.boxkey.vault.autofill

/**
 * 单个 `FillContext` 的保存期快照（纯 JDK，运行时 `ID = AutofillId`，单测里 `ID = String`）。
 *
 * [fieldTextsById] 是本次提交快照里**所有非空字段值**的合并来源；
 * [usernameId] / [passwordId] 来自分类器的结构化推断，可能因为虚拟 `AutofillId`
 * 跨快照漂移而不可靠，因此必须与 `clientState` 的固定绑定交叉校验。
 */
data class SaveContextSnapshot<ID>(
    val appPackage: String? = null,
    val webDomain: String? = null,
    val webScheme: String? = null,
    val usernameId: ID? = null,
    val passwordId: ID? = null,
    val usernameText: String? = null,
    val passwordText: String? = null,
    val passwordFromStrongSignal: Boolean = false,
    val crossOriginDetected: Boolean = false,
    val fieldTextsById: Map<ID, String> = emptyMap()
)

/** `FillResponse#clientState` 中携带的字段绑定（只含 id 与站点信息，**绝无明文**）。 */
data class ClientStateIds<ID>(
    val usernameId: ID? = null,
    val passwordId: ID? = null,
    val webDomain: String? = null,
    val webScheme: String? = null,
    /** 填充时密码框是否来自强密码信号（`type=password` / 掩码 inputType / 显式 hint）。 */
    val passwordFromStrongSignal: Boolean = false
)

/** 保存链路最终确认的草稿（可直接交给 `PendingSaveStore`）。 */
data class ResolvedSaveDraft(
    val username: String,
    val password: String,
    val appPackage: String?,
    val webDomain: String?,
    val webScheme: String?,
    val crossOriginDetected: Boolean
)

/**
 * 保存期「草稿解析 + 防错位校验」纯逻辑（**不依赖任何 `android.*`**，可纯 JVM 单测）。
 *
 * ## 要解决的 Bug 1
 *
 * Via 浏览器（WebView）提交表单后，密码框常被站点立刻清空，而邮箱框仍带值；
 * 分类器若把邮箱框错吸成「弱密码候选」，服务就会把**邮箱当密码**保存。
 * 更糟的是虚拟 `AutofillId` 在多次 `FillContext` 间可能漂移，让「按 id 取值」直接取错。
 *
 * 因此本类按两条通道取值，并叠加不变量门禁：
 * 1. **通道 1（优先）**：严格按 `clientState` 里锁定的 `usernameId` / `passwordId` 取值；
 * 2. **通道 2（兜底）**：多 `FillContext` 启发式合并，优先强密码信号。
 *
 * 核心不变量：`passwordId` 绝不能等于 `clientState.usernameId`；
 * 密码为空 / 纯掩码点 / 与用户名相同 / 无用户名且密码像邮箱（非强信号）时一律放弃保存。
 */
object AutofillSaveResolver {

    /** 各种 WebView / ROM 给出的掩码占位字符。 */
    private val MASK_CHARS: Set<Char> =
        setOf('•', '●', '▪', '·', '*', '\u2022', '\u25CF', '\u25AA', '\u00B7')

    /** 简单但严谨的邮箱格式：本地部分非空、单 `@`、域名带至少 2 字符后缀。 */
    private val EMAIL_REGEX = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$")

    /** 文本 trim 后是否非空且**全部**由掩码字符组成。 */
    fun isMaskedPlaceholder(text: String?): Boolean {
        val trimmed = text?.trim().orEmpty()
        return trimmed.isNotEmpty() && trimmed.all { it in MASK_CHARS }
    }

    /** 是否像一个邮箱地址（用于「无用户名 + 弱信号密码」的拒绝保存门禁）。 */
    fun looksLikeEmail(text: String): Boolean = EMAIL_REGEX.matches(text.trim())

    /**
     * 解析本次提交的保存草稿。
     *
     * @param contexts 按时间顺序排列的全部 `FillContext` 快照（旧 → 新）。
     * @param clientState 填充时写进 `FillResponse#clientState` 的固定字段绑定。
     * @return 通过全部安全门禁的草稿；任何可疑情况返回 `null`（调用方应静默放弃保存）。
     */
    fun <ID> resolve(
        contexts: List<SaveContextSnapshot<ID>>,
        clientState: ClientStateIds<ID>? = null
    ): ResolvedSaveDraft? {
        if (contexts.isEmpty()) return null

        // 任一上下文检测到跨域，就 fail-closed 地把标记一路保留到上层（由上层拦截保存）。
        val crossOriginDetected = contexts.any { it.crossOriginDetected }

        // 按时间顺序合并字段值：仅用非空白 / 非纯掩码的新值覆盖旧值。
        // **绝不 trim**：用户密码可能合法包含首尾空格，存进来的必须是原始字符。
        val mergedTexts = LinkedHashMap<ID, String>()
        for (ctx in contexts) {
            for ((id, raw) in ctx.fieldTextsById) {
                if (raw.isBlank()) continue
                if (isMaskedPlaceholder(raw)) continue
                mergedTexts[id] = raw
            }
        }

        val pinnedUserId = clientState?.usernameId
        val pinnedPassId = clientState?.passwordId

        // ---------- 通道 1：严格按 clientState 绑定取值 ----------
        // 用户名可以 trim（邮箱/手机号的首尾空格没有语义）；密码必须保留原始字符。
        val pinnedUser = pinnedUserId?.let { mergedTexts[it] }?.trim().orEmpty()
        val pinnedPass = pinnedPassId
            ?.takeIf { it != pinnedUserId }
            ?.let { mergedTexts[it] }
            ?.takeIf { it.isNotBlank() && !isMaskedPlaceholder(it) }

        // 核心防串位不变量：clientState 锁定的 passwordId 若为空/纯掩码，
        // 只有在存在「其他强密码信号 + 非空密码值」时才允许保存，否则直接放弃。
        if (pinnedPassId != null && pinnedPass == null) {
            val strongElsewhere = contexts.any { ctx ->
                val otherPassId = ctx.passwordId ?: return@any false
                if (!ctx.passwordFromStrongSignal) return@any false
                if (otherPassId == pinnedUserId) return@any false
                // 通道 1 兼容性：结构化 key 可能缺失/漂移，优先用分类器给出的 passwordText。
                val value = ctx.passwordText?.takeIf { it.isNotBlank() }
                    ?: ctx.fieldTextsById[otherPassId]
                !value.isNullOrBlank() && !isMaskedPlaceholder(value)
            }
            if (!strongElsewhere) return null
        }

        var username = pinnedUser
        var password = pinnedPass.orEmpty()
        // 密码是否来自「强密码信号」：决定「无用户名 + 密码像邮箱」能否放行。
        // clientState 里记录的强信号标记优先 —— 即使提交快照已降级（密码框被站点换成
        // 纯文本 / 结构丢失），填充时锁定的证据仍然有效。
        val strongFromClientState = clientState?.passwordFromStrongSignal == true
        val strongFromContexts = contexts.any { ctx ->
            ctx.passwordFromStrongSignal && ctx.passwordId == pinnedPassId
        }
        var resolvedPasswordStrong = pinnedPass != null && (strongFromClientState || strongFromContexts)

        // ---------- 通道 2：多 Context 启发式合并兜底 ----------
        if (username.isEmpty() || password.isEmpty()) {
            var heuristicUser = ""
            var strongPass: String? = null
            var weakPass: String? = null
            for (ctx in contexts) {
                // 防密码反串进用户名：分类器把密码框误当用户名时，绝不采信它的 usernameText。
                val userText = ctx.usernameText?.trim()?.takeIf { it.isNotEmpty() }
                if (userText != null && !(ctx.usernameId != null && ctx.usernameId == pinnedPassId)) {
                    heuristicUser = userText
                }
                // 强密码信号优先；同一档次内后出现的（更新的）覆盖先出现的。
                val candidate = ctx.passwordText
                    ?.takeIf { it.isNotBlank() && !isMaskedPlaceholder(it) }
                    ?.takeIf { ctx.passwordId != pinnedUserId }
                    ?: continue
                if (ctx.passwordFromStrongSignal) {
                    strongPass = candidate
                } else {
                    weakPass = candidate
                }
            }
            if (username.isEmpty()) username = heuristicUser
            if (password.isEmpty()) {
                val chosenStrong = strongPass
                if (chosenStrong != null) {
                    password = chosenStrong
                    resolvedPasswordStrong = true
                } else if (weakPass != null) {
                    password = weakPass.orEmpty()
                    resolvedPasswordStrong = false
                }
            }
        }

        // ---------- 最终防损坏门禁 ----------
        if (password.isBlank() || isMaskedPlaceholder(password)) return null
        if (username.isNotBlank() && password == username) return null
        if (username.isBlank() && looksLikeEmail(password) && !resolvedPasswordStrong) return null

        // 元数据汇总：取最新非空值，域名/协议兜底用 clientState。
        val appPackage = contexts.lastOrNull { !it.appPackage.isNullOrBlank() }?.appPackage
        val webDomain = contexts.lastOrNull { !it.webDomain.isNullOrBlank() }?.webDomain
            ?: clientState?.webDomain
        val webScheme = contexts.lastOrNull { !it.webScheme.isNullOrBlank() }?.webScheme
            ?: clientState?.webScheme

        return ResolvedSaveDraft(
            username = username.trim(),
            // 密码原样保留：首尾空格是密码的一部分，trim 会导致用户下次无法登录。
            password = password,
            appPackage = appPackage?.trim()?.takeIf { it.isNotEmpty() },
            webDomain = webDomain?.trim()?.takeIf { it.isNotEmpty() },
            webScheme = webScheme?.trim()?.takeIf { it.isNotEmpty() },
            crossOriginDetected = crossOriginDetected
        )
    }
}

/**
 * 输入期防打断策略（纯 JDK，可 JVM 单测）。
 *
 * ## 要解决的 Bug 2
 *
 * Via 走兼容桥（`CompatibilityBridge`）时，用户每敲一个字都会触发一次
 * `TYPE_VIEW_TEXT_CHANGED` → 新 `onFillRequest`。若每次都重建下拉与内联建议，
 * 会抢焦点、打断输入法、甚至吞掉第一个字符。
 *
 * 因此：**非手动请求 + 焦点在用户名/验证码框 + 已有非空输入 +（多 Context 或兼容模式）**
 * 时抑制交互式建议。手动长按（`FLAG_MANUAL_REQUEST`）永远不抑制 —— 那是用户的明确意图。
 */
object AutofillFillPolicy {

    /**
     * 判断本次 `onFillRequest` 是否处于「用户正在输入框内连续打字」场景，
     * 需要抑制重新弹出/重建下拉与内联建议（防止吞首字、抢焦点、打断输入法）。
     */
    fun shouldSuppressInteractiveSuggestions(
        isManualRequest: Boolean,
        isCompatModeRequest: Boolean,
        fillContextCount: Int,
        focusedRole: FieldRole,
        focusedText: String?
    ): Boolean {
        if (isManualRequest) return false
        val text = focusedText?.trim().orEmpty()
        if (text.isEmpty()) return false
        if (focusedRole != FieldRole.USERNAME && focusedRole != FieldRole.OTP) return false
        return fillContextCount > 1 || isCompatModeRequest
    }
}
