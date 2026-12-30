package com.samuel5945.mwbmobile

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ConcurrentHashMap

/**
 * 矩阵连接的全局单例：连接生命周期与页面解耦（前台服务 MwbService 保活）。
 *
 * 线程纪律（重要——连接线程直写 Compose 快照状态曾卡死主线程重组）：
 * - 连接线程回调只写 rawStates（ConcurrentHashMap）与 @Volatile 字段，然后 post 到主线程；
 * - 所有 Compose 可观察状态（uiStates/uiChips/...）只在主线程写；
 * - 主线程零连接锁，连接线程零 Compose 快照写——两端锁域完全隔离。
 */
object MwbMatrixHub {

    private val mainHandler = Handler(Looper.getMainLooper())

    var matrix: MwbMatrix? by mutableStateOf(null)
        private set

    // 连接线程写（线程安全）
    private val rawStates = ConcurrentHashMap<String, Triple<String, MwbConnection.State, String?>>()

    // Compose 可观察镜像（仅主线程写）
    var uiStates: Map<String, Triple<String, MwbConnection.State, String?>> by mutableStateOf(emptyMap())
        private set
    var uiCurrentTargetLabel: String? by mutableStateOf(null)
        private set
    var uiTargetVersion by mutableStateOf(0)
        private set
    var uiFailedDetail: String? by mutableStateOf(null)
        private set
    var uiChips: List<MwbMatrix.MachineChip> by mutableStateOf(emptyList())
        private set

    val connectedCount: Int
        get() = matrix?.connectedCount ?: 0

    val totalCount: Int
        get() = uiStates.size

    val anyWorking: Boolean
        get() = uiStates.any {
            it.value.second in listOf(
                MwbConnection.State.CONNECTED,
                MwbConnection.State.HANDSHAKING,
                MwbConnection.State.CONNECTING,
            )
        }

    /** 汇总的失败提示（第一台失败机器的原因，人话版）。 */
    val failedDetail: String?
        get() = uiStates.entries
            .firstOrNull {
                it.value.second == MwbConnection.State.AUTH_FAILED || it.value.second == MwbConnection.State.DISCONNECTED
            }
            ?.let { "${it.value.first}：${it.value.third?.let { d -> compactError(d) } ?: "未连接"}" }

    fun connectAll(pcs: List<PcConfig>, key: String, name: String, machineId: Int) {
        Log.d("MwbHub", "connectAll: ${pcs.size} pcs, machineId=$machineId")
        matrix?.disconnectAll()
        rawStates.clear()
        syncUi()
        val nodeMode = PhoneNodeHub.onConnectStart(machineId, name)

        val m = MwbMatrix(pcs, key, name, machineId, object : MwbMatrix.Listener {
            override fun onMachineState(label: String, hostPort: String, state: MwbConnection.State, detail: String?) {
                rawStates[hostPort] = Triple(label, state, detail)
                mainHandler.post { syncUi() }
            }

            override fun onTargetSwitched(label: String?) {
                mainHandler.post {
                    uiCurrentTargetLabel = label
                    uiTargetVersion++
                }
            }
        }, nodeMode = nodeMode)
        matrix = m
        m.connectAll()
    }

    fun disconnectAll() {
        Log.d("MwbHub", "disconnectAll")
        matrix?.disconnectAll()
        matrix = null
        rawStates.clear()
        syncUi()
        uiCurrentTargetLabel = null
        uiTargetVersion++
        PhoneNodeHub.onDisconnect()
    }

    fun setNodeMode(enabled: Boolean) {
        matrix?.setNodeMode(enabled)
    }

    /** 主线程执行：把线程安全结构同步成 Compose 可观察状态。 */
    private fun syncUi() {
        uiStates = rawStates.toMap()
        uiChips = matrix?.chips ?: emptyList()
        uiFailedDetail = uiStates.entries
            .firstOrNull {
                it.value.second == MwbConnection.State.AUTH_FAILED || it.value.second == MwbConnection.State.DISCONNECTED
            }
            ?.let { "${it.value.first}：${it.value.third?.let { d -> compactError(d) } ?: "未连接"}" }
    }
}

/** 把原始异常压缩成人话（状态胶囊用）。 */
internal fun compactError(d: String): String {
    val en = I18n.isEn()
    val reach = Regex("failed to connect to /([0-9.]+) \\(port (\\d+)\\)").find(d)
    if (reach != null) {
        val target = "${reach.groupValues[1]}:${reach.groupValues[2]}"
        return if (en) "Can't reach $target — retrying…"
        else "无法连接 $target${if (d.contains("ECONNREFUSED")) "（电脑端可能未运行）" else ""}，自动重试中…"
    }
    if (d.contains("安全码") || d.contains("匹配") || d.contains("key")) {
        return if (en) "Security key mismatch" else "安全码与该电脑不一致"
    }
    return if (en) d.take(100) else d.take(80)
}
