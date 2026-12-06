package com.boxkey.vault.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ExportFileRecognition] 纯 JVM 契约测试：
 * 校验 `.boxkey` / `.csv` 文件识别、内容兜底识别与 SAF 目录 ID 格式化。
 */
class ExportDirectoryHelperTest {

    @Test
    fun `识别 boxkey 加密备份文件与兼容后缀`() {
        assertTrue(ExportFileRecognition.isBackupFile("boxkey-backup-20261206-143000.boxkey"))
        assertTrue(ExportFileRecognition.isBackupFile("BACKUP.BOXKEY"))
        assertTrue(ExportFileRecognition.isBackupFile("legacy.boxkey.bin"))
        assertTrue(ExportFileRecognition.isBackupFile("unknown", "application/x-boxkey"))
        assertFalse(ExportFileRecognition.isBackupFile("accounts.csv"))
        assertFalse(ExportFileRecognition.isBackupFile("readme.txt"))
    }

    @Test
    fun `识别 csv 文件扩展名与常见 MIME`() {
        assertTrue(ExportFileRecognition.isCsvFile("boxkey-github.csv"))
        assertTrue(ExportFileRecognition.isCsvFile("ACCOUNTS.CSV"))
        assertTrue(ExportFileRecognition.isCsvFile("export", "text/csv"))
        assertTrue(ExportFileRecognition.isCsvFile("export", "text/comma-separated-values; charset=utf-8"))
        assertTrue(ExportFileRecognition.isCsvFile("export", "application/csv"))
        assertFalse(ExportFileRecognition.isCsvFile("backup.boxkey"))
        assertFalse(ExportFileRecognition.isCsvFile("photo.png", "image/png"))
    }

    @Test
    fun `扩展名缺失时可通过内容特征识别 boxkey 信封与 csv 表格`() {
        val realEnvelope = BackupEnvelope.sealWithPassword(
            payloadUtf8 = """{"format":"boxkey-backup","accounts":[]}""".toByteArray(Charsets.UTF_8),
            password = "test-password".toCharArray(),
            salt = ByteArray(16) { it.toByte() },
            iterations = 1_000
        )
        assertEquals(
            ExportDirKind.BACKUP,
            ExportFileRecognition.detectFileKind("backup_no_ext", "application/octet-stream", realEnvelope)
        )
        // 模拟含图片的大备份文件只读前 220 字节前缀（JSON 未闭合）也能准确识别
        val truncatedPrefix = realEnvelope.take(220)
        assertEquals(
            ExportDirKind.BACKUP,
            ExportFileRecognition.detectFileKind("huge_backup_no_ext", "application/octet-stream", truncatedPrefix)
        )

        val csvSample = "\uFEFFname,url,username,password,note\r\nGitHub,https://github.com,u,p,\r\n"
        assertEquals(
            ExportDirKind.CSV,
            ExportFileRecognition.detectFileKind("table_no_ext", "text/plain", csvSample)
        )

        assertNull(
            ExportFileRecognition.detectFileKind("notes.txt", "text/plain", "just a random plain note")
        )
    }

    @Test
    fun `目录过滤按类型严格隔离 boxkey 与 csv`() {
        assertTrue(ExportFileRecognition.matchesKind("a.boxkey", "application/octet-stream", ExportDirKind.BACKUP))
        assertFalse(ExportFileRecognition.matchesKind("a.csv", "text/csv", ExportDirKind.BACKUP))
        assertTrue(ExportFileRecognition.matchesKind("a.csv", "text/csv", ExportDirKind.CSV))
        assertFalse(ExportFileRecognition.matchesKind("a.boxkey", "application/octet-stream", ExportDirKind.CSV))
    }

    @Test
    fun `SAF treeDocumentId 转换为人类可读路径`() {
        assertEquals(
            "内部存储 / Download / BoxKey",
            ExportFileRecognition.formatTreeDocumentId("primary:Download/BoxKey")
        )
        assertEquals(
            "内部存储",
            ExportFileRecognition.formatTreeDocumentId("primary:")
        )
        assertEquals(
            "Documents / CSV",
            ExportFileRecognition.formatTreeDocumentId("home:CSV")
        )
        assertEquals(
            "1A2B-3C4D / Backups",
            ExportFileRecognition.formatTreeDocumentId("1A2B-3C4D:Backups")
        )
    }
}
