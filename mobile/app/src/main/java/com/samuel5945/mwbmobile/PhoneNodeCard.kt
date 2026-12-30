package com.samuel5945.mwbmobile

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private fun openAccessibilitySettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
    }
}

private fun openOverlaySettings(context: Context) {
    try {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (_: Exception) {
    }
}

/** 连接页完整卡片：开关 + 权限入口 + 灵敏度 + 矩阵位置与实时状态。 */
@Composable
fun PhoneNodeCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val hub = PhoneNodeHub

    LaunchedEffect(Unit) {
        hub.init(context)
        while (true) {
            hub.refreshPermissions()
            delay(1500L)
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF171E30),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        t("手机作为被控屏加入矩阵", "Phone as a screen in matrix"),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFDCE3F2),
                    )
                    Text(
                        t("电脑鼠标滑进手机，直接点击、拖动、打字", "PC mouse moves into phone to click, drag & type"),
                        fontSize = 12.sp,
                        color = Color(0xFF8A93A8),
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Switch(
                    checked = hub.enabled,
                    onCheckedChange = { hub.setEnabled(context, it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Color(0xFFFF9800),
                        uncheckedThumbColor = Color(0xFF8A93A8),
                        uncheckedTrackColor = Color(0xFF2A344E),
                    ),
                )
            }

            PhoneNodeCardBody()
        }
    }
}

/** 权限、灵敏度、状态与矩阵位置（卡片与设置弹窗共用）。 */
@Composable
private fun PhoneNodeCardBody() {
    val context = LocalContext.current
    val hub = PhoneNodeHub

    LaunchedEffect(Unit) {
        while (true) {
            hub.refreshPermissions()
            delay(1500L)
        }
    }

    // 必须有自己的根 Column：连接页父容器碰巧是 Column，而 AlertDialog 的 text slot
    // 会把多个根节点堆叠，导致权限、矩阵和说明文字互相覆盖。
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        PermissionPill(
            ok = hub.a11yReady,
            label = if (hub.a11yReady) t("无障碍已开启", "Accessibility on") else t("开启无障碍服务", "Enable Accessibility"),
            modifier = Modifier.weight(1f),
            onClick = { openAccessibilitySettings(context) },
        )
        PermissionPill(
            ok = hub.overlayReady,
            label = if (hub.overlayReady) t("悬浮窗已开启", "Overlay on") else t("开启悬浮窗权限", "Enable Overlay"),
            modifier = Modifier.weight(1f),
            onClick = { openOverlaySettings(context) },
        )
    }

    if (!hub.a11yReady || !hub.overlayReady) {
        Text(
            t("需要开启上面两项权限（在系统设置里找到「无界鼠标」打开），免 root。", "Enable the two permissions above for 无界鼠标 in system settings. No root needed."),
            fontSize = 11.sp,
            lineHeight = 16.sp,
            color = Color(0xFFFFB74D),
        )
    }

    if (hub.enabled) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("鼠标灵敏度", "Pointer sensitivity"), fontSize = 12.sp, color = Color(0xFFDCE3F2), modifier = Modifier.weight(1f))
                Text("${(hub.sensitivity * 100).toInt()}%", fontSize = 12.sp, color = Color(0xFFFFB74D))
            }
            Slider(
                value = hub.sensitivity,
                onValueChange = { hub.updateSensitivity(it) },
                valueRange = 0.4f..2.5f,
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFFFF9800),
                    activeTrackColor = Color(0xFFFF9800),
                ),
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(if (hub.isActive) Color(0xFFFF9800) else if (MwbMatrixHub.anyWorking) Color(0xFF66BB6A) else Color(0xFFFFB74D), CircleShape),
            )
            Spacer(modifier = Modifier.width(7.dp))
            Text(
                if (hub.isActive) {
                    t("电脑光标正在本机 · 把光标滑到屏幕边缘即可切回电脑", "PC cursor is on this phone · push to edge to return")
                } else if (!MwbMatrixHub.anyWorking) {
                    t("节点模式已开 · 正在恢复电脑矩阵连接…", "Node mode on · restoring PC matrix…")
                } else {
                    t("节点模式已开 · 把电脑鼠标推向本机方向的屏幕边缘即可进入", "Node mode on · push PC mouse to this edge to enter")
                },
                fontSize = 11.sp,
                color = if (hub.isActive) Color(0xFFFFB74D) else Color(0xFFDCE3F2),
            )
        }

        if (hub.matrixText.isNotBlank()) {
            Surface(shape = RoundedCornerShape(10.dp), color = Color(0xFF121726), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(t("电脑矩阵布局（[本机] 为当前手机槽位）", "PC matrix ([Phone] = this phone)"), fontSize = 10.sp, color = Color(0xFF6F7A92))
                    Text(
                        hub.matrixText.replace("[本机]", t("[本机]", "[Phone]")),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = Color(0xFFDCE3F2),
                    )
                }
            }
        }

        if (hub.statusText.isNotBlank() && !hub.statusText.startsWith("鼠标已在本机")) {
            Text(hub.statusText, fontSize = 11.sp, color = Color(0xFFFFB74D))
        }

        Text(
            t(
                "· 占矩阵 1 个槽位（上限 4 台）；若 4 槽已满，请先在电脑端矩阵布局里腾出位置\n· 右键 = 长按菜单，中键 = 最近任务，滚轮 = 上下滑动\n· Esc = 返回，方向键/回车/Ctrl+C/V 直接作用于手机输入框",
                "· Uses 1 matrix slot (max 4). Free a slot on PC layout if full.\n· Right-click = long press, middle-click = Recents, wheel = scroll\n· Esc = Back, arrows/Enter/Ctrl+C/V work in phone text fields",
            ),
            fontSize = 11.sp,
            lineHeight = 16.sp,
            color = Color(0xFF6F7A92),
        )
    }
    }
}

@Composable
private fun PermissionPill(ok: Boolean, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF121726),
        modifier = modifier.clickable { onClick() },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(if (ok) Color(0xFF66BB6A) else Color(0xFFFFB74D), CircleShape),
            )
            Spacer(modifier = Modifier.width(7.dp))
            Text(
                label,
                fontSize = 12.sp,
                color = if (ok) Color(0xFFDCE3F2) else Color(0xFFFFB74D),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 触控板页的精简节点状态条：平时只占一行，点「设置」才弹出完整卡片；点「关闭」立即退回手机遥控模式。 */
@Composable
fun PhoneNodeCompactBar(modifier: Modifier = Modifier) {
    val hub = PhoneNodeHub
    val context = LocalContext.current
    var showSettings by remember { mutableStateOf(false) }

    if (!hub.enabled) return

    LaunchedEffect(Unit) {
        while (true) {
            hub.refreshPermissions()
            delay(1500L)
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF171E30),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(
                            when {
                                hub.isActive -> Color(0xFFFF9800)
                                hub.a11yReady && hub.overlayReady && MwbMatrixHub.anyWorking -> Color(0xFF66BB6A)
                                else -> Color(0xFFFFB74D)
                            },
                            CircleShape,
                        ),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    when {
                        hub.isActive -> t("电脑光标正在本机 · 滑出屏幕边缘切回电脑", "PC cursor on this phone · push to edge to exit")
                        !hub.a11yReady || !hub.overlayReady -> t("节点模式待授权 · 点「设置」开启权限", "Permissions needed · tap Setup")
                        !MwbMatrixHub.anyWorking -> t("节点模式已开 · 正在恢复电脑矩阵连接…", "Node mode on · restoring PC matrix…")
                        else -> t("手机矩阵被控已开 · 电脑鼠标滑边缘进手机", "Matrix node mode on · PC mouse can enter")
                    },
                    fontSize = 12.sp,
                    color = Color(0xFFDCE3F2),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    t("设置", "Setup"),
                    fontSize = 12.sp,
                    color = Color(0xFFFFB74D),
                    modifier = Modifier
                        .clickable { showSettings = true }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
                Text(
                    t("关闭", "Off"),
                    fontSize = 12.sp,
                    color = Color(0xFF8A93A8),
                    modifier = Modifier
                        .clickable { hub.setEnabled(context, false) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            if (hub.matrixText.isNotBlank()) {
                Text(
                    t("矩阵 ", "Layout ") + hub.matrixText.replace("\n", "  "),
                    fontSize = 10.sp,
                    color = Color(0xFF8A93A8),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 28.dp, end = 12.dp, bottom = 7.dp),
                )
            }
        }
    }

    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            confirmButton = {
                TextButton(onClick = { showSettings = false }) { Text(t("完成", "Done")) }
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("手机加入矩阵", "Matrix node mode"), modifier = Modifier.weight(1f), fontSize = 16.sp)
                    Switch(
                        checked = hub.enabled,
                        onCheckedChange = { hub.setEnabled(context, it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Color(0xFFFF9800),
                            uncheckedThumbColor = Color(0xFF8A93A8),
                            uncheckedTrackColor = Color(0xFF2A344E),
                        ),
                    )
                }
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PhoneNodeCardBody()
                }
            },
            containerColor = Color(0xFF1B2336),
            titleContentColor = Color(0xFFDCE3F2),
            textContentColor = Color(0xFFDCE3F2),
        )
    }
}
