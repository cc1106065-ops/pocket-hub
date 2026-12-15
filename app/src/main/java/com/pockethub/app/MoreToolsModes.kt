package com.pockethub.app

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.os.Vibrator
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

// ============================================================================
// 模式九：桌面补光灯 & 闪光灯手电筒
// ============================================================================
@Composable
internal fun DeskLampScreen(p: HubPalette, onBack: () -> Unit) {
    val context = LocalContext.current
    val act = context as? Activity
    var fullScreen by remember { mutableStateOf(false) }
    var lampColor by remember { mutableStateOf(Color(0xFFFFFFFF)) }
    var brightness by remember { mutableFloatStateOf(0.9f) }
    var torchOn by remember { mutableStateOf(false) }

    fun setTorch(on: Boolean) {
        runCatching {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull() ?: return
            cm.setTorchMode(id, on)
            torchOn = on
        }.onFailure {
            Toast.makeText(context, "无法控制闪光灯：${it.message}", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(brightness) {
        runCatching {
            val lp = act?.window?.attributes ?: return@LaunchedEffect
            lp.screenBrightness = brightness.coerceIn(0.05f, 1.0f)
            act.window.attributes = lp
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (torchOn) setTorch(false)
            runCatching {
                val lp = act?.window?.attributes ?: return@onDispose
                lp.screenBrightness = -1f
                act.window.attributes = lp
            }
        }
    }

    if (fullScreen) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(lampColor)
                .clickable { fullScreen = false },
            contentAlignment = Alignment.BottomCenter
        ) {
            Text(
                text = "轻点屏幕任意处退出全屏补光",
                fontSize = 12.sp,
                color = if (lampColor == Color(0xFFFFFFFF) || lampColor == Color(0xFFFFF4D2)) Color.Gray else Color.White,
                modifier = Modifier.padding(bottom = 24.dp)
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 返回", color = p.amber) }
            Text("模式九 · 补光灯 & 手电", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            Spacer(Modifier.padding(horizontal = 14.dp))
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(lampColor)
                .border(1.5.dp, p.border, RoundedCornerShape(18.dp))
                .clickable { fullScreen = true },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "点此全屏当桌面补光灯",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = if (lampColor == Color(0xFFDC2626)) Color.White else Color(0xFF1E293B)
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                Color(0xFFFFFFFF) to "纯白",
                Color(0xFFFFF4D2) to "暖黄",
                Color(0xFFFFB74D) to "夜灯",
                Color(0xFFE0F2FE) to "冷白",
                Color(0xFFDC2626) to "红光"
            ).forEach { (c, name) ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c)
                        .border(if (lampColor == c) 2.dp else 1.dp, if (lampColor == c) p.cyan else p.border, RoundedCornerShape(10.dp))
                        .clickable { lampColor = c }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(name, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (c == Color(0xFFDC2626)) Color.White else Color.Black)
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(p.card)
                .border(1.dp, p.border, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("屏幕亮度：${(brightness * 100).toInt()}%", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
            Slider(value = brightness, onValueChange = { brightness = it }, valueRange = 0.05f..1.0f)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("后置闪光灯手电筒", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                Switch(checked = torchOn, onCheckedChange = { setTorch(it) })
            }
        }
    }
}

// ============================================================================
// 模式十：桌面手持弹幕 / 提醒牌
// ============================================================================
@Composable
internal fun LedBannerScreen(p: HubPalette, onBack: () -> Unit) {
    var text by remember { mutableStateOf("专注学习中 · 勿扰") }
    var blink by remember { mutableStateOf(false) }
    var blinkVisible by remember { mutableStateOf(true) }
    var textSizeSp by remember { mutableIntStateOf(52) }
    var textColor by remember { mutableStateOf(Color(0xFF38BDF8)) }
    var fullScreen by remember { mutableStateOf(false) }

    LaunchedEffect(blink) {
        if (!blink) {
            blinkVisible = true
            return@LaunchedEffect
        }
        while (isActive) {
            blinkVisible = !blinkVisible
            delay(550L)
        }
    }

    if (fullScreen) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable { fullScreen = false }
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            if (blinkVisible) {
                Text(
                    text = text.ifBlank { "极客中枢" },
                    fontSize = textSizeSp.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = textColor,
                    textAlign = TextAlign.Center,
                    lineHeight = (textSizeSp * 1.25f).sp
                )
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 返回", color = p.cyan) }
            Text("模式十 · 桌面提醒牌", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            Spacer(Modifier.padding(horizontal = 14.dp))
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.Black)
                .clickable { fullScreen = true }
                .padding(14.dp),
            contentAlignment = Alignment.Center
        ) {
            if (blinkVisible) {
                Text(
                    text = text.ifBlank { "输入内容" },
                    fontSize = 30.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = textColor,
                    textAlign = TextAlign.Center
                )
            }
        }

        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("显示内容（可放桌面当状态牌/WiFi牌）") },
            modifier = Modifier.fillMaxWidth(),
            maxLines = 3
        )

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("专注中勿扰", "正在充电勿拔", "开会中", "出门拿快递").forEach { preset ->
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    onClick = { text = preset }
                ) { Text(preset, fontSize = 10.sp, maxLines = 1) }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(Color(0xFF38BDF8) to "蓝", Color(0xFF34D399) to "绿", Color(0xFFFBBF24) to "黄", Color(0xFFF87171) to "红", Color.White to "白").forEach { (c, n) ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(c)
                        .clickable { textColor = c }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) { Text(n, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.Black) }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("闪烁醒目提醒", fontSize = 13.sp, color = p.textMain)
            Switch(checked = blink, onCheckedChange = { blink = it })
        }

        Button(
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = p.cyan),
            onClick = { fullScreen = true }
        ) { Text("全屏展示（点屏幕退出）", color = p.onAccent, fontWeight = FontWeight.Bold) }
    }
}

// ============================================================================
// 模式十一：极速便签 / 离线草稿本
// ============================================================================
@Composable
internal fun QuickMemoScreen(p: HubPalette, onBack: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var memos by remember { mutableStateOf(HubStore.loadMemos(context)) }
    var draft by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 返回", color = p.amber) }
            Text("模式十一 · 极速便签 (${memos.size})", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            Spacer(Modifier.padding(horizontal = 14.dp))
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("随手记灵感、密码提示、待办...", fontSize = 12.sp) },
                modifier = Modifier.weight(1f),
                maxLines = 3
            )
            Button(
                enabled = draft.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = p.amber),
                onClick = {
                    val next = listOf(QuickMemo(content = draft.trim())) + memos
                    HubStore.saveMemos(context, next)
                    memos = next
                    draft = ""
                }
            ) { Text("记下", color = p.onAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(memos, key = { it.id }) { m ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.card)
                        .border(1.dp, p.border, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(m.content, fontSize = 14.sp, color = p.textMain, lineHeight = 20.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(HubStore.formatTime(m.updatedAt), fontSize = 11.sp, color = p.textSub)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(m.content))
                                HubStore.addClip(context, m.content, "便签")
                                Toast.makeText(context, "已复制并同步到跨设备剪贴板", Toast.LENGTH_SHORT).show()
                            }) { Text("同步剪贴板", color = p.cyan, fontSize = 11.sp) }
                            TextButton(onClick = {
                                val next = memos.filterNot { it.id == m.id }
                                HubStore.saveMemos(context, next)
                                memos = next
                            }) { Text("删除", color = p.red, fontSize = 11.sp) }
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// 模式十二：倒数日 & 习惯打卡
// ============================================================================
@Composable
internal fun CountdownHabitScreen(p: HubPalette, onBack: () -> Unit) {
    val context = LocalContext.current
    var itemsList by remember { mutableStateOf(HubStore.loadCountdowns(context)) }
    var showAdd by remember { mutableStateOf(false) }
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 返回", color = p.green) }
            Text("模式十二 · 倒数日 & 打卡", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            TextButton(onClick = { showAdd = true }) { Text("+ 添加", color = p.green, fontWeight = FontWeight.Bold) }
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(itemsList, key = { it.id }) { item ->
                val checkedToday = item.lastCheckDate == todayKey
                val daysLeft = runCatching {
                    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    val target = sdf.parse(item.targetDate)?.time ?: 0L
                    val today = sdf.parse(todayKey)?.time ?: 0L
                    ((target - today) / (24L * 3600L * 1000L)).toInt()
                }.getOrNull()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.card)
                        .border(1.dp, if (checkedToday) p.green else p.border, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(item.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                        val info = if (item.targetDate.isNotBlank() && daysLeft != null) {
                            if (daysLeft >= 0) "目标 ${item.targetDate} · 还剩 $daysLeft 天" else "已过去 ${-daysLeft} 天"
                        } else {
                            "累计打卡 ${item.streakDays} 天"
                        }
                        Text(info, fontSize = 12.sp, color = p.cyan)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            enabled = !checkedToday,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = p.green),
                            onClick = {
                                val next = itemsList.map {
                                    if (it.id == item.id) it.copy(streakDays = it.streakDays + 1, lastCheckDate = todayKey) else it
                                }
                                HubStore.saveCountdowns(context, next)
                                itemsList = next
                            }
                        ) { Text(if (checkedToday) "已打卡" else "打卡+1", fontSize = 11.sp, color = p.onAccent) }
                        TextButton(onClick = {
                            val next = itemsList.filterNot { it.id == item.id }
                            HubStore.saveCountdowns(context, next)
                            itemsList = next
                        }) { Text("删", color = p.red, fontSize = 11.sp) }
                    }
                }
            }
        }
    }

    if (showAdd) {
        var title by remember { mutableStateOf("") }
        var targetDate by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("新增倒数日 / 习惯") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("名称（如：背单词 / 考试）") }, singleLine = true)
                    OutlinedTextField(value = targetDate, onValueChange = { targetDate = it }, label = { Text("目标日期（选填，如 2026-12-31）") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (title.isNotBlank()) {
                        val next = itemsList + CountdownItem(title = title.trim(), targetDate = targetDate.trim())
                        HubStore.saveCountdowns(context, next)
                        itemsList = next
                        showAdd = false
                    }
                }) { Text("添加") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("取消") } }
        )
    }
}

// ============================================================================
// 模式十三：网络测速 & 连通诊断工具箱
// ============================================================================
@Composable
internal fun NetToolsScreen(p: HubPalette, lanIp: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var customHost by remember { mutableStateOf("api.deepseek.com") }
    var customPort by remember { mutableStateOf("443") }
    var testing by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    fun tcpPing(host: String, port: Int): String {
        val t0 = System.currentTimeMillis()
        return runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), 3500)
            }
            val ms = System.currentTimeMillis() - t0
            "✅ 通畅 ${ms}ms"
        }.getOrElse { "❌ 不通 (${it.javaClass.simpleName})" }
    }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 返回", color = p.cyan) }
            Text("模式十三 · 网络诊断", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            Spacer(Modifier.padding(horizontal = 14.dp))
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(p.card)
                .border(1.dp, p.border, RoundedCornerShape(12.dp))
                .padding(12.dp)
        ) {
            Text("本机局域网 IP：$lanIp", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.cyan)
        }

        Button(
            enabled = !testing,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = p.cyan),
            onClick = {
                testing = true
                scope.launch {
                    val targets = listOf(
                        "百度 (国内直连)" to ("www.baidu.com" to 443),
                        "DeepSeek API" to ("api.deepseek.com" to 443),
                        "GitHub 主站" to ("github.com" to 443),
                        "Google Gemini (代理)" to ("gemini.google.com" to 443),
                        "Cloudflare DNS" to ("1.1.1.1" to 443)
                    )
                    val out = withContext(Dispatchers.IO) {
                        targets.map { (name, hp) -> name to tcpPing(hp.first, hp.second) }
                    }
                    results = out
                    testing = false
                }
            }
        ) { Text(if (testing) "测速中..." else "⚡ 一键测试国内外与 AI 节点延迟", color = p.onAccent, fontWeight = FontWeight.Bold) }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = customHost, onValueChange = { customHost = it }, label = { Text("域名/IP") }, singleLine = true, modifier = Modifier.weight(1.4f))
            OutlinedTextField(value = customPort, onValueChange = { customPort = it }, label = { Text("端口") }, singleLine = true, modifier = Modifier.weight(0.6f))
            Button(
                enabled = !testing && customHost.isNotBlank(),
                onClick = {
                    testing = true
                    val h = customHost.trim()
                    val pt = customPort.toIntOrNull() ?: 443
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { tcpPing(h, pt) }
                        results = listOf("$h:$pt" to r) + results
                        testing = false
                    }
                }
            ) { Text("测", fontSize = 12.sp) }
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(results) { (name, status) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.card)
                        .border(1.dp, p.border, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(name, fontSize = 13.sp, color = p.textMain, fontWeight = FontWeight.Medium)
                    Text(status, fontSize = 13.sp, color = if (status.startsWith("✅")) p.green else p.red, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// ============================================================================
// 模式十四：电子木鱼 & 多功能计数器
// ============================================================================
@Composable
internal fun CounterWoodenFishScreen(p: HubPalette, onBack: () -> Unit) {
    val context = LocalContext.current
    var counters by remember { mutableStateOf(HubStore.loadCounters(context)) }
    var activeId by remember { mutableStateOf(counters.firstOrNull()?.id ?: "c1") }
    var soundOn by remember { mutableStateOf(true) }

    val active = counters.firstOrNull { it.id == activeId } ?: counters.first()

    @Suppress("DEPRECATION")
    fun playKnockSound() {
        if (!soundOn) return
        Thread {
            runCatching {
                val sr = 16000
                val n = 1600 // 0.1s crisp wooden knock
                val samples = ShortArray(n)
                for (i in 0 until n) {
                    val t = i.toDouble() / sr
                    val env = exp(-t * 36.0)
                    val tone = sin(2.0 * Math.PI * 420.0 * t) * 0.7 + sin(2.0 * Math.PI * 860.0 * t) * 0.3
                    samples[i] = (tone * env * 22000.0).toInt().coerceIn(-32000, 32000).toShort()
                }
                val track = AudioTrack(
                    AudioManager.STREAM_MUSIC, sr, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, n * 2, AudioTrack.MODE_STATIC
                )
                track.write(samples, 0, n)
                track.play()
                Thread.sleep(130L)
                track.stop()
                track.release()
            }
        }.start()
    }

    fun updateActive(delta: Int, reset: Boolean = false) {
        val next = counters.map {
            if (it.id == active.id) it.copy(count = if (reset) 0 else (it.count + delta).coerceAtLeast(0)) else it
        }
        HubStore.saveCounters(context, next)
        counters = next
    }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 返回", color = p.purple) }
            Text("模式十四 · 木鱼 & 计数", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("音效", fontSize = 11.sp, color = p.textSub)
                Switch(checked = soundOn, onCheckedChange = { soundOn = it })
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            counters.forEach { c ->
                val sel = c.id == active.id
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (sel) p.purple else p.card)
                        .border(1.dp, if (sel) p.purple else p.border, RoundedCornerShape(10.dp))
                        .clickable { activeId = c.id }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(c.name, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain)
                }
            }
        }

        // 超大点击区（碎屏闭眼点）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(22.dp))
                .background(p.card)
                .border(2.dp, p.purple.copy(alpha = 0.6f), RoundedCornerShape(22.dp))
                .clickable {
                    updateActive(1)
                    playKnockSound()
                    runCatching {
                        @Suppress("DEPRECATION")
                        val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                        @Suppress("DEPRECATION")
                        v?.vibrate(25L)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(active.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = p.textSub)
                Text("${active.count}", fontSize = 72.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace, color = p.purple)
                Text("轻敲任意区域 +1", fontSize = 13.sp, color = p.textSub)
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(modifier = Modifier.weight(1f), onClick = { updateActive(-1) }) { Text("-1", fontWeight = FontWeight.Bold) }
            OutlinedButton(modifier = Modifier.weight(1f), onClick = { updateActive(0, reset = true) }) { Text("归零", color = p.red) }
        }
    }
}

// ============================================================================
// 模式十五：环境分贝仪（实时噪音监测）
// ============================================================================
@Composable
internal fun DecibelMeterScreen(p: HubPalette, onBack: () -> Unit) {
    val context = LocalContext.current
    var hasPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    var running by remember { mutableStateOf(false) }
    var currentDb by remember { mutableIntStateOf(0) }
    var peakDb by remember { mutableIntStateOf(0) }
    var alertThreshold by remember { mutableIntStateOf(75) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPerm = granted
        if (granted) running = true else Toast.makeText(context, "需要麦克风权限测分贝", Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(running, hasPerm) {
        if (!running || !hasPerm) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val sr = 8000
            val bufSize = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(1024)
            val rec = runCatching {
                AudioRecord(MediaRecorder.AudioSource.MIC, sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize)
            }.getOrNull() ?: return@withContext
            val buf = ShortArray(bufSize / 2)
            runCatching { rec.startRecording() }
            try {
                while (isActive && running) {
                    val read = rec.read(buf, 0, buf.size)
                    if (read > 0) {
                        var sum = 0.0
                        for (i in 0 until read) {
                            val v = buf[i].toDouble()
                            sum += v * v
                        }
                        val rms = sqrt(sum / read).coerceAtLeast(1.0)
                        val db = (20.0 * log10(rms)).toInt().coerceIn(0, 120)
                        currentDb = db
                        if (db > peakDb) peakDb = db
                    }
                    delay(150L)
                }
            } finally {
                runCatching { rec.stop() }
                runCatching { rec.release() }
            }
        }
    }

    val levelDesc = when {
        currentDb < 35 -> "安静环境（图书馆级别）"
        currentDb < 55 -> "正常室内交谈"
        currentDb < 75 -> "较吵闹（街道/风扇）"
        else -> "⚠️ 高噪音警告！"
    }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { running = false; onBack() }) { Text("← 返回", color = p.green) }
            Text("模式十五 · 环境分贝仪", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            Switch(
                checked = running,
                onCheckedChange = { on ->
                    if (on) {
                        if (hasPerm) running = true else permLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    } else running = false
                }
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(p.card)
                .border(1.5.dp, if (currentDb >= alertThreshold) p.red else p.green, RoundedCornerShape(18.dp))
                .padding(vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("$currentDb dB", fontSize = 60.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace, color = if (currentDb >= alertThreshold) p.red else p.green)
            Text(levelDesc, fontSize = 14.sp, color = p.textSub)
            Text("本次峰值：$peakDb dB", fontSize = 13.sp, color = p.amber, fontWeight = FontWeight.SemiBold)
        }

        OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { peakDb = 0 }) {
            Text("清零峰值记录")
        }
    }
}

// ============================================================================
// 模式十六：大字计算器 & 实用电工/单位换算
// ============================================================================
@Composable
internal fun CalcConverterScreen(p: HubPalette, onBack: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) } // 0=计算器, 1=电工功率/电费, 2=常用换算
    var display by remember { mutableStateOf("0") }
    var firstNum by remember { mutableDoubleStateOf(0.0) }
    var pendingOp by remember { mutableStateOf("") }
    var clearNext by remember { mutableStateOf(false) }

    fun pressDigit(d: String) {
        if (clearNext || display == "0") {
            display = if (d == ".") "0." else d
            clearNext = false
        } else if (d != "." || !display.contains(".")) {
            display += d
        }
    }

    fun pressOp(op: String) {
        firstNum = display.toDoubleOrNull() ?: 0.0
        pendingOp = op
        clearNext = true
    }

    fun compute() {
        val second = display.toDoubleOrNull() ?: return
        val res = when (pendingOp) {
            "+" -> firstNum + second
            "-" -> firstNum - second
            "×" -> firstNum * second
            "÷" -> if (second != 0.0) firstNum / second else Double.NaN
            else -> second
        }
        display = if (res.isNaN()) "错误" else if (res % 1.0 == 0.0) res.toLong().toString() else String.format(Locale.US, "%.4f", res).trimEnd('0').trimEnd('.')
        pendingOp = ""
        clearNext = true
    }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 返回", color = p.cyan) }
            Text("模式十六 · 计算 & 换算", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            Spacer(Modifier.padding(horizontal = 10.dp))
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0 to "大字计算器", 1 to "电工功率/电费", 2 to "温度/存储").forEach { (idx, label) ->
                val sel = tab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (sel) p.cyan else p.card)
                        .border(1.dp, if (sel) p.cyan else p.border, RoundedCornerShape(8.dp))
                        .clickable { tab = idx }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) { Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) p.onAccent else p.textMain) }
            }
        }

        when (tab) {
            0 -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.card)
                        .border(1.dp, p.border, RoundedCornerShape(14.dp))
                        .padding(16.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Text(display, fontSize = 36.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = p.textMain, maxLines = 1)
                }
                val rows = listOf(
                    listOf("7", "8", "9", "÷"),
                    listOf("4", "5", "6", "×"),
                    listOf("1", "2", "3", "-"),
                    listOf("C", "0", ".", "+")
                )
                rows.forEach { r ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        r.forEach { key ->
                            val isOp = key in listOf("÷", "×", "-", "+", "C")
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(56.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isOp) p.cardInner else p.card)
                                    .border(1.dp, p.border, RoundedCornerShape(12.dp))
                                    .clickable {
                                        when (key) {
                                            "C" -> { display = "0"; firstNum = 0.0; pendingOp = "" }
                                            "÷", "×", "-", "+" -> pressOp(key)
                                            else -> pressDigit(key)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) { Text(key, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (isOp) p.cyan else p.textMain) }
                        }
                    }
                }
                Button(
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.cyan),
                    onClick = { compute() }
                ) { Text("=", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = p.onAccent) }
            }
            1 -> {
                var volt by remember { mutableStateOf("220") }
                var amp by remember { mutableStateOf("10") }
                var hours by remember { mutableStateOf("24") }
                var price by remember { mutableStateOf("0.6") }
                val v = volt.toDoubleOrNull() ?: 0.0
                val a = amp.toDoubleOrNull() ?: 0.0
                val h = hours.toDoubleOrNull() ?: 0.0
                val pr = price.toDoubleOrNull() ?: 0.0
                val watts = v * a
                val kwh = (watts * h) / 1000.0
                val cost = kwh * pr
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = volt, onValueChange = { volt = it }, label = { Text("电压 V") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = amp, onValueChange = { amp = it }, label = { Text("电流 A") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = hours, onValueChange = { hours = it }, label = { Text("时长 (小时)") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = price, onValueChange = { price = it }, label = { Text("电价 (元/度)") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.card).border(1.dp, p.border, RoundedCornerShape(14.dp)).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("实时功率：${String.format(Locale.US, "%.1f", watts)} W (${String.format(Locale.US, "%.2f", watts / 1000.0)} kW)", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                        Text("耗电量：${String.format(Locale.US, "%.2f", kwh)} 度 (kWh)", fontSize = 14.sp, color = p.textMain)
                        Text("预计电费：¥ ${String.format(Locale.US, "%.2f", cost)} 元", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.green)
                    }
                }
            }
            else -> {
                var cStr by remember { mutableStateOf("25") }
                var gbStr by remember { mutableStateOf("32") }
                val cVal = cStr.toDoubleOrNull() ?: 0.0
                val gbVal = gbStr.toDoubleOrNull() ?: 0.0
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = cStr, onValueChange = { cStr = it }, label = { Text("摄氏度 (°C)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("= ${String.format(Locale.US, "%.1f", cVal * 9.0 / 5.0 + 32.0)} °F（华氏度）", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.cyan)
                    OutlinedTextField(value = gbStr, onValueChange = { gbStr = it }, label = { Text("存储容量 (GB)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("= ${String.format(Locale.US, "%.0f", gbVal * 1024.0)} MB  |  标称实际可用约 ${String.format(Locale.US, "%.2f", gbVal * 0.9313)} GiB", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.green)
                }
            }
        }
    }
}

// ============================================================================
// 模式十七：离线二维码制作 & 随机强密码生成器
// ============================================================================
@Composable
internal fun QrPasswordToolScreen(p: HubPalette, onBack: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var qrInput by remember { mutableStateOf("https://github.com/cc1106065-ops/pocket-hub") }
    var pwdLen by remember { mutableIntStateOf(16) }
    var generatedPwd by remember { mutableStateOf("") }

    fun genPwd(len: Int): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#%&*"
        val rnd = SecureRandom()
        return (1..len).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
    }

    LaunchedEffect(Unit) { generatedPwd = genPwd(pwdLen) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 返回", color = p.purple) }
            Text("模式十七 · 二维码 & 密码", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            Spacer(Modifier.padding(horizontal = 10.dp))
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(p.card)
                .border(1.dp, p.border, RoundedCornerShape(14.dp))
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("离线二维码生成器（文字/网址秒变二维码）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.cyan)
            OutlinedTextField(
                value = qrInput,
                onValueChange = { qrInput = it },
                label = { Text("输入任意文字或网址") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 3
            )
            if (qrInput.isNotBlank()) {
                QrCodeCard(url = qrInput, size = 180.dp, borderColor = p.cyan.copy(alpha = 0.5f))
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(p.card)
                .border(1.dp, p.border, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("本地强密码生成器 ($pwdLen 位)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.purple)
            Text(generatedPwd, fontSize = 18.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = p.textMain)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = p.purple),
                    onClick = { generatedPwd = genPwd(pwdLen) }
                ) { Text("换一个", color = p.onAccent, fontWeight = FontWeight.Bold) }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        clipboard.setText(AnnotatedString(generatedPwd))
                        Toast.makeText(context, "已复制密码", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("复制密码", color = p.green) }
            }
        }
    }
}

// ============================================================================
// 模式十八：手机硬件体检 & 电池健康监控
// ============================================================================
@Composable
internal fun HardwareMonitorScreen(p: HubPalette, onBack: () -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(2000L)
            tick += 1
        }
    }

    val batIntent = remember(tick) { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }
    val level = batIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = batIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
    val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 0
    val tempC = (batIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
    val voltMv = batIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
    val status = batIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val chargingStr = when (status) {
        BatteryManager.BATTERY_STATUS_CHARGING -> "充电中 ⚡"
        BatteryManager.BATTERY_STATUS_FULL -> "已充满 ✅"
        else -> "电池供电"
    }

    val memInfo = remember(tick) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    }
    val (availDisk, totalDisk) = remember(tick) { NetworkUtils.getStorageInfo(NetworkUtils.getVaultDir(context)) }
    val uptimeHours = remember(tick) { SystemClock.elapsedRealtime() / 3600_000.0 }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 返回", color = p.cyan) }
            Text("模式十八 · 硬件与电池", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            Spacer(Modifier.padding(horizontal = 10.dp))
        }

        val rows = listOf(
            "设备型号" to "${Build.MANUFACTURER} ${Build.MODEL}",
            "系统与架构" to "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.SUPPORTED_ABIS.joinToString()}",
            "电池电量与状态" to "$pct% · $chargingStr",
            "电池温度 / 电压" to "${tempC}°C  /  ${voltMv} mV",
            "运行内存 (RAM)" to "剩余 ${NetworkUtils.formatBytes(memInfo.availMem)} / 共 ${NetworkUtils.formatBytes(memInfo.totalMem)}",
            "内部存储" to "剩余 ${NetworkUtils.formatBytes(availDisk)} / 共 ${NetworkUtils.formatBytes(totalDisk)}",
            "CPU 核心数" to "${Runtime.getRuntime().availableProcessors()} 核",
            "本次连续开机" to String.format(Locale.US, "%.1f 小时", uptimeHours)
        )

        rows.forEach { (k, v) ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.card)
                    .border(1.dp, p.border, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(k, fontSize = 11.sp, color = p.textSub)
                Text(v, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            }
        }
    }
}
