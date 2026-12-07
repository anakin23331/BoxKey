package com.boxkey.vault.data

import android.content.Context
import android.content.SharedPreferences
import com.boxkey.vault.crypto.PasswordGenerator
import com.boxkey.vault.crypto.PasswordOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 外观模式：跟随系统 / 浅色 / 深色（经典密盒风格使用）。 */
enum class ThemeMode(val label: String, val subtitle: String) {
    SYSTEM("跟随系统", "自动匹配系统浅色与深色外观"),
    LIGHT("浅色模式", "明亮克制的浅灰与纯白层次"),
    DARK("深色模式", "低眩光深曜石配色，适合暗光环境")
}

/** 界面视觉风格：经典密盒（默认） / 失落星船 Marathon UESC-UI v2.0。 */
enum class UiStyle {
    CLASSIC,
    MARATHON
}

/** 失落星船 Marathon 原版五套工业色板：VOLT / ETHER / STANDBY / NUCAL / PAPER。 */
enum class MarathonTheme(val code: String, val isDark: Boolean) {
    VOLT("VOLT", true),
    ETHER("ETHER", true),
    STANDBY("STANDBY", true),
    ALARM("NUCAL", true),
    SPEC("PAPER", false)
}

/** 应用界面语言：跟随系统 / 简体中文 / English。 */
enum class AppLanguage(val tag: String) {
    SYSTEM(""),
    ZH_CN("zh-CN"),
    EN("en")
}

/** 首页列表排序方式（置顶条目始终优先）。 */
enum class HomeSortOrder(val label: String, val shortLabel: String, val subtitle: String) {
    RECENT_USED("最近使用", "排序", "置顶优先，按最近复制或访问排序"),
    NAME_ASC("名称 A–Z", "A–Z", "置顶优先，按名称字母与拼音顺序排列"),
    UPDATED_DESC("最近更新", "更新", "置顶优先，按最后修改时间倒序")
}

/** 非敏感设置：重锁超时（秒，0 = 永不重锁，默认 2 分钟）、外观模式、首页排序与密码生成器偏好。 */
class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("boxkey_settings", Context.MODE_PRIVATE)

    private val _relockTimeoutSec = MutableStateFlow(prefs.getInt(KEY_RELOCK, DEFAULT_RELOCK_SEC))
    val relockTimeoutSec: StateFlow<Int> = _relockTimeoutSec

    private val _themeMode = MutableStateFlow(
        prefs.getString(KEY_THEME_MODE, null)?.let { value ->
            runCatching { ThemeMode.valueOf(value) }.getOrDefault(ThemeMode.SYSTEM)
        } ?: ThemeMode.SYSTEM
    )
    val themeMode: StateFlow<ThemeMode> = _themeMode

    /** 界面风格配置：默认 CLASSIC，切到 MARATHON 后全站切换为 1:1 失落星船工业点阵视觉与动效。 */
    private val _uiStyle = MutableStateFlow(
        prefs.getString(KEY_UI_STYLE, null)?.let { value ->
            runCatching { UiStyle.valueOf(value) }.getOrDefault(UiStyle.CLASSIC)
        } ?: UiStyle.CLASSIC
    )
    val uiStyle: StateFlow<UiStyle> = _uiStyle

    /** Marathon 风格色板偏好：默认 VOLT（酸性伏特），非法/脏值安全回退 VOLT。 */
    private val _marathonTheme = MutableStateFlow(
        prefs.getString(KEY_MARATHON_THEME, null)?.let { value ->
            runCatching { MarathonTheme.valueOf(value) }.getOrDefault(MarathonTheme.VOLT)
        } ?: MarathonTheme.VOLT
    )
    val marathonTheme: StateFlow<MarathonTheme> = _marathonTheme

    /** 是否允许截屏/录屏；默认 false，即默认开启 FLAG_SECURE 防截屏与多任务预览泄露。 */
    private val _allowScreenshot = MutableStateFlow(prefs.getBoolean(KEY_ALLOW_SCREENSHOT, false))
    val allowScreenshot: StateFlow<Boolean> = _allowScreenshot

    /**
     * 剪贴板自动清空倒计时（秒）。默认 0 = 关闭，沿用 ADR-006 的「不自动清除」行为，
     * 由用户在设置页按需开启（30s / 60s）。
     */
    private val _clipboardClearSec =
        MutableStateFlow(prefs.getInt(KEY_CLIPBOARD_CLEAR_SEC, DEFAULT_CLIPBOARD_CLEAR_SEC))
    val clipboardClearSec: StateFlow<Int> = _clipboardClearSec

    /** 首页排序偏好；脏数据/未知枚举值回退「最近使用」，不阻塞启动。 */
    private val _homeSortOrder = MutableStateFlow(
        prefs.getString(KEY_HOME_SORT_ORDER, null)?.let { value ->
            runCatching { HomeSortOrder.valueOf(value) }.getOrDefault(HomeSortOrder.RECENT_USED)
        } ?: HomeSortOrder.RECENT_USED
    )
    val homeSortOrder: StateFlow<HomeSortOrder> = _homeSortOrder

    /** 账号列表是否按同平台折叠聚合（默认开启；用户可在排序菜单随时切回平铺）。 */
    private val _groupSamePlatformAccounts =
        MutableStateFlow(prefs.getBoolean(KEY_GROUP_SAME_PLATFORM_ACCOUNTS, true))
    val groupSamePlatformAccounts: StateFlow<Boolean> = _groupSamePlatformAccounts

    /**
     * 自动填充「保存新账号」提示：识别到未知登录表单并成功填充后，是否询问用户
     * 将凭据存入密盒。默认开启（true）；关闭后只填充、不再打扰。
     */
    private val _autofillSavePrompt = MutableStateFlow(prefs.getBoolean(KEY_AUTOFILL_SAVE_PROMPT, true))
    val autofillSavePrompt: StateFlow<Boolean> = _autofillSavePrompt

    /**
     * 用户自定义的「受信任浏览器」包名（已 trim + 小写 + 校验，去重后不可变）。
     *
     * 初始化时把持久化数据完整清洗一遍：脏数据 / 非法包名 / 空串一律丢弃，
     * 保证流里只可能出现合法包名，自动填充侧可以放心透传给 AutofillMatcher。
     */
    private val _customBrowserPackages: MutableStateFlow<Set<String>> = MutableStateFlow(
        (prefs.getStringSet(KEY_CUSTOM_BROWSERS, emptySet()) ?: emptySet())
            .asSequence()
            .mapNotNull { it?.trim()?.lowercase() }
            .filter { it.isNotEmpty() && isValidPackageName(it) }
            .toSet()
    )
    val customBrowserPackages: StateFlow<Set<String>> = _customBrowserPackages

    /**
     * 自定义浏览器的 TOFU（Trust On First Use）签名证书钉扎：`包名 -> APK 证书 SHA-256`。
     *
     * 首次添加时把该包当前的签名指纹锁进本地；之后每次核验都要求**全部**活跃签名者
     * 与锁定值完全一致。这样即使用户添加后卸载、包名被恶意应用抢注，签名也对不上，
     * 不会把钓鱼应用当成受信任浏览器。
     *
     * 初始化时完整清洗：非法包名 / 非法指纹 / 格式错误的行一律丢弃，保证流里只有
     * 「合法包名 + 64 位大写十六进制」的干净数据。
     */
    private val _customBrowserCertPins: MutableStateFlow<Map<String, String>> = MutableStateFlow(
        (prefs.getStringSet(KEY_CUSTOM_BROWSER_PINS, emptySet()) ?: emptySet())
            .asSequence()
            .mapNotNull { parseCertPinLine(it) }
            .toMap()
    )
    val customBrowserCertPins: StateFlow<Map<String, String>> = _customBrowserCertPins

    // ---- 界面语言（跟随系统 / 简体中文 / English） ----

    private val _appLanguage = MutableStateFlow(
        prefs.getString(KEY_APP_LANGUAGE, null)?.let { value ->
            runCatching { AppLanguage.valueOf(value) }.getOrDefault(AppLanguage.SYSTEM)
        } ?: AppLanguage.SYSTEM
    )
    val appLanguage: StateFlow<AppLanguage> = _appLanguage

    // ---- 备份偏好：是否排除提示词图片（默认包含，与历史行为一致） ----

    private val _backupExcludeImages =
        MutableStateFlow(prefs.getBoolean(KEY_BACKUP_EXCLUDE_IMAGES, false))
    val backupExcludeImages: StateFlow<Boolean> = _backupExcludeImages

    // ---- 导出目录偏好（SAF 持久化树 URI：加密备份 .boxkey 与 CSV 明文各自独立） ----

    private val _backupExportDirUri =
        MutableStateFlow(prefs.getString(KEY_BACKUP_EXPORT_DIR_URI, null)?.takeIf { it.isNotBlank() })
    val backupExportDirUri: StateFlow<String?> = _backupExportDirUri

    private val _csvExportDirUri =
        MutableStateFlow(prefs.getString(KEY_CSV_EXPORT_DIR_URI, null)?.takeIf { it.isNotBlank() })
    val csvExportDirUri: StateFlow<String?> = _csvExportDirUri

    fun setRelockTimeoutSec(sec: Int) {
        prefs.edit().putInt(KEY_RELOCK, sec).apply()
        _relockTimeoutSec.value = sec
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _themeMode.value = mode
    }

    fun setUiStyle(style: UiStyle) {
        prefs.edit().putString(KEY_UI_STYLE, style.name).apply()
        _uiStyle.value = style
    }

    fun setMarathonTheme(theme: MarathonTheme) {
        prefs.edit().putString(KEY_MARATHON_THEME, theme.name).apply()
        _marathonTheme.value = theme
    }

    fun setAllowScreenshot(allow: Boolean) {
        prefs.edit().putBoolean(KEY_ALLOW_SCREENSHOT, allow).apply()
        _allowScreenshot.value = allow
    }

    fun setHomeSortOrder(order: HomeSortOrder) {
        prefs.edit().putString(KEY_HOME_SORT_ORDER, order.name).apply()
        _homeSortOrder.value = order
    }

    fun setGroupSamePlatformAccounts(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GROUP_SAME_PLATFORM_ACCOUNTS, enabled).apply()
        _groupSamePlatformAccounts.value = enabled
    }

    fun setAutofillSavePrompt(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTOFILL_SAVE_PROMPT, enabled).apply()
        _autofillSavePrompt.value = enabled
    }

    fun setAppLanguage(lang: AppLanguage) {
        prefs.edit().putString(KEY_APP_LANGUAGE, lang.name).apply()
        _appLanguage.value = lang
    }

    fun setBackupExcludeImages(exclude: Boolean) {
        prefs.edit().putBoolean(KEY_BACKUP_EXCLUDE_IMAGES, exclude).apply()
        _backupExcludeImages.value = exclude
    }

    fun setBackupExportDirUri(uri: String?) {
        val clean = uri?.trim()?.takeIf { it.isNotEmpty() }
        prefs.edit().apply {
            if (clean == null) remove(KEY_BACKUP_EXPORT_DIR_URI)
            else putString(KEY_BACKUP_EXPORT_DIR_URI, clean)
        }.apply()
        _backupExportDirUri.value = clean
    }

    fun setCsvExportDirUri(uri: String?) {
        val clean = uri?.trim()?.takeIf { it.isNotEmpty() }
        prefs.edit().apply {
            if (clean == null) remove(KEY_CSV_EXPORT_DIR_URI)
            else putString(KEY_CSV_EXPORT_DIR_URI, clean)
        }.apply()
        _csvExportDirUri.value = clean
    }

    // ---- 自定义受信任浏览器（自动填充把命中的包名当作浏览器进程） ----

    /**
     * 添加一个自定义浏览器包名（可选同时 TOFU 锁定其签名指纹）。
     *
     * - 不合法（不是至少两段的 Java 包名）或已存在时返回 `false`，且不产生任何写入；
     *   （已存在的条目要刷新指纹请用 [setCustomBrowserCertPin]）
     * - [certSha256] 非空时按 64 位十六进制校验：合法则连同包名一起落库，
     *   非法则**丢弃指纹但仍然添加包名**（保持 1 参调用的历史行为：加包名不过度苛刻）；
     * - 写入时始终构造新的 HashSet，绝不原地修改 `getStringSet` 返回的集合
     *   （SharedPreferences 明确禁止修改其返回的 Set 实例）。
     */
    fun addCustomBrowserPackage(pkg: String, certSha256: String? = null): Boolean {
        val normalized = pkg.trim().lowercase()
        if (normalized.isEmpty() || !isValidPackageName(normalized)) return false
        val current = _customBrowserPackages.value
        if (normalized in current) return false
        val updated = current + normalized
        prefs.edit().putStringSet(KEY_CUSTOM_BROWSERS, HashSet(updated)).apply()
        _customBrowserPackages.value = updated
        val cert = certSha256?.let { normalizeCertSha256(it) }
        if (cert != null) {
            val updatedPins = _customBrowserCertPins.value + (normalized to cert)
            persistCertPins(updatedPins)
            _customBrowserCertPins.value = updatedPins
        }
        return true
    }

    /**
     * 更新 / 移除某个自定义浏览器的 TOFU 指纹。
     *
     * @param certSha256 `null` 表示清除指纹（退化为「仅包名信任」）；非法格式不写入并返回 `false`。
     */
    fun setCustomBrowserCertPin(pkg: String, certSha256: String?): Boolean {
        val normalized = pkg.trim().lowercase()
        if (normalized.isEmpty() || !isValidPackageName(normalized)) return false
        val updated = if (certSha256 == null) {
            _customBrowserCertPins.value - normalized
        } else {
            val cert = normalizeCertSha256(certSha256) ?: return false
            _customBrowserCertPins.value + (normalized to cert)
        }
        persistCertPins(updated)
        _customBrowserCertPins.value = updated
        return true
    }

    /** 移除自定义浏览器包名（大小写 / 首尾空白不敏感）；同时清掉它的 TOFU 指纹。 */
    fun removeCustomBrowserPackage(pkg: String) {
        val normalized = pkg.trim().lowercase()
        if (normalized.isEmpty()) return
        val current = _customBrowserPackages.value
        val currentPins = _customBrowserCertPins.value
        if (normalized !in current && normalized !in currentPins) return
        if (normalized in current) {
            val updated = current - normalized
            prefs.edit().putStringSet(KEY_CUSTOM_BROWSERS, HashSet(updated)).apply()
            _customBrowserPackages.value = updated
        }
        // 指纹必须与包名同生命周期：留着旧指纹只会在同名包被重新添加时造成误判。
        if (normalized in currentPins) {
            val updatedPins = currentPins - normalized
            persistCertPins(updatedPins)
            _customBrowserCertPins.value = updatedPins
        }
    }

    /** 把 `包名=SHA256` 的指纹表整体落库（始终新建 HashSet）。 */
    private fun persistCertPins(pins: Map<String, String>) {
        prefs.edit()
            .putStringSet(
                KEY_CUSTOM_BROWSER_PINS,
                HashSet(pins.map { (pkg, cert) -> certPinLine(pkg, cert) })
            )
            .apply()
    }

    /** 只接受非负值：负数（脏数据/误传）按 0 = 关闭处理，避免 delay() 收到负延时。 */
    fun setClipboardClearSec(sec: Int) {
        val safe = if (sec < 0) 0 else sec
        prefs.edit().putInt(KEY_CLIPBOARD_CLEAR_SEC, safe).apply()
        _clipboardClearSec.value = safe
    }

    // ---- 生物识别偏好：记录「用户显式关闭」的意图 ----

    /**
     * 用户是否显式关闭了生物识别解锁（设置页开关关掉，或建库页取消勾选）。
     * 为 true 时主密码解锁后不再自动弹出「启用生物识别解锁」强行重绑。
     */
    fun isBiometricDisabledByUser(): Boolean = prefs.getBoolean(KEY_BIOMETRIC_DISABLED, false)

    fun setBiometricDisabledByUser(disabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC_DISABLED, disabled).apply()
    }

    // ---- 密码生成器偏好持久化（长度/字符集/排除易混淆字符） ----

    /** 读取上次使用的生成器偏好；长度始终夹在合法区间内，缺失键回退 [PasswordOptions] 默认值。 */
    fun getPasswordOptions(): PasswordOptions {
        val defaults = PasswordOptions()
        return PasswordOptions(
            length = prefs.getInt(KEY_PW_GEN_LENGTH, defaults.length)
                .coerceIn(PasswordGenerator.MIN_LENGTH, PasswordGenerator.MAX_LENGTH),
            upper = prefs.getBoolean(KEY_PW_GEN_UPPER, defaults.upper),
            lower = prefs.getBoolean(KEY_PW_GEN_LOWER, defaults.lower),
            digits = prefs.getBoolean(KEY_PW_GEN_DIGITS, defaults.digits),
            symbols = prefs.getBoolean(KEY_PW_GEN_SYMBOLS, defaults.symbols),
            excludeAmbiguous = prefs.getBoolean(KEY_PW_GEN_EXCLUDE_AMBIGUOUS, defaults.excludeAmbiguous)
        )
    }

    /** 一次性写入全部 6 个键，避免滑块拖动时出现半更新状态。 */
    fun savePasswordOptions(options: PasswordOptions) {
        prefs.edit()
            .putInt(KEY_PW_GEN_LENGTH, options.length)
            .putBoolean(KEY_PW_GEN_UPPER, options.upper)
            .putBoolean(KEY_PW_GEN_LOWER, options.lower)
            .putBoolean(KEY_PW_GEN_DIGITS, options.digits)
            .putBoolean(KEY_PW_GEN_SYMBOLS, options.symbols)
            .putBoolean(KEY_PW_GEN_EXCLUDE_AMBIGUOUS, options.excludeAmbiguous)
            .apply()
    }

    // ---- 锁屏密码错误节流持久化（防杀进程绕过渐进等待） ----

    fun getLockFailedAttempts(): Int = prefs.getInt(KEY_LOCK_FAILED_ATTEMPTS, 0)

    fun getLockThrottleUntilMs(): Long = prefs.getLong(KEY_LOCK_THROTTLE_UNTIL_MS, 0L)

    /** 节流截止的单调时钟时刻（`SystemClock.elapsedRealtime()`）；0 表示未记录。 */
    fun getLockThrottleUntilElapsedMs(): Long = prefs.getLong(KEY_LOCK_THROTTLE_UNTIL_ELAPSED_MS, 0L)

    /** 本次节流的总时长（毫秒）；用于判断单调时钟是否已跨重启归零，0 表示未记录。 */
    fun getLockThrottleDurationMs(): Long = prefs.getLong(KEY_LOCK_THROTTLE_DURATION_MS, 0L)

    /**
     * 同时写入失败次数、节流截止墙钟与单调时钟（进程被杀后仍能继续倒计时）。
     *
     * 双参调用保持 100% 兼容；单调时钟参数用于抗系统时间调快绕过。
     */
    fun recordLockFailure(
        attempts: Int,
        throttleUntilWallMs: Long,
        throttleUntilElapsedMs: Long = 0L,
        throttleDurationMs: Long = 0L
    ) {
        prefs.edit()
            .putInt(KEY_LOCK_FAILED_ATTEMPTS, attempts)
            .putLong(KEY_LOCK_THROTTLE_UNTIL_MS, throttleUntilWallMs)
            .putLong(KEY_LOCK_THROTTLE_UNTIL_ELAPSED_MS, throttleUntilElapsedMs)
            .putLong(KEY_LOCK_THROTTLE_DURATION_MS, throttleDurationMs)
            .apply()
    }

    fun clearLockFailures() {
        prefs.edit()
            .putInt(KEY_LOCK_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCK_THROTTLE_UNTIL_MS, 0L)
            .putLong(KEY_LOCK_THROTTLE_UNTIL_ELAPSED_MS, 0L)
            .putLong(KEY_LOCK_THROTTLE_DURATION_MS, 0L)
            .apply()
    }

    companion object {
        const val KEY_RELOCK = "relock_timeout_sec"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_UI_STYLE = "ui_style"
        const val KEY_MARATHON_THEME = "marathon_theme"
        const val KEY_ALLOW_SCREENSHOT = "allow_screenshot"
        const val KEY_LOCK_FAILED_ATTEMPTS = "lock_failed_attempts"
        const val KEY_LOCK_THROTTLE_UNTIL_MS = "lock_throttle_until_ms"
        const val KEY_LOCK_THROTTLE_UNTIL_ELAPSED_MS = "lock_throttle_until_elapsed_ms"
        const val KEY_LOCK_THROTTLE_DURATION_MS = "lock_throttle_duration_ms"
        const val KEY_HOME_SORT_ORDER = "home_sort_order"
        const val KEY_GROUP_SAME_PLATFORM_ACCOUNTS = "group_same_platform_accounts"
        const val KEY_CLIPBOARD_CLEAR_SEC = "clipboard_clear_sec"
        const val KEY_BIOMETRIC_DISABLED = "biometric_disabled_by_user"
        const val KEY_AUTOFILL_SAVE_PROMPT = "autofill_save_prompt"
        const val KEY_CUSTOM_BROWSERS = "custom_browser_packages"
        const val KEY_CUSTOM_BROWSER_PINS = "custom_browser_cert_pins"
        const val KEY_APP_LANGUAGE = "app_language"
        const val KEY_BACKUP_EXCLUDE_IMAGES = "backup_exclude_images"
        const val KEY_BACKUP_EXPORT_DIR_URI = "backup_export_dir_uri"
        const val KEY_CSV_EXPORT_DIR_URI = "csv_export_dir_uri"
        const val KEY_PW_GEN_LENGTH = "pw_gen_length"
        const val KEY_PW_GEN_UPPER = "pw_gen_upper"
        const val KEY_PW_GEN_LOWER = "pw_gen_lower"
        const val KEY_PW_GEN_DIGITS = "pw_gen_digits"
        const val KEY_PW_GEN_SYMBOLS = "pw_gen_symbols"
        const val KEY_PW_GEN_EXCLUDE_AMBIGUOUS = "pw_gen_exclude_ambiguous"
        const val DEFAULT_RELOCK_SEC = 120
        const val DEFAULT_CLIPBOARD_CLEAR_SEC = 0
        val OPTIONS = listOf(30, 60, 120, 300, 0)
        val CLIPBOARD_CLEAR_OPTIONS = listOf(0, 30, 60)

        /** Java 包名：至少两段（`com.example.browser`），每段以字母开头，后续允许数字与下划线。 */
        private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

        /** APK 签名证书 SHA-256：恰好 64 位大写十六进制（存储格式，无冒号）。 */
        private val CERT_SHA256_REGEX = Regex("^[0-9A-F]{64}$")

        /** 校验是否为合法包名（忽略首尾空白，允许大写）；空串 / 单段 / 非法字符一律 `false`。 */
        fun isValidPackageName(pkg: String): Boolean = PACKAGE_NAME_REGEX.matches(pkg.trim())

        /**
         * 归一化证书指纹：去掉 `:` 与所有空白后转大写。
         *
         * @return 恰好 64 位 `[0-9A-F]` 时返回归一化结果，否则 `null`（脏数据 / 截断指纹一律丢弃）。
         */
        fun normalizeCertSha256(raw: String?): String? {
            val cleaned = raw?.filterNot { it == ':' || it.isWhitespace() }?.uppercase() ?: return null
            return cleaned.takeIf { CERT_SHA256_REGEX.matches(it) }
        }

        /** 指纹持久化行：`包名=SHA256`（两者都已通过校验，绝不含 `=` 之外的杂质）。 */
        fun certPinLine(pkg: String, certSha256: String): String =
            "${pkg.trim().lowercase()}=${certSha256.trim().uppercase()}"

        /**
         * 解析一行 `包名=SHA256` 指纹记录；任一侧不合法即返回 `null`（调用方丢弃该行）。
         *
         * 只按**第一个** `=` 切分：包名本身不可能含 `=`（[isValidPackageName] 已保证），
         * 因此恶意构造的多段行不会把指纹挤到别的字段里。
         */
        fun parseCertPinLine(line: String?): Pair<String, String>? {
            val raw = line?.trim() ?: return null
            val sep = raw.indexOf('=')
            if (sep <= 0 || sep >= raw.length - 1) return null
            val pkg = raw.substring(0, sep).trim().lowercase()
            val cert = normalizeCertSha256(raw.substring(sep + 1)) ?: return null
            if (!isValidPackageName(pkg)) return null
            return pkg to cert
        }
    }
}
