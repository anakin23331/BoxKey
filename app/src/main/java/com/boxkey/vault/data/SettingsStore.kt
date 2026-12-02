package com.boxkey.vault.data

import android.content.Context
import android.content.SharedPreferences
import com.boxkey.vault.crypto.PasswordGenerator
import com.boxkey.vault.crypto.PasswordOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 外观模式：跟随系统 / 浅色 / 深色。 */
enum class ThemeMode(val label: String, val subtitle: String) {
    SYSTEM("跟随系统", "自动匹配系统浅色与深色外观"),
    LIGHT("浅色模式", "明亮克制的浅灰与纯白层次"),
    DARK("深色模式", "低眩光深曜石配色，适合暗光环境")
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

    fun setRelockTimeoutSec(sec: Int) {
        prefs.edit().putInt(KEY_RELOCK, sec).apply()
        _relockTimeoutSec.value = sec
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _themeMode.value = mode
    }

    fun setAllowScreenshot(allow: Boolean) {
        prefs.edit().putBoolean(KEY_ALLOW_SCREENSHOT, allow).apply()
        _allowScreenshot.value = allow
    }

    fun setHomeSortOrder(order: HomeSortOrder) {
        prefs.edit().putString(KEY_HOME_SORT_ORDER, order.name).apply()
        _homeSortOrder.value = order
    }

    fun setAutofillSavePrompt(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTOFILL_SAVE_PROMPT, enabled).apply()
        _autofillSavePrompt.value = enabled
    }

    // ---- 自定义受信任浏览器（自动填充把命中的包名当作浏览器进程） ----

    /**
     * 添加一个自定义浏览器包名。
     *
     * 不合法（不是至少两段的 Java 包名）或已存在时返回 `false`，且不产生任何写入；
     * 写入时始终构造新的 HashSet，绝不原地修改 `getStringSet` 返回的集合
     * （SharedPreferences 明确禁止修改其返回的 Set 实例）。
     */
    fun addCustomBrowserPackage(pkg: String): Boolean {
        val normalized = pkg.trim().lowercase()
        if (normalized.isEmpty() || !isValidPackageName(normalized)) return false
        val current = _customBrowserPackages.value
        if (normalized in current) return false
        val updated = current + normalized
        prefs.edit().putStringSet(KEY_CUSTOM_BROWSERS, HashSet(updated)).apply()
        _customBrowserPackages.value = updated
        return true
    }

    /** 移除自定义浏览器包名（大小写 / 首尾空白不敏感）；不存在时静默忽略。 */
    fun removeCustomBrowserPackage(pkg: String) {
        val normalized = pkg.trim().lowercase()
        if (normalized.isEmpty()) return
        val current = _customBrowserPackages.value
        if (normalized !in current) return
        val updated = current - normalized
        prefs.edit().putStringSet(KEY_CUSTOM_BROWSERS, HashSet(updated)).apply()
        _customBrowserPackages.value = updated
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
        const val KEY_ALLOW_SCREENSHOT = "allow_screenshot"
        const val KEY_LOCK_FAILED_ATTEMPTS = "lock_failed_attempts"
        const val KEY_LOCK_THROTTLE_UNTIL_MS = "lock_throttle_until_ms"
        const val KEY_LOCK_THROTTLE_UNTIL_ELAPSED_MS = "lock_throttle_until_elapsed_ms"
        const val KEY_LOCK_THROTTLE_DURATION_MS = "lock_throttle_duration_ms"
        const val KEY_HOME_SORT_ORDER = "home_sort_order"
        const val KEY_CLIPBOARD_CLEAR_SEC = "clipboard_clear_sec"
        const val KEY_BIOMETRIC_DISABLED = "biometric_disabled_by_user"
        const val KEY_AUTOFILL_SAVE_PROMPT = "autofill_save_prompt"
        const val KEY_CUSTOM_BROWSERS = "custom_browser_packages"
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

        /** 校验是否为合法包名（忽略首尾空白，允许大写）；空串 / 单段 / 非法字符一律 `false`。 */
        fun isValidPackageName(pkg: String): Boolean = PACKAGE_NAME_REGEX.matches(pkg.trim())
    }
}
