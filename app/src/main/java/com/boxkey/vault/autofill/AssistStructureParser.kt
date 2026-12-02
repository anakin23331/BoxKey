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
 * [focusedRole] 是分类器对焦点字段的判定：`onFillRequest` 用它决定「2FA 模式」还是
 * 「账号密码模式」；`onSaveRequest` 场景下焦点通常在「登录」按钮上，因此恒为 [FieldRole.IGNORE]。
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
    val crossOriginDetected: Boolean = false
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
    val windowIndex: Int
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
     */
    fun parse(structure: AssistStructure?, ignoreFocusFilter: Boolean = false): ParsedAutofillStructure {
        if (structure == null) return ParsedAutofillStructure()

        val collector = Collector(ignoreFocusFilter, MAX_NODES, MAX_DEPTH)
        val windowCount = runCatching { structure.windowNodeCount }.getOrDefault(0)
        for (w in 0 until windowCount) {
            if (collector.isFull) break
            // 单个 window 取不到（Binder 抖动 / 脏数据）不应中断其它 window 的解析。
            val windowNode = runCatching { structure.getWindowNodeAt(w) }.getOrNull() ?: continue
            collector.walk(windowNode.rootViewNode, 0, w, null, null)
        }

        val result = AutofillFieldClassifier.parse(collector.snapshots)

        val username = collector.bindingAt(result.usernameIndex)
        val password = collector.bindingAt(result.passwordIndex)
        val otp = collector.bindingAt(result.otpIndex)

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
            crossOriginDetected = result.crossOriginDetected
        )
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
        private val ignoreFocusFilter: Boolean,
        private val maxNodes: Int,
        private val maxDepth: Int
    ) {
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
                bindings += NodeBinding(autofillId, text, windowIndex)
                snapshots += buildSnapshot(node, index, domain, scheme, text)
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
                hint = mergeHint(node.hint?.toString(), placeholder, ariaLabel),
                idEntry = node.idEntry?.trim()?.takeIf { it.isNotEmpty() },
                contentDescription = node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() },
                htmlTag = htmlTag,
                htmlInputType = htmlInputType,
                htmlName = htmlName,
                htmlAutocomplete = htmlAutocomplete,
                inputType = node.inputType,
                // onSaveRequest 场景统一抹掉焦点：提交时焦点在按钮上，保留它会把整棵树判成「非登录表单」。
                isFocused = !ignoreFocusFilter && focused,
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

        /** 原生 hint 优先，`placeholder` / `aria-label` 作为现代前端框架的兜底提示。 */
        private fun mergeHint(nativeHint: String?, placeholder: String?, ariaLabel: String?): String? =
            listOf(nativeHint.orEmpty(), placeholder.orEmpty(), ariaLabel.orEmpty())
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" ")
                .takeIf { it.isNotEmpty() }
    }
}
