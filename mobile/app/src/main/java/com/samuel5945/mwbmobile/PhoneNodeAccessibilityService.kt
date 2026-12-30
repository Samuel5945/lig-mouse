package com.samuel5945.mwbmobile

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 安卓设备作为「被控屏」时的本机输入注入器（免 root）。
 *
 * 所有手势状态只在主线程（mainHandler）读写，代次号（flightGen）防止过期回调误清新手势：
 * - 左键：按下先记状态，移动超阈值才起「续笔（willContinue）」拖动；未拖动松开视为点击。
 * - 点击/右键长按/滚轮都进同一执行门（inFlight 空闲才发），杜绝 Android 拒绝重叠手势导致丢点。
 * - 文字/删字/选区/剪贴板统一进同一主线程队列，文本先合批再执行后续按键，保证先后顺序。
 */
class PhoneNodeAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: PhoneNodeAccessibilityService? = null
            private set

        fun isReady(): Boolean = instance != null
    }

    /** onServiceConnected 已回调、系统确认手势能力可用（ColorOS 可能延迟/漏回调）。 */
    @Volatile
    var serviceConnected: Boolean = false
        private set

    private val mainHandler = Handler(Looper.getMainLooper())
    private val density by lazy { resources.displayMetrics.density }
    private var lastRejectNoticeAt = 0L

    // ---- 以下字段仅在主线程访问 ----
    private var inFlight = false
    private var flightGen = 0
    private var lastDispatchAt = 0L

    private var leftHeld = false
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var dragX = 0f
    private var dragY = 0f
    private var fingerX = 0f
    private var fingerY = 0f
    private var dragging = false
    private var prevStroke: GestureDescription.StrokeDescription? = null

    private var endPending = false
    private var endX = 0f
    private var endY = 0f

    private class SimpleTask(val durationMs: Long, val run: () -> Unit)
    private val tasks = ArrayDeque<SimpleTask>()
    private var pendingScrollNotches = 0f

    private val textBuf = StringBuilder()
    private var textFlushScheduled = false
    private var textFlushRetries = 0

    // Compose 的 AccessibilityNodeInfo.text 可能滞后于 ACTION_SET_TEXT。
    // 记录最后一次成功写入，避免连续字符都基于旧快照而互相覆盖。
    private var shadowNode: AccessibilityNodeInfo? = null
    private var shadowText: String? = null
    private var shadowRawText: String? = null
    private var shadowSelStart = -1
    private var shadowSelEnd = -1

    private val pump = object : Runnable {
        override fun run() {
            tick()
            if (leftHeld || endPending || inFlight || tasks.isNotEmpty() || abs(pendingScrollNotches) > 0.01f) {
                mainHandler.postDelayed(this, 24L)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        // 部分 ColorOS/Android 16 版本系统已 Bound 却不及时回调 onServiceConnected；
        // onCreate 即登记实例，避免权限页显示已开启而 App 仍判定“待授权”。
        instance = this
        PhoneNodeHub.init(this)
        PhoneNodeHub.refreshPermissions()
        PhoneNodeHub.ensureNodeConnected(this)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        serviceConnected = true
        PhoneNodeHub.init(this)
        PhoneNodeHub.refreshPermissions()
        // 被控节点模式开启时，无障碍服务上线即自动连入电脑矩阵（进程冷启动无需先打开界面）。
        PhoneNodeHub.ensureNodeConnected(this)
    }

    override fun onAccessibilityEvent(event: android.view.accessibility.AccessibilityEvent?) {
        // 不需要监听窗口事件；文本/焦点按需从 rootInActiveWindow 查询
    }

    override fun onInterrupt() {
        mainHandler.post { cancelAllInternal() }
    }

    override fun onDestroy() {
        mainHandler.post { cancelAllInternal() }
        // 系统重绑时新实例可能先回调 onServiceConnected；旧实例不能误清掉新实例。
        if (instance === this) {
            instance = null
            serviceConnected = false
        }
        PhoneNodeHub.refreshPermissions()
        super.onDestroy()
    }

    // ------------------------------------------------------------------
    // 对外线程安全接口（内部全部切到主线程）
    // ------------------------------------------------------------------

    fun movePointer(x: Float, y: Float) = mainHandler.post {
        dragX = x
        dragY = y
        if (leftHeld) schedulePump()
    }

    fun leftDown(x: Float, y: Float) = mainHandler.post {
        if (!leftHeld) {
            leftHeld = true
            downX = x; downY = y
            dragX = x; dragY = y
            fingerX = x; fingerY = y
            downAt = System.currentTimeMillis()
        } else {
            dragX = x; dragY = y
        }
        schedulePump()
    }

    fun leftUp(x: Float, y: Float) = mainHandler.post {
        if (!leftHeld) return@post
        dragX = x; dragY = y
        leftHeld = false
        if (dragging) {
            endPending = true
            endX = x; endY = y
        } else {
            val held = System.currentTimeMillis() - downAt
            if (held >= 480L) {
                val hx = downX; val hy = downY
                tasks.addLast(SimpleTask(520L) { startLongPress(hx, hy) })
            } else {
                tasks.addLast(SimpleTask(55L) { startTap(downX, downY) })
            }
        }
        schedulePump()
    }

    fun leftClick(x: Float, y: Float) = mainHandler.post {
        tasks.addLast(SimpleTask(55L) { startTap(x, y) })
        schedulePump()
    }

    fun rightClick(x: Float, y: Float) = mainHandler.post {
        tasks.addLast(SimpleTask(520L) { startLongPress(x, y) })
        schedulePump()
    }

    /** 滚轮：notches > 0 表示向上滚（内容向上），在触屏上对应手指向下滑动。 */
    fun scroll(notches: Float) = mainHandler.post {
        pendingScrollNotches += notches
        schedulePump()
    }

    fun enqueueText(s: String) = mainHandler.post {
        textBuf.append(s)
        if (!textFlushScheduled) {
            textFlushScheduled = true
            textFlushRetries = 0
            mainHandler.postDelayed({ flushText() }, 32L)
        }
        schedulePump()
    }

    fun deleteBackward() = mainHandler.post {
        flushText()
        editText { cur, s, e ->
            if (s != e) {
                Triple(cur.substring(0, s) + cur.substring(e), s, s)
            } else if (s > 0) {
                val cpStart = cur.offsetByCodePoints(s, -1)
                Triple(cur.substring(0, cpStart) + cur.substring(s), cpStart, cpStart)
            } else null
        }
    }

    fun deleteForward() = mainHandler.post {
        flushText()
        editText { cur, s, e ->
            if (s != e) {
                Triple(cur.substring(0, s) + cur.substring(e), s, s)
            } else if (s < cur.length) {
                val cpEnd = cur.offsetByCodePoints(s, 1)
                Triple(cur.substring(0, s) + cur.substring(cpEnd), s, s)
            } else null
        }
    }

    fun pressEnter() = mainHandler.post {
        flushText()
        val node = focusedEditable()
        if (node != null && Build.VERSION.SDK_INT >= 30) {
            val imeAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER
            val supported = node.actionList.any { it.id == imeAction.id }
            if (supported && node.performAction(imeAction.id)) {
                clearTextShadow()
                return@post
            }
        }
        insertTextAtSelection("\n")
    }

    fun moveCursorDelta(delta: Int, extend: Boolean) = mainHandler.post {
        flushText()
        val node = focusedEditable() ?: return@post
        val cur = node.text?.toString() ?: ""
        var s = node.textSelectionStart
        var e = node.textSelectionEnd
        if (s !in 0..cur.length || e !in 0..cur.length) { s = cur.length; e = cur.length }
        if (extend) {
            e = (e + delta).coerceIn(0, cur.length)
        } else {
            val base = if (s != e) (if (delta < 0) minOf(s, e) else maxOf(s, e)) else s
            s = (base + delta).coerceIn(0, cur.length)
            e = s
        }
        setSelectionArgs(node, s, e)
    }

    fun moveCursorHomeEnd(toEnd: Boolean, extend: Boolean) = mainHandler.post {
        flushText()
        val node = focusedEditable() ?: return@post
        val len = node.text?.length ?: 0
        var s = node.textSelectionStart
        var e = node.textSelectionEnd
        if (s < 0 || e < 0) { s = 0; e = len }
        val pos = if (toEnd) len else 0
        if (extend) setSelectionArgs(node, s, pos) else setSelectionArgs(node, pos, pos)
    }

    fun moveCursorVertical(up: Boolean, extend: Boolean) = mainHandler.post {
        flushText()
        val node = focusedEditable() ?: return@post
        val cur = node.text?.toString() ?: return@post
        var s = node.textSelectionStart
        var e = node.textSelectionEnd
        if (s !in 0..cur.length || e !in 0..cur.length) { s = cur.length; e = cur.length }
        val caret = if (s != e && !extend) (if (up) minOf(s, e) else maxOf(s, e)) else e
        val lineStart = cur.lastIndexOf('\n', (caret - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
        val col = (caret - lineStart).coerceAtLeast(0)
        val target: Int = if (up) {
            if (lineStart == 0) 0
            else {
                val prevEnd = lineStart - 1
                val prevStart = cur.lastIndexOf('\n', (prevEnd - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
                prevStart + col.coerceAtMost(prevEnd - prevStart)
            }
        } else {
            val nextNl = cur.indexOf('\n', caret).let { if (it < 0) cur.length else it }
            if (nextNl >= cur.length) cur.length
            else {
                val nextStart = nextNl + 1
                val nextEnd = cur.indexOf('\n', nextStart).let { if (it < 0) cur.length else it }
                nextStart + col.coerceAtMost(nextEnd - nextStart)
            }
        }
        if (extend) {
            setSelectionArgs(node, s, target)
        } else {
            setSelectionArgs(node, target, target)
        }
    }

    fun selectAll() = mainHandler.post {
        flushText()
        val node = focusedEditable() ?: return@post
        setSelectionArgs(node, 0, node.text?.length ?: 0)
    }

    fun clipboardAction(action: Int) = mainHandler.post {
        flushText()
        focusedEditable()?.performAction(action)
        clearTextShadow()
    }

    fun focusNextField() = mainHandler.post {
        flushText()
        val root = rootInActiveWindow ?: return@post
        val cur = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val all = mutableListOf<AccessibilityNodeInfo>()
        collectEditables(root, all, 0)
        if (all.isNotEmpty()) {
            val idx = all.indexOfFirst { it == cur }
            val next = all[(idx + 1).mod(all.size)]
            next.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            next.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } else {
            insertTextAtSelection("  ")
        }
    }

    fun cancelAll() = mainHandler.post { cancelAllInternal() }

    // ------------------------------------------------------------------
    // 手势状态机（主线程）
    // ------------------------------------------------------------------

    private fun schedulePump() {
        mainHandler.removeCallbacks(pump)
        mainHandler.post(pump)
    }

    private fun tick() {
        if (endPending) {
            if (!inFlight) {
                endPending = false
                dragging = false
                val ps = prevStroke
                prevStroke = null
                val p = Path().apply {
                    moveTo(fingerX, fingerY)
                    lineTo(endX, endY)
                }
                val stroke = ps?.continueStroke(p, 0L, 30L, false)
                    ?: GestureDescription.StrokeDescription(p, 0L, 30L, false)
                dispatchTracked(GestureDescription.Builder().addStroke(stroke).build(), 30L)
            }
            return
        }

        if (leftHeld) {
            if (!dragging) {
                val dist = hypot(dragX - downX, dragY - downY)
                if (!inFlight && dist > 6f * density) {
                    dragging = true
                    val p = Path().apply { moveTo(fingerX, fingerY); lineTo(dragX, dragY) }
                    val stroke = GestureDescription.StrokeDescription(p, 0L, 35L, true)
                    prevStroke = stroke
                    fingerX = dragX; fingerY = dragY
                    lastDispatchAt = System.currentTimeMillis()
                    dispatchTracked(GestureDescription.Builder().addStroke(stroke).build(), 35L)
                }
            } else if (!inFlight) {
                val now = System.currentTimeMillis()
                val dist = hypot(dragX - fingerX, dragY - fingerY)
                if (dist >= 2f) {
                    val p = Path().apply { moveTo(fingerX, fingerY); lineTo(dragX, dragY) }
                    val stroke = prevStroke?.continueStroke(p, 0L, 28L, true)
                        ?: GestureDescription.StrokeDescription(p, 0L, 28L, true)
                    prevStroke = stroke
                    fingerX = dragX; fingerY = dragY
                    lastDispatchAt = now
                    dispatchTracked(GestureDescription.Builder().addStroke(stroke).build(), 28L)
                } else if (now - lastDispatchAt > 200L) {
                    // 持续按住不动时发 0.4px 微段维持续笔链，防止系统续笔超时自动抬手
                    val p = Path().apply { moveTo(fingerX, fingerY); lineTo(fingerX + 0.4f, fingerY) }
                    val stroke = prevStroke?.continueStroke(p, 0L, 20L, true)
                        ?: GestureDescription.StrokeDescription(p, 0L, 20L, true)
                    prevStroke = stroke
                    lastDispatchAt = now
                    dispatchTracked(GestureDescription.Builder().addStroke(stroke).build(), 20L)
                }
            }
            return
        }

        // 没有按住左键：串行执行排队任务或滚轮滑动
        if (!inFlight && tasks.isNotEmpty()) {
            val t = tasks.removeFirst()
            t.run()
        } else if (!inFlight && abs(pendingScrollNotches) >= 0.5f) {
            val n = pendingScrollNotches
            pendingScrollNotches = 0f
            val x = dragX
            val y = dragY
            tasks.addLast(SimpleTask(90L) { startScroll(x, y, n) })
        }
    }

    private fun startTap(x: Float, y: Float) {
        // 部分 OEM 对只有 moveTo 的退化 Path 不触发点击：补一个极小 lineTo 保证路径非退化。
        val p = Path().apply { moveTo(x, y); lineTo(x + 0.5f, y) }
        dispatchTracked(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0L, 50L)).build(), 50L, retryLeft = 1)
    }

    private fun startLongPress(x: Float, y: Float) {
        val p = Path().apply { moveTo(x, y); lineTo(x + 0.5f, y) }
        dispatchTracked(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0L, 500L)).build(), 500L, retryLeft = 1)
    }

    private fun startScroll(x: Float, y: Float, notches: Float) {
        val h = resources.displayMetrics.heightPixels
        val clamped = notches.coerceIn(-8f, 8f)
        // Windows 正滚轮=向上滚；触屏手指向下滑（y 增大）实现向上滚
        val dy = (clamped * 42f * density).coerceIn(-h * 0.35f, h * 0.35f)
        val startY = (y - dy * 0.5f).coerceIn(10f, h - 10f)
        val endY = (y + dy * 0.5f).coerceIn(10f, h - 10f)
        val p = Path().apply { moveTo(x, startY); lineTo(x, endY) }
        dispatchTracked(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0L, 90L)).build(), 90L, retryLeft = 1)
    }

    private fun dispatchTracked(desc: GestureDescription, durationMs: Long, retryLeft: Int = 0) {
        inFlight = true
        val g = ++flightGen
        lastDispatchAt = System.currentTimeMillis()
        val cb = object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) { finishFlight(g) }
            override fun onCancelled(gestureDescription: GestureDescription?) { finishFlight(g) }
        }
        var err: Throwable? = null
        val accepted = try {
            dispatchGesture(desc, cb, null)
        } catch (e: Exception) {
            err = e
            false
        }
        if (!accepted) {
            finishFlight(g)
            android.util.Log.e("PhoneNodeA11y", "dispatchGesture rejected (retryLeft=$retryLeft, connected=$serviceConnected)", err)
            if (retryLeft > 0) {
                mainHandler.postDelayed({ dispatchTracked(desc, durationMs, retryLeft - 1) }, 80L)
            } else {
                val now = System.currentTimeMillis()
                if (now - lastRejectNoticeAt > 3000L) {
                    lastRejectNoticeAt = now
                    mainHandler.post {
                        PhoneNodeHub.statusText = t(
                            "系统拒绝了点击/手势注入：请到系统设置关闭再重新开启「无界鼠标」无障碍服务",
                            "Gesture injection rejected: toggle the accessibility service off/on in system settings",
                        )
                    }
                }
            }
            return
        }
        mainHandler.postDelayed({ finishFlight(g) }, (durationMs + 180L).coerceAtLeast(120L))
    }

    private fun finishFlight(g: Int) {
        if (g == flightGen) inFlight = false
    }

    private fun cancelAllInternal() {
        tasks.clear()
        pendingScrollNotches = 0f
        textBuf.setLength(0)
        textFlushScheduled = false
        textFlushRetries = 0
        val wasDragging = dragging
        val ps = prevStroke
        leftHeld = false
        if (wasDragging && ps != null) {
            // 即使上一段续笔仍在 inFlight，也必须等它结束后补发 willContinue=false 抬手；
            // 直接作废旧 flight 会把系统侧手指永久留在按下状态。
            dragging = true
            prevStroke = ps
            endPending = true
            endX = fingerX
            endY = fingerY
            schedulePump()
            return
        }
        dragging = false
        endPending = false
        prevStroke = null
        flightGen++
        inFlight = false
    }

    // ------------------------------------------------------------------
    // 节点文本编辑工具（主线程）
    // ------------------------------------------------------------------

    private fun flushText() {
        // 与点击/手势共用执行门，避免焦点尚未落定时把首批字符丢掉。
        if (inFlight || leftHeld || endPending) {
            mainHandler.postDelayed({ flushText() }, 24L)
            return
        }
        textFlushScheduled = false
        if (textBuf.isEmpty()) return
        val s = textBuf.toString()
        textBuf.setLength(0)
        if (insertTextAtSelection(s)) {
            textFlushRetries = 0
        } else if (textFlushRetries < 8) {
            // 焦点/语义树尚未就绪时短暂重试；保持原顺序，不静默丢字。
            textBuf.insert(0, s)
            textFlushScheduled = true
            textFlushRetries++
            mainHandler.postDelayed({ flushText() }, 48L)
        } else {
            textFlushRetries = 0
        }
    }

    private fun insertTextAtSelection(insert: String): Boolean {
        return editText { cur, s, e ->
            val next = cur.substring(0, s) + insert + cur.substring(e)
            Triple(next, s + insert.length, s + insert.length)
        }
    }

    private inline fun editText(transform: (String, Int, Int) -> Triple<String, Int, Int>?): Boolean {
        val node = focusedEditable() ?: return false
        val raw = node.text?.toString() ?: ""
        val shadow = shadowText
        val sameNode = shadowNode == node && shadow != null
        // raw 没变化说明 Compose 快照尚未刷新；raw 已等于 shadow 则可继续安全追加。
        // 若 raw 以其他方式变化（用户/IME/别的字段），放弃影子并重新以真实内容为准。
        val useShadow = sameNode && (raw == shadowRawText || raw == shadow)
        val cur = if (useShadow) shadow!! else raw
        var s = if (useShadow) shadowSelStart else node.textSelectionStart
        var e = if (useShadow) shadowSelEnd else node.textSelectionEnd
        if (s !in 0..cur.length || e !in s..cur.length) { s = cur.length; e = cur.length }
        val res = transform(cur, s, e) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, res.first)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, res.second)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, res.third)
        }
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (ok) {
            shadowNode = node
            shadowText = res.first
            shadowRawText = raw
            shadowSelStart = res.second
            shadowSelEnd = res.third
        } else {
            clearTextShadow()
        }
        return ok
    }

    private fun clearTextShadow() {
        shadowNode = null
        shadowText = null
        shadowRawText = null
        shadowSelStart = -1
        shadowSelEnd = -1
    }

    private fun setSelectionArgs(node: AccessibilityNodeInfo, start: Int, end: Int) {
        val args = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, end)
        }
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args)
        if (ok && shadowNode == node) {
            shadowSelStart = start
            shadowSelEnd = end
        }
    }

    private fun focusedEditable(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && focused.isEditable) return focused
        val all = mutableListOf<AccessibilityNodeInfo>()
        collectEditables(root, all, 0)
        return all.firstOrNull()
    }

    private fun collectEditables(node: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>, depth: Int) {
        if (node == null || depth > 25 || out.size >= 40) return
        if (node.isEditable && node.isEnabled) out.add(node)
        for (i in 0 until node.childCount) {
            collectEditables(node.getChild(i), out, depth + 1)
        }
    }
}
