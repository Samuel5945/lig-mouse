package com.samuel5945.mwbmobile

import java.security.MessageDigest

/**
 * Mouse Without Borders（无界鼠标）线协议。
 *
 * 与 PC 端实现一一对应：
 * - 包结构 DATA（src/modules/MouseWithoutBorders/App/Core/DATA.cs）：64 字节 union，
 *   线上 32 字节（小包）或 64 字节（大包，尾部 32 字节为机器名）。
 * - 校验/魔数（Class/SocketStuff.cs TcpSendData / ProcessReceivedDataEx）。
 * - 包类型（Core/PackageType.cs）、鼠标键盘负载（Core/MOUSEDATA.cs / KEYBDDATA.cs）。
 *
 * 所有整数字段一律 little-endian int32。
 */
object MwbProtocol {

    const val PACKAGE_SIZE = 32
    const val PACKAGE_SIZE_EX = 64

    // ---- PackageType.cs ----
    const val TYPE_INVALID = 0xFF
    const val TYPE_ERROR = 0xFE
    const val TYPE_HELLO = 3
    const val TYPE_BYEBYE = 4
    const val TYPE_HEARTBEAT = 20
    const val TYPE_AWAKE = 21
    const val TYPE_HEARTBEAT_EX = 51
    const val TYPE_HIDE_MOUSE = 50
    const val TYPE_MACHINE_SWITCHED = 77
    const val TYPE_MATRIX = 128
    const val TYPE_MATRIX_SWAP_FLAG = 2
    const val TYPE_MATRIX_TWO_ROW_FLAG = 4
    const val TYPE_NEXT_MACHINE = 121
    const val TYPE_KEYBOARD = 122
    const val TYPE_MOUSE = 123
    const val TYPE_HANDSHAKE = 126
    const val TYPE_HANDSHAKE_ACK = 127

    const val ID_ALL = 255

    /** 手机心跳 Machine1 携带此魔数（"NODE"）且 Des=ID.ALL：申请作为被控节点加入电脑矩阵。 */
    const val PHONE_NODE_MAGIC = 0x4E4F4445

    // ---- WM.cs：鼠标包 dwFlags（Windows 消息常量，不是 Win32 MOUSEINPUT 标志）----
    const val WM_MOUSEMOVE = 0x200
    const val WM_LBUTTONDOWN = 0x201
    const val WM_LBUTTONUP = 0x202
    const val WM_RBUTTONDOWN = 0x204
    const val WM_RBUTTONUP = 0x205
    const val WM_MBUTTONDOWN = 0x207
    const val WM_MBUTTONUP = 0x208
    const val WM_MOUSEWHEEL = 0x20A
    const val WM_MOUSEHWHEEL = 0x20E

    // ---- WM.cs LLKHF：键盘包 dwFlags ----
    const val LLKHF_EXTENDED = 0x01
    const val LLKHF_UP = 0x80

    // 自定义位：wVk 携带 UTF-16 码元，PC 端 InputSimulation.UNICODE_KEYBD_FLAG 对应
    const val CUSTOM_UNICODE = 0x100

    // 自定义位：手机「发送」按钮附带的回车，PC 端 PhoneSendMode.PhoneSendKeyFlag 对应；
    // 是否注入由 PC 端「手机上发送等同电脑发送」开关决定。键盘 ⏎ 键和 Shift+Enter 不带此位。
    const val CUSTOM_PHONE_SEND = 0x200

    // ---- Event.cs ----
    const val MOVE_MOUSE_RELATIVE = 100000
    const val WHEEL_DELTA = 120

    // 常用虚拟键码
    const val VK_BACK = 0x08
    const val VK_TAB = 0x09
    const val VK_RETURN = 0x0D
    const val VK_SHIFT = 0x10
    const val VK_CONTROL = 0x11
    const val VK_MENU = 0x12
    const val VK_CAPITAL = 0x14
    const val VK_ESCAPE = 0x1B
    const val VK_PRIOR = 0x21
    const val VK_NEXT = 0x22
    const val VK_END = 0x23
    const val VK_HOME = 0x24
    const val VK_LEFT = 0x25
    const val VK_UP = 0x26
    const val VK_RIGHT = 0x27
    const val VK_DOWN = 0x28
    const val VK_SNAPSHOT = 0x2C
    const val VK_INSERT = 0x2D
    const val VK_DELETE = 0x2E
    const val VK_LWIN = 0x5B
    const val VK_A = 0x41
    const val VK_C = 0x43
    const val VK_D = 0x44
    const val VK_E = 0x45
    const val VK_F = 0x46
    const val VK_L = 0x4C
    const val VK_R = 0x52
    const val VK_S = 0x53
    const val VK_T = 0x54
    const val VK_V = 0x56
    const val VK_W = 0x57
    const val VK_X = 0x58
    const val VK_Y = 0x59
    const val VK_Z = 0x5A
    const val VK_F4 = 0x73

    private const val TYPE_CLIPBOARD_PUSH = 79
    private const val TYPE_CLIPBOARD = 69
    private const val TYPE_CLIPBOARD_ASK = 78
    private const val TYPE_CLIPBOARD_IMAGE = 125
    private const val TYPE_CLIPBOARD_TEXT = 124
    private const val TYPE_CLIPBOARD_DATA_END = 76
    private const val TYPE_MATRIX_FLAG = 0x80

    /**
     * 魔数（Encryption.cs Get24BitHash）：对「安全码 ASCII 补零到 32 字节」做 SHA-512，
     * 再对哈希值迭代 50000 次，取 (h[0]<<23)+(h[1]<<16)+(h[63]<<8)+h[2]。
     * 结果恒小于 2^31（h[0] 最高进到 bit30），Int 算术与 PC 端 uint 完全一致。
     */
    fun computeMagicNumber(key: String): Int {
        val md = MessageDigest.getInstance("SHA-512")
        val seed = ByteArray(PACKAGE_SIZE)
        val kb = key.toByteArray(Charsets.US_ASCII)
        System.arraycopy(kb, 0, seed, 0, minOf(PACKAGE_SIZE, kb.size))
        var hash = md.digest(seed)
        repeat(50_000) { hash = md.digest(hash) }
        val h0 = hash[0].toInt() and 0xFF
        val h1 = hash[1].toInt() and 0xFF
        val h2 = hash[2].toInt() and 0xFF
        val hLast = hash[hash.size - 1].toInt() and 0xFF
        // 注意：与 PC 端一致用「+」，位重叠时的进位行为必须保留
        return (h0 shl 23) + (h1 shl 16) + (hLast shl 8) + h2
    }

    fun isBigPackage(type: Int): Boolean = when (type) {
        TYPE_HELLO,
        TYPE_AWAKE,
        TYPE_HEARTBEAT,
        TYPE_HEARTBEAT_EX,
        TYPE_HANDSHAKE,
        TYPE_HANDSHAKE_ACK,
        TYPE_CLIPBOARD_PUSH,
        TYPE_CLIPBOARD,
        TYPE_CLIPBOARD_ASK,
        TYPE_CLIPBOARD_IMAGE,
        TYPE_CLIPBOARD_TEXT,
        TYPE_CLIPBOARD_DATA_END -> true
        else -> (type and TYPE_MATRIX_FLAG) == TYPE_MATRIX_FLAG
    }

    /**
     * 机器名：ASCII、空格右填充到 32 字节（DATA.cs MachineName）。
     */
    fun encodeMachineName(name: String): ByteArray {
        val trimmed = name.take(32)
        val bytes = trimmed.toByteArray(Charsets.US_ASCII).copyOf(32)
        for (i in bytes.indices) {
            if (bytes[i] == 0.toByte()) bytes[i] = ' '.code.toByte()
        }
        return bytes
    }

    fun decodeMachineName(buf: ByteArray, offset: Int = 32): String {
        val end = (offset until offset + 32).firstOrNull { buf[it] == 0.toByte() } ?: (offset + 32)
        return String(buf, offset, end - offset, Charsets.US_ASCII).trim()
    }

    // ---- 包构建 ----

    /**
     * 构建一个包。payload 为偏移 16..31 的 16 字节负载（MOUSEDATA / KEYBDDATA /
     * Machine1..4 / DateTime 等，由调用方编码），null 表示全零。
     */
    fun buildPacket(
        type: Int,
        id: Int,
        src: Int,
        des: Int,
        machineName: String,
        magicNumber: Int,
        payload: ByteArray? = null,
    ): ByteArray {
        val size = if (isBigPackage(type)) PACKAGE_SIZE_EX else PACKAGE_SIZE
        val buf = ByteArray(size)
        buf[0] = type.toByte()
        putInt(buf, 4, id)
        putInt(buf, 8, src)
        putInt(buf, 12, des)
        if (payload != null) {
            System.arraycopy(payload, 0, buf, 16, 16)
        }
        if (size == PACKAGE_SIZE_EX) {
            System.arraycopy(encodeMachineName(machineName), 0, buf, 32, 32)
        }
        finalizeHeader(buf, magicNumber)
        return buf
    }

    /**
     * 写入魔数与校验和（对应 SocketStuff.TcpSendData）：
     * byte2-3 = 魔数高 16 位；byte1 = bytes[2..31] 累加和低 8 位。
     */
    fun finalizeHeader(buf: ByteArray, magicNumber: Int) {
        buf[3] = ((magicNumber shr 24) and 0xFF).toByte()
        buf[2] = ((magicNumber shr 16) and 0xFF).toByte()
        var sum = 0
        for (i in 2 until PACKAGE_SIZE) {
            sum = (sum + (buf[i].toInt() and 0xFF)) and 0xFF
        }
        buf[1] = sum.toByte()
    }

    /** 校验收到的 32 字节包头（对应 ProcessReceivedDataEx，校验范围只覆盖前 32 字节）。 */
    fun validateHeader(buf: ByteArray, magicNumber: Int): Boolean {
        val magic16 = ((buf[3].toInt() and 0xFF) shl 8) or (buf[2].toInt() and 0xFF)
        val expected16 = (magicNumber shr 16) and 0xFFFF
        if (magic16 != expected16) return false
        var sum = 0
        for (i in 2 until PACKAGE_SIZE) {
            sum = (sum + (buf[i].toInt() and 0xFF)) and 0xFF
        }
        return (buf[1].toInt() and 0xFF) == sum
    }

    // ---- 负载编码 ----

    /** MOUSEDATA：X, Y, WheelDelta, dwFlags（偏移 16/20/24/28）。 */
    fun mousePayload(x: Int, y: Int, wheelDelta: Int, dwFlags: Int): ByteArray {
        val p = ByteArray(16)
        putInt(p, 0, x)
        putInt(p, 4, y)
        putInt(p, 8, wheelDelta)
        putInt(p, 12, dwFlags)
        return p
    }

    /** KEYBDDATA + DateTime：偏移 16 tick（毫秒）、24 wVk、28 dwFlags。 */
    fun keyPayload(vk: Int, dwFlags: Int): ByteArray {
        val p = ByteArray(16)
        putLong(p, 0, System.currentTimeMillis())
        putInt(p, 8, vk)
        putInt(p, 12, dwFlags)
        return p
    }

    /** 握手随机负载：Machine1..4（偏移 16/20/24/28，与 DateTime 等 union 重叠）。 */
    fun handshakePayload(m1: Int, m2: Int, m3: Int, m4: Int): ByteArray {
        val p = ByteArray(16)
        putInt(p, 0, m1)
        putInt(p, 4, m2)
        putInt(p, 8, m3)
        putInt(p, 12, m4)
        return p
    }

    fun getInt(buf: ByteArray, offset: Int): Int =
        (buf[offset].toInt() and 0xFF) or
            ((buf[offset + 1].toInt() and 0xFF) shl 8) or
            ((buf[offset + 2].toInt() and 0xFF) shl 16) or
            ((buf[offset + 3].toInt() and 0xFF) shl 24)

    fun putInt(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value shr 8) and 0xFF).toByte()
        buf[offset + 2] = ((value shr 16) and 0xFF).toByte()
        buf[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }

    fun putLong(buf: ByteArray, offset: Int, value: Long) {
        for (i in 0 until 8) {
            buf[offset + i] = ((value shr (8 * i)) and 0xFF).toByte()
        }
    }
}
