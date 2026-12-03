package com.boxkey.vault.vault

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 自动备份与上传的编排（ADR-008）。
 *
 * ## 为什么"每 7 天自动"实际是"到期后的下一次主密码解锁"
 * 备份文件必须能用**主密码**解开（ADR-003 的核心性质：文件自成体系、不依赖本机 Keystore，
 * 换机才能恢复）。因此加密那一刻必须持有主密码派生的 KEK，而 KEK 只能来自：
 *   ① 用户刚键入主密码（内存中瞬时存在）→ 本类采用；
 *   ② 把主密码/备份密钥以设备可解的方式落盘 → **拒绝**，那会让服务器上的备份退化成
 *      "拿到这台手机就能解开"，正是备份放在服务器上时最不该出现的事（ADR-008 被否决备选）。
 * 所以：自动备份在**主密码解锁成功的那一刻**顺带执行（此时 KEK 在手上，用完立即清零，
 * 不常驻内存、不落盘）；纯生物识别解锁拿不到 KEK，此时设置页会显示「已到期」，
 * 用户点「立即备份并上传」补一次即可。
 */
class AutoBackupCoordinator(
    context: Context,
    private val vaultManager: VaultManager,
    private val uploader: BackupUploader,
    private val scope: CoroutineScope,
    /**
     * 是否把提示词参考图写进备份（精简备份开关）。
     *
     * 默认 `{ true }` 保持历史行为，现有调用方（AppContainer）无需改动；
     * 设置页可注入读取用户偏好的 lambda，在自动 / 手动两条路径上统一生效。
     */
    private val includePromptImages: () -> Boolean = { true }
) {

    sealed interface Outcome {
        /** 本地备份已落盘；[uploadNote] 说明上传结果（成功 / 未配置 / 失败原因）。 */
        data class Done(val fileName: String, val bytes: Int, val uploadNote: String) : Outcome

        data class Failed(val reason: String) : Outcome
    }

    private val appContext = context.applicationContext

    /** 「自动备份是否已逾期」的可观察状态（v0.13）：入口角标 / 设置页提示用。 */
    private val _overdue = MutableStateFlow(false)
    val overdue: StateFlow<Boolean> = _overdue.asStateFlow()

    /** 自动备份落盘目录（应用私有，随卸载清除；服务器上的副本才是换机用的那份）。 */
    val dir: File
        get() = File(appContext.filesDir, DIR_NAME).apply { if (!exists()) mkdirs() }

    // ---------- 自动路径（主密码解锁时触发） ----------

    /**
     * 由 [VaultManager.onPasswordUnlocked] 回调。**不阻塞解锁**：只接手 KEK 的副本，
     * 在后台判断是否到期并执行；无论走哪条分支都会清零这份 KEK。
     */
    fun onPasswordUnlocked(session: VaultSession, kek: ByteArray, salt: ByteArray, iterations: Int) {
        scope.launch {
            try {
                val cfg = session.backupConfig.get()
                if (cfg.autoEnabled) {
                    val now = System.currentTimeMillis()
                    if (AutoBackupPolicy.isDue(cfg.lastSuccessAt, now)) {
                        val envelope = try {
                            BackupManager(session.db).exportWithKek(
                                kek = kek,
                                salt = salt,
                                iterations = iterations,
                                includePromptImages = includePromptImages()
                            )
                        } catch (e: Exception) {
                            session.backupConfig.recordFailure(now, "本地备份失败：${e.message}")
                            null
                        }
                        if (envelope != null) writeAndUpload(session, envelope, now)
                    }
                }
            } finally {
                kek.fill(0) // 用完即弃：不常驻、不落盘
                // 无论执行成功、失败还是未到期跳过，末尾都刷新逾期状态，保证角标 / 设置页实时准确
                runCatching { refreshOverdue(session) }
            }
        }
    }

    /**
     * 根据当前库内自动备份配置刷新「是否已逾期」状态（仅在已开启自动备份且满 7 天未成功备份时为 true）。
     *
     * 供 `AppContainer` 解锁时与 `SettingsViewModel` 配置变更时调用。
     */
    suspend fun refreshOverdue(session: VaultSession) {
        val cfg = session.backupConfig.get()
        _overdue.value = cfg.autoEnabled && AutoBackupPolicy.isDue(cfg.lastSuccessAt, System.currentTimeMillis())
    }

    /** 锁屏时复位提醒状态。 */
    fun clearOverdue() {
        _overdue.value = false
    }

    // ---------- 手动路径 ----------

    /**
     * 「立即备份并上传」：需要主密码（会先校验，避免用错密码加密出一份永远打不开的备份）。
     * 走与手动导出完全相同的信封路径（新鲜盐），因此产物与历史导出一致。
     */
    suspend fun runManual(password: String): Outcome {
        val session = unlocked() ?: return Outcome.Failed("金库未解锁")
        val now = System.currentTimeMillis()
        if (!vaultManager.verifyPassword(password)) {
            session.backupConfig.recordFailure(now, "主密码错误，未生成备份")
            return Outcome.Failed("主密码错误")
        }
        val envelope = try {
            BackupManager(session.db).export(password, includePromptImages = includePromptImages())
        } catch (e: Exception) {
            session.backupConfig.recordFailure(now, "本地备份失败：${e.message}")
            return Outcome.Failed("本地备份失败：${e.message}")
        }
        val outcome = writeAndUpload(session, envelope, now)
        // 成功落盘即已在 writeAndUpload 内 recordSuccess，这里立即刷新逾期状态（角标应马上消失）
        if (outcome is Outcome.Done) refreshOverdue(session)
        return outcome
    }

    /** 「重试上传」：文件已加密，直接重传，**不需要主密码**，也不重新加密。 */
    suspend fun retryUploadLatest(): Outcome {
        val session = unlocked() ?: return Outcome.Failed("金库未解锁")
        val cfg = session.backupConfig.get()
        val url = cfg.serverUrl?.trim().orEmpty()
        val token = cfg.serverToken?.trim().orEmpty()
        if (url.isEmpty() || token.isEmpty()) return Outcome.Failed("未配置备份服务器")
        val file = cfg.lastFile?.let { File(dir, it) }?.takeIf { it.isFile } ?: latestAutoFile()
            ?: return Outcome.Failed("找不到本地自动备份文件")
        val bytes = try {
            file.readBytes()
        } catch (e: Exception) {
            return Outcome.Failed("读取本地备份失败：${e.message}")
        }
        return when (val r = uploader.upload(url, token, file.name, bytes)) {
            is BackupUploader.Result.Success -> {
                // 重试成功：清掉上次失败残留的 lastError（不动 lastSuccessAt / lastFile）
                session.backupConfig.recordUploadSuccess(System.currentTimeMillis())
                Outcome.Done(
                    file.name, bytes.size,
                    "上传成功（HTTP ${r.code}，${r.latencyMs}ms${r.serverFile?.let { "，服务端 $it" } ?: ""}）"
                )
            }

            is BackupUploader.Result.Failure -> {
                session.backupConfig.recordFailure(System.currentTimeMillis(), "上传失败：${r.reason}")
                Outcome.Failed("上传失败：${r.reason}")
            }
        }
    }

    // ---------- 内部 ----------

    private suspend fun unlocked(): VaultSession? =
        (vaultManager.state.value as? VaultState.Unlocked)?.vault

    /** 落盘（原子写）→ 记本地成功 → 上传 → 记上传结果。 */
    private suspend fun writeAndUpload(session: VaultSession, envelope: String, now: Long): Outcome {
        val name = "boxkey-auto-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(Date(now)) + SUFFIX
        val bytes = envelope.toByteArray(Charsets.UTF_8)
        try {
            writeAtomic(File(dir, name), bytes)
        } catch (e: Exception) {
            session.backupConfig.recordFailure(now, "写入本地备份失败：${e.message}")
            return Outcome.Failed("写入本地备份失败：${e.message}")
        }
        // 落盘成功后滚动保留，避免自动备份无限堆积（v8）
        pruneOldBackups()

        // 本地成功先记账（7 天周期的基准），随后上传结果单独覆盖 lastError，不动 lastSuccessAt
        session.backupConfig.recordSuccess(now, name)

        val cfg = session.backupConfig.get()
        val url = cfg.serverUrl?.trim().orEmpty()
        val token = cfg.serverToken?.trim().orEmpty()
        if (url.isEmpty() || token.isEmpty()) {
            session.backupConfig.recordFailure(now, "未配置备份服务器，本次仅本地备份")
            return Outcome.Done(name, bytes.size, "未配置服务器，已跳过上传")
        }
        return when (val r = uploader.upload(url, token, name, bytes)) {
            is BackupUploader.Result.Success -> Outcome.Done(
                name, bytes.size,
                "已上传（HTTP ${r.code}，${r.latencyMs}ms${r.serverFile?.let { "，服务端 $it" } ?: ""}）"
            )

            is BackupUploader.Result.Failure -> {
                session.backupConfig.recordFailure(now, "上传失败：${r.reason}")
                Outcome.Done(name, bytes.size, "本地已备份；上传失败：${r.reason}")
            }
        }
    }

    /** 原子写：先 .part 再改名，避免把半个文件当成备份。并 fsync，断电也不留残文件。 */
    private fun writeAtomic(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, target.name + ".part")
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
    }

    /** 目录里最新的一份自动备份（按文件修改时间）。 */
    fun latestAutoFile(): File? = dir.listFiles()
        ?.filter { it.isFile && it.name.startsWith(PREFIX) && it.name.endsWith(SUFFIX) }
        ?.maxByOrNull { it.lastModified() }

    fun listAutoFiles(): List<File> = dir.listFiles()
        ?.filter { it.isFile && it.name.startsWith(PREFIX) && it.name.endsWith(SUFFIX) }
        ?.sortedByDescending { it.lastModified() }
        ?: emptyList()

    /**
     * 滚动保留本地自动备份（v8）：[listAutoFiles] 已按最新修改时间降序，
     * 保留前 [MAX_LOCAL_BACKUPS] 份，其余旧文件删除（删除失败静默，不影响本次备份结果）。
     */
    private fun pruneOldBackups() {
        listAutoFiles().drop(MAX_LOCAL_BACKUPS).forEach { old ->
            try {
                old.delete()
            } catch (_: Exception) {
                // 删除失败不影响本次备份：下次写入时会再尝试
            }
        }
    }

    /**
     * 安全删除单份本地自动备份（仅限 backups 目录内，防路径穿越）。
     *
     * 三重校验：文件名不含路径分隔符、符合自动备份命名前后缀、
     * 规范化后的父目录必须就是 [dir]（挡住 `..` / 符号链接之类的越界）。
     */
    fun deleteAutoFile(fileName: String): Boolean {
        if (fileName.contains('/') || fileName.contains('\\')) return false
        if (!fileName.startsWith(PREFIX) || !fileName.endsWith(SUFFIX)) return false
        val baseDir = dir
        val target = File(baseDir, fileName)
        return try {
            if (target.canonicalFile.parentFile != baseDir.canonicalFile) return false
            target.isFile && target.delete()
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        const val DIR_NAME = "backups"
        const val PREFIX = "boxkey-auto-"
        const val SUFFIX = ".boxkey"

        /** 本地自动备份最多保留份数（v8，滚动删除更旧的）。 */
        const val MAX_LOCAL_BACKUPS = 5
    }
}
