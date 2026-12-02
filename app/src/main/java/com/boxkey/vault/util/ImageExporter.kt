package com.boxkey.vault.util

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 参考图导出工具：保存到系统相册，或经 [FileProvider] 走系统分享。
 *
 * `minSdk = 29` 起 MediaStore 分区存储无需任何存储权限，因此这里不申请
 * `WRITE_EXTERNAL_STORAGE` / `READ_MEDIA_IMAGES`；对外只暴露 `Boolean`，
 * 任何 IO / 系统界面异常都收敛为 `false`，不向 UI 层抛。
 */
object ImageExporter {

    private const val MIME_JPEG = "image/jpeg"
    private const val GALLERY_SUB_DIR = "BoxKey"
    private const val CACHE_SUB_DIR = "shared_images"
    private const val FALLBACK_NAME = "boxkey-prompt"
    private const val MAX_NAME_LENGTH = 24
    private const val CACHE_MAX_AGE_MS = 10 * 60 * 1000L

    /**
     * 将 JPEG 字节保存到系统相册 `Pictures/BoxKey`。
     *
     * 写入期间置 `IS_PENDING = 1`，完成后置 `0`，避免相册扫描到半张图；
     * 任何一步失败都会删除刚插入的空记录。成功返回 `true`，失败返回 `false`。
     */
    suspend fun saveToGallery(
        context: Context,
        bytes: ByteArray,
        titleHint: String = "boxkey"
    ): Boolean = withContext(Dispatchers.IO) {
        if (bytes.isEmpty()) return@withContext false
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, buildFileName(titleHint))
            put(MediaStore.Images.Media.MIME_TYPE, MIME_JPEG)
            put(
                MediaStore.Images.Media.RELATIVE_PATH,
                Environment.DIRECTORY_PICTURES + "/" + GALLERY_SUB_DIR
            )
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        var uri: Uri? = null
        try {
            val inserted = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext false
            uri = inserted
            val out = resolver.openOutputStream(inserted) ?: run {
                runCatching { resolver.delete(inserted, null, null) }
                return@withContext false
            }
            out.use { it.write(bytes) }
            // 发布：清掉 pending 标记，系统相册立即可见。
            val publish = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(inserted, publish, null, null)
            true
        } catch (e: CancellationException) {
            uri?.let { runCatching { resolver.delete(it, null, null) } }
            throw e
        } catch (e: Exception) {
            uri?.let { runCatching { resolver.delete(it, null, null) } }
            false
        }
    }

    /**
     * 将 JPEG 字节写入应用私有缓存 `cacheDir/shared_images/`，再经
     * `FileProvider` 生成 `content://` URI，在主线程用 Chooser 调起系统分享。
     *
     * 缓存每次都会清理超过 10 分钟的旧文件，避免长期占用空间；
     * 分享预览在 Android 11+ 依赖 [ClipData]，因此 `EXTRA_STREAM` 之外同时设置
     * `clipData` 与 `FLAG_GRANT_READ_URI_PERMISSION`。
     */
    suspend fun shareImage(
        context: Context,
        bytes: ByteArray,
        titleHint: String = "boxkey"
    ): Boolean {
        if (bytes.isEmpty()) return false
        val uri = withContext(Dispatchers.IO) {
            try {
                val dir = File(context.cacheDir, CACHE_SUB_DIR)
                if (!dir.exists() && !dir.mkdirs()) return@withContext null
                cleanOldCache(dir)
                val file = File(dir, buildFileName(titleHint))
                file.writeBytes(bytes)
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        } ?: return false

        return withContext(Dispatchers.Main) {
            try {
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = MIME_JPEG
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri("BoxKey", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(
                    Intent.createChooser(sendIntent, "分享参考图").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
        }
    }

    /**
     * 彻底清空分享参考图留下的**明文 JPEG 缓存**（`cacheDir/shared_images/`）。
     *
     * 系统分享只是把 `content://` URI 交给目标应用，不会替我们删掉缓存文件；
     * 一旦进程被异常杀死或用户长期停在后台，明文图片就会一直躺在私有缓存里。
     * 因此冷启动与金库锁屏时都要调用本方法把它们抹掉。
     *
     * 只删目录下的普通文件（不删目录本身，下次分享直接复用；
     * 若目录本身也不在了则什么都不用做），任何单个文件删除失败都被吞掉，
     * 绝不向调用方抛异常——清理失败不该影响启动或锁屏流程。
     */
    fun clearAllCache(context: Context) {
        runCatching {
            val dir = File(context.cacheDir, CACHE_SUB_DIR)
            if (!dir.isDirectory) return@runCatching
            val files = dir.listFiles() ?: return@runCatching
            for (file in files) {
                if (file.isFile) runCatching { file.delete() }
            }
        }
    }

    /** 文件名清洗：仅保留字母/数字/中文/下划线/横杠，截断 24 字符，追加时间戳。 */
    private fun buildFileName(titleHint: String): String {
        val cleaned = titleHint
            .filter { it.isLetterOrDigit() || it == '_' || it == '-' }
            .take(MAX_NAME_LENGTH)
        val base = cleaned.ifEmpty { FALLBACK_NAME }
        return "$base-${System.currentTimeMillis()}.jpg"
    }

    /** 清理缓存目录中超过 10 分钟的旧文件；单文件删除失败不影响本次分享。 */
    private fun cleanOldCache(dir: File) {
        val cutoff = System.currentTimeMillis() - CACHE_MAX_AGE_MS
        val files = dir.listFiles() ?: return
        for (file in files) {
            if (file.isFile && file.lastModified() < cutoff) {
                runCatching { file.delete() }
            }
        }
    }
}
