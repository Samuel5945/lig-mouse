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
import androidx.compose.ui.draw.clip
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
    // 触控页只由用户主动的“遥控电脑”会话打开；本机被控的后台重连不能把它重新顶出来。
    var remoteSessionActive by remember {
        mutableStateOf(prefs.getBoolean("remoteUiActive", false))
    }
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

    fun startRemoteSession(nodeTarget: MwbDiscovery.NodeInfo? = null) {
        remoteSessionActive = true
        prefs.edit().putBoolean("remoteUiActive", true).apply()
        ensureNotifPermission()
        MwbService.start(context)
        val machineId = prefs.getInt("machineId", 0).let {
            if (it == 0) {
                (1..Int.MAX_VALUE).random().also { id -> prefs.edit().putInt("machineId", id).apply() }
            } else {
                it
            }
        }
        if (nodeTarget != null) {
            PhoneNodeHub.rememberPeerId(nodeTarget.name, nodeTarget.machineId)
        }
        hub.connectAll(
            loadPcs(prefs),
            prefs.getString("key", "") ?: "",
            prefs.getString("name", "") ?: "Android",
            machineId,
        )
        if (nodeTarget != null) {
            hub.matrix?.let { mat ->
                mat.registerNodeTargets(listOf(MwbMatrix.NodeTarget(nodeTarget.name, nodeTarget.machineId)))
                mat.switchTo(nodeTarget.machineId)
            }
        }
    }

    val m = hub.matrix
    if (remoteSessionActive && m != null && hub.anyWorking && sender != null) {
        LaunchedEffect(m) {
            while (true) {
                val selfId = prefs.getInt("machineId", 0)
                MwbDiscovery.discoverNodes(1000) { nodes ->
                    val valid = nodes.filter { it.machineId != selfId }
                    valid.forEach { PhoneNodeHub.rememberPeerId(it.name, it.machineId) }
                    m.registerNodeTargets(valid.map { MwbMatrix.NodeTarget(it.name, it.machineId) })
                }
                kotlinx.coroutines.delay(8000)
            }
        }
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
                remoteSessionActive = false
                prefs.edit().putBoolean("remoteUiActive", false).apply()
                hub.disconnectAll()
                if (PhoneNodeHub.rawEnabled) {
                    // 只退出主动遥控界面；本机被控是独立后台职责，必须立即恢复矩阵节点。
                    PhoneNodeHub.ensureNodeConnected(context)
                } else {
                    MwbService.stop(context)
                }
            },
            onSwitchMachine = { id -> m.switchTo(id) },
        )
    } else {
        StagedConnectScreen(
            prefs = prefs,
            states = hub.uiStates,
            onConnect = { startRemoteSession(null) },
            onConnectNode = { node -> startRemoteSession(node) },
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

/**
 * 分阶段连接体验：首连按“选电脑 → 安全码 → 连接”推进；手动配置与被控屏作为按需展开的进阶能力。
 */
@Composable
fun StagedConnectScreen(
    prefs: android.content.SharedPreferences,
    states: Map<String, Triple<String, MwbConnection.State, String?>>,
    onConnect: () -> Unit,
    onConnectNode: (MwbDiscovery.NodeInfo) -> Unit,
) {
    var key by remember { mutableStateOf(prefs.getString("key", "") ?: "") }
    var name by remember {
        mutableStateOf(
            prefs.getString("name", null)
                ?: ("Android-" + Build.MODEL.replace(Regex("[^\\x20-\\x7E]"), "-").take(24)),
        )
    }
    var pcs by remember { mutableStateOf(loadPcs(prefs)) }
    var manualIp by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf("15101") }
    var showAdvanced by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var nodeSetup by remember { mutableStateOf(false) }
    val nodeHub = PhoneNodeHub
    val context = LocalContext.current
    var discovering by remember { mutableStateOf(false) }
    var discovered by remember { mutableStateOf<List<MwbDiscovery.PcInfo>>(emptyList()) }
    var discoveredNodes by remember { mutableStateOf<List<MwbDiscovery.NodeInfo>>(emptyList()) }
    var searchDone by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val isrc = remember { MutableInteractionSource() }

    fun startDiscovery() {
        discovering = true
        searchDone = false
        discovered = emptyList()
        discoveredNodes = emptyList()
        MwbDiscovery.discover(1500) { list ->
            discovered = list
            searchDone = true
            discovering = false
        }
        val selfId = prefs.getInt("machineId", 0)
        val selfName = name.trim()
        MwbDiscovery.discoverNodes(1300) { nodes ->
            val filtered = nodes.filter {
                it.machineId != selfId && !(selfName.isNotBlank() && it.name.equals(selfName, ignoreCase = true))
            }
            filtered.forEach { PhoneNodeHub.rememberPeerId(it.name, it.machineId) }
            discoveredNodes = filtered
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

    fun pcDotColor(pc: PcConfig): Color = when (states["${pc.ip}:${pc.port}"]?.second) {
        MwbConnection.State.CONNECTED -> MwbColors.Success
        MwbConnection.State.CONNECTING, MwbConnection.State.HANDSHAKING -> MwbColors.Warning
        MwbConnection.State.AUTH_FAILED -> MwbColors.Danger
        else -> MwbColors.TextMuted
    }

    LaunchedEffect(Unit) {
        startDiscovery()
    }

    val connecting = states.any {
        it.value.second == MwbConnection.State.CONNECTING || it.value.second == MwbConnection.State.HANDSHAKING
    }
    val authFailed = states.any { it.value.second == MwbConnection.State.AUTH_FAILED }
    val newFound = discovered.filter { d -> pcs.none { it.ip == d.ip && it.port == d.port } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(MwbColors.Accent.copy(alpha = 0.14f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text("⌖", fontSize = 25.sp, color = MwbColors.Accent)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(t("无界鼠标", "Boundless Mouse"), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = MwbColors.TextPrimary)
                Text(t("跨电脑与安卓，共享键鼠", "Shared mouse & keyboard"), fontSize = 11.sp, maxLines = 1, color = MwbColors.TextSecondary)
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MwbColors.Surface,
                modifier = Modifier
                    .heightIn(min = 38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        val next = if (I18n.isEn()) "zh" else "en"
                        I18n.pref = next
                        prefs.edit().putString("lang", next).apply()
                    },
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                    Text(if (I18n.isEn()) "中文" else "EN", fontSize = 12.sp, color = MwbColors.AccentSoft)
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MwbColors.Surface,
            border = BorderStroke(1.dp, MwbColors.Border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(modifier = Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(
                    false to t("遥控电脑", "Control PC"),
                    true to t("本机被控入矩阵", "Join Matrix"),
                ).forEach { (targetMode, label) ->
                    val selected = nodeSetup == targetMode
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) MwbColors.Accent.copy(alpha = 0.2f) else Color.Transparent,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { nodeSetup = targetMode },
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp, horizontal = 8.dp),
                        ) {
                            Text(
                                label,
                                fontSize = 13.sp,
                                maxLines = 1,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) MwbColors.AccentSoft else MwbColors.TextSecondary,
                            )
                        }
                    }
                }
            }
        }

        Column(modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)) {
            Text(
                if (nodeSetup) t("让电脑鼠标滑进本机", "Controlled by your PC")
                else t("连接电脑，开始控制", "Control your PC"),
                fontSize = if (I18n.isEn()) 26.sp else 27.sp,
                lineHeight = if (I18n.isEn()) 31.sp else 34.sp,
                maxLines = 1,
                fontWeight = FontWeight.Bold,
                color = MwbColors.TextPrimary,
            )
            Text(
                if (nodeSetup) {
                    t("后台直接加入电脑矩阵，无需进入触控台。", "Join matrix in background · no touchpad")
                } else {
                    t("两步完成配对，连接后自动进入触控台。", "Pair in two steps to open the touchpad.")
                },
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = MwbColors.TextSecondary,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        MwbCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("01", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MwbColors.Accent)
                    Spacer(modifier = Modifier.width(9.dp))
                    Text(if (nodeSetup) t("选择要加入的电脑", "Select target PCs") else t("选择电脑", "Select PC"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MwbColors.TextPrimary)
                    Spacer(modifier = Modifier.weight(1f))
                    if (pcs.isNotEmpty()) {
                        Text(
                            t("${pcs.size} 台已保存", "${pcs.size} saved"),
                            fontSize = 11.sp,
                            color = MwbColors.TextMuted,
                        )
                    }
                }

                if (pcs.isEmpty()) {
                    Surface(shape = RoundedCornerShape(14.dp), color = MwbColors.SurfaceDeep) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("⌁", fontSize = 28.sp, color = MwbColors.AccentSoft)
                            Text(
                                t("还没有添加电脑", "No PC added yet"),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = MwbColors.TextPrimary,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                            Text(
                                t("确保电脑和本机连接同一 Wi-Fi", "Keep your PC and this device on the same Wi-Fi"),
                                fontSize = 11.sp,
                                color = MwbColors.TextSecondary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        pcs.forEach { pc ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MwbColors.SurfaceDeep,
                                border = BorderStroke(1.dp, MwbColors.Border),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth().padding(start = 13.dp, end = 5.dp, top = 8.dp, bottom = 8.dp),
                                ) {
                                    Box(modifier = Modifier.size(8.dp).background(pcDotColor(pc), CircleShape))
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(pc.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MwbColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${pc.ip}:${pc.port}", fontSize = 11.sp, color = MwbColors.TextSecondary)
                                    }
                                    Text(
                                        t("移除", "Remove"),
                                        fontSize = 11.sp,
                                        color = MwbColors.TextMuted,
                                        modifier = Modifier.clickable { removePc(pc) }.padding(horizontal = 10.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (pcs.isEmpty()) {
                    Button(
                        onClick = { startDiscovery() },
                        enabled = !discovering,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MwbColors.SurfaceVariant, contentColor = MwbColors.AccentSoft),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text(if (discovering) t("正在搜索…", "Searching…") else if (nodeSetup) t("搜索同一 Wi-Fi 下的电脑", "Find PCs on this Wi-Fi") else t("搜索同一 Wi-Fi 下的电脑与设备", "Find PCs & devices on this Wi-Fi"), fontSize = 14.sp)
                    }
                } else {
                    OutlinedButton(
                        onClick = { startDiscovery() },
                        enabled = !discovering,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MwbColors.BorderStrong),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MwbColors.AccentSoft),
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                    ) {
                        Text(if (discovering) t("搜索中…", "Searching…") else t("重新搜索", "Search again"), fontSize = 13.sp)
                    }
                }

                if (newFound.isNotEmpty()) {
                    Text(t("发现新电脑 · 点击添加", "Found on your network · tap to add"), fontSize = 11.sp, color = MwbColors.SuccessSoft)
                    newFound.forEach { pc ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MwbColors.Accent.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, MwbColors.Accent.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth().clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                addPc(PcConfig(pc.ip, pc.port, pc.name))
                            },
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp)) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pc.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MwbColors.TextPrimary)
                                    Text("${pc.ip}:${pc.port}", fontSize = 11.sp, color = MwbColors.TextSecondary)
                                }
                                Text(t("＋ 添加", "+ Add"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MwbColors.AccentSoft)
                            }
                        }
                    }
                } else if (searchDone && !discovering && discoveredNodes.isEmpty()) {
                    Text(
                        if (discovered.isEmpty()) t("未发现新电脑，可在下方手动添加", "No new PC found. Add one manually below.")
                        else t("发现的电脑均已添加", "All discovered PCs have been added"),
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = MwbColors.TextSecondary,
                    )
                }

                if (!nodeSetup && discoveredNodes.isNotEmpty()) {
                    Text(
                        t("可操控的安卓设备 · 点击直接控制", "Android nodes · tap to control"),
                        fontSize = 11.sp,
                        color = MwbColors.SuccessSoft,
                    )
                    discoveredNodes.forEach { node ->
                        val canControl = pcs.isNotEmpty() && key.isNotBlank()
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MwbColors.Success.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, MwbColors.Success.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth().clickable(enabled = canControl) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                prefs.edit()
                                    .putString("key", key.trim())
                                    .putString("name", name.trim().ifEmpty { "Android" })
                                    .apply()
                                onConnectNode(node)
                            },
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp)) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(node.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MwbColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        if (canControl) t("安卓被控节点 · 经矩阵中继操控", "Android node · controlled via matrix")
                                        else t("安卓被控节点 · 需先添加电脑并填安全码作中继", "Android node · add a PC + key first to relay"),
                                        fontSize = 11.sp,
                                        color = MwbColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    if (canControl) t("控制", "Control") else t("需中继", "Relay needed"),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (canControl) MwbColors.SuccessSoft else MwbColors.TextMuted,
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("02", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MwbColors.Accent)
                    Spacer(modifier = Modifier.width(9.dp))
                    Text(t("输入安全码", "Enter security key"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MwbColors.TextPrimary)
                }
                OutlinedTextField(
                    value = key,
                    onValueChange = {
                        key = it
                        prefs.edit().putString("key", it.trim()).apply()
                    },
                    label = { Text(t("16 位安全码", "Security key (16 chars)")) },
                    placeholder = { Text(t("在电脑端设置页查看", "Find it on PC settings page"), color = MwbColors.TextMuted) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    colors = mwbOutlinedFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (authFailed) {
                    Text(t("安全码不正确，请核对后重试", "Incorrect key. Check it and try again."), fontSize = 12.sp, color = MwbColors.DangerSoft)
                }

                if (!nodeSetup || !nodeHub.enabled) {
                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            prefs.edit()
                                .putString("key", key.trim())
                                .putString("name", name.trim().ifEmpty { "Android" })
                                .apply()
                            if (nodeSetup) {
                                nodeHub.setEnabled(context, true)
                            } else {
                                onConnect()
                            }
                        },
                        enabled = pcs.isNotEmpty() && key.isNotBlank() && (nodeSetup || !connecting),
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MwbColors.Accent, contentColor = MwbColors.OnAccent),
                    ) {
                        Text(
                            if (nodeSetup) {
                                when {
                                    pcs.isEmpty() -> t("请先添加电脑", "Add a PC first")
                                    key.isBlank() -> t("请输入安全码", "Enter the security key")
                                    else -> t("开启被控并加入矩阵", "Enable & join matrix")
                                }
                            } else {
                                when {
                                    states.any { it.value.second == MwbConnection.State.HANDSHAKING } -> t("正在验证安全码…", "Verifying key…")
                                    connecting -> t("正在连接…", "Connecting…")
                                    pcs.isEmpty() -> t("请先添加电脑", "Add a PC first")
                                    key.isBlank() -> t("请输入安全码", "Enter security key")
                                    else -> t("连接并进入触控台", "Connect & open touchpad")
                                }
                            },
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        if (nodeSetup) {
            val inMatrix = nodeHub.matrixSlots.any { !it.isNullOrBlank() && it.equals(nodeHub.myName, ignoreCase = true) }
            val permsOk = nodeHub.a11yReady && nodeHub.overlayReady
            val statusColor = when {
                nodeHub.enabled && authFailed -> MwbColors.Danger
                (inMatrix || nodeHub.isActive) && permsOk -> MwbColors.Success
                nodeHub.enabled || inMatrix -> MwbColors.Warning
                else -> MwbColors.TextMuted
            }
            Surface(shape = RoundedCornerShape(14.dp), color = MwbColors.SurfaceDeep, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)) {
                    Box(modifier = Modifier.size(8.dp).background(statusColor, CircleShape))
                    Spacer(modifier = Modifier.width(9.dp))
                    Text(
                        when {
                            nodeHub.isActive -> t("电脑光标正在本机 · 推到边缘切回", "PC cursor is on this device")
                            inMatrix && !permsOk -> t("已在矩阵中 · 开启下方权限", "In matrix · grant permissions")
                            inMatrix -> t("已加入矩阵 · 电脑可直接滑入本机", "In matrix · PC can slide in")
                            nodeHub.enabled && authFailed -> t("加入失败：安全码不正确", "Key rejected · check key")
                            nodeHub.enabled -> t("被控已开启，正在加入矩阵…", "Joining matrix…")
                            else -> t("尚未开启 · 填好后点上方按钮", "Off · tap above to join")
                        },
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = when {
                            nodeHub.enabled && authFailed -> MwbColors.DangerSoft
                            (inMatrix || nodeHub.isActive) && permsOk -> MwbColors.SuccessSoft
                            else -> MwbColors.TextSecondary
                        },
                        modifier = Modifier.weight(1f).padding(vertical = 6.dp),
                    )
                    if (nodeHub.enabled && !inMatrix && !authFailed) {
                        Text(
                            t("重试", "Retry"),
                            fontSize = 12.sp,
                            color = MwbColors.AccentSoft,
                            modifier = Modifier.clickable { nodeHub.setEnabled(context, true) }.padding(horizontal = 10.dp, vertical = 10.dp),
                        )
                    }
                    if (nodeHub.enabled) {
                        Text(
                            t("关闭", "Turn off"),
                            fontSize = 12.sp,
                            color = MwbColors.TextSecondary,
                            modifier = Modifier.clickable { nodeHub.setEnabled(context, false) }.padding(horizontal = 10.dp, vertical = 10.dp),
                        )
                    } else {
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                }
            }
            PhoneNodeInlineSettings()
        } else if (connecting || authFailed || states.values.any { it.third != null }) {
            val error = states.entries.firstNotNullOfOrNull { ent -> ent.value.third?.let { "${ent.value.first}：${compactError(it)}" } }
            Surface(shape = RoundedCornerShape(14.dp), color = MwbColors.SurfaceDeep, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                    Box(modifier = Modifier.size(8.dp).background(if (error != null) MwbColors.Danger else MwbColors.Warning, CircleShape))
                    Spacer(modifier = Modifier.width(9.dp))
                    Text(
                        when {
                            error != null -> error
                            connecting -> t("正在建立安全连接…", "Establishing secure connection…")
                            else -> t("安全码未通过验证，请检查", "Security key rejected")
                        },
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = if (error != null) MwbColors.DangerSoft else MwbColors.TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Surface(shape = RoundedCornerShape(16.dp), color = MwbColors.Surface, modifier = Modifier.fillMaxWidth()) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { showAdvanced = !showAdvanced }.padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Text(t("手动添加与设备设置", "Manual IP & device name"), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MwbColors.TextPrimary, modifier = Modifier.weight(1f))
                    Text(if (showAdvanced) "−" else "＋", fontSize = 18.sp, color = MwbColors.TextSecondary)
                }
                AnimatedVisibility(visible = showAdvanced) {
                    Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = manualIp,
                            onValueChange = { manualIp = it },
                            label = { Text(t("电脑 IP 地址", "PC IP address")) },
                            singleLine = true,
                            colors = mwbOutlinedFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = manualPort,
                                onValueChange = { manualPort = it.filter { c -> c.isDigit() } },
                                label = { Text(t("端口", "Port")) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                colors = mwbOutlinedFieldColors(),
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                onClick = {
                                    val p = manualPort.toIntOrNull() ?: 15101
                                    addPc(PcConfig(manualIp.trim(), p, "PC-" + manualIp.trim().substringAfterLast('.')))
                                    manualIp = ""
                                    manualPort = "15101"
                                },
                                enabled = manualIp.isNotBlank(),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MwbColors.Accent, contentColor = MwbColors.OnAccent),
                                modifier = Modifier.height(52.dp),
                            ) { Text(t("添加电脑", "Add PC")) }
                        }
                        OutlinedTextField(
                            value = name,
                            onValueChange = {
                                name = it.filter { c -> c.code in 0x20..0x7E }
                                prefs.edit().putString("name", name.trim().ifEmpty { "Android" }).apply()
                            },
                            label = { Text(t("本机名称（显示在电脑端）", "Device name on PC")) },
                            singleLine = true,
                            colors = mwbOutlinedFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        if (!nodeSetup) {
            Text(
                if (showHelp) t("收起触控说明 −", "Hide gesture guide −") else t("连接后怎么用？查看触控说明 ＋", "Touchpad gesture guide ＋"),
                fontSize = 12.sp,
                color = MwbColors.AccentSoft,
                modifier = Modifier.fillMaxWidth().clickable(interactionSource = isrc, indication = null) { showHelp = !showHelp }.padding(horizontal = 4.dp, vertical = 8.dp),
            )
            AnimatedVisibility(visible = showHelp) {
                Surface(shape = RoundedCornerShape(16.dp), color = MwbColors.SurfaceDeep) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(t("单指移动，轻点左键", "1 finger: move · Tap: left click"), fontSize = 12.sp, color = MwbColors.TextPrimary)
                        Text(t("双指滚动，双指轻点右键", "2 fingers: scroll · 2-finger tap: right click"), fontSize = 12.sp, color = MwbColors.TextPrimary)
                        Text(t("长按拖动，底部输入文字直达电脑", "Hold: drag · Type below to send text to PC"), fontSize = 12.sp, color = MwbColors.TextPrimary)
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
    }
}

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
    var showMatrix by remember { mutableStateOf(false) }
    var showDisconnectConfirm by remember { mutableStateOf(false) }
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
        // 顶栏：只保留当前目标和在线状态；断开按钮独占右上角，矩阵入口在触控区左上角的电脑名胶囊。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(
                        if (nodeHub.isActive) MwbColors.Accent.copy(alpha = 0.18f) else MwbColors.Success.copy(alpha = 0.12f),
                        RoundedCornerShape(13.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (nodeHub.isActive) "⌖" else "↔", fontSize = 21.sp, color = if (nodeHub.isActive) MwbColors.AccentSoft else MwbColors.SuccessSoft)
            }
            Spacer(modifier = Modifier.width(11.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (nodeHub.isActive && !remotePanelExpanded) t("本机被控中", "This device is controlled") else currentTargetName,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MwbColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when {
                        nodeHub.isActive -> t("电脑光标正在操作本机", "PC cursor is controlling this device")
                        matrix?.currentNodeTarget != null && connectedCount > 0 -> t("正在操控安卓节点 · 经电脑中继", "Controlling Android node · relayed")
                        connectedCount > 0 -> t("已连接 · $connectedCount 台电脑在线", "Connected · $connectedCount online")
                        else -> t("正在恢复连接…", "Reconnecting…")
                    },
                    fontSize = 11.sp,
                    color = if (nodeHub.isActive) MwbColors.AccentSoft else if (connectedCount > 0) MwbColors.SuccessSoft else MwbColors.Warning,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = { showDisconnectConfirm = true },
                modifier = Modifier.size(40.dp).clip(CircleShape),
            ) {
                Text("×", fontSize = 23.sp, color = MwbColors.TextMuted)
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

        // 展开遥控面板时保留一键切回；本机被控主页自身已有完整状态，不重复堆横幅。
        if (nodeHub.isActive && remotePanelExpanded) {
            ActiveNodeBanner(
                compact = true,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            )
        }

        if (remoteVisible) {
            // 矩阵按需展开，避免长期挤占触控面积。
            AnimatedVisibility(
                visible = showMatrix,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                MwbCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("矩阵布局", "Matrix layout"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MwbColors.TextSecondary)
                        Spacer(modifier = Modifier.weight(1f))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MwbColors.SurfaceVariant,
                            modifier = Modifier
                                .heightIn(min = 30.dp)
                                .clip(RoundedCornerShape(50))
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
                        // 电脑尚未下发真实矩阵时兜底展示的是电脑标签，不能当槽位机器名回写
                        onSlotsReordered = if (nodeHub.matrixSlots.any { !it.isNullOrBlank() }) {
                            { newSlots, oneR -> nodeHub.reorderMatrixSlots(newSlots, oneR) }
                        } else null,
                    )
                }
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
                        t("下方触控板遥控电脑目标（非本机）", "Touchpad below controls the PC target, not this device"),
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
                targetName = currentTargetName,
                layoutExpanded = showMatrix,
                onTargetClick = { showMatrix = !showMatrix },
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

            // 底部输入条：附件、文字与发送固定在拇指可达区。
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MwbColors.Surface,
                border = BorderStroke(1.dp, MwbColors.BorderStrong),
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
                    IconButton(onClick = { pickAttachment.launch("*/*") }, modifier = Modifier.clip(CircleShape)) {
                        Box(
                            modifier = Modifier.size(32.dp).background(MwbColors.SurfaceVariant, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("＋", fontSize = 18.sp, color = MwbColors.AccentSoft)
                        }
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
                                        t("输入文字，回车发送…", "Type text, Enter to send…"),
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
                            .clip(CircleShape)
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

    if (showDisconnectConfirm) {
        AlertDialog(
            onDismissRequest = { showDisconnectConfirm = false },
            title = { Text(if (matrix?.currentNodeTarget != null) t("停止操控并断开连接？", "Stop control and disconnect?") else t("断开所有电脑？", "Disconnect all PCs?"), color = MwbColors.TextPrimary) },
            text = { Text(if (matrix?.currentNodeTarget != null) t("将停止控制该安卓设备并断开电脑中继；已保存的电脑和安全码不会删除。", "Stops controlling this Android device and disconnects the PC relay. Saved PCs and key remain.") else t("触控与文字发送会停止，已保存的电脑和安全码不会删除。", "Touch and text input will stop. Saved PCs and your key will remain."), color = MwbColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    showDisconnectConfirm = false
                    onDisconnect()
                }) { Text(t("断开", "Disconnect"), color = MwbColors.DangerSoft) }
            },
            dismissButton = {
                TextButton(onClick = { showDisconnectConfirm = false }) { Text(t("继续控制", "Keep controlling"), color = MwbColors.AccentSoft) }
            },
            containerColor = MwbColors.Surface,
        )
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
                        Text(t("电脑光标已进入本机", "PC cursor is on this device"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MwbColors.TextPrimary)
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
                Text(t("电脑正在控制本机", "Your PC is controlling this device"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MwbColors.TextPrimary)
                Text(
                    t(
                        "橘猫光标就是电脑指针；以下按钮直接操作本机。",
                        "The cat cursor is your PC pointer. These buttons act locally.",
                    ),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MwbColors.TextSecondary,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    LocalBigAction(t("返回", "Back"), Modifier.weight(1f)) { performPhoneGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) }
                    LocalBigAction(t("桌面", "Home"), Modifier.weight(1f)) { performPhoneGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    LocalBigAction(t("最近任务", "Recents"), Modifier.weight(1f)) { performPhoneGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS) }
                    LocalBigAction(t("通知栏", "Notifications"), Modifier.weight(1f)) { performPhoneGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) }
                }

                // 灵敏度边用边调
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("电脑光标在本机的灵敏度", "Pointer sensitivity on this device"), fontSize = 12.sp, color = MwbColors.TextPrimary, modifier = Modifier.weight(1f))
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
            colors = ButtonDefaults.buttonColors(containerColor = MwbColors.Accent, contentColor = MwbColors.OnAccent),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
        ) {
            Text(t("遥控其他电脑", "Control another PC"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
    targetName: String? = null,
    layoutExpanded: Boolean = false,
    onTargetClick: (() -> Unit)? = null,
    onShowHelp: (() -> Unit)? = null,
) {
    val handler = remember { Handler(Looper.getMainLooper()) }
    var touchPoint by remember { mutableStateOf<Offset?>(null) }

    Box(
        modifier = modifier
            .background(
                Brush.verticalGradient(listOf(MwbColors.Surface, MwbColors.SurfaceDeep)),
                RoundedCornerShape(22.dp),
            )
            .border(1.dp, MwbColors.BorderStrong, RoundedCornerShape(22.dp))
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

        // 当前控制目标直接放在触控区，减少抬头核对；点这个胶囊展开/收起矩阵布局。
        if (!targetName.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MwbColors.SurfaceDeep.copy(alpha = 0.82f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable(enabled = onTargetClick != null) { onTargetClick?.invoke() },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Box(modifier = Modifier.size(6.dp).background(MwbColors.Success, CircleShape))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        t("控制 ", "Controlling ") + targetName,
                        fontSize = 10.sp,
                        color = MwbColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (onTargetClick != null) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            if (layoutExpanded) "▴" else "▾",
                            fontSize = 10.sp,
                            color = MwbColors.AccentSoft,
                        )
                    }
                }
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
                .clip(CircleShape)
                .clickable { onShowHelp?.invoke() },
        ) {
            Text("?", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MwbColors.AccentSoft)
        }
    }
}


