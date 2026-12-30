package com.samuel5945.mwbmobile

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketException

/**
 * 本机被控节点的 UDP 发现应答：被控开启时在 UDP 15105 监听 "MWB-NODE-DISCOVER"，
 * 单播回 "MWB-NODE-ANSWER|{machineId}|{name}"，让另一台安卓在连接页直接搜到本机。
 */
object PhoneNodeDiscoveryServer {
    private const val TAG = "NodeDiscovery"
    const val PORT = 15105
    const val PROBE = "MWB-NODE-DISCOVER"
    const val ANSWER_PREFIX = "MWB-NODE-ANSWER|"

    @Volatile private var running = false
    private var thread: Thread? = null
    private var socket: DatagramSocket? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    @Synchronized
    fun start(context: Context) {
        if (running) return
        val app = context.applicationContext
        running = true
        thread = Thread { runLoop(app) }.apply {
            name = "PhoneNodeDiscovery"
            isDaemon = true
            start()
        }
    }

    @Synchronized
    fun stop() {
        running = false
        runCatching { socket?.close() }
        socket = null
        runCatching { multicastLock?.release() }
        multicastLock = null
        thread = null
    }

    private fun runLoop(app: Context) {
        try {
            val wifi = app.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wifi != null) {
                multicastLock = wifi.createMulticastLock("mwbmobile-node-discovery").apply {
                    setReferenceCounted(false)
                    runCatching { acquire() }
                }
            }
        } catch (_: Exception) {
        }

        try {
            val s = DatagramSocket(null)
            s.reuseAddress = true
            s.bind(InetSocketAddress(PORT))
            s.soTimeout = 1000
            socket = s
            Log.i(TAG, "listening on UDP $PORT")

            val buf = ByteArray(1024)
            while (running) {
                val p = DatagramPacket(buf, buf.size)
                try {
                    s.receive(p)
                } catch (_: java.net.SocketTimeoutException) {
                    continue
                }
                if (!running) break

                val text = String(p.data, p.offset, p.length, Charsets.US_ASCII).trim()
                if (!text.startsWith(PROBE)) continue

                val prefs = app.getSharedPreferences("mwb", Context.MODE_PRIVATE)
                val enabled = prefs.getBoolean("nodeMode", PhoneNodeHub.rawEnabled)
                if (!enabled) continue

                val machineId = prefs.getInt("machineId", 0).let { id ->
                    if (id == 0) PhoneNodeHub.myMachineId else id
                }
                if (machineId == 0) continue

                val name = prefs.getString("name", null)?.takeIf { it.isNotBlank() }
                    ?: PhoneNodeHub.myName
                val answer = "$ANSWER_PREFIX$machineId|$name"
                val out = answer.toByteArray(Charsets.US_ASCII)
                try {
                    s.send(DatagramPacket(out, out.size, p.address, p.port))
                } catch (e: Exception) {
                    Log.w(TAG, "answer failed: ${e.message}")
                }
            }
        } catch (e: SocketException) {
            if (running) Log.w(TAG, "socket closed: ${e.message}")
        } catch (e: Exception) {
            Log.e(TAG, "discovery server error: ${e.message}")
        } finally {
            runCatching { socket?.close() }
            socket = null
            runCatching { multicastLock?.release() }
            multicastLock = null
            running = false
        }
    }
}
