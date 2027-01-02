package com.samuel5945.mwbmobile

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONArray

/**
 * 手机端底部快捷按键栏。
 *
 * 交互：
 * - 直接长按任意按键并拖动 = 排序（无需进弹窗）。按住不动也会进入编辑态。
 * - 拖动时按“手指位置 vs 相邻按键中心”换位，拖到屏幕边缘自动滚动，可一路拖到最前/最后。
 * - 编辑态：顶部固定一行「提示 + 编辑 + 完成」，不用滚到最右找按钮；点按键 = 从栏上移除。
 * - 编辑 打开管理面板：开关控制显示、长按行上下拖动排序、「置顶」一步到最前。
 * - 顺序和隐藏项存 SharedPreferences（keybar_order_v1 / keybar_hidden_v1）。
 *
 * 手势实现要点：drag 手势挂在整条 LazyRow / LazyColumn 上，并在 Initial pass 消费事件，
 * 长按成立后抢在内部滚动手势之前接管指针，拖动不会被误判成滚动；
 * 拖动位移用“视口绝对坐标 - 当前布局槽位”换算，换位后不漂移。
 */
data class KeyButton(
    val id: String,
    val zh: String,
    val en: String,
    val hint: String,
    val action: (InputSender) -> Unit,
) {
    fun label(): String = t(zh, en)
}

private val KEY_DEFS: List<KeyButton> = listOf(
    // 默认排在最前的 5 个最常用键：Esc · 复制 · 粘贴 · 退格 · 回车
    KeyButton("esc", "Esc", "Esc", "Escape") { it.tapKey(MwbProtocol.VK_ESCAPE, false) },
    KeyButton("copy", "复制", "Copy", "Ctrl+C") { it.ctrlPlus(MwbProtocol.VK_C) },
    KeyButton("paste", "粘贴", "Paste", "Ctrl+V") { it.ctrlPlus(MwbProtocol.VK_V) },
    KeyButton("backspace", "⌫", "⌫", "Backspace") { it.tapKey(MwbProtocol.VK_BACK, false) },
    KeyButton("enter", "⏎", "⏎", "Enter") { it.tapKey(MwbProtocol.VK_RETURN, false) },

    // 其余编辑 / 导航键
    KeyButton("cut", "剪切", "Cut", "Ctrl+X") { it.ctrlPlus(MwbProtocol.VK_X) },
    KeyButton("selectAll", "全选", "Select all", "Ctrl+A") { it.ctrlPlus(MwbProtocol.VK_A) },
    KeyButton("del", "Del", "Del", "Delete") { it.tapKey(MwbProtocol.VK_DELETE, true) },
    KeyButton("home", "Home", "Home", "Home") { it.tapKey(MwbProtocol.VK_HOME, true) },
    KeyButton("end", "End", "End", "End") { it.tapKey(MwbProtocol.VK_END, true) },
    KeyButton("tab", "Tab", "Tab", "Tab") { it.tapKey(MwbProtocol.VK_TAB, false) },
    KeyButton("left", "←", "←", "Left") { it.tapKey(MwbProtocol.VK_LEFT, true) },
    KeyButton("up", "↑", "↑", "Up") { it.tapKey(MwbProtocol.VK_UP, true) },
    KeyButton("down", "↓", "↓", "Down") { it.tapKey(MwbProtocol.VK_DOWN, true) },
    KeyButton("right", "→", "→", "Right") { it.tapKey(MwbProtocol.VK_RIGHT, true) },

    // 新增常用键
    KeyButton("undo", "撤销", "Undo", "Ctrl+Z") { it.ctrlPlus(MwbProtocol.VK_Z) },
    KeyButton("redo", "重做", "Redo", "Ctrl+Y") { it.ctrlPlus(MwbProtocol.VK_Y) },
    KeyButton("save", "保存", "Save", "Ctrl+S") { it.ctrlPlus(MwbProtocol.VK_S) },
    KeyButton("pastePlain", "纯粘贴", "Paste plain", "Ctrl+Shift+V") { it.ctrlShiftPlus(MwbProtocol.VK_V) },
    KeyButton("find", "查找", "Find", "Ctrl+F") { it.ctrlPlus(MwbProtocol.VK_F) },
    KeyButton("newline", "换行", "Newline", "Shift+Enter") { it.shiftEnter() },
    KeyButton("pageUp", "PageUp", "PageUp", "PageUp") { it.tapKey(MwbProtocol.VK_PRIOR, true) },
    KeyButton("pageDown", "PageDown", "PageDown", "PageDown") { it.tapKey(MwbProtocol.VK_NEXT, true) },
    KeyButton("altTab", "Alt+Tab", "Alt+Tab", "Alt+Tab") { it.altPlus(MwbProtocol.VK_TAB) },
    KeyButton("altF4", "关闭窗口", "Close app", "Alt+F4") { it.altPlus(MwbProtocol.VK_F4) },
    KeyButton("win", "Win", "Win", "Windows key") { it.winKey() },
    KeyButton("winD", "Win+D", "Win+D", "Show desktop") { it.winPlus(MwbProtocol.VK_D) },
    KeyButton("winL", "Win+L", "Win+L", "Lock PC") { it.winPlus(MwbProtocol.VK_L) },
    KeyButton("winE", "Win+E", "Win+E", "Explorer") { it.winPlus(MwbProtocol.VK_E) },
    KeyButton("taskMgr", "任务管理器", "Task manager", "Ctrl+Shift+Esc") { it.ctrlShiftPlus(MwbProtocol.VK_ESCAPE) },
    KeyButton("closeTab", "关标签", "Close tab", "Ctrl+W") { it.ctrlPlus(MwbProtocol.VK_W) },
    KeyButton("newTab", "新标签", "New tab", "Ctrl+T") { it.ctrlPlus(MwbProtocol.VK_T) },
    KeyButton("refresh", "刷新", "Refresh", "Ctrl+R") { it.ctrlPlus(MwbProtocol.VK_R) },
    KeyButton("printScreen", "截屏", "PrtSc", "PrintScreen") { it.tapKey(MwbProtocol.VK_SNAPSHOT, false) },
)

private val DEFAULT_KEYS: List<KeyButton> = KEY_DEFS
private val KEY_BY_ID: Map<String, KeyButton> = KEY_DEFS.associateBy { it.id }

private const val PREF_KEY_ORDER = "keybar_order_v1"
private const val PREF_KEY_HIDDEN = "keybar_hidden_v1"

private fun readStringArray(prefs: SharedPreferences, key: String): List<String> {
    val raw = prefs.getString(key, null) ?: return emptyList()
    return try {
        val arr = JSONArray(raw)
        List(arr.length()) { i -> arr.optString(i) }.filter { it.isNotEmpty() }
    } catch (_: Exception) {
        emptyList()
    }
}

fun loadKeybarOrder(prefs: SharedPreferences): List<KeyButton> {
    val saved = readStringArray(prefs, PREF_KEY_ORDER)
    val result = mutableListOf<KeyButton>()
    val seen = mutableSetOf<String>()
    saved.forEach { id ->
        KEY_BY_ID[id]?.let {
            if (seen.add(id)) result.add(it)
        }
    }
    // 新版本新增的按键自动补到末尾
    KEY_DEFS.forEach {
        if (seen.add(it.id)) result.add(it)
    }
    return result
}

fun loadKeybarHidden(prefs: SharedPreferences): List<String> {
    val known = KEY_DEFS.map { it.id }.toSet()
    return readStringArray(prefs, PREF_KEY_HIDDEN).filter { it in known }.distinct()
}

private fun saveJsonArray(prefs: SharedPreferences, key: String, values: List<String>) {
    val arr = JSONArray()
    values.forEach { arr.put(it) }
    prefs.edit().putString(key, arr.toString()).apply()
}

fun saveKeybarOrder(prefs: SharedPreferences, order: List<KeyButton>) {
    saveJsonArray(prefs, PREF_KEY_ORDER, order.map { it.id })
}

fun saveKeybarHidden(prefs: SharedPreferences, hidden: List<String>) {
    saveJsonArray(prefs, PREF_KEY_HIDDEN, hidden)
}

/**
 * 长按拖动排序专用手势（横竖通用）：
 * - 在 Initial pass 观察/消费事件，长按一旦成立就抢在列表内部滚动手势之前接管指针，
 *   拖动不会被误判成滚动/惯性滑动；
 * - 长按前的快速滑动不消费任何事件，正常滚动不受影响；
 * - 拖动结束的抬手也被消费，不会触发点击（避免误发送/误移除/误勾选）。
 * onDragStart 返回 false 表示长按位置不是可拖项，放弃本次手势。
 */
private suspend fun PointerInputScope.detectKeyReorderDrag(
    onDragStart: (Offset) -> Boolean,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
) {
    val touchSlop = viewConfiguration.touchSlop
    val longPressTimeout = viewConfiguration.longPressTimeoutMillis
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val downPos = down.position
        var longPressed = false
        try {
            withTimeout(longPressTimeout) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (change.changedToUpIgnoreConsumed()) break
                    if ((change.position - downPos).getDistance() > touchSlop) break
                }
            }
        } catch (_: PointerEventTimeoutCancellationException) {
            longPressed = true
        }
        if (!longPressed) return@awaitEachGesture
        if (!onDragStart(downPos)) return@awaitEachGesture
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (change.changedToUpIgnoreConsumed()) {
                change.consume()
                break
            }
            onDrag(change.positionChange())
            change.consume()
        }
        onDragEnd()
    }
}

@Composable
fun KeyToolbar(
    sender: InputSender,
    prefs: SharedPreferences,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val order = remember {
        mutableStateListOf<KeyButton>().apply { addAll(loadKeybarOrder(prefs)) }
    }
    val hidden = remember {
        mutableStateListOf<String>().apply { addAll(loadKeybarHidden(prefs)) }
    }

    var editMode by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }

    // 拖动状态：draggingId + 被拖按键左边缘的“视口绝对坐标”
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragVisualLeft by remember { mutableStateOf(0f) }
    var lastDragEndAt by remember { mutableStateOf(0L) }
    var autoScrollJob by remember { mutableStateOf<Job?>(null) }

    fun persistOrder() = saveKeybarOrder(prefs, order)
    fun persistHidden() = saveKeybarHidden(prefs, hidden)

    fun infoOf(id: String) =
        listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }

    fun swapInOrder(aId: String, bId: String) {
        val i = order.indexOfFirst { it.id == aId }
        val j = order.indexOfFirst { it.id == bId }
        if (i < 0 || j < 0 || i == j) return
        val tmp = order[i]
        order[i] = order[j]
        order[j] = tmp
        persistOrder()
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    /** 手指中心越过相邻按键中心就换位；每次只换一步，等下一帧布局更新后再继续 */
    fun performSwapStep() {
        val id = draggingId ?: return
        val info = infoOf(id) ?: return
        val center = dragVisualLeft + info.size / 2f
        val vis = order.filter { it.id !in hidden }
        val idx = vis.indexOfFirst { it.id == id }
        if (idx < 0) return
        val next = vis.getOrNull(idx + 1)
        val prev = vis.getOrNull(idx - 1)
        val nextInfo = next?.let { infoOf(it.id) }
        val prevInfo = prev?.let { infoOf(it.id) }
        when {
            nextInfo != null && center > nextInfo.offset + nextInfo.size / 2f ->
                swapInOrder(id, next!!.id)
            prevInfo != null && center < prevInfo.offset + prevInfo.size / 2f ->
                swapInOrder(id, prev!!.id)
        }
    }

    fun endDrag() {
        draggingId = null
        lastDragEndAt = SystemClock.uptimeMillis()
        autoScrollJob?.cancel()
        autoScrollJob = null
    }

    /** 按住停在屏幕边缘时持续滚动并继续换位（不依赖手指移动事件） */
    fun startAutoScroll() {
        autoScrollJob?.cancel()
        autoScrollJob = scope.launch {
            while (draggingId != null) {
                val id = draggingId ?: break
                val info = infoOf(id)
                if (info != null) {
                    val center = dragVisualLeft + info.size / 2f
                    val vpStart = listState.layoutInfo.viewportStartOffset.toFloat()
                    val vpEnd = listState.layoutInfo.viewportEndOffset.toFloat()
                    val edge = 100f
                    val dx = when {
                        center < vpStart + edge ->
                            -(((vpStart + edge - center) / edge).coerceIn(0.15f, 1f)) * 26f
                        center > vpEnd - edge ->
                            (((center - (vpEnd - edge)) / edge).coerceIn(0.15f, 1f)) * 26f
                        else -> 0f
                    }
                    if (dx != 0f) {
                        listState.scrollBy(dx)
                        performSwapStep()
                    }
                }
                delay(16)
            }
        }
    }

    val visible = order.filter { it.id !in hidden }

    Column(modifier = modifier) {
        // 编辑态：固定顶行，编辑/完成始终可见，不用滚到最右
        if (editMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                    Text(
                        t("长按拖动排序 · 点按键移除", "Hold & drag to reorder · tap to remove"),
                        fontSize = 11.sp,
                        color = MwbColors.TextSecondary,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MwbColors.SurfaceVariant,
                        border = BorderStroke(1.dp, MwbColors.Accent),
                        modifier = Modifier.clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            showPicker = true
                        },
                    ) {
                        Text(
                            t("管理", "Manage"),
                            fontSize = 13.sp,
                            color = MwbColors.AccentSoft,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            editMode = false
                        },
                    ) {
                        Text(
                            t("完成", "Done"),
                            fontSize = 13.sp,
                            color = MwbColors.OnAccent,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            LazyRow(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    // 手势挂在整条栏上：长按命中哪个按键就拖哪个；快速横滑仍是正常滚动
                    .pointerInput(Unit) {
                        detectKeyReorderDrag(
                            onDragStart = { pos ->
                                val hit = listState.layoutInfo.visibleItemsInfo.firstOrNull {
                                    it.key is String &&
                                        pos.x >= it.offset && pos.x < it.offset + it.size
                                }
                                if (hit != null) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    editMode = true
                                    draggingId = hit.key as String
                                    dragVisualLeft = hit.offset.toFloat()
                                    startAutoScroll()
                                    true
                                } else {
                                    false
                                }
                            },
                            onDrag = { delta ->
                                if (draggingId != null) {
                                    dragVisualLeft += delta.x
                                    performSwapStep()
                                }
                            },
                            onDragEnd = { endDrag() },
                        )
                    },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(end = 12.dp),
            ) {
                items(visible, key = { it.id }) { key ->
                    val isDragging = draggingId == key.id

                    fun handleChipClick() {
                        // 长按拖动刚结束的抬手不算点击，避免误触/误移除
                        if (SystemClock.uptimeMillis() - lastDragEndAt < 350) return
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (editMode) {
                            if (key.id !in hidden) {
                                hidden.add(key.id)
                                persistHidden()
                            }
                        } else {
                            key.action(sender)
                        }
                    }

                    Box(
                        modifier = Modifier
                            .zIndex(if (isDragging) 1f else 0f)
                            .graphicsLayer {
                                if (draggingId == key.id) {
                                    val slot = listState.layoutInfo.visibleItemsInfo
                                        .firstOrNull { it.key == key.id }?.offset ?: 0
                                    translationX = dragVisualLeft - slot
                                    scaleX = 1.07f
                                    scaleY = 1.07f
                                    shadowElevation = 14f
                                    shape = RoundedCornerShape(14.dp)
                                    clip = false
                                }
                            },
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (editMode) MwbColors.SurfaceVariant else MwbColors.SurfaceDeep,
                            border = BorderStroke(
                                1.dp,
                                if (editMode) MwbColors.Accent else MwbColors.BorderStrong,
                            ),
                            modifier = Modifier
                                .height(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = draggingId == null) { handleChipClick() },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(
                                    start = 12.dp,
                                    end = if (editMode) 8.dp else 12.dp,
                                    top = 8.dp,
                                    bottom = 8.dp,
                                ),
                            ) {
                                Text(
                                    key.label(),
                                    fontSize = 14.sp,
                                    color = if (editMode) MwbColors.TextPrimary else MwbColors.TextPrimary,
                                )
                                if (editMode) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    // 内联移除标记：不探出按键，不会被相邻项或列表边缘裁切
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .background(Color(0xFFE5484D), CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Canvas(modifier = Modifier.size(8.dp)) {
                                            val pad = size.minDimension * 0.18f
                                            val stroke = 1.7.dp.toPx()
                                            drawLine(
                                                color = Color.White,
                                                start = Offset(pad, pad),
                                                end = Offset(size.width - pad, size.height - pad),
                                                strokeWidth = stroke,
                                                cap = StrokeCap.Round,
                                            )
                                            drawLine(
                                                color = Color.White,
                                                start = Offset(size.width - pad, pad),
                                                end = Offset(pad, size.height - pad),
                                                strokeWidth = stroke,
                                                cap = StrokeCap.Round,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 常驻「按键管理」入口：不用长按才能发现排序/增删面板
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MwbColors.Surface,
                border = BorderStroke(1.dp, MwbColors.Border),
                modifier = Modifier
                    .padding(start = 6.dp)
                    .size(width = 40.dp, height = 44.dp)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        showPicker = true
                    },
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Text("⋯", fontSize = 16.sp, color = MwbColors.TextSecondary)
                }
            }
        }
    }

    if (showPicker) {
        KeyPickerDialog(
            order = order,
            hidden = hidden,
            onToggleHidden = { id, show ->
                if (show) hidden.remove(id) else if (id !in hidden) hidden.add(id)
                persistHidden()
            },
            onSwap = { a, b -> swapInOrder(a, b) },
            onMoveToFront = { key ->
                val idx = order.indexOfFirst { it.id == key.id }
                if (idx > 0) {
                    order.removeAt(idx)
                    order.add(0, key)
                    persistOrder()
                }
            },
            onReset = {
                order.clear()
                order.addAll(DEFAULT_KEYS)
                hidden.clear()
                persistOrder()
                persistHidden()
            },
            onDismiss = { showPicker = false },
        )
    }
}

@Composable
private fun KeyPickerDialog(
    order: List<KeyButton>,
    hidden: List<String>,
    onToggleHidden: (String, Boolean) -> Unit,
    onSwap: (String, String) -> Unit,
    onMoveToFront: (KeyButton) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragVisualTop by remember { mutableStateOf(0f) }
    var autoScrollJob by remember { mutableStateOf<Job?>(null) }

    fun infoOf(id: String) =
        listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }

    fun performSwapStep() {
        val id = draggingId ?: return
        val info = infoOf(id) ?: return
        val center = dragVisualTop + info.size / 2f
        val idx = order.indexOfFirst { it.id == id }
        if (idx < 0) return
        val next = order.getOrNull(idx + 1)
        val prev = order.getOrNull(idx - 1)
        val nextInfo = next?.let { infoOf(it.id) }
        val prevInfo = prev?.let { infoOf(it.id) }
        when {
            nextInfo != null && center > nextInfo.offset + nextInfo.size / 2f ->
                onSwap(id, next!!.id)
            prevInfo != null && center < prevInfo.offset + prevInfo.size / 2f ->
                onSwap(id, prev!!.id)
        }
    }

    fun endDrag() {
        draggingId = null
        autoScrollJob?.cancel()
        autoScrollJob = null
    }

    fun startAutoScroll() {
        autoScrollJob?.cancel()
        autoScrollJob = scope.launch {
            while (draggingId != null) {
                val id = draggingId ?: break
                val info = infoOf(id)
                if (info != null) {
                    val center = dragVisualTop + info.size / 2f
                    val vpStart = listState.layoutInfo.viewportStartOffset.toFloat()
                    val vpEnd = listState.layoutInfo.viewportEndOffset.toFloat()
                    val edge = 110f
                    val dy = when {
                        center < vpStart + edge ->
                            -(((vpStart + edge - center) / edge).coerceIn(0.15f, 1f)) * 26f
                        center > vpEnd - edge ->
                            (((center - (vpEnd - edge)) / edge).coerceIn(0.15f, 1f)) * 26f
                        else -> 0f
                    }
                    if (dy != 0f) {
                        listState.scrollBy(dy)
                        performSwapStep()
                    }
                }
                delay(16)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MwbColors.Surface,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .fillMaxHeight(0.86f),
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        t("按键管理", "Manage keys"),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFE4E9F5),
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.Transparent,
                        border = BorderStroke(1.dp, Color(0xFF3A4668)),
                        modifier = Modifier.clickable { onReset() },
                    ) {
                        Text(
                            t("恢复默认", "Reset"),
                            fontSize = 12.sp,
                            color = Color(0xFF8A93A8),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
                Text(
                    t(
                        "显示 ${order.size - hidden.size}/${order.size} · 长按行拖动排序 · 开关控制显示",
                        "${order.size - hidden.size}/${order.size} shown · hold & drag to reorder · switch to show",
                    ),
                    fontSize = 11.sp,
                    color = Color(0xFF78819A),
                    maxLines = 1,
                    modifier = Modifier.padding(top = 6.dp, bottom = 12.dp),
                )

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .pointerInput(Unit) {
                            detectKeyReorderDrag(
                                onDragStart = { pos ->
                                    val hit = listState.layoutInfo.visibleItemsInfo.firstOrNull {
                                        it.key is String &&
                                            pos.y >= it.offset && pos.y < it.offset + it.size
                                    }
                                    if (hit != null) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        draggingId = hit.key as String
                                        dragVisualTop = hit.offset.toFloat()
                                        startAutoScroll()
                                        true
                                    } else {
                                        false
                                    }
                                },
                                onDrag = { delta ->
                                    if (draggingId != null) {
                                        dragVisualTop += delta.y
                                        performSwapStep()
                                    }
                                },
                                onDragEnd = { endDrag() },
                            )
                        },
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(order, key = { _, k -> k.id }) { index, key ->
                        val visible = key.id !in hidden
                        val isDragging = draggingId == key.id
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .zIndex(if (isDragging) 1f else 0f)
                                .graphicsLayer {
                                    if (draggingId == key.id) {
                                        val slot = listState.layoutInfo.visibleItemsInfo
                                            .firstOrNull { it.key == key.id }?.offset ?: 0
                                        translationY = dragVisualTop - slot
                                        scaleX = 1.02f
                                        scaleY = 1.02f
                                        shadowElevation = 16f
                                        shape = RoundedCornerShape(14.dp)
                                        clip = false
                                    }
                                }
                                .fillMaxWidth()
                                .height(56.dp)
                                .background(
                                    when {
                                        isDragging -> Color(0xFF243052)
                                        visible -> Color(0xFF182036)
                                        else -> Color(0xFF141A2A)
                                    },
                                    RoundedCornerShape(14.dp),
                                )
                                .then(
                                    if (isDragging) Modifier.border(
                                        BorderStroke(1.dp, MwbColors.Accent),
                                        RoundedCornerShape(14.dp),
                                    ) else Modifier
                                )
                                .clickable(enabled = draggingId == null) {
                                    onToggleHidden(key.id, !visible)
                                },
                        ) {
                            Text(
                                "%02d".format(index + 1),
                                fontSize = 11.sp,
                                color = if (visible) Color(0xFF5F6B88) else Color(0xFF454F68),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.width(30.dp),
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 6.dp),
                            ) {
                                Text(
                                    key.label(),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (visible) Color(0xFFE4E9F5) else Color(0xFF6E7890),
                                )
                                if (key.hint.isNotEmpty() && key.hint != key.label()) {
                                    Text(
                                        key.hint,
                                        fontSize = 11.sp,
                                        color = if (visible) Color(0xFF78819A) else Color(0xFF454F68),
                                    )
                                }
                            }
                            if (index > 0) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color.Transparent,
                                    border = BorderStroke(1.dp, Color(0xFF3A4668)),
                                    modifier = Modifier.clickable { onMoveToFront(key) },
                                ) {
                                    Text(
                                        t("置顶", "Top"),
                                        fontSize = 11.sp,
                                        color = MwbColors.AccentSoft,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                            Switch(
                                checked = visible,
                                onCheckedChange = { checked -> onToggleHidden(key.id, checked) },
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                    checkedThumbColor = MwbColors.OnAccent,
                                    checkedBorderColor = Color.Transparent,
                                    uncheckedTrackColor = Color(0xFF232B42),
                                    uncheckedThumbColor = Color(0xFF78819A),
                                    uncheckedBorderColor = Color.Transparent,
                                ),
                                modifier = Modifier
                                    .padding(start = 8.dp, end = 10.dp)
                                    .graphicsLayer { scaleX = 0.82f; scaleY = 0.82f },
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text(
                        t("完成", "Done"),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = MwbColors.OnAccent,
                    )
                }
            }
        }
    }
}