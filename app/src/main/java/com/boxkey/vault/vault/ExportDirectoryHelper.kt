package com.boxkey.vault.vault

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import org.json.JSONObject

/** 导出目录类别：加密备份目录（`.boxkey`）与明文账号表格目录（`.csv`）严格隔离。 */
enum class ExportDirKind {
    BACKUP,
    CSV
}

/** 导出目录中识别到的一份对应文件（只读快照，供设置页目录浏览与一键导入/分享/删除）。 */
data class ExportedFolderFile(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val kind: ExportDirKind
)

/** 写入自定义目录成功后的返回信息。 */
data class WrittenExportFile(
    val uri: Uri,
    val displayName: String,
    val folderDisplayName: String
)

/**
 * 纯 JVM 规则层：`.boxkey` / `.csv` 文件识别与 SAF 目录 ID 人类可读格式化。
 *
 * 刻意不依赖任何 `android.*`，可直接放进普通 JVM 单元测试逐条校验。
 */
object ExportFileRecognition {

    private val CSV_MIME_TYPES = setOf(
        "text/csv",
        "text/comma-separated-values",
        "application/csv",
        "text/x-csv",
        "application/x-csv"
    )

    private val BACKUP_MIME_TYPES = setOf(
        "application/x-boxkey",
        "application/vnd.boxkey.backup"
    )

    /** 校验文件名 / MIME 是否属于 `.boxkey` 加密备份文件（兼容部分系统曾自动附加的 `.boxkey.bin`）。 */
    fun isBackupFile(displayName: String?, mimeType: String? = null): Boolean {
        val lowerName = displayName?.trim()?.lowercase().orEmpty()
        if (lowerName.endsWith(".boxkey") || lowerName.endsWith(".boxkey.bin")) return true
        val lowerMime = mimeType?.trim()?.lowercase()?.substringBefore(';').orEmpty()
        return lowerMime in BACKUP_MIME_TYPES
    }

    /** 校验文件名 / MIME 是否属于 `.csv` 表格文件。 */
    fun isCsvFile(displayName: String?, mimeType: String? = null): Boolean {
        val lowerName = displayName?.trim()?.lowercase().orEmpty()
        if (lowerName.endsWith(".csv")) return true
        val lowerMime = mimeType?.trim()?.lowercase()?.substringBefore(';').orEmpty()
        return lowerMime in CSV_MIME_TYPES
    }

    /** 过滤目录条目时判定该文件是否归属于目标文件夹类型。 */
    fun matchesKind(displayName: String?, mimeType: String?, kind: ExportDirKind): Boolean =
        when (kind) {
            ExportDirKind.BACKUP -> isBackupFile(displayName, mimeType)
            ExportDirKind.CSV -> isCsvFile(displayName, mimeType)
        }

    /**
     * 综合文件名、MIME 与可选内容前导文本识别文件类型：
     * 1. 先按扩展名与明确 MIME 判定（最快且无 I/O）；
     * 2. 若系统文件管理器剥离了扩展名或返回 `application/octet-stream`，再探测内容特征：
     *    - JSON 且包含密盒信封字段（`format == "boxkey-backup"` 或 `kdf`+`salt`+`ct`）→ [ExportDirKind.BACKUP]；
     *    - 可被 [CsvImporter] 解析出至少 1 条账号行 → [ExportDirKind.CSV]。
     */
    fun detectFileKind(
        displayName: String?,
        mimeType: String? = null,
        contentSample: String? = null
    ): ExportDirKind? {
        if (isBackupFile(displayName, mimeType)) return ExportDirKind.BACKUP
        if (isCsvFile(displayName, mimeType)) return ExportDirKind.CSV
        val sample = contentSample?.removePrefix("\uFEFF")?.trim().orEmpty()
        if (sample.isEmpty()) return null
        if (looksLikeBoxKeyEnvelope(sample)) return ExportDirKind.BACKUP
        if (looksLikeCsvContent(sample)) return ExportDirKind.CSV
        return null
    }

    /**
     * 检测文本是否为密盒 `.boxkey` 加密信封 JSON（不解密，只看信封结构字段）。
     *
     * 兼容完整 JSON 与大文件（含提示词图片、数 MB）的前导截断样本：
     * - 完整文本优先做结构化 JSON 解析，核对 `format == "boxkey-backup"` 或 `kdf.salt + ciphertext`；
     * - 截断前缀（JSON 尚未闭合）则比对信封头部必选键（`"format"` + `"boxkey-backup"` + `"kdf"` / `"cipher"`）。
     */
    fun looksLikeBoxKeyEnvelope(rawText: String): Boolean {
        val trimmed = rawText.removePrefix("\uFEFF").trim()
        if (!trimmed.startsWith("{")) return false
        val parsed = runCatching {
            val obj = JSONObject(trimmed)
            val formatOk = obj.optString("format", "").equals(BackupEnvelope.FORMAT, ignoreCase = true)
            val kdfObj = obj.optJSONObject("kdf")
            val hasNestedKdf = kdfObj != null && kdfObj.has("salt") && obj.has("ciphertext")
            val hasLegacyFlat = obj.has("salt") && (obj.has("ct") || obj.has("ciphertext"))
            formatOk || hasNestedKdf || hasLegacyFlat
        }.getOrNull()
        if (parsed != null) return parsed
        // 大备份文件截断前缀兜底：BackupEnvelope.seal 始终先写 format / version / kdf / cipher
        return trimmed.contains("\"format\"") &&
            trimmed.contains("\"${BackupEnvelope.FORMAT}\"") &&
            (trimmed.contains("\"kdf\"") || trimmed.contains("\"cipher\""))
    }

    /** 检测文本是否为可导入的账号 CSV 表格（至少包含可识别的表头且解析出数据行或标准列头）。 */
    fun looksLikeCsvContent(rawText: String): Boolean {
        val rows = CsvImporter.parseRows(rawText)
        if (rows.isEmpty()) return false
        val header = rows.first().map { it.trim().lowercase() }
        if (header.size < 2) return false
        val knownColumns = setOf(
            "name", "title", "url", "website", "username", "user", "password", "pass", "pwd",
            "login_uri", "login_username", "login_password", "note", "notes", "folder", "totp",
            "平台", "名称", "站点", "标题", "网址", "链接", "用户名", "账号", "帐号", "密码", "备注", "分组"
        )
        val matched = header.count { it in knownColumns }
        return matched >= 2
    }

    /**
     * 把 SAF `treeDocumentId` 转换为用户易懂的目录路径，例如：
     * - `primary:Download/BoxKey` → `内部存储 / Download / BoxKey`
     * - `primary:` → `内部存储`
     * - `1A2B-3C4D:Backups` → `外部存储 (1A2B-3C4D) / Backups`
     */
    fun formatTreeDocumentId(docId: String, internalStorageLabel: String = "内部存储"): String {
        val raw = docId.trim()
        if (raw.isEmpty()) return internalStorageLabel
        val colonIdx = raw.indexOf(':')
        if (colonIdx < 0) return raw.replace('/', ' ').trim().ifEmpty { internalStorageLabel }
        val volume = raw.substring(0, colonIdx).trim()
        val relPath = raw.substring(colonIdx + 1).trim('/').trim()
        val rootLabel = when {
            volume.equals("primary", ignoreCase = true) -> internalStorageLabel
            volume.equals("home", ignoreCase = true) -> "Documents"
            volume.isEmpty() -> internalStorageLabel
            else -> volume
        }
        if (relPath.isEmpty()) return rootLabel
        val segments = relPath.split('/').filter { it.isNotBlank() }
        return (listOf(rootLabel) + segments).joinToString(" / ")
    }
}

/**
 * Android SAF 导出目录管理器（零第三方依赖，纯 `DocumentsContract` 实现）。
 *
 * 负责持久化目录权限校验、向已选目录创建写入 `.boxkey` / `.csv` 文件、
 * 扫描并识别目录中对应的 `.boxkey` / `.csv` 文件，以及拉起系统文件管理器查看目录。
 */
object ExportDirectoryManager {

    /**
     * 使用自定义 MIME 创建 `.boxkey` 文件：Android `FileSystemProvider` 对
     * `application/octet-stream` 会按 MimeTypeMap 追加 `.bin` 后缀，导致文件变成
     * `xxx.boxkey.bin`；未映射的 `application/x-boxkey` 会原样保留 `.boxkey` 扩展名。
     */
    const val MIME_BOXKEY = "application/x-boxkey"

    /** Android MimeTypeMap 把 `csv` 映射到 `text/comma-separated-values`，避免 SAF 重复追加后缀。 */
    const val MIME_CSV = "text/comma-separated-values"

    /** 持久化读写权限；部分精简 ROM 若抛异常则安静忽略，后续读写前会自动回退到手动 SAF。 */
    fun takePersistablePermission(context: Context, treeUri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
    }

    /** 释放不再使用的旧目录权限（新旧不同且未被另一类目录共用时调用）。 */
    fun releasePersistablePermission(context: Context, treeUriString: String?) {
        if (treeUriString.isNullOrBlank()) return
        val uri = runCatching { Uri.parse(treeUriString) }.getOrNull() ?: return
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.releasePersistableUriPermission(uri, flags)
        }
    }

    /** 核验持久化树 URI 是否仍持有读写权限且目录真实可读（目录被用户删除或权限被回收时返回 false）。 */
    fun hasValidTreePermission(context: Context, treeUriString: String?): Boolean {
        if (treeUriString.isNullOrBlank()) return false
        val treeUri = runCatching { Uri.parse(treeUriString) }.getOrNull() ?: return false
        val hasPerm = context.contentResolver.persistedUriPermissions.any { perm ->
            perm.uri == treeUri && perm.isReadPermission && perm.isWritePermission
        }
        if (!hasPerm) return false
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null
            )?.use { it.moveToFirst() } ?: false
        }.getOrDefault(false)
    }

    /** 把持久化树 URI 转成面向用户的可读目录路径。 */
    fun formatTreeUri(
        treeUriString: String?,
        internalStorageLabel: String = "内部存储"
    ): String? {
        if (treeUriString.isNullOrBlank()) return null
        val uri = runCatching { Uri.parse(treeUriString) }.getOrNull() ?: return null
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
            ?: uri.lastPathSegment
            ?: return null
        return ExportFileRecognition.formatTreeDocumentId(docId, internalStorageLabel)
    }

    /** 把持久化树 URI 转为可供 `DocumentsContract.EXTRA_INITIAL_URI` 定位的文档 URI。 */
    fun toInitialDocumentUri(treeUriString: String?): Uri? {
        if (treeUriString.isNullOrBlank()) return null
        return runCatching {
            val treeUri = Uri.parse(treeUriString)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        }.getOrNull()
    }

    /** 向用户已选的 SAF 目录中创建并写入文件。 */
    fun writeFileToTree(
        context: Context,
        treeUriString: String,
        displayName: String,
        mimeType: String,
        bytes: ByteArray,
        internalStorageLabel: String = "内部存储"
    ): Result<WrittenExportFile> = runCatching {
        val treeUri = Uri.parse(treeUriString)
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
        val resolver = context.contentResolver
        val createdUri = DocumentsContract.createDocument(
            resolver,
            parentDocUri,
            mimeType,
            displayName
        ) ?: throw IllegalStateException("无法在所选目录创建文件")

        try {
            resolver.openOutputStream(createdUri, "wt")?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: throw IllegalStateException("无法打开文件输出流")
        } catch (e: Exception) {
            // 写入失败时尽力清掉半成品空文件，避免目录残留 0 字节文件
            runCatching { DocumentsContract.deleteDocument(resolver, createdUri) }
            throw e
        }

        val actualName = queryDisplayName(context, createdUri) ?: displayName
        val folderLabel = formatTreeUri(treeUriString, internalStorageLabel) ?: rootDocId
        WrittenExportFile(
            uri = createdUri,
            displayName = actualName,
            folderDisplayName = folderLabel
        )
    }

    /**
     * 扫描指定目录并仅识别属于 [kind] 的文件（`.boxkey` 或 `.csv`），按修改时间倒序排列。
     */
    fun listRecognizedFiles(
        context: Context,
        treeUriString: String?,
        kind: ExportDirKind
    ): List<ExportedFolderFile> {
        if (treeUriString.isNullOrBlank()) return emptyList()
        val treeUri = runCatching { Uri.parse(treeUriString) }.getOrNull() ?: return emptyList()
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return emptyList()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val results = ArrayList<ExportedFolderFile>()
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                while (cursor.moveToNext()) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) else null
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                    if (docId.isNullOrBlank() || name.isNullOrBlank()) continue
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                    if (!ExportFileRecognition.matchesKind(name, mime, kind)) continue
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val modified = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    results.add(
                        ExportedFolderFile(
                            uri = docUri,
                            displayName = name,
                            sizeBytes = size,
                            lastModified = modified,
                            kind = kind
                        )
                    )
                }
            }
        }
        return results.sortedWith(
            compareByDescending<ExportedFolderFile> { it.lastModified }
                .thenBy { it.displayName.lowercase() }
        )
    }

    /** 删除 SAF 目录中的单个已识别文件。 */
    fun deleteFile(context: Context, fileUri: Uri): Boolean = runCatching {
        DocumentsContract.deleteDocument(context.contentResolver, fileUri)
    }.getOrDefault(false)

    /** 查询任意 content:// URI 的显示文件名。 */
    fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else {
                null
            }
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    /** 查询 URI 的 MIME 类型。 */
    fun queryMimeType(context: Context, uri: Uri): String? =
        runCatching { context.contentResolver.getType(uri) }.getOrNull()

    /**
     * 在系统文件管理器中打开指定导出目录；按优先级多级降级，适配各主流国产与原生 ROM：
     * 1. `ACTION_VIEW` + `buildDocumentUriUsingTree` + `MIME_TYPE_DIR`；
     * 2. `ACTION_VIEW` + 原始 `treeUri` + `MIME_TYPE_DIR`；
     * 3. 系统默认下载管理页（`ACTION_VIEW_DOWNLOADS`）。
     */
    fun openFolderInSystemManager(context: Context, treeUriString: String?): Boolean {
        val candidates = buildList {
            if (!treeUriString.isNullOrBlank()) {
                val treeUri = runCatching { Uri.parse(treeUriString) }.getOrNull()
                val docUri = toInitialDocumentUri(treeUriString)
                if (docUri != null) {
                    add(
                        Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                }
                if (treeUri != null) {
                    add(
                        Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(treeUri, DocumentsContract.Document.MIME_TYPE_DIR)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                }
            }
            add(
                Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
        for (intent in candidates) {
            if (runCatching { context.startActivity(intent) }.isSuccess) return true
        }
        return false
    }
}
