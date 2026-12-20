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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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

private fun computeVoiceStreamDiff(oldStr: String, newStr: String): Pair<Int, String> {
    var i = 0
    val minLen = minOf(oldStr.length, newStr.length)
    while (i < minLen && oldStr[i] == newStr[i]) i++
    if (i > 0 && i < oldStr.length && Character.isLowSurrogate(oldStr[i])) i--
    val delCount = Character.codePointCount(oldStr, i, oldStr.length)
    return delCount to newStr.substring(i)
}

@Composable
internal fun VoiceDockPanel(
    p: RemotePalette,
    isConnected: Boolean,
    vibrateEnabled: Boolean,
    vibrateLevel: Int,
    heightPct: Float,
    onChangeHeightPct: (Float) -> Unit,
    onOpenImeFallback: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val prefs = remember { context.getSharedPreferences("remote_voice_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    var styleMode by remember { mutableStateOf(prefs.getString("voice_style_mode", "CIRCLE") ?: "CIRCLE") }
    var tapToggleMode by remember { mutableStateOf(prefs.getBoolean("voice_tap_toggle", true)) }
    var autoEnter by remember { mutableStateOf(prefs.getBoolean("voice_auto_enter", false)) }

    // 免费语音 API 配置（支持 CLOUD 免费硅基流动 SenseVoiceSmall / TeleSpeechASR / Groq Whisper，及 SYSTEM 系统免Key）
    var engine by remember { mutableStateOf(prefs.getString("voice_engine", "CLOUD") ?: "CLOUD") }
    var apiUrl by remember { mutableStateOf(prefs.getString("voice_api_url", "https://api.siliconflow.cn/v1/audio/transcriptions") ?: "https://api.siliconflow.cn/v1/audio/transcriptions") }
    var apiKey by remember { mutableStateOf(prefs.getString("voice_api_key", "") ?: "") }
    var apiModel by remember { mutableStateOf(prefs.getString("voice_api_model", "FunAudioLLM/SenseVoiceSmall") ?: "FunAudioLLM/SenseVoiceSmall") }

    var showVoiceSettings by remember { mutableStateOf(false) }

    var isListening by remember { mutableStateOf(false) }
    var isCancelling by remember { mutableStateOf(false) }
    var amplitude by remember { mutableFloatStateOf(0f) }
    var statusText by remember {
        mutableStateOf(
            if (engine == "CLOUD" && apiKey.isBlank()) {
                "点右上「⚙ 语音」填免费硅基流动Key，或点下方「⌨ 百度语音」直输"
            } else {
                "点一下开始持续听写，边说边实时发到电脑"
            }
        )
    }
    var livePreview by remember { mutableStateOf("") }
    var lastStreamedPartial by remember { mutableStateOf("") }
    var startMs by remember { mutableLongStateOf(0L) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var historyList by remember { mutableStateOf<List<String>>(emptyList()) }

    val curConfig by rememberUpdatedState(VoiceApiConfig(engine, apiUrl, apiKey, apiModel))
    val curTapToggle by rememberUpdatedState(tapToggleMode)
    val curAutoEnter by rememberUpdatedState(autoEnter)
    val curVibeEnabled by rememberUpdatedState(vibrateEnabled)
    val curVibeLevel by rememberUpdatedState(vibrateLevel)
    val curIsConnected by rememberUpdatedState(isConnected)

    val cloudSyncTick = CloudSyncManager.syncVersionTick.intValue
    LaunchedEffect(cloudSyncTick) {
        if (cloudSyncTick <= 0) return@LaunchedEffect
        styleMode = prefs.getString("voice_style_mode", "CIRCLE") ?: "CIRCLE"
        tapToggleMode = prefs.getBoolean("voice_tap_toggle", true)
        autoEnter = prefs.getBoolean("voice_auto_enter", false)
        engine = prefs.getString("voice_engine", "CLOUD") ?: "CLOUD"
        apiUrl = prefs.getString("voice_api_url", "https://api.siliconflow.cn/v1/audio/transcriptions") ?: "https://api.siliconflow.cn/v1/audio/transcriptions"
        apiModel = prefs.getString("voice_api_model", "FunAudioLLM/SenseVoiceSmall") ?: "FunAudioLLM/SenseVoiceSmall"
    }

    DisposableEffect(Unit) {
        onDispose { VoiceAsrEngine.release() }
    }

    LaunchedEffect(isListening) {
        if (!isListening) {
            elapsedSec = 0f
            return@LaunchedEffect
        }
        while (isListening) {
            elapsedSec = ((System.currentTimeMillis() - startMs) / 100L) / 10f
            delay(100L)
        }
    }

    // 系统语音实时增量流式发送到电脑（边说边上屏）
    fun streamPartialToPc(partial: String) {
        val clean = partial.trim()
        if (clean.isEmpty()) return
        livePreview = clean
        val (delCount, insText) = computeVoiceStreamDiff(lastStreamedPartial, clean)
        if (delCount > 0 || insText.isNotEmpty()) {
            RemoteControlServer.sendDiff(delCount, insText)
            lastStreamedPartial = clean
        }
        statusText = if (curIsConnected) "🔴 实时上屏中..." else "⚠ 已识别（未连电脑）"
    }

    // 一句完成（云端 VAD 断句或系统语音整句定稿）
    fun commitSentenceToPc(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (curConfig.engine == "SYSTEM" && lastStreamedPartial.isNotEmpty()) {
            val (delCount, insText) = computeVoiceStreamDiff(lastStreamedPartial, clean)
            if (delCount > 0 || insText.isNotEmpty()) {
                RemoteControlServer.sendDiff(delCount, insText)
            }
            lastStreamedPartial = ""
        } else {
            RemoteControlServer.sendDiff(0, clean)
        }
        if (curAutoEnter) {
            scope.launch {
                delay(40L)
                RemoteControlServer.sendKey("ENTER")
            }
        }
        historyList = (listOf(clean) + historyList).distinct().take(12)
        livePreview = clean
        statusText = if (curIsConnected) "✅ 已发电脑（继续说即可）" else "⚠ 已识别（未连电脑）"
    }

    fun toggleContinuousListen() {
        if (isListening) {
            isListening = false
            amplitude = 0f
            lastStreamedPartial = ""
            triggerPadVibration(context, curVibeEnabled, curVibeLevel)
            VoiceAsrEngine.stopContinuous(
                context = context,
                config = curConfig,
                onStatus = { st -> statusText = st },
                onCommitText = { txt -> commitSentenceToPc(txt) },
                onError = { err, _ -> statusText = "⚠ $err" }
            )
            return
        }

        if (!VoiceAsrEngine.hasAudioPermission(context)) {
            if (activity != null) {
                ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.RECORD_AUDIO), 1001)
            }
            statusText = "请先在弹窗允许麦克风权限后再点一次"
            return
        }
        if (curConfig.engine == "CLOUD" && curConfig.apiKey.isBlank()) {
            showVoiceSettings = true
            statusText = "请先填入免费硅基流动 Key（或切系统语音）"
            return
        }

        isListening = true
        isCancelling = false
        startMs = System.currentTimeMillis()
        lastStreamedPartial = ""
        livePreview = ""
        triggerPadVibration(context, curVibeEnabled, curVibeLevel)
        VoiceAsrEngine.startContinuous(
            context = context,
            config = curConfig,
            onPartial = { part -> streamPartialToPc(part) },
            onAmplitude = { amp -> amplitude = amp },
            onStatus = { st -> statusText = st },
            onCommitText = { txt -> commitSentenceToPc(txt) },
            onError = { err, fatal ->
                statusText = "⚠ $err"
                if (fatal) {
                    isListening = false
                    amplitude = 0f
                    lastStreamedPartial = ""
                }
            }
        )
    }

    fun saveStyle(next: String) {
        styleMode = next
        prefs.edit().putString("voice_style_mode", next).apply()
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(p.card)
            .border(1.2.dp, if (isListening) p.green else p.border, RoundedCornerShape(18.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 顶部紧凑控制条：圆圈 / 方块 / 列表 + 高度－＋ + 语音设置
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("CIRCLE" to "●圆", "SQUARE" to "■方", "LIST" to "☰列").forEach { (m, lbl) ->
                val sel = styleMode == m
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (sel) p.cyan.copy(alpha = 0.22f) else p.cardInner)
                        .border(1.dp, if (sel) p.cyan else p.border, RoundedCornerShape(7.dp))
                        .clickable { saveStyle(m) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(lbl, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.cyan else p.textMain)
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(p.cardInner)
                    .border(1.dp, p.border, RoundedCornerShape(7.dp))
                    .clickable { onChangeHeightPct(heightPct - 0.06f) }
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            ) { Text("－", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.textMain) }

            Text("${(heightPct * 100).roundToInt()}%", fontSize = 10.sp, color = p.textSub)

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(p.cardInner)
                    .border(1.dp, p.border, RoundedCornerShape(7.dp))
                    .clickable { onChangeHeightPct(heightPct + 0.06f) }
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            ) { Text("＋", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.textMain) }

            Box(modifier = Modifier.weight(1f))

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(p.cardInner)
                    .border(1.dp, p.border, RoundedCornerShape(7.dp))
                    .clickable { onOpenImeFallback() }
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            ) { Text("⌨输入法", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = p.textMain) }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(p.amber.copy(alpha = 0.16f))
                    .border(1.dp, p.amber.copy(alpha = 0.8f), RoundedCornerShape(7.dp))
                    .clickable { showVoiceSettings = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) { Text("⚙ 语音", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.amber) }
        }

        // 实时识别文本与状态条（列表模式显示历史记录+快捷重发；圆/方模式显示当前实时文本）
        if (styleMode == "LIST") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.42f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.cardInner)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (historyList.isEmpty()) {
                        Text(
                            text = livePreview.ifEmpty { statusText },
                            fontSize = 11.sp,
                            color = if (statusText.startsWith("⚠")) p.amber else p.textSub,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        historyList.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(p.card)
                                    .clickable {
                                        RemoteControlServer.sendDiff(0, item)
                                        statusText = "✅ 已重发：$item"
                                    }
                                    .padding(horizontal = 7.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(item, fontSize = 11.sp, color = p.textMain, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text("重发", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("ENTER" to "回车", "BACKSPACE" to "退格", "SELECT_ALL" to "全选", "PASTE" to "粘贴").forEach { (code, lbl) ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(p.card)
                                .border(1.dp, p.border, RoundedCornerShape(6.dp))
                                .clickable { RemoteControlServer.sendKey(code) }
                                .padding(vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) { Text(lbl, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = p.textMain) }
                    }
                }
            }
        } else {
            Text(
                text = if (livePreview.isNotEmpty()) "「$livePreview」 · $statusText" else statusText,
                fontSize = 11.sp,
                fontWeight = if (livePreview.isNotEmpty() || isListening) FontWeight.SemiBold else FontWeight.Normal,
                color = when {
                    isCancelling -> Color(0xFFEF4444)
                    statusText.startsWith("⚠") -> p.amber
                    isListening -> p.green
                    else -> p.textSub
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // 核心大语音交互区：默认「点一下开始持续听写 → 实时不断上屏电脑 → 再点一下停止」，也可在设置切回「按住说话」
        val touchModifier = if (tapToggleMode) {
            Modifier.clickable { toggleContinuousListen() }
        } else {
            Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    if (!VoiceAsrEngine.hasAudioPermission(context)) {
                        if (activity != null) {
                            ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.RECORD_AUDIO), 1001)
                        }
                        statusText = "请先允许麦克风权限"
                        return@awaitEachGesture
                    }
                    if (curConfig.engine == "CLOUD" && curConfig.apiKey.isBlank()) {
                        showVoiceSettings = true
                        statusText = "请先填入免费语音 API Key"
                        return@awaitEachGesture
                    }
                    val startY = down.position.y
                    isListening = true
                    isCancelling = false
                    startMs = System.currentTimeMillis()
                    lastStreamedPartial = ""
                    livePreview = ""
                    statusText = "正在说话 · 松手直发电脑，上滑取消"
                    triggerPadVibration(context, curVibeEnabled, curVibeLevel)
                    VoiceAsrEngine.startHold(
                        context = context,
                        config = curConfig,
                        onPartial = { part -> streamPartialToPc(part) },
                        onAmplitude = { amp -> amplitude = amp },
                        onCommitText = { txt -> commitSentenceToPc(txt) },
                        onError = { err, _ -> statusText = "⚠ $err" }
                    )
                    while (true) {
                        val ev = awaitPointerEvent()
                        val active = ev.changes.filter { it.pressed }
                        if (active.isEmpty()) break
                        isCancelling = (startY - active[0].position.y) > 120f
                        active.forEach { it.consume() }
                    }
                    val cancelled = isCancelling
                    isListening = false
                    isCancelling = false
                    amplitude = 0f
                    triggerPadVibration(context, curVibeEnabled, curVibeLevel)
                    VoiceAsrEngine.stopHold(
                        context = context,
                        config = curConfig,
                        cancel = cancelled,
                        onStatus = { st -> statusText = st },
                        onCommitText = { txt -> commitSentenceToPc(txt) },
                        onError = { err, _ -> statusText = "⚠ $err" }
                    )
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(if (styleMode == "LIST") 0.58f else 1f)
                .then(touchModifier),
            contentAlignment = Alignment.Center
        ) {
            val activeAccent = when {
                isCancelling -> Color(0xFFEF4444)
                isListening -> p.green
                else -> p.cyan
            }
            val pulseExtra = if (isListening) (amplitude * 14f).dp else 0.dp
            val titleLabel = when {
                isCancelling -> "松手取消"
                isListening && tapToggleMode -> "正在实时听写 ${elapsedSec}s"
                isListening -> "正在说话 ${elapsedSec}s"
                tapToggleMode -> "点一下开始持续说"
                else -> "按住说话"
            }
            val subLabel = when {
                isListening && tapToggleMode -> "边说边直发电脑 · 再点一下停止"
                isListening -> "松手直发电脑 · 上滑取消"
                tapToggleMode -> if (engine == "CLOUD") "智能断句 · 自动带逗号句号发电脑" else "系统实时流式直输电脑"
                else -> "松手即发电脑"
            }

            if (styleMode == "CIRCLE") {
                val baseDia = (min(maxWidth.value, maxHeight.value) - 10f).coerceAtLeast(72f).dp
                val ringDia = (baseDia + pulseExtra).coerceAtMost(min(maxWidth.value, maxHeight.value).dp)
                Box(
                    modifier = Modifier
                        .size(ringDia)
                        .clip(CircleShape)
                        .background(activeAccent.copy(alpha = if (isListening) 0.28f else 0.14f))
                        .border(if (isListening) 3.dp else 2.dp, activeAccent, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        Text(if (isCancelling) "✕" else if (isListening) "⏹" else "🎙", fontSize = 30.sp, color = activeAccent)
                        Text(titleLabel, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
                        Text(subLabel, fontSize = 10.sp, color = p.textSub, textAlign = TextAlign.Center, maxLines = 2)
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(16.dp))
                        .background(activeAccent.copy(alpha = if (isListening) 0.28f else 0.14f))
                        .border(if (isListening) 3.dp else 2.dp, activeAccent, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 10.dp)
                    ) {
                        Text(if (isCancelling) "✕" else if (isListening) "⏹" else "🎙", fontSize = 28.sp, color = activeAccent)
                        Text(titleLabel, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
                        Text(subLabel, fontSize = 11.sp, color = p.textSub, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }

    // ⚙ 语音设置弹窗
    if (showVoiceSettings) {
        var tmpEngine by remember(showVoiceSettings) { mutableStateOf(engine) }
        var tmpUrl by remember(showVoiceSettings) { mutableStateOf(apiUrl) }
        var tmpKey by remember(showVoiceSettings) { mutableStateOf(apiKey) }
        var tmpModel by remember(showVoiceSettings) { mutableStateOf(apiModel) }

        AlertDialog(
            onDismissRequest = { showVoiceSettings = false },
            containerColor = p.card,
            titleContentColor = p.textMain,
            textContentColor = p.textSub,
            title = { Text("语音识别与操作设置", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.textMain) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("点一下持续实时听写", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                            Text("开：点一下一直听写发电脑；关：按住说话", fontSize = 10.sp, color = p.textSub)
                        }
                        Switch(
                            checked = tapToggleMode,
                            onCheckedChange = {
                                tapToggleMode = it
                                prefs.edit().putBoolean("voice_tap_toggle", it).apply()
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = p.cyan, checkedTrackColor = p.cyan.copy(alpha = 0.35f))
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("每句识别完自动回车", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                            Text("发微信/聊天时开启，停顿自动发出", fontSize = 10.sp, color = p.textSub)
                        }
                        Switch(
                            checked = autoEnter,
                            onCheckedChange = {
                                autoEnter = it
                                prefs.edit().putBoolean("voice_auto_enter", it).apply()
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = p.green, checkedTrackColor = p.green.copy(alpha = 0.35f))
                        )
                    }

                    Text("下方语音区高度：${(heightPct * 100).roundToInt()}%", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                    Slider(
                        value = heightPct,
                        onValueChange = { onChangeHeightPct(it) },
                        valueRange = 0.28f..0.72f,
                        colors = SliderDefaults.colors(thumbColor = p.cyan, activeTrackColor = p.cyan)
                    )

                    Text("识别引擎（推荐云端免费 API：标点最准+支持方言）", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("CLOUD" to "☁ 云端免费API(推荐)", "SYSTEM" to "🎙 系统语音").forEach { (eng, lbl) ->
                            val sel = tmpEngine == eng
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.cyan.copy(alpha = 0.22f) else p.cardInner)
                                    .border(1.dp, if (sel) p.cyan else p.border, RoundedCornerShape(8.dp))
                                    .clickable { tmpEngine = eng }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(lbl, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.cyan else p.textMain)
                            }
                        }
                    }

                    if (tmpEngine == "CLOUD") {
                        Text("一键选免费高精度模型（自动加逗号句号）：", fontSize = 11.sp, color = p.textSub)
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(
                                Triple("硅基流动 SenseVoiceSmall（免费·国内直连·标点极准）", "https://api.siliconflow.cn/v1/audio/transcriptions", "FunAudioLLM/SenseVoiceSmall"),
                                Triple("硅基流动 TeleSpeechASR（免费·30+中国方言专精）", "https://api.siliconflow.cn/v1/audio/transcriptions", "TeleAI/TeleSpeechASR"),
                                Triple("Groq Whisper-v3-Turbo（免费·高速多方言）", "https://api.groq.com/openai/v1/audio/transcriptions", "whisper-large-v3-turbo")
                            ).forEach { (title, url, mdl) ->
                                val picked = tmpModel == mdl
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(if (picked) p.green.copy(alpha = 0.18f) else p.cardInner)
                                        .border(1.dp, if (picked) p.green else p.border, RoundedCornerShape(7.dp))
                                        .clickable { tmpUrl = url; tmpModel = mdl }
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Text(title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (picked) p.green else p.textMain)
                                }
                            }
                        }
                        OutlinedTextField(
                            value = tmpKey,
                            onValueChange = { tmpKey = it },
                            label = { Text("免费 API Key（硅基流动 cloud.siliconflow.cn 免费领）", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = tmpUrl,
                            onValueChange = { tmpUrl = it },
                            label = { Text("API 地址", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = tmpModel,
                            onValueChange = { tmpModel = it },
                            label = { Text("模型名称", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            "提示：国产手机（华为/小米等）若未安装系统语音服务会导致无法识别，建议切回「云端免费API」，或在下方直接点「⌨输入法」用百度语音。",
                            fontSize = 11.sp,
                            color = p.amber
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    engine = tmpEngine
                    apiUrl = tmpUrl.trim()
                    apiKey = tmpKey.trim()
                    apiModel = tmpModel.trim()
                    prefs.edit()
                        .putString("voice_engine", engine)
                        .putString("voice_api_url", apiUrl)
                        .putString("voice_api_key", apiKey)
                        .putString("voice_api_model", apiModel)
                        .apply()
                    statusText = if (engine == "CLOUD" && apiKey.isBlank()) {
                        "请填入免费 API Key，或点「⌨输入法」用百度语音"
                    } else {
                        "已保存 · 点一下开始持续听写"
                    }
                    showVoiceSettings = false
                }) { Text("保存", color = p.cyan, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showVoiceSettings = false }) { Text("取消", color = p.textSub) }
            }
        )
    }
}
