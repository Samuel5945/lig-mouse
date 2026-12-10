package com.samuel5945.mwbmobile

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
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
            MaterialTheme(darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AppRoot()
                }
            }
        }
    }
}

// ------------------------------------------------------------------
// PC 列表持久化（多机矩阵的成员表，存 prefs 的 "pcs" JSON 数组）
// ------------------------------------------------------------------

private fun loadPcs(prefs: android.content.SharedPreferences): List<PcConfig> {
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
        MwbConnection.State.CONNECTED -> Color(0xFF66BB6A)
        MwbConnection.State.CONNECTING, MwbConnection.State.HANDSHAKING -> Color(0xFFFFB74D)
        MwbConnection.State.AUTH_FAILED -> Color(0xFFEF5350)
        else -> Color(0xFF78819A)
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
                Text(t("无界鼠标", "Boundless Mouse"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFDCE3F2))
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
        Surface(shape = RoundedCornerShape(18.dp), color = Color(0xFF171E30), modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("目标电脑", "Target PC"), fontSize = 12.sp, color = Color(0xFF6F7A92))
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        if (discovering) t("搜索中…", "Searching…") else t("自动发现", "Discover"),
                        fontSize = 12.sp,
                        color = if (discovering) Color(0xFF6F7A92) else MaterialTheme.colorScheme.primary,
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
                    Text(t("尚未添加电脑：点「自动发现」，或在下方配置里手动添加", "No PCs yet: tap Discover, or add one below"), fontSize = 12.sp, color = Color(0xFF8A93A8))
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
                                    Text(pc.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFDCE3F2))
                                    Text("${pc.ip}:${pc.port}", fontSize = 11.sp, color = Color(0xFF8A93A8))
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
                Text(t("设备名：$name", "Device name: $name"), fontSize = 12.sp, color = Color(0xFF8A93A8))

                // 发现结果（已保存的不再重复展示，列表就在上方）
                if (discovering) {
                    Text(t("正在搜索同网段电脑…", "Searching the LAN…"), fontSize = 12.sp, color = Color(0xFF8A93A8))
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
                                            .background(Color(0xFF66BB6A), CircleShape),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(pc.name, fontSize = 14.sp, color = Color(0xFFDCE3F2))
                                        Text("${pc.ip}:${pc.port}", fontSize = 11.sp, color = Color(0xFF8A93A8))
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
                            color = Color(0xFF8A93A8),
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
            states.any { it.value.second == MwbConnection.State.AUTH_FAILED } -> Color(0xFFEF5350) to Color(0xFFEF9A9A)
            connected > 0 -> Color(0xFF66BB6A) to Color(0xFF9CCC9E)
            else -> Color(0xFF78819A) to Color(0xFF8A93A8)
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF121726),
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
                Text(t("手动添加电脑", "Add a PC manually"), fontSize = 12.sp, color = Color(0xFF6F7A92))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = manualIp,
                        onValueChange = { manualIp = it },
                        label = { Text(t("电脑 IP", "PC IP")) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = manualPort,
                        onValueChange = { manualPort = it.filter { c -> c.isDigit() } },
                        label = { Text(t("端口", "Port")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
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
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.filter { c -> c.code in 0x20..0x7E } },
                    label = { Text(t("设备名（ASCII，显示在电脑端）", "Device name (ASCII, shown on PC)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // 使用说明（折叠）
        Text(
            if (showHelp) t("使用说明 ▴", "Guide ▴") else t("使用说明 ▾", "Guide ▾"),
            fontSize = 12.sp,
            color = Color(0xFF6F7A92),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(interactionSource = isrc, indication = null) { showHelp = !showHelp },
        )
        AnimatedVisibility(visible = showHelp) {
            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF121726)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(t("· 单指移动 · 点按=左键", "· 1 finger: move · tap: left"), fontSize = 12.sp, color = Color(0xFF8A93A8))
                    Text(t("· 双指点按=右键 · 三指点按=中键", "· 2-finger tap: right · 3-finger: middle"), fontSize = 12.sp, color = Color(0xFF8A93A8))
                    Text(t("· 双指滑动=滚轮 · 长按拖拽", "· 2-finger slide: wheel · hold: drag"), fontSize = 12.sp, color = Color(0xFF8A93A8))
                    Text(t("· 输入框打字直达电脑，自动回车", "· Type below → lands on PC, auto Enter"), fontSize = 12.sp, color = Color(0xFF8A93A8))
                    Text(t("· PC 端需 v2026.11.22.8+", "· PC needs v2026.11.22.8+"), fontSize = 12.sp, color = Color(0xFF8A93A8))
                    Text(t("· 指针找不到？快速左右甩动＝临时放大（PC 设置·指针页可开美化）", "· Lost the pointer? Quick shake = temporary zoom (styling in PC settings · Pointer)"), fontSize = 12.sp, color = Color(0xFF8A93A8))
                }
            }
        }
    }
}

// ------------------------------------------------------------------
// 触控板页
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
    val imm = remember {
        context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
    }
    val decorView = (context as? android.app.Activity)?.window?.decorView

    // 幽灵态自愈：WeType 等厂商输入法的「发送」键是自有按钮，按下后键盘自收但字段
    // 焦点仍在，系统与输入法对「显示中」的认知失步，再点输入框不会重新弹起。
    // 处理：字段已有焦点时，落点瞬间强制重绑 InputConnection（restartInput）并重新唤起。
    fun resummonIme() {
        if (fieldFocused) {
            decorView?.findFocus()?.let { imm?.restartInput(it) }
        }
        keyboard?.show()
    }

    // 附件直传：选完立即开始传输；传输期间打的文字会暂存，传完与电脑路径合成一条消息
    var attachProgress by remember { mutableStateOf<Pair<String, Float>?>(null) }
    // 完成/失败提示：持久显示（带电脑保存路径），点一下才清掉
    var attachMessage by remember { mutableStateOf<String?>(null) }
    // 传输期间按 ➤ 暂存的文字：传完随路径一起注入
    var committedText by remember { mutableStateOf<String?>(null) }
    // 附件回调统一回主线程写 Compose 状态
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

        // 选完立即开始传输，不等发送。所有 Compose 状态写一律 post 回主线程
        attachProgress = name to 0f
        MwbFileSender.send(
            endpoint.first,
            endpoint.second + 2, // 文件端口 = 主控端口 + 2（PC 端 PhoneFileServer）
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
                    // 传输期间又打的新文字一并带上
                    val extra = inputValue.text
                    if (extra.isNotEmpty()) inputValue = TextFieldValue("")

                    if (!ok) {
                        attachMessage = t("✗ $name：$msg", "✗ $name: $msg")
                        // 传失败：文字兜底照发，不丢输入
                        val fallbackLines = listOfNotNull(committed, extra.takeIf { it.isNotBlank() })
                        fallbackLines.forEachIndexed { i2, line ->
                            if (i2 > 0) sender.shiftEnter()
                            sender.sendText(line)
                        }
                        if (fallbackLines.isNotEmpty()) {
                            sender.tapKey(MwbProtocol.VK_RETURN)
                        }
                    } else {
                        // 小图：PC 端已粘贴本体（无路径）；大图（>8MB）与视频/文件：注入电脑路径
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
                            sender.tapKey(MwbProtocol.VK_RETURN)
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
            // 附件传输中：暂存文字，传完与电脑路径合并成一条消息
            committedText = (committedText?.plus("\n") ?: "") + text
            return
        }
        sender.sendText(text)
        sender.tapKey(MwbProtocol.VK_RETURN)
        focusManager.clearFocus()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            // 状态栏/手势条/键盘 insets：沉浸式下由 insets 避让接管（decorFits 已关闭）
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        // 顶栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(
                        if (connectedCount > 0) Color(0xFF66BB6A) else Color(0xFFFFB74D),
                        CircleShape,
                    ),
            )
            Spacer(modifier = Modifier.width(9.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    currentTarget?.takeIf { it.isNotEmpty() } ?: "…",
                    fontSize = 14.sp,
                    color = Color(0xFFDCE3F2),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (connectedCount > 0) t("正在控制 · $connectedCount/$totalCount", "Controlling · $connectedCount/$totalCount") else t("连接中…", "Connecting…"),
                    fontSize = 11.sp,
                    color = if (connectedCount > 0) Color(0xFF66BB6A) else Color(0xFFFFB74D),
                )
            }
            OutlinedButton(onClick = onDisconnect) { Text(t("断开", "Disconnect")) }
        }

        detail?.let {
            Text(it, fontSize = 12.sp, color = Color(0xFFFFB74D), modifier = Modifier.padding(horizontal = 16.dp))
        }

        // 机器切换 chips（矩阵中有多台时显示）
        if (machineChips.size > 1) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(machineChips.size) { i ->
                    val chip = machineChips[i]
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (chip.isCurrent) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                        } else {
                            Color(0xFF121726)
                        },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clickable { onSwitchMachine(chip.machineId) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(
                                        if (chip.isCurrent) MaterialTheme.colorScheme.primary else Color(0xFF78819A),
                                        CircleShape,
                                    ),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                chip.label,
                                fontSize = 13.sp,
                                color = if (chip.isCurrent) Color(0xFFDCE3F2) else Color(0xFF8A93A8),
                            )
                        }
                    }
                }
            }
        }

        // 触控区
        TouchpadSurface(
            sender = sender,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )

        // 快捷键行
        val haptic = LocalHapticFeedback.current
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val keys = listOf(
                t("剪切", "Cut") to { sender.ctrlPlus(MwbProtocol.VK_X) },  // keep zh label fallback
                t("复制", "Copy") to { sender.ctrlPlus(MwbProtocol.VK_C) },
                t("粘贴", "Paste") to { sender.ctrlPlus(MwbProtocol.VK_V) },
                t("全选", "Select all") to { sender.ctrlPlus(MwbProtocol.VK_A) },
                "Esc" to { sender.tapKey(MwbProtocol.VK_ESCAPE, false) },
                "Del" to { sender.tapKey(MwbProtocol.VK_DELETE, true) },
                "⏎" to { sender.tapKey(MwbProtocol.VK_RETURN, false) },
                "⌫" to { sender.tapKey(MwbProtocol.VK_BACK, false) },
                "Home" to { sender.tapKey(MwbProtocol.VK_HOME, true) },
                "End" to { sender.tapKey(MwbProtocol.VK_END, true) },
                "Tab" to { sender.tapKey(MwbProtocol.VK_TAB, false) },
                "←" to { sender.tapKey(MwbProtocol.VK_LEFT, true) },
                "↑" to { sender.tapKey(MwbProtocol.VK_UP, true) },
                "↓" to { sender.tapKey(MwbProtocol.VK_DOWN, true) },
                "→" to { sender.tapKey(MwbProtocol.VK_RIGHT, true) },
            )
            items(keys.size) { i ->
                val (label, action) = keys[i]
                OutlinedButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        action()
                    },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(label, fontSize = 14.sp)
                }
            }
        }

        // 附件传输进度/结果
        attachProgress?.let { (name, frac) ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
            ) {
                Text(
                    t("发送 $name ·", "Sending $name ·") + " ${(frac * 100).roundToInt()}%",
                    fontSize = 12.sp,
                    color = Color(0xFF8A93A8),
                )
                Spacer(modifier = Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { frac },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp),
                )
            }
        }
        // 发送结果（持久显示：选择器回来后也能看到路径，点一下清掉）
        attachMessage?.let { msg ->
            Surface(
                shape = RoundedCornerShape(12.dp),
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
                    color = if (msg.startsWith("✓")) Color(0xFF9CCC9E) else Color(0xFFEF9A9A),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }

        // 一体化输入条：📎 附件 + 输入框 + ➤ 圆形发送钮
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = Color(0xFF121726),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .clickable(
                    interactionSource = isrc,
                    indication = null,
                ) { focusRequester.requestFocus(); resummonIme() },
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            ) {
                IconButton(onClick = { pickAttachment.launch("*/*") }) {
                    Text("📎", fontSize = 20.sp)
                }
                TextField(
                    value = inputValue,
                    onValueChange = { inputValue = it },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester)
                        .onFocusChanged { fieldFocused = it.isFocused }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                // 落点即自愈：无论字段是否已有焦点，触摸瞬间先尝试恢复 IME
                                awaitFirstDown(requireUnconsumed = false)
                                resummonIme()
                            }
                        },
                    placeholder = { Text(t("在此打字，发送到电脑…", "Type for the PC…"), color = Color(0xFF6F7A92), maxLines = 1) },
                    shape = RoundedCornerShape(22.dp),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { sendNow() }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = MaterialTheme.colorScheme.primary,
                        focusedTextColor = Color(0xFFDCE3F2),
                        unfocusedTextColor = Color(0xFFDCE3F2),
                    ),
                )
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(
                            if (inputValue.text.isNotEmpty()) MaterialTheme.colorScheme.primary else Color(0xFF2A3350),
                            CircleShape,
                        )
                        .clickable(enabled = inputValue.text.isNotEmpty()) { sendNow() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "➤",
                        fontSize = 20.sp,
                        color = if (inputValue.text.isNotEmpty()) Color(0xFF171E30) else Color(0xFF78819A),
                    )
                }
            }
        }
    }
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
    // 离落点的距离（取过程最大值），不是逐帧位移的累加：手指落下/抬起时的抖动顶不过容差
    var moved = 0f
    var dragging = false
    var ended = false
    var multiTouch = false
    // 本次手势已经发过点击（长按中落第二指的右键），抬起时不再补发
    var consumed = false
    // 移动死区：没出容差之前位移先攒在这里（浮点），不发给电脑
    var streaming = false
    var resX = 0f
    var resY = 0f
}

@Composable
fun TouchpadSurface(sender: InputSender, modifier: Modifier = Modifier) {
    val handler = remember { Handler(Looper.getMainLooper()) }
    var touchPoint by remember { mutableStateOf<Offset?>(null) }

    Box(
        modifier = modifier
            .background(
                Brush.verticalGradient(listOf(Color(0xFF171D2E), Color(0xFF0F1420))),
                RoundedCornerShape(20.dp),
            )
            .border(1.dp, Color(0xFF2A3350), RoundedCornerShape(20.dp))
            .padding(4.dp),
    ) {
        // 手势层（接收触摸）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(sender) {
                    // 容差是已按屏幕密度换算的像素值（默认 8dp）；长按阈值默认 400ms，是点按与拖拽的唯一分界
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

                        // 把攒下的位移取整发出，小数留给下一帧：慢速拖动不会因逐帧取整被吃掉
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
                                sendPending() // 容差内的位移在按下前补上，指针跟上手指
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
                                        // 单指没拖拽、没出容差就是点按。按得久的由长按分支转成拖拽，
                                        // 这里不再卡时长，点按与长按之间不留「既不点也不拖」的空档
                                        !st.multiTouch && maxPointers == 1 && st.moved <= slop -> sender.leftClick()
                                    }
                                    return@awaitEachGesture
                                }

                                if (pressed.size >= 2) {
                                    if (!st.multiTouch) {
                                        st.multiTouch = true
                                        handler.removeCallbacks(longPressCheck)
                                        if (st.dragging) {
                                            // 按压点按（真实触控板标准手势）：长按中落下第二指 = 右键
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
                                    if (ddx * ddx + ddy * ddy > 9f) st.moved += 3f // 微动不算，多指位移计入
                                    scrollAccX += ddx
                                    scrollAccY += ddy
                                    // 自然滚动（内容跟手指走），与 Windows 精密触控板
                                    // ScrollDirection=0「向下移动时向下滚动」一致：
                                    // 手指下移 → 内容下移 → 纵向滚轮取正；手指右移 → 内容右移 → 横向取负。
                                    // 之前两轴都按传统滚轮方向发，跟笔记本触控板正好相反。
                                    if (abs(scrollAccX) >= SCROLL_STEP_PX) {
                                        val n = (scrollAccX / SCROLL_STEP_PX).roundToInt()
                                        sender.wheel(-n, horizontal = true)
                                        scrollAccX -= n * SCROLL_STEP_PX
                                        st.moved += slop // 滚过一次就不再是点按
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

                                        // 死区：没出容差就不传位移，点按时指针不会先漂一下。
                                        // 出容差（或已进入拖拽）后把攒下的一次发出，之后逐帧透传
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
                drawCircle(Color(0xFF8FA3FF).copy(alpha = 0.10f), radius = 150f, center = p)
                drawCircle(Color(0xFF8FA3FF).copy(alpha = 0.30f), radius = 36f, center = p)
                drawCircle(Color(0xFFB7C4FF).copy(alpha = 0.85f), radius = 5f, center = p)
            }
        }

        // 手势提示（居中）
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("⌖", fontSize = 38.sp, color = Color(0xFF3E4A68))
            Spacer(modifier = Modifier.height(8.dp))
            Text(t("单指移动 · 点按左键 · 双指滚动", "Move · tap: left · 2-tap: right · 3-tap: middle"), fontSize = 11.sp, color = Color(0xFF414D6C), maxLines = 1)
            Text(t("长按拖拽 · 双指点按右键 · 三指中键", "2-finger scroll · long-press: drag"), fontSize = 11.sp, color = Color(0xFF364059), maxLines = 1)
            Text(t("快速左右甩动＝电脑指针临时放大（PC 设置·指针页开启）", "Quick left-right shake = zoom the PC pointer (enable in PC settings · Pointer)"), fontSize = 11.sp, color = Color(0xFF364059), maxLines = 1)
        }
    }
}
