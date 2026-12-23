@file:Suppress("DEPRECATION")

package com.pockethub.aichat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.Camera
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import android.view.TextureView
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * 极速相机硬件预热池：
 * - 支持提前 0.5s / 1s / 2s 在后台预开后置摄像头，点击「拍照」秒开零卡顿
 * - 切到后台自动释放，绝不占用其他 App 摄像头
 */
internal object FastCameraPool {
    private val lock = Any()
    private val bgThread = HandlerThread("FastCamPrewarm").apply { start() }
    private val bgHandler = Handler(bgThread.looper)
    private var warmCamera: Camera? = null
    private var pendingRunnable: Runnable? = null

    private fun findBackCameraId(): Int {
        val count = Camera.getNumberOfCameras()
        val info = Camera.CameraInfo()
        for (i in 0 until count) {
            Camera.getCameraInfo(i, info)
            if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) return i
        }
        return if (count > 0) 0 else -1
    }

    private fun configureCamera(cam: Camera) {
        runCatching {
            val params = cam.parameters
            val modes = params.supportedFocusModes
            if (modes != null) {
                when {
                    Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE in modes ->
                        params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
                    Camera.Parameters.FOCUS_MODE_AUTO in modes ->
                        params.focusMode = Camera.Parameters.FOCUS_MODE_AUTO
                }
            }
            val sizes = params.supportedPreviewSizes
            if (!sizes.isNullOrEmpty()) {
                // 优先挑选清晰且帧率高的 1280~1920 预览尺寸
                val best = sizes
                    .filter { it.width <= 1920 && it.height <= 1080 }
                    .maxByOrNull { it.width * it.height }
                    ?: sizes.maxByOrNull { it.width * it.height }
                if (best != null) {
                    params.setPreviewSize(best.width, best.height)
                }
            }
            cam.parameters = params
            cam.setDisplayOrientation(90)
        }
    }

    fun schedulePrewarm(context: Context, delayMs: Long) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        synchronized(lock) {
            pendingRunnable?.let { bgHandler.removeCallbacks(it) }
            if (warmCamera != null) return
            val task = Runnable {
                synchronized(lock) {
                    if (warmCamera != null) return@Runnable
                    val id = findBackCameraId()
                    if (id < 0) return@Runnable
                    runCatching {
                        val cam = Camera.open(id)
                        configureCamera(cam)
                        warmCamera = cam
                    }
                }
            }
            pendingRunnable = task
            if (delayMs <= 0L) {
                bgHandler.post(task)
            } else {
                bgHandler.postDelayed(task, delayMs)
            }
        }
    }

    fun acquire(context: Context): Camera? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        synchronized(lock) {
            pendingRunnable?.let { bgHandler.removeCallbacks(it) }
            pendingRunnable = null
            val existing = warmCamera
            if (existing != null) {
                warmCamera = null
                return existing
            }
        }
        return runCatching {
            val id = findBackCameraId()
            if (id < 0) return null
            val cam = Camera.open(id)
            configureCamera(cam)
            cam
        }.getOrNull()
    }

    fun releaseWarm() {
        synchronized(lock) {
            pendingRunnable?.let { bgHandler.removeCallbacks(it) }
            pendingRunnable = null
            runCatching {
                warmCamera?.stopPreview()
                warmCamera?.release()
            }
            warmCamera = null
        }
    }
}

private data class CapturedShot(
    val id: Long,
    val thumb: Bitmap,
    val attachment: ChatAttachment
)

@Composable
internal fun FastMultiCameraOverlay(
    onCancel: () -> Unit,
    onConfirm: (List<ChatAttachment>) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var textureRef by remember { mutableStateOf<TextureView?>(null) }
    var shots by remember { mutableStateOf<List<CapturedShot>>(emptyList()) }
    var flashAlpha by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var capturing by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                cameraRef?.stopPreview()
                cameraRef?.release()
            }
            cameraRef = null
        }
    }

    fun startPreviewOn(surface: SurfaceTexture) {
        scope.launch(Dispatchers.IO) {
            val cam = cameraRef ?: FastCameraPool.acquire(ctx)
            if (cam == null) {
                withContext(Dispatchers.Main) {
                    cameraError = "无法打开后置摄像头，请确认已授予相机权限"
                }
                return@launch
            }
            val err = runCatching {
                cam.setDisplayOrientation(90)
                cam.setPreviewTexture(surface)
                cam.startPreview()
            }.exceptionOrNull()
            withContext(Dispatchers.Main) {
                if (err != null) {
                    runCatching { cam.release() }
                    cameraError = "相机启动失败：${err.message}"
                } else {
                    cameraRef = cam
                    cameraError = null
                }
            }
        }
    }

    fun snapOnePhoto() {
        val tv = textureRef ?: return
        if (capturing) return
        val rawBmp = tv.bitmap ?: return
        capturing = true
        flashAlpha = true
        scope.launch {
            delay(90L)
            flashAlpha = false
        }
        scope.launch(Dispatchers.IO) {
            val shot = runCatching {
                val maxSide = 1280
                val scaled = if (rawBmp.width > maxSide || rawBmp.height > maxSide) {
                    val ratio = minOf(maxSide.toFloat() / rawBmp.width, maxSide.toFloat() / rawBmp.height)
                    Bitmap.createScaledBitmap(
                        rawBmp,
                        (rawBmp.width * ratio).toInt().coerceAtLeast(1),
                        (rawBmp.height * ratio).toInt().coerceAtLeast(1),
                        true
                    )
                } else rawBmp
                val baos = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 85, baos)
                val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

                val thumbSide = 140
                val tRatio = minOf(thumbSide.toFloat() / rawBmp.width, thumbSide.toFloat() / rawBmp.height)
                val thumb = Bitmap.createScaledBitmap(
                    rawBmp,
                    (rawBmp.width * tRatio).toInt().coerceAtLeast(1),
                    (rawBmp.height * tRatio).toInt().coerceAtLeast(1),
                    true
                )
                val ts = System.currentTimeMillis()
                CapturedShot(
                    id = ts,
                    thumb = thumb,
                    attachment = ChatAttachment(
                        name = "拍照_${shots.size + 1}.jpg",
                        mime = "image/jpeg",
                        isImage = true,
                        base64 = b64
                    )
                )
            }.getOrNull()
            withContext(Dispatchers.Main) {
                if (shot != null) {
                    shots = shots + shot
                } else {
                    Toast.makeText(ctx, "拍照保存失败", Toast.LENGTH_SHORT).show()
                }
                capturing = false
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        if (cameraError != null) {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(cameraError!!, color = Color.White, fontSize = 14.sp)
                Spacer(Modifier.height(14.dp))
                SmallChipButton("返回", AccentBlue) { onCancel() }
            }
        } else {
            var previewSize by remember { mutableStateOf(IntSize.Zero) }
            var focusTapPos by remember { mutableStateOf<Offset?>(null) }
            var focusLocked by remember { mutableStateOf(false) }
            var focusSeq by remember { mutableIntStateOf(0) }

            LaunchedEffect(focusSeq) {
                if (focusSeq > 0) {
                    delay(1200L)
                    focusTapPos = null
                }
            }

            fun triggerTapFocus(tap: Offset) {
                val cam = cameraRef ?: return
                focusTapPos = tap
                focusLocked = false
                focusSeq++
                val w = previewSize.width.coerceAtLeast(1)
                val h = previewSize.height.coerceAtLeast(1)
                runCatching {
                    cam.cancelAutoFocus()
                    val params = cam.parameters
                    val cx = ((tap.y / h.toFloat()) * 2000f - 1000f).toInt().coerceIn(-880, 880)
                    val cy = (((1f - tap.x / w.toFloat()) * 2000f) - 1000f).toInt().coerceIn(-880, 880)
                    val areaRect = Rect(
                        (cx - 120).coerceAtLeast(-1000),
                        (cy - 120).coerceAtLeast(-1000),
                        (cx + 120).coerceAtMost(1000),
                        (cy + 120).coerceAtMost(1000)
                    )
                    val areas = listOf(Camera.Area(areaRect, 1000))
                    if (params.maxNumFocusAreas > 0) {
                        params.focusAreas = areas
                    }
                    if (params.maxNumMeteringAreas > 0) {
                        params.meteringAreas = areas
                    }
                    val modes = params.supportedFocusModes
                    if (modes != null && Camera.Parameters.FOCUS_MODE_AUTO in modes) {
                        params.focusMode = Camera.Parameters.FOCUS_MODE_AUTO
                    }
                    cam.parameters = params
                    cam.autoFocus { success, c ->
                        focusLocked = success
                        scope.launch {
                            delay(2400L)
                            runCatching {
                                val p2 = c.parameters
                                val m2 = p2.supportedFocusModes
                                if (m2 != null && Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE in m2) {
                                    p2.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
                                    c.parameters = p2
                                }
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { previewSize = it }
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            triggerTapFocus(offset)
                        }
                    }
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                    TextureView(context).apply {
                        textureRef = this
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                                startPreviewOn(surface)
                            }
                            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}
                            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                runCatching {
                                    cameraRef?.stopPreview()
                                    cameraRef?.release()
                                }
                                cameraRef = null
                                return true
                            }
                            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
                        }
                    }
                }
                )
                val ringPos = focusTapPos
                if (ringPos != null) {
                    val halfPx = with(LocalDensity.current) { 30.dp.toPx() }
                    Box(
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    (ringPos.x - halfPx).toInt(),
                                    (ringPos.y - halfPx).toInt()
                                )
                            }
                            .size(60.dp)
                            .border(
                                width = 2.dp,
                                color = if (focusLocked) Color(0xFF22C55E) else Color(0xFFFACC15),
                                shape = RoundedCornerShape(8.dp)
                            )
                    )
                }
            }
        }

        if (flashAlpha) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = 0.45f))
            )
        }

        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (shots.isEmpty()) "后置极速连拍 · 点屏幕可对焦" else "已拍 ${shots.size} 张 · 可继续拍或点右下角 ✓",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "✕",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { onCancel() }
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }

        // Bottom controls & thumbnail strip
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color.Black.copy(alpha = 0.58f))
                .padding(top = 10.dp, bottom = 18.dp, start = 16.dp, end = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (shots.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    shots.forEachIndexed { idx, shot ->
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.5.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(10.dp))
                        ) {
                            Image(
                                bitmap = shot.thumb.asImageBitmap(),
                                contentDescription = "shot_${idx + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.7f))
                                    .clickable {
                                        shots = shots.filterNot { it.id == shot.id }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("×", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left: Cancel
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                        .clickable { onCancel() },
                    contentAlignment = Alignment.Center
                ) {
                    Text("取消", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }

                // Center: Shutter button
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable { snapOnePhoto() }
                )

                // Right: Checkmark confirm button
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(if (shots.isNotEmpty()) Color(0xFF10B981) else Color.White.copy(alpha = 0.16f))
                        .clickable(enabled = shots.isNotEmpty()) {
                            onConfirm(shots.map { it.attachment })
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "✓",
                            color = if (shots.isNotEmpty()) Color.White else Color.White.copy(alpha = 0.45f),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (shots.isNotEmpty()) {
                            Text(
                                "${shots.size}",
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}
