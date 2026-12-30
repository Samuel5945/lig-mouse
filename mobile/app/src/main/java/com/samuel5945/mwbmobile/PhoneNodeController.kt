package com.samuel5945.mwbmobile

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs

/**
 * 安卓设备被控节点的「虚拟光标 + 输入路由」控制器。
 * PC 切到本机后，鼠标/键盘包经此转成安卓本机触摸手势、文字与系统动作。
 * 安卓原生鼠标指针不会被无障碍驱动，因此用悬浮橘猫光标负责视觉定位与越界切屏。
 */
object PhoneNodeController {

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var overlay: PhoneNodeOverlay? = null
    private var watchdogStarted = false

    @Volatile private var activeVolatile = false
    private var active = false
    private var rawVx = 0f
    private var rawVy = 0f
    private var leftDown = false
    private var activatedAt = 0L
    private var lastSwitchAt = 0L
    private var lastHintAt = 0L
    private var armed = false

    private var lastControllerId = 0
    private var lastControllerName = ""
    private var activeConn: MwbConnection? = null

    private var shiftDown = false
    private var ctrlDown = false
    private var altDown = false
    private var capsLock = false

    @Synchronized
    fun init(context: Context) {
        appContext = context.applicationContext
        if (overlay == null) overlay = PhoneNodeOverlay(context.applicationContext)
        if (!watchdogStarted) {
            watchdogStarted = true
            mainHandler.postDelayed(watchdog, 2000L)
        }
    }

    private val watchdog = object : Runnable {
        override fun run() {
            val app = appContext
            if (app != null) {
                val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
                val connDown = activeVolatile && (activeConn == null || activeConn?.state != MwbConnection.State.CONNECTED)
                val needOff = !pm.isInteractive || !Settings.canDrawOverlays(app) || !PhoneNodeAccessibilityService.isReady() || connDown
                if ((PhoneNodeHub.isActive || activeVolatile) && needOff) deactivate()
                // 节点模式负责自动恢复，不依赖主界面是否打开：保活被杀或矩阵掉线都在这里拉起。
                if (PhoneNodeHub.rawEnabled &&
                    (!MwbService.running || MwbMatrixHub.matrix == null || !MwbMatrixHub.anyWorking)
                ) {
                    PhoneNodeHub.ensureNodeConnected(app)
                }
            }
            PhoneNodeHub.refreshPermissions()
            mainHandler.postDelayed(this, 2000L)
        }
    }

    fun isActive(): Boolean = activeVolatile

    fun deactivate() {
        synchronized(lock) {
            active = false
            activeVolatile = false
            leftDown = false
            shiftDown = false
            ctrlDown = false
            altDown = false
            activeConn = null
        }
        overlay?.hide()
        overlay?.setPressed(false)
        PhoneNodeAccessibilityService.instance?.cancelAll()
        mainHandler.post {
            PhoneNodeHub.isActive = false
            PhoneNodeHub.statusText = ""
            PhoneNodeHub.controllerName = ""
        }
    }

    /**
     * 用户在被控态主动「切回电脑」：向最近控制本机的电脑发送 NextMachine（目标=该机 ID、落点屏幕中心），
     * 并立即收起本机悬浮光标与手势状态。返回 false 表示当前没有可回切的连接。
     */
    fun exitToController(): Boolean {
        val conn = activeConn ?: return false
        val destId = if (lastControllerId != 0) lastControllerId else conn.pcMachineId
        if (destId == 0) return false
        val destName = lastControllerName

        synchronized(lock) {
            active = false
            activeVolatile = false
            leftDown = false
            shiftDown = false
            ctrlDown = false
            altDown = false
            lastSwitchAt = System.currentTimeMillis()
        }
        overlay?.setPressed(false)
        overlay?.hide()
        PhoneNodeAccessibilityService.instance?.cancelAll()

        conn.sendNextMachine(destId, 32768, 32768)
        mainHandler.post {
            PhoneNodeHub.isActive = false
            PhoneNodeHub.controllerName = ""
            PhoneNodeHub.statusText = if (destName.isNotBlank()) {
                t("已切回 $destName", "Switched back to $destName")
            } else {
                t("已切回电脑", "Switched back to PC")
            }
        }
        return true
    }

    fun onMachineSwitched(conn: MwbConnection) {
        val app = appContext ?: return
        if (!PhoneNodeHub.rawEnabled) return
        synchronized(lock) {
            if (!Settings.canDrawOverlays(app) || !PhoneNodeAccessibilityService.isReady()) {
                mainHandler.post { PhoneNodeHub.statusText = "请先开启悬浮窗与无障碍权限" }
                return
            }
            val (w, h) = screenSize(app)
            // 每次进入本机都落到屏幕中心：上一次若停在边缘附近，沿用旧坐标容易刚进入又触发回切
            rawVx = w * 0.5f
            rawVy = h * 0.5f
            active = true
            activeVolatile = true
            activatedAt = System.currentTimeMillis()
            lastSwitchAt = activatedAt
            armed = false
            activeConn = conn
            if (conn.pcMachineId != 0) lastControllerId = conn.pcMachineId
            if (conn.peerMachineName.isNotBlank()) lastControllerName = conn.peerMachineName
            shiftDown = false; ctrlDown = false; altDown = false
            val vx = rawVx; val vy = rawVy
            overlay?.show(vx, vy)
            mainHandler.post {
                PhoneNodeHub.isActive = true
                PhoneNodeHub.controllerName = lastControllerName
                PhoneNodeHub.statusText = "鼠标已在本机：滑到屏幕边缘可切回电脑"
            }
        }
    }

    fun onMouse(conn: MwbConnection, des: Int, x: Int, y: Int, wheel: Int, flags: Int) {
        if (!PhoneNodeHub.rawEnabled) return
        val app = appContext ?: return
        val isForMe = des == PhoneNodeHub.myMachineId || des == MwbProtocol.ID_ALL
        if (!isForMe) {
            if (activeVolatile) deactivate()
            return
        }

        val a11y = PhoneNodeAccessibilityService.instance
        if (a11y == null || !Settings.canDrawOverlays(app)) {
            PhoneNodeHub.refreshPermissions()
            mainHandler.post { PhoneNodeHub.statusText = "需在本机开启「悬浮窗」和「无障碍」权限后才能被控制" }
            return
        }

        val wv = screenSize(app)
        val w = wv.first
        val h = wv.second
        val now = System.currentTimeMillis()

        var vx = 0f
        var vy = 0f
        var sendPos = false
        var becameActive = false
        var doLDown = false
        var doLUp = false
        var doRClick = false
        var doMClick = false
        var wheelNotches = 0f
        var switchConn: MwbConnection? = null
        var switchDest = 0
        var switchX = 0
        var switchY = 0
        var switchName = ""
        var noNeighborHint = false

        synchronized(lock) {
            if (!PhoneNodeHub.rawEnabled) return
            activeConn = conn
            if (conn.pcMachineId != 0) lastControllerId = conn.pcMachineId
            if (conn.peerMachineName.isNotBlank()) lastControllerName = conn.peerMachineName

            when (flags) {
                MwbProtocol.WM_MOUSEMOVE -> {
                    if (!active) {
                        active = true
                        activeVolatile = true
                        becameActive = true
                        activatedAt = now
                        armed = false
                        if (rawVx <= 0f || rawVx >= w || rawVy <= 0f || rawVy >= h) {
                            rawVx = w * 0.5f
                            rawVy = h * 0.5f
                        }
                    }
                    val sens = PhoneNodeHub.rawSensitivity
                    if (abs(x) >= 100000 && abs(y) >= 100000) {
                        val dx = if (x < 0) x + 100000 else x - 100000
                        val dy = if (y < 0) y + 100000 else y - 100000
                        rawVx += dx * sens
                        rawVy += dy * sens
                    } else {
                        rawVx = x.coerceIn(0, 65535) / 65535f * w
                        rawVy = y.coerceIn(0, 65535) / 65535f * h
                    }

                    // 必须真正进入屏幕内部一段边距（或停留足够久）才激活越界判定，避免刚滑进来贴边就被弹走
                    val marginPx = 36f * app.resources.displayMetrics.density
                    if (rawVx in marginPx..(w - marginPx) && rawVy in marginPx..(h - marginPx)) armed = true
                    if (now - activatedAt > 1500L) armed = true

                    if (leftDown) {
                        rawVx = rawVx.coerceIn(1f, w - 2f)
                        rawVy = rawVy.coerceIn(1f, h - 2f)
                    } else if (armed && now - lastSwitchAt > 350L && now - activatedAt > 900L) {
                        val dir = when {
                            rawVx <= 0f -> PhoneNodeHub.DIR_LEFT
                            rawVx >= w -> PhoneNodeHub.DIR_RIGHT
                            rawVy <= 0f -> PhoneNodeHub.DIR_UP
                            rawVy >= h -> PhoneNodeHub.DIR_DOWN
                            else -> 0
                        }
                        if (dir != 0) {
                            val neighbor = PhoneNodeHub.resolveNeighbor(dir, lastControllerId, lastControllerName)
                            lastSwitchAt = now
                            if (neighbor != null) {
                                active = false
                                activeVolatile = false
                                leftDown = false
                                switchConn = conn
                                switchDest = neighbor.machineId
                                switchName = neighbor.name
                                // 落点取目标机对侧边缘向内 180/65535：与 PC 的 SwitchLocation 归一坐标约定一致（<200000）
                                val m = 180
                                switchX = when (dir) {
                                    PhoneNodeHub.DIR_LEFT -> 65535 - m
                                    PhoneNodeHub.DIR_RIGHT -> m
                                    else -> (rawVx / w * 65535f).toInt().coerceIn(1500, 64035)
                                }
                                switchY = when (dir) {
                                    PhoneNodeHub.DIR_UP -> 65535 - m
                                    PhoneNodeHub.DIR_DOWN -> m
                                    else -> (rawVy / h * 65535f).toInt().coerceIn(1500, 64035)
                                }
                            } else {
                                rawVx = rawVx.coerceIn(1f, w - 2f)
                                rawVy = rawVy.coerceIn(1f, h - 2f)
                                if (now - lastHintAt > 2500L) {
                                    lastHintAt = now
                                    noNeighborHint = true
                                }
                            }
                        }
                    }
                    vx = rawVx
                    vy = rawVy
                    sendPos = true
                }

                MwbProtocol.WM_LBUTTONDOWN -> {
                    ensureActiveLocked(app, now)
                    leftDown = true
                    vx = rawVx; vy = rawVy
                    doLDown = true
                }

                MwbProtocol.WM_LBUTTONUP -> {
                    if (active) {
                        leftDown = false
                        vx = rawVx; vy = rawVy
                        doLUp = true
                    }
                }

                MwbProtocol.WM_RBUTTONUP -> {
                    ensureActiveLocked(app, now)
                    vx = rawVx; vy = rawVy
                    doRClick = true
                }

                MwbProtocol.WM_MBUTTONUP -> {
                    doMClick = true
                }

                MwbProtocol.WM_MOUSEWHEEL -> {
                    val delta = wheel.toShort().toInt()
                    if (delta != 0) {
                        if (!active) {
                            ensureActiveLocked(app, now)
                            becameActive = true
                            vx = rawVx; vy = rawVy
                            sendPos = true
                        }
                        wheelNotches = (delta / 120f).coerceIn(-6f, 6f)
                    }
                }
            }
        }

        // 离开锁后执行 IPC / 绘图 / 发包
        if (sendPos) {
            a11y.movePointer(vx, vy)
            if (switchConn != null) {
                overlay?.setPressed(false)
                overlay?.hide()
                a11y.cancelAll()
                switchConn.sendNextMachine(switchDest, switchX, switchY)
                mainHandler.post {
                    PhoneNodeHub.isActive = false
                    PhoneNodeHub.controllerName = ""
                    PhoneNodeHub.statusText = "已切到 ${switchName}"
                }
                return
            }
            if (becameActive) {
                overlay?.show(vx, vy)
            }
            overlay?.updatePosition(vx, vy)
        }

        if (becameActive || doLDown) {
            val controllerLabel = synchronized(lock) { lastControllerName }
            mainHandler.post {
                PhoneNodeHub.isActive = activeVolatile
                if (activeVolatile) PhoneNodeHub.controllerName = controllerLabel
                if (activeVolatile && (PhoneNodeHub.statusText.startsWith("需要") || becameActive)) {
                    PhoneNodeHub.statusText = "鼠标已在本机：滑到屏幕边缘可切回电脑"
                }
            }
        }

        when {
            doLDown -> {
                overlay?.setPressed(true)
                overlay?.pulseClick()
                a11y.leftDown(vx, vy)
            }
            doLUp -> {
                overlay?.setPressed(false)
                a11y.leftUp(vx, vy)
            }
            doRClick -> {
                overlay?.pulseClick()
                a11y.rightClick(vx, vy)
            }
            doMClick -> {
                a11y.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            }
        }
        if (wheelNotches != 0f) a11y.scroll(wheelNotches)
        if (noNeighborHint) {
            mainHandler.post { PhoneNodeHub.statusText = "该方向无相邻设备，光标停在边缘（向有设备的方向滑可切走）" }
        }
    }

    private fun ensureActiveLocked(app: Context, now: Long) {
        if (!active) {
            active = true
            activeVolatile = true
            activatedAt = now
            armed = false
            val (w, h) = screenSize(app)
            if (rawVx <= 0f || rawVx >= w || rawVy <= 0f || rawVy >= h) {
                rawVx = w * 0.5f
                rawVy = h * 0.5f
            }
            overlay?.show(rawVx, rawVy)
            val controllerLabel = lastControllerName
            mainHandler.post {
                PhoneNodeHub.isActive = true
                PhoneNodeHub.controllerName = controllerLabel
            }
        }
    }

    private fun screenSize(app: Context): Pair<Int, Int> {
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (android.os.Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            Pair(b.width().coerceAtLeast(1), b.height().coerceAtLeast(1))
        } else {
            val p = android.graphics.Point()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealSize(p)
            Pair(p.x.coerceAtLeast(1), p.y.coerceAtLeast(1))
        }
    }

    // ------------------------------------------------------------------
    // 键盘输入
    // ------------------------------------------------------------------

    fun onKeyboard(conn: MwbConnection, des: Int, vk: Int, flags: Int) {
        if (!PhoneNodeHub.rawEnabled) return
        if (des != PhoneNodeHub.myMachineId && des != MwbProtocol.ID_ALL) return
        val a11y = PhoneNodeAccessibilityService.instance ?: return
        val app = appContext ?: return

        val up = (flags and MwbProtocol.LLKHF_UP) != 0
        val now = System.currentTimeMillis()

        var printText: String? = null
        var action: (() -> Unit)? = null

        synchronized(lock) {
            when (vk) {
                0x10, 0xA0, 0xA1 -> { shiftDown = !up; return }
                0x11, 0xA2, 0xA3 -> { ctrlDown = !up; return }
                0x12, 0xA4, 0xA5 -> { altDown = !up; return }
            }
            if (up) return

            if (vk == 0x14) { // CapsLock
                capsLock = !capsLock
                return
            }

            ensureActiveLocked(app, now)

            // PC 直接发来的 Unicode 自定义包
            if ((flags and MwbProtocol.CUSTOM_UNICODE) != 0) {
                if (vk > 0) printText = String(Character.toChars(vk))
            } else if (ctrlDown) {
                action = when (vk) {
                    0x43 -> ({ a11y.clipboardAction(AccessibilityNodeInfo.ACTION_COPY) }) // Ctrl+C
                    0x58 -> ({ a11y.clipboardAction(AccessibilityNodeInfo.ACTION_CUT) })  // Ctrl+X
                    0x56 -> ({ a11y.clipboardAction(AccessibilityNodeInfo.ACTION_PASTE) }) // Ctrl+V
                    0x41 -> ({ a11y.selectAll() })                                          // Ctrl+A
                    else -> null
                }
            } else if (!altDown) {
                printText = printableChar(vk, shiftDown, capsLock)
                if (printText == null) {
                    action = specialAction(a11y, app, vk, shiftDown)
                }
            }
        }

        val textToSend = printText
        val actToRun = action
        if (textToSend != null) {
            a11y.enqueueText(textToSend)
        } else if (actToRun != null) {
            actToRun.invoke()
        }
    }

    private fun specialAction(a11y: PhoneNodeAccessibilityService, app: Context, vk: Int, shift: Boolean): (() -> Unit)? {
        return when (vk) {
            0x08 -> ({ a11y.deleteBackward() }) // Backspace
            0x2E -> ({ a11y.deleteForward() })  // Delete
            0x0D -> ({ a11y.pressEnter() })     // Enter
            0x1B -> ({ a11y.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) }) // Esc
            0x09 -> ({ a11y.focusNextField() }) // Tab
            0x25 -> ({ a11y.moveCursorDelta(-1, shift) })
            0x27 -> ({ a11y.moveCursorDelta(1, shift) })
            0x26 -> ({ a11y.moveCursorVertical(up = true, extend = shift) })
            0x28 -> ({ a11y.moveCursorVertical(up = false, extend = shift) })
            0x24 -> ({ a11y.moveCursorHomeEnd(false, shift) })
            0x23 -> ({ a11y.moveCursorHomeEnd(true, shift) })
            0x5B -> ({ a11y.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }) // Win
            0xAF -> ({ adjustVolume(app, AudioManager.ADJUST_RAISE) })
            0xAE -> ({ adjustVolume(app, AudioManager.ADJUST_LOWER) })
            0xAD -> ({ adjustVolume(app, AudioManager.ADJUST_TOGGLE_MUTE) })
            else -> null
        }
    }

    private fun adjustVolume(app: Context, direction: Int) {
        try {
            val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        } catch (_: Exception) {
        }
    }

    private fun printableChar(vk: Int, shift: Boolean, caps: Boolean): String? {
        if (vk in 0x41..0x5A) {
            val upper = shift xor caps
            val c = 'a' + (vk - 0x41)
            return (if (upper) c.uppercaseChar() else c).toString()
        }
        if (vk in 0x30..0x39) {
            val unshifted = "0123456789"
            val shifted = ")!@#\$%^&*("
            return (if (shift) shifted[vk - 0x30] else unshifted[vk - 0x30]).toString()
        }
        val pair: Pair<Char, Char>? = when (vk) {
            0x20 -> ' ' to ' '
            0xBA -> ';' to ':'
            0xBB -> '=' to '+'
            0xBC -> ',' to '<'
            0xBD -> '-' to '_'
            0xBE -> '.' to '>'
            0xBF -> '/' to '?'
            0xC0 -> '`' to '~'
            0xDB -> '[' to '{'
            0xDC -> '\\' to '|'
            0xDD -> ']' to '}'
            0xDE -> '\'' to '"'
            else -> null
        }
        return pair?.let { (if (shift) it.second else it.first).toString() }
    }
}
