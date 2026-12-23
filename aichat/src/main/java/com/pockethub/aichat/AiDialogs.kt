package com.pockethub.aichat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import java.util.UUID

internal var aiIsDarkTheme by mutableStateOf(false)
internal var aiThemePreset by mutableStateOf("PURE_LIGHT")
internal var aiAccentPreset by mutableStateOf("SKY_BLUE")
internal var aiBodyFontWeight by mutableIntStateOf(500)
internal var aiBoldFontWeight by mutableIntStateOf(900)

internal data class AiThemeSpec(
    val id: String,
    val name: String,
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val card: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val chipIdle: Color,
    val reasoningBg: Color,
    val reasoningBorder: Color,
    val pillBg: Color,
    val inlineCodeBg: Color,
    val inlineCodeFg: Color,
    val previewSwatch: Color
)

internal data class AiAccentSpec(
    val id: String,
    val name: String,
    val primary: Color,
    val darkPrimary: Color,
    val activeLightBg: Color,
    val activeDarkBg: Color,
    val sendLightBg: Color,
    val sendLightFg: Color,
    val sendDarkBg: Color,
    val sendDarkFg: Color
)

internal val AI_THEME_PRESETS = listOf(
    AiThemeSpec(
        id = "PURE_LIGHT", name = "纯净雪白", isDark = false,
        bg = Color(0xFFFAFBFD), surface = Color(0xFFFFFFFF), card = Color(0xFFEFF4FA),
        border = Color(0xFFE2E8F0), textPrimary = Color(0xFF1A1D21), textSecondary = Color(0xFF64748B),
        chipIdle = Color(0xFF334155), reasoningBg = Color(0xFFF3F6FC), reasoningBorder = Color(0xFFD6E2F5),
        pillBg = Color(0xFFFFFFFF), inlineCodeBg = Color(0xFFEEF2F6), inlineCodeFg = Color(0xFF334155),
        previewSwatch = Color(0xFFFAFBFD)
    ),
    AiThemeSpec(
        id = "WARM_PAPER", name = "护眼纸黄", isDark = false,
        bg = Color(0xFFF6F1E6), surface = Color(0xFFFCF9F2), card = Color(0xFFEAE1CF),
        border = Color(0xFFDDD1BC), textPrimary = Color(0xFF2B241B), textSecondary = Color(0xFF746653),
        chipIdle = Color(0xFF574B3C), reasoningBg = Color(0xFFF0E8D8), reasoningBorder = Color(0xFFD9CBB3),
        pillBg = Color(0xFFFCF9F2), inlineCodeBg = Color(0xFFE6DCC8), inlineCodeFg = Color(0xFF3B3022),
        previewSwatch = Color(0xFFF2E6CE)
    ),
    AiThemeSpec(
        id = "MINT_MIST", name = "清雅薄荷", isDark = false,
        bg = Color(0xFFEEF5F2), surface = Color(0xFFF7FBF9), card = Color(0xFFDCEBE4),
        border = Color(0xFFC7DFD4), textPrimary = Color(0xFF182A24), textSecondary = Color(0xFF4D6B60),
        chipIdle = Color(0xFF2F4F44), reasoningBg = Color(0xFFE4F0EB), reasoningBorder = Color(0xFFC2DDD1),
        pillBg = Color(0xFFF7FBF9), inlineCodeBg = Color(0xFFD8E8E0), inlineCodeFg = Color(0xFF1E3830),
        previewSwatch = Color(0xFFD5EBE0)
    ),
    AiThemeSpec(
        id = "SLATE_DARK", name = "深邃石墨", isDark = true,
        bg = Color(0xFF14171D), surface = Color(0xFF1B1F27), card = Color(0xFF232833),
        border = Color(0xFF323947), textPrimary = Color(0xFFE6EAF2), textSecondary = Color(0xFF94A3B8),
        chipIdle = Color(0xFF2C3340), reasoningBg = Color(0xFF1A1F29), reasoningBorder = Color(0xFF333C4D),
        pillBg = Color(0xFF1C212A), inlineCodeBg = Color(0xFF262C38), inlineCodeFg = Color(0xFFE2E8F0),
        previewSwatch = Color(0xFF1E2430)
    ),
    AiThemeSpec(
        id = "AMOLED_BLACK", name = "纯粹暗夜", isDark = true,
        bg = Color(0xFF000000), surface = Color(0xFF0D0F12), card = Color(0xFF171A20),
        border = Color(0xFF262A33), textPrimary = Color(0xFFE2E5EC), textSecondary = Color(0xFF8B93A1),
        chipIdle = Color(0xFF22262F), reasoningBg = Color(0xFF101318), reasoningBorder = Color(0xFF272C36),
        pillBg = Color(0xFF12151A), inlineCodeBg = Color(0xFF1C2028), inlineCodeFg = Color(0xFFE2E5EC),
        previewSwatch = Color(0xFF08090B)
    ),
    AiThemeSpec(
        id = "MIDNIGHT_BLUE", name = "午夜靛蓝", isDark = true,
        bg = Color(0xFF0D1526), surface = Color(0xFF131E35), card = Color(0xFF1A2845),
        border = Color(0xFF2A3E66), textPrimary = Color(0xFFE5EEFC), textSecondary = Color(0xFF93A8CC),
        chipIdle = Color(0xFF223354), reasoningBg = Color(0xFF121D33), reasoningBorder = Color(0xFF2B416B),
        pillBg = Color(0xFF142038), inlineCodeBg = Color(0xFF1D2C4D), inlineCodeFg = Color(0xFFE2ECFC),
        previewSwatch = Color(0xFF152545)
    )
)

internal val AI_ACCENT_PRESETS = listOf(
    AiAccentSpec(
        id = "SKY_BLUE", name = "晴空蓝",
        primary = Color(0xFF2563EB), darkPrimary = Color(0xFF60A5FA),
        activeLightBg = Color(0xFFE8F0FE), activeDarkBg = Color(0xFF1E2E4A),
        sendLightBg = Color(0xFFCBE4FF), sendLightFg = Color(0xFF0A2A5E),
        sendDarkBg = Color(0xFF1D4ED8), sendDarkFg = Color(0xFFEBF5FF)
    ),
    AiAccentSpec(
        id = "TEAL_JADE", name = "青碧绿",
        primary = Color(0xFF0D9488), darkPrimary = Color(0xFF2DD4BF),
        activeLightBg = Color(0xFFE2F7F4), activeDarkBg = Color(0xFF133835),
        sendLightBg = Color(0xFFC2F0E8), sendLightFg = Color(0xFF083A35),
        sendDarkBg = Color(0xFF0F766E), sendDarkFg = Color(0xFFE6FFFA)
    ),
    AiAccentSpec(
        id = "IRIS_PURPLE", name = "优雅紫",
        primary = Color(0xFF7C3AED), darkPrimary = Color(0xFFA78BFA),
        activeLightBg = Color(0xFFF0EBFE), activeDarkBg = Color(0xFF2E214F),
        sendLightBg = Color(0xFFE2D4FE), sendLightFg = Color(0xFF33146E),
        sendDarkBg = Color(0xFF6D28D9), sendDarkFg = Color(0xFFF5F3FF)
    ),
    AiAccentSpec(
        id = "AMBER_GOLD", name = "琥珀金",
        primary = Color(0xFFD97706), darkPrimary = Color(0xFFFBBF24),
        activeLightBg = Color(0xFFFEF3DC), activeDarkBg = Color(0xFF422F12),
        sendLightBg = Color(0xFFFDE3B4), sendLightFg = Color(0xFF5C3103),
        sendDarkBg = Color(0xFFB45309), sendDarkFg = Color(0xFFFFFBEB)
    ),
    AiAccentSpec(
        id = "CORAL_ROSE", name = "珊瑚红",
        primary = Color(0xFFE11D48), darkPrimary = Color(0xFFFB7185),
        activeLightBg = Color(0xFFFEEBEF), activeDarkBg = Color(0xFF471A26),
        sendLightBg = Color(0xFFFECDD8), sendLightFg = Color(0xFF6B0B23),
        sendDarkBg = Color(0xFFBE123C), sendDarkFg = Color(0xFFFFF1F2)
    ),
    AiAccentSpec(
        id = "GRAPHITE", name = "极简灰",
        primary = Color(0xFF475569), darkPrimary = Color(0xFF94A3B8),
        activeLightBg = Color(0xFFECEFF4), activeDarkBg = Color(0xFF28303D),
        sendLightBg = Color(0xFFDCE2EB), sendLightFg = Color(0xFF1E293B),
        sendDarkBg = Color(0xFF334155), sendDarkFg = Color(0xFFF1F5F9)
    )
)

internal fun currentAiTheme(): AiThemeSpec =
    AI_THEME_PRESETS.firstOrNull { it.id == aiThemePreset }
        ?: if (aiIsDarkTheme) AI_THEME_PRESETS[3] else AI_THEME_PRESETS[0]

internal fun currentAiAccent(): AiAccentSpec =
    AI_ACCENT_PRESETS.firstOrNull { it.id == aiAccentPreset } ?: AI_ACCENT_PRESETS[0]

internal fun weightToPct(w: Int): Int =
    ((w.coerceIn(300, 1200) - 300) / 6f).let { kotlin.math.round(it / 5f).toInt() * 5 }.coerceIn(0, 150)

internal fun pctToWeight(pct: Int): Int =
    (300 + pct.coerceIn(0, 150) * 6).coerceIn(300, 1200)

internal fun toComposeFontWeight(w: Int): FontWeight = when (w.coerceIn(300, 1200)) {
    in 0..359 -> FontWeight.Light
    in 360..449 -> FontWeight.Normal
    in 450..549 -> FontWeight.Medium
    in 550..649 -> FontWeight.SemiBold
    in 650..749 -> FontWeight.Bold
    in 750..839 -> FontWeight.ExtraBold
    else -> FontWeight.Black
}

internal fun weightBoostShadow(weight: Int, textColor: Color): Shadow? {
    val clamped = weight.coerceIn(300, 1200)
    if (clamped <= 360) return null
    return if (clamped <= 900) {
        val t = (clamped - 360) / 540f
        Shadow(
            color = textColor.copy(alpha = (0.14f + t * 0.80f).coerceIn(0.14f, 0.94f)),
            offset = Offset(0.16f + t * 0.84f, t * 0.28f),
            blurRadius = 0f
        )
    } else {
        // 105% ~ 150% 超强加粗档位：增强偏移与微柔化描边，肉眼明显更粗更醒目
        val extra = (clamped - 900) / 300f
        Shadow(
            color = textColor.copy(alpha = (0.95f + extra * 0.05f).coerceIn(0.95f, 1.0f)),
            offset = Offset(1.05f + extra * 0.95f, 0.30f + extra * 0.55f),
            blurRadius = (0.35f + extra * 0.95f)
        )
    }
}

internal fun fontWeightLabel(w: Int): String = "${weightToPct(w)}% (${w.coerceIn(300, 1200)})"

internal val BgDark: Color get() = currentAiTheme().bg
internal val SurfaceDark: Color get() = currentAiTheme().surface
internal val CardDark: Color get() = currentAiTheme().card
internal val BorderDark: Color get() = currentAiTheme().border
internal val AccentCyan: Color get() = if (currentAiTheme().isDark) currentAiAccent().darkPrimary else currentAiAccent().primary
internal val AccentBlue: Color get() = currentAiAccent().primary
internal val AccentTeal = Color(0xFF0D9488)
internal val AccentAmber = Color(0xFFD97706)
internal val AccentRose = Color(0xFFE11D48)
internal val TextPrimary: Color get() = currentAiTheme().textPrimary
internal val TextSecondary: Color get() = currentAiTheme().textSecondary
internal val ChipIdleBg: Color get() = currentAiTheme().chipIdle
internal val ActiveCardBg: Color get() = if (currentAiTheme().isDark) currentAiAccent().activeDarkBg else currentAiAccent().activeLightBg
internal val ReasoningBg: Color get() = currentAiTheme().reasoningBg
internal val ReasoningBorder: Color get() = currentAiTheme().reasoningBorder
internal val ReasoningTitle: Color get() = AccentCyan
internal val GeminiPillBg: Color get() = currentAiTheme().pillBg
internal val GeminiSendBg: Color get() = if (currentAiTheme().isDark) currentAiAccent().sendDarkBg else currentAiAccent().sendLightBg
internal val GeminiSendFg: Color get() = if (currentAiTheme().isDark) currentAiAccent().sendDarkFg else currentAiAccent().sendLightFg
internal val InlineCodeBg: Color get() = currentAiTheme().inlineCodeBg
internal val InlineCodeFg: Color get() = currentAiTheme().inlineCodeFg

@Composable
internal fun ProviderManagerDialog(
    providers: List<AiProvider>,
    activeProviderId: String,
    onDismiss: () -> Unit,
    onSaveProviders: (List<AiProvider>, selectedProviderId: String?) -> Unit
) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf(providers) }
    var editing by remember { mutableStateOf<AiProvider?>(null) }
    var testStatus by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var fetchingId by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f),
            shape = RoundedCornerShape(16.dp),
            color = SurfaceDark
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("API 服务商与密钥管理", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text("支持 DeepSeek / Gemini / OpenAI / 硅基流动 / 中转站", color = TextSecondary, fontSize = 11.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = {
                            editing = AiProvider(
                                id = "p_" + UUID.randomUUID().toString().take(6),
                                name = "自定义中转站",
                                protocol = ApiProtocol.OPENAI,
                                baseUrl = "https://api.openai.com/v1",
                                apiKey = "",
                                defaultModel = "gpt-4o-mini",
                                models = listOf("gpt-4o-mini", "gpt-4o", "deepseek-chat"),
                                enabled = true
                            )
                        }) {
                            Text("＋ 新增", color = AccentCyan, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(onClick = onDismiss) {
                            Text("关闭", color = TextSecondary, fontSize = 13.sp)
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = BorderDark)
                Spacer(Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(list, key = { it.id }) { p ->
                        val isActive = p.id == activeProviderId
                        val hasKey = p.apiKey.isNotBlank()
                        val st = testStatus[p.id]
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isActive) ActiveCardBg else CardDark)
                                .border(1.dp, if (isActive) AccentCyan else BorderDark, RoundedCornerShape(12.dp))
                                .padding(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Text(
                                        p.name,
                                        color = TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(
                                                when (p.protocol) {
                                                    ApiProtocol.GEMINI -> Color(0xFF0F3D3E)
                                                    ApiProtocol.OPENAI_RESPONSES -> Color(0xFF312E81)
                                                    ApiProtocol.OPENAI -> Color(0xFF1E293B)
                                                }
                                            )
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            when (p.protocol) {
                                                ApiProtocol.GEMINI -> "Gemini"
                                                ApiProtocol.OPENAI_RESPONSES -> "Responses"
                                                ApiProtocol.OPENAI -> "OpenAI"
                                            },
                                            color = when (p.protocol) {
                                                ApiProtocol.GEMINI -> AccentTeal
                                                ApiProtocol.OPENAI_RESPONSES -> Color(0xFFA78BFA)
                                                ApiProtocol.OPENAI -> AccentCyan
                                            },
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (hasKey) "● 已填" else "○ 未填",
                                        color = if (hasKey) Color(0xFF4ADE80) else AccentAmber,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                Switch(
                                    checked = p.enabled,
                                    onCheckedChange = { checked ->
                                        list = list.map { if (it.id == p.id) it.copy(enabled = checked) else it }
                                        onSaveProviders(list, null)
                                    },
                                    modifier = Modifier.height(26.dp)
                                )
                            }

                            Spacer(Modifier.height(4.dp))
                            Text(p.baseUrl, color = TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("默认模型：${p.defaultModel} · 共 ${p.models.size} 个模型", color = TextSecondary, fontSize = 11.sp)

                            if (!st.isNullOrBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(st, color = if (st.startsWith("✓")) Color(0xFF4ADE80) else AccentRose, fontSize = 11.sp)
                            }

                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SmallChipButton("编辑配置", AccentBlue) { editing = p }
                                SmallChipButton(if (isActive) "当前使用中" else "设为当前", if (isActive) AccentTeal else Color(0xFF334155)) {
                                    onSaveProviders(list, p.id)
                                }
                                SmallChipButton(
                                    if (fetchingId == p.id) "拉取中..." else "拉取模型",
                                    Color(0xFF1E3A5F)
                                ) {
                                    if (fetchingId == null) {
                                        fetchingId = p.id
                                        scope.launch {
                                            val res = AiApiClient.fetchModels(p)
                                            fetchingId = null
                                            res.onSuccess { fetched ->
                                                val merged = (fetched + p.models).distinct()
                                                list = list.map {
                                                    if (it.id == p.id) it.copy(
                                                        models = merged,
                                                        defaultModel = it.defaultModel.ifBlank { merged.firstOrNull().orEmpty() }
                                                    ) else it
                                                }
                                                onSaveProviders(list, null)
                                                testStatus = testStatus + (p.id to "✓ 成功拉取 ${fetched.size} 个模型")
                                            }.onFailure { err ->
                                                testStatus = testStatus + (p.id to "✕ 拉取失败: ${err.message}")
                                            }
                                        }
                                    }
                                }
                                SmallChipButton("测速", Color(0xFF1E293B)) {
                                    testStatus = testStatus + (p.id to "测试连接中...")
                                    scope.launch {
                                        val res = AiApiClient.testProvider(p)
                                        res.onSuccess { ms ->
                                            testStatus = testStatus + (p.id to "✓ 连通正常 (${ms} ms)")
                                        }.onFailure { err ->
                                            testStatus = testStatus + (p.id to "✕ ${err.message}")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val editTarget = editing
    if (editTarget != null) {
        ProviderEditSubDialog(
            provider = editTarget,
            canDelete = list.size > 1 && list.any { it.id == editTarget.id },
            onDismiss = { editing = null },
            onDelete = {
                list = list.filterNot { it.id == editTarget.id }
                onSaveProviders(list, list.firstOrNull()?.id)
                editing = null
            },
            onSave = { updated ->
                val exists = list.any { it.id == updated.id }
                list = if (exists) list.map { if (it.id == updated.id) updated else it } else list + updated
                onSaveProviders(list, updated.id)
                editing = null
            }
        )
    }
}

@Composable
private fun ProviderEditSubDialog(
    provider: AiProvider,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onSave: (AiProvider) -> Unit
) {
    var name by remember { mutableStateOf(provider.name) }
    var protocol by remember { mutableStateOf(provider.protocol) }
    var baseUrl by remember { mutableStateOf(provider.baseUrl) }
    var apiKey by remember { mutableStateOf(provider.apiKey) }
    var showKey by remember { mutableStateOf(false) }
    var defaultModel by remember { mutableStateOf(provider.defaultModel) }
    var modelsText by remember { mutableStateOf(provider.models.joinToString("\n")) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = { Text("配置服务商", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = darkFieldColors()
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SmallChipButton(
                        "OpenAI Responses",
                        if (protocol == ApiProtocol.OPENAI_RESPONSES) Color(0xFF7C3AED) else Color(0xFF1E293B)
                    ) { protocol = ApiProtocol.OPENAI_RESPONSES }
                    SmallChipButton(
                        "OpenAI 兼容",
                        if (protocol == ApiProtocol.OPENAI) AccentBlue else Color(0xFF1E293B)
                    ) { protocol = ApiProtocol.OPENAI }
                    SmallChipButton(
                        "Gemini 原生",
                        if (protocol == ApiProtocol.GEMINI) AccentTeal else Color(0xFF1E293B)
                    ) { protocol = ApiProtocol.GEMINI }
                }
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("API Base URL", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = darkFieldColors()
                )
                val dlgCtx = LocalContext.current
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key (支持 sk- / AIza...)", fontSize = 12.sp) },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        Text(
                            if (showKey) "隐藏" else "显示",
                            color = AccentCyan,
                            fontSize = 11.sp,
                            modifier = Modifier.clickable { showKey = !showKey }.padding(end = 8.dp)
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = darkFieldColors()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SmallChipButton("📋 一键粘贴 Key", AccentBlue) {
                        val cm = dlgCtx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(dlgCtx)?.toString()?.trim().orEmpty()
                        if (clip.isNotBlank()) {
                            apiKey = clip
                            Toast.makeText(dlgCtx, "已粘贴 API Key", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(dlgCtx, "剪贴板为空，请先复制 Key", Toast.LENGTH_SHORT).show()
                        }
                    }
                    SmallChipButton("📄 复制 Key", Color(0xFF334155)) {
                        if (apiKey.isNotBlank()) {
                            val cm = dlgCtx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("api_key", apiKey.trim()))
                            Toast.makeText(dlgCtx, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                        }
                    }
                    SmallChipButton("清空", Color(0xFF475569)) {
                        apiKey = ""
                    }
                }
                OutlinedTextField(
                    value = defaultModel,
                    onValueChange = { defaultModel = it },
                    label = { Text("默认模型 ID", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = darkFieldColors()
                )
                OutlinedTextField(
                    value = modelsText,
                    onValueChange = { modelsText = it },
                    label = { Text("模型列表（每行一个，可手动增删）", fontSize = 12.sp) },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                    colors = darkFieldColors()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsedModels = modelsText.lines().map { it.trim() }.filter { it.isNotBlank() }.distinct()
                    val def = defaultModel.trim().ifBlank { parsedModels.firstOrNull().orEmpty() }
                    val finalModels = if (def.isNotBlank() && def !in parsedModels) listOf(def) + parsedModels else parsedModels
                    onSave(
                        provider.copy(
                            name = name.trim().ifBlank { "未命名服务商" },
                            protocol = protocol,
                            baseUrl = baseUrl.trim(),
                            apiKey = apiKey.trim(),
                            defaultModel = def,
                            models = finalModels
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = AccentBlue)
            ) { Text("保存") }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (canDelete) {
                    TextButton(onClick = onDelete) { Text("删除", color = AccentRose) }
                }
                TextButton(onClick = onDismiss) { Text("取消", color = TextSecondary) }
            }
        }
    )
}

@Composable
internal fun ModelPickerDialog(
    providers: List<AiProvider>,
    activeProviderId: String,
    activeModel: String,
    thinkingEnabled: Boolean,
    reasoningEffort: String,
    compareEnabled: Boolean,
    compareTargets: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onSelectSingle: (providerId: String, model: String) -> Unit,
    onSelectReasoning: (enabled: Boolean, effort: String) -> Unit,
    onUpdateCompare: (enabled: Boolean, targets: List<Pair<String, String>>) -> Unit
) {
    var multiMode by remember { mutableStateOf(compareEnabled) }
    var picked by remember { mutableStateOf(compareTargets) }
    var curThinking by remember { mutableStateOf(thinkingEnabled) }
    var curEffort by remember { mutableStateOf(reasoningEffort) }

    val enabledProviders = remember(providers, activeProviderId) {
        providers.filter { it.enabled }.sortedByDescending { it.id == activeProviderId }
    }
    var selectedProviderId by remember(activeProviderId) {
        mutableStateOf(
            enabledProviders.firstOrNull { it.id == activeProviderId }?.id
                ?: enabledProviders.firstOrNull()?.id.orEmpty()
        )
    }
    val shownProvider = enabledProviders.firstOrNull { it.id == selectedProviderId } ?: enabledProviders.firstOrNull()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.92f).heightIn(max = 580.dp),
            shape = RoundedCornerShape(22.dp),
            color = SurfaceDark
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("选择模型与思考等级", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("多答", color = TextSecondary, fontSize = 12.sp)
                        Spacer(Modifier.width(4.dp))
                        Switch(checked = multiMode, onCheckedChange = {
                            multiMode = it
                            if (it && picked.isEmpty()) {
                                picked = listOf(activeProviderId to activeModel)
                            }
                        })
                    }
                }

                Spacer(Modifier.height(8.dp))

                // 1. 服务商切换栏（横向标签）
                if (enabledProviders.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        enabledProviders.forEach { p ->
                            val isSel = p.id == shownProvider?.id
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(if (isSel) AccentBlue else CardDark)
                                    .border(1.dp, if (isSel) AccentBlue else BorderDark, RoundedCornerShape(16.dp))
                                    .clickable { selectedProviderId = p.id }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    p.name,
                                    color = if (isSel) Color.White else TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                // 2. 当前服务商的模型选择列表
                if (shownProvider != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(shownProvider.name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(
                            if (shownProvider.apiKey.isNotBlank()) "● 已配置Key" else "○ 未填Key",
                            color = if (shownProvider.apiKey.isNotBlank()) Color(0xFF10B981) else AccentAmber,
                            fontSize = 11.sp
                        )
                    }
                    Spacer(Modifier.height(6.dp))

                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(shownProvider.models) { m ->
                            val pair = shownProvider.id to m
                            val selected = if (multiMode) pair in picked else (shownProvider.id == activeProviderId && m == activeModel)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) AccentBlue else CardDark)
                                    .clickable {
                                        if (multiMode) {
                                            picked = if (pair in picked) {
                                                picked - pair
                                            } else if (picked.size < 3) {
                                                picked + pair
                                            } else {
                                                picked
                                            }
                                        } else {
                                            onUpdateCompare(false, emptyList())
                                            onSelectSingle(shownProvider.id, m)
                                            onDismiss()
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    m,
                                    color = if (selected) Color.White else TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (selected) {
                                    Text("✓", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = BorderDark)
                Spacer(Modifier.height(10.dp))

                // 3. 思考等级（5档直选）
                Text("思考等级（5档直选）", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                val effKey = if (curThinking) curEffort else "none"
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    REASONING_EFFORT_OPTIONS.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowItems.forEach { (key, label) ->
                                val active = effKey == key
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (active) Color(0xFF7C3AED) else CardDark)
                                        .border(1.dp, if (active) Color(0xFF7C3AED) else BorderDark, RoundedCornerShape(10.dp))
                                        .clickable {
                                            curThinking = key != "none"
                                            curEffort = key
                                            onSelectReasoning(curThinking, curEffort)
                                        }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        label,
                                        color = if (active) Color.White else TextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("完成", color = TextSecondary, fontSize = 13.sp) }
                    if (multiMode) {
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                onUpdateCompare(picked.size >= 2, picked)
                                if (picked.size == 1) {
                                    onSelectSingle(picked[0].first, picked[0].second)
                                }
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AccentBlue)
                        ) {
                            Text(if (picked.size >= 2) "启用 ${picked.size} 模型并发" else "确定")
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AssistantMarketDialog(
    assistants: List<AiAssistant>,
    activeAssistantId: String,
    onDismiss: () -> Unit,
    onSelect: (AiAssistant) -> Unit,
    onSaveAssistants: (List<AiAssistant>) -> Unit
) {
    var list by remember { mutableStateOf(assistants) }
    var editing by remember { mutableStateOf<AiAssistant?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.84f),
            shape = RoundedCornerShape(16.dp),
            color = SurfaceDark
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("智能体助手市场", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("内置专家角色，也可自定义 System Prompt", color = TextSecondary, fontSize = 11.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = {
                            editing = AiAssistant(
                                id = "ast_" + UUID.randomUUID().toString().take(6),
                                name = "自定义助手",
                                badge = "专",
                                systemPrompt = "你是一个专业、高效的AI助手，请直接给出清晰可落地的回答。"
                            )
                        }) { Text("＋ 新建", color = AccentCyan, fontSize = 13.sp) }
                        TextButton(onClick = onDismiss) { Text("关闭", color = TextSecondary, fontSize = 13.sp) }
                    }
                }

                Spacer(Modifier.height(8.dp))
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(list, key = { it.id }) { a ->
                        val active = a.id == activeAssistantId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) ActiveCardBg else CardDark)
                                .border(1.dp, if (active) AccentCyan else BorderDark, RoundedCornerShape(12.dp))
                                .clickable {
                                    onSelect(a)
                                    onDismiss()
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (active) AccentBlue else Color(0xFF1E293B)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(a.badge.ifBlank { "问" }, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(a.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text(a.systemPrompt, color = TextSecondary, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(onClick = { editing = a }) {
                                Text("编辑", color = AccentCyan, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    val target = editing
    if (target != null) {
        var name by remember { mutableStateOf(target.name) }
        var badge by remember { mutableStateOf(target.badge) }
        var prompt by remember { mutableStateOf(target.systemPrompt) }
        AlertDialog(
            onDismissRequest = { editing = null },
            containerColor = SurfaceDark,
            title = { Text("编辑助手角色", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = badge,
                            onValueChange = { badge = it.take(2) },
                            label = { Text("徽章字", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.width(80.dp),
                            colors = darkFieldColors()
                        )
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("助手名称", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            colors = darkFieldColors()
                        )
                    }
                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        label = { Text("System Prompt（角色设定）", fontSize = 11.sp) },
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth(),
                        colors = darkFieldColors()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val updated = target.copy(
                        name = name.trim().ifBlank { "自定义助手" },
                        badge = badge.trim().ifBlank { "问" },
                        systemPrompt = prompt.trim()
                    )
                    val exists = list.any { it.id == updated.id }
                    list = if (exists) list.map { if (it.id == updated.id) updated else it } else list + updated
                    onSaveAssistants(list)
                    editing = null
                }, colors = ButtonDefaults.buttonColors(containerColor = AccentBlue)) { Text("保存") }
            },
            dismissButton = {
                Row {
                    if (list.size > 1 && list.any { it.id == target.id }) {
                        TextButton(onClick = {
                            list = list.filterNot { it.id == target.id }
                            onSaveAssistants(list)
                            editing = null
                        }) { Text("删除", color = AccentRose) }
                    }
                    TextButton(onClick = { editing = null }) { Text("取消", color = TextSecondary) }
                }
            }
        )
    }
}

@Composable
internal fun ParamsTuningDialog(
    settings: AiGlobalSettings,
    onDismiss: () -> Unit,
    onOpenProviders: () -> Unit,
    onNewSession: () -> Unit,
    onRequestAllPermissions: () -> Unit,
    onLiveFontScale: (Int) -> Unit,
    onLiveFontWeight: (Int, Int) -> Unit,
    onSave: (AiGlobalSettings) -> Unit
) {
    var temp by remember { mutableStateOf(settings.temperature) }
    var topP by remember { mutableStateOf(settings.topP) }
    var ctxTurns by remember { mutableStateOf(settings.contextTurns.toFloat()) }
    var maxTokens by remember { mutableStateOf(settings.maxTokens.toFloat()) }
    var stream by remember { mutableStateOf(settings.streamEnabled) }
    var thinking by remember { mutableStateOf(settings.thinkingEnabled) }
    var effort by remember { mutableStateOf(settings.reasoningEffort) }
    var dark by remember { mutableStateOf(settings.darkMode) }
    var fontPct by remember { mutableIntStateOf(settings.fontScalePct.coerceIn(50, 150)) }
    var bodyWeight by remember { mutableIntStateOf(settings.bodyFontWeight.coerceIn(300, 1200)) }
    var boldWeight by remember { mutableIntStateOf(settings.boldFontWeight.coerceIn(300, 1200)) }
    var showReasoning by remember { mutableStateOf(settings.showReasoningDetails) }
    var camPrewarmMs by remember { mutableIntStateOf(settings.cameraPrewarmMs) }
    var voiceEngine by remember { mutableStateOf(settings.voiceEngine) }
    var voiceApiKey by remember { mutableStateOf(settings.voiceApiKey) }
    var showVoiceKey by remember { mutableStateOf(false) }
    val paramsCtx = LocalContext.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = { Text("外观主题与模型参数", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onDismiss(); onOpenProviders() },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E3A5F))
                    ) { Text("🔑 服务商", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    Button(
                        onClick = { onDismiss(); onNewSession() },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentBlue)
                    ) { Text("＋ 新对话", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                }
                HorizontalDivider(color = BorderDark)
                Text("全局字体缩放：${fontPct}%（1% 精细加减，实时生效）", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SmallChipButton("-5%", Color(0xFF334155)) {
                        fontPct = (fontPct - 5).coerceIn(50, 150)
                        onLiveFontScale(fontPct)
                    }
                    SmallChipButton("-1%", AccentBlue) {
                        fontPct = (fontPct - 1).coerceIn(50, 150)
                        onLiveFontScale(fontPct)
                    }
                    SmallChipButton("重置", Color(0xFF475569)) {
                        fontPct = 100
                        onLiveFontScale(fontPct)
                    }
                    SmallChipButton("+1%", AccentBlue) {
                        fontPct = (fontPct + 1).coerceIn(50, 150)
                        onLiveFontScale(fontPct)
                    }
                    SmallChipButton("+5%", Color(0xFF334155)) {
                        fontPct = (fontPct + 5).coerceIn(50, 150)
                        onLiveFontScale(fontPct)
                    }
                }

                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardDark)
                        .border(1.dp, BorderDark, RoundedCornerShape(12.dp))
                        .padding(10.dp)
                ) {
                    val previewColor = TextPrimary
                    Text(
                        text = buildAnnotatedString {
                            append("实时预览：普通正文效果，")
                            withStyle(
                                SpanStyle(
                                    fontWeight = toComposeFontWeight(boldWeight),
                                    color = previewColor,
                                    shadow = weightBoostShadow(boldWeight, previewColor)
                                )
                            ) {
                                append("加粗重点文字效果")
                            }
                            append("。")
                        },
                        style = TextStyle(
                            color = previewColor,
                            fontSize = 14.5.sp,
                            lineHeight = 22.sp,
                            fontWeight = toComposeFontWeight(bodyWeight),
                            shadow = weightBoostShadow(bodyWeight, previewColor)
                        )
                    )
                }

                Text("正文字体粗细：${fontWeightLabel(bodyWeight)}（实时生效）", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(300, 400, 500, 600, 700, 800).forEach { w ->
                        SmallChipButton(
                            text = fontWeightLabel(w),
                            bg = if (bodyWeight == w) AccentBlue else Color(0xFF334155)
                        ) {
                            bodyWeight = w
                            aiBodyFontWeight = w
                            onLiveFontWeight(bodyWeight, boldWeight)
                        }
                    }
                }

                Text("加粗字体粗细：${fontWeightLabel(boldWeight)}（实时生效）", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(600, 700, 800, 900).forEach { w ->
                        SmallChipButton(
                            text = fontWeightLabel(w),
                            bg = if (boldWeight == w) Color(0xFF7C3AED) else Color(0xFF334155)
                        ) {
                            boldWeight = w
                            aiBoldFontWeight = w
                            onLiveFontWeight(bodyWeight, boldWeight)
                        }
                    }
                }
                HorizontalDivider(color = BorderDark)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("深色夜间模式", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("关闭为清爽白天浅色模式，开启为深色护眼模式", color = TextSecondary, fontSize = 10.sp)
                    }
                    Switch(checked = dark, onCheckedChange = { dark = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("流式输出 (SSE 打字机)", color = TextPrimary, fontSize = 13.sp)
                    Switch(checked = stream, onCheckedChange = { stream = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("显示思考过程详情", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("关闭后隐藏「已思考」思考过程，只显示最终回复", color = TextSecondary, fontSize = 10.sp)
                    }
                    Switch(checked = showReasoning, onCheckedChange = { showReasoning = it })
                }
                Text(
                    "后置相机提前预热（秒开连拍）：" + when (camPrewarmMs) {
                        0 -> "关闭"
                        500 -> "提前 0.5 秒"
                        1000 -> "提前 1 秒"
                        2000 -> "提前 2 秒"
                        else -> "${camPrewarmMs}ms"
                    },
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0 to "关闭", 500 to "提前0.5秒", 1000 to "提前1秒", 2000 to "提前2秒").forEach { (ms, lbl) ->
                        SmallChipButton(
                            text = lbl,
                            bg = if (camPrewarmMs == ms) AccentTeal else Color(0xFF334155)
                        ) { camPrewarmMs = ms }
                    }
                }
                HorizontalDivider(color = BorderDark)
                Text("🎙 高精度云端语音识别（快/慢语速精准转字）", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VOICE_ENGINE_OPTIONS.forEach { (key, label) ->
                        SmallChipButton(
                            text = label,
                            bg = if (voiceEngine == key) AccentBlue else Color(0xFF334155)
                        ) { voiceEngine = key }
                    }
                }
                if (voiceEngine != "SYSTEM") {
                    Text(
                        if (voiceEngine == "SILICON_SENSEVOICE") {
                            "推荐国内直连免费：去 cloud.siliconflow.cn 获取 Key（已在服务商填过硅基 Key 会自动复用）"
                        } else {
                            "超准多语种/快慢语速：去 console.groq.com 免费获取 gsk_... Key（每天免费 8 小时）"
                        },
                        color = TextSecondary,
                        fontSize = 10.sp
                    )
                    OutlinedTextField(
                        value = voiceApiKey,
                        onValueChange = { voiceApiKey = it },
                        label = {
                            Text(
                                if (voiceEngine == "SILICON_SENSEVOICE") "硅基流动语音 Key (sk-...)" else "Groq 语音 Key (gsk_...)",
                                fontSize = 11.sp
                            )
                        },
                        singleLine = true,
                        visualTransformation = if (showVoiceKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            Text(
                                if (showVoiceKey) "隐藏" else "显示",
                                color = AccentCyan,
                                fontSize = 11.sp,
                                modifier = Modifier.clickable { showVoiceKey = !showVoiceKey }.padding(end = 8.dp)
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = darkFieldColors()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SmallChipButton("📋 一键粘贴语音 Key", AccentBlue) {
                            val cm = paramsCtx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(paramsCtx)?.toString()?.trim().orEmpty()
                            if (clip.isNotBlank()) {
                                voiceApiKey = clip
                                Toast.makeText(paramsCtx, "已粘贴语音 API Key", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(paramsCtx, "剪贴板为空，请先复制 Key", Toast.LENGTH_SHORT).show()
                            }
                        }
                        SmallChipButton("清空", Color(0xFF475569)) {
                            voiceApiKey = ""
                        }
                    }
                }
                HorizontalDivider(color = BorderDark)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("深度思考模式 (Responses / R1)", color = TextPrimary, fontSize = 13.sp)
                        Text("开启后发送下方思考档位，DeepSeek 自动切 reasoner", color = TextSecondary, fontSize = 10.sp)
                    }
                    Switch(checked = thinking, onCheckedChange = { thinking = it })
                }

                Text("思考等级档位（5档可调）", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    REASONING_EFFORT_OPTIONS.forEach { (key, label) ->
                        val active = (if (thinking) effort else "none") == key
                        SmallChipButton(
                            text = label,
                            bg = if (active) Color(0xFF7C3AED) else Color(0xFF1E293B)
                        ) {
                            if (key == "none") {
                                thinking = false
                                effort = "none"
                            } else {
                                thinking = true
                                effort = key
                            }
                        }
                    }
                }

                Text("Temperature 温度：${String.format("%.2f", temp)}", color = TextPrimary, fontSize = 12.sp)
                Slider(value = temp, onValueChange = { temp = it }, valueRange = 0f..2f)

                Text("Top-P 核采样：${String.format("%.2f", topP)}", color = TextPrimary, fontSize = 12.sp)
                Slider(value = topP, onValueChange = { topP = it }, valueRange = 0.1f..1f)

                Text("附带历史上下文轮数：${ctxTurns.toInt()} 轮", color = TextPrimary, fontSize = 12.sp)
                Slider(value = ctxTurns, onValueChange = { ctxTurns = it }, valueRange = 1f..30f)

                Text("单次最大输出 Tokens：${maxTokens.toInt()}", color = TextPrimary, fontSize = 12.sp)
                Slider(value = maxTokens, onValueChange = { maxTokens = it }, valueRange = 512f..16384f)

                HorizontalDivider(color = BorderDark)
                Button(
                    onClick = onRequestAllPermissions,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentTeal)
                ) {
                    Text("一键申请手机全部权限（麦克风/存储/相机/通知）", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        settings.copy(
                            temperature = temp,
                            topP = topP,
                            contextTurns = ctxTurns.toInt(),
                            maxTokens = maxTokens.toInt(),
                            streamEnabled = stream,
                            thinkingEnabled = thinking,
                            reasoningEffort = if (thinking && effort == "none") "medium" else effort,
                            darkMode = dark,
                            fontScalePct = fontPct,
                            bodyFontWeight = bodyWeight,
                            boldFontWeight = boldWeight,
                            showReasoningDetails = showReasoning,
                            cameraPrewarmMs = camPrewarmMs,
                            voiceEngine = voiceEngine,
                            voiceApiKey = voiceApiKey.trim()
                        )
                    )
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = AccentBlue)
            ) { Text("应用") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = TextSecondary) }
        }
    )
}

@Composable
internal fun SmallChipButton(
    text: String,
    bg: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(text, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}

@Composable
internal fun darkFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    focusedBorderColor = AccentCyan,
    unfocusedBorderColor = BorderDark,
    focusedLabelColor = AccentCyan,
    unfocusedLabelColor = TextSecondary,
    cursorColor = AccentCyan,
    focusedContainerColor = BgDark,
    unfocusedContainerColor = BgDark
)
