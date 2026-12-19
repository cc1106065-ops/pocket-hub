package com.pockethub.app

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private fun computeRealtimeDiff(oldStr: String, newStr: String): Pair<Int, String> {
    var i = 0
    val minLen = minOf(oldStr.length, newStr.length)
    while (i < minLen && oldStr[i] == newStr[i]) {
        i++
    }
    if (i > 0 && i < oldStr.length && Character.isLowSurrogate(oldStr[i])) {
        i--
    }
    val delCount = Character.codePointCount(oldStr, i, oldStr.length)
    val insText = newStr.substring(i)
    return delCount to insText
}

@Composable
internal fun PcInputSyncScreen(
    p: HubPalette,
    lanIp: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    var statusTick by remember { mutableIntStateOf(0) }
    var textValue by remember { mutableStateOf(TextFieldValue("")) }
    var lastSyncedText by remember { mutableStateOf("") }
    var syncActive by remember { mutableStateOf(true) }
    var waitCommitOnly by remember { mutableStateOf(false) }
    var syncedCharsTotal by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        PcInputSyncServer.start()
        val listener: () -> Unit = { statusTick += 1 }
        PcInputSyncServer.addStatusListener(listener)
        onDispose {
            PcInputSyncServer.removeStatusListener(listener)
        }
    }

    LaunchedEffect(Unit) {
        delay(200L)
        runCatching {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    val connectedClients = remember(statusTick) { PcInputSyncServer.connectedClients() }
    val isConnected = connectedClients.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .imePadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 顶部极简栏（免 IP 杂项，只显示直连状态）
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.card)
                    .border(1.dp, p.border, RoundedCornerShape(10.dp))
                    .clickable { onBack() }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text("← 返回", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.textMain)
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp)
            ) {
                Text(
                    text = "⌨ 电脑实时同步输入",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.textMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isConnected) "● 已直连电脑 · 实时同步" else "○ 正在自动直连电脑...",
                    fontSize = 11.sp,
                    color = if (isConnected) p.green else p.amber,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (syncActive) p.green.copy(alpha = 0.16f) else p.red.copy(alpha = 0.16f))
                    .border(1.dp, if (syncActive) p.green else p.red, RoundedCornerShape(10.dp))
                    .clickable {
                        syncActive = !syncActive
                        if (syncActive) {
                            lastSyncedText = textValue.text
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Text(
                    text = if (syncActive) "▶ 同步中" else "⏸ 已暂停",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (syncActive) p.green else p.red
                )
            }
        }

        // 快捷操作栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            QuickKeyPill(
                label = "↵ 回车",
                accent = p.cyan,
                p = p,
                onClick = { PcInputSyncServer.sendKey("ENTER") }
            )
            QuickKeyPill(
                label = "⌫ 退格",
                accent = p.amber,
                p = p,
                onClick = { PcInputSyncServer.sendKey("BACKSPACE") }
            )
            QuickKeyPill(
                label = "全选",
                accent = p.purple,
                p = p,
                onClick = { PcInputSyncServer.sendKey("SELECT_ALL") }
            )
            QuickKeyPill(
                label = "撤销",
                accent = p.purple,
                p = p,
                onClick = { PcInputSyncServer.sendKey("UNDO") }
            )
            QuickKeyPill(
                label = "🧹 仅清手机框",
                accent = p.green,
                p = p,
                onClick = {
                    textValue = TextFieldValue("")
                    lastSyncedText = ""
                    focusRequester.requestFocus()
                    keyboardController?.show()
                    Toast.makeText(context, "已清空手机框（电脑内容保留）", Toast.LENGTH_SHORT).show()
                }
            )
            QuickKeyPill(
                label = if (waitCommitOnly) "模式: 选词后上屏" else "模式: 极速逐字(含语音)",
                accent = p.cyan,
                p = p,
                onClick = {
                    waitCommitOnly = !waitCommitOnly
                    lastSyncedText = textValue.text
                }
            )
        }

        // 常驻主输入框：自带光标，打开即用华为自带输入法/语音麦克风，无需点确认
        OutlinedTextField(
            value = textValue,
            onValueChange = { newVal ->
                textValue = newVal
                if (!syncActive) {
                    lastSyncedText = newVal.text
                    return@OutlinedTextField
                }
                if (waitCommitOnly && newVal.composition != null) {
                    return@OutlinedTextField
                }
                val (delCount, insText) = computeRealtimeDiff(lastSyncedText, newVal.text)
                if (delCount > 0 || insText.isNotEmpty()) {
                    PcInputSyncServer.sendDiff(delCount, insText)
                    lastSyncedText = newVal.text
                    if (insText.isNotEmpty()) {
                        syncedCharsTotal += insText.length
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .focusRequester(focusRequester),
            textStyle = TextStyle(
                fontSize = 18.sp,
                lineHeight = 26.sp,
                color = p.textMain
            ),
            placeholder = {
                Text(
                    text = "直接用手机输入法打字或点麦克风说话...\n无需点确认，电脑光标处实时同步上屏！",
                    fontSize = 15.sp,
                    color = p.textSub
                )
            },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = if (isConnected) p.green else p.cyan,
                unfocusedBorderColor = p.border,
                focusedContainerColor = p.card,
                unfocusedContainerColor = p.card,
                cursorColor = p.cyan
            )
        )

        // 底部极简状态条（无 IP 杂项）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(p.card)
                .border(1.dp, p.border, RoundedCornerShape(10.dp))
                .clickable {
                    focusRequester.requestFocus()
                    keyboardController?.show()
                }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "⚡ 自动直连模式 · 已同步 $syncedCharsTotal 字",
                fontSize = 12.sp,
                color = p.textSub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.padding(horizontal = 4.dp))
            Text(
                text = "点此唤起键盘",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.cyan
            )
        }
    }
}

@Composable
private fun QuickKeyPill(
    label: String,
    accent: Color,
    p: HubPalette,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(p.card)
            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 11.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = accent
        )
    }
}
