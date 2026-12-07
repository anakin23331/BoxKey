package com.boxkey.vault.autofill

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.service.autofill.Dataset
import android.service.autofill.Field
import android.service.autofill.InlinePresentation
import android.service.autofill.Presentations
import android.view.View
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import android.widget.inline.InlinePresentationSpec
import androidx.annotation.RequiresApi
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.v1.InlineSuggestionUi
import com.boxkey.vault.R

/**
 * 自动填充共享契约层（`BoxKeyAutofillService` 与 `AutofillAuthActivity` 共用）。
 *
 * 这里集中沉淀三件最容易写歪、且一旦写歪就只在部分 ROM / 部分 API 上崩的东西：
 * 1. 两个组件之间的 Intent 键（避免字符串各写一份、改名后静默失效）；
 * 2. 认证页的显式 `PendingIntent`（Android 14+ / targetSdk 34+ 强制显式 Component + `FLAG_MUTABLE`）；
 * 3. `RemoteViews` / `Dataset` 的版本分支构造（API 33+ `Presentations`；API 30–32 classic Builder +
 *    内联 4 参 `setValue`；API 29 classic Builder），以及 API 30+ 键盘内联建议（Inline Suggestions）。
 *
 * 所有 `Dataset` 构造都做了版本分支，因此本文件在 `compileSdk = 36` 下无弃用告警，
 * 且在 API 29–36 上不会触发 `NoSuchMethodError`。
 */
object AutofillContract {

    /** 启动 [AutofillAuthActivity] 的模式：`pick` = 选择已有账号填充；`save` = 保存新账号草稿。 */
    const val EXTRA_MODE = "boxkey_af_mode"

    /** 解锁态「搜索全部账号…」：进入认证页后由用户挑选条目。 */
    const val MODE_PICK = "pick"

    /** 解锁态捕获到未知登录表单：进入认证页确认是否把本次输入存入密盒。 */
    const val MODE_SAVE = "save"

    /** 请求方页面里各字段的 [AutofillId]（Parcelable，经 Intent 透传给认证页）。 */
    const val EXTRA_USERNAME_ID = "boxkey_af_username_id"
    const val EXTRA_PASSWORD_ID = "boxkey_af_password_id"
    const val EXTRA_OTP_ID = "boxkey_af_otp_id"

    /** OTP 模式标记（如 `totp`），供认证页决定是否走 2FA 列表。 */
    const val EXTRA_OTP_MODE = "boxkey_af_otp_mode"

    /** WebView / 浏览器表单的站点信息，用于匹配条目与展示来源。 */
    const val EXTRA_WEB_DOMAIN = "boxkey_af_web_domain"
    const val EXTRA_WEB_SCHEME = "boxkey_af_web_scheme"

    /** 原生 App 表单的包名与展示名。 */
    const val EXTRA_APP_PACKAGE = "boxkey_af_app_package"
    const val EXTRA_APP_LABEL = "boxkey_af_app_label"

    /*
     * `FillResponse#clientState` 的键（仅 ID 与域名/协议，**绝无任何明文**）。
     *
     * 系统会把 clientState 原样回传给 `onSaveRequest`，因此它是「填充时到底锁定了
     * 哪两个节点」的唯一可靠证据：保存期虚拟 `AutofillId` 可能漂移、密码框可能被
     * 站点清空、分类器可能把邮箱框错吸成密码框 —— 只有这里的固定绑定能防串位。
     */
    const val CLIENT_STATE_USERNAME_ID = "boxkey_cs_username_id"
    const val CLIENT_STATE_PASSWORD_ID = "boxkey_cs_password_id"
    const val CLIENT_STATE_WEB_DOMAIN = "boxkey_cs_web_domain"
    const val CLIENT_STATE_WEB_SCHEME = "boxkey_cs_web_scheme"

    /**
     * 填充时密码框是否来自**强密码信号**（Boolean）。
     *
     * 提交快照可能被站点降级（密码框被换成普通文本框 / 结构丢失），此时
     * `passwordFromStrongSignal` 会变 `false`；clientState 里这份填充时锁定的
     * 证据能保证「无用户名 + 密码像邮箱」的合法密码不会被误拒。
     */
    const val CLIENT_STATE_PASSWORD_STRONG = "boxkey_cs_password_strong"

    /**
     * [MODE_SAVE] 进程内待保存草稿的一次性随机令牌（明文密码绝不进入 PendingIntent extras）。
     *
     * 明文草稿只经 `PendingSaveStore` 交接。旧版「用户名 / 密码直接塞 extras」的兼容常量
     * 已在波次 S1C 彻底删除：[AutofillAuthActivity] 拿到 `MODE_SAVE` 却没有有效令牌时
     * 直接判定草稿失效，绝不退回读明文 extras（extras 会滞留 system_server 内存）。
     */
    const val EXTRA_SAVE_TOKEN = "boxkey_af_save_token"

    /** 固定 PendingIntent 请求码槽位（配合 FLAG_CANCEL_CURRENT 避免 AMS 句柄无限堆积）。 */
    const val REQ_PICK_LOCKED = 0x5201
    const val REQ_PICK_ACCOUNT = 0x5202
    const val REQ_PICK_OTP = 0x5203
    const val REQ_SAVE = 0x5204

    /**
     * 键盘内联建议（Inline Suggestions，Android 11+）归属 `PendingIntent` 的固定槽位。
     *
     * 归属点击必须落到密盒自己的主界面，绝不指向认证页：内联芯片可能被输入法在任意时刻
     * 展示 / 点击，若指向 `AutofillAuthActivity` 就会在没有目标 `AutofillId` 的情况下
     * 拉起一张空的认证页。固定槽位 + `FLAG_UPDATE_CURRENT` 保证 AMS 里只有一个句柄。
     */
    const val REQ_INLINE_ATTRIBUTION = 0x5210

    /**
     * 内联建议归属 Intent 的目标类名（主界面）。
     *
     * 与 [AUTH_ACTIVITY_CLASS] 同理保留为字符串常量：`Intent#setClassName(context, ...)`
     * 依然产出严格的显式 Component Intent，Android 14+ 对 `PendingIntent` 的显式性要求
     * 得以满足，同时不引入对 `MainActivity` 的编译期依赖。
     */
    const val MAIN_ACTIVITY_CLASS = "com.boxkey.vault.MainActivity"

    /**
     * [AutofillAuthActivity] 的完全限定类名。
     *
     * 刻意保留为字符串常量：本契约层与认证页同波落地时不会有编译期循环依赖，
     * 而 `Intent#setClassName(context, ...)` 依然是**严格的显式 Component Intent**
     * （系统据此校验 targetSdk 34+ 的 PendingIntent 可变性要求）。
     */
    const val AUTH_ACTIVITY_CLASS = "com.boxkey.vault.autofill.AutofillAuthActivity"

    /**
     * 构造自动填充下拉项的 [RemoteViews]（自适应系统深浅主题）。
     *
     * 布局仅使用 `LinearLayout` / `ImageView` / `TextView`，文字颜色取 `?android:attr/textColorPrimary`
     * 与 `textColorSecondary`，因此浅色与深色系统弹窗下都无需另建 night 资源。
     *
     * @param subtitle 为空时隐藏副标题行，避免下拉项出现空白第二行。
     */
    fun buildPresentation(
        context: Context,
        title: String,
        subtitle: String,
        iconRes: Int = R.drawable.ic_shortcut_key
    ): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.item_autofill_suggestion)
        rv.setImageViewResource(R.id.autofill_icon, iconRes)
        rv.setTextViewText(R.id.autofill_title, title)
        if (subtitle.isBlank()) {
            rv.setViewVisibility(R.id.autofill_subtitle, View.GONE)
        } else {
            rv.setViewVisibility(R.id.autofill_subtitle, View.VISIBLE)
            rv.setTextViewText(R.id.autofill_subtitle, subtitle)
        }
        return rv
    }

    /**
     * 构造可直接填充账号密码的 [Dataset]。
     *
     * API 33+ 走 `Presentations`（菜单 + 可选内联 `InlinePresentation`）+ `Dataset.Builder(Presentations)` + `setField(...)`；
     * API 30–32 走 classic `Dataset.Builder(RemoteViews)` + 4 参 `setValue(id, value, rv, inline)`
     * （这两个版本**没有** `Dataset.Builder#setInlinePresentation`）；
     * API 29 走原有 2 参 `setValue(...)`。
     *
     * @param inlinePresentation 键盘内联建议。刻意声明为 [Parcelable]（API 1 即存在）而不是
     *        `InlinePresentation`（API 30 新增）：既让 `minSdk = 29` 下无 `NewApi` Lint 告警，
     *        也保证旧调用方 100% 源码兼容。传 `null` 时行为与改造前完全一致。
     * @return `usernameId` / `passwordId` 全为空、或对应值均为空时返回 `null`（无可填内容，
     *         不要让系统弹出一个点了没反应的候选项）。
     */
    @Suppress("DEPRECATION") // API 29–32 分支的 classic Builder 在 API 33 被标记弃用，故整函数收敛告警
    fun buildAccountDataset(
        context: Context,
        title: String,
        username: String,
        password: String,
        usernameId: AutofillId?,
        passwordId: AutofillId?,
        inlinePresentation: Parcelable? = null
    ): Dataset? {
        if (usernameId == null && passwordId == null) return null

        // 有 id 但值为空 = 该字段没有可填内容，按「无此字段」处理。
        val unameId = usernameId?.takeIf { username.isNotBlank() }
        val pwdId = passwordId?.takeIf { password.isNotBlank() }
        if (unameId == null && pwdId == null) return null

        // 副标题只放用户名；密码永不进入下拉项文案，防止旁人一眼看到。
        val rv = buildPresentation(context, title, username.trim())

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val presentationsBuilder = Presentations.Builder().setMenuPresentation(rv)
            (inlinePresentation as? InlinePresentation)?.let { presentationsBuilder.setInlinePresentation(it) }
            val builder = Dataset.Builder(presentationsBuilder.build())
            if (unameId != null) {
                builder.setField(
                    unameId,
                    Field.Builder().setValue(AutofillValue.forText(username)).build()
                )
            }
            if (pwdId != null) {
                builder.setField(
                    pwdId,
                    Field.Builder().setValue(AutofillValue.forText(password)).build()
                )
            }
            return builder.build()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // API 30–32：内联建议只能塞进 `setValue` 的 4 参重载，没有 Presentations 通道。
            val inline = inlinePresentation as? InlinePresentation
            val builder = Dataset.Builder(rv)
            if (unameId != null) {
                val value = AutofillValue.forText(username)
                if (inline != null) builder.setValue(unameId, value, rv, inline) else builder.setValue(unameId, value)
            }
            if (pwdId != null) {
                val value = AutofillValue.forText(password)
                if (inline != null) builder.setValue(pwdId, value, rv, inline) else builder.setValue(pwdId, value)
            }
            return builder.build()
        }

        val builder = Dataset.Builder(rv)
        if (unameId != null) builder.setValue(unameId, AutofillValue.forText(username))
        if (pwdId != null) builder.setValue(pwdId, AutofillValue.forText(password))
        return builder.build()
    }

    /** 构造可直接填充 2FA 动态码的 [Dataset]（版本分支同 [buildAccountDataset]）。 */
    @Suppress("DEPRECATION")
    fun buildOtpDataset(
        context: Context,
        title: String,
        subtitle: String,
        code: String,
        otpId: AutofillId,
        inlinePresentation: Parcelable? = null
    ): Dataset {
        val rv = buildPresentation(context, title, subtitle)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val presentationsBuilder = Presentations.Builder().setMenuPresentation(rv)
            (inlinePresentation as? InlinePresentation)?.let { presentationsBuilder.setInlinePresentation(it) }
            return Dataset.Builder(presentationsBuilder.build())
                .setField(otpId, Field.Builder().setValue(AutofillValue.forText(code)).build())
                .build()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val inline = inlinePresentation as? InlinePresentation
            val builder = Dataset.Builder(rv)
            if (inline != null) {
                builder.setValue(otpId, AutofillValue.forText(code), rv, inline)
            } else {
                builder.setValue(otpId, AutofillValue.forText(code))
            }
            return builder.build()
        }

        return Dataset.Builder(rv)
            .setValue(otpId, AutofillValue.forText(code))
            .build()
    }

    /**
     * 构造需要跳转 [AutofillAuthActivity] 认证/选择的 [Dataset]。
     *
     * 典型用途：锁屏态「解锁密盒」与解锁态「搜索全部账号…」。
     * 这些候选项本身不带明文值，只声明「这些字段待填充」+ `setAuthentication(intentSender)`，
     * 由系统在用户点选后拉起认证页，认证通过再回填。
     *
     * @param fieldIds 所有目标字段，至少 1 个；重复 id 会被去重（同一字段无需重复声明，
     *                 免得下拉项的字段列表出现重复项）。
     * @param intentSender 必须由显式 Intent + `FLAG_MUTABLE` 构造（见 [buildAuthPendingIntent]），
     *                     系统需要回填目标 `AutofillId` 等 extras。
     * @param inlinePresentation 键盘内联建议（见 [buildInlinePresentation]）。类型为 [Parcelable]
     *                     而非 `InlinePresentation`，理由同 [buildAccountDataset]。
     * @return `fieldIds` 为空时返回 `null`。
     */
    @Suppress("DEPRECATION")
    fun buildAuthDataset(
        context: Context,
        title: String,
        subtitle: String,
        fieldIds: List<AutofillId>,
        intentSender: IntentSender,
        iconRes: Int = R.drawable.ic_shortcut_key,
        inlinePresentation: Parcelable? = null
    ): Dataset? {
        val ids = fieldIds.distinct()
        if (ids.isEmpty()) return null

        val rv = buildPresentation(context, title, subtitle, iconRes)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val presentationsBuilder = Presentations.Builder().setMenuPresentation(rv)
            (inlinePresentation as? InlinePresentation)?.let { presentationsBuilder.setInlinePresentation(it) }
            val builder = Dataset.Builder(presentationsBuilder.build())
            ids.forEach { id -> builder.setField(id, Field.Builder().build()) }
            builder.setAuthentication(intentSender)
            return builder.build()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // API 30–32：`Dataset.Builder` 没有 `setInlinePresentation`，只能走 4 参 `setValue`。
            val inline = inlinePresentation as? InlinePresentation
            val builder = Dataset.Builder(rv)
            ids.forEach { id ->
                if (inline != null) builder.setValue(id, null, rv, inline) else builder.setValue(id, null)
            }
            builder.setAuthentication(intentSender)
            return builder.build()
        }

        val builder = Dataset.Builder(rv)
        ids.forEach { id -> builder.setValue(id, null) }
        builder.setAuthentication(intentSender)
        return builder.build()
    }

    /**
     * 构造 Android 11+（API 30+）键盘内联建议（Inline Suggestions）的 [InlinePresentation]。
     *
     * ## 为什么要这么谨慎
     *
     * 内联建议由**第三方输入法**渲染：各家 OEM 的 `InlinePresentationSpec.style` 五花八门，
     * 解析失败、版本不支持、图标缺失都可能抛异常。本服务跑在系统可见的 Binder 线程上，
     * 任何未捕获异常都会被记成「填充服务崩溃」，因此这里整段包在 `runCatching` 里，
     * 任何异常都静默退化成 `null`（调用方随即回退到传统下拉菜单，功能不受影响）。
     *
     * ## 归属 PendingIntent
     *
     * 显式指向主界面（[MAIN_ACTIVITY_CLASS]）而非认证页：内联芯片可能在任意时刻被点击，
     * 落到认证页会得到一张没有目标字段的空认证页。`FLAG_IMMUTABLE` 是 Android 12+ 对
     * 归属类 PendingIntent 的强制要求，`FLAG_UPDATE_CURRENT` 复用固定槽位
     * （[REQ_INLINE_ATTRIBUTION]）避免 AMS 句柄堆积。
     *
     * @param spec 输入法给出的单条内联建议规格；`null` 表示本次不支持内联。
     * @param contentDescription 无障碍描述。传 `null` 时回退「标题, 副标题」；
     *        2FA 芯片必须显式传入**脱敏**文案（只写「填充 X 验证码」，绝不带 6 位实时动态码）——
     *        `AccessibilityService` 可以读走 `contentDescription`，把动态码写进去等于把
     *        一次性密码持续广播给屏幕阅读器 / 无障碍类恶意应用。
     * @return 不支持 / 规格为空 / 任何异常时返回 `null`。
     */
    @RequiresApi(Build.VERSION_CODES.R)
    @SuppressLint("RestrictedApi") // `InlineSuggestionUi.Content#getSlice` 带 @RestrictTo，故收敛 RestrictedApi
    fun buildInlinePresentation(
        context: Context,
        spec: InlinePresentationSpec?,
        title: String,
        subtitle: String = "",
        iconRes: Int = R.drawable.ic_shortcut_key,
        pinned: Boolean = false,
        contentDescription: String? = null
    ): InlinePresentation? {
        if (spec == null) return null

        return runCatching {
            // 输入法只认自己声明支持的 UI 版本；不匹配时必须放弃内联，回退下拉菜单。
            if (!UiVersions.getVersions(spec.style).contains(UiVersions.INLINE_UI_VERSION_1)) {
                return@runCatching null
            }

            val attribution = PendingIntent.getActivity(
                context,
                REQ_INLINE_ATTRIBUTION,
                Intent().setClassName(context, MAIN_ACTIVITY_CLASS),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val builder = InlineSuggestionUi.newContentBuilder(attribution).setTitle(title)
            if (subtitle.isNotBlank()) builder.setSubtitle(subtitle)
            builder
                .setStartIcon(Icon.createWithResource(context, iconRes))
                // 显式文案优先（2FA 脱敏入口）；否则回退「标题, 副标题」。
                .setContentDescription(
                    contentDescription?.takeIf { it.isNotBlank() }
                        ?: if (subtitle.isBlank()) title else "$title, $subtitle"
                )

            InlinePresentation(builder.build().slice, spec, pinned)
        }.getOrNull()
    }

    /**
     * 构造指向 [AutofillAuthActivity] 的显式 [PendingIntent]。
     *
     * - 显式 Component：`Intent().setClassName(context, AUTH_ACTIVITY_CLASS)`，
     *   Android 14+（targetSdk 34+）明确禁止隐式 Intent 作为可变 PendingIntent 的基底；
     * - `FLAG_MUTABLE`：系统需要回填 `EXTRA_USERNAME_ID` 等 extras，不可用 IMMUTABLE；
     * - `FLAG_CANCEL_CURRENT`：同一 requestCode 槽位重建时立刻作废旧句柄。既避免旧句柄
     *   携带过期的 `AutofillId` 被重放，也让固定槽位（[REQ_PICK_LOCKED] / [REQ_PICK_ACCOUNT] /
     *   [REQ_PICK_OTP] / [REQ_SAVE]）始终只对应 AMS 里的一个句柄，不会随填充次数堆积。
     *   注意：**同一槽位在同一份 `FillResponse` 内只能出现一次**，否则后建的那个会把先建的作废。
     *
     * @param extrasBuilder 在 Intent 上追加 extras 的 lambda（如模式、AutofillId、站点信息）。
     */
    fun buildAuthPendingIntent(
        context: Context,
        requestCode: Int,
        extrasBuilder: Intent.() -> Unit
    ): PendingIntent {
        val intent = Intent()
            .setClassName(context, AUTH_ACTIVITY_CLASS)
            .apply(extrasBuilder)
        val flags = PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_MUTABLE
        return PendingIntent.getActivity(context, requestCode, intent, flags)
    }
}

/**
 * 兼容读取 Intent 里的 [AutofillId]（API 33+ 用类型安全重载，旧版回退反射式泛型读取）。
 *
 * 认证页从系统回传的 Intent 取字段 id 时统一走这里，避免各处重复写版本分支。
 */
@Suppress("DEPRECATION") // 旧系统分支的 getParcelableExtra(String) 在 API 33 被标记弃用
fun Intent.getAutofillIdExtra(key: String): AutofillId? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getParcelableExtra(key, AutofillId::class.java)
    } else {
        val legacy: Parcelable? = getParcelableExtra(key)
        legacy as? AutofillId
    }
}

/**
 * 兼容读取 `Bundle` 里的 [AutofillId]（用于 `FillResponse#clientState` 回读）。
 *
 * API 33+ 用类型安全重载，旧版回退 `getParcelable(String) as? AutofillId`，
 * 与 [Intent.getAutofillIdExtra] 保持同一套版本分支语义。
 */
@Suppress("DEPRECATION") // 旧系统分支的 getParcelable(String) 在 API 33 被标记弃用
fun Bundle.getAutofillIdCompat(key: String): AutofillId? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getParcelable(key, AutofillId::class.java)
    } else {
        val legacy: Parcelable? = getParcelable(key)
        legacy as? AutofillId
    }
}
