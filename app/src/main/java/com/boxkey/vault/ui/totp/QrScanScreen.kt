package com.boxkey.vault.ui.totp

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.boxkey.vault.BoxKeyApp
import com.boxkey.vault.crypto.TotpGenerator
import com.boxkey.vault.findMainActivity
import com.boxkey.vault.qr.QrDecoder
import com.boxkey.vault.ui.components.BkPrimaryButton
import com.boxkey.vault.ui.components.BkQrGlyph
import com.boxkey.vault.ui.components.BkSecondaryButton
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.tactileClickable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val CAMERA_PERMISSION = Manifest.permission.CAMERA
private const val FRAME_THROTTLE_MS = 120L
private const val MAX_GALLERY_IMAGE_SIDE = 1280
private val VIEWFINDER_SIZE = 248.dp
private val VIEWFINDER_CORNER = 22.dp

/**
 * 离线沉浸式 2FA 扫码页：CameraX 实时 Y 平面解码 + 系统相册识码 + 识别成功瞬时绿框确认。
 */
@Composable
fun QrScanScreen(
    onScanned: (String) -> Unit,
    onBack: () -> Unit,
    onManualInput: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val app = context.applicationContext as BoxKeyApp
    val mainActivity = remember(context) { context.findMainActivity() }
    val c = BkTheme.colors
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val handled = remember { AtomicBoolean(false) }

    var cameraGranted by remember { mutableStateOf(context.hasCameraPermission()) }
    var permanentlyDenied by remember { mutableStateOf(false) }
    var requesting by remember { mutableStateOf(!cameraGranted) }
    var galleryBusy by remember { mutableStateOf(false) }
    var scanSucceeded by remember { mutableStateOf(false) }
    var hintError by remember { mutableStateOf<String?>(null) }

    // 跳转系统设置页时挂起重锁豁免，回来由 ON_RESUME 归还（相册/权限已由 MainActivity 统一托管豁免）
    var settingsRelockExempt by remember { mutableStateOf(false) }

    fun beginSettingsExemption() {
        if (!settingsRelockExempt) {
            settingsRelockExempt = true
            app.container.beginRelockExemption()
        }
    }

    fun endSettingsExemption() {
        if (settingsRelockExempt) {
            settingsRelockExempt = false
            app.container.endRelockExemption()
        }
    }

    fun deliver(raw: String) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        scanSucceeded = true
        scope.launch {
            delay(180)
            onScanned(raw)
        }
    }

    fun requestCameraPermission() {
        val act = mainActivity
        if (act == null) {
            requesting = false
            permanentlyDenied = true
            return
        }
        requesting = true
        act.launchRequestPermission(CAMERA_PERMISSION) { granted ->
            cameraGranted = granted
            requesting = false
            if (!granted) {
                permanentlyDenied = !ActivityCompat.shouldShowRequestPermissionRationale(act, CAMERA_PERMISSION)
            } else {
                permanentlyDenied = false
                hintError = null
            }
        }
    }

    fun launchGallery() {
        if (galleryBusy || scanSucceeded) return
        hintError = null
        val act = mainActivity
        if (act == null) {
            hintError = "无法打开系统相册"
            return
        }
        act.launchPickImages(maxItems = 1) { uris ->
            val uri = uris.firstOrNull() ?: return@launchPickImages
            scope.launch {
                galleryBusy = true
                hintError = null
                val raw = withContext(Dispatchers.IO) { decodeQrFromUri(context, uri) }
                galleryBusy = false
                if (raw != null && isValidOtpPayload(raw)) {
                    if (handled.compareAndSet(false, true)) deliver(raw)
                } else {
                    hintError = "图片中未检测到有效的 2FA 二维码"
                }
            }
        }
    }

    // 页面销毁（返回 / 重锁）时兜底归还，避免豁免计数泄漏
    DisposableEffect(Unit) {
        onDispose { endSettingsExemption() }
    }

    LaunchedEffect(Unit) {
        if (!cameraGranted) {
            requestCameraPermission()
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        // 从系统设置回来即归还豁免
        endSettingsExemption()
        val granted = context.hasCameraPermission()
        cameraGranted = granted
        if (granted) {
            permanentlyDenied = false
            requesting = false
        }
    }

    LaunchedEffect(hintError, cameraGranted) {
        val message = hintError ?: return@LaunchedEffect
        if (cameraGranted) {
            delay(2_400L)
            if (hintError == message) hintError = null
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(if (cameraGranted) Color.Black else c.background)
    ) {
        if (cameraGranted) {
            CameraScanner(
                handled = handled,
                succeeded = scanSucceeded,
                hintError = hintError,
                galleryBusy = galleryBusy,
                onBack = onBack,
                onPickGallery = { launchGallery() },
                onManualInput = onManualInput,
                onScanned = { raw -> deliver(raw) },
                onHint = { message -> hintError = message }
            )
        } else {
            PermissionGuide(
                permanentlyDenied = permanentlyDenied,
                requesting = requesting,
                hintError = hintError,
                galleryBusy = galleryBusy,
                onBack = onBack,
                onGrant = {
                    if (permanentlyDenied) {
                        // 去系统设置可能停留很久，同样要豁免；回来由 ON_RESUME 归还
                        beginSettingsExemption()
                        openAppSettings(context)
                    } else {
                        requestCameraPermission()
                    }
                },
                onPickGallery = { launchGallery() },
                onManualInput = onManualInput
            )
        }
    }
}

@Composable
private fun PermissionGuide(
    permanentlyDenied: Boolean,
    requesting: Boolean,
    hintError: String?,
    galleryBusy: Boolean,
    onBack: () -> Unit,
    onGrant: () -> Unit,
    onPickGallery: () -> Unit,
    onManualInput: (() -> Unit)?
) {
    val c = BkTheme.colors
    Column(
        Modifier
            .fillMaxSize()
            .background(c.background)
            .navigationBarsPadding()
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .height(48.dp)
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(c.surfaceMuted)
                    .tactileClickable(pressedScale = 0.9f, haptic = true, onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = c.textPrimary, modifier = Modifier.size(19.dp))
            }
            Text("扫描 2FA 二维码", modifier = Modifier.align(Alignment.Center), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
        }

        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(c.accentSoft),
                contentAlignment = Alignment.Center
            ) {
                BkQrGlyph(tint = c.accent, modifier = Modifier.size(30.dp))
            }
            Spacer(Modifier.height(20.dp))
            Text("需要相机权限", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.textPrimary)
            Spacer(Modifier.height(8.dp))
            Text(
                text = "所有扫码识别均在本地离线完成，画面不会被保存或上传。",
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                color = c.textSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(26.dp))
            BkPrimaryButton(
                text = if (permanentlyDenied) "前往系统设置开启" else "授予相机权限",
                onClick = onGrant,
                busy = requesting
            )
            Spacer(Modifier.height(10.dp))
            BkSecondaryButton(
                text = if (galleryBusy) "正在识别…" else "从相册识别二维码",
                onClick = onPickGallery,
                enabled = !galleryBusy
            )
            if (onManualInput != null) {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "改为手动输入密钥",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .tactileClickable(pressedScale = 0.94f, onClick = onManualInput)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
            AnimatedVisibility(visible = hintError != null, enter = fadeIn(tween(180)), exit = fadeOut(tween(140))) {
                Box(
                    Modifier
                        .padding(top = 14.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.dangerSoft)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(hintError.orEmpty(), fontSize = 12.5.sp, color = c.danger, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun CameraScanner(
    handled: AtomicBoolean,
    succeeded: Boolean,
    hintError: String?,
    galleryBusy: Boolean,
    onBack: () -> Unit,
    onPickGallery: () -> Unit,
    onManualInput: (() -> Unit)?,
    onScanned: (String) -> Unit,
    onHint: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = remember(context) { context.findMainActivity() }
    val c = BkTheme.colors

    var camera by remember { mutableStateOf<Camera?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    var cameraFailed by remember { mutableStateOf(false) }

    val previewView = remember(context) {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            setBackgroundColor(android.graphics.Color.BLACK)
        }
    }

    DisposableEffect(activity) {
        val window = activity?.window
        val controller = window?.let { WindowInsetsControllerCompat(it, it.decorView) }
        val prevStatus = controller?.isAppearanceLightStatusBars
        val prevNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (controller != null) {
                if (prevStatus != null) controller.isAppearanceLightStatusBars = prevStatus
                if (prevNav != null) controller.isAppearanceLightNavigationBars = prevNav
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        var released = false
        val analyzerExecutor = Executors.newSingleThreadExecutor()
        val mainExecutor = ContextCompat.getMainExecutor(context)
        var provider: ProcessCameraProvider? = null
        var analysisUseCase: ImageAnalysis? = null

        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            if (!released) {
                try {
                    val cameraProvider = providerFuture.get()
                    provider = cameraProvider

                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }

                    val analyzer = object : ImageAnalysis.Analyzer {
                        private var lastAnalyzedAt = 0L

                        override fun analyze(image: ImageProxy) {
                            try {
                                if (released || handled.get()) return
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastAnalyzedAt < FRAME_THROTTLE_MS) return
                                lastAnalyzedAt = now

                                val plane = image.planes.firstOrNull() ?: return
                                val buffer = plane.buffer
                                buffer.rewind()
                                if (!buffer.hasRemaining()) return
                                val bytes = ByteArray(buffer.remaining())
                                buffer.get(bytes)

                                val raw = QrDecoder.decodeYPlane(
                                    yBytes = bytes,
                                    width = image.width,
                                    height = image.height,
                                    rowStride = plane.rowStride,
                                    pixelStride = plane.pixelStride
                                )
                                if (raw.isNullOrBlank()) return

                                if (isValidOtpPayload(raw)) {
                                    if (handled.compareAndSet(false, true)) {
                                        mainExecutor.execute { if (!released) onScanned(raw) }
                                    }
                                } else {
                                    mainExecutor.execute {
                                        if (!released && !handled.get()) onHint("非有效 2FA 二维码（需 otpauth:// 格式）")
                                    }
                                }
                            } catch (_: Throwable) {
                                // 单帧异常忽略
                            } finally {
                                image.close()
                            }
                        }
                    }

                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setResolutionSelector(
                            ResolutionSelector.Builder()
                                .setResolutionStrategy(
                                    ResolutionStrategy(
                                        android.util.Size(1280, 720),
                                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                    )
                                )
                                .build()
                        )
                        .build()
                        .also {
                            it.setAnalyzer(analyzerExecutor, analyzer)
                            analysisUseCase = it
                        }

                    camera = cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis
                    )
                    cameraFailed = false
                } catch (_: Throwable) {
                    camera = null
                    cameraFailed = true
                }
            }
        }, mainExecutor)

        onDispose {
            released = true
            runCatching { camera?.cameraControl?.enableTorch(false) }
            camera = null
            torchOn = false
            runCatching { analysisUseCase?.clearAnalyzer() }
            runCatching { provider?.unbindAll() }
            analyzerExecutor.shutdown()
        }
    }

    val flashAvailable = camera?.cameraInfo?.hasFlashUnit() == true
    val shownHint = hintError ?: if (cameraFailed) "无法启动相机，可从相册选取二维码" else null
    val cornerColor by animateColorAsState(
        targetValue = if (succeeded) c.ok else Color.White,
        animationSpec = tween(160),
        label = "vfCorner"
    )
    val frameScale by animateFloatAsState(
        targetValue = if (succeeded) 0.96f else 1f,
        animationSpec = BkMotion.snappy(),
        label = "vfScale"
    )

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        // 干净的无扫描线暗幕取景框：识别成功时瞬时切绿微缩反馈
        Canvas(
            Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        ) {
            val window = VIEWFINDER_SIZE.toPx() * frameScale
            val corner = VIEWFINDER_CORNER.toPx()
            val left = (size.width - window) / 2f
            val top = (size.height - window) / 2f
            val frame = Rect(left, top, left + window, top + window)

            drawRect(Color(0x99000000))
            drawRoundRect(
                color = Color.Transparent,
                topLeft = Offset(left, top),
                size = Size(window, window),
                cornerRadius = CornerRadius(corner, corner),
                blendMode = BlendMode.Clear
            )
            drawRoundRect(
                color = if (succeeded) cornerColor.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.2f),
                topLeft = Offset(left, top),
                size = Size(window, window),
                cornerRadius = CornerRadius(corner, corner),
                style = Stroke(width = if (succeeded) 1.8.dp.toPx() else 0.8.dp.toPx())
            )
            val arm = 28.dp.toPx()
            val diameter = arm * 2f
            val style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            drawArc(cornerColor, 180f, 90f, false, Offset(frame.left, frame.top), Size(diameter, diameter), style = style)
            drawArc(cornerColor, 270f, 90f, false, Offset(frame.right - diameter, frame.top), Size(diameter, diameter), style = style)
            drawArc(cornerColor, 0f, 90f, false, Offset(frame.right - diameter, frame.bottom - diameter), Size(diameter, diameter), style = style)
            drawArc(cornerColor, 90f, 90f, false, Offset(frame.left, frame.bottom - diameter), Size(diameter, diameter), style = style)
        }

        AnimatedVisibility(
            visible = succeeded,
            enter = scaleIn(BkMotion.bouncy()) + fadeIn(tween(120)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(c.ok),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Check, contentDescription = "识别成功", tint = Color.White, modifier = Modifier.size(28.dp))
            }
        }

        // 顶栏
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .height(50.dp)
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color(0x66000000))
                    .border(0.5.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                    .tactileClickable(pressedScale = 0.9f, haptic = true, onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White, modifier = Modifier.size(20.dp))
            }

            Text(
                text = "扫描 2FA 二维码",
                modifier = Modifier.align(Alignment.Center),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )

            if (flashAvailable) {
                val torchBg by animateColorAsState(if (torchOn) c.accent else Color(0x66000000), tween(180), label = "torchBg")
                Row(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .height(34.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(torchBg)
                        .border(0.5.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(999.dp))
                        .tactileClickable(pressedScale = 0.94f, haptic = true) {
                            val next = !torchOn
                            camera?.cameraControl?.let { ctrl ->
                                torchOn = next
                                runCatching { ctrl.enableTorch(next) }
                            }
                        }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(if (torchOn) Color.White else Color.White.copy(alpha = 0.55f)))
                    Text(if (torchOn) "已开" else "手电筒", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
        }

        // 取景框下方提示
        Box(
            Modifier
                .align(Alignment.Center)
                .offset(y = VIEWFINDER_SIZE / 2 + 24.dp)
                .fillMaxWidth()
                .padding(horizontal = 36.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = shownHint ?: "将网站或应用上的 2FA 二维码放入框内",
                fontSize = 13.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Medium,
                color = if (shownHint != null) Color(0xFFFFC98A) else Color.White.copy(alpha = 0.84f),
                textAlign = TextAlign.Center
            )
        }

        // 底部浮窗操作：相册选取 + 可选一键切换手动输入
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 26.dp, start = 20.dp, end = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xB315171C))
                    .border(0.5.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(999.dp))
                    .tactileClickable(enabled = !galleryBusy && !succeeded, pressedScale = 0.95f, haptic = true, onClick = onPickGallery)
                    .padding(horizontal = 18.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                if (galleryBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.5.dp, color = Color.White)
                }
                Text(if (galleryBusy) "正在识别…" else "相册识码", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }

            if (onManualInput != null) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0x8815171C))
                        .border(0.5.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                        .tactileClickable(enabled = !succeeded, pressedScale = 0.95f, haptic = true, onClick = onManualInput)
                        .padding(horizontal = 16.dp, vertical = 11.dp)
                ) {
                    Text("手动输入", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.9f))
                }
            }
        }
    }
}

/* ============ 本地解码与工具函数 ============ */

private fun isValidOtpPayload(raw: String): Boolean {
    val text = raw.trim()
    if (text.isEmpty()) return false
    return TotpGenerator.parseOtpAuthUri(text) != null || TotpGenerator.isValidSecret(text)
}

private fun Context.hasCameraPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, CAMERA_PERMISSION) == PackageManager.PERMISSION_GRANTED

private fun openAppSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

private fun decodeQrFromUri(context: Context, uri: Uri): String? {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching {
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    val longestSide = maxOf(bounds.outWidth, bounds.outHeight)
    while (longestSide / (sampleSize * 2) >= MAX_GALLERY_IMAGE_SIDE) sampleSize *= 2

    val decoded = runCatching {
        resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(
                it,
                null,
                BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            )
        }
    }.getOrNull() ?: return null

    val scale = MAX_GALLERY_IMAGE_SIDE.toFloat() / maxOf(decoded.width, decoded.height)
    val bitmap = if (scale < 1f) {
        val tw = (decoded.width * scale).roundToInt().coerceAtLeast(1)
        val th = (decoded.height * scale).roundToInt().coerceAtLeast(1)
        runCatching { Bitmap.createScaledBitmap(decoded, tw, th, true) }.getOrNull() ?: decoded
    } else decoded

    return try {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        QrDecoder.decodeRgbPixels(pixels, w, h)
    } catch (_: Throwable) {
        null
    } finally {
        if (bitmap !== decoded) bitmap.recycle()
        decoded.recycle()
    }
}
