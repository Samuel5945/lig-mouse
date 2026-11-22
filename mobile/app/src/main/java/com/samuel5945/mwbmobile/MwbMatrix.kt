package com.samuel5945.mwbmobile

import android.util.Log

/** 一台目标 PC 的连接配置（多机矩阵的成员）。 */
data class PcConfig(val ip: String, val port: Int, val label: String)

/**
 * 多机矩阵：同时连接矩阵内所有可达 PC，输入事件路由到「当前控制目标」。
 *
 * 工作方式与 PC 间矩阵一致：
 * - 手机对每台 PC 独立握手（各自学习对方的 MachineID）；
 * - PC 端鼠标滑到屏幕边缘时，会向控制器（手机）发 NextMachine 指令，
 *   矩阵收到后把后续输入的路由目标切到新机器（手机必须与其有直连，
 *   因为 MWB 是 P2P 矩阵，本机不转发别的目标地址的包）；
 * - 触控板页可手动点选当前控制目标。
 */
class MwbMatrix(
    private val pcs: List<PcConfig>,
    private val securityKey: String,
    private val machineName: String,
    machineId: Int,
    private val listener: Listener,
) : MwbInputHost {

    interface Listener {
        /** 单台 PC 的连接状态变化。hostPort 形如 "ip:port"。 */
        fun onMachineState(label: String, hostPort: String, state: MwbConnection.State, detail: String?)

        /** 当前控制目标切换（自动切屏或手动点选）。 */
        fun onTargetSwitched(label: String?)
    }

    data class MachineChip(val label: String, val machineId: Int, val isCurrent: Boolean)

    private val myMachineId = machineId
    private val connectionsLock = Any()
    private val connections = mutableListOf<MwbConnection>()
    private val labelById = mutableMapOf<Int, String>()

    @Volatile
    var currentTargetId: Int = 0
        private set

    @Volatile
    var currentTargetLabel: String? = null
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
                conn.onNextMachine = { id -> setCurrent(id) }
                connections.add(conn)
                Log.i(TAG, "matrix connect: ${pc.label} ${pc.ip}:${pc.port}")
                conn.start()
            }
        }
    }

    fun disconnectAll() {
        synchronized(connectionsLock) {
            connections.forEach { it.close() }
            connections.clear()
        }
        synchronized(labelById) { labelById.clear() }
        currentTargetId = 0
        currentTargetLabel = null
        listener.onTargetSwitched(null)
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
        listener.onMachineState(pc.label, "${pc.ip}:${pc.port}", s, d)
    }

    private fun setCurrent(id: Int) {
        if (id == 0 || id == currentTargetId) return
        val label = synchronized(labelById) { labelById[id] } ?: return
        currentTargetId = id
        currentTargetLabel = label
        Log.i(TAG, "target switched -> $label ($id)")
        listener.onTargetSwitched(label)
    }

    private fun target(): MwbConnection? = synchronized(connectionsLock) {
        connections.firstOrNull {
            it.pcMachineId == currentTargetId && it.state == MwbConnection.State.CONNECTED
        }
    }

    /** 当前已连接机器的 chips（触控板页手动切换用）。 */
    fun connectedChips(): List<MachineChip> = synchronized(connectionsLock) {
        connections
            .filter { it.state == MwbConnection.State.CONNECTED && it.pcMachineId != 0 }
            .map { MachineChip(it.label, it.pcMachineId, it.pcMachineId == currentTargetId) }
    }

    fun connectedCount(): Int = synchronized(connectionsLock) {
        connections.count { it.state == MwbConnection.State.CONNECTED }
    }

    fun switchTo(machineId: Int) = setCurrent(machineId)

    /** 当前控制目标的可达地址（附件直传用），null = 无连接。 */
    fun currentTargetEndpoint(): Pair<String, Int>? = target()?.let { it.host to it.port }

    // ---- MwbInputHost：路由到当前控制目标 ----

    override fun sendMouseMove(dx: Int, dy: Int) {
        target()?.sendMouseMove(dx, dy)
    }

    override fun sendMouseButton(dwFlags: Int) {
        target()?.sendMouseButton(dwFlags)
    }

    override fun sendWheel(deltaNotches: Int, horizontal: Boolean) {
        target()?.sendWheel(deltaNotches, horizontal)
    }

    override fun sendKey(vk: Int, dwFlags: Int) {
        target()?.sendKey(vk, dwFlags)
    }

    override fun sendText(text: String) {
        target()?.sendText(text)
    }

    companion object {
        private const val TAG = "MwbMatrix"
    }
}
