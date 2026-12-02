package com.boxkey.vault.autofill

/**
 * 单个 AssistStructure ViewNode 的纯数据快照（由 Android 层提取，解耦便于 JVM 单测）。
 *
 * 这里刻意不引用任何 `android.*` 类型：字段分类逻辑只依赖这些原始值，
 * 因此可以在普通 JVM 单元测试里穷举各种原生 App / WebView 表单形态。
 */
data class AutofillNodeSnapshot(
    val index: Int,
    val autofillHints: List<String> = emptyList(),
    val hint: String? = null,
    val idEntry: String? = null,
    val contentDescription: String? = null,
    val htmlTag: String? = null,
    val htmlInputType: String? = null,
    val htmlName: String? = null,
    val htmlAutocomplete: String? = null,
    val inputType: Int = 0,
    val isFocused: Boolean = false,
    val isEditable: Boolean = false,
    val isVisible: Boolean = true,
    val webDomain: String? = null,
    val webScheme: String? = null,
    val textValue: String? = null
)

/** 输入框在登录/验证码表单中的语义角色。 */
enum class FieldRole { USERNAME, PASSWORD, OTP, IGNORE }

/**
 * 一次表单解析的结果：只暴露节点下标，Android 层再按下标回查 ViewNode 执行填充。
 *
 * [focusedRole] 是焦点节点最终被判定的角色，用于日志与弹窗策略判断；
 * 没有焦点节点时为 [FieldRole.IGNORE]（`onSaveRequest` 场景很常见）。
 */
data class ParsedFormResult(
    val usernameIndex: Int? = null,
    val passwordIndex: Int? = null,
    val otpIndex: Int? = null,
    val focusedRole: FieldRole = FieldRole.IGNORE,
    val webDomain: String? = null,
    val webScheme: String? = null,
    val crossOriginDetected: Boolean = false
) {
    val hasCredentials: Boolean get() = usernameIndex != null || passwordIndex != null
    val hasOtp: Boolean get() = otpIndex != null
    val isEmpty: Boolean get() = !hasCredentials && !hasOtp
}

/**
 * 纯 JDK 的自动填充字段分类引擎。
 *
 * 分类优先级：
 * 1. 显式标准提示（Android `autofillHints` / HTML `autocomplete`）；
 * 2. HTML `type` 与 Android `InputType` 位掩码；
 * 3. `id` / `name` / `hint` / `contentDescription` 关键词启发式。
 *
 * 安全边界：宁可漏判，也不要误判。分类结果只用于决定是否弹出密码填充条，
 * 绝不在此层读取或回传任何密码明文。
 */
object AutofillFieldClassifier {

    // ---------- Android InputType 常量（纯数字字面量，不导入 android.text.InputType） ----------

    const val TYPE_MASK_CLASS = 0x0000000f
    const val TYPE_MASK_VARIATION = 0x00000ff0
    const val TYPE_CLASS_TEXT = 0x00000001
    const val TYPE_CLASS_NUMBER = 0x00000002
    const val TYPE_CLASS_PHONE = 0x00000003
    const val TYPE_TEXT_VARIATION_EMAIL_ADDRESS = 0x00000020
    const val TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS = 0x000000d0
    const val TYPE_TEXT_VARIATION_PASSWORD = 0x00000080
    const val TYPE_TEXT_VARIATION_VISIBLE_PASSWORD = 0x00000090
    const val TYPE_TEXT_VARIATION_WEB_PASSWORD = 0x000000e0
    const val TYPE_NUMBER_VARIATION_PASSWORD = 0x00000010

    /** 这些 HTML input 类型不承载可填写的文本，直接不参与分类。 */
    val NON_TEXT_HTML_TYPES: Set<String> = setOf(
        "hidden", "submit", "button", "checkbox", "radio",
        "file", "image", "reset", "range", "color", "date", "time"
    )

    private val WHITESPACE = Regex("\\s+")

    // 显式 autocomplete 提示里的「非凭据」语义。
    private val EXPLICIT_IGNORE_HINTS = listOf(
        "creditcard", "cc-", "postal", "street", "address", "bday", "organization", "search"
    )

    private val EXPLICIT_PASSWORD_HINTS = listOf(
        "password", "newpassword", "current-password", "new-password"
    )

    private val EXPLICIT_OTP_HINTS = listOf(
        "one-time-code", "smsotpcode", "2faappotpcode", "otp"
    )

    private val EXPLICIT_USERNAME_HINTS = listOf(
        "username", "emailaddress", "email", "phone", "tel"
    )

    // 关键词启发式的黑名单：搜索、评论、验证码、支付、地址等一律不碰。
    private val IGNORE_KEYWORDS = listOf(
        "search", "query", "keyword", "搜索", "查找", "检索",
        "captcha", "图形验证码", "图片验证码", "滑块",
        "comment", "评论", "留言", "reply", "回复",
        "title", "标题", "price", "金额", "amount",
        "coupon", "优惠码", "邀请码", "invite",
        "address", "收货地址", "postcode", "邮编",
        "card_number", "卡号", "cvv", "cvc"
    )

    private val OTP_KEYWORDS = listOf(
        "totp", "2fa", "mfa", "two-factor", "two_factor", "otp", "authenticator",
        "动态码", "动态口令", "两步验证", "双重验证", "身份验证器", "安全码", "验证器"
    )

    private val PASSWORD_KEYWORDS = listOf(
        "password", "passwd", "pwd", "passcode", "密码", "口令"
    )

    private val PASSWORD_EXCLUSION_KEYWORDS = listOf(
        "forgot", "忘记", "reset_link"
    )

    private val USERNAME_KEYWORDS = listOf(
        "username", "user_name", "userid", "user_id", "account", "login",
        "email", "e-mail", "mail", "phone", "mobile", "tel",
        "账号", "帐号", "用户名", "邮箱", "手机号", "电话", "登录名", "工号", "学号"
    )

    private val CAPTCHA_KEYWORDS = listOf(
        "captcha", "图形验证码", "图片验证码", "滑块"
    )

    /**
     * 节点是否是「可参与填充的文本输入框」。
     *
     * 原生节点靠 `isEditable`；WebView 节点常常只给出 `htmlTag = input`，
     * 因此 HTML 侧还要排除 hidden/submit/checkbox 等非文本类型。
     */
    fun isInputEligible(node: AutofillNodeSnapshot): Boolean {
        if (!node.isVisible) return false
        // 显式非文本类型永远不参与分类，即使某些实现把它误标成 editable。
        val htmlType = node.htmlInputType?.trim()?.lowercase()
        if (htmlType != null && htmlType in NON_TEXT_HTML_TYPES) return false
        if (node.isEditable) return true
        val tag = node.htmlTag ?: return false
        return tag.equals("input", ignoreCase = true)
    }

    /** 根据单个节点快照判定字段角色。 */
    fun classifyNode(node: AutofillNodeSnapshot): FieldRole {
        if (!isInputEligible(node)) return FieldRole.IGNORE

        // 第 1 优先级：显式标准提示（Android autofillHints + HTML autocomplete）。
        val explicitTokens = explicitTokens(node)
        if (explicitTokens.isNotEmpty()) {
            if (hasExplicitIgnoreToken(explicitTokens)) return FieldRole.IGNORE
            if (tokensContainAny(explicitTokens, EXPLICIT_PASSWORD_HINTS)) return FieldRole.PASSWORD
            if (tokensContainAny(explicitTokens, EXPLICIT_OTP_HINTS)) return FieldRole.OTP
            if (tokensContainAny(explicitTokens, EXPLICIT_USERNAME_HINTS)) return FieldRole.USERNAME
        }

        val keywords = keywordText(node)
        val htmlType = node.htmlInputType?.trim()?.lowercase()

        // 第 2 优先级：HTML type 与 Android InputType 位掩码。
        // 图形验证码有时也会被标成 password 类型，必须让黑名单把它救回来。
        if (htmlType == "password" || isPasswordInputType(node.inputType)) {
            // 图形验证码有时也会被标成 password 类型，必须直接排除。
            if (containsAny(keywords, CAPTCHA_KEYWORDS)) return FieldRole.IGNORE
            return FieldRole.PASSWORD
        }
        if (htmlType == "search") return FieldRole.IGNORE
        if (htmlType == "email" || isEmailInputType(node.inputType)) return FieldRole.USERNAME

        // 第 3 优先级：关键词启发式，黑名单永远先判。
        if (containsIgnoreKeyword(keywords)) return FieldRole.IGNORE
        if (containsAny(keywords, OTP_KEYWORDS)) return FieldRole.OTP
        if (containsAny(keywords, PASSWORD_KEYWORDS) &&
            !containsAny(keywords, PASSWORD_EXCLUSION_KEYWORDS)
        ) {
            return FieldRole.PASSWORD
        }
        if (containsAny(keywords, USERNAME_KEYWORDS)) return FieldRole.USERNAME

        return FieldRole.IGNORE
    }

    /**
     * 解析整棵节点列表。
     *
     * 关键防误触：如果页面有焦点节点，而它既不是用户名字段，也不是紧邻密码框
     * 上方被结构回退选中的输入框，则返回空结果 —— 用户可能只是点了搜索框或
     * 评论框，此时弹密码填充条会非常打扰。
     *
     * 返回的 `*Index` 取自 [AutofillNodeSnapshot.index]（由 Android 层在遍历时
     * 写入，可能不等于节点在列表中的位置），方便上层直接回查原始 ViewNode。
     *
     * 安全约束：用户名与密码若分别落在不同域名（跨域 iframe 钓鱼），
     * 绝不允许二者同时出现在结果里，只会保留与用户当前操作相关的那一个。
     */
    fun parse(nodes: List<AutofillNodeSnapshot>): ParsedFormResult {
        // 整棵树的兜底来源：仅当所有选中字段都没有自己的域名时才会用到。
        val fallbackOrigin = extractWebOrigin(nodes)
        if (nodes.isEmpty()) return ParsedFormResult()

        val roles = nodes.map { classifyNode(it) }
        val focusIndex = nodes.indices.lastOrNull { nodes[it].isFocused }

        val passwordCandidates = roles.indices.filter { roles[it] == FieldRole.PASSWORD }
        val usernameCandidates = roles.indices.filter { roles[it] == FieldRole.USERNAME }
        val otpCandidates = roles.indices.filter { roles[it] == FieldRole.OTP }

        // 密码框：焦点优先，否则第一个。
        var passwordIndex = if (focusIndex != null && roles[focusIndex] == FieldRole.PASSWORD) {
            focusIndex
        } else {
            passwordCandidates.firstOrNull()
        }

        // 用户名：焦点优先；否则取密码框之前最近的；都在后面则取第一个。
        val beforePassword = passwordIndex ?: -1
        var usernameIndex: Int? = if (usernameCandidates.isEmpty()) {
            null
        } else if (focusIndex != null && roles[focusIndex] == FieldRole.USERNAME) {
            focusIndex
        } else if (passwordIndex != null) {
            usernameCandidates.lastOrNull { it < beforePassword } ?: usernameCandidates.first()
        } else {
            usernameCandidates.first()
        }

        // 结构邻近回退：适配既没有 hint 也没有 id 的极简原生登录页。
        // 只接受紧邻密码框、可输入、未命中黑名单且不是 OTP/密码的文本框。
        if (usernameIndex == null) {
            val anchor = passwordIndex
            if (anchor != null) {
                for (i in anchor - 1 downTo 0) {
                    if (!isStructuralUsernameCandidate(nodes[i], roles[i])) continue
                    usernameIndex = i
                    break
                }
            }
        }

        // 跨域 iframe 一致性校验：用户名与密码分属不同站点时，
        // 只保留用户当前真正在操作的那一个字段，绝不把两者的值混填/混存。
        var crossOriginDetected = false
        val userDomain = usernameIndex?.let { normalizeDomain(nodes[it].webDomain) }
        val passDomain = passwordIndex?.let { normalizeDomain(nodes[it].webDomain) }
        if (userDomain != null && passDomain != null && userDomain != passDomain) {
            crossOriginDetected = true
            if (focusIndex == usernameIndex) {
                // 用户在跨域 iframe 里输入用户名：丢弃另一个域名的密码框。
                passwordIndex = null
            } else {
                // 焦点在密码框、其他框或无焦点保存：丢弃跨域的用户名框。
                usernameIndex = null
            }
        }

        // 验证码：焦点优先，否则第一个。
        val otpIndex = if (focusIndex != null && roles[focusIndex] == FieldRole.OTP) {
            focusIndex
        } else {
            otpCandidates.firstOrNull()
        }

        val focusedRole = when {
            focusIndex == null -> FieldRole.IGNORE
            focusIndex == otpIndex -> FieldRole.OTP
            focusIndex == passwordIndex -> FieldRole.PASSWORD
            focusIndex == usernameIndex -> FieldRole.USERNAME
            else -> FieldRole.IGNORE
        }

        // 有焦点却落不到任何可填字段：不打扰用户，保留来源域名供日志使用。
        if (focusIndex != null && focusedRole == FieldRole.IGNORE) {
            val origin = extractOriginFrom(nodes[focusIndex]) ?: fallbackOrigin
            return ParsedFormResult(
                focusedRole = focusedRole,
                webDomain = origin.first,
                webScheme = origin.second,
                crossOriginDetected = crossOriginDetected
            )
        }

        // 目标字段优先的精确域名：避免页面前部无关 iframe / 节点把 webDomain 张冠李戴。
        val originIndexes = ArrayList<Int>(5)
        if (focusIndex != null && focusedRole != FieldRole.IGNORE) originIndexes.add(focusIndex)
        if (focusedRole == FieldRole.OTP) otpIndex?.let { originIndexes.add(it) }
        passwordIndex?.let { originIndexes.add(it) }
        usernameIndex?.let { originIndexes.add(it) }
        otpIndex?.let { originIndexes.add(it) }

        var selectedOrigin: Pair<String, String?>? = null
        for (index in originIndexes) {
            selectedOrigin = extractOriginFrom(nodes[index])
            if (selectedOrigin != null) break
        }

        val webDomain = selectedOrigin?.first ?: fallbackOrigin.first
        val webScheme = selectedOrigin?.second ?: fallbackOrigin.second

        return ParsedFormResult(
            usernameIndex = usernameIndex?.let { nodes[it].index },
            passwordIndex = passwordIndex?.let { nodes[it].index },
            otpIndex = otpIndex?.let { nodes[it].index },
            focusedRole = focusedRole,
            webDomain = webDomain,
            webScheme = webScheme,
            crossOriginDetected = crossOriginDetected
        )
    }

    /** 判断 InputType 是否属于密码变体（文本密码 / 可见密码 / Web 密码 / 数字密码）。 */
    fun isPasswordInputType(inputType: Int): Boolean {
        val inputClass = inputType and TYPE_MASK_CLASS
        val variation = inputType and TYPE_MASK_VARIATION
        val textPassword = variation == TYPE_TEXT_VARIATION_PASSWORD ||
            variation == TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == TYPE_TEXT_VARIATION_WEB_PASSWORD
        return when (inputClass) {
            TYPE_CLASS_TEXT -> textPassword
            TYPE_CLASS_NUMBER -> variation == TYPE_NUMBER_VARIATION_PASSWORD
            // 兼容只传 variation 常量的调用方（Android 真实值总是带 class 位）。
            0 -> textPassword || variation == TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    /** 判断 InputType 是否属于邮箱变体（普通邮箱 / Web 邮箱）。 */
    fun isEmailInputType(inputType: Int): Boolean {
        val inputClass = inputType and TYPE_MASK_CLASS
        val variation = inputType and TYPE_MASK_VARIATION
        val emailVariation = variation == TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
        return when (inputClass) {
            TYPE_CLASS_TEXT, 0 -> emailVariation
            else -> false
        }
    }

    /** 提取首个非空 webDomain，并带上同一节点的 webScheme（均转小写 + trim）。 */
    private fun extractWebOrigin(nodes: List<AutofillNodeSnapshot>): Pair<String?, String?> {
        for (node in nodes) {
            val domain = node.webDomain?.trim()?.lowercase()
            if (domain.isNullOrEmpty()) continue
            val scheme = node.webScheme?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            return domain to scheme
        }
        return null to null
    }

    /** 归一化域名：trim + 小写，空白视为缺失（比较时大小写不应造成「跨域」误判）。 */
    private fun normalizeDomain(domain: String?): String? =
        domain?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    /**
     * 取**单个节点自身**的 `(webDomain, webScheme)`；域名缺失时返回 `null`。
     *
     * 与 [extractWebOrigin] 的区别：这里不会越过节点去拿别人的域名，
     * 从而保证域名始终与即将被填充的字段来自同一个 frame。
     */
    private fun extractOriginFrom(node: AutofillNodeSnapshot): Pair<String, String?>? {
        val domain = normalizeDomain(node.webDomain) ?: return null
        val scheme = node.webScheme?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        return domain to scheme
    }

    /** 合并 autofillHints 与按空格拆词的 htmlAutocomplete，统一小写。 */
    private fun explicitTokens(node: AutofillNodeSnapshot): List<String> {
        val fromHints = node.autofillHints.flatMap { it.split(WHITESPACE) }
        val fromAutocomplete = node.htmlAutocomplete?.split(WHITESPACE).orEmpty()
        return (fromHints + fromAutocomplete)
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
    }

    /** id / name / hint / contentDescription 拼合后的小写关键词串。 */
    private fun keywordText(node: AutofillNodeSnapshot): String =
        listOfNotNull(node.idEntry, node.htmlName, node.hint, node.contentDescription)
            .joinToString(" ")
            .lowercase()

    /** 结构回退候选：可输入、非 OTP/密码，且不命中原生或显式黑名单。 */
    private fun isStructuralUsernameCandidate(node: AutofillNodeSnapshot, role: FieldRole): Boolean {
        if (role == FieldRole.OTP || role == FieldRole.PASSWORD) return false
        if (!isInputEligible(node)) return false
        if (node.htmlInputType?.trim()?.lowercase() == "search") return false
        if (containsIgnoreKeyword(keywordText(node))) return false
        return !hasExplicitIgnoreToken(explicitTokens(node))
    }

    private fun containsAny(text: String, keywords: List<String>): Boolean =
        keywords.any { text.contains(it) }

    /**
     * 显式提示里的「非凭据」语义。
     *
     * 注意 `emailAddress` 也包含 `address` 子串，但它是邮箱而不是收货地址；
     * 若不做这个消歧，Android 标准的邮箱自动填充提示会被误杀。
     */
    private fun hasExplicitIgnoreToken(tokens: List<String>): Boolean {
        // 用拼合文本判断邮箱语境，兼容 autocomplete="email address" 这类非标准写法。
        val joined = tokens.joinToString(" ")
        return tokens.any { token ->
            EXPLICIT_IGNORE_HINTS.any { keyword ->
                token.contains(keyword) && !isEmailAddressPhrase(keyword, joined)
            }
        }
    }

    /** 关键词黑名单；同样把「email address / 邮箱地址」与收货地址区分开。 */
    private fun containsIgnoreKeyword(text: String): Boolean =
        IGNORE_KEYWORDS.any { keyword ->
            text.contains(keyword) && !isEmailAddressPhrase(keyword, text)
        }

    private fun isEmailAddressPhrase(keyword: String, text: String): Boolean =
        keyword == "address" &&
            (text.contains("email") || text.contains("e-mail") || text.contains("邮箱"))

    private fun tokensContainAny(tokens: List<String>, keywords: List<String>): Boolean =
        tokens.any { token -> keywords.any { token.contains(it) } }
}
