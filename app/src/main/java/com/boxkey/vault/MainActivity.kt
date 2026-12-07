package com.boxkey.vault

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.app.ActivityCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import com.boxkey.vault.data.ThemeMode
import com.boxkey.vault.data.UiStyle
import com.boxkey.vault.di.AppContainer
import com.boxkey.vault.ui.BoxKeyRoot
import com.boxkey.vault.ui.theme.BoxKeyTheme
import com.boxkey.vault.util.LocaleHelper
import com.boxkey.vault.vault.ExportDirectoryManager
import com.boxkey.vault.vault.ExportFileRecognition

class MainActivity : FragmentActivity() {

    /**
     * 界面语言入口：在所有资源解析前套用用户选择的 Locale。
     *
     * 必须早于 `super.onCreate` / `setContent`，否则首个组合仍会用系统语言取字符串。
     */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    /** 外部系统界面（SAF / 相册选图 / 权限弹窗）期间持有的重锁豁免，确保 begin/end 严格成对。 */
    private var externalExemptionHeld = false

    /**
     * 外部界面统一走经典 startActivityForResult / requestPermissions 路径（16 位安全 requestCode）：
     * biometric:1.1.0 传递依赖 fragment:1.2.5，而 activity-compose:1.10 的 ActivityResultRegistry
     * 会生成必然超出 16 位的随机 requestCode，与 FragmentActivity 的 16 位校验冲突必抛异常，
     * 故由 MainActivity 统一自控 requestCode 并接管重锁豁免。
     */
    private var safCallback: ((Uri?) -> Unit)? = null
    private var safTreeCallback: ((Uri?) -> Unit)? = null
    private var imagePickCallback: ((List<Uri>) -> Unit)? = null
    private var imagePickMaxItems: Int = 1
    private var permissionCallback: ((Boolean) -> Unit)? = null

    private fun releaseExternalExemption() {
        if (!externalExemptionHeld) return
        externalExemptionHeld = false
        (application as BoxKeyApp).container.endRelockExemption()
    }

    private fun releaseExternalExemptionIfIdle() {
        if (safCallback == null && safTreeCallback == null &&
            imagePickCallback == null && permissionCallback == null
        ) {
            releaseExternalExemption()
        }
    }

    /** 幂等持有：并发/重复发起时只计一次，避免计数泄漏导致永久豁免。 */
    private fun holdExternalExemption() {
        if (externalExemptionHeld) return
        (application as BoxKeyApp).container.beginRelockExemption()
        externalExemptionHeld = true
    }

    fun launchSafCreate(
        displayName: String,
        mimeType: String = ExportDirectoryManager.MIME_BOXKEY,
        initialUri: Uri? = null,
        onResult: (Uri?) -> Unit
    ) {
        val intent = ActivityResultContracts.CreateDocument(mimeType)
            .createIntent(this, displayName)
        try {
            val targetInitial = initialUri ?: DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents", "primary:Download"
            )
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, targetInitial)
        } catch (_: Exception) {
        }
        safCallback = onResult
        holdExternalExemption()
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_CREATE)
        } catch (e: Exception) {
            safCallback = null
            releaseExternalExemptionIfIdle()
            android.widget.Toast.makeText(this, "无法打开文件保存对话框", android.widget.Toast.LENGTH_SHORT).show()
            onResult(null)
        }
    }

    fun launchSafOpen(
        mimeTypes: Array<String> = arrayOf("*/*"),
        initialUri: Uri? = null,
        onResult: (Uri?) -> Unit
    ) {
        val intent = ActivityResultContracts.OpenDocument().createIntent(this, mimeTypes)
        if (initialUri != null) {
            runCatching { intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri) }
        }
        safCallback = onResult
        holdExternalExemption()
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_OPEN)
        } catch (e: Exception) {
            safCallback = null
            releaseExternalExemptionIfIdle()
            android.widget.Toast.makeText(this, "无法打开文件选择器", android.widget.Toast.LENGTH_SHORT).show()
            onResult(null)
        }
    }

    /**
     * 打开系统目录选择器（SAF `ACTION_OPEN_DOCUMENT_TREE`）：
     * 选定后自动持久化读写权限，供加密备份与 CSV 导出直接写入和扫描识别文件。
     */
    fun launchSafOpenTree(initialUri: Uri? = null, onResult: (Uri?) -> Unit) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
            if (initialUri != null) {
                runCatching { putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri) }
            }
        }
        safTreeCallback = onResult
        holdExternalExemption()
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_OPEN_TREE)
        } catch (_: Exception) {
            safTreeCallback = null
            releaseExternalExemptionIfIdle()
            android.widget.Toast.makeText(this, "无法打开文件夹选择器", android.widget.Toast.LENGTH_SHORT).show()
            onResult(null)
        }
    }

    /**
     * 打开系统相册选择单张或多张图片（16 位安全 requestCode + 多级 ROM 降级）。
     * 优先 Android 13+ 系统 Photo Picker，若国产 ROM 未内置或拉起失败则自动降级到
     * ACTION_GET_CONTENT / ACTION_OPEN_DOCUMENT，彻底避免点击无反应。
     */
    fun launchPickImages(maxItems: Int = 1, onResult: (List<Uri>) -> Unit) {
        val limit = maxItems.coerceAtLeast(1)
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(
                    Intent(MediaStore.ACTION_PICK_IMAGES).apply {
                        type = "image/*"
                        if (limit > 1) {
                            val sysMax = runCatching { MediaStore.getPickImagesMaxLimit() }.getOrDefault(limit)
                            val targetMax = limit.coerceAtMost(sysMax.coerceAtLeast(2))
                            if (targetMax >= 2) {
                                putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, targetMax)
                            }
                        }
                    }
                )
            }
            add(
                Intent(Intent.ACTION_GET_CONTENT).apply {
                    type = "image/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                    if (limit > 1) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
            )
            add(
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    type = "image/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                    if (limit > 1) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
            )
        }

        imagePickCallback = onResult
        imagePickMaxItems = limit
        holdExternalExemption()
        var launched = false
        for (candidate in candidates) {
            val ok = runCatching {
                @Suppress("DEPRECATION")
                startActivityForResult(candidate, REQ_PICK_IMAGES)
            }.isSuccess
            if (ok) {
                launched = true
                break
            }
        }
        if (!launched) {
            imagePickCallback = null
            releaseExternalExemptionIfIdle()
            android.widget.Toast.makeText(this, "无法打开系统相册", android.widget.Toast.LENGTH_SHORT).show()
            onResult(emptyList())
        }
    }

    /** 请求单项运行时权限（16 位安全 requestCode + 重锁豁免）。 */
    fun launchRequestPermission(permission: String, onResult: (Boolean) -> Unit) {
        permissionCallback = onResult
        holdExternalExemption()
        try {
            ActivityCompat.requestPermissions(this, arrayOf(permission), REQ_PERMISSION)
        } catch (_: Exception) {
            permissionCallback = null
            releaseExternalExemptionIfIdle()
            onResult(false)
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_CREATE, REQ_OPEN -> {
                val cb = safCallback
                safCallback = null
                releaseExternalExemptionIfIdle()
                cb?.invoke(if (resultCode == RESULT_OK) data?.data else null)
            }

            REQ_OPEN_TREE -> {
                val cb = safTreeCallback
                safTreeCallback = null
                releaseExternalExemptionIfIdle()
                val uri = if (resultCode == RESULT_OK) data?.data else null
                if (uri != null) {
                    ExportDirectoryManager.takePersistablePermission(this, uri)
                }
                cb?.invoke(uri)
            }

            REQ_PICK_IMAGES -> {
                val cb = imagePickCallback
                val max = imagePickMaxItems
                imagePickCallback = null
                releaseExternalExemptionIfIdle()
                val uris = if (resultCode == RESULT_OK) extractPickedImageUris(data, max) else emptyList()
                cb?.invoke(uris)
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSION) {
            val cb = permissionCallback
            permissionCallback = null
            releaseExternalExemptionIfIdle()
            val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            cb?.invoke(granted)
        }
    }

    private fun extractPickedImageUris(data: Intent?, maxItems: Int): List<Uri> {
        if (data == null) return emptyList()
        val collected = LinkedHashSet<Uri>()
        data.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { collected.add(it) }
            }
        }
        if (collected.isEmpty()) {
            data.data?.let { collected.add(it) }
        }
        return collected.take(maxItems.coerceAtLeast(1))
    }

    /**
     * 桌面快捷方式入口（res/xml/shortcuts.xml）：把静态 action 翻译成
     * [AppContainer.pendingShortcut] 指令，交给 Compose 根节点消费并导航。
     *
     * 消费后清空 action：同一个 Intent 即使被重复分发（如系统重建 Activity），
     * 也不会在下一轮生命周期里再次触发同一条快捷指令。
     */
    private fun dispatchShortcutIntent(intent: Intent?) {
        if (intent == null) return
        val target = when (intent.action) {
            ACTION_SHORTCUT_SCAN_TOTP -> AppContainer.SHORTCUT_SCAN_TOTP
            ACTION_SHORTCUT_NEW_ACCOUNT -> AppContainer.SHORTCUT_NEW_ACCOUNT
            ACTION_SHORTCUT_PW_GENERATOR -> AppContainer.SHORTCUT_PW_GENERATOR
            else -> null
        } ?: return
        (application as BoxKeyApp).container.pendingShortcut.value = target
        // 只消费一次，避免旋转/重建后重复跳转。
        intent.action = null
    }

    /**
     * 外部文件管理器点开 `.boxkey` 或 `.csv` 文件时的入口：
     * 写入容器后清空 Intent，真正解析与导入必须等金库解锁后在设置页完成，绝不绕过锁屏。
     */
    private fun dispatchFileOpenIntent(intent: Intent?) {
        if (intent == null || intent.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        val name = ExportDirectoryManager.queryDisplayName(this, uri)
        val mime = intent.type ?: ExportDirectoryManager.queryMimeType(this, uri)
        val kind = ExportFileRecognition.detectFileKind(name, mime)
        (application as BoxKeyApp).container.pendingExternalImport.value =
            AppContainer.PendingExternalImport(uri = uri, kind = kind)
        intent.action = null
        intent.data = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 首帧之前先按默认（禁止截屏）加上标记，避免冷启动瞬间的多任务预览泄露；
        // 随后由下方 SideEffect 按用户设置精确同步。
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        // 防「悬浮窗点击劫持」：窗口被其它应用遮挡时，触摸事件一律不投递给本窗口，
        // 避免恶意覆盖层诱导用户点到转账/导出等敏感操作。
        window.decorView.filterTouchesWhenObscured = true
        val app = application as BoxKeyApp
        // 仅冷启动分发给快捷方式与外部文件打开；配置变更重建（savedInstanceState != null）不重复触发。
        if (savedInstanceState == null) {
            dispatchShortcutIntent(intent)
            dispatchFileOpenIntent(intent)
        }
        setContent {
            val themeMode by app.container.settings.themeMode.collectAsState()
            val uiStyle by app.container.settings.uiStyle.collectAsState()
            val marathonTheme by app.container.settings.marathonTheme.collectAsState()
            val allowScreenshot by app.container.settings.allowScreenshot.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            val effectiveDark = if (uiStyle == UiStyle.MARATHON) marathonTheme.isDark else darkTheme
            SideEffect {
                if (allowScreenshot) {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !effectiveDark
                    isAppearanceLightNavigationBars = !effectiveDark
                }
            }
            BoxKeyTheme(
                darkTheme = darkTheme,
                uiStyle = uiStyle,
                marathonTheme = marathonTheme
            ) {
                BoxKeyRoot(activity = this)
            }
        }
    }

    /** `launchMode="singleTop"`：应用已在前台时点快捷方式或外部文件走这里，而不是新建实例。 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dispatchShortcutIntent(intent)
        dispatchFileOpenIntent(intent)
    }

    /**
     * 进程级前后台登记：真实的后台超时重锁由 [AppContainer.onActivityStarted] /
     * [AppContainer.onActivityStopped] 统一调度（含自动填充服务的无 UI 场景），
     * 本类不再自己记时间戳，避免两套计时口径互相打架。
     */
    override fun onStart() {
        super.onStart()
        (application as BoxKeyApp).container.onActivityStarted()
    }

    override fun onResume() {
        super.onResume()
        // 兜底自愈：已无待处理外部回调却仍持有豁免（如系统重建/异常返回），立即释放，
        // 避免引用计数泄漏导致永久豁免重锁。
        releaseExternalExemptionIfIdle()
    }

    override fun onDestroy() {
        releaseExternalExemption()
        super.onDestroy()
    }

    override fun onStop() {
        super.onStop()
        (application as BoxKeyApp).container.onActivityStopped()
    }

    companion object {
        private const val REQ_CREATE = 0x6101
        private const val REQ_OPEN = 0x6102
        private const val REQ_PICK_IMAGES = 0x6103
        private const val REQ_PERMISSION = 0x6104
        private const val REQ_OPEN_TREE = 0x6105

        // 与 res/xml/shortcuts.xml 中的 action 一一对应。
        private const val ACTION_SHORTCUT_SCAN_TOTP = "com.boxkey.vault.SHORTCUT_SCAN_TOTP"
        private const val ACTION_SHORTCUT_NEW_ACCOUNT = "com.boxkey.vault.SHORTCUT_NEW_ACCOUNT"
        private const val ACTION_SHORTCUT_PW_GENERATOR = "com.boxkey.vault.SHORTCUT_PW_GENERATOR"
    }
}

/** 向上解包 ContextWrapper 找到宿主 MainActivity（供相册/SAF/权限安全通道使用）。 */
fun Context.findMainActivity(): MainActivity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is MainActivity) return ctx
        val base = ctx.baseContext
        if (base === ctx) return null
        ctx = base
    }
    return null
}
