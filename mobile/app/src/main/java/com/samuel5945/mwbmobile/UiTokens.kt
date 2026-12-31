package com.samuel5945.mwbmobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 全局统一设计 Token：深蓝灰底 + 单一品牌蓝主色，状态色只表达状态（绿=在线、琥珀=待处理、红=失败）。
 * 消除旧版 Material 默认紫、硬编码橙 #FF9800、蓝紫 #8FA3FF 三套强调色混用。
 */
object MwbColors {
    val Bg = Color(0xFF0B1018)
    val Surface = Color(0xFF141B27)
    val SurfaceVariant = Color(0xFF1D2736)
    val SurfaceDeep = Color(0xFF101722)
    val Border = Color(0xFF283446)
    val BorderStrong = Color(0xFF3B4A61)

    val Accent = Color(0xFF6D9EFF)
    val AccentSoft = Color(0xFFB6CCFF)
    val OnAccent = Color(0xFF081223)

    val TextPrimary = Color(0xFFEDF2FA)
    val TextSecondary = Color(0xFFA2AEC2)
    val TextMuted = Color(0xFF7C899E)

    val Success = Color(0xFF4CC38A)
    val SuccessSoft = Color(0xFF8FE0B4)
    val Warning = Color(0xFFF2B84B)
    val Danger = Color(0xFFF07178)
    val DangerSoft = Color(0xFFFFA4AA)
}

object MwbRadius {
    val Card = 20.dp
    val Control = 14.dp
    val Small = 10.dp
}

val MwbColorScheme: ColorScheme = darkColorScheme(
    primary = MwbColors.Accent,
    onPrimary = MwbColors.OnAccent,
    primaryContainer = MwbColors.SurfaceVariant,
    onPrimaryContainer = MwbColors.AccentSoft,
    secondary = MwbColors.Accent,
    onSecondary = MwbColors.OnAccent,
    tertiary = MwbColors.Accent,
    background = MwbColors.Bg,
    onBackground = MwbColors.TextPrimary,
    surface = MwbColors.Surface,
    onSurface = MwbColors.TextPrimary,
    surfaceVariant = MwbColors.SurfaceVariant,
    onSurfaceVariant = MwbColors.TextSecondary,
    outline = MwbColors.BorderStrong,
    outlineVariant = MwbColors.Border,
    error = MwbColors.Danger,
    onError = MwbColors.OnAccent,
)

@Composable
fun mwbSwitchColors(): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = MwbColors.OnAccent,
    checkedTrackColor = MwbColors.Accent,
    checkedBorderColor = Color.Transparent,
    uncheckedThumbColor = MwbColors.TextSecondary,
    uncheckedTrackColor = MwbColors.SurfaceVariant,
    uncheckedBorderColor = MwbColors.BorderStrong,
)

@Composable
fun mwbSliderColors(): SliderColors = SliderDefaults.colors(
    thumbColor = MwbColors.Accent,
    activeTrackColor = MwbColors.Accent,
    inactiveTrackColor = MwbColors.Border,
    activeTickColor = Color.Transparent,
    inactiveTickColor = Color.Transparent,
)

@Composable
fun MwbCard(
    modifier: Modifier = Modifier,
    color: Color = MwbColors.Surface,
    borderColor: Color? = null,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(MwbRadius.Card),
        color = color,
        border = borderColor?.let { BorderStroke(1.dp, it) },
        modifier = modifier,
        content = content,
    )
}

private fun slotPositionLabel(index: Int, oneRow: Boolean): String = if (oneRow) {
    when (index) {
        0 -> t("最左", "Left 1")
        1 -> t("左中", "Mid 1")
        2 -> t("右中", "Mid 2")
        else -> t("最右", "Right")
    }
} else {
    when (index) {
        0 -> t("左上", "Top-left")
        1 -> t("右上", "Top-right")
        2 -> t("左下", "Bottom-left")
        else -> t("右下", "Bottom-right")
    }
}

/**
 * 结构化矩阵缩略图（2×2 或 1×4），替代调试字符串 matrixText。
 * - 本机被控槽位：显示被控状态（正在被控 / 已就绪 / 待授权 / 未开启），点击可进被控设置。
 * - 电脑槽位：显示「当前目标」或「电脑」，提供 onSelectPc 时可点击切换遥控目标。
 */
@Composable
fun MatrixLayoutGrid(
    slots: List<String?>,
    oneRow: Boolean,
    currentTargetId: Int,
    machineIdForName: (String) -> Int,
    modifier: Modifier = Modifier,
    onSelectPc: ((machineId: Int) -> Unit)? = null,
    onPhoneSlotClick: (() -> Unit)? = null,
    compact: Boolean = false,
) {
    val hub = PhoneNodeHub
    // 显式订阅矩阵连接状态与开关，保证状态点随连接/权限刷新
    val connected = MwbMatrixHub.anyWorking
    val selfName = hub.myName

    val normalized: List<String?> = List(4) { i -> slots.getOrNull(i)?.trim()?.takeIf { it.isNotEmpty() } }

    @Composable
    fun Cell(index: Int, cellModifier: Modifier) {
        val name = normalized[index]
        val isSelfPhone = name != null && selfName.isNotBlank() && name.equals(selfName, ignoreCase = true)
        val resolvedId = if (name != null && !isSelfPhone) machineIdForName(name) else 0
        val isCurrentPc = resolvedId != 0 && resolvedId == currentTargetId

        val cellBg: Color
        val borderColor: Color
        val subText: String
        val subColor: Color
        val clickable: Boolean

        when {
            name == null -> {
                cellBg = MwbColors.SurfaceDeep.copy(alpha = 0.6f)
                borderColor = MwbColors.Border.copy(alpha = 0.7f)
                subText = t("空槽位", "Empty")
                subColor = MwbColors.TextMuted
                clickable = false
            }
            isSelfPhone -> {
                when {
                    hub.isActive -> {
                        cellBg = MwbColors.Accent.copy(alpha = 0.22f)
                        borderColor = MwbColors.Accent
                        subText = t("本机被控", "Controlled")
                        subColor = MwbColors.AccentSoft
                    }
                    !hub.enabled -> {
                        cellBg = MwbColors.SurfaceDeep
                        borderColor = MwbColors.BorderStrong
                        subText = t("本机关闭", "Device off")
                        subColor = MwbColors.TextSecondary
                    }
                    !hub.a11yReady || !hub.overlayReady -> {
                        cellBg = MwbColors.Warning.copy(alpha = 0.10f)
                        borderColor = MwbColors.Warning.copy(alpha = 0.65f)
                        subText = t("本机授权", "Device setup")
                        subColor = MwbColors.Warning
                    }
                    connected -> {
                        cellBg = MwbColors.Accent.copy(alpha = 0.10f)
                        borderColor = MwbColors.Accent.copy(alpha = 0.5f)
                        subText = t("本机就绪", "Device ready")
                        subColor = MwbColors.SuccessSoft
                    }
                    else -> {
                        cellBg = MwbColors.SurfaceDeep
                        borderColor = MwbColors.BorderStrong
                        subText = t("本机重连", "Device retrying")
                        subColor = MwbColors.Warning
                    }
                }
                clickable = onPhoneSlotClick != null
            }
            else -> {
                cellBg = if (isCurrentPc) MwbColors.Accent.copy(alpha = 0.18f) else MwbColors.SurfaceDeep
                borderColor = if (isCurrentPc) MwbColors.Accent else MwbColors.Border
                subText = when {
                    isCurrentPc -> t("控制中", "Controlling")
                    resolvedId != 0 && onSelectPc != null -> t("点击切换", "Tap to switch")
                    resolvedId != 0 -> t("电脑", "PC")
                    else -> t("未在线", "Offline")
                }
                subColor = when {
                    isCurrentPc -> MwbColors.AccentSoft
                    resolvedId != 0 -> MwbColors.TextSecondary
                    else -> MwbColors.TextMuted
                }
                clickable = resolvedId != 0 && onSelectPc != null
            }
        }

        Surface(
            shape = RoundedCornerShape(MwbRadius.Control),
            color = cellBg,
            border = BorderStroke(1.dp, borderColor),
            modifier = cellModifier
                .heightIn(min = if (compact) 72.dp else 82.dp)
                .clip(RoundedCornerShape(MwbRadius.Control))
                .then(
                    if (clickable) {
                        Modifier.clickable {
                            if (isSelfPhone) onPhoneSlotClick?.invoke()
                            else if (resolvedId != 0) onSelectPc?.invoke(resolvedId)
                        }
                    } else Modifier
                ),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = if (compact) 6.dp else 7.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        slotPositionLabel(index, oneRow),
                        fontSize = 10.sp,
                        color = MwbColors.TextMuted,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    if (isSelfPhone || isCurrentPc) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(
                                    if (isSelfPhone && hub.isActive) MwbColors.Accent
                                    else if (isCurrentPc) MwbColors.Accent
                                    else if (hub.enabled && hub.a11yReady && hub.overlayReady && connected) MwbColors.Success
                                    else MwbColors.TextMuted,
                                    CircleShape,
                                ),
                        )
                    }
                }
                Text(
                    if (isSelfPhone) t("本机", "This device") else (name ?: "—"),
                    fontSize = if (oneRow) 12.sp else if (compact) 12.sp else 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (name != null) MwbColors.TextPrimary else MwbColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    subText,
                    fontSize = 10.sp,
                    color = subColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
        }
    }

    if (oneRow) {
        // 1×4 保留真实左右顺序，但卡片给足可读宽度并横向滑动，避免 4 张窄卡把名字全部截成省略号。
        val scrollState = rememberScrollState()
        val density = LocalDensity.current
        val selfIndex = normalized.indexOfFirst { it != null && it.equals(selfName, ignoreCase = true) }
        LaunchedEffect(selfIndex, oneRow) {
            if (selfIndex >= 0) {
                val targetIndex = (selfIndex - 1).coerceIn(0, 3)
                scrollState.animateScrollTo(with(density) { (targetIndex * 138).dp.toPx().toInt() })
            }
        }
        Row(
            modifier = modifier.fillMaxWidth().horizontalScroll(scrollState),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (i in 0..3) {
                Cell(i, Modifier.width(132.dp))
            }
        }
    } else {
        Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Cell(0, Modifier.weight(1f))
                Cell(1, Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Cell(2, Modifier.weight(1f))
                Cell(3, Modifier.weight(1f))
            }
        }
    }
}
