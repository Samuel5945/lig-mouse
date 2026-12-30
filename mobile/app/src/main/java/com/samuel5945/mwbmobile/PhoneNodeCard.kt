package com.samuel5945.mwbmobile

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
    var expanded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        hub.init(context)
        while (true) {
            hub.refreshPermissions()
            delay(1500L)
        }
    }

    MwbCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { expanded = !expanded },
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        t("本机作为被控屏加入矩阵", "This device as a screen in matrix"),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MwbColors.TextPrimary,
                    )
                    Text(
                        if (expanded) {
                            t("电脑鼠标滑进本机，直接点击、拖动、打字", "PC mouse moves onto this device to click, drag & type")
                        } else {
                            t("可选 · 点开设置权限、灵敏度与矩阵位置", "Optional · permissions, sensitivity & matrix settings")
                        },
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MwbColors.TextSecondary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Switch(
                    checked = hub.enabled,
                    onCheckedChange = { hub.setEnabled(context, it) },
                    colors = mwbSwitchColors(),
                )
            }

            AnimatedVisibility(visible = expanded) {
                PhoneNodeCardBody()
            }
        }
    }
}

/** 连接页内嵌精简设置：只放权限、灵敏度和一行按键提示；开关与状态由页面唯一主控件负责。 */
@Composable
fun PhoneNodeInlineSettings(modifier: Modifier = Modifier) {
    val hub = PhoneNodeHub
    MwbCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(t("权限与灵敏度", "Permissions & sensitivity"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MwbColors.TextPrimary)
            PhoneNodeCardBody(compact = true)
        }
    }
}

/** 权限、灵敏度、状态与矩阵位置（卡片与设置弹窗共用）。 */
@Composable
private fun PhoneNodeCardBody(compact: Boolean = false) {
    val context = LocalContext.current
    val hub = PhoneNodeHub

    LaunchedEffect(Unit) {
        while (true) {
            hub.refreshPermissions()
            delay(1500L)
        }
    }

    // 必须有自己的根 Column：AlertDialog 的 text slot 会把多个根节点堆叠，导致内容互相覆盖。
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            PermissionPill(
                ok = hub.a11yReady,
                label = when {
                    !compact -> if (hub.a11yReady) t("无障碍已开启", "Accessibility on") else t("开启无障碍服务", "Enable Accessibility")
                    hub.a11yReady -> t("无障碍已开启", "Accessibility on")
                    else -> t("开启无障碍服务", "Accessibility off")
                },
                modifier = Modifier.weight(1f),
                onClick = { openAccessibilitySettings(context) },
            )
            PermissionPill(
                ok = hub.overlayReady,
                label = when {
                    !compact -> if (hub.overlayReady) t("悬浮窗已开启", "Overlay on") else t("开启悬浮窗权限", "Enable Overlay")
                    hub.overlayReady -> t("悬浮窗已开启", "Overlay on")
                    else -> t("开启悬浮窗权限", "Overlay off")
                },
                modifier = Modifier.weight(1f),
                onClick = { openOverlaySettings(context) },
            )
        }

        if (!hub.a11yReady || !hub.overlayReady) {
            Text(
                if (compact) t("点击上方胶囊开启对应权限，免 root。", "Tap a pill to enable it (no root needed).")
                else t("需要开启上面两项权限（在系统设置里找到「无界鼠标」打开），免 root。", "Enable the two permissions above for 无界鼠标 in system settings. No root needed."),
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = MwbColors.Warning,
            )
        }

        if (hub.enabled) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("鼠标灵敏度", "Pointer sensitivity"), fontSize = 12.sp, color = MwbColors.TextPrimary, modifier = Modifier.weight(1f))
                    Text("${(hub.sensitivity * 100).toInt()}%", fontSize = 12.sp, color = MwbColors.AccentSoft)
                }
                Slider(
                    value = hub.sensitivity,
                    onValueChange = { hub.updateSensitivity(it) },
                    valueRange = 0.4f..2.5f,
                    colors = mwbSliderColors(),
                )
            }

            if (!compact) {
                val inMatrix = hub.matrixSlots.any { slot ->
                    !slot.isNullOrBlank() && slot.equals(hub.myName, ignoreCase = true)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(
                                when {
                                    hub.isActive -> MwbColors.Accent
                                    inMatrix && hub.a11yReady && hub.overlayReady -> MwbColors.Success
                                    else -> MwbColors.Warning
                                },
                                CircleShape,
                            ),
                    )
                    Spacer(modifier = Modifier.width(7.dp))
                    Text(
                        when {
                            hub.isActive -> t("电脑光标正在本机 · 把光标滑到屏幕边缘即可切回电脑", "PC cursor is on this device · push to edge to return")
                            !hub.a11yReady || !hub.overlayReady -> {
                                if (inMatrix) t("已连上矩阵 · 开启无障碍和悬浮窗权限后可被电脑控制", "Connected to matrix · enable Accessibility & Overlay to be controlled")
                                else t("被控已开启 · 还需开启无障碍和悬浮窗权限并连接电脑", "Node enabled · grant Accessibility & Overlay permissions and connect")
                            }
                            inMatrix -> t("已加入被控矩阵 · 把电脑鼠标推向本机方向的屏幕边缘即可进入", "Joined PC matrix · push PC cursor toward this device to enter")
                            MwbMatrixHub.uiFailedDetail != null -> t("暂时未能加入矩阵：", "Could not join matrix yet: ") + MwbMatrixHub.uiFailedDetail
                            else -> t("已开启被控 · 正在加入电脑矩阵…", "Node mode on · joining PC matrix…")
                        },
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = if (hub.isActive || inMatrix) MwbColors.AccentSoft else MwbColors.TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                }

                if (hub.matrixSlots.any { !it.isNullOrBlank() }) {
                    Surface(shape = RoundedCornerShape(MwbRadius.Control), color = MwbColors.SurfaceDeep, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(t("电脑矩阵位置", "Position in PC matrix"), fontSize = 10.sp, color = MwbColors.TextMuted)
                            MatrixLayoutGrid(
                                slots = hub.matrixSlots,
                                oneRow = hub.matrixOneRow,
                                currentTargetId = 0,
                                machineIdForName = { name -> MwbMatrixHub.matrix?.machineIdForPeerName(name) ?: 0 },
                                compact = true,
                            )
                        }
                    }
                }

                if (hub.statusText.isNotBlank() && !hub.statusText.startsWith("鼠标已在本机")) {
                    Text(hub.statusText, fontSize = 11.sp, lineHeight = 16.sp, color = MwbColors.Warning)
                }

                Text(
                    t(
                        "· 占矩阵 1 个槽位（上限 4 台）；若 4 槽已满，请先在电脑端矩阵布局里腾出位置\n· 右键 = 长按菜单，中键 = 最近任务，滚轮 = 上下滑动\n· Esc = 返回，方向键/回车/Ctrl+C/V 直接作用于本机输入框",
                        "· Uses 1 matrix slot (max 4). Free a slot on PC layout if full.\n· Right-click = long press, middle-click = Recents, wheel = scroll\n· Esc = Back, arrows/Enter/Ctrl+C/V work in device text fields",
                    ),
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MwbColors.TextSecondary,
                )
            } else {
                Text(
                    t("右键＝长按菜单 · 中键＝最近任务 · Esc＝返回", "Right-click: menu · Middle: Recents · Esc: Back"),
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MwbColors.TextMuted,
                )
            }
        }
    }
}

@Composable
private fun PermissionPill(ok: Boolean, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(MwbRadius.Control),
        color = MwbColors.SurfaceDeep,
        modifier = modifier.clickable { onClick() },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(if (ok) MwbColors.Success else MwbColors.Warning, CircleShape),
            )
            Spacer(modifier = Modifier.width(7.dp))
            Text(
                label,
                fontSize = if (label.length > 14) 11.sp else 12.sp,
                color = if (ok) MwbColors.TextPrimary else MwbColors.Warning,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 节点被控设置弹窗：触控板主页与精简条共用，避免各写一份样式。 */
@Composable
fun PhoneNodeSettingsDialog(onDismiss: () -> Unit) {
    val hub = PhoneNodeHub
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        hub.refreshPermissions()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(t("完成", "Done"), color = MwbColors.Accent) }
        },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("本机加入矩阵被控", "Matrix node mode"), modifier = Modifier.weight(1f), fontSize = 16.sp, color = MwbColors.TextPrimary)
                Switch(
                    checked = hub.enabled,
                    onCheckedChange = { hub.setEnabled(context, it) },
                    colors = mwbSwitchColors(),
                )
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                PhoneNodeCardBody()
            }
        },
        containerColor = MwbColors.Surface,
        titleContentColor = MwbColors.TextPrimary,
        textContentColor = MwbColors.TextPrimary,
    )
}

/** 精简节点状态条：状态摘要 + 设置/关闭，触控区域 ≥ 40dp。 */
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
        shape = RoundedCornerShape(MwbRadius.Control),
        color = MwbColors.Surface,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(
                        when {
                            hub.isActive -> MwbColors.Accent
                            hub.a11yReady && hub.overlayReady && MwbMatrixHub.anyWorking -> MwbColors.Success
                            else -> MwbColors.Warning
                        },
                        CircleShape,
                    ),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                when {
                    hub.isActive -> t("电脑光标在本机 · 滑边缘切回", "PC cursor here · edge to exit")
                    !hub.a11yReady || !hub.overlayReady -> t("被控待授权 · 点设置开启", "Permissions needed")
                    !MwbMatrixHub.anyWorking -> t("被控节点重连中…", "Restoring node link…")
                    else -> t("矩阵被控已就绪", "Matrix node ready")
                },
                fontSize = 12.sp,
                color = MwbColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .clickable { showSettings = true }
                    .padding(horizontal = 10.dp),
            ) {
                Text(t("设置", "Setup"), fontSize = 12.sp, color = MwbColors.Accent)
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .clickable { hub.setEnabled(context, false) }
                    .padding(horizontal = 10.dp),
            ) {
                Text(t("关闭", "Off"), fontSize = 12.sp, color = MwbColors.TextSecondary)
            }
        }
    }

    if (showSettings) {
        PhoneNodeSettingsDialog(onDismiss = { showSettings = false })
    }
}
