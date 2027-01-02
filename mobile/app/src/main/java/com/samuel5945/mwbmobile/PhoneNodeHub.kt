package com.samuel5945.mwbmobile

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ConcurrentHashMap

/**
 * 安卓设备作为「被控屏节点」的全局状态与矩阵拓扑中枢。
 *
 * 线程纪律（同 MwbMatrixHub）：Compose Snapshot State 只在主线程写；
 * 收包线程只读写 @Volatile 字段与 ConcurrentHashMap / synchronized 数据。
 */
object PhoneNodeHub {

    const val DIR_LEFT = 1
    const val DIR_RIGHT = 2
    const val DIR_UP = 3
    const val DIR_DOWN = 4

    data class NeighborTarget(val name: String, val machineId: Int, val dir: Int)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val stateLock = Any()
    private var appContext: Context? = null
    private var initialized = false

    @Volatile var rawEnabled: Boolean = false
        private set
    @Volatile var rawSensitivity: Float = 1f
        private set
    @Volatile var myMachineId: Int = 0
        private set
    @Volatile var myName: String = "Android"
        private set
    @Volatile private var oneRow = false
    @Volatile private var circle = false

    private val slots = arrayOfNulls<String>(4)
    private val nameToId = ConcurrentHashMap<String, Int>()

    // ---- Compose 可观察 UI 状态（仅主线程写） ----
    var enabled by mutableStateOf(false)
        private set
    var sensitivity by mutableStateOf(1f)
        private set
    var a11yReady by mutableStateOf(false)
        private set
    var overlayReady by mutableStateOf(false)
        private set
    var isActive by mutableStateOf(false)
        internal set
    var statusText by mutableStateOf("")
        internal set
    var matrixText by mutableStateOf("")
        private set
    var matrixSlots by mutableStateOf<List<String?>>(listOf(null, null, null, null))
        private set
    var matrixOneRow by mutableStateOf(false)
        private set
    var controllerName by mutableStateOf("")
        internal set

    @Synchronized
    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        PhoneNodeController.init(app)
        if (initialized) {
            refreshPermissions()
            if (rawEnabled) PhoneNodeDiscoveryServer.start(app)
            return
        }
        initialized = true
        val prefs = app.getSharedPreferences("mwb", Context.MODE_PRIVATE)
        rawEnabled = prefs.getBoolean("nodeMode", false)
        rawSensitivity = prefs.getFloat("nodeSens", 1.0f).coerceIn(0.4f, 2.5f)
        enabled = rawEnabled
        sensitivity = rawSensitivity
        refreshPermissions()
        if (rawEnabled) PhoneNodeDiscoveryServer.start(app)
    }

    private var lastAutoConnectAt = 0L

    fun setEnabled(context: Context, value: Boolean) {
        val app = context.applicationContext
        appContext = app
        rawEnabled = value
        app.getSharedPreferences("mwb", Context.MODE_PRIVATE).edit().putBoolean("nodeMode", value).apply()
        mainHandler.post { enabled = value }
        if (!value) {
            PhoneNodeController.deactivate()
            PhoneNodeDiscoveryServer.stop()
        } else {
            PhoneNodeDiscoveryServer.start(app)
        }
        MwbMatrixHub.setNodeMode(value)
        refreshPermissions()
        if (value) {
            ensureNodeConnected(app)
        }
    }

    /**
     * 被控节点自动连入电脑矩阵：打开节点开关、无障碍服务上线、前台服务被系统重启时调用。
     * 已连接或缺少电脑/安全码配置时不动作；3 秒节流防重复并发拉起。
     */
    fun ensureNodeConnected(context: Context) {
        val app = context.applicationContext
        appContext = app
        val prefs = app.getSharedPreferences("mwb", Context.MODE_PRIVATE)
        if (!rawEnabled) {
            rawEnabled = prefs.getBoolean("nodeMode", false)
            mainHandler.post { enabled = rawEnabled }
        }
        if (!rawEnabled) return

        // 保活服务与矩阵连接是两个独立状态：系统停止 FGS 后，旧 TCP/矩阵状态可能仍在，
        // 不能因为 anyWorking=true 就跳过服务恢复，否则节点看似在线却随时会被系统冻结。
        if (!MwbService.running) {
            try {
                MwbService.start(app)
            } catch (e: Exception) {
                android.util.Log.e("PhoneNodeHub", "MwbService.start failed", e)
            }
        }
        if (MwbMatrixHub.matrix != null && MwbMatrixHub.anyWorking) return

        synchronized(stateLock) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastAutoConnectAt < 3000L) return
            lastAutoConnectAt = now
        }

        val pcs = loadPcs(prefs)
        val key = prefs.getString("key", "") ?: ""
        if (pcs.isEmpty() || key.isEmpty()) {
            android.util.Log.w("PhoneNodeHub", "ensureNodeConnected skipped: pcs=${pcs.size}, hasKey=${key.isNotEmpty()}")
            val reason = if (pcs.isEmpty()) {
                t("被控已开启，但还没有保存电脑：请先添加电脑后再开启被控", "Node enabled, but no PC saved. Add a PC first")
            } else {
                t("被控已开启，但还没有保存安全码：请填写安全码后再开启被控", "Node enabled, but security key is missing. Enter the key first")
            }
            mainHandler.post { statusText = reason }
            return
        }
        if (statusText.startsWith("被控已开启") || statusText.startsWith("Node enabled")) {
            mainHandler.post { statusText = "" }
        }
        val machineId = prefs.getInt("machineId", 0).let {
            if (it == 0) {
                (1..Int.MAX_VALUE).random().also { id -> prefs.edit().putInt("machineId", id).apply() }
            } else {
                it
            }
        }
        val name = prefs.getString("name", null)?.takeIf { it.isNotBlank() }
            ?: ("Android-" + android.os.Build.MODEL.replace(Regex("[^\\x20-\\x7E]"), "-").take(24))

        android.util.Log.i("PhoneNodeHub", "ensureNodeConnected: auto connect ${pcs.size} pc(s) as $name ($machineId)")
        mainHandler.post {
            if (rawEnabled && (MwbMatrixHub.matrix == null || !MwbMatrixHub.anyWorking)) {
                MwbMatrixHub.connectAll(pcs, key, name, machineId)
            }
        }
    }

    fun updateSensitivity(value: Float) {
        val v = value.coerceIn(0.4f, 2.5f)
        rawSensitivity = v
        appContext?.getSharedPreferences("mwb", Context.MODE_PRIVATE)?.edit()?.putFloat("nodeSens", v)?.apply()
        mainHandler.post { sensitivity = v }
    }

    fun refreshPermissions() {
        val c = appContext ?: return
        mainHandler.post {
            a11yReady = PhoneNodeAccessibilityService.isReady()
            overlayReady = Settings.canDrawOverlays(c)
        }
    }

    /** 建立矩阵连接前调用，返回本次连接是否处于节点模式。 */
    fun onConnectStart(machineId: Int, name: String): Boolean {
        myMachineId = machineId
        myName = name.take(32).trim()
        synchronized(stateLock) {
            slots.fill(null)
            oneRow = false
            circle = false
        }
        nameToId.clear()
        updateMatrixText()
        return rawEnabled
    }

    fun rememberPeerId(name: String, machineId: Int) {
        if (name.isNotBlank() && machineId != 0) {
            nameToId[name.trim().lowercase()] = machineId
        }
    }

    fun machineIdForName(name: String): Int {
        if (name.isBlank()) return 0
        return nameToId[name.trim().lowercase()] ?: 0
    }

    /**
     * 手机端拖动矩阵格子换位：先立即更新本机槽位（跨屏相邻关系 resolveNeighbor 与 UI 即时生效），
     * 再把新顺序回发给所有已连接电脑落盘同步；电脑后续下发的 Matrix 包也会带这套新顺序。
     */
    fun reorderMatrixSlots(newSlots: List<String?>, oneRowFlag: Boolean) {
        if (newSlots.size != 4) return
        val ordered = newSlots.map { it?.trim()?.takeIf { s -> s.isNotEmpty() } }
        val circleFlag = synchronized(stateLock) {
            for (i in 0 until 4) slots[i] = ordered[i]
            oneRow = oneRowFlag
            circle
        }
        updateMatrixText()
        val synced = MwbMatrixHub.matrix?.broadcastMatrixLayout(ordered, oneRowFlag, circleFlag) ?: false
        android.util.Log.i("PhoneNodeHub", "matrix reordered from phone (syncedToPc=$synced): ${ordered.joinToString(",")}")
    }

    fun onDisconnect() {
        PhoneNodeController.deactivate()
        nameToId.clear()
        synchronized(stateLock) {
            slots.fill(null)
        }
        updateMatrixText()
    }

    private fun updateMatrixText() {
        mainHandler.post {
            val list = synchronized(stateLock) { slots.map { it?.takeIf { s -> s.isNotBlank() } } }
            val display = list.map { n ->
                if (n == null) "—"
                else if (n.equals(myName, ignoreCase = true)) "[本机] $n" else n
            }
            val text = if (display.all { it == "—" }) {
                ""
            } else if (oneRow) {
                display.joinToString("  →  ")
            } else {
                "${display[0]}    |    ${display[1]}\n${display[2]}    |    ${display[3]}"
            }
            if (matrixText != text) matrixText = text
            if (matrixSlots != list) matrixSlots = list
            if (matrixOneRow != oneRow) matrixOneRow = oneRow
        }
    }

    /** 根据矩阵布局计算某方向相邻目标；该方向无相邻槽位或目标 machineId 未学到时返回 null（停在边缘，不乱弹回电脑）。 */
    fun resolveNeighbor(dir: Int, fallbackId: Int, fallbackName: String): NeighborTarget? {
        var targetName: String? = null
        var targetId = 0

        synchronized(stateLock) {
            val mySlot = slots.indexOfFirst { it != null && it.equals(myName, ignoreCase = true) }
            if (mySlot in 0..3) {
                val tSlot: Int = if (oneRow) {
                    if (dir == DIR_UP || dir == DIR_DOWN) {
                        -1
                    } else {
                        val step = if (dir == DIR_LEFT) -1 else 1
                        var found = -1
                        for (k in 1..3) {
                            val raw = mySlot + step * k
                            val idx = if (circle) raw.mod(4) else {
                                if (raw !in 0..3) continue else raw
                            }
                            val candidate = slots[idx]
                            if (!candidate.isNullOrBlank()) {
                                found = idx
                                break
                            }
                        }
                        found
                    }
                } else {
                    val row = mySlot / 2
                    val col = mySlot % 2
                    when (dir) {
                        DIR_RIGHT -> when {
                            col == 0 -> mySlot + 1
                            circle -> mySlot - 1
                            else -> -1
                        }
                        DIR_LEFT -> when {
                            col == 1 -> mySlot - 1
                            circle -> mySlot + 1
                            else -> -1
                        }
                        DIR_DOWN -> when {
                            row == 0 -> mySlot + 2
                            circle -> mySlot - 2
                            else -> -1
                        }
                        DIR_UP -> when {
                            row == 1 -> mySlot - 2
                            circle -> mySlot + 2
                            else -> -1
                        }
                        else -> -1
                    }
                }
                if (tSlot in 0..3) targetName = slots[tSlot]?.trim()
            }
        }

        if (!targetName.isNullOrBlank()) {
            targetId = nameToId[targetName.lowercase()] ?: 0
        }

        // 只按真实矩阵槽位切机：该方向没有相邻槽（或还没学到对方 machineId）时返回 null，
        // 让光标停在屏幕内边缘，绝不兜底退回最近控制端——否则推到空白方向就会瞬间弹回电脑。
        if (targetId == 0 || targetId == myMachineId) {
            return null
        }
        return NeighborTarget(targetName!!, targetId, dir)
    }

    val packetListener = object : MwbConnection.NodeListener {
        override fun onPeerReady(peerName: String, peerId: Int) {
            if (peerName.isNotBlank() && peerId != 0) {
                nameToId[peerName.trim().lowercase()] = peerId
            }
        }

        override fun onMouse(conn: MwbConnection, des: Int, x: Int, y: Int, wheel: Int, flags: Int) {
            PhoneNodeController.onMouse(conn, des, x, y, wheel, flags)
        }

        override fun onKeyboard(conn: MwbConnection, des: Int, vk: Int, flags: Int) {
            PhoneNodeController.onKeyboard(conn, des, vk, flags)
        }

        override fun onHideMouse(conn: MwbConnection, des: Int) {
            if (des == myMachineId || des == MwbProtocol.ID_ALL) {
                PhoneNodeController.deactivate()
            }
        }

        override fun onMachineSwitched(conn: MwbConnection, des: Int) {
            if (des == myMachineId) {
                PhoneNodeController.onMachineSwitched(conn)
            }
        }

        override fun onMatrix(slot: Int, name: String, oneRowFlag: Boolean, circleFlag: Boolean) {
            if (slot !in 0..3) return
            android.util.Log.d("PhoneNodeHub", "onMatrix slot=$slot name='$name' oneRow=$oneRowFlag circle=$circleFlag")
            var changed = false
            synchronized(stateLock) {
                if (slots[slot] != name || oneRow != oneRowFlag || circle != circleFlag) {
                    slots[slot] = name
                    oneRow = oneRowFlag
                    circle = circleFlag
                    changed = true
                }
            }
            if (changed) updateMatrixText()
        }
    }
}
