package com.samuel5945.mwbmobile

import android.util.Log

/** 一台目标 PC 的连接配置（多机矩阵的成员）。 */
data class PcConfig(val ip: String, val port: Int, val label: String)

/**
 * 多机矩阵：同时连接矩阵内所有可达 PC，输入事件路由到「当前控制目标」。
 *
 * 线程纪律（重要——曾因连接线程直写 Compose 快照状态卡死主线程重组）：
 * - 本类对外的 chips/connectedCount/currentTarget* 全部是 @Volatile 普通字段，
 *   由连接线程回调刷新，**不含任何 Compose 快照状态写**；
 * - Compose 可观察的 UI 镜像由 MwbMatrixHub 在主线程统一同步；
 * - connectionsLock 仅保护列表增删改查，临界区内无 IO/无 Compose 写。
 */
class MwbMatrix(
    private val pcs: List<PcConfig>,
    private val securityKey: String,
    private val machineName: String,
    machineId: Int,
    private val listener: Listener,
    private var nodeMode: Boolean = false,
) : MwbInputHost {

    interface Listener {
        /** 单台 PC 的连接状态变化。hostPort 形如 "ip:port"。 */
        fun onMachineState(label: String, hostPort: String, state: MwbConnection.State, detail: String?)

        /** 当前控制目标切换（自动切屏或手动点选）。 */
        fun onTargetSwitched(label: String?)
    }

    data class MachineChip(val label: String, val machineId: Int, val isCurrent: Boolean)

    data class NodeTarget(val label: String, val machineId: Int)

    private val myMachineId = machineId
    private val connectionsLock = Any()
    private val connections = mutableListOf<MwbConnection>()
    private val labelById = mutableMapOf<Int, String>()

    // ---- @Volatile 普通字段：连接线程写，UI 主线程读（经 Hub 同步到 Compose 状态）----
    @Volatile
    var chips: List<MachineChip> = emptyList()
        private set

    @Volatile
    var connectedCount: Int = 0
        private set

    @Volatile
    var currentTargetId: Int = 0
        private set

    @Volatile
    var currentTargetLabel: String? = null
        private set

    @Volatile
    private var currentTargetConn: MwbConnection? = null

    private val nodeTargetsLock = Any()
    private val nodeTargets = LinkedHashMap<Int, NodeTarget>()

    @Volatile
    var currentNodeTarget: NodeTarget? = null
        private set

    fun connectAll() {
        synchronized(connectionsLock) {
            pcs.forEach { pc ->
                if (connections.any { it.host == pc.ip && it.port == pc.port }) {
                    return@forEach
                }
                val conn = MwbConnection(pc.ip, pc.port, securityKey, machineName, myMachineId) { s, d ->
                    onConnState(pc, s, d)
                }
                conn.label = pc.label
                conn.broadcastNodeMode = nodeMode
                conn.nodeListener = PhoneNodeHub.packetListener
                conn.onNextMachine = { id -> switchTo(id) }
                connections.add(conn)
                Log.i(TAG, "matrix connect: ${pc.label} ${pc.ip}:${pc.port}")
                conn.start()
            }
        }
    }

    fun disconnectAll() {
        val conns = synchronized(connectionsLock) {
            val c = connections.toList()
            connections.clear()
            c
        }
        synchronized(labelById) { labelById.clear() }
        currentNodeTarget?.let { nt ->
            conns.firstOrNull { it.state == MwbConnection.State.CONNECTED }?.sendHideMouse(nt.machineId)
        }
        currentNodeTarget = null
        synchronized(nodeTargetsLock) { nodeTargets.clear() }
        // 给发送线程留出把 HideMouse 写入 TCP 的时间，再关闭中继连接，避免 B 端残留死光标。
        conns.forEach { it.nodeListener = null }
        Thread {
            try { Thread.sleep(150) } catch (_: Exception) {}
            conns.forEach { it.close() }
        }.start()
        chips = emptyList()
        connectedCount = 0
        currentTargetId = 0
        currentTargetLabel = null
        currentTargetConn = null
        listener.onTargetSwitched(null)
    }

    fun setNodeMode(enabled: Boolean) {
        nodeMode = enabled
        synchronized(connectionsLock) {
            connections.forEach {
                it.broadcastNodeMode = enabled
                it.sendHeartbeatNow()
            }
        }
    }

    private fun onConnState(pc: PcConfig, s: MwbConnection.State, d: String?) {
        val conn = synchronized(connectionsLock) {
            connections.firstOrNull { it.host == pc.ip && it.port == pc.port }
        } ?: return
        if (s == MwbConnection.State.CONNECTED) {
            synchronized(labelById) { labelById[conn.pcMachineId] = pc.label }
            if (currentTargetId == 0) {
                setCurrent(conn.pcMachineId)
            }
        }
        refreshSnapshot()
        listener.onMachineState(pc.label, "${pc.ip}:${pc.port}", s, d)
    }

    private fun setCurrent(id: Int) {
        if (id == 0 || id == currentTargetId) return
        val label = synchronized(labelById) { labelById[id] } ?: return
        currentTargetId = id
        currentTargetLabel = label
        refreshSnapshot()
        Log.i(TAG, "target switched -> $label ($id)")
        listener.onTargetSwitched(label)
    }

    /** 重算快照（连接线程回调中调用；读列表需短暂拿锁，主线程零锁消费）。 */
    private fun refreshSnapshot() {
        val conns = synchronized(connectionsLock) { connections.toList() }
        chips = conns
            .filter { it.state == MwbConnection.State.CONNECTED && it.pcMachineId != 0 }
            .map { MachineChip(it.label, it.pcMachineId, it.pcMachineId == currentTargetId && currentNodeTarget == null) }
        connectedCount = chips.size
        val nt = currentNodeTarget
        if (nt != null) {
            currentTargetId = nt.machineId
            currentTargetLabel = nt.label
            currentTargetConn = conns.firstOrNull { it.state == MwbConnection.State.CONNECTED }
        } else {
            currentTargetConn = conns.firstOrNull {
                it.pcMachineId == currentTargetId && it.state == MwbConnection.State.CONNECTED
            }
        }
    }

    private fun target(): MwbConnection? = currentTargetConn

    private fun relayConnection(): MwbConnection? {
        val conns = synchronized(connectionsLock) { connections.toList() }
        return conns.firstOrNull { it.state == MwbConnection.State.CONNECTED }
    }

    /** 把调整后的矩阵槽位顺序发给所有已连接的电脑（电脑各自落盘并经矩阵广播收敛到全网）。 */
    fun broadcastMatrixLayout(slots: List<String?>, oneRow: Boolean, circle: Boolean): Boolean {
        val conns = synchronized(connectionsLock) { connections.toList() }
            .filter { it.state == MwbConnection.State.CONNECTED }
        var anySent = false
        for (c in conns) {
            if (c.sendMatrixLayout(slots, oneRow, circle)) {
                anySent = true
            }
        }
        return anySent
    }

    private fun nodeTargetById(id: Int): NodeTarget? = synchronized(nodeTargetsLock) { nodeTargets[id] }

    /** 登记已检索到/已知的被控安卓节点（按 machineId 合并），供矩阵槽位解析与切换选择。 */
    fun registerNodeTargets(targets: List<NodeTarget>) {
        if (targets.isEmpty()) return
        var changed = false
        synchronized(nodeTargetsLock) {
            for (t in targets) {
                if (t.machineId == 0 || t.label.isBlank()) continue
                if (nodeTargets[t.machineId] != t) {
                    nodeTargets[t.machineId] = t
                    changed = true
                }
            }
        }
        if (changed) refreshSnapshot()
    }

    /** 切换控制目标：支持矩阵内电脑或另一台被控安卓（经电脑中继）。 */
    fun switchTo(machineId: Int) {
        val nt = nodeTargetById(machineId)
        if (nt != null) {
            selectNodeTarget(nt)
        } else {
            selectPcTarget(machineId)
        }
    }

    private fun selectNodeTarget(nt: NodeTarget) {
        val prev = currentNodeTarget
        if (prev != null && prev.machineId != nt.machineId) {
            relayConnection()?.sendHideMouse(prev.machineId)
        }
        currentNodeTarget = nt
        currentTargetId = nt.machineId
        currentTargetLabel = nt.label
        refreshSnapshot()
        Log.i(TAG, "node target selected -> ${nt.label} (${nt.machineId})")
        listener.onTargetSwitched(nt.label)
    }

    private fun selectPcTarget(machineId: Int) {
        if (currentNodeTarget != null) {
            currentNodeTarget?.let { nt -> relayConnection()?.sendHideMouse(nt.machineId) }
            currentNodeTarget = null
            currentTargetId = 0
        }
        setCurrent(machineId)
        refreshSnapshot()
    }

    /** 按矩阵槽位名（电脑真实机器名、配置 label 或已发现的安卓节点名）解析在线 machineId，找不到返回 0。 */
    fun machineIdForPeerName(name: String): Int {
        if (name.isBlank()) return 0
        val conns = synchronized(connectionsLock) { connections.toList() }
        val match = conns.firstOrNull {
            it.state == MwbConnection.State.CONNECTED &&
                (it.peerMachineName.equals(name, ignoreCase = true) || it.label.equals(name, ignoreCase = true))
        }
        if (match != null) return match.pcMachineId

        val nodeMatch = synchronized(nodeTargetsLock) {
            nodeTargets.values.firstOrNull { it.label.equals(name, ignoreCase = true) }?.machineId
        }
        if (nodeMatch != null && nodeMatch != 0) return nodeMatch

        return PhoneNodeHub.machineIdForName(name)
    }

    /** 当前控制目标的可达地址（附件直传用），null = 无连接。 */
    fun currentTargetEndpoint(): Pair<String, Int>? = target()?.let { it.host to it.port }

    // ---- MwbInputHost：路由到当前控制目标 ----

    override fun sendMouseMove(dx: Int, dy: Int) {
        val nt = currentNodeTarget
        if (nt != null) relayConnection()?.sendMouseMove(dx, dy, nt.machineId)
        else target()?.sendMouseMove(dx, dy)
    }

    override fun sendMouseButton(dwFlags: Int) {
        val nt = currentNodeTarget
        if (nt != null) relayConnection()?.sendMouseButton(dwFlags, nt.machineId)
        else target()?.sendMouseButton(dwFlags)
    }

    override fun sendWheel(deltaNotches: Int, horizontal: Boolean) {
        val nt = currentNodeTarget
        if (nt != null) relayConnection()?.sendWheel(deltaNotches, horizontal, nt.machineId)
        else target()?.sendWheel(deltaNotches, horizontal)
    }

    override fun sendKey(vk: Int, dwFlags: Int) {
        val nt = currentNodeTarget
        if (nt != null) relayConnection()?.sendKey(vk, dwFlags, nt.machineId)
        else target()?.sendKey(vk, dwFlags)
    }

    override fun sendText(text: String) {
        val nt = currentNodeTarget
        if (nt != null) relayConnection()?.sendText(text, nt.machineId)
        else target()?.sendText(text)
    }

    companion object {
        private const val TAG = "MwbMatrix"
    }
}
