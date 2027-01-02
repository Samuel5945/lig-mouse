package com.samuel5945.mwbmobile

import android.util.Log
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.BlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.crypto.spec.IvParameterSpec

/**
 * 与 PC 端（无界鼠标 15101 主控端口）的连接。
 *
 * 流格式（Encryption.cs / SocketStuff.cs）：
 * 1. 每方向先发 32 字节明文（16B salt + 16B IV）；
 * 2. 对称密钥 = PBKDF2-HmacSHA512(安全码 UTF-8, salt, 100000 轮, 32B)；
 * 3. AES-256-CBC（NoPadding），双方各先经加密流写 16B 随机块（读方丢弃）；
 * 4. 之后全部为定长 32/64 字节包（均为 16 的倍数，天然块对齐）。
 */
class MwbConnection(
    val host: String,
    val port: Int,
    val securityKey: String,
    val machineName: String,
    machineId: Int,
    private val listener: Listener,
) : MwbInputHost {
    fun interface Listener {
        /** state 变化回调（UI 线程外），detail 为可读的错误/进度说明。 */
        fun onState(state: State, detail: String?)
    }

    enum class State { DISCONNECTED, CONNECTING, HANDSHAKING, CONNECTED, AUTH_FAILED }

    companion object {
        private const val TAG = "MwbConnection"
        private const val CONNECT_TIMEOUT_MS = 8000
        private const val HEARTBEAT_INTERVAL_MS = 60_000L
        private const val HANDSHAKE_PACKETS = 10
        private const val AUTH_ERROR_LIMIT = 3
    }

    @Volatile
    var state: State = State.DISCONNECTED
        private set

    /** PC 的 MachineID（握手 Ack 的 Src），连接成功后有效。 */
    @Volatile
    var pcMachineId: Int = 0
        private set

    /** PC 显示名（由 MwbMatrix 设置）。 */
    var label: String = ""

    /** 开启后心跳改为 ID.ALL 广播并携带 NODE 魔数：本机作为「被控屏」加入 PC 矩阵。 */
    @Volatile
    var broadcastNodeMode: Boolean = false

    /** 对端机器名（从 Handshake / HandshakeAck 的 MachineName 学到）。 */
    @Volatile
    var peerMachineName: String = ""

    var nodeListener: NodeListener? = null

    interface NodeListener {
        fun onPeerReady(peerName: String, peerId: Int)
        fun onMouse(conn: MwbConnection, des: Int, x: Int, y: Int, wheel: Int, flags: Int)
        fun onKeyboard(conn: MwbConnection, des: Int, vk: Int, flags: Int)
        fun onHideMouse(conn: MwbConnection, des: Int)
        fun onMachineSwitched(conn: MwbConnection, des: Int)
        fun onMatrix(slot: Int, name: String, oneRow: Boolean, circle: Boolean)
    }

    fun sendHeartbeatNow() {
        if (state != State.CONNECTED) return
        sendQueue?.offer(buildHeartbeatPacket())
    }

    /** 手机光标越过屏幕边缘：通知对端电脑把焦点切到 targetMachineId，落点 (x, y) 为 0..65535 归一坐标。 */
    fun sendNextMachine(targetMachineId: Int, x: Int, y: Int) {
        if (state != State.CONNECTED) return
        val payload = ByteArray(16)
        MwbProtocol.putInt(payload, 0, x)
        MwbProtocol.putInt(payload, 4, y)
        MwbProtocol.putInt(payload, 8, targetMachineId)
        sendQueue?.offer(
            MwbProtocol.buildPacket(
                MwbProtocol.TYPE_NEXT_MACHINE,
                packetId.incrementAndGet(),
                myMachineId,
                pcMachineId,
                machineName,
                magicNumber,
                payload,
            ),
        )
    }

    /** 通知目标节点收起悬浮光标并退出被控激活态（切走/断开时使用）。 */
    fun sendHideMouse(des: Int = pcMachineId) {
        if (state != State.CONNECTED) return
        sendQueue?.offer(
            MwbProtocol.buildPacket(
                MwbProtocol.TYPE_HIDE_MOUSE,
                packetId.incrementAndGet(),
                myMachineId,
                des,
                machineName,
                magicNumber,
            ),
        )
    }

    /**
     * 回发整套矩阵布局（4 个 Matrix 包，与电脑端 SendMachineMatrix 线格式一致）：
     * Src = 槽位号 1..4，MachineName = 该槽位的机器名（不是发送方自己的名字），
     * Type = 128 | (circle ? 2 : 0) | (oneRow ? 0 : 4)，Des 定向到本连接的电脑。
     * 电脑端收到第 4 槽后会保存 MachineMatrix 并持久化，再经心跳同步广播给其余设备。
     */
    fun sendMatrixLayout(slots: List<String?>, oneRow: Boolean, circle: Boolean): Boolean {
        if (state != State.CONNECTED || pcMachineId == 0) return false
        val q = sendQueue ?: return false
        val type = MwbProtocol.TYPE_MATRIX or
            (if (circle) MwbProtocol.TYPE_MATRIX_SWAP_FLAG else 0) or
            (if (oneRow) 0 else MwbProtocol.TYPE_MATRIX_TWO_ROW_FLAG)
        for (i in 0 until 4) {
            val slotName = slots.getOrNull(i)?.trim().orEmpty()
            if (!q.offer(
                    MwbProtocol.buildPacket(
                        type,
                        packetId.incrementAndGet(),
                        i + 1,
                        pcMachineId,
                        slotName,
                        magicNumber,
                    ),
                )
            ) {
                Log.w(TAG, "matrix layout packet queue full at slot=${i + 1}")
                return false
            }
        }
        return true
    }

    private fun buildHeartbeatPacket(): ByteArray {
        val node = broadcastNodeMode
        val des = if (node) MwbProtocol.ID_ALL else pcMachineId
        val m1 = if (node) MwbProtocol.PHONE_NODE_MAGIC else 0
        return MwbProtocol.buildPacket(
            MwbProtocol.TYPE_HEARTBEAT,
            packetId.incrementAndGet(),
            myMachineId,
            des,
            machineName,
            magicNumber,
            MwbProtocol.handshakePayload(m1, 0, 0, 0),
        )
    }

    /** PC 屏幕边缘切换指令（NextMachine）：参数 = 新目标机器的 MachineID。 */
    var onNextMachine: ((Int) -> Unit)? = null

    private val myMachineId = machineId
    private val magicNumber = MwbProtocol.computeMagicNumber(securityKey)
    private val packetId = AtomicInteger(SecureRandom().nextInt(Int.MAX_VALUE - 0x10000) + 0x10000)
    private val random = SecureRandom()
    private val closed = AtomicLong(0)

    @Volatile
    private var socket: Socket? = null

    @Volatile
    private var sendQueue: BlockingQueue<ByteArray>? = null

    fun start() {
        Thread({ runLoop() }, "mwb-main").start()
    }

    /** 断开并停止重连。 */
    fun close() {
        closed.incrementAndGet()
        try {
            socket?.close()
        } catch (_: Exception) {
        }
    }

    // ---- MwbInputHost：矩阵路由时的统一入口（Des 默认本连接的 PC）----
    override fun sendMouseMove(dx: Int, dy: Int) = sendMouseMove(dx, dy, pcMachineId)

    override fun sendMouseButton(dwFlags: Int) = sendMouseButton(dwFlags, pcMachineId)

    override fun sendWheel(deltaNotches: Int, horizontal: Boolean) = sendWheel(deltaNotches, horizontal, pcMachineId)

    override fun sendKey(vk: Int, dwFlags: Int) = sendKey(vk, dwFlags, pcMachineId)

    override fun sendText(text: String) = sendText(text, pcMachineId)

    // ------------------------------------------------------------------
    // 对外发送接口（线程安全，实际写出由 writer 线程串行执行）
    // ------------------------------------------------------------------

    private fun enqueue(type: Int, des: Int, payload: ByteArray? = null) {
        val q = sendQueue ?: return
        if (!q.offer(
                MwbProtocol.buildPacket(
                    type,
                    packetId.incrementAndGet(),
                    myMachineId,
                    des,
                    machineName,
                    magicNumber,
                    payload,
                )
            )
        ) {
            Log.w(TAG, "send queue full, dropped packet type=$type")
        }
    }

    fun sendMouseMove(dx: Int, dy: Int, des: Int = pcMachineId) {
        if (state != State.CONNECTED || des == 0) return
        // 相对移动：双轴必须同时加 ±MOVE_MOUSE_RELATIVE 偏移（Receiver.cs:147-153）
        val rx = if (dx >= 0) dx + MwbProtocol.MOVE_MOUSE_RELATIVE else dx - MwbProtocol.MOVE_MOUSE_RELATIVE
        val ry = if (dy >= 0) dy + MwbProtocol.MOVE_MOUSE_RELATIVE else dy - MwbProtocol.MOVE_MOUSE_RELATIVE
        enqueue(MwbProtocol.TYPE_MOUSE, des, MwbProtocol.mousePayload(rx, ry, 0, MwbProtocol.WM_MOUSEMOVE))
    }

    fun sendMouseButton(dwFlags: Int, des: Int = pcMachineId) {
        if (state != State.CONNECTED || des == 0) return
        // 点击/滚轮走「相对通道」分支（Receiver.cs:172-178）：X/Y 带 100000 偏移时
        // PC 用 GetCursorPos 就地注入，避免绝对坐标把光标拉到 (0,0)
        enqueue(
            MwbProtocol.TYPE_MOUSE,
            des,
            MwbProtocol.mousePayload(MwbProtocol.MOVE_MOUSE_RELATIVE, MwbProtocol.MOVE_MOUSE_RELATIVE, 0, dwFlags),
        )
    }

    fun sendWheel(deltaNotches: Int, horizontal: Boolean, des: Int = pcMachineId) {
        if (state != State.CONNECTED || des == 0) return
        val flags =
            if (horizontal) MwbProtocol.WM_MOUSEHWHEEL else MwbProtocol.WM_MOUSEWHEEL
        enqueue(
            MwbProtocol.TYPE_MOUSE,
            des,
            MwbProtocol.mousePayload(MwbProtocol.MOVE_MOUSE_RELATIVE, MwbProtocol.MOVE_MOUSE_RELATIVE, deltaNotches * MwbProtocol.WHEEL_DELTA, flags),
        )
    }

    fun sendKey(vk: Int, dwFlags: Int, des: Int = pcMachineId) {
        if (state != State.CONNECTED || des == 0) return
        enqueue(MwbProtocol.TYPE_KEYBOARD, des, MwbProtocol.keyPayload(vk, dwFlags))
    }

    /** 发送文本：按 UTF-16 码元逐字符注入（PC 端走 VK_PACKET Unicode 分支）。 */
    fun sendText(text: String, des: Int = pcMachineId) {
        if (state != State.CONNECTED || des == 0) return
        for (unit in text) {
            val code = unit.code
            sendKeyDirect(code, MwbProtocol.CUSTOM_UNICODE, des)
            sendKeyDirect(code, MwbProtocol.CUSTOM_UNICODE or MwbProtocol.LLKHF_UP, des)
        }
    }

    private fun sendKeyDirect(vk: Int, dwFlags: Int, des: Int) {
        enqueue(MwbProtocol.TYPE_KEYBOARD, des, MwbProtocol.keyPayload(vk, dwFlags))
    }

    // ------------------------------------------------------------------
    // 连接主循环
    // ------------------------------------------------------------------

    private fun setState(s: State, detail: String? = null) {
        state = s
        listener.onState(s, detail)
    }

    private fun runLoop() {
        var backoff = 2_000L
        while (closed.get() == 0L) {
            try {
                setState(State.CONNECTING)
                connectAndRun()
                // connectAndRun 正常返回 = 对端主动断开
                if (closed.get() != 0L) break
                setState(State.DISCONNECTED, "连接被对方关闭")
            } catch (e: AuthException) {
                setState(State.AUTH_FAILED, e.message)
                close() // 停止心跳线程，密钥错误不自动重试
                return
            } catch (e: Exception) {
                if (closed.get() != 0L) break
                setState(State.DISCONNECTED, "连接中断：${e.message ?: e.javaClass.simpleName}")
            }
            try {
                Thread.sleep(backoff)
            } catch (_: InterruptedException) {
                return
            }
            backoff = (backoff * 2).coerceAtMost(30_000L)
        }
        setState(State.DISCONNECTED)
    }

    private class AuthException(message: String) : Exception(message)

    private fun connectAndRun() {
        val sock = Socket()
        socket = sock
        sock.tcpNoDelay = true
        sock.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
        val out = sock.getOutputStream()
        val inp = sock.getInputStream()

        // 1. 明文前导：salt + IV
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(16).also(random::nextBytes)
        out.write(salt)
        out.write(iv)
        out.flush()

        // 2. 派生密钥并创建加密流
        val writeCipher = aesCipher(pbkdf2Sha512(securityKey.toByteArray(Charsets.UTF_8), salt), Cipher.ENCRYPT_MODE, iv)

        // 3. 加密的 16B 随机块（PC 端读后丢弃）
        val randomBlock = ByteArray(16).also(random::nextBytes)
        out.write(writeCipher.update(randomBlock))
        out.flush()

        // 4. 读对端前导
        val peerHeader = readFully(inp, 32)
        val peerSalt = peerHeader.copyOfRange(0, 16)
        val peerIv = peerHeader.copyOfRange(16, 32)
        val readCipher = aesCipher(pbkdf2Sha512(securityKey.toByteArray(Charsets.UTF_8), peerSalt), Cipher.DECRYPT_MODE, peerIv)
        readFully(inp, 16).also { readCipher.update(it) } // 对端随机块，丢弃

        // 5. 启动写线程与握手循环
        val queue = ArrayBlockingQueue<ByteArray>(4096)
        sendQueue = queue
        val writerAlive = java.util.concurrent.atomic.AtomicBoolean(true)
        val writer = Thread({ writerLoop(queue, out, writeCipher, writerAlive) }, "mwb-writer")
        writer.start()

        try {
            handshakeLoop(inp, readCipher, queue)
        } finally {
            writerAlive.set(false) // 无论正常/异常退出，让本连接的写线程及时结束
        }
        closeSocketQuietly()
    }

    /** 握手 + 常态收包循环。 */
    private fun handshakeLoop(inp: InputStream, readCipher: Cipher, queue: BlockingQueue<ByteArray>) {
        setState(State.HANDSHAKING)
        val m1 = random.nextInt()
        val m2 = random.nextInt()
        val m3 = random.nextInt()
        val m4 = random.nextInt()
        val hsPayload = MwbProtocol.handshakePayload(m1, m2, m3, m4)

        repeat(HANDSHAKE_PACKETS) {
            queue.offer(
                MwbProtocol.buildPacket(MwbProtocol.TYPE_HANDSHAKE, packetId.incrementAndGet(), myMachineId, 0, machineName, magicNumber, hsPayload),
            )
        }

        var trusted = false
        var notifiedReady = false
        var authErrors = 0
        val expectedM = intArrayOf(m1.inv(), m2.inv(), m3.inv(), m4.inv())

        while (closed.get() == 0L) {
            val buf = readPacket(inp, readCipher) ?: run {
                if (trusted) throw java.io.IOException("连接断开")
                throw AuthException("连接被对方关闭（多为安全码不匹配）")
            }
            if (!MwbProtocol.validateHeader(buf, magicNumber)) {
                authErrors++
                Log.w(TAG, "invalid packet header (auth error $authErrors)")
                if (authErrors >= AUTH_ERROR_LIMIT) {
                    if (trusted) throw java.io.IOException("包校验连续失败，连接重置")
                    throw AuthException("安全码不匹配（魔数/校验失败）")
                }
                continue
            }
            val type = buf[0].toInt() and 0xFF
            when (type) {
                MwbProtocol.TYPE_HANDSHAKE -> {
                    val nm = MwbProtocol.decodeMachineName(buf, 32)
                    if (nm.isNotEmpty()) peerMachineName = nm
                    // 回 Ack：Machine1..4 逐个取反，Src 由我们直接填本机 ID
                    val ackPayload = MwbProtocol.handshakePayload(
                        MwbProtocol.getInt(buf, 16).inv(),
                        MwbProtocol.getInt(buf, 20).inv(),
                        MwbProtocol.getInt(buf, 24).inv(),
                        MwbProtocol.getInt(buf, 28).inv(),
                    )
                    queue.offer(
                        MwbProtocol.buildPacket(MwbProtocol.TYPE_HANDSHAKE_ACK, packetId.incrementAndGet(), myMachineId, 0, machineName, magicNumber, ackPayload),
                    )
                }

                MwbProtocol.TYPE_HANDSHAKE_ACK -> {
                    val nm = MwbProtocol.decodeMachineName(buf, 32)
                    if (nm.isNotEmpty()) peerMachineName = nm
                    val match = (0 until 4).all { MwbProtocol.getInt(buf, 16 + 4 * it) == expectedM[it] }
                    if (!match) {
                        throw AuthException("安全码不匹配（握手应答校验失败）")
                    }
                    pcMachineId = MwbProtocol.getInt(buf, 8)
                    trusted = true
                    setState(State.CONNECTED)
                    // 初始心跳，让 PC 把本机学习进机器池（节点模式下发广播心跳并带 NODE 标记）
                    queue.offer(buildHeartbeatPacket())
                    if (!notifiedReady) {
                        notifiedReady = true
                        nodeListener?.onPeerReady(peerMachineName, pcMachineId)
                    }
                }

                MwbProtocol.TYPE_INVALID, MwbProtocol.TYPE_ERROR -> {
                    authErrors++
                    if (authErrors >= AUTH_ERROR_LIMIT) {
                        if (trusted) throw java.io.IOException("对端持续判定包无效，连接重置")
                        throw AuthException("安全码不匹配（对端判定包无效）")
                    }
                }

                MwbProtocol.TYPE_NEXT_MACHINE -> {
                    // PC 端鼠标滑到屏幕边缘：WheelDelta 携带新目标机器 ID，矩阵据此切换路由
                    onNextMachine?.invoke(MwbProtocol.getInt(buf, 24))
                }

                MwbProtocol.TYPE_MOUSE -> {
                    nodeListener?.onMouse(
                        this,
                        MwbProtocol.getInt(buf, 12),
                        MwbProtocol.getInt(buf, 16),
                        MwbProtocol.getInt(buf, 20),
                        MwbProtocol.getInt(buf, 24),
                        MwbProtocol.getInt(buf, 28),
                    )
                }

                MwbProtocol.TYPE_KEYBOARD -> {
                    nodeListener?.onKeyboard(
                        this,
                        MwbProtocol.getInt(buf, 12),
                        MwbProtocol.getInt(buf, 24),
                        MwbProtocol.getInt(buf, 28),
                    )
                }

                MwbProtocol.TYPE_HIDE_MOUSE -> {
                    Log.d(TAG, "rx HideMouse des=${MwbProtocol.getInt(buf, 12)} myId=$myMachineId")
                    nodeListener?.onHideMouse(this, MwbProtocol.getInt(buf, 12))
                }

                MwbProtocol.TYPE_BYEBYE -> {
                    // 控制端退出或切走时发送 ByeBye：立即收起本机被控光标，避免残留死光标
                    Log.d(TAG, "rx ByeBye src=${MwbProtocol.getInt(buf, 8)} myId=$myMachineId")
                    nodeListener?.onHideMouse(this, MwbProtocol.ID_ALL)
                }

                MwbProtocol.TYPE_MACHINE_SWITCHED -> {
                    Log.d(TAG, "rx MachineSwitched des=${MwbProtocol.getInt(buf, 12)} myId=$myMachineId")
                    nodeListener?.onMachineSwitched(this, MwbProtocol.getInt(buf, 12))
                }

                else -> {
                    // Matrix 包：Type = 128 | (circle ? 2 : 0) | (oneRow ? 0 : 4)，Src = 槽位 1..4，MachineName 在偏移 32
                    if ((type and MwbProtocol.TYPE_MATRIX) == MwbProtocol.TYPE_MATRIX) {
                        val slot = MwbProtocol.getInt(buf, 8)
                        if (slot in 1..4) {
                            val mName = MwbProtocol.decodeMachineName(buf, 32)
                            val oneRow = (type and MwbProtocol.TYPE_MATRIX_TWO_ROW_FLAG) == 0
                            val circle = (type and MwbProtocol.TYPE_MATRIX_SWAP_FLAG) != 0
                            nodeListener?.onMatrix(slot - 1, mName, oneRow, circle)
                        }
                    }
                }
            }
        }
        if (!trusted && closed.get() == 0L) {
            throw AuthException("握手未完成连接即关闭")
        }
    }

    // ------------------------------------------------------------------
    // 心跳（独立线程，向发送队列投递）
    // ------------------------------------------------------------------

    private val heartbeatThread = Thread({
        while (closed.get() == 0L) {
            try {
                Thread.sleep(HEARTBEAT_INTERVAL_MS)
            } catch (_: InterruptedException) {
                return@Thread
            }
            if (state == State.CONNECTED) {
                sendHeartbeatNow()
            }
        }
    }, "mwb-heartbeat").also { it.isDaemon = true; it.start() }

    // ------------------------------------------------------------------
    // 写线程：串行消费队列（CBC 加密流必须严格顺序）
    // ------------------------------------------------------------------

    private fun writerLoop(
        queue: BlockingQueue<ByteArray>,
        out: OutputStream,
        writeCipher: Cipher,
        alive: java.util.concurrent.atomic.AtomicBoolean,
    ) {
        while (alive.get()) {
            val packet = try {
                queue.poll(1_000, java.util.concurrent.TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                return
            } ?: continue
            try {
                out.write(writeCipher.update(packet))
                out.flush()
            } catch (e: Exception) {
                Log.w(TAG, "writer exit: ${e.message}")
                closeSocketQuietly()
                return
            }
        }
    }

    // ------------------------------------------------------------------
    // IO 工具
    // ------------------------------------------------------------------

    /** 读一个完整包（32B；大包再加 32B），经解密流还原。返回长度为 32/64 的缓冲。 */
    private fun readPacket(inp: InputStream, readCipher: Cipher): ByteArray? {
        val head = try {
            readFully(inp, 32)
        } catch (_: Exception) {
            return null
        }
        val plain = decryptBlock(readCipher, head) ?: return null
        val type = plain[0].toInt() and 0xFF
        if (!MwbProtocol.isBigPackage(type)) return plain
        val tail = try {
            readFully(inp, 32)
        } catch (_: Exception) {
            return null
        }
        val plainTail = decryptBlock(readCipher, tail) ?: return null
        return plain + plainTail
    }

    private fun decryptBlock(readCipher: Cipher, raw: ByteArray): ByteArray? = try {
        readCipher.update(raw)
    } catch (e: Exception) {
        Log.w(TAG, "decrypt failed: ${e.message}")
        null
    }

    private fun readFully(inp: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var off = 0
        while (off < count) {
            val n = inp.read(buf, off, count - off)
            if (n < 0) throw java.io.EOFException("stream ended at $off/$count")
            off += n
        }
        return buf
    }

    private fun aesCipher(key: ByteArray, mode: Int, iv: ByteArray): Cipher =
        Cipher.getInstance("AES/CBC/NoPadding").apply {
            init(mode, javax.crypto.spec.SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        }

    private fun closeSocketQuietly() {
        try {
            socket?.close()
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------------------------
    // PBKDF2-HmacSHA512（手工实现，与 .NET Rfc2898DeriveBytes.Pbkdf2 一致；
    // 部分安卓版本的 SecretKeyFactory 不支持 SHA-512 变体，自实现最稳妥）
    // ------------------------------------------------------------------

    private fun pbkdf2Sha512(password: ByteArray, salt: ByteArray, keyLen: Int = 32, iterations: Int = 100_000): ByteArray {
        val mac = Mac.getInstance("HmacSHA512")
        mac.init(SecretKeySpec(password, "HmacSHA512"))
        val hLen = 64
        val blocks = (keyLen + hLen - 1) / hLen
        val result = ByteArray(keyLen)
        var offset = 0
        for (block in 1..blocks) {
            // U1 = PRF(P, S || INT_BE32(i))
            val msg = ByteArray(salt.size + 4)
            System.arraycopy(salt, 0, msg, 0, salt.size)
            msg[salt.size] = (block ushr 24).toByte()
            msg[salt.size + 1] = (block ushr 16).toByte()
            msg[salt.size + 2] = (block ushr 8).toByte()
            msg[salt.size + 3] = block.toByte()
            var u = mac.doFinal(msg)
            val t = u.copyOf()
            for (i in 2..iterations) {
                u = mac.doFinal(u)
                for (j in t.indices) {
                    t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
                }
            }
            val n = minOf(hLen, keyLen - offset)
            System.arraycopy(t, 0, result, offset, n)
            offset += n
        }
        return result
    }
}
