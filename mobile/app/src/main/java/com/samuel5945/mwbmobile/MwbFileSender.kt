package com.samuel5945.mwbmobile

import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * 附件直传：TCP 连 PC 的 {主控端口+2}（默认 15103），协议：
 * "MWBF" + int(nameLen) + UTF-8 文件名 + long(字节数) + 原始字节流。
 * PC 端（PhoneFileServer）保存到 下载\无界鼠标手机端\，图片额外进剪贴板。
 */
object MwbFileSender {

    private const val MAGIC = "MWBF"
    private const val CONNECT_TIMEOUT_MS = 8000
    private const val CHUNK = 64 * 1024

    /**
     * @param openStream 返回 (总大小, 输入流)；发送线程内调用，输入流由本函数负责关闭。
     */
    fun send(
        host: String,
        port: Int,
        fileName: String,
        openStream: () -> Pair<Long, InputStream>,
        onProgress: (sent: Long, total: Long) -> Unit,
        onDone: (ok: Boolean, message: String) -> Unit,
    ) {
        Thread {
            var input: InputStream? = null
            var ok = false
            var message = ""
            try {
                val (total, stream) = openStream()
                input = stream
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
                    socket.tcpNoDelay = true
                    socket.soTimeout = 60000

                    val out = socket.getOutputStream()
                    val nameBuf = fileName.toByteArray(Charsets.UTF_8)
                    out.write(MAGIC.toByteArray(Charsets.US_ASCII))
                    out.write(int32(nameBuf.size))
                    out.write(nameBuf)
                    out.write(int64(total))
                    out.flush()

                    val buf = ByteArray(CHUNK)
                    var sent = 0L
                    while (sent < total) {
                        val n = input.read(buf, 0, minOf(CHUNK, (total - sent).toInt()))
                        if (n < 0) throw IOException("输入流提前结束")
                        out.write(buf, 0, n)
                        sent += n
                        if (total > 512 * 1024 && sent % (1024 * 1024) < CHUNK) {
                            onProgress(sent, total)
                        }
                    }
                    out.flush()
                    onProgress(total, total)
                    ok = true
                    message = "发送完成"
                }
            } catch (e: Exception) {
                ok = false
                message = if (e is IOException && e.message?.contains("refused") == true) {
                    "电脑端无响应：请确认 PC 端为 v2026.11.22.13+"
                } else {
                    e.message ?: e.javaClass.simpleName
                }
            } finally {
                runCatching { input?.close() }
            }
            onDone(ok, message)
        }.start()
    }

    private fun int32(v: Int): ByteArray = byteArrayOf(
        (v and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(),
        ((v shr 16) and 0xFF).toByte(),
        ((v shr 24) and 0xFF).toByte(),
    )

    private fun int64(v: Long): ByteArray = ByteArray(8) { i -> ((v shr (8 * i)) and 0xFF).toByte() }
}
