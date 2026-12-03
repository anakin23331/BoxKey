package com.boxkey.vault.util

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import com.boxkey.vault.data.AppLanguage
import com.boxkey.vault.data.SettingsStore
import java.util.Locale

/**
 * 应用级语言切换的唯一入口（API 29+）。
 *
 * 设计约束：
 * - 必须能在 `attachBaseContext()` 里工作 —— 此时 `Application` / DI 容器尚未初始化，
 *   因此只读 `SharedPreferences`，绝不触碰 [com.boxkey.vault.BoxKeyApp.container]；
 * - 任何异常（首次安装、prefs 损坏、脏数据）都回退 [AppLanguage.SYSTEM]，绝不让锁屏前崩溃；
 * - [AppLanguage.SYSTEM] 原样返回 `base`，让 Android 自己按系统语言选 `values-zh` / `values`，
 *   这样「跟随系统」在运行时切换系统语言时仍然自然生效。
 */
object LocaleHelper {

    /** 与 [SettingsStore] 共用同一个 prefs 文件，保证读取到的就是设置页写入的值。 */
    private const val PREFS_NAME = "boxkey_settings"

    /**
     * 把持久化的原始值解析成 [AppLanguage]。
     *
     * 正常写入的是枚举名（`SYSTEM` / `ZH_CN` / `EN`）；同时兼容 BCP-47 语言标签，
     * 便于旧版本 / 外部写入的数据平滑迁移。`null`、空白与无法识别的值统一回退 [AppLanguage.SYSTEM]。
     */
    fun parseLanguage(raw: String?): AppLanguage {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return AppLanguage.SYSTEM
        AppLanguage.entries
            .firstOrNull { it.name.equals(value, ignoreCase = true) }
            ?.let { return it }
        return when (value.lowercase(Locale.ROOT)) {
            "zh", "zh-cn", "zh_cn", "zh-hans", "zh-hans-cn" -> AppLanguage.ZH_CN
            "en", "en-us", "en-gb" -> AppLanguage.EN
            else -> AppLanguage.SYSTEM
        }
    }

    /**
     * [AppLanguage] → 具体 [Locale]。
     *
     * 返回 `null` 表示「跟随系统」：调用方必须原样使用 `base`，绝不能强行套一个默认 Locale。
     */
    fun resolveLocale(language: AppLanguage): Locale? = when (language) {
        AppLanguage.SYSTEM -> null
        AppLanguage.ZH_CN -> Locale.SIMPLIFIED_CHINESE
        AppLanguage.EN -> Locale.ENGLISH
    }

    /** 读取已保存的界面语言；prefs 不可用或数据损坏时安全回退 [AppLanguage.SYSTEM]。 */
    fun readLanguage(base: Context): AppLanguage = runCatching {
        val prefs = base.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        parseLanguage(prefs.getString(SettingsStore.KEY_APP_LANGUAGE, null))
    }.getOrDefault(AppLanguage.SYSTEM)

    /**
     * 为 Activity / Service 包一层带目标 Locale 的 Context。
     *
     * - [AppLanguage.SYSTEM]：直接返回 `base`，由系统资源框架自行匹配；
     * - 显式中文 / 英文：复制当前 Configuration，同时设置 `LocaleList` 与 `locale`
     *   （前者供 API 24+ 的资源选择，后者兼容仍读取单 Locale 的第三方库），
     *   再通过 `createConfigurationContext` 生成隔离的 Context；
     * - 构造失败时兜底返回 `base`，宁可沿用系统语言也不能拦住启动。
     */
    @Suppress("DEPRECATION")
    fun wrapContext(base: Context): Context {
        val locale = resolveLocale(readLanguage(base)) ?: return base
        return runCatching {
            val config = Configuration(base.resources.configuration)
            config.setLocales(LocaleList(locale))
            config.setLocale(locale)
            base.createConfigurationContext(config)
        }.getOrDefault(base)
    }
}
