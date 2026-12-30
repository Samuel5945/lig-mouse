package com.samuel5945.mwbmobile

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

/**
 * 同网段 PC 自动发现：向所有网卡的广播地址 + 255.255.255.255 发 UDP 探测
 * （端口 = PC 主控端口 + 2，默认 15102），PC 端 PhoneDiscoveryServer 单播应答
 * "MWB-ANSWER|{TcpPort}|{MachineName}"。只收单播，无需组播锁。
 */
object MwbDiscovery {

    data class PcInfo(val ip: String, val port: Int, val name: String)

    data class NodeInfo(val ip: String, val machineId: Int, val name: String)

    private const val NODE_PROBE = "MWB-NODE-DISCOVER"
    private const val NODE_ANSWER_PREFIX = "MWB-NODE-ANSWER|"
    const val NODE_DISCOVERY_PORT = 15105

    /** 发现同网段已开启「本机被控入矩阵」的安卓设备，可按 machineId 经电脑中继操控。 */
    fun discoverNodes(timeoutMs: Long = 1300, onResult: (List<NodeInfo>) -> Unit) {
        Thread {
            val found = LinkedHashMap<Int, NodeInfo>()
            try {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    socket.soTimeout = 200

                    val targets = HashSet<InetAddress>()
                    runCatching {
                        val nifs = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                        for (nif in nifs) {
                            if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
                            for (ia in nif.interfaceAddresses) {
                                ia.broadcast?.let { targets.add(it) }
                            }
                        }
                    }
                    runCatching { targets.add(InetAddress.getByName("255.255.255.255")) }

                    val buf = NODE_PROBE.toByteArray(Charsets.US_ASCII)
                    for (addr in targets) {
                        try {
                            socket.send(DatagramPacket(buf, buf.size, addr, NODE_DISCOVERY_PORT))
                        } catch (_: Exception) {
                        }
                    }

                    val rx = ByteArray(1024)
                    val start = System.currentTimeMillis()
                    while (System.currentTimeMillis() - start < timeoutMs) {
                        try {
                            val p = DatagramPacket(rx, rx.size)
                            socket.receive(p)
                            val msg = String(p.data, p.offset, p.length, Charsets.US_ASCII)
                            if (!msg.startsWith(NODE_ANSWER_PREFIX)) continue
                            val parts = msg.removePrefix(NODE_ANSWER_PREFIX).split('|', limit = 2)
                            val id = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: continue
                            if (id == 0) continue
                            val name = parts.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                            val ip = p.address.hostAddress ?: continue
                            found[id] = NodeInfo(ip, id, name)
                        } catch (_: SocketTimeoutException) {
                        }
                    }
                }
            } catch (_: Exception) {
            }
            onResult(found.values.toList())
        }.start()
    }

    private const val PROBE = "MWB-DISCOVER"
    private const val ANSWER_PREFIX = "MWB-ANSWER|"
    const val DISCOVERY_PORT_OFFSET = 2

    fun discover(timeoutMs: Long = 1500, onResult: (List<PcInfo>) -> Unit) {
        Thread {
            val found = LinkedHashMap<String, PcInfo>()
            try {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    socket.soTimeout = 200

                    val targets = HashSet<InetAddress>()
                    runCatching {
                        val nifs = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                        for (nif in nifs) {
                            if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
                            for (ia in nif.interfaceAddresses) {
                                ia.broadcast?.let { targets.add(it) }
                            }
                        }
                    }
                    runCatching { targets.add(InetAddress.getByName("255.255.255.255")) }

                    val buf = PROBE.toByteArray(Charsets.US_ASCII)
                    for (addr in targets) {
                        try {
                            socket.send(DatagramPacket(buf, buf.size, addr, DISCOVERY_PORT_OFFSET + 15100))
                        } catch (_: Exception) {
                        }
                    }

                    val rx = ByteArray(1024)
                    val start = System.currentTimeMillis()
                    while (System.currentTimeMillis() - start < timeoutMs) {
                        try {
                            val p = DatagramPacket(rx, rx.size)
                            socket.receive(p)
                            val msg = String(p.data, p.offset, p.length, Charsets.US_ASCII)
                            if (!msg.startsWith(ANSWER_PREFIX)) continue
                            val parts = msg.removePrefix(ANSWER_PREFIX).split('|')
                            val port = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 15101
                            val name = parts.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() } ?: "?"
                            val ip = p.address.hostAddress ?: continue
                            found[ip] = PcInfo(ip, port, name)
                        } catch (_: SocketTimeoutException) {
                            // 继续等，直到超时
                        }
                    }
                }
            } catch (_: Exception) {
            }
            onResult(found.values.toList())
        }.start()
    }
}
