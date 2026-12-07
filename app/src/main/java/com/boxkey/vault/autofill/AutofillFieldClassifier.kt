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
 * 没有焦点节点时为 [FieldRole.IGNORE]。
 *
 * [focusedIndex] / [passwordFromStrongSignal] 是波次 Via 双 Bug 修复新增的证据字段：
 * 前者用于判断「用户是否正在该框内输入」，后者用于保存链路区分强/弱密码信号。
 */
data class ParsedFormResult(
    val usernameIndex: Int? = null,
    val passwordIndex: Int? = null,
    val otpIndex: Int? = null,
    val focusedRole: FieldRole = FieldRole.IGNORE,
    val webDomain: String? = null,
    val webScheme: String? = null,
    val crossOriginDetected: Boolean = false,
    /**
     * [passwordIndex] 对应的节点是否来自**强密码信号**：
     * 显式 password hint、`htmlInputType == "password"`、或掩码密码 `inputType`。
     *
     * 刻意不包含 `VISIBLE_PASSWORD` 与纯关键词命中：WebView/ROM 常把邮箱框标成
     * `VISIBLE_PASSWORD`（关闭拼写检查），若把它当作强信号，就会在保存链路里
     * 把邮箱当成密码保存（Bug 1 的根因之一）。
     */
    val passwordFromStrongSignal: Boolean = false,
    /** 当前焦点节点的 [AutofillNodeSnapshot.index]（无焦点为 `null`）。 */
    val focusedIndex: Int? = null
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

    /** 掩码占位字符（与 [AutofillSaveResolver.isMaskedPlaceholder] 保持一致）。 */
    private val MASK_CHARS: Set<Char> =
        setOf('•', '●', '▪', '·', '*', '\u2022', '\u25CF', '\u25AA', '\u00B7')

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
        "forgot", "忘记", "reset_link", "找回"
    )

    private val USERNAME_KEYWORDS = listOf(
        "username", "user_name", "userid", "user_id", "account", "login",
        "email", "e-mail", "mail", "phone", "mobile", "tel",
        "账号", "帐号", "用户名", "邮箱", "手机号", "电话", "登录名", "工号", "学号"
    )

    private val CAPTCHA_KEYWORDS = listOf(
        "captcha", "图形验证码", "图片验证码", "滑块"
    )

    /** 显式并列分隔符：只有出现这些符号才说明标签把「账号 / 密码」两个字段并列在一行。 */
    private val MERGED_LABEL_SEPARATORS = listOf('/', '、', ',', '，')

    /** 整词写法的模糊合并标签（必须整串出现，且不得带单框输入前缀）。 */
    private val MERGED_LABEL_PHRASES = listOf("账号密码", "帐号密码")

    /** 单框输入前缀：出现即说明这是「请输入…密码」这类真实单字段标签，绝不能当合并标签。 */
    private val SINGLE_FIELD_INPUT_PREFIXES = listOf(
        "输入", "填写", "enter", "type", "input"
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
        //
        // 顺序至关重要（Bug 1）：
        // - 显式 `type=password` 先判，图形验证码仍由黑名单救回；
        // - `type=email` 必须在 `isPasswordInputType` **之前**：WebView / 部分 ROM 会给
        //   `<input type="email">` 设置 `VISIBLE_PASSWORD`（关闭拼写检查），
        //   若先看 inputType 就会把邮箱框误判成密码框。
        // - `VISIBLE_PASSWORD` 只是「可见的密码变体」，同时也是邮箱框的常见伪装，
        //   因此只在「有用户名关键词且没有密码关键词（或命中密码排除词）」时降级为用户名。
        if (htmlType == "password") {
            if (containsAny(keywords, CAPTCHA_KEYWORDS)) return FieldRole.IGNORE
            return FieldRole.PASSWORD
        }
        if (htmlType == "search") return FieldRole.IGNORE
        if (htmlType == "email") return FieldRole.USERNAME
        if (isPasswordInputType(node.inputType)) {
            if (containsAny(keywords, CAPTCHA_KEYWORDS)) return FieldRole.IGNORE
            if (isVisiblePasswordInputType(node.inputType) &&
                containsAny(keywords, USERNAME_KEYWORDS) &&
                (!containsAny(keywords, PASSWORD_KEYWORDS) ||
                    containsAny(keywords, PASSWORD_EXCLUSION_KEYWORDS))
            ) {
                return FieldRole.USERNAME
            }
            return FieldRole.PASSWORD
        }
        if (isEmailInputType(node.inputType)) return FieldRole.USERNAME

        // 第 3 优先级：关键词启发式，黑名单永远先判。
        if (containsIgnoreKeyword(keywords)) return FieldRole.IGNORE
        if (containsAny(keywords, OTP_KEYWORDS)) return FieldRole.OTP
        val hasPasswordKeyword = containsAny(keywords, PASSWORD_KEYWORDS) &&
            !containsAny(keywords, PASSWORD_EXCLUSION_KEYWORDS)
        val hasUsernameKeyword = containsAny(keywords, USERNAME_KEYWORDS)
        // 模糊合并标签（"邮箱/密码"、"账号/密码"、"账号密码"）：无法确定用户要填哪个，
        // 直接判 IGNORE，绝不把邮箱框吞成密码框。
        //
        // 但必须**精准**：`"请输入邮箱密码"`、`id="login_password"`、`name="account_pwd"`
        // 这类真实密码框同时含用户名与密码关键词，若一律 IGNORE 就会误杀密码框。
        // 只有出现显式并列分隔符（`/` `、` `,` `，`）或整词合并短语时才判定为合并标签。
        if (hasPasswordKeyword && hasUsernameKeyword) {
            return if (isAmbiguousMergedLabel(node)) FieldRole.IGNORE else FieldRole.PASSWORD
        }
        if (hasPasswordKeyword) return FieldRole.PASSWORD
        if (hasUsernameKeyword) return FieldRole.USERNAME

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
    fun parse(
        nodes: List<AutofillNodeSnapshot>,
        requireFocus: Boolean = true
    ): ParsedFormResult {
        // 整棵树的兜底来源：仅当所有选中字段都没有自己的域名时才会用到。
        val fallbackOrigin = extractWebOrigin(nodes)
        if (nodes.isEmpty()) return ParsedFormResult()

        val roles = nodes.map { classifyNode(it) }
        val focusIndex = nodes.indices.lastOrNull { nodes[it].isFocused }

        val passwordCandidates = roles.indices.filter { roles[it] == FieldRole.PASSWORD }
        val usernameCandidates = roles.indices.filter { roles[it] == FieldRole.USERNAME }
        val otpCandidates = roles.indices.filter { roles[it] == FieldRole.OTP }

        // 密码框：焦点优先（仅填充场景），否则按密码信号强度分级选择。
        // 绝不再盲目取第一个候选 —— Via/WebView 常把邮箱框排前面，直接取第一个
        // 会把邮箱当密码（Bug 1）。
        var passwordIndex: Int? =
            if (requireFocus && focusIndex != null && roles[focusIndex] == FieldRole.PASSWORD) {
                focusIndex
            } else {
                selectPasswordCandidate(nodes, passwordCandidates, requireFocus)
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
                // 只有已选中的密码框具备强密码信号时，才启用「弱可见密码变体当用户名」的放宽，
                // 否则会把真正的密码框错认成用户名。
                val anchorStrong = passwordConfidence(nodes[anchor]) >= 3
                for (i in anchor - 1 downTo 0) {
                    // 仅因 VISIBLE_PASSWORD 被标成密码、没有强密码信号也没有密码关键词的节点，
                    // 在强密码框上方时按结构用户名候选处理（Via/WebView 邮箱框形态）。
                    val weakVisiblePassword = anchorStrong &&
                        roles[i] == FieldRole.PASSWORD &&
                        passwordConfidence(nodes[i]) == 2 &&
                        !containsAny(keywordText(nodes[i]), PASSWORD_KEYWORDS)
                    if (weakVisiblePassword) {
                        if (!isInputEligible(nodes[i])) continue
                    } else if (!isStructuralUsernameCandidate(nodes[i], roles[i])) {
                        continue
                    }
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
        // 保存场景（requireFocus = false）不做这个门禁：提交时焦点常在「登录」按钮上，
        // 若照样返回空结果就会永远抓不到刚填完的字段。
        if (requireFocus && focusIndex != null && focusedRole == FieldRole.IGNORE) {
            val origin = extractOriginFrom(nodes[focusIndex]) ?: fallbackOrigin
            return ParsedFormResult(
                focusedRole = focusedRole,
                webDomain = origin.first,
                webScheme = origin.second,
                crossOriginDetected = crossOriginDetected,
                focusedIndex = focusIndex?.let { nodes[it].index }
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

        val strongPassword = passwordIndex
            ?.let { nodes[it] }
            ?.let { passwordConfidence(it) >= 3 }
            ?: false

        return ParsedFormResult(
            usernameIndex = usernameIndex?.let { nodes[it].index },
            passwordIndex = passwordIndex?.let { nodes[it].index },
            otpIndex = otpIndex?.let { nodes[it].index },
            focusedRole = focusedRole,
            webDomain = webDomain,
            webScheme = webScheme,
            crossOriginDetected = crossOriginDetected,
            passwordFromStrongSignal = strongPassword,
            focusedIndex = focusIndex?.let { nodes[it].index }
        )
    }

    /**
     * 密码候选的置信度分级（纯函数，供分级排序与保存链路判定强弱信号）：
     * - `3`：强密码信号（显式 password hint / `type=password` / 掩码密码 inputType）；
     * - `2`：仅 `VISIBLE_PASSWORD` 可见密码变体；
     * - `1`：仅关键词命中。
     */
    fun passwordConfidence(node: AutofillNodeSnapshot): Int {
        val explicit = explicitTokens(node)
        val htmlType = node.htmlInputType?.trim()?.lowercase()
        if (tokensContainAny(explicit, EXPLICIT_PASSWORD_HINTS)) return 3
        if (htmlType == "password") return 3
        if (isMaskedPasswordInputType(node.inputType)) return 3
        if (isVisiblePasswordInputType(node.inputType)) return 2
        return 1
    }

    /**
     * 在密码候选中选最高置信度的一个。
     *
     * 同分时（且保存场景 `requireFocus = false`）优先选**真有值**的节点：
     * 提交后被站点清空的密码框不应盖过仍带着用户输入的候选。
     * 仍同分则取靠前的，保证结果确定性。
     */
    private fun selectPasswordCandidate(
        nodes: List<AutofillNodeSnapshot>,
        candidates: List<Int>,
        requireFocus: Boolean
    ): Int? {
        if (candidates.isEmpty()) return null
        val bestConfidence = candidates.maxOf { passwordConfidence(nodes[it]) }
        val top = candidates.filter { passwordConfidence(nodes[it]) == bestConfidence }
        if (top.size <= 1) return top.firstOrNull()

        if (!requireFocus) {
            val withValue = top.filter {
                val text: String? = nodes[it].textValue?.trim()
                text != null && text.isNotEmpty() && !isMaskOnly(text)
            }
            if (withValue.isNotEmpty()) return withValue.first()
        }
        return top.first()
    }

    /**
     * 是否**仅**为 `VISIBLE_PASSWORD` 可见密码变体。
     *
     * 与 [isPasswordInputType] 不同：`WEB_PASSWORD` / 普通 `PASSWORD` / 数字密码都不算。
     * WebView / ROM 给邮箱框设 `VISIBLE_PASSWORD` 关闭拼写检查是常见行为，
     * 因此这个变体只能算弱信号。
     */
    fun isVisiblePasswordInputType(inputType: Int): Boolean {
        val inputClass = inputType and TYPE_MASK_CLASS
        val variation = inputType and TYPE_MASK_VARIATION
        if (variation != TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) return false
        return inputClass == TYPE_CLASS_TEXT || inputClass == 0
    }

    /**
     * 是否为**掩码密码**变体（普通密码 / Web 密码 / 数字密码）。
     *
     * 刻意排除 `VISIBLE_PASSWORD`：那个变体同时被邮箱框复用，不是强密码证据。
     */
    fun isMaskedPasswordInputType(inputType: Int): Boolean {
        val inputClass = inputType and TYPE_MASK_CLASS
        val variation = inputType and TYPE_MASK_VARIATION
        val textPassword = variation == TYPE_TEXT_VARIATION_PASSWORD ||
            variation == TYPE_TEXT_VARIATION_WEB_PASSWORD
        return when (inputClass) {
            TYPE_CLASS_TEXT -> textPassword
            TYPE_CLASS_NUMBER -> variation == TYPE_NUMBER_VARIATION_PASSWORD
            // 兼容只传 variation 常量的调用方。
            0 -> textPassword || variation == TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    /** 文本是否只由掩码点/星号组成（无实际内容，不能当作已填的密码）。 */
    private fun isMaskOnly(text: String): Boolean =
        text.isNotEmpty() && text.all { it in MASK_CHARS }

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

    /**
     * 是否是「账号 / 密码」并列的**模糊合并标签**（无法确定这是哪一个输入框）。
     *
     * 只在 `hint` / `contentDescription`（用户可见标签）里找证据：
     * - 显式并列分隔符：`"邮箱/密码"`、`"账号、密码"`、`"账号,密码"`、`"账号，密码"`；
     * - 整词合并短语：`"账号密码"` / `"帐号密码"`，且不带 `"输入"` / `"填写"` / `"enter"`
     *   这类单框输入前缀（`"请输入账号密码"` 是真实密码框的标签，不能误杀）。
     *
     * `id` / `name`（如 `login_password` / `account_pwd`）从不参与判断：它们是英文标识符，
     * 同时出现 `login` 与 `password` 恰恰是真实密码框最常见的命名。
     */
    private fun isAmbiguousMergedLabel(node: AutofillNodeSnapshot): Boolean {
        val labelTexts = listOfNotNull(node.hint, node.contentDescription)
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        if (labelTexts.isEmpty()) return false
        if (labelTexts.any { text -> MERGED_LABEL_SEPARATORS.any { text.contains(it) } }) {
            return true
        }
        return labelTexts.any { text ->
            MERGED_LABEL_PHRASES.any { text.contains(it) } &&
                SINGLE_FIELD_INPUT_PREFIXES.none { text.contains(it) }
        }
    }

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
