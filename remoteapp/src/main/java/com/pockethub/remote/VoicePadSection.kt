package com.pockethub.remote

import android.Manifest
import android.app.Activity
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
internal fun GiantVoicePadView(
    p: RemotePalette,
    isConnected: Boolean,
    vibrateEnabled: Boolean,
    vibrateLevel: Int,
    onSwitchToNormal: () -> Unit,
    onSwitchToSunflower: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val prefs = remember { context.getSharedPreferences("remote_voice_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    // 高度占比（0.35 ~ 0.85，默认 0.58 占满下半屏）与样式（CIRCLE 圆圈 / SQUARE 方块 / LIST 列表+大按钮）
    var heightPct by remember { mutableFloatStateOf(prefs.getFloat("voice_height_pct", 0.58f).coerceIn(0.35f, 0.85f)) }
    var styleMode by remember { mutableStateOf(prefs.getString("voice_style_mode", "CIRCLE") ?: "CIRCLE") }
    var autoEnter by remember { mutableStateOf(prefs.getBoolean("voice_auto_enter", false)) }

    // 免费语音 API 配置（默认 SYSTEM 免 Key，或 CLOUD 免费硅基流动 SenseVoiceSmall / Groq Whisper）
    var engine by remember { mutableStateOf(prefs.getString("voice_engine", "SYSTEM") ?: "SYSTEM") }
    var apiUrl by remember { mutableStateOf(prefs.getString("voice_api_url", "https://api.siliconflow.cn/v1/audio/transcriptions") ?: "https://api.siliconflow.cn/v1/audio/transcriptions") }
    var apiKey by remember { mutableStateOf(prefs.getString("voice_api_key", "") ?: "") }
    var apiModel by remember { mutableStateOf(prefs.getString("voice_api_model", "FunAudioLLM/SenseVoiceSmall") ?: "FunAudioLLM/SenseVoiceSmall") }

    var showVoiceSettings by remember { mutableStateOf(false) }

    var isPressing by remember { mutableStateOf(false) }
    var isCancelling by remember { mutableStateOf(false) }
    var amplitude by remember { mutableFloatStateOf(0f) }
    var statusText by remember { mutableStateOf("按住下方大按钮说话，松手直发电脑") }
    var livePreview by remember { mutableStateOf("") }
    var pressStartMs by remember { mutableLongStateOf(0L) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var historyList by remember { mutableStateOf<List<String>>(emptyList()) }

    val curConfig by rememberUpdatedState(VoiceApiConfig(engine, apiUrl, apiKey, apiModel))
    val curAutoEnter by rememberUpdatedState(autoEnter)
    val curVibeEnabled by rememberUpdatedState(vibrateEnabled)
    val curVibeLevel by rememberUpdatedState(vibrateLevel)

    DisposableEffect(Unit) {
        onDispose { VoiceAsrEngine.release() }
    }

    LaunchedEffect(isPressing) {
        if (!isPressing) {
            elapsedSec = 0f
            return@LaunchedEffect
        }
        while (isPressing) {
            elapsedSec = ((System.currentTimeMillis() - pressStartMs) / 100L) / 10f
            delay(100L)
        }
    }

    fun sendRecognizedText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        RemoteControlServer.sendDiff(0, clean)
        if (curAutoEnter) {
            scope.launch {
                delay(40L)
                RemoteControlServer.sendKey("ENTER")
            }
        }
        historyList = (listOf(clean) + historyList).distinct().take(12)
        livePreview = clean
        statusText = if (isConnected) "✅ 已发送至电脑" else "⚠ 已识别（未连电脑）"
    }

    fun saveHeight(next: Float) {
        val clamped = next.coerceIn(0.35f, 0.85f)
        heightPct = clamped
        prefs.edit().putFloat("voice_height_pct", clamped).apply()
    }

    fun saveStyle(next: String) {
        styleMode = next
        prefs.edit().putString("voice_style_mode", next).apply()
    }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 模式切换条：圆圈 / 方块 / 列表 + 高度快调 + 语音设置
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("CIRCLE" to "● 圆圈", "SQUARE" to "■ 方块", "LIST" to "☰ 列表").forEach { (m, lbl) ->
                val sel = styleMode == m
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (sel) p.cyan.copy(alpha = 0.22f) else p.card)
                        .border(1.dp, if (sel) p.cyan else p.border, RoundedCornerShape(9.dp))
                        .clickable { saveStyle(m) }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(lbl, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) p.cyan else p.textMain)
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(p.card)
                    .border(1.dp, p.amber.copy(alpha = 0.7f), RoundedCornerShape(9.dp))
                    .clickable { showVoiceSettings = true }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("⚙ 语音", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.amber)
            }
        }

        // 上半区（随下方语音区高度自动伸缩）：状态/识别预览 + 列表历史 + 快捷操作
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            val totalH = maxHeight
            val bottomH = totalH * heightPct
            val topH = (totalH - bottomH).coerceAtLeast(56.dp)

            Column(modifier = Modifier.fillMaxSize()) {
                // 上半部分区域
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(topH)
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.card)
                        .border(1.dp, p.border, RoundedCornerShape(14.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (engine == "CLOUD") "☁ 云端免费API" else "🎙 系统免Key语音",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = p.cyan
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("高${(heightPct * 100).roundToInt()}%", fontSize = 11.sp, color = p.textSub)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(p.cardInner)
                                    .border(1.dp, p.border, RoundedCornerShape(6.dp))
                                    .clickable { saveHeight(heightPct - 0.05f) }
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) { Text("－", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textMain) }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(p.cardInner)
                                    .border(1.dp, p.border, RoundedCornerShape(6.dp))
                                    .clickable { saveHeight(heightPct + 0.05f) }
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) { Text("＋", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textMain) }
                        }
                    }

                    if (styleMode == "LIST") {
                        // 列表模式：展示语音历史记录（点一下重发电脑）+ 常用快捷按钮
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(vertical = 4.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (historyList.isEmpty()) {
                                Text(
                                    text = livePreview.ifEmpty { statusText },
                                    fontSize = 13.sp,
                                    color = p.textSub
                                )
                            } else {
                                historyList.forEach { item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(p.cardInner)
                                            .clickable {
                                                RemoteControlServer.sendDiff(0, item)
                                                statusText = "✅ 已重发：$item"
                                            }
                                            .padding(horizontal = 9.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = item,
                                            fontSize = 12.sp,
                                            color = p.textMain,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text("重发", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                                    }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("ENTER" to "回车", "BACKSPACE" to "退格", "SELECT_ALL" to "全选", "PASTE" to "粘贴").forEach { (code, lbl) ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(p.cardInner)
                                        .border(1.dp, p.border, RoundedCornerShape(7.dp))
                                        .clickable { RemoteControlServer.sendKey(code) }
                                        .padding(vertical = 5.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(lbl, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = livePreview.ifEmpty { statusText },
                                fontSize = if (livePreview.isNotEmpty()) 15.sp else 12.sp,
                                fontWeight = if (livePreview.isNotEmpty()) FontWeight.Bold else FontWeight.Normal,
                                color = if (isCancelling) Color(0xFFEF4444) else if (livePreview.isNotEmpty()) p.textMain else p.textSub,
                                textAlign = TextAlign.Center,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // 下半部分：占满可调高度的巨型「按住说话」语音区（圆圈 / 方块 / 列表底栏）
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                if (!VoiceAsrEngine.hasAudioPermission(context)) {
                                    if (activity != null) {
                                        ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.RECORD_AUDIO), 1001)
                                    }
                                    statusText = "请在弹窗允许麦克风权限后再按住说话"
                                    return@awaitEachGesture
                                }

                                val startY = down.position.y
                                isPressing = true
                                isCancelling = false
                                pressStartMs = System.currentTimeMillis()
                                livePreview = ""
                                statusText = "正在聆听 · 松手发送，上滑取消"
                                triggerPadVibration(context, curVibeEnabled, curVibeLevel)

                                VoiceAsrEngine.startListening(
                                    context = context,
                                    config = curConfig,
                                    onPartial = { part -> livePreview = part },
                                    onAmplitude = { amp -> amplitude = amp },
                                    onResult = { txt -> sendRecognizedText(txt) },
                                    onError = { err -> statusText = "⚠ $err" }
                                )

                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val active = ev.changes.filter { it.pressed }
                                    if (active.isEmpty()) break
                                    val curY = active[0].position.y
                                    isCancelling = (startY - curY) > 130f
                                    active.forEach { it.consume() }
                                }

                                val cancelled = isCancelling
                                isPressing = false
                                isCancelling = false
                                amplitude = 0f
                                triggerPadVibration(context, curVibeEnabled, curVibeLevel)

                                if (cancelled) {
                                    statusText = "已取消发送"
                                }
                                VoiceAsrEngine.stopAndTranscribe(
                                    context = context,
                                    config = curConfig,
                                    cancel = cancelled,
                                    onStatus = { st -> statusText = st },
                                    onResult = { txt -> sendRecognizedText(txt) },
                                    onError = { err -> statusText = "⚠ $err" }
                                )
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val activeAccent = when {
                        isCancelling -> Color(0xFFEF4444)
                        isPressing -> p.green
                        else -> p.cyan
                    }
                    val pulseExtra = if (isPressing) (amplitude * 16f).dp else 0.dp

                    if (styleMode == "CIRCLE") {
                        val baseDia = min(maxWidth.value, maxHeight.value).dp - 12.dp
                        val ringDia = (baseDia + pulseExtra).coerceAtMost(min(maxWidth.value, maxHeight.value).dp)
                        Box(
                            modifier = Modifier
                                .size(ringDia)
                                .clip(CircleShape)
                                .background(activeAccent.copy(alpha = if (isPressing) 0.28f else 0.14f))
                                .border(if (isPressing) 3.dp else 2.dp, activeAccent, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = if (isCancelling) "✕" else "🎙",
                                    fontSize = 40.sp,
                                    color = activeAccent
                                )
                                Text(
                                    text = when {
                                        isCancelling -> "松手取消"
                                        isPressing -> "正在说话 ${elapsedSec}s"
                                        else -> "按住说话"
                                    },
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = if (isPressing) "松手直发电脑 · 上滑取消" else "松手即发电脑",
                                    fontSize = 12.sp,
                                    color = p.textSub
                                )
                            }
                        }
                    } else {
                        // SQUARE 方块模式 或 LIST 模式的底部巨型大按钮
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(22.dp))
                                .background(activeAccent.copy(alpha = if (isPressing) 0.28f else 0.14f))
                                .border(if (isPressing) 3.dp else 2.dp, activeAccent, RoundedCornerShape(22.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = if (isCancelling) "✕" else "🎙",
                                    fontSize = 36.sp,
                                    color = activeAccent
                                )
                                Text(
                                    text = when {
                                        isCancelling -> "松手取消"
                                        isPressing -> "正在说话 ${elapsedSec}s"
                                        else -> "按住说话（松手直发电脑）"
                                    },
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = "上滑取消 · 右上角可随时调高度或切回正常界面",
                                    fontSize = 11.sp,
                                    color = p.textSub
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 语音 API 与高度/样式设置弹窗
    if (showVoiceSettings) {
        AlertDialog(
            onDismissRequest = { showVoiceSettings = false },
            containerColor = p.card,
            title = { Text("免费语音 API 与高度设置", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.textMain) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("语音区高度占比：${(heightPct * 100).roundToInt()}%", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                    Slider(
                        value = heightPct,
                        onValueChange = { v -> saveHeight((v * 20f).roundToInt() / 20f) },
                        valueRange = 0.35f..0.85f,
                        colors = SliderDefaults.colors(thumbColor = p.cyan, activeTrackColor = p.cyan)
                    )

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("识别完成后自动发回车", fontSize = 13.sp, color = p.textMain)
                        Switch(
                            checked = autoEnter,
                            onCheckedChange = { on ->
                                autoEnter = on
                                prefs.edit().putBoolean("voice_auto_enter", on).apply()
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.cyan)
                        )
                    }

                    Text("语音识别引擎（均支持免费）", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("SYSTEM" to "系统免Key语音", "CLOUD" to "免费云端API").forEach { (eng, lbl) ->
                            val sel = engine == eng
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.green.copy(alpha = 0.22f) else p.cardInner)
                                    .border(1.dp, if (sel) p.green else p.border, RoundedCornerShape(8.dp))
                                    .clickable {
                                        engine = eng
                                        prefs.edit().putString("voice_engine", eng).apply()
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(lbl, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) p.green else p.textMain)
                            }
                        }
                    }

                    if (engine == "CLOUD") {
                        Text("一键填入免费高准预设（支持中文标点与方言）", fontSize = 11.sp, color = p.textSub)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(p.cardInner)
                                    .border(1.dp, p.cyan.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                    .clickable {
                                        apiUrl = "https://api.siliconflow.cn/v1/audio/transcriptions"
                                        apiModel = "FunAudioLLM/SenseVoiceSmall"
                                        prefs.edit().putString("voice_api_url", apiUrl).putString("voice_api_model", apiModel).apply()
                                    }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) { Text("SenseVoice标点", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = p.cyan, maxLines = 1) }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(p.cardInner)
                                    .border(1.dp, p.green.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                    .clickable {
                                        apiUrl = "https://api.siliconflow.cn/v1/audio/transcriptions"
                                        apiModel = "TeleAI/TeleSpeechASR"
                                        prefs.edit().putString("voice_api_url", apiUrl).putString("voice_api_model", apiModel).apply()
                                    }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) { Text("TeleSpeech方言", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = p.green, maxLines = 1) }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(p.cardInner)
                                    .border(1.dp, p.amber.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                    .clickable {
                                        apiUrl = "https://api.groq.com/openai/v1/audio/transcriptions"
                                        apiModel = "whisper-large-v3-turbo"
                                        prefs.edit().putString("voice_api_url", apiUrl).putString("voice_api_model", apiModel).apply()
                                    }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) { Text("Groq Whisper", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = p.amber, maxLines = 1) }
                        }

                        OutlinedTextField(
                            value = apiKey,
                            onValueChange = { v ->
                                apiKey = v
                                prefs.edit().putString("voice_api_key", v).apply()
                            },
                            label = { Text("免费 API Key", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = apiUrl,
                            onValueChange = { v ->
                                apiUrl = v
                                prefs.edit().putString("voice_api_url", v).apply()
                            },
                            label = { Text("接口地址", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = apiModel,
                            onValueChange = { v ->
                                apiModel = v
                                prefs.edit().putString("voice_api_model", v).apply()
                            },
                            label = { Text("模型名", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            text = "系统免 Key 模式直接调用手机本地/系统语音服务，零配置免费使用；如果当前 ROM 精简掉了系统语音服务，切到右侧「免费云端 API」填入免费 Key 即可极速识别。",
                            fontSize = 11.sp,
                            color = p.textSub
                        )
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(p.cardInner)
                                .border(1.dp, p.green.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                .clickable { showVoiceSettings = false; onSwitchToNormal() }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) { Text("切回正常滑板", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.green) }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(p.cardInner)
                                .border(1.dp, p.cyan.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                .clickable { showVoiceSettings = false; onSwitchToSunflower() }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) { Text("切向日葵控屏", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showVoiceSettings = false }) {
                    Text("完成", color = p.cyan, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}
