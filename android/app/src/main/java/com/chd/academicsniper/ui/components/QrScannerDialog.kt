package com.chd.academicsniper.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.runtime.rememberCoroutineScope
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * 现场签到二维码解析结果
 */
data class ParsedCheckInQr(
    val md5id: String,
    val academicId: String? = null,
    val rawText: String,
    val isTest: Boolean = false
) {
    companion object {
        private val MD5_HEX_REGEX = Regex("[a-fA-F0-9]{32}")
        private val URL_MD5_REGEX = Regex("[?&]md5id=([^&#]+)", RegexOption.IGNORE_CASE)
        private val URL_ACADEMIC_ID_REGEX = Regex("[?&]academicId=([0-9]+)", RegexOption.IGNORE_CASE)

        fun parse(raw: String): ParsedCheckInQr? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null

            val isTest = trimmed.contains("test", ignoreCase = true) ||
                         trimmed.contains("mock", ignoreCase = true) ||
                         trimmed.contains("demo", ignoreCase = true)

            val aid = URL_ACADEMIC_ID_REGEX.find(trimmed)?.groupValues?.get(1)

            // 1. URL 格式: 例如 .../checking?md5id=XXX&academicId=YYY (支持任意合法格式的 md5id)
            val urlMd5 = URL_MD5_REGEX.find(trimmed)?.groupValues?.get(1)
            if (!urlMd5.isNullOrBlank()) {
                return ParsedCheckInQr(md5id = urlMd5, academicId = aid, rawText = trimmed, isTest = isTest)
            }

            // 2. 纯 32 位 MD5 串 (包含带连字符的标准 36 位 UUID 格式)
            val stripped = trimmed.replace("-", "")
            if (stripped.length == 32 && MD5_HEX_REGEX.matches(stripped)) {
                val isKnownTest = isTest ||
                                  stripped.equals("c4ca4238a0b923820dcc509a6f75849b", ignoreCase = true) ||
                                  stripped.startsWith("00000000")
                return ParsedCheckInQr(md5id = stripped, rawText = trimmed, isTest = isKnownTest)
            }

            // 3. 包含在任意文本里的 32 位 MD5 子串
            val generalMd5 = MD5_HEX_REGEX.find(stripped)?.value
            if (generalMd5 != null) {
                return ParsedCheckInQr(md5id = generalMd5, academicId = aid, rawText = trimmed, isTest = isTest)
            }

            // 4. 测试专用格式 (例如用于测试扫描的二维码)
            if (isTest) {
                val fakeMd5 = "c4ca4238a0b923820dcc509a6f75849b"
                return ParsedCheckInQr(md5id = fakeMd5, academicId = aid, rawText = trimmed, isTest = true)
            }

            // 5. 宽松通用核销短码 / 动态口令兜底 (支持现场如 4 位短码 "GG@A" 等任意非 URL、无空白的令牌串)
            // 排除：以 http/https 开头的非核销 URL、含空白字符或换行的自然语言句子、含常见句子标点(!?:,;)
            if (!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true) &&
                trimmed.length in 2..64 &&
                trimmed.matches(Regex("^[a-zA-Z0-9_@#+=$-]{2,64}$"))) {
                return ParsedCheckInQr(md5id = trimmed, academicId = aid, rawText = trimmed, isTest = isTest)
            }

            return null
        }
    }
}

/**
 * 针对非核销二维码提供精准、友好的场景引导与排查说明
 */
internal fun formatInvalidQrFeedback(raw: String): String {
    val trimmed = raw.trim()
    val snippet = if (trimmed.length > 25) trimmed.take(23) + "…" else trimmed
    return when {
        trimmed.contains("key=bm") || trimmed.contains("/academic?") || trimmed.contains("/academic2") ->
            "已识别: $snippet\n⚠️ 此码为【活动报名码】，请扫大屏幕上的【现场签到码】"
        trimmed.contains("xshd.chd.edu.cn") || trimmed.contains("/teunk/") ->
            "已识别系统主页入口\n⚠️ 此码为【步骤一：微信端入口】，现场签到请对准【步骤二：检票码】"
        trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true) ->
            "已识别网页链接: $snippet\n⚠️ 非讲座现场签到核销码"
        else ->
            "已识别: $snippet\n⚠️ 未包含有效的现场签到核销信息"
    }
}

/**
 * 原生相机扫码核销全屏弹窗
 *
 * 基于 CameraX 原生取景 + Google ML Kit 离线二维码识别
 */
@Composable
fun QrScannerDialog(
    activityNameHint: String? = null,
    onScanned: (ParsedCheckInQr) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasCameraPermission = isGranted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val coroutineScope = rememberCoroutineScope()
    var isScannedHandled by remember { mutableStateOf(false) }
    var scanFeedback by remember { mutableStateOf<String?>(null) }
    var isDecodingGallery by remember { mutableStateOf(false) }

    val zxingReader = remember {
        MultiFormatReader().apply {
            val hints = mapOf<DecodeHintType, Any>(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to java.lang.Boolean.TRUE,
                DecodeHintType.CHARACTER_SET to "UTF-8"
            )
            setHints(hints)
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        isDecodingGallery = true
        scanFeedback = "正在解析相册图片二维码..."
        coroutineScope.launch(Dispatchers.IO) {
            try {
                val inputStream = context.contentResolver.openInputStream(uri)
                val bitmap = BitmapFactory.decodeStream(inputStream)
                inputStream?.close()

                if (bitmap != null) {
                    val rawText = decodeQrFromBitmap(bitmap, zxingReader)
                    withContext(Dispatchers.Main) {
                        isDecodingGallery = false
                        if (!rawText.isNullOrBlank()) {
                            triggerVibration(context)
                            val parsed = ParsedCheckInQr.parse(rawText)
                            if (parsed != null && !isScannedHandled) {
                                isScannedHandled = true
                                onScanned(parsed)
                            } else {
                                scanFeedback = formatInvalidQrFeedback(rawText)
                            }
                        } else {
                            scanFeedback = "未在选中的相册图片中识别到二维码，请确认照片清晰无遮挡"
                        }
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        isDecodingGallery = false
                        scanFeedback = "相册图片加载失败，请重试"
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    isDecodingGallery = false
                    scanFeedback = "相册解析异常: ${e.message}"
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (hasCameraPermission) {
                CameraPreviewAndOverlay(
                    activityNameHint = activityNameHint,
                    onScanned = onScanned,
                    onDismiss = onDismiss,
                    onOpenGallery = { galleryLauncher.launch("image/*") },
                    scanFeedback = scanFeedback,
                    onScanFeedbackChange = { scanFeedback = it },
                    isScannedHandled = isScannedHandled,
                    onMarkScanned = { isScannedHandled = true },
                    zxingReader = zxingReader
                )
            } else {
                // 相机权限未授予提示
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "📷 需要相机权限",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "现场签到打卡需要通过相机扫描工作人员出示的二维码。\n请在系统弹窗中允许相机访问权限，或直接从相册选取已保存的照片。",
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = Color(0xFFD1D5DB),
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(24.dp))
                    Button(
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFAE1C1C))
                    ) {
                        Text("授予相机权限")
                    }
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = { galleryLauncher.launch("image/*") },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        border = androidx.compose.foundation.BorderStroke(0.5.dp, Color(0x88FFFFFF)),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = Color.White
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("从相册选择二维码图片", fontSize = 13.sp, color = Color.White)
                    }
                    scanFeedback?.let { feedback ->
                        Spacer(Modifier.height(16.dp))
                        Box(
                            modifier = Modifier
                                .background(Color(0xEE1E293B), RoundedCornerShape(8.dp))
                                .border(0.5.dp, Color(0xFFF59E0B), RoundedCornerShape(8.dp))
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = feedback,
                                fontSize = 12.sp,
                                color = Color(0xFFFDE68A),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(
                        onClick = onDismiss,
                        border = androidx.compose.foundation.BorderStroke(0.5.dp, Color(0x66FFFFFF)),
                        shape = RoundedCornerShape(20.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color(0x22000000),
                            contentColor = Color(0xFFD1D5DB)
                        )
                    ) {
                        Text("关闭 / 取消", fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraPreviewAndOverlay(
    activityNameHint: String?,
    onScanned: (ParsedCheckInQr) -> Unit,
    onDismiss: () -> Unit,
    onOpenGallery: () -> Unit,
    scanFeedback: String?,
    onScanFeedbackChange: (String) -> Unit,
    isScannedHandled: Boolean,
    onMarkScanned: () -> Unit,
    zxingReader: MultiFormatReader
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var torchEnabled by remember { mutableStateOf(false) }
    var cameraControl by remember { mutableStateOf<CameraControl?>(null) }

    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            cameraExecutor.shutdown()
        }
    }

    Box(Modifier.fillMaxSize()) {
        // 1. CameraX 实时画面
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    try {
                        val cameraProvider = cameraProviderFuture.get()
                        val preview = Preview.Builder().build().also {
                            it.setSurfaceProvider(previewView.surfaceProvider)
                        }

                        val imageAnalysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()

                        imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->
                            if (isScannedHandled) {
                                imageProxy.close()
                                return@setAnalyzer
                            }
                            try {
                                val yPlane = imageProxy.planes[0]
                                val buffer = yPlane.buffer
                                buffer.rewind() // 确保 position 从 0 开始
                                val rowStride = yPlane.rowStride
                                val pixelStride = yPlane.pixelStride
                                val width = imageProxy.width
                                val height = imageProxy.height

                                // 健壮提取 YUV420 灰度 (Luminance) 字节数据
                                val yData = if (rowStride == width && pixelStride == 1) {
                                    val data = ByteArray(buffer.remaining())
                                    buffer.get(data)
                                    data
                                } else {
                                    val data = ByteArray(width * height)
                                    val rowBuffer = ByteArray(rowStride)
                                    for (row in 0 until height) {
                                        val bytesToRead = minOf(rowStride, buffer.remaining())
                                        buffer.get(rowBuffer, 0, bytesToRead)
                                        if (pixelStride == 1) {
                                            System.arraycopy(rowBuffer, 0, data, row * width, width)
                                        } else {
                                            for (col in 0 until width) {
                                                data[row * width + col] = rowBuffer[col * pixelStride]
                                            }
                                        }
                                    }
                                    data
                                }

                                val rotationDegrees = imageProxy.imageInfo.rotationDegrees
                                val rotated = rotateYuvLuminance(yData, width, height, rotationDegrees)

                                val source = PlanarYUVLuminanceSource(
                                    rotated.data,
                                    rotated.width,
                                    rotated.height,
                                    0,
                                    0,
                                    rotated.width,
                                    rotated.height,
                                    false
                                )

                                // 双二值化器策略: HybridBinarizer 优先, 失败自动降级 GlobalHistogramBinarizer
                                var rawResult: com.google.zxing.Result? = null
                                try {
                                    val bitmap = BinaryBitmap(HybridBinarizer(source))
                                    rawResult = zxingReader.decodeWithState(bitmap)
                                } catch (_: NotFoundException) {
                                    try {
                                        val bitmap = BinaryBitmap(com.google.zxing.common.GlobalHistogramBinarizer(source))
                                        rawResult = zxingReader.decodeWithState(bitmap)
                                    } catch (_: NotFoundException) {
                                        if (rotationDegrees != 0) {
                                            try {
                                                val rawSource = PlanarYUVLuminanceSource(
                                                    yData, width, height, 0, 0, width, height, false
                                                )
                                                val rawBitmap = BinaryBitmap(HybridBinarizer(rawSource))
                                                rawResult = zxingReader.decodeWithState(rawBitmap)
                                            } catch (_: Exception) {}
                                        }
                                    }
                                }

                                if (rawResult != null && !rawResult.text.isNullOrBlank()) {
                                    val raw = rawResult.text
                                    triggerVibration(ctx) // 检测到任何二维码立即震动反馈
                                    val parsed = ParsedCheckInQr.parse(raw)
                                    if (parsed != null && !isScannedHandled) {
                                        onMarkScanned()
                                        ContextCompat.getMainExecutor(ctx).execute {
                                            onScanned(parsed)
                                        }
                                    } else if (parsed == null && !isScannedHandled) {
                                        ContextCompat.getMainExecutor(ctx).execute {
                                            onScanFeedbackChange(formatInvalidQrFeedback(raw))
                                        }
                                    }
                                }
                            } catch (_: NotFoundException) {
                                // 当前帧未检测到二维码, 正常继续下一帧
                            } catch (_: Exception) {
                                // 忽略偶发解码容错异常
                            } finally {
                                zxingReader.reset()
                                imageProxy.close()
                            }
                        }

                        cameraProvider.unbindAll()
                        val camera: Camera = cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            imageAnalysis
                        )
                        cameraControl = camera.cameraControl
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }, ContextCompat.getMainExecutor(ctx))

                previewView
            },
            modifier = Modifier.fillMaxSize()
        )

        // 2. 扫码取景框遮罩与激光动画
        val boxSize = 250.dp
        val density = LocalDensity.current
        val boxSizePx = with(density) { boxSize.toPx() }

        val transition = rememberInfiniteTransition(label = "laser_transition")
        val laserProgress by transition.animateFloat(
            initialValue = 0.05f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(1800, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "laser_anim"
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            val canvasW = size.width
            val canvasH = size.height
            val left = (canvasW - boxSizePx) / 2f
            val top = (canvasH - boxSizePx) / 2f - 40f // 稍微上移避开底部操作区

            // 半透明暗色全屏遮罩，中间透明镂空
            val maskPath = Path().apply {
                addRect(Rect(0f, 0f, canvasW, canvasH))
                val hole = RoundRect(
                    Rect(left, top, left + boxSizePx, top + boxSizePx),
                    CornerRadius(24f, 24f)
                )
                addRoundRect(hole)
                fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
            }
            drawPath(maskPath, color = Color(0x99000000))

            // 镂空视窗四角加粗高亮线 (#AE1C1C 品牌深红)
            val cornerLen = 32f
            val strokeW = 8f
            val cornerColor = Color(0xFFAE1C1C)

            // 左上角
            drawLine(cornerColor, Offset(left, top), Offset(left + cornerLen, top), strokeW)
            drawLine(cornerColor, Offset(left, top), Offset(left, top + cornerLen), strokeW)

            // 右上角
            drawLine(cornerColor, Offset(left + boxSizePx - cornerLen, top), Offset(left + boxSizePx, top), strokeW)
            drawLine(cornerColor, Offset(left + boxSizePx, top), Offset(left + boxSizePx, top + cornerLen), strokeW)

            // 左下角
            drawLine(cornerColor, Offset(left, top + boxSizePx - cornerLen), Offset(left, top + boxSizePx), strokeW)
            drawLine(cornerColor, Offset(left, top + boxSizePx), Offset(left + cornerLen, top + boxSizePx), strokeW)

            // 右下角
            drawLine(cornerColor, Offset(left + boxSizePx - cornerLen, top + boxSizePx), Offset(left + boxSizePx, top + boxSizePx), strokeW)
            drawLine(cornerColor, Offset(left + boxSizePx, top), Offset(left + boxSizePx, top + boxSizePx - cornerLen), strokeW)

            // 渐变激光扫描线
            val laserY = top + boxSizePx * laserProgress
            val laserBrush = Brush.horizontalGradient(
                colors = listOf(
                    Color(0x00AE1C1C),
                    Color(0xFFE53E3E),
                    Color(0xFFFF8A80),
                    Color(0xFFE53E3E),
                    Color(0x00AE1C1C)
                ),
                startX = left,
                endX = left + boxSizePx
            )
            drawLine(
                brush = laserBrush,
                start = Offset(left + 8f, laserY),
                end = Offset(left + boxSizePx - 8f, laserY),
                strokeWidth = 5f
            )
        }

        // 3. 顶部导航与关闭按钮
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 40.dp, start = 16.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color(0x66000000))
                    .clickable { onDismiss() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "关闭",
                    tint = Color.White
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "现场扫码核销",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                if (!activityNameHint.isNullOrEmpty()) {
                    Text(
                        text = activityNameHint,
                        fontSize = 12.sp,
                        color = Color(0xFFD1D5DB),
                        maxLines = 1
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // 相册选图按钮
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0x66000000))
                        .clickable { onOpenGallery() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = "相册选图",
                        tint = Color.White
                    )
                }

                // 补光灯按钮
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (torchEnabled) Color(0xFFAE1C1C) else Color(0x66000000))
                        .clickable {
                            torchEnabled = !torchEnabled
                            cameraControl?.enableTorch(torchEnabled)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (torchEnabled) Icons.Default.FlashlightOn else Icons.Default.FlashlightOff,
                        contentDescription = "补光灯",
                        tint = Color.White
                    )
                }
            }
        }

        // 4. 底部提示与操作项
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 36.dp, start = 24.dp, end = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            scanFeedback?.let { feedback ->
                Box(
                    modifier = Modifier
                        .padding(bottom = 12.dp)
                        .background(Color(0xEE1E293B), RoundedCornerShape(8.dp))
                        .border(0.5.dp, Color(0xFFF59E0B), RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = feedback,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = Color(0xFFFDE68A),
                        textAlign = TextAlign.Center
                    )
                }
            }

            Text(
                text = "校方活动大量使用外部签到小程序登记，请确认是否是学术活动系统签到码",
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = Color(0xFFFDE68A),
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(16.dp))

            OutlinedButton(
                onClick = onOpenGallery,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = Color.White
                ),
                border = androidx.compose.foundation.BorderStroke(0.5.dp, Color(0x88FFFFFF)),
                shape = RoundedCornerShape(20.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PhotoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = Color.White
                )
                Spacer(Modifier.width(8.dp))
                Text("从相册选择二维码图片", fontSize = 13.sp, color = Color.White)
            }
        }
    }
}

private fun triggerVibration(context: Context) {
    try {
        val vibrator = ContextCompat.getSystemService(context, Vibrator::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(80)
        }
    } catch (_: Exception) {}
}

/**
 * 从静态 Bitmap 中多策略解码二维码 (支持相册大图、截屏、低对比度、低密度码)
 */
internal fun decodeQrFromBitmap(bitmap: Bitmap, reader: MultiFormatReader): String? {
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val source = RGBLuminanceSource(width, height, pixels)
    try {
        // 1. 优先使用快速高精度的 HybridBinarizer
        try {
            val binaryBitmap = BinaryBitmap(HybridBinarizer(source))
            val res = reader.decodeWithState(binaryBitmap)
            if (!res.text.isNullOrBlank()) return res.text
        } catch (_: NotFoundException) {
            // 继续尝试兜底
        }

        // 2. 降级使用对低对比度/光照不均更鲁棒的 GlobalHistogramBinarizer
        try {
            val fallbackBitmap = BinaryBitmap(GlobalHistogramBinarizer(source))
            val res = reader.decodeWithState(fallbackBitmap)
            if (!res.text.isNullOrBlank()) return res.text
        } catch (_: Exception) {
            // 忽略
        }

        // 3. 对高分辨率照片/截屏进行等比例缩放兜底 (防止相册大图点阵模糊或像素过密)
        if (width > 1200 || height > 1200) {
            val scale = 1000f / maxOf(width, height)
            val scaledW = (width * scale).toInt()
            val scaledH = (height * scale).toInt()
            if (scaledW > 0 && scaledH > 0) {
                val scaledBitmap = Bitmap.createScaledBitmap(bitmap, scaledW, scaledH, true)
                val scaledPixels = IntArray(scaledW * scaledH)
                scaledBitmap.getPixels(scaledPixels, 0, scaledW, 0, 0, scaledW, scaledH)
                val scaledSource = RGBLuminanceSource(scaledW, scaledH, scaledPixels)
                try {
                    val binaryBitmap = BinaryBitmap(HybridBinarizer(scaledSource))
                    val res = reader.decodeWithState(binaryBitmap)
                    if (!res.text.isNullOrBlank()) return res.text
                } catch (_: Exception) {}
                try {
                    val fallbackBitmap = BinaryBitmap(GlobalHistogramBinarizer(scaledSource))
                    val res = reader.decodeWithState(fallbackBitmap)
                    if (!res.text.isNullOrBlank()) return res.text
                } catch (_: Exception) {}
            }
        }
    } finally {
        reader.reset()
    }
    return null
}

/**
 * 旋转后的灰度像素缓冲与尺寸
 */
internal data class RotatedLuminance(
    val data: ByteArray,
    val width: Int,
    val height: Int
)

/**
 * 将相机传感器的灰度帧按屏幕物理朝向做毫秒级纯 Java 内存转置
 * 摆脱原生 .so 依赖与 GMS 限制, 完美兼容鸿蒙 HarmonyOS 与各类安卓设备
 */
internal fun rotateYuvLuminance(
    data: ByteArray,
    width: Int,
    height: Int,
    rotationDegrees: Int
): RotatedLuminance {
    return when (rotationDegrees) {
        90 -> {
            val rotated = ByteArray(width * height)
            var k = 0
            for (x in 0 until width) {
                for (y in height - 1 downTo 0) {
                    rotated[k++] = data[y * width + x]
                }
            }
            RotatedLuminance(rotated, height, width)
        }
        180 -> {
            val rotated = ByteArray(width * height)
            var k = 0
            for (i in (width * height - 1) downTo 0) {
                rotated[k++] = data[i]
            }
            RotatedLuminance(rotated, width, height)
        }
        270 -> {
            val rotated = ByteArray(width * height)
            var k = 0
            for (x in width - 1 downTo 0) {
                for (y in 0 until height) {
                    rotated[k++] = data[y * width + x]
                }
            }
            RotatedLuminance(rotated, height, width)
        }
        else -> RotatedLuminance(data, width, height)
    }
}

