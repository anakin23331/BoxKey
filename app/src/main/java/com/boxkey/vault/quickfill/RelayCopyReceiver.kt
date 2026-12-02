package com.boxkey.vault.quickfill

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.crypto.TotpAlgorithm
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.ui.copyToClipboard
import com.boxkey.vault.vault.VaultState
import kotlinx.coroutines.launch

/**
 * 接力通知的动作接收器（manifest 中 `exported=false`，只接受本应用发出的显式广播）。
 *
 * 收到的 Intent 里**只有 action 与一次性 token**，没有任何明文。每次动作都重新走一遍门禁：
 * 1. [com.boxkey.vault.di.AppContainer.enforceRelockIfExpired] 同步判定后台超时，到点立即落锁；
 * 2. 金库必须仍处于 [VaultState.Unlocked]，否则清掉会话与通知（锁屏后不留可复制凭据）；
 * 3. token 必须能换回未过期会话，否则只收起通知。
 *
 * 复制统一走 [copyToClipboard]`(sensitive = true)`：沿用现有的「敏感标记 + 定时自动清空」
 * 机制，不在这里另造一套剪贴板逻辑。
 */
class RelayCopyReceiver : BroadcastReceiver() {

    /** 一次动作最终要写进剪贴板的内容，以及通知/Toast 各自需要的文案。 */
    private data class CopyPayload(
        val label: String,
        val value: String,
        val statusText: String,
        val toastText: String
    )

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val token = intent.getStringExtra(RelayCopyNotification.EXTRA_TOKEN)

        val app = context.applicationContext as? BoxKeyApp ?: return
        val appContext = context.applicationContext
        val store = app.container.relayCopyStore

        // 用户主动结束（点「结束」或划掉通知）：立刻丢弃内存会话并收起通知，不做任何校验。
        if (action == RelayCopyNotification.ACTION_DISMISS) {
            store.clear(token)
            RelayCopyNotification.cancel(appContext)
            return
        }
        if (action != RelayCopyNotification.ACTION_COPY_USERNAME &&
            action != RelayCopyNotification.ACTION_COPY_PASSWORD &&
            action != RelayCopyNotification.ACTION_COPY_TOTP
        ) {
            return
        }

        // 同步门禁：进程在后台且已超过重锁超时 → 这一刻就锁库，绝不用过期会话里的密码。
        app.container.enforceRelockIfExpired()

        val unlocked = app.container.vaultManager.state.value as? VaultState.Unlocked
        if (unlocked == null) {
            store.clear()
            RelayCopyNotification.cancel(appContext)
            return
        }

        val session = store.get(token)
        if (session == null) {
            // 已过期（3 分钟）或 token 不匹配：收掉通知，避免留下点不动的按钮。
            RelayCopyNotification.cancel(appContext)
            return
        }

        val payload = when (action) {
            RelayCopyNotification.ACTION_COPY_USERNAME ->
                session.username.takeIf { it.isNotBlank() }?.let {
                    CopyPayload(
                        label = CLIP_LABEL_USERNAME,
                        value = it,
                        statusText = "已复制用户名 · 点下方按钮继续复制密码",
                        toastText = "已复制用户名"
                    )
                } ?: run {
                    toast(appContext, "没有可复制的用户名")
                    return
                }

            RelayCopyNotification.ACTION_COPY_PASSWORD ->
                session.password.takeIf { it.isNotEmpty() }?.let {
                    CopyPayload(
                        label = CLIP_LABEL_PASSWORD,
                        value = it,
                        statusText = "已复制密码 · 用完可点「结束」清除通知",
                        toastText = "已复制密码"
                    )
                } ?: run {
                    toast(appContext, "没有可复制的密码")
                    return
                }

            else -> totpPayload(appContext, session) ?: return
        }

        copyToClipboard(appContext, payload.label, payload.value, sensitive = true)

        // 使用记录异步补写：协程只捕获 id，不把整份会话（含明文）留在后台任务里。
        val accountId = session.accountId
        val totpId = session.totpId.takeIf { action == RelayCopyNotification.ACTION_COPY_TOTP }
        app.container.appScope.launch {
            runCatching { unlocked.vault.accounts.touch(accountId) }
            if (totpId != null) runCatching { unlocked.vault.totps.touch(totpId) }
        }

        RelayCopyNotification.show(appContext, session, payload.statusText)
        toast(appContext, payload.toastText)
    }

    /**
     * 现算 2FA 动态码并组装复制内容。
     *
     * 动态码**绝不预置在通知里**：只有用户按下按钮的这一刻才计算，避免过期的旧码被粘走。
     * 密钥损坏或已被清空时给出明确失败反馈，而不是往剪贴板写一段空白。
     */
    private fun totpPayload(context: Context, session: RelaySession): CopyPayload? {
        val code = runCatching {
            TotpGenerator.generateCode(
                secret = session.totpSecret.orEmpty(),
                algorithm = TotpAlgorithm.from(session.totpAlgorithm),
                digits = session.totpDigits,
                period = session.totpPeriod
            )
        }.getOrNull()
        if (code == null) {
            RelayCopyNotification.show(context, session, STATUS_TOTP_FAILED)
            toast(context, "无法生成 2FA 动态码")
            return null
        }
        return CopyPayload(
            label = CLIP_LABEL_TOTP,
            value = code.code,
            statusText = "已复制 2FA 动态码（剩余 ${code.remainingSeconds}s）",
            toastText = "已复制 2FA 动态码"
        )
    }

    /**
     * 用户此刻停留在第三方 App 内，看不到密盒界面：必须用 Toast 给出**即时、无歧义**的反馈，
     * 否则「到底复制成功没有」只能靠去粘贴一次来试探。
     */
    private fun toast(context: Context, text: String) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        /** 剪贴板条目说明：锁屏外可见的只有这段标签，绝不暴露账号或密码内容。 */
        const val CLIP_LABEL_USERNAME = "密盒 · 用户名"
        const val CLIP_LABEL_PASSWORD = "密盒 · 密码"
        const val CLIP_LABEL_TOTP = "密盒 · 2FA 动态码"

        /** 密钥损坏 / 被清空时的通知状态文案（不透露密钥本身）。 */
        const val STATUS_TOTP_FAILED = "2FA 动态码生成失败 · 可回密盒查看"
    }
}
