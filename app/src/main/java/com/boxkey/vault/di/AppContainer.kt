package com.boxkey.vault.di

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import com.boxkey.vault.autofill.PendingSaveStore
import com.boxkey.vault.crypto.VaultCrypto
import com.boxkey.vault.data.SettingsStore
import com.boxkey.vault.lan.LanTransferServer
import com.boxkey.vault.quickfill.RelayCopyNotification
import com.boxkey.vault.quickfill.RelayCopyStore
import com.boxkey.vault.util.ImageExporter
import com.boxkey.vault.vault.AutoBackupCoordinator
import com.boxkey.vault.vault.BackupManager
import com.boxkey.vault.vault.BackupUploader
import com.boxkey.vault.vault.ExportDirKind
import com.boxkey.vault.vault.VaultManager
import com.boxkey.vault.vault.VaultState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsStore(appContext)
    val crypto = VaultCrypto(appContext)
    val vaultManager = VaultManager(appContext, crypto)

    /**
     * 自动填充 [com.boxkey.vault.autofill.AutofillContract.MODE_SAVE] 的进程内一次性草稿容器：
     * 明文密码只在内存中经一次性 token 交接，绝不进入 `PendingIntent` extras（AMS 内存）。
     * 重锁时随 [vaultManager] 的 `onLocked` 一并 [PendingSaveStore.clearAll]。
     */
    val pendingSaveStore = PendingSaveStore()

    /**
     * 状态栏「密盒速填」通知栏接力复制的进程内一次性会话容器：
     * 明文仅滞留内存并通过随机 token 索引，重锁时立即清空并撤销通知。
     */
    val relayCopyStore = RelayCopyStore()

    /**
     * 局域网「扫码传密」嵌入式端到端加密工作台服务端：
     * 重锁时强制停服并清零会话密钥，绝不在锁屏态继续暴露金库数据。
     */
    val lanTransferServer = LanTransferServer(appScope, appContext.assets)

    /**
     * 导入/导出流程进行中时豁免后台重锁（M3）：
     * 去文件选择器挑文件回来不应被 30 秒超时锁打断；流程结束/取消即复位。
     */
    val backupOperationActive = MutableStateFlow(false)

    /**
     * 桌面快捷方式待消费目标（v0.13.0）：MainActivity 从 Intent 写入，
     * 解锁后的 BoxKeyRoot / HomeScreen 消费一次并复位为 null。
     * 取值使用 [ShortcutTarget] 中的常量。
     */
    val pendingShortcut = MutableStateFlow<String?>(null)

    /** 外部文件管理器打开 `.boxkey` / `.csv` 时的待消费文件（必须等金库解锁后再由设置页消费）。 */
    data class PendingExternalImport(val uri: Uri, val kind: ExportDirKind?)

    val pendingExternalImport = MutableStateFlow<PendingExternalImport?>(null)

    fun consumePendingExternalImport(): PendingExternalImport? {
        val current = pendingExternalImport.value ?: return null
        pendingExternalImport.value = null
        return current
    }

    /**
     * 外部系统界面（相册选图、相机权限、SAF 文件选择）的引用计数式重锁豁免：
     * 这些界面可能停留超过重锁超时，回来时不应被误判为「后台超时」。
     * 成对调用 [beginRelockExemption] / [endRelockExemption]，计数不会低于 0。
     */
    private val relockExemptCount = java.util.concurrent.atomic.AtomicInteger(0)

    /**
     * 保护 [foregroundActivities] / [backgroundSinceElapsedMs] / [backgroundRelockJob] /
     * [exemptionStartedAtElapsedMs] 的锁。
     *
     * 这些字段会被 UI 线程（`Activity` 生命周期）、自动填充服务线程与
     * [appScope] 上的定时任务同时读写，故统一同步。
     */
    private val relockLock = Any()

    /** 当前处于「已 start 未 stop」状态的 Activity 数：> 0 表示进程确实在前台。 */
    private var foregroundActivities = 0

    /** 进入后台的时刻（`SystemClock.elapsedRealtime()`）；0 表示不在后台计时中。 */
    private var backgroundSinceElapsedMs = 0L

    /** 后台定时重锁任务：每轮进出后台重新调度，前台/重锁时取消。 */
    private var backgroundRelockJob: Job? = null

    /**
     * 本轮重锁豁免的起点（`SystemClock.elapsedRealtime()`）；0 表示当前没有生效中的豁免。
     *
     * 用途：给豁免加一条**硬上限**。`backupOperationActive` 或计数器一旦因异常流程泄漏，
     * 原来的 `if (exempt) return false` 会让重锁被永久废除；有了起点时间，豁免最多续命
     * [RelockPolicy.MAX_EXEMPTION_MS]（10 分钟），过期后照常落锁。受 [relockLock] 保护。
     */
    private var exemptionStartedAtElapsedMs = 0L

    fun beginRelockExemption() {
        relockExemptCount.incrementAndGet()
        synchronized(relockLock) {
            if (exemptionStartedAtElapsedMs <= 0L) {
                exemptionStartedAtElapsedMs = SystemClock.elapsedRealtime()
            }
        }
    }

    fun endRelockExemption() {
        val remaining = relockExemptCount.updateAndGet { if (it > 0) it - 1 else 0 }
        // 豁免归零时若仍在后台，必须刷新后台起点并重新调度定时重锁：
        // 否则之前那一轮定时任务早已在豁免期内放弃，豁免结束后就再也不会锁屏。
        val reschedule = synchronized(relockLock) {
            // 豁免整体结束时把起点归零：下一轮豁免重新计时，不会把上一轮的时长续进去。
            refreshExemptionStartLocked(SystemClock.elapsedRealtime())
            if (remaining == 0 && foregroundActivities == 0 &&
                vaultManager.state.value is VaultState.Unlocked
            ) {
                backgroundSinceElapsedMs = SystemClock.elapsedRealtime()
                true
            } else {
                false
            }
        }
        if (reschedule) scheduleBackgroundRelockLocked()
    }

    /**
     * 备份导入/导出流程的开始与结束（[backupOperationActive] 的受控入口）。
     *
     * 与直接给 `backupOperationActive.value` 赋值等价，但会顺手维护豁免起点，
     * 并保证「结束」这一刻重新开始后台计时：否则流程异常结束后不会再有事件把重锁调度起来。
     */
    fun setBackupOperationActive(active: Boolean) {
        backupOperationActive.value = active
        val reschedule = synchronized(relockLock) {
            refreshExemptionStartLocked(SystemClock.elapsedRealtime())
            if (!active && foregroundActivities == 0 &&
                vaultManager.state.value is VaultState.Unlocked &&
                !isRelockExempt()
            ) {
                backgroundSinceElapsedMs = SystemClock.elapsedRealtime()
                true
            } else {
                false
            }
        }
        if (reschedule) scheduleBackgroundRelockLocked()
    }

    fun isRelockExempt(): Boolean = backupOperationActive.value || relockExemptCount.get() > 0

    /**
     * 维护 [exemptionStartedAtElapsedMs]：豁免生效且尚未记起点就记为 [nowElapsedMs]；
     * 豁免不存在则归零。**必须在 [relockLock] 内调用。**
     */
    private fun refreshExemptionStartLocked(nowElapsedMs: Long) {
        if (isRelockExempt()) {
            if (exemptionStartedAtElapsedMs <= 0L) exemptionStartedAtElapsedMs = nowElapsedMs
        } else {
            exemptionStartedAtElapsedMs = 0L
        }
    }

    /**
     * Activity 进入 `onStart` 时登记（进程级前台计数 +1）。
     *
     * 从 `0 -> 1` 这一次要做两件事，顺序不能反：
     * 1. 先同步执行 [enforceRelockIfExpired]（此刻计数仍为 0，才能按「刚从后台回来」判定）；
     * 2. 再取消后台定时任务并清零后台起点（已经回到前台，计时作废）。
     *
     * 另外这一刻是「后台清剪贴板可能失败」的唯一补救窗口，见 [recheckPendingSensitiveClip]。
     */
    fun onActivityStarted(nowElapsedMs: Long = SystemClock.elapsedRealtime()) {
        val enteringForeground = synchronized(relockLock) { foregroundActivities == 0 }
        if (enteringForeground) {
            enforceRelockIfExpired(nowElapsedMs)
            synchronized(relockLock) {
                backgroundRelockJob?.cancel()
                backgroundRelockJob = null
                backgroundSinceElapsedMs = 0L
            }
        }
        synchronized(relockLock) {
            foregroundActivities += 1
            refreshExemptionStartLocked(nowElapsedMs)
        }
        // 回到前台：之前若因 Android 10+ 后台禁止读剪贴板（或个别 OEM 拦截 clear）没能清干净，
        // 在这里复核一次——这是唯一能读到剪贴板内容、判断「仍是我写进去的那条」的时机。
        recheckPendingSensitiveClip()
    }

    /**
     * Activity 进入 `onStop` 时登记（进程级前台计数 -1，不会低于 0）。
     *
     * 计数真正归零且金库处于解锁态时，说明整个进程已退到后台：记录后台起点并调度一次
     * 真实定时重锁。多 Activity / 多窗口场景下只有最后一个 stop 才算「进后台」。
     */
    fun onActivityStopped(nowElapsedMs: Long = SystemClock.elapsedRealtime()) {
        val becameBackground = synchronized(relockLock) {
            foregroundActivities = (foregroundActivities - 1).coerceAtLeast(0)
            // 进后台这一刻顺手刷新豁免起点：豁免若已生效，10 分钟硬上限从这里（或更早）起算。
            refreshExemptionStartLocked(nowElapsedMs)
            if (foregroundActivities == 0 && vaultManager.state.value is VaultState.Unlocked) {
                backgroundSinceElapsedMs = nowElapsedMs
                true
            } else {
                false
            }
        }
        if (becameBackground) scheduleBackgroundRelockLocked()
    }

    /**
     * 同步重锁门禁：若「进程在后台」且后台时长已达用户设定的超时，立即锁库。
     *
     * 调用方：`BoxKeyAutofillService`（系统在不唤醒 UI 的情况下查询金库，不能等 Activity 回调）
     * 与 [onActivityStarted]。
     *
     * @return 本次调用是否真的触发了重锁。
     */
    fun enforceRelockIfExpired(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean {
        val expired = synchronized(relockLock) {
            refreshExemptionStartLocked(nowElapsedMs)
            if (foregroundActivities != 0) return@synchronized false
            if (vaultManager.state.value !is VaultState.Unlocked) return@synchronized false
            val shouldLock = RelockPolicy.shouldLock(
                timeoutSec = settings.relockTimeoutSec.value,
                backgroundSinceElapsedMs = backgroundSinceElapsedMs,
                nowElapsedMs = nowElapsedMs,
                exempt = isRelockExempt(),
                exemptionStartedElapsedMs = exemptionStartedAtElapsedMs,
                maxExemptionMs = RelockPolicy.MAX_EXEMPTION_MS
            )
            if (shouldLock) {
                // 先撤掉待触发的定时任务并清计时，锁库本身放到锁外做（close 数据库可能较慢）。
                backgroundRelockJob?.cancel()
                backgroundRelockJob = null
                backgroundSinceElapsedMs = 0L
                exemptionStartedAtElapsedMs = 0L
            }
            shouldLock
        }
        if (expired) vaultManager.lock()
        return expired
    }

    /**
     * 按当前设置调度一次「到点即锁」的后台任务（调用方须已确认进程在后台且金库解锁）。
     *
     * 到点后重新在同步锁内复核：期间用户可能已回到前台、已开启豁免、或被手动重锁，
     * 任一情况都不应再锁一次。
     *
     * 豁免存在时不能只按「用户超时」定终局：豁免最多续命 [RelockPolicy.MAX_EXEMPTION_MS]，
     * 因此首次等待取 `maxOf(超时时长, 豁免剩余时长)`；到点若仍被**有效**豁免挡着（典型是
     * 定时器排好之后才开始的豁免），再按 `maxOf(后台起点 + 超时, 豁免起点 + 硬上限)` 补一次复检，
     * 保证：
     * - 豁免一旦超过 10 分钟必定落锁（不会被「读到时正被豁免」永久拖住）；
     * - 用户把超时设得很长时也不会被提前收掉定时器。
     */
    private fun scheduleBackgroundRelockLocked() {
        val timeoutSec = settings.relockTimeoutSec.value
        if (timeoutSec <= 0) return
        synchronized(relockLock) {
            backgroundRelockJob?.cancel()
            val timeoutMs = timeoutSec * 1000L
            val exemptionStart = exemptionStartedAtElapsedMs
            val exemptionRemainingMs = if (exemptionStart > 0L) {
                (exemptionStart + RelockPolicy.MAX_EXEMPTION_MS - SystemClock.elapsedRealtime())
                    .coerceIn(0L, RelockPolicy.MAX_EXEMPTION_MS)
            } else {
                0L
            }
            backgroundRelockJob = appScope.launch {
                delay(maxOf(timeoutMs, exemptionRemainingMs))
                while (true) {
                    var locked = false
                    var waitMs = 0L
                    synchronized(relockLock) {
                        val now = SystemClock.elapsedRealtime()
                        refreshExemptionStartLocked(now)
                        // 已回到前台 / 已锁定 / 不在后台计时：这一轮定时任务无事可做
                        if (foregroundActivities != 0 ||
                            vaultManager.state.value !is VaultState.Unlocked ||
                            backgroundSinceElapsedMs <= 0L
                        ) {
                            return@launch
                        }
                        val shouldLock = RelockPolicy.shouldLock(
                            timeoutSec = timeoutSec,
                            backgroundSinceElapsedMs = backgroundSinceElapsedMs,
                            nowElapsedMs = now,
                            exempt = isRelockExempt(),
                            exemptionStartedElapsedMs = exemptionStartedAtElapsedMs,
                            maxExemptionMs = RelockPolicy.MAX_EXEMPTION_MS
                        )
                        if (shouldLock) {
                            backgroundRelockJob = null
                            backgroundSinceElapsedMs = 0L
                            exemptionStartedAtElapsedMs = 0L
                            locked = true
                        } else {
                            // 仍被有效豁免挡着：在「用户超时到点」与「豁免硬上限到点」中较晚的那一刻再来。
                            // 没有生效豁免时（起点为 0）只看用户超时，绝不会把复检拖到硬上限处。
                            val exemptionDeadline = if (exemptionStartedAtElapsedMs > 0L) {
                                exemptionStartedAtElapsedMs + RelockPolicy.MAX_EXEMPTION_MS
                            } else {
                                0L
                            }
                            waitMs = maxOf(
                                backgroundSinceElapsedMs + timeoutMs,
                                exemptionDeadline
                            ) - now
                        }
                    }
                    if (locked) {
                        vaultManager.lock()
                        return@launch
                    }
                    if (waitMs <= 0L) return@launch
                    delay(waitMs.coerceAtLeast(1_000L))
                }
            }
        }
    }

    /** 备份上传器（ADR-008）。 */
    val backupUploader = BackupUploader()

    /** 自动备份编排（ADR-008）：由 [VaultManager.onPasswordUnlocked] 钩子驱动。 */
    val autoBackup = AutoBackupCoordinator(
        context = appContext,
        vaultManager = vaultManager,
        uploader = backupUploader,
        scope = appScope,
        includePromptImages = { !settings.backupExcludeImages.value }
    )

    /** 剪贴板自动清空的单个可取消计时：连续复制时自动取消旧计时，只保留最后一次。 */
    private var clipboardClearJob: Job? = null

    /**
     * 待清空的敏感剪贴板内容的 SHA-256 摘要（十六进制）；null 表示没有待清项。
     *
     * 只存摘要不存明文：定时协程、字段、日志里都不会出现密码原文。
     * Android 10+ 在后台读剪贴板会直接返回 null（系统屏蔽），此时不能「读不到就算了」，
     * 必须保留摘要，等下次回到前台复核（见 [recheckPendingSensitiveClip]）。
     */
    @Volatile
    private var pendingSensitiveClipHash: String? = null

    /**
     * 一次性 2FA 扫码结果通道（进程内 [java.util.concurrent.atomic.AtomicReference]）。
     *
     * 明文 `otpauth://...secret=...` 绝不走 `NavController` 路由参数、`NavBackStackEntry.arguments`
     * 或 `SavedStateHandle`——那些都会被塞进 `Bundle`（可能被系统落盘）。这里只在内存里交接一次，
     * 消费即清空；金库锁屏时同样立即置空。
     */
    private val pendingScannedTotp = java.util.concurrent.atomic.AtomicReference<String?>(null)

    /** 扫码页写入一次性结果；调用方随后只负责导航，不再携带任何明文参数。 */
    fun putScannedTotpUri(uri: String) {
        pendingScannedTotp.set(uri)
    }

    /** 消费并立即清空一次性扫码结果（`getAndSet(null)`，天然只交付一次）。 */
    fun consumeScannedTotpUri(): String? = pendingScannedTotp.getAndSet(null)

    init {
        // 冷启动：先抹掉上次异常退出可能残留在 cacheDir/shared_images 的明文参考图
        appScope.launch(Dispatchers.IO) {
            runCatching { ImageExporter.clearAllCache(appContext) }
        }
        // 主密码解锁成功 → 顺带判断 7 天周期并备份/上传（KEK 用完即弃，见 ADR-008）
        vaultManager.onPasswordUnlocked = { session, kek, salt, iterations ->
            autoBackup.onPasswordUnlocked(session, kek, salt, iterations)
        }
        // 会话打开（主密码 / 生物识别 / 首次建库）→ 后台清理过期回收站 + 刷新自动备份到期标记
        vaultManager.onSessionOpened = { session ->
            appScope.launch(Dispatchers.IO) {
                runCatching { session.trash.purgeExpired() }
                runCatching { autoBackup.refreshOverdue(session) }
            }
            // 极端后台解锁态（如自动填充服务在进程无前台 Activity 时完成解锁）：
            // 没有任何 Activity 会再走 onActivityStopped，必须在这里自己起后台计时，否则永不重锁。
            val schedule = synchronized(relockLock) {
                if (foregroundActivities == 0) {
                    backgroundSinceElapsedMs = SystemClock.elapsedRealtime()
                    true
                } else {
                    false
                }
            }
            if (schedule) scheduleBackgroundRelockLocked()
        }
        // 重锁 → 清掉解锁态才有效的到期标记 + 丢弃待保存明文草稿 + 停掉后台定时任务
        vaultManager.onLocked = {
            autoBackup.clearOverdue()
            pendingSaveStore.clearAll()
            // 状态栏速填接力会话与局域网传密服务必须随重锁立刻终止并清除内存凭据
            relayCopyStore.clear()
            RelayCopyNotification.cancel(appContext)
            lanTransferServer.stop()
            // 一次性扫码交接的明文 otpauth:// 随会话一起作废，绝不留到下一次解锁
            pendingScannedTotp.set(null)
            // 会话结束 = 一切豁免的依据都不存在了：强行复位，杜绝「永久免锁」的泄漏状态
            backupOperationActive.value = false
            relockExemptCount.set(0)
            val pendingClipHash = pendingSensitiveClipHash
            synchronized(relockLock) {
                backgroundRelockJob?.cancel()
                backgroundRelockJob = null
                backgroundSinceElapsedMs = 0L
                exemptionStartedAtElapsedMs = 0L
            }
            // 有待清的敏感剪贴板就别等定时器了：此刻立刻试一次（重锁后即便清不掉也不再有机会）
            clipboardClearJob?.cancel()
            clipboardClearJob = null
            if (pendingClipHash != null) {
                appScope.launch(Dispatchers.Main) {
                    runCatching {
                        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val clip = cm.primaryClip
                        val current = clip?.takeIf { it.itemCount > 0 }
                            ?.getItemAt(0)
                            ?.coerceToText(appContext)
                            ?.toString()
                        // 读不到（后台被屏蔽）或仍是我们写进去的那条 → 尽力清空；
                        // 能读到且已被用户换成别的内容 → 绝不误清。
                        if (current == null || sha256Hex(current) == pendingClipHash) {
                            clearClipboardBestEffort(cm)
                        }
                    }
                    if (pendingSensitiveClipHash == pendingClipHash) {
                        pendingSensitiveClipHash = null
                    }
                }
            }
            // 分享参考图留下的明文 JPEG 缓存同样随重锁彻底清除
            appScope.launch(Dispatchers.IO) {
                runCatching { ImageExporter.clearAllCache(appContext) }
            }
        }
    }

    /**
     * 调度一次「比对后清空」剪贴板。
     *
     * 防误清：到时先读系统当前剪贴板文本，**只有仍等于 [expectedValue]** 才清空。
     * 用户中途复制了别的内容（普通文字、另一条凭据）绝不会被误删。
     * 连续复制会自动取消上一个计时，以最后一次为准。
     *
     * 安全要点：明文 [expectedValue] 只在本次调用栈里折成 SHA-256 摘要，
     * 下面的协程**绝不捕获明文**——`expectedValue` 出栈即可被回收，内存里只剩摘要。
     */
    fun scheduleClipboardClear(expectedValue: String, delaySec: Int) {
        if (expectedValue.isEmpty() || delaySec <= 0) return
        val expectedHash = sha256Hex(expectedValue)
        pendingSensitiveClipHash = expectedHash
        clipboardClearJob?.cancel()
        clipboardClearJob = appScope.launch {
            delay(delaySec * 1000L)
            runCatching {
                withContext(Dispatchers.Main) {
                    val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = cm.primaryClip
                    if (clip != null && clip.itemCount > 0) {
                        // 前台可读：只有内容仍是本次复制的那一条才清除
                        val current = clip.getItemAt(0).coerceToText(appContext)?.toString()
                        if (current != null && sha256Hex(current) == expectedHash) {
                            clearClipboardBestEffort(cm)
                        }
                        // 读得到内容就说明这一轮已判定完毕，无论清没清都不必再复核
                        pendingSensitiveClipHash = null
                    } else {
                        // Android 10+ 起后台读剪贴板被系统屏蔽（primaryClip 直接返回 null）。
                        // 不能再「读不到就静默放弃」——那等于把敏感明文永久留在系统剪贴板里。
                        // 这里直接尽力清空；个别严格 OEM 若暗中拦截，摘要保留到下次回前台复核。
                        clearClipboardBestEffort(cm)
                    }
                }
            }
        }
    }

    /** 取消尚未到期的剪贴板清空（例如用户主动关闭该设置时立即失效）。 */
    fun cancelClipboardClear() {
        clipboardClearJob?.cancel()
        clipboardClearJob = null
        pendingSensitiveClipHash = null
    }

    /**
     * 回到前台时复核「后台没清干净」的敏感剪贴板。
     *
     * 只在定时器确实已经跑完（[clipboardClearJob] 为空或已结束）时介入，
     * 避免抢在用户设定的延迟之前清屏；若剪贴板仍匹配待清摘要就立即再清一次并复位。
     */
    private fun recheckPendingSensitiveClip() {
        val expectedHash = pendingSensitiveClipHash ?: return
        if (clipboardClearJob?.isActive == true) return
        appScope.launch(Dispatchers.Main) {
            // 刚 onStart 时窗口可能还没拿到焦点（Android 10+ 只有焦点应用能读剪贴板），
            // 稍等片刻再读，避免把「暂时读不到」误判成「已经空了」。
            delay(SENSITIVE_CLIP_RECHECK_SETTLE_MS)
            if (pendingSensitiveClipHash != expectedHash) return@launch
            runCatching {
                val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip = cm.primaryClip
                val current = clip?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)
                    ?.coerceToText(appContext)
                    ?.toString()
                if (current == null || sha256Hex(current) == expectedHash) {
                    // 读不到内容（仍在后台屏蔽 / OEM 限制）或确实还是那一条：清掉
                    clearClipboardBestEffort(cm)
                }
                // current != null 且哈希不同：用户已经复制了别的东西，绝不能误清
            }
            pendingSensitiveClipHash = null
        }
    }

    /**
     * 尽最大努力清空系统剪贴板：优先 `clearPrimaryClip()`（minSdk 29 可用），
     * 失败则退化为写入一条空文本，至少把明文覆盖掉。
     *
     * @return API 调用是否未抛异常；个别 OEM 会「不抛异常但也不生效」，
     *         调用方仍应保留一次前台复核的机会。
     */
    private fun clearClipboardBestEffort(cm: ClipboardManager): Boolean {
        if (runCatching { cm.clearPrimaryClip() }.isSuccess) return true
        return runCatching { cm.setPrimaryClip(ClipData.newPlainText("", "")) }.isSuccess
    }

    /** 计算剪贴板内容的 SHA-256 十六进制摘要：内存里只留摘要，绝不留明文副本。 */
    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        val out = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            out.append(HEX_DIGITS[v ushr 4]).append(HEX_DIGITS[v and 0x0F])
        }
        return out.toString()
    }

    /** 备份管理器：在解锁会话内使用（需要已打开的数据库）。 */
    fun backupManager(session: com.boxkey.vault.vault.VaultSession): BackupManager =
        BackupManager(session.db)

    companion object {
        const val SHORTCUT_SCAN_TOTP = "scan_totp"
        const val SHORTCUT_NEW_ACCOUNT = "new_account"
        const val SHORTCUT_PW_GENERATOR = "pw_generator"

        /** 剪贴板明文里 32 位十六进制摘要用的字符表。 */
        private val HEX_DIGITS = "0123456789abcdef".toCharArray()

        /** 回到前台后延迟多久再读剪贴板（等窗口拿到焦点，规避 Android 10+ 的读取限制）。 */
        private const val SENSITIVE_CLIP_RECHECK_SETTLE_MS = 350L
    }
}

/**
 * 桌面快捷方式目标常量（与 [AppContainer] 的 companion 常量一一对应，
 * 便于 UI 侧以 `ShortcutTarget.SCAN_TOTP` 形式引用而不必带容器类型）。
 */
object ShortcutTarget {
    const val SCAN_TOTP = AppContainer.SHORTCUT_SCAN_TOTP
    const val NEW_ACCOUNT = AppContainer.SHORTCUT_NEW_ACCOUNT
    const val PW_GENERATOR = AppContainer.SHORTCUT_PW_GENERATOR
}

/**
 * 后台重锁的纯逻辑判定（不依赖 Android，可直接被 JVM 单测覆盖）。
 *
 * 从 [AppContainer] 里把「该不该锁」这一条布尔式单独抽出来，是为了让
 * 超时边界、豁免、从未进过后台（`backgroundSinceElapsedMs == 0`）等边角情况
 * 都能在单测里逐条钉死，而不是只能靠人肉复现「切后台等 30 秒」。
 */
object RelockPolicy {

    /**
     * 单轮重锁豁免的**硬上限**（10 分钟）。
     *
     * 豁免是为了让「去文件选择器挑文件 / 授权相册」这类外部界面回来时不被打断，
     * 而不是让重锁可以被无限期跳过。一旦 `backupOperationActive` 或引用计数
     * 因异常流程泄漏，没有这条上限就会永久免锁，所以无论来源如何，超过 10 分钟一律失效。
     */
    const val MAX_EXEMPTION_MS: Long = 10 * 60 * 1000L

    /**
     * 当前这一刻豁免是否真正生效（即是否可以推迟重锁）。
     *
     * @param exempt 是否存在豁免的来源（备份流程进行中 / 外部界面引用计数 > 0）。
     * @param exemptionStartedElapsedMs 本轮豁免起点（`elapsedRealtime` 毫秒）；
     *        `<= 0` 表示起点未知（历史调用方不传），按「刚开启」处理以保持向后兼容。
     * @param nowElapsedMs 当前时刻（`elapsedRealtime` 毫秒）。
     * @param maxExemptionMs 硬上限，默认 [MAX_EXEMPTION_MS]，单测可缩小以覆盖边界。
     */
    fun isExemptionEffective(
        exempt: Boolean,
        exemptionStartedElapsedMs: Long,
        nowElapsedMs: Long,
        maxExemptionMs: Long = MAX_EXEMPTION_MS
    ): Boolean {
        if (!exempt) return false
        if (exemptionStartedElapsedMs <= 0L) return true
        return (nowElapsedMs - exemptionStartedElapsedMs) < maxExemptionMs
    }

    /**
     * 是否应当因后台超时而下发重锁。
     *
     * @param timeoutSec 用户设置的重锁超时（秒）；`<= 0` 表示「永不自动重锁」。
     * @param backgroundSinceElapsedMs 进入后台的时刻（`elapsedRealtime` 毫秒）；
     *        `<= 0` 表示当前不处于后台计时中（从未进过后台或已回到前台）。
     * @param nowElapsedMs 当前时刻（`elapsedRealtime` 毫秒）。
     * @param exempt 是否存在豁免来源（外部系统界面、备份导入导出进行中）。
     * @param exemptionStartedElapsedMs 本轮豁免起点；`<= 0` 表示未记录（向后兼容，视为刚开始）。
     * @param maxExemptionMs 豁免硬上限，默认 [MAX_EXEMPTION_MS]。
     */
    fun shouldLock(
        timeoutSec: Int,
        backgroundSinceElapsedMs: Long,
        nowElapsedMs: Long,
        exempt: Boolean,
        exemptionStartedElapsedMs: Long = 0L,
        maxExemptionMs: Long = MAX_EXEMPTION_MS
    ): Boolean {
        if (isExemptionEffective(exempt, exemptionStartedElapsedMs, nowElapsedMs, maxExemptionMs)) {
            return false
        }
        if (timeoutSec <= 0) return false
        if (backgroundSinceElapsedMs <= 0L) return false
        val elapsed = nowElapsedMs - backgroundSinceElapsedMs
        return elapsed >= timeoutSec * 1000L
    }
}
