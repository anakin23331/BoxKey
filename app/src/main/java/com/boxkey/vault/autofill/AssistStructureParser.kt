package com.boxkey.vault.autofill

import android.app.assist.AssistStructure
import android.view.View
import android.view.autofill.AutofillId

/**
 * 一次 `AssistStructure` 解析的最终产物：**真实** `AutofillId` + 输入明文 + 来源信息。
 *
 * 与 [ParsedFormResult]（纯 JDK、只有下标）的分工：
 * - [AutofillFieldClassifier] 只认下标，可以在 JVM 单测里穷举表单形态；
 * - 本类由 Android 层在解析时把下标回查成 `AutofillId`，供 `Dataset#setField` 使用；
 * - [usernameText] / [passwordText] 只在 `onSaveRequest` 里被读取（用户已提交的表单值），
 *   `onFillRequest` 永远不会把它们放进任何 `Dataset` 或日志。
 *
 * [focusedRole] 是分类器对焦点字段的最终判定：`onFillRequest` 用它决定「2FA 模式」还是
 * 「账号密码模式」。`onSaveRequest` 走 `requireFocus = false` 关闭焦点门禁，
 * 但**仍保留真实焦点信息**（[focusedId] / [focusedText]），不再把 `isFocused` 抹成 `false`。
 */
data class ParsedAutofillStructure(
    val appPackage: String? = null,
    val webDomain: String? = null,
    val webScheme: String? = null,
    val usernameId: AutofillId? = null,
    val passwordId: AutofillId? = null,
    val otpId: AutofillId? = null,
    val usernameText: String? = null,
    val passwordText: String? = null,
    val focusedRole: FieldRole = FieldRole.IGNORE,
    val crossOriginDetected: Boolean = false,
    /** 选中的密码字段是否来自强密码信号（掩码密码 / 显式 password），供保存链路判定。 */
    val passwordFromStrongSignal: Boolean = false,
    /** 当前焦点节点的 [AutofillId]（仅在填充场景有意义）。 */
    val focusedId: AutofillId? = null,
    /**
     * 焦点节点当前文本。**只在内存里用于判断「用户是否正在输入」**，
     * 绝不写入日志、`Dataset` 或任何 `PendingIntent` extras。
     */
    val focusedText: String? = null,
    /** 需要屏蔽的非凭据可编辑节点（地址栏 / 搜索框等），交给 `FillResponse#setIgnoredIds`。 */
    val ignoredIds: List<AutofillId> = emptyList(),
    /** 仅 `onSaveRequest` 收集的「字段 id → 明文」快照；`onFillRequest` 恒为空。 */
    val fieldTextsById: Map<AutofillId, String> = emptyMap()
) {
    /** 是否至少识别出一个账号密码字段（用户名或密码）。 */
    val hasCredentials: Boolean get() = usernameId != null || passwordId != null

    /** 是否识别出 2FA 验证码字段。 */
    val hasOtp: Boolean get() = otpId != null

    /** 完全没有可填充字段：调用方应直接放弃本次请求。 */
    val isEmpty: Boolean get() = !hasCredentials && !hasOtp

    /** 所有待填充字段（去重），用于构造 `Dataset` / `SaveInfo`。 */
    fun allFieldIds(): List<AutofillId> = listOfNotNull(usernameId, passwordId, otpId).distinct()
}

/** 节点下标 → 真实 [AutofillId] + 输入明文 + 所属 window（仅本文件内部使用）。 */
private class NodeBinding(
    val autofillId: AutofillId,
    val textValue: String?,
    val windowIndex: Int,
    val isEditable: Boolean = false,
    val isVisible: Boolean = true
)

/**
 * `AssistStructure` → [ParsedAutofillStructure] 的安全转换层。
 *
 * ## 为什么需要这一层
 *
 * `AssistStructure` 是系统通过 Binder 传过来的**远端视图树快照**，它有几个非常现实的问题：
 * 1. **可能极大**：复杂网页 DOM 动辄上万节点，在自动填充服务线程里做深度遍历会拖慢
 *    Binder 响应，用户看到的就是「填充条半天不出现」。因此这里用 [MAX_NODES] / [MAX_DEPTH]
 *    做硬上限。
 * 2. **Web 域名不落在 `<input>` 上**：Chrome / WebView 通常只把 `webDomain` / `webScheme`
 *    挂在父级 `WebView` 容器节点，子节点为 `null`。若不做「向下继承」，浏览器里的
 *    `<input>` 就永远匹配不到站点账号 —— 这是自动填充最典型的「只对原生 App 生效」的坑。
 * 3. **现代前端不写 `id` / `name`**：React / Vue 表单常只有 `placeholder` 或 `aria-label`，
 *    这里把它们并入 `hint`，显著提升识别率。
 *
 * 本类只做「读取 + 归一化」，不做任何网络、磁盘或密码学操作；
 * 明文仅沿内存单向流向 [ParsedAutofillStructure]。
 */
object AssistStructureParser {

    /** 单次解析最多访问的节点数（防止超大 DOM 拖慢 Binder 线程）。 */
    private const val MAX_NODES = 2000

    /** 最大递归深度（根节点为 0）。 */
    private const val MAX_DEPTH = 48

    /**
     * 解析 `AssistStructure`。
     *
     * @param ignoreFocusFilter 在 `onSaveRequest` 场景传 `true`：提交表单时焦点往往已移到
     *        「登录」按钮上，忽略焦点过滤才能准确找回刚填完的用户名与密码字段。
     *        注意这里**不再抹掉原始 `isFocused`**，而是通过
     *        `AutofillFieldClassifier.parse(requireFocus = false)` 关闭焦点门禁 ——
     *        保留真实焦点信息，`focusedId` / `focusedText` 才拿得到。
     * @param includeFieldTexts 仅 `onSaveRequest` 传 `true`：收集全部非空字段明文，
     *        供 [AutofillSaveResolver] 跨多个 `FillContext` 合并与防错位校验。
     */
    fun parse(
        structure: AssistStructure?,
        ignoreFocusFilter: Boolean = false,
        includeFieldTexts: Boolean = false
    ): ParsedAutofillStructure {
        if (structure == null) return ParsedAutofillStructure()

        val collector = Collector(MAX_NODES, MAX_DEPTH)
        val windowCount = runCatching { structure.windowNodeCount }.getOrDefault(0)
        for (w in 0 until windowCount) {
            if (collector.isFull) break
            // 单个 window 取不到（Binder 抖动 / 脏数据）不应中断其它 window 的解析。
            val windowNode = runCatching { structure.getWindowNodeAt(w) }.getOrNull() ?: continue
            collector.walk(windowNode.rootViewNode, 0, w, null, null)
        }

        val result = AutofillFieldClassifier.parse(
            collector.snapshots,
            requireFocus = !ignoreFocusFilter
        )

        val username = collector.bindingAt(result.usernameIndex)
        val password = collector.bindingAt(result.passwordIndex)
        val otp = collector.bindingAt(result.otpIndex)
        val focusedBinding = collector.bindingAt(result.focusedIndex)

        // 分类器只回传它看到的目标字段域名；聚焦过滤时它可能提前返回空结果，
        // 因此还要用遍历期收集的继承域名兜底。
        //
        // 多窗口（分屏 / 多 Activity）场景：只认**选中字段所属 window** 的域名，
        // 该 window 没有域名就是没有 —— 绝不回退到别的窗口，避免 Window 0 的站点域名
        // 污染 Window 1 的原生输入框（跨窗口串染会让原生表单拿到「可信 HTTPS」评级）。
        val selectedWindow = listOf(password, username, otp)
            .firstOrNull { it != null }
            ?.windowIndex
        val hasClassifierDomain = !result.webDomain.isNullOrBlank()
        val webDomain = if (hasClassifierDomain) {
            result.webDomain
        } else {
            collector.firstDomainInWindow(selectedWindow)
        }
        val webScheme = if (hasClassifierDomain) {
            result.webScheme
        } else {
            collector.firstSchemeInWindow(selectedWindow)
        }

        return ParsedAutofillStructure(
            appPackage = resolveAppPackage(structure) ?: collector.firstPackage,
            webDomain = webDomain,
            // 没有域名时 scheme 没有意义，一并置空，避免上游拼出半截来源。
            webScheme = if (webDomain.isNullOrBlank()) null else webScheme,
            usernameId = username?.autofillId,
            passwordId = password?.autofillId,
            otpId = otp?.autofillId,
            usernameText = username?.textValue,
            passwordText = password?.textValue,
            focusedRole = result.focusedRole,
            crossOriginDetected = result.crossOriginDetected,
            passwordFromStrongSignal = result.passwordFromStrongSignal,
            focusedId = focusedBinding?.autofillId,
            focusedText = focusedBinding?.textValue,
            ignoredIds = collector.ignoredIds(
                exclude = listOfNotNull(
                    username?.autofillId,
                    password?.autofillId,
                    otp?.autofillId
                ).toSet()
            ),
            fieldTextsById = if (includeFieldTexts) {
                collector.fieldTexts()
            } else {
                emptyMap()
            }
        )
    }

    /**
     * 提示文案合并：去重 + 保序，忽略空白项。
     *
     * Chromium WebView 的 `placeholder` 与关联 `<label>` 常是同一段文案
     * （如 `"请输入邮箱"` 同时出现在两处），若直接拼接会得到重复的提示，
     * 干扰关键词分类的可读性与去重判断。相同文案只保留首次出现。
     *
     * 纯 JVM 可测（不触碰 Android API）。
     */
    internal fun mergeHtmlHint(vararg parts: String?): String? {
        val merged = LinkedHashSet<String>()
        for (part in parts) {
            val trimmed = part?.trim().orEmpty()
            if (trimmed.isNotEmpty()) merged += trimmed
        }
        return merged.joinToString(" ").takeIf { it.isNotEmpty() }
    }

    /**
     * 来源包名：优先 `activityComponent`，为空时回退首个 window 根节点的 `idPackage`。
     *
     * 两者都可能为空（极少数 ROM 的 WebView 场景），此时返回 `null`，由调用方决定策略。
     */
    private fun resolveAppPackage(structure: AssistStructure): String? {
        val fromActivity = runCatching { structure.activityComponent?.packageName }.getOrNull()
        if (!fromActivity.isNullOrBlank()) return fromActivity.trim()

        val windowCount = runCatching { structure.windowNodeCount }.getOrDefault(0)
        for (w in 0 until windowCount) {
            val pkg = runCatching {
                structure.getWindowNodeAt(w)?.rootViewNode?.idPackage
            }.getOrNull()
            if (!pkg.isNullOrBlank()) return pkg.trim()
        }
        return null
    }

    /**
     * 单次遍历的收集器：快照列表与绑定列表**同序同下标**，
     * 因此分类器回传的 `index` 可以直接 `getOrNull(index)` 回查。
     */
    private class Collector(
        private val maxNodes: Int,
        private val maxDepth: Int
    ) {
        /** `setIgnoredIds` 的条目上限（Binder 调用，列表不能无限长）。 */
        private val maxIgnoredIds = 64
        val snapshots = ArrayList<AutofillNodeSnapshot>(64)
        private val bindings = ArrayList<NodeBinding>(64)

        /** 已访问节点数（含非输入节点，防止点击条 / 按钮铺满整棵树的页面把预算吃光）。 */
        private var visited = 0

        /** 遍历期遇到的第一个非空 webDomain（含向下继承后的值）及其 scheme。 */
        var firstDomain: String? = null
            private set

        var firstScheme: String? = null
            private set

        /** 按 window 分别记录的首个非空域名/协议，防止多窗口场景互相污染。 */
        private val firstDomainByWindow = HashMap<Int, String>()
        private val firstSchemeByWindow = HashMap<Int, String?>()

        /** `activityComponent` 缺失时的包名兜底：首个带 `idPackage` 的节点。 */
        var firstPackage: String? = null
            private set

        val isFull: Boolean get() = visited >= maxNodes

        fun bindingAt(index: Int?): NodeBinding? = index?.let { bindings.getOrNull(it) }

        /**
         * 需要被 `FillResponse#setIgnoredIds` 屏蔽的节点：所有可编辑且可见、
         * 但不属于凭据字段（用户名 / 密码 / OTP）的输入框。
         *
         * 典型目标：Via 等 WebView 浏览器的地址栏、页面内搜索框。这些节点会反复
         * 触发 `onFillRequest`，既拖慢响应又会在用户打字时反复弹窗打断输入（Bug 2）。
         *
         * 上限 64 条并去重：`setIgnoredIds` 是 Binder 调用，列表不能无限长。
         */
        fun ignoredIds(exclude: Set<AutofillId>): List<AutofillId> {
            val result = LinkedHashSet<AutofillId>()
            for (binding in bindings) {
                if (result.size >= maxIgnoredIds) break
                if (!binding.isEditable || !binding.isVisible) continue
                if (binding.autofillId in exclude) continue
                result += binding.autofillId
            }
            return result.toList()
        }

        /** 所有具有非空明文的字段（仅 `onSaveRequest` 使用）。 */
        fun fieldTexts(): Map<AutofillId, String> {
            val result = LinkedHashMap<AutofillId, String>()
            for (binding in bindings) {
                val text = binding.textValue
                if (!text.isNullOrEmpty()) result[binding.autofillId] = text
            }
            return result
        }

        /**
         * 指定 window 的首个域名。
         *
         * **绝不跨窗口回退**：`windowIndex != null` 时只返回该 window 自己收集到的域名，
         * 没有就是 `null`。分屏 / 多窗口场景下，Window 0 可能是 Chrome 里的 `github.com`，
         * Window 1 却是一个原生输入框（`webDomain` 恒为空）；若这里回退到全局首个域名，
         * Window 1 的原生表单就会被贴上 `github.com`，进而拿到「可信浏览器 HTTPS」评级 ——
         * 这正是跨窗口域名串染导致的免确认直出。
         *
         * 只有 `windowIndex == null`（未选中任何具体字段窗口）时才回退全局首个域名。
         */
        fun firstDomainInWindow(windowIndex: Int?): String? =
            if (windowIndex != null) firstDomainByWindow[windowIndex] else firstDomain

        /** 指定 window 的首个协议；与 [firstDomainInWindow] 成对使用，同样不跨窗口回退。 */
        fun firstSchemeInWindow(windowIndex: Int?): String? =
            if (windowIndex != null) firstSchemeByWindow[windowIndex] else firstScheme

        /**
         * 深度优先遍历。`inheritedDomain` / `inheritedScheme` 是父节点已解析出的来源，
         * 子节点自身为空时继续向下传递 —— 这正是 WebView 里 `<input>` 能拿到域名的原因。
         * `windowIndex` 记录快照来自哪个 window，供跨窗口域名隔离使用。
         */
        fun walk(
            node: AssistStructure.ViewNode?,
            depth: Int,
            windowIndex: Int,
            inheritedDomain: String?,
            inheritedScheme: String?
        ) {
            if (node == null || depth > maxDepth || isFull) return
            visited++

            val domain = node.webDomain?.trim()?.takeIf { it.isNotEmpty() } ?: inheritedDomain
            val scheme = node.webScheme?.trim()?.takeIf { it.isNotEmpty() } ?: inheritedScheme

            if (firstDomain == null && !domain.isNullOrEmpty()) {
                firstDomain = domain
                firstScheme = scheme
            }
            if (!firstDomainByWindow.containsKey(windowIndex) && !domain.isNullOrEmpty()) {
                firstDomainByWindow[windowIndex] = domain
                firstSchemeByWindow[windowIndex] = scheme
            }
            if (firstPackage == null) {
                val pkg = node.idPackage?.trim()
                if (!pkg.isNullOrEmpty()) firstPackage = pkg
            }

            val autofillId = node.autofillId
            if (autofillId != null) {
                val index = snapshots.size
                val text = extractText(node)
                val snapshot = buildSnapshot(node, index, domain, scheme, text)
                bindings += NodeBinding(
                    autofillId = autofillId,
                    textValue = text,
                    windowIndex = windowIndex,
                    isEditable = snapshot.isEditable,
                    isVisible = snapshot.isVisible
                )
                snapshots += snapshot
            }

            val childCount = runCatching { node.childCount }.getOrDefault(0)
            for (i in 0 until childCount) {
                // 预算在深层递归中耗尽时立刻停手，别把剩下的兄弟节点也走一遍。
                if (isFull) return
                val child = runCatching { node.getChildAt(i) }.getOrNull() ?: continue
                walk(child, depth + 1, windowIndex, domain, scheme)
            }
        }

        private fun buildSnapshot(
            node: AssistStructure.ViewNode,
            index: Int,
            domain: String?,
            scheme: String?,
            text: String?
        ): AutofillNodeSnapshot {
            val htmlInfo = runCatching { node.htmlInfo }.getOrNull()
            val htmlTag = htmlInfo?.tag

            var htmlInputType: String? = null
            var htmlName: String? = null
            var htmlAutocomplete: String? = null
            var placeholder: String? = null
            var ariaLabel: String? = null
            var htmlId: String? = null
            var htmlLabel: String? = null

            // HTML 属性名大小写不敏感（DOM 里常见 `TYPE` / `AutoComplete`），值保留原文。
            runCatching {
                htmlInfo?.attributes?.forEach { attribute ->
                    val key = attribute.first?.trim()?.lowercase() ?: return@forEach
                    val value = attribute.second?.toString()?.trim().orEmpty()
                    if (value.isEmpty()) return@forEach
                    when (key) {
                        "type" -> htmlInputType = value
                        "name" -> htmlName = value
                        "autocomplete" -> htmlAutocomplete = value
                        "placeholder" -> placeholder = value
                        "aria-label" -> ariaLabel = value
                        // Chromium WebView 把真正的 HTML `id` / 关联 `<label>` 文本放在
                        // `attributes` 里（`idEntry` 恒为 null）。仅靠 `<label for="...">`
                        // 或 `id="user_email"` 的两步登录页 / 非相邻表单全靠这两个属性识别。
                        // 注意：`ua-autofill-hints` 是 Chromium 内部提示，**不**并入
                        // `htmlAutocomplete`，否则会绕过 CAPTCHA 黑名单。
                        "id" -> htmlId = value
                        "label" -> htmlLabel = value
                    }
                }
            }

            val className = node.className?.toString()
            val focused = node.isFocused
            val editable = runCatching {
                node.autofillType != View.AUTOFILL_TYPE_NONE &&
                    (className?.contains("EditText", ignoreCase = true) == true ||
                        htmlTag.equals("input", ignoreCase = true) ||
                        node.inputType != 0 ||
                        focused)
            }.getOrDefault(false)

            // 隐形 / 透明诱饵字段拦截：
            // - 基础条件：必须真正 VISIBLE；
            // - `alpha = 0` 的透明输入框是钓鱼页面常用手法，一律不参与填充；
            // - 原生 View 额外要求非 0 尺寸（0×0 的隐藏 EditText）；
            //   WebView 的 `<input>` 只保留 visibility + alpha，避免部分浏览器兼容模式
            //   下尚未测量宽高时误杀合法输入框。
            val visible = node.visibility == View.VISIBLE &&
                runCatching { node.alpha }.getOrDefault(1f) >= 0.05f &&
                (htmlTag != null ||
                    runCatching { node.width > 0 && node.height > 0 }.getOrDefault(true))

            return AutofillNodeSnapshot(
                index = index,
                autofillHints = node.autofillHints
                    ?.mapNotNull { it?.toString() }
                    ?.filter { it.isNotEmpty() }
                    .orEmpty(),
                hint = mergeHint(node.hint?.toString(), placeholder, ariaLabel, htmlLabel),
                // Chromium WebView 的 `idEntry` 恒为 null，真正的 HTML id 在
                // `htmlInfo.attributes["id"]` 里，这里做兜底。
                idEntry = node.idEntry?.trim()?.takeIf { it.isNotEmpty() } ?: htmlId,
                contentDescription = node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() },
                htmlTag = htmlTag,
                htmlInputType = htmlInputType,
                htmlName = htmlName,
                htmlAutocomplete = htmlAutocomplete,
                inputType = node.inputType,
                // 保留真实焦点：`ignoreFocusFilter` 只影响分类器的 `requireFocus` 门禁，
                // 不再抹掉原始 isFocused（否则 focusedId / focusedText 永远拿不到）。
                isFocused = focused,
                isEditable = editable,
                isVisible = visible,
                webDomain = domain,
                webScheme = scheme,
                textValue = text
            )
        }

        /**
         * 输入明文：优先 `autofillValue`（系统真正认的字段值），其次 `text`。
         *
         * 部分国产 ROM 的 `autofillValue` 为空但 `text` 有值，反之亦有；两者都取才能覆盖。
         */
        private fun extractText(node: AssistStructure.ViewNode): String? {
            val fromValue = runCatching {
                node.autofillValue?.takeIf { it.isText }?.textValue?.toString()
            }.getOrNull()
            if (!fromValue.isNullOrEmpty()) return fromValue
            return runCatching { node.text?.toString() }.getOrNull()?.takeIf { it.isNotEmpty() }
        }

        /**
         * 原生 hint 优先，`placeholder` / `aria-label` / WebView `<label>` 作为
         * 现代前端与 Chromium WebView 的兜底提示。
         *
         * 去重且保序：同一段文案（如 `placeholder` 与 `<label>` 相同）只保留一份，
         * 空白项直接丢弃。
         */
        private fun mergeHint(vararg parts: String?): String? =
            AssistStructureParser.mergeHtmlHint(*parts)
    }
}
