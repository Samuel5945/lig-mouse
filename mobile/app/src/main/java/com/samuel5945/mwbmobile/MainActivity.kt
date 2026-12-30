package com.samuel5945.mwbmobile

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import java.io.IOException
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 状态栏/导航栏沉浸：内容延伸到系统栏后面，系统栏透明
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        val insetsController = WindowInsetsControllerCompat(window, window.decorView)
        insetsController.isAppearanceLightStatusBars = false      // 深色背景 → 白色状态栏图标
        insetsController.isAppearanceLightNavigationBars = false
        setContent {
            MaterialTheme(colorScheme = MwbColorScheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = MwbColors.Bg) {
                    AppRoot()
                }
            }
        }
    }
}

// ------------------------------------------------------------------
// PC 列表持久化（多机矩阵的成员表，存 prefs 的 "pcs" JSON 数组）
// ------------------------------------------------------------------

internal fun loadPcs(prefs: android.content.SharedPreferences): List<PcConfig> {
    val list = mutableListOf<PcConfig>()
    prefs.getString("pcs", null)?.let { json ->
        try {
            val arr = org.json.JSONArray(json)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(PcConfig(o.getString("ip"), o.getInt("port"), o.getString("label")))
            }
        } catch (_: Exception) {
        }
    }
    // 旧版单机配置迁移
    if (list.isEmpty()) {
        val ip = prefs.getString("ip", null)
        if (!ip.isNullOrBlank()) {
            list.add(PcConfig(ip, prefs.getInt("port", 15101), "PC-" + ip.substringAfterLast('.')))
        }
    }
    return list
}

private fun savePcs(prefs: android.content.SharedPreferences, list: List<PcConfig>) {
    val arr = org.json.JSONArray()
    list.forEach {
        arr.put(org.json.JSONObject().put("ip", it.ip).put("port", it.port).put("label", it.label))
    }
    prefs.edit().putString("pcs", arr.toString()).apply()
}

// 原始异常压缩逻辑已移至 MwbMatrixHub.compactError（连接状态归全局 Hub 管理）。

/** 图片超过该大小不走剪贴板（与 PC 端 PhoneFileServer 阈值一致），改落盘+路径注入。 */
const val IMAGE_CLIPBOARD_LIMIT = 8L * 1024 * 1024

private fun isImageName(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")

// ------------------------------------------------------------------
// 根路由：未连接 → 连接页；已连接 → 触控板页
// ------------------------------------------------------------------

@Composable
fun AppRoot() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("mwb", Context.MODE_PRIVATE) }
    remember { I18n.pref = prefs.getString("lang", "system") ?: "system"; true }
    val hub = MwbMatrixHub
    LaunchedEffect(Unit) {
        PhoneNodeHub.init(context)
        PhoneNodeHub.ensureNodeConnected(context)
    }
    val sender = remember(hub.matrix) { hub.matrix?.let { InputSender(it) } }

    val notifPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun ensureNotifPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // 自动检查更新：只在启动时问一次，12 小时内不重复（与桌面端同一份清单）。
    var pendingUpdate by remember { mutableStateOf<RemoteRelease?>(null) }
    LaunchedEffect(Unit) {
        if (!UpdateChecker.shouldCheck(prefs)) return@LaunchedEffect
        val remote = UpdateChecker.checkUpdate(context) ?: return@LaunchedEffect
        UpdateChecker.markChecked(prefs)
        if (remote.version != UpdateChecker.skippedVersion(prefs) &&
            UpdateChecker.isNewer(remote.version, UpdateChecker.localVersion())
        ) {
            pendingUpdate = remote
        }
    }

    pendingUpdate?.let { remote ->
        UpdateDialog(
            remote = remote,
            onOpen = {
                pendingUpdate = null
                try {
                    context.startActivity(
                        android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(remote.pageUrl),
                        ),
                    )
                } catch (_: Exception) {
                }
            },
            onLater = { pendingUpdate = null },
            onSkip = {
                UpdateChecker.skip(prefs, remote.version)
                pendingUpdate = null
            },
        )
    }

    val m = hub.matrix
    if (m != null && hub.anyWorking && sender != null) {
        TouchpadScreen(
            currentTarget = hub.uiCurrentTargetLabel,
            connectedCount = hub.connectedCount,
            totalCount = hub.totalCount,
            machineChips = m.chips,
            chipsVersion = hub.uiTargetVersion,
            detail = hub.failedDetail,
            matrix = m,
            sender = sender,
            onDisconnect = {
                hub.disconnectAll()
                MwbService.stop(context)
            },
            onSwitchMachine = { id -> m.switchTo(id) },
        )
    } else {
        ConnectScreen(
            prefs = prefs,
            states = hub.uiStates,
            onConnect = {
                ensureNotifPermission()
                MwbService.start(context)
                val machineId = prefs.getInt("machineId", 0).let {
                    if (it == 0) {
                        (1..Int.MAX_VALUE).random().also { id -> prefs.edit().putInt("machineId", id).apply() }
                    } else {
                        it
                    }
                }
                hub.connectAll(
                    loadPcs(prefs),
                    prefs.getString("key", "") ?: "",
                    prefs.getString("name", "") ?: "Android",
                    machineId,
                )
            },
        )
    }
}

// ------------------------------------------------------------------
// 连接页
// ------------------------------------------------------------------

@Composable
private fun mwbOutlinedFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = MwbColors.TextPrimary,
    unfocusedTextColor = MwbColors.TextPrimary,
    focusedContainerColor = MwbColors.SurfaceDeep,
    unfocusedContainerColor = MwbColors.SurfaceDeep,
    focusedBorderColor = MwbColors.Accent,
    unfocusedBorderColor = MwbColors.BorderStrong,
    focusedLabelColor = MwbColors.AccentSoft,
    unfocusedLabelColor = MwbColors.TextSecondary,
    cursorColor = MwbColors.Accent,
)

@Composable
fun ConnectScreen(
    prefs: android.content.SharedPreferences,
    states: Map<String, Triple<String, MwbConnection.State, String?>>,
    onConnect: () -> Unit,
) {
    var key by remember { mutableStateOf(prefs.getString("key", "") ?: "") }
    var name by remember {
        mutableStateOf(
            prefs.getString("name", null)
                ?: ("Android-" + Build.MODEL.replace(Regex("[^\\x20-\\x7E]"), "-").take(24)),
        )
    }
    var pcs by remember { mutableStateOf(loadPcs(prefs)) }

    // 手动添加（IP/端口）
    var manualIp by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf("15101") }

    // 回到连接页时：还没添加过电脑、或上一轮安全码认证失败 → 自动展开配置区
    var showConfig by remember {
        mutableStateOf(pcs.isEmpty() || states.any { it.value.second == MwbConnection.State.AUTH_FAILED })
    }
    // 首连引导：安全码尚未保存时，输入框直接放在主卡片连接按钮上方；连过一次后收进配置区
    var keyInMain by remember { mutableStateOf(prefs.getString("key", "").isNullOrBlank()) }
    var hadPc by remember { mutableStateOf(pcs.isNotEmpty()) }
    var showHelp by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val isrc = remember { MutableInteractionSource() }

    // 电脑列表圆点跟随真实连接状态（灰=未连接、橙=连接中、绿=已连接、红=安全码不匹配）
    fun pcDotColor(pc: PcConfig): Color = when (states["${pc.ip}:${pc.port}"]?.second) {
        MwbConnection.State.CONNECTED -> MwbColors.Success
        MwbConnection.State.CONNECTING, MwbConnection.State.HANDSHAKING -> MwbColors.Warning
        MwbConnection.State.AUTH_FAILED -> MwbColors.Danger
        else -> MwbColors.TextMuted
    }

    // 同网段自动发现
    var discovering by remember { mutableStateOf(false) }
    var discovered by remember { mutableStateOf<List<MwbDiscovery.PcInfo>>(emptyList()) }
    var searchDone by remember { mutableStateOf(false) }

    fun startDiscovery() {
        discovering = true
        searchDone = false
        discovered = emptyList()
        MwbDiscovery.discover(1500) { list ->
            discovered = list
            searchDone = true
            discovering = false
        }
    }

    fun addPc(pc: PcConfig) {
        if (pcs.any { it.ip == pc.ip && it.port == pc.port }) return
        val next = pcs + pc
        pcs = next
        savePcs(prefs, next)
    }

    fun removePc(pc: PcConfig) {
        val next = pcs - pc
        pcs = next
        savePcs(prefs, next)
    }

    // 首次打开（列表为空）自动搜索一次
    LaunchedEffect(Unit) {
        if (pcs.isEmpty()) startDiscovery()
    }
    // 列表清空（首次/删光）→ 重新展开配置方便继续添加；加入第一台 → 收起手动添加区，首连动线集中在主卡片
    LaunchedEffect(pcs.isEmpty()) {
        if (pcs.isEmpty()) {
            hadPc = false
            showConfig = true
        } else if (!hadPc) {
            hadPc = true
            showConfig = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 品牌行（紧凑）
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("⌖", fontSize = 24.sp, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(t("无界鼠标", "Boundless Mouse"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = MwbColors.TextPrimary)
            }
            Text(
                if (I18n.isEn()) "中文" else "EN",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable {
                    val next = if (I18n.isEn()) "zh" else "en"
                    I18n.pref = next
                    prefs.edit().putString("lang", next).apply()
                },
            )
        }

        // 主卡片：目标电脑 + 一键连接
        MwbCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("目标电脑", "Target PC"), fontSize = 12.sp, color = MwbColors.TextSecondary)
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        if (discovering) t("搜索中…", "Searching…") else t("自动发现", "Discover"),
                        fontSize = 12.sp,
                        color = if (discovering) MwbColors.TextSecondary else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable(enabled = !discovering) { startDiscovery() },
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Text(
                        if (showConfig) t("收起配置 ▴", "Hide settings ▴") else t("修改配置 ▾", "Settings ▾"),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { showConfig = !showConfig },
                    )
                }
                // 已保存的 PC 列表
                if (pcs.isEmpty()) {
                    Text(t("尚未添加电脑：点「自动发现」，或在下方配置里手动添加", "No PCs yet: tap Discover, or add one below"), fontSize = 12.sp, color = MwbColors.TextSecondary)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        pcs.forEach { pc ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .background(pcDotColor(pc), CircleShape),
                                )
                                Spacer(modifier = Modifier.width(9.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pc.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MwbColors.TextPrimary)
                                    Text("${pc.ip}:${pc.port}", fontSize = 11.sp, color = MwbColors.TextSecondary)
                                }
                                Text(
                                    t("移除", "Remove"),
                                    fontSize = 12.sp,
                                    color = Color(0xFFEF9A9A),
                                    modifier = Modifier.clickable { removePc(pc) },
                                )
                            }
                        }
                    }
                }
                Text(t("设备名：$name", "Device name: $name"), fontSize = 12.sp, color = MwbColors.TextSecondary)

                // 发现结果（已保存的不再重复展示，列表就在上方）
                if (discovering) {
                    Text(t("正在搜索同网段电脑…", "Searching the LAN…"), fontSize = 12.sp, color = MwbColors.TextSecondary)
                } else {
                    val newFound = discovered.filter { d -> pcs.none { it.ip == d.ip && it.port == d.port } }
                    if (newFound.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            newFound.forEach { pc ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(interactionSource = isrc, indication = null) {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            addPc(PcConfig(pc.ip, pc.port, pc.name))
                                        }
                                        .padding(vertical = 4.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(MwbColors.Success, CircleShape),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(pc.name, fontSize = 14.sp, color = MwbColors.TextPrimary)
                                        Text("${pc.ip}:${pc.port}", fontSize = 11.sp, color = MwbColors.TextSecondary)
                                    }
                                    Text("添加 ＋", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    } else if (searchDone) {
                        Text(
                            if (discovered.isEmpty()) {
                                t("未发现电脑：请确认与本机连同一 WiFi，PC 端为 v2026.11.22.9+", "No PCs found on this Wi-Fi")
                            } else {
                                t("发现的 ${discovered.size} 台电脑均已添加 ✓", "All ${discovered.size} discovered PCs added ✓")
                            },
                            fontSize = 12.sp,
                            color = MwbColors.TextSecondary,
                        )
                    }
                }

                // 首连流程：安全码还没保存时直接放在连接按钮上方，不用去折叠配置里找
                if (keyInMain || key.isBlank()) {
                    OutlinedTextField(
                        value = key,
                        onValueChange = { key = it },
                        label = { Text(t("安全码（PC 设置页可复制，16 位）", "Security key (from PC settings)")) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        colors = mwbOutlinedFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        prefs.edit()
                            .putString("key", key.trim())
                            .putString("name", name.trim().ifEmpty { "Android" })
                            .apply()
                        keyInMain = false
                        onConnect()
                    },
                    enabled = pcs.isNotEmpty() && key.isNotBlank() &&
                        states.none {
                            it.value.second in listOf(MwbConnection.State.CONNECTING, MwbConnection.State.HANDSHAKING)
                        },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MwbColors.Accent, contentColor = MwbColors.OnAccent),
                ) {
                    Text(
                        when {
                            states.any { it.value.second == MwbConnection.State.HANDSHAKING } -> t("握手中…", "Handshaking…")
                            states.any { it.value.second == MwbConnection.State.CONNECTING } -> t("连接中…", "Connecting…")
                            pcs.isEmpty() -> t("先添加电脑", "Add a PC first")
                            else -> if (pcs.size > 1) t("连接全部（${pcs.size} 台）", "Connect all (${pcs.size})") else t("连 接", "Connect")
                        },
                        fontSize = 16.sp,
                    )
                }
            }
        }

        // 状态胶囊（多机汇总）
        val connected = states.count { it.value.second == MwbConnection.State.CONNECTED }
        val total = states.size
        val statusText = when {
            states.any { it.value.second == MwbConnection.State.HANDSHAKING } -> "正在握手认证…"
            states.any { it.value.second == MwbConnection.State.CONNECTING } -> "正在连接…"
            total > 0 && connected == total -> t("全部已连接（$connected/$total）", "All connected ($connected/$total)")
            connected > 0 -> t("已连接 $connected/$total，其余自动重试中…", "Connected $connected/$total · retrying…")
            states.isNotEmpty() -> states.entries
                .firstNotNullOfOrNull { ent ->
                    ent.value.third?.let { d -> "${ent.value.first}：${compactError(d)}" }
                } ?: t("未连接", "Not connected")
            else -> t("未连接", "Not connected")
        }
        val (dotColor, textColor) = when {
            states.any { it.value.second == MwbConnection.State.AUTH_FAILED } -> MwbColors.Danger to MwbColors.DangerSoft
            connected > 0 -> MwbColors.Success to MwbColors.SuccessSoft
            else -> MwbColors.TextMuted to MwbColors.TextSecondary
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MwbColors.SurfaceDeep,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = if (statusText.length > 40) Alignment.Top else Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .background(dotColor, CircleShape)
                        .padding(top = if (statusText.length > 40) 5.dp else 0.dp),
                )
                Spacer(modifier = Modifier.width(9.dp))
                Text(
                    statusText,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = textColor,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 配置编辑（折叠）
        AnimatedVisibility(visible = showConfig) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(t("手动添加电脑", "Add a PC manually"), fontSize = 12.sp, color = MwbColors.TextSecondary)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = manualIp,
                        onValueChange = { manualIp = it },
                        label = { Text(t("电脑 IP", "PC IP")) },
                        singleLine = true,
                        colors = mwbOutlinedFieldColors(),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = manualPort,
                        onValueChange = { manualPort = it.filter { c -> c.isDigit() } },
                        label = { Text(t("端口", "Port")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        colors = mwbOutlinedFieldColors(),
                        modifier = Modifier.weight(0.6f),
                    )
                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            val p = manualPort.toIntOrNull() ?: 15101
                            addPc(PcConfig(manualIp.trim(), p, "PC-" + manualIp.trim().substringAfterLast('.')))
                            manualIp = ""
                            manualPort = "15101"
                        },
                        enabled = manualIp.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = MwbColors.Accent, contentColor = MwbColors.OnAccent),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(t("添加", "Add"))
                    }
                }
                // 安全码已在主卡片展示时这里不重复出现
                if (!keyInMain && key.isNotBlank()) {
                    OutlinedTextField(
                        value = key,
                        onValueChange = { key = it },
                        label = { Text(t("安全码（PC 设置页可复制，16 位）", "Security key (from PC settings)")) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        colors = mwbOutlinedFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.filter { c -> c.code in 0x20..0x7E } },
                    label = { Text(t("设备名（ASCII，显示在电脑端）", "Device name (ASCII, shown on PC)")) },
                    singleLine = true,
                    colors = mwbOutlinedFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // 手机作为被控屏加入电脑矩阵
        PhoneNodeCard()

        // 使用说明（折叠）
        Text(
            if (showHelp) t("使用说明 ▴", "Guide ▴") else t("使用说明 ▾", "Guide ▾"),
            fontSize = 12.sp,
            color = MwbColors.TextSecondary,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp)
                .clickable(interactionSource = isrc, indication = null) { showHelp = !showHelp }
                .wrapContentHeight(Alignment.CenterVertically),
        )
        AnimatedVisibility(visible = showHelp) {
            Surface(shape = RoundedCornerShape(14.dp), color = MwbColors.SurfaceDeep) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(t("· 单指移动 · 点按=左键", "· 1 finger: move · tap: left"), fontSize = 12.sp, color = MwbColors.TextSecondary)
                    Text(t("· 双指点按=右键 · 三指点按=中键", "· 2-finger tap: right · 3-finger: middle"), fontSize = 12.sp, color = MwbColors.TextSecondary)
                    Text(t("· 双指滑动=滚轮 · 长按拖拽", "· 2-finger slide: wheel · hold: drag"), fontSize = 12.sp, color = MwbColors.TextSecondary)
                    Text(t("· 输入框打字直达电脑，自动回车", "· Type below → lands on PC, auto Enter"), fontSize = 12.sp, color = MwbColors.TextSecondary)
                    Text(t("· PC 端需 v2026.11.22.8+", "· PC needs v2026.11.22.8+"), fontSize = 12.sp, color = MwbColors.TextSecondary)
                    Text(t("· 指针找不到？快速左右甩动＝临时放大（PC 设置·指针页可开美化）", "· Lost the pointer? Quick shake = temporary zoom (styling in PC settings · Pointer)"), fontSize = 12.sp, color = MwbColors.TextSecondary)
                }
            }
        }
    }
}

// ------------------------------------------------------------------
// 触控板页：日常遥控态 + 本机被控态（两态主页）
// ------------------------------------------------------------------

@Composable
fun TouchpadScreen(
    currentTarget: String?,
    connectedCount: Int,
    totalCount: Int,
    machineChips: List<MwbMatrix.MachineChip>,
    chipsVersion: Int,
    detail: String?,
    matrix: MwbMatrix?,
    sender: InputSender,
    onDisconnect: () -> Unit,
    onSwitchMachine: (Int) -> Unit,
) {
    // 触控板使用期间保持屏幕常亮
    val activity = LocalContext.current as? android.app.Activity
    DisposableEffect(Unit) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    var inputValue by remember { mutableStateOf(TextFieldValue("")) }
    var fieldFocused by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("mwb", Context.MODE_PRIVATE) }
    val imm = remember {
        context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
    }
    val decorView = (context as? android.app.Activity)?.window?.decorView

    fun resummonIme() {
        if (fieldFocused) {
            decorView?.findFocus()?.let { imm?.restartInput(it) }
        }
        keyboard?.show()
    }

    // 附件直传：选完立即开始传输；传输期间打的文字会暂存，传完与电脑路径合成一条消息
    var attachProgress by remember { mutableStateOf<Pair<String, Float>?>(null) }
    var attachMessage by remember { mutableStateOf<String?>(null) }
    var committedText by remember { mutableStateOf<String?>(null) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val isrc = remember { MutableInteractionSource() }

    val pickAttachment = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val endpoint = matrix?.currentTargetEndpoint()
        if (endpoint == null) {
            attachMessage = t("✗ 未连接电脑，无法发送附件", "✗ Not connected — can't send attachments")
            return@rememberLauncherForActivityResult
        }
        val resolver = context.contentResolver
        val meta = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                Pair(
                    if (nameIdx >= 0) c.getString(nameIdx)?.takeIf { it.isNotEmpty() } ?: "附件" else "附件",
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx) else 0L,
                )
            } else {
                "附件" to 0L
            }
        } ?: ("附件" to 0L)
        val name = meta.first
        val sizeHint = maxOf(meta.second, 0L)

        attachProgress = name to 0f
        MwbFileSender.send(
            endpoint.first,
            endpoint.second + 2,
            name,
            {
                val size = if (sizeHint > 0) sizeHint else
                    resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                if (size <= 0) throw IOException("无法获取文件大小")
                size to (resolver.openInputStream(uri) ?: throw IOException("无法读取附件"))
            },
            { sent, total -> mainHandler.post { attachProgress = name to (sent.toFloat() / total) } },
            { ok, msg ->
                mainHandler.post {
                    attachProgress = null
                    val committed = committedText
                    committedText = null
                    val extra = inputValue.text
                    if (extra.isNotEmpty()) inputValue = TextFieldValue("")

                    if (!ok) {
                        attachMessage = t("✗ $name：$msg", "✗ $name: $msg")
                        val fallbackLines = listOfNotNull(committed, extra.takeIf { it.isNotBlank() })
                        fallbackLines.forEachIndexed { i2, line ->
                            if (i2 > 0) sender.shiftEnter()
                            sender.sendText(line)
                        }
                        if (fallbackLines.isNotEmpty()) {
                            sender.submitKey()
                        }
                    } else {
                        val isImg = isImageName(name)
                        val bigImage = isImg && sizeHint > IMAGE_CLIPBOARD_LIMIT
                        val msgLines = buildList {
                            if (!isImg || bigImage) {
                                add(t("📎 已传：下载\\无界鼠标手机端\\$name", "📎 Sent: Downloads\\无界鼠标手机端\\$name"))
                            }
                            committed?.takeIf { it.isNotBlank() }?.split('\n')?.forEach { add(it) }
                            extra.takeIf { it.isNotBlank() }?.split('\n')?.forEach { add(it) }
                        }
                        msgLines.forEachIndexed { i3, line ->
                            if (i3 > 0) sender.shiftEnter()
                            sender.sendText(line)
                        }
                        if (msgLines.size > 1 || committed != null || extra.isNotBlank()) {
                            sender.submitKey()
                        }
                    }
                }
            },
        )
    }

    fun sendNow() {
        val text = inputValue.text
        if (text.isEmpty()) return
        inputValue = TextFieldValue("")

        if (attachProgress != null) {
            committedText = (committedText?.plus("\n") ?: "") + text
            return
        }
        sender.sendText(text)
        sender.submitKey()
        focusManager.clearFocus()
    }

    val nodeHub = PhoneNodeHub
    var showNodeSettings by remember { mutableStateOf(false) }
    var showGestureHelp by remember { mutableStateOf(false) }
    var remotePanelExpanded by remember { mutableStateOf(!nodeHub.isActive) }
    LaunchedEffect(nodeHub.isActive) {
        remotePanelExpanded = !nodeHub.isActive
    }

    // 电脑尚未下发矩阵包时，用已连接电脑标签兜底填充前几格，避免首屏一片空白
    val effectiveSlots: List<String?> = if (nodeHub.matrixSlots.any { !it.isNullOrBlank() }) {
        nodeHub.matrixSlots
    } else {
        List(4) { i -> machineChips.getOrNull(i)?.label }
    }
    val targetId = matrix?.currentTargetId ?: 0
    val oneRow = if (nodeHub.matrixSlots.any { !it.isNullOrBlank() }) nodeHub.matrixOneRow else false
    val currentTargetName = currentTarget?.takeIf { it.isNotEmpty() } ?: "…"
    val remoteVisible = !nodeHub.isActive || remotePanelExpanded

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MwbColors.Bg)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        // 顶栏：连接状态 + 当前目标 + 断开
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .background(if (connectedCount > 0) MwbColors.Success else MwbColors.Warning, CircleShape),
            )
            Spacer(modifier = Modifier.width(9.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    currentTargetName,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MwbColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when {
                        nodeHub.isActive -> t("本机正被电脑光标控制", "This phone is controlled by PC cursor")
                        connectedCount > 0 -> t("正在遥控 · $connectedCount 台在线", "Remote · $connectedCount online")
                        else -> t("连接中…", "Connecting…")
                    },
                    fontSize = 11.sp,
                    color = if (nodeHub.isActive) MwbColors.AccentSoft else if (connectedCount > 0) MwbColors.SuccessSoft else MwbColors.Warning,
                )
            }
            OutlinedButton(
                onClick = onDisconnect,
                shape = RoundedCornerShape(MwbRadius.Control),
                border = BorderStroke(1.dp, MwbColors.BorderStrong),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MwbColors.TextSecondary),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 36.dp),
            ) {
                Text(t("断开", "Disconnect"), fontSize = 12.sp)
            }
        }

        detail?.let {
            Text(
                it,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = MwbColors.Warning,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }

        // 本机被控醒目横幅：日常被控态显示完整快捷面板，展开遥控触控板时保留精简版（始终可一键切回）
        if (nodeHub.isActive) {
            ActiveNodeBanner(
                compact = remotePanelExpanded,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            )
        }

        if (remoteVisible) {
            // 矩阵缩略卡：点电脑格切遥控目标，点手机格进被控设置
            MwbCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("矩阵布局", "Matrix layout"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MwbColors.TextSecondary)
                        Spacer(modifier = Modifier.weight(1f))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MwbColors.SurfaceVariant,
                            modifier = Modifier
                                .heightIn(min = 30.dp)
                                .clickable { showNodeSettings = true },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .background(
                                            when {
                                                nodeHub.isActive -> MwbColors.Accent
                                                !nodeHub.enabled -> MwbColors.TextMuted
                                                !nodeHub.a11yReady || !nodeHub.overlayReady -> MwbColors.Warning
                                                else -> MwbColors.Success
                                            },
                                            CircleShape,
                                        ),
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(t("被控设置", "Node setup"), fontSize = 11.sp, color = MwbColors.TextSecondary)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    MatrixLayoutGrid(
                        slots = effectiveSlots,
                        oneRow = oneRow,
                        currentTargetId = targetId,
                        machineIdForName = { name -> matrix?.machineIdForPeerName(name) ?: 0 },
                        onSelectPc = { id -> onSwitchMachine(id) },
                        onPhoneSlotClick = { showNodeSettings = true },
                        compact = true,
                    )
                }
            }

            if (nodeHub.isActive) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                ) {
                    Text(
                        t("下方触控板遥控电脑目标（非本机）", "Touchpad below controls the PC target, not this phone"),
                        fontSize = 10.sp,
                        color = MwbColors.TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        t("收起触控板", "Hide touchpad"),
                        fontSize = 11.sp,
                        color = MwbColors.Accent,
                        modifier = Modifier
                            .clickable { remotePanelExpanded = false }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            // 触控区
            TouchpadSurface(
                sender = sender,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                onShowHelp = { showGestureHelp = true },
            )

            // 快捷键行
            KeyToolbar(
                sender = sender,
                prefs = prefs,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )

            attachProgress?.let { (name, frac) ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                ) {
                    Text(
                        t("发送 $name ·", "Sending $name ·") + " ${(frac * 100).roundToInt()}%",
                        fontSize = 12.sp,
                        color = MwbColors.TextSecondary,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { frac },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp),
                        color = MwbColors.Accent,
                        trackColor = MwbColors.Border,
                    )
                }
            }
            attachMessage?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(MwbRadius.Control),
                    color = if (msg.startsWith("✓")) Color(0xFF12261A) else Color(0xFF2A1518),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                        .clickable(interactionSource = isrc, indication = null) { attachMessage = null },
                ) {
                    Text(
                        msg,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = if (msg.startsWith("✓")) MwbColors.SuccessSoft else MwbColors.DangerSoft,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            // 一体化输入条：附件 + BasicTextField（无默认 280dp 最小宽度，占位符不再被挤断）+ 发送钮
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MwbColors.SurfaceDeep,
                border = BorderStroke(1.dp, MwbColors.Border),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .clickable(
                        interactionSource = isrc,
                        indication = null,
                    ) { focusRequester.requestFocus(); resummonIme() },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                ) {
                    IconButton(onClick = { pickAttachment.launch("*/*") }) {
                        Text("📎", fontSize = 18.sp)
                    }
                    BasicTextField(
                        value = inputValue,
                        onValueChange = { inputValue = it },
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp, vertical = 10.dp)
                            .focusRequester(focusRequester)
                            .onFocusChanged { fieldFocused = it.isFocused }
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    resummonIme()
                                }
                            },
                        textStyle = TextStyle(color = MwbColors.TextPrimary, fontSize = 15.sp),
                        singleLine = true,
                        cursorBrush = SolidColor(MwbColors.Accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { sendNow() }),
                        decorationBox = { innerTextField ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (inputValue.text.isEmpty()) {
                                    Text(
                                        t("输入文字，回车发到电脑…", "Type for PC…"),
                                        color = MwbColors.TextMuted,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                innerTextField()
                            }
                        },
                    )
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .background(
                                if (inputValue.text.isNotEmpty()) MwbColors.Accent else MwbColors.SurfaceVariant,
                                CircleShape,
                            )
                            .clickable(enabled = inputValue.text.isNotEmpty()) { sendNow() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "➤",
                            fontSize = 18.sp,
                            color = if (inputValue.text.isNotEmpty()) MwbColors.OnAccent else MwbColors.TextMuted,
                        )
                    }
                }
            }
        } else {
            // 本机被控态主面板：不占满屏触控板，聚焦本机状态、灵敏度与快捷操作
            LocalControlledPanel(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                slots = effectiveSlots,
                oneRow = oneRow,
                onOpenNodeSettings = { showNodeSettings = true },
                onExpandTouchpad = { remotePanelExpanded = true },
            )
        }
    }

    if (showNodeSettings) {
        PhoneNodeSettingsDialog(onDismiss = { showNodeSettings = false })
    }
    if (showGestureHelp) {
        GestureHelpDialog(onDismiss = { showGestureHelp = false })
    }
}

@Composable
private fun ActiveNodeBanner(compact: Boolean, modifier: Modifier = Modifier) {
    val hub = PhoneNodeHub
    val notice = hub.statusText.takeIf {
        it.isNotBlank() && !it.startsWith("鼠标已在本机") && !it.startsWith("已切")
    }

    MwbCard(
        modifier = modifier.fillMaxWidth(),
        color = MwbColors.Accent.copy(alpha = 0.14f),
        borderColor = MwbColors.Accent,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("电脑光标已进入本机", "PC cursor is on this phone"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MwbColors.TextPrimary)
                        if (hub.controllerName.isNotBlank()) {
                            Text(
                                " · " + t("来自 ", "from ") + hub.controllerName,
                                fontSize = 11.sp,
                                color = MwbColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Text(
                        notice ?: t("滑出屏幕边缘即可切回电脑，也可点右侧按钮", "Push cursor past screen edge to return, or tap button"),
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = MwbColors.TextSecondary,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(MwbRadius.Control),
                    color = MwbColors.Accent,
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .clickable { PhoneNodeController.exitToController() },
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(t("切回电脑", "To PC"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MwbColors.OnAccent)
                    }
                }
            }

            if (!compact) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    LocalActionChip(t("← 返回", "← Back"), Modifier.weight(1f)) { performPhoneGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) }
                    LocalActionChip(t("⌂ 桌面", "⌂ Home"), Modifier.weight(1f)) { performPhoneGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }
                    LocalActionChip(t("▣ 任务", "▣ Tasks"), Modifier.weight(1f)) { performPhoneGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS) }
                    LocalActionChip(t("≡ 通知", "≡ Alerts"), Modifier.weight(1f)) { performPhoneGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) }
                }
            }
        }
    }
}

private fun performPhoneGlobalAction(action: Int) {
    PhoneNodeAccessibilityService.instance?.performGlobalAction(action)
}

@Composable
private fun LocalActionChip(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(MwbRadius.Control),
        color = MwbColors.SurfaceDeep,
        border = BorderStroke(1.dp, MwbColors.BorderStrong),
        modifier = modifier
            .heightIn(min = 44.dp)
            .clickable { onClick() },
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp)) {
            Text(label, fontSize = 12.sp, color = MwbColors.TextPrimary, maxLines = 1)
        }
    }
}

@Composable
private fun LocalControlledPanel(
    modifier: Modifier = Modifier,
    slots: List<String?>,
    oneRow: Boolean,
    onOpenNodeSettings: () -> Unit,
    onExpandTouchpad: () -> Unit,
) {
    val hub = PhoneNodeHub
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MwbCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(t("本机被控面板", "Local control panel"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MwbColors.TextPrimary)
                Text(
                    t(
                        "电脑鼠标正在操作这台手机：橘猫光标即电脑指针，可直接点击、拖动、打字。本页按钮直接作用于本机，不会抢电脑焦点。",
                        "PC mouse is controlling this phone (cat cursor). Buttons here act locally on the phone.",
                    ),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MwbColors.TextSecondary,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    LocalBigAction(t("返回 Back", "Back"), Modifier.weight(1f)) { performPhoneGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) }
                    LocalBigAction(t("桌面 Home", "Home"), Modifier.weight(1f)) { performPhoneGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    LocalBigAction(t("最近任务", "Recents"), Modifier.weight(1f)) { performPhoneGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS) }
                    LocalBigAction(t("通知栏", "Notifications"), Modifier.weight(1f)) { performPhoneGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) }
                }

                // 灵敏度边用边调
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("电脑光标在本机的灵敏度", "Pointer sensitivity on this phone"), fontSize = 12.sp, color = MwbColors.TextPrimary, modifier = Modifier.weight(1f))
                        Text("${(hub.sensitivity * 100).toInt()}%", fontSize = 12.sp, color = MwbColors.AccentSoft)
                    }
                    androidx.compose.material3.Slider(
                        value = hub.sensitivity,
                        onValueChange = { hub.updateSensitivity(it) },
                        valueRange = 0.4f..2.5f,
                        colors = mwbSliderColors(),
                    )
                }
            }
        }

        MwbCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("在矩阵中的位置", "Position in matrix"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MwbColors.TextSecondary)
                MatrixLayoutGrid(
                    slots = slots,
                    oneRow = oneRow,
                    currentTargetId = 0,
                    machineIdForName = { name -> MwbMatrixHub.matrix?.machineIdForPeerName(name) ?: 0 },
                    onPhoneSlotClick = onOpenNodeSettings,
                    compact = true,
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(MwbRadius.Control),
            color = MwbColors.Surface,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { onOpenNodeSettings() },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Text(
                    if (!hub.a11yReady || !hub.overlayReady) {
                        t("权限待开启 · 被控设置与权限", "Permissions needed · Node settings")
                    } else {
                        t("被控权限与灵敏度设置", "Permissions & node settings")
                    },
                    fontSize = 13.sp,
                    color = if (!hub.a11yReady || !hub.overlayReady) MwbColors.Warning else MwbColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                Text("›", fontSize = 18.sp, color = MwbColors.TextMuted)
            }
        }

        Button(
            onClick = onExpandTouchpad,
            shape = RoundedCornerShape(MwbRadius.Control),
            colors = ButtonDefaults.buttonColors(containerColor = MwbColors.SurfaceVariant, contentColor = MwbColors.TextPrimary),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
        ) {
            Text(t("展开触控板（遥控其它电脑）", "Show touchpad (control PC)"), fontSize = 13.sp)
        }
        Spacer(modifier = Modifier.height(4.dp))
    }
}

@Composable
private fun LocalBigAction(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(MwbRadius.Control),
        color = MwbColors.SurfaceDeep,
        border = BorderStroke(1.dp, MwbColors.BorderStrong),
        modifier = modifier
            .heightIn(min = 56.dp)
            .clickable { onClick() },
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp)) {
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MwbColors.TextPrimary, maxLines = 1)
        }
    }
}

@Composable
private fun GestureHelpDialog(onDismiss: () -> Unit) {
    val items = listOf(
        t("单指移动", "1-finger move") to t("移动电脑光标", "Move PC cursor"),
        t("单指点按", "Single tap") to t("左键点击", "Left click"),
        t("双指点按", "2-finger tap") to t("右键点击", "Right click"),
        t("三指点按", "3-finger tap") to t("中键点击", "Middle click"),
        t("双指滑动", "2-finger slide") to t("滚动页面（自然滚动方向）", "Scroll (natural direction)"),
        t("长按后拖动", "Hold & drag") to t("拖拽窗口 / 框选内容", "Drag window / select text"),
        t("按住再落一指", "2nd finger while held") to t("长按中落第二指 = 右键点击", "Right-click during hold"),
        t("快速左右甩动", "Quick L-R shake") to t("电脑指针临时放大（电脑端指针页开启）", "Temporarily zoom PC pointer (enable on PC)"),
        t("快捷键长按", "Hold shortcut") to t("拖动调整按键顺序；右侧「⋯」增删按键", "Drag to reorder · 「⋯」 for full editor"),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(t("知道了", "Got it"), color = MwbColors.Accent) }
        },
        title = { Text(t("触控手势说明", "Touchpad gestures"), fontSize = 16.sp, color = MwbColors.TextPrimary) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items.forEach { (k, v) ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(k, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MwbColors.AccentSoft, modifier = Modifier.width(96.dp))
                        Text(v, fontSize = 12.sp, lineHeight = 17.sp, color = MwbColors.TextPrimary, modifier = Modifier.weight(1f))
                    }
                }
            }
        },
        containerColor = MwbColors.Surface,
        titleContentColor = MwbColors.TextPrimary,
        textContentColor = MwbColors.TextPrimary,
    )
}

// ------------------------------------------------------------------
// 触控板手势
// ------------------------------------------------------------------

// 点按容差与长按阈值不写死，跟系统的 ViewConfiguration 走（随屏幕密度和无障碍设置变化）。
private const val SCROLL_STEP_PX = 48f
private const val TWO_FINGER_TAP_MAX_MS = 600L

private class GestureState {
    var downTime = 0L
    var downPos = Offset.Zero
    var moved = 0f
    var dragging = false
    var ended = false
    var multiTouch = false
    var consumed = false
    var streaming = false
    var resX = 0f
    var resY = 0f
}

@Composable
fun TouchpadSurface(
    sender: InputSender,
    modifier: Modifier = Modifier,
    onShowHelp: (() -> Unit)? = null,
) {
    val handler = remember { Handler(Looper.getMainLooper()) }
    var touchPoint by remember { mutableStateOf<Offset?>(null) }

    Box(
        modifier = modifier
            .background(
                Brush.verticalGradient(listOf(MwbColors.Surface, MwbColors.Bg)),
                RoundedCornerShape(18.dp),
            )
            .border(1.dp, MwbColors.Border, RoundedCornerShape(18.dp))
            .padding(4.dp),
    ) {
        // 手势层（接收触摸）——手势判定逻辑与原版保持一致
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(sender) {
                    val slop = viewConfiguration.touchSlop
                    val longPressMs = viewConfiguration.longPressTimeoutMillis

                    awaitEachGesture {
                        val st = GestureState()
                        val down = awaitFirstDown(requireUnconsumed = false)
                        st.downTime = down.uptimeMillis
                        st.downPos = down.position
                        var maxPointers = 1
                        var scrollAccX = 0f
                        var scrollAccY = 0f
                        var lastCentroid: Offset? = null

                        fun sendPending() {
                            val mx = st.resX.roundToInt()
                            val my = st.resY.roundToInt()
                            st.resX -= mx
                            st.resY -= my
                            if (mx != 0 || my != 0) sender.addMove(mx, my)
                        }

                        val longPressCheck = Runnable {
                            if (!st.ended && !st.dragging && !st.multiTouch && st.moved <= slop) {
                                st.dragging = true
                                sendPending()
                                sender.flushMoves()
                                sender.leftDown()
                            }
                        }
                        handler.postDelayed(longPressCheck, longPressMs)

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.size > maxPointers) {
                                    maxPointers = pressed.size
                                }

                                if (pressed.isEmpty()) {
                                    st.ended = true
                                    touchPoint = null
                                    val duration = event.changes.maxOf { it.uptimeMillis } - st.downTime
                                    when {
                                        st.dragging -> sender.leftUp()
                                        st.consumed -> Unit
                                        st.multiTouch && maxPointers >= 3 && st.moved <= slop -> sender.middleClick()
                                        st.multiTouch && maxPointers == 2 && st.moved <= slop && duration < TWO_FINGER_TAP_MAX_MS -> sender.rightClick()
                                        !st.multiTouch && maxPointers == 1 && st.moved <= slop -> sender.leftClick()
                                    }
                                    return@awaitEachGesture
                                }

                                if (pressed.size >= 2) {
                                    if (!st.multiTouch) {
                                        st.multiTouch = true
                                        handler.removeCallbacks(longPressCheck)
                                        if (st.dragging) {
                                            sender.leftUp()
                                            st.dragging = false
                                            sender.rightClick()
                                            st.consumed = true
                                        }
                                    }
                                    val cx = pressed.map { it.position.x }.average().toFloat()
                                    val cy = pressed.map { it.position.y }.average().toFloat()
                                    val centroid = Offset(cx, cy)
                                    val last = lastCentroid ?: centroid
                                    lastCentroid = centroid
                                    touchPoint = centroid
                                    val ddx = centroid.x - last.x
                                    val ddy = centroid.y - last.y
                                    if (ddx * ddx + ddy * ddy > 9f) st.moved += 3f
                                    scrollAccX += ddx
                                    scrollAccY += ddy
                                    if (abs(scrollAccX) >= SCROLL_STEP_PX) {
                                        val n = (scrollAccX / SCROLL_STEP_PX).roundToInt()
                                        sender.wheel(-n, horizontal = true)
                                        scrollAccX -= n * SCROLL_STEP_PX
                                        st.moved += slop
                                    }
                                    if (abs(scrollAccY) >= SCROLL_STEP_PX) {
                                        val n = (scrollAccY / SCROLL_STEP_PX).roundToInt()
                                        sender.wheel(n, horizontal = false)
                                        scrollAccY -= n * SCROLL_STEP_PX
                                        st.moved += slop
                                    }
                                    pressed.forEach { it.consume() }
                                } else {
                                    val c = pressed[0]
                                    touchPoint = c.position
                                    val delta = c.positionChange()
                                    if (delta != Offset.Zero) {
                                        c.consume()
                                        st.resX += delta.x
                                        st.resY += delta.y
                                        st.moved = max(st.moved, (c.position - st.downPos).getDistance())

                                        if (st.streaming || st.dragging || st.moved > slop) {
                                            st.streaming = true
                                            sendPending()
                                        }
                                    }
                                }
                            }
                        } finally {
                            st.ended = true
                            touchPoint = null
                            handler.removeCallbacks(longPressCheck)
                            sender.cancelMoves()
                        }
                    }
                },
        )

        // 触摸涟漪（纯视觉层，不拦截触摸）
        Canvas(modifier = Modifier.matchParentSize()) {
            touchPoint?.let { p ->
                drawCircle(MwbColors.Accent.copy(alpha = 0.10f), radius = 150f, center = p)
                drawCircle(MwbColors.Accent.copy(alpha = 0.30f), radius = 36f, center = p)
                drawCircle(MwbColors.AccentSoft.copy(alpha = 0.85f), radius = 5f, center = p)
            }
        }

        // 中央干净水印：触摸时自动淡出，不挡视线、不堆低对比度小字
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("⌖", fontSize = 42.sp, color = MwbColors.BorderStrong.copy(alpha = if (touchPoint != null) 0.35f else 0.9f))
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                t("单指移动 · 点按左键", "Move · tap to click"),
                fontSize = 12.sp,
                color = MwbColors.TextSecondary.copy(alpha = if (touchPoint != null) 0.25f else 0.85f),
                maxLines = 1,
            )
        }

        // 底部胶囊提示：高可读文字 + 衬底胶囊，单行不截断
        Surface(
            shape = RoundedCornerShape(50),
            color = MwbColors.SurfaceDeep.copy(alpha = 0.88f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp),
        ) {
            Text(
                t("双指滚动 · 双指点按右键 · 长按拖拽", "2-finger scroll · 2-tap right-click · hold to drag"),
                fontSize = 11.sp,
                color = MwbColors.TextSecondary,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }

        // 右上角手势说明入口
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .size(36.dp)
                .background(MwbColors.SurfaceDeep, CircleShape)
                .border(1.dp, MwbColors.BorderStrong, CircleShape)
                .clickable { onShowHelp?.invoke() },
        ) {
            Text("?", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MwbColors.AccentSoft)
        }
    }
}
