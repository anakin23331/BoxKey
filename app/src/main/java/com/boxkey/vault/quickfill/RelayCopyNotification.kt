package com.boxkey.vault.quickfill

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.boxkey.vault.R

/**
 * 「通知栏接力复制」通知的构造与生命周期（单一出口，便于安全审计）。
 *
 * **零明文原则**：通知标题只放条目名称（截断 24 字），正文只放动作状态文案；
 * 用户名、密码、2FA 密钥、动态码一律不出现在通知里，也不进入任何 `PendingIntent` extras。
 * 按钮携带的只有一个 128-bit 随机 token（见 [EXTRA_TOKEN]），真正的凭据留在
 * [RelayCopyStore] 的进程内存里，接收器凭 token 现取现用。
 *
 * 通知本身也按最保守的可见性构造：`VISIBILITY_SECRET`（锁屏不展示）+ 静音低优先级渠道，
 * 3 分钟后自动消失（[RelayCopyStore.DEFAULT_TTL_MS]），与内存会话同时失效。
 */
object RelayCopyNotification {

    /** 专用渠道：低优先级、静音、不显示角标，避免打断用户正在录入的第三方 App。 */
    const val CHANNEL_ID = "boxkey_quick_fill_relay"

    /** 固定通知 id：同一时刻只允许存在一条接力通知。 */
    const val NOTIFICATION_ID = 0x424B01

    /** `PendingIntent` 里唯一允许携带的内容：一次性会话 token。 */
    const val EXTRA_TOKEN = "com.boxkey.vault.quickfill.EXTRA_TOKEN"

    const val ACTION_COPY_USERNAME = "com.boxkey.vault.quickfill.COPY_USERNAME"
    const val ACTION_COPY_PASSWORD = "com.boxkey.vault.quickfill.COPY_PASSWORD"
    const val ACTION_COPY_TOTP = "com.boxkey.vault.quickfill.COPY_TOTP"
    const val ACTION_DISMISS = "com.boxkey.vault.quickfill.DISMISS"

    /** 渠道展示名（用户可在系统设置里单独关掉）。 */
    private const val CHANNEL_NAME = "密盒速填接力复制"

    /** 渠道说明：解释这条通知为什么存在，避免用户误以为是后台常驻。 */
    private const val CHANNEL_DESCRIPTION = "临时承载复制密码 / 2FA 的快捷动作，3 分钟后自动消失"

    /** 每个动作独立请求码：不同动作必须拿到互不覆盖的 `PendingIntent`。 */
    private const val REQ_DELETE_INTENT = 100
    private const val REQ_COPY_PASSWORD = 101
    private const val REQ_COPY_TOTP = 102
    private const val REQ_DISMISS = 103
    private const val REQ_COPY_USERNAME = 104

    /** 通知标题里条目名称的最大长度：再长会折行挤掉状态文案。 */
    private const val TITLE_MAX_LENGTH = 24

    /** 一个快捷按钮的完整描述：动作、文案与 `PendingIntent` 请求码。 */
    private data class ActionSpec(val action: String, val title: String, val requestCode: Int)

    /**
     * 创建（或复用）静音低优先级渠道。
     *
     * 重复调用是幂等的：渠道一旦创建，后续只能由用户在系统设置里改重要性，
     * 因此这里先查后建，不覆盖用户选择。
     */
    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = CHANNEL_DESCRIPTION
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
            enableVibration(false)
            setSound(null, null)
        }
        runCatching { manager.createNotificationChannel(channel) }
    }

    /**
     * 是否具备发通知的能力：Android 13+ 需运行时授予 `POST_NOTIFICATIONS`，
     * 所有版本都还要看用户有没有在系统设置里整体关掉本应用的通知。
     */
    fun hasPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }
            .getOrDefault(false)
    }

    /**
     * 展示（或原地刷新）接力通知。
     *
     * 调用方必须传入**不含任何明文**的 [statusText]；本方法自己也不会去读
     * [RelaySession] 里的密码 / 密钥字段，从源头上杜绝明文进通知。
     *
     * @return 是否真的发出了通知；无权限时返回 `false` 且不改动现有通知。
     */
    @SuppressLint("MissingPermission")
    fun show(context: Context, session: RelaySession, statusText: String): Boolean {
        // 上面已显式检查过 POST_NOTIFICATIONS 与通知开关，notify 不会再触发权限异常。
        if (!hasPermission(context)) return false
        ensureChannel(context)

        val titleName = session.title.ifBlank { "账号" }.take(TITLE_MAX_LENGTH)
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_quick_fill)
            .setContentTitle("密盒速填 · $titleName")
            .setContentText(statusText)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(false)
            .setAutoCancel(false)
            .setTimeoutAfter(RelayCopyStore.DEFAULT_TTL_MS)
            .setDeleteIntent(
                actionPendingIntent(context, ACTION_DISMISS, session.token, REQ_DELETE_INTENT)
            )

        for (spec in actionSpecs(session)) {
            builder.addAction(
                0,
                spec.title,
                actionPendingIntent(context, spec.action, session.token, spec.requestCode)
            )
        }

        return runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
        }.isSuccess
    }

    /** 收起接力通知（用户结束接力、会话失效或金库重锁时调用）。 */
    fun cancel(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }

    /**
     * 按场景拼装快捷按钮，**总数不超过 3 个**且「结束」永远在最后。
     *
     * 顺序即操作顺序：复制密码 → 复制 2FA → （密码与 2FA 都为空且用户名可用时）复制账号 → 结束。
     */
    private fun actionSpecs(session: RelaySession): List<ActionSpec> {
        val specs = ArrayList<ActionSpec>(3)
        if (session.password.isNotEmpty()) {
            specs += ActionSpec(ACTION_COPY_PASSWORD, "复制密码", REQ_COPY_PASSWORD)
        }
        if (session.hasTotp) {
            specs += ActionSpec(ACTION_COPY_TOTP, "复制 2FA", REQ_COPY_TOTP)
        }
        // 密码与 2FA 都不存在时，用户名才是唯一能复制的内容；此时补上一个按钮也不会超过 3 个。
        if (specs.isEmpty() && session.username.isNotBlank()) {
            specs += ActionSpec(ACTION_COPY_USERNAME, "复制账号", REQ_COPY_USERNAME)
        }
        specs += ActionSpec(ACTION_DISMISS, "结束", REQ_DISMISS)
        return specs
    }

    /**
     * 构造**显式**广播 `PendingIntent`：目标固定为 [RelayCopyReceiver]（同包、非导出），
     * extras 里只有 token，且不可被外部篡改（`FLAG_IMMUTABLE`）。
     */
    private fun actionPendingIntent(
        context: Context,
        action: String,
        token: String,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, RelayCopyReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_TOKEN, token)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
