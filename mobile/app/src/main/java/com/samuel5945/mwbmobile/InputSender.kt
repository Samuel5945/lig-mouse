package com.samuel5945.mwbmobile

import android.os.Handler
import android.os.Looper

/**
 * 输入宿主接口：单机直连（MwbConnection）与多机矩阵（MwbMatrix）都实现它，
 * 触控/键盘事件由此路由到「当前控制目标」。
 */
interface MwbInputHost {
    fun sendMouseMove(dx: Int, dy: Int)
    fun sendMouseButton(dwFlags: Int)
    fun sendWheel(deltaNotches: Int, horizontal: Boolean)
    fun sendKey(vk: Int, dwFlags: Int)
    fun sendText(text: String)
}

/**
 * 触控事件 → 协议包。
 *
 * - 相对移动合批（~8ms），减少小包数量；
 * - 点击 = DOWN+UP 两个包背靠背（SendInput 顺序执行即成一次点击，
 *   两次快速点击由 Windows 合成双击）；
 * - 滚轮按格数（120/格）发送。
 */
class InputSender(private val host: MwbInputHost) {

    private val handler = Handler(Looper.getMainLooper())

    private var accX = 0
    private var accY = 0
    private var flushPending = false

    /** 累积相对位移，定时合批发出。 */
    fun addMove(dx: Int, dy: Int) {
        synchronized(this) {
            accX += dx
            accY += dy
        }
        if (!flushPending) {
            flushPending = true
            handler.postDelayed({ flushMoves() }, MOVE_FLUSH_INTERVAL_MS)
        }
    }

    fun flushMoves() {
        flushPending = false
        val dx: Int
        val dy: Int
        synchronized(this) {
            dx = accX
            dy = accY
            accX = 0
            accY = 0
        }
        if (dx != 0 || dy != 0) {
            host.sendMouseMove(dx, dy)
        }
    }

    /** 立即清空待发位移（手势被打断时用）。 */
    fun cancelMoves() {
        handler.removeCallbacksAndMessages(null)
        flushPending = false
        synchronized(this) {
            accX = 0
            accY = 0
        }
    }

    fun leftDown() = host.sendMouseButton(MwbProtocol.WM_LBUTTONDOWN)

    fun leftUp() = host.sendMouseButton(MwbProtocol.WM_LBUTTONUP)

    fun leftClick() {
        host.sendMouseButton(MwbProtocol.WM_LBUTTONDOWN)
        host.sendMouseButton(MwbProtocol.WM_LBUTTONUP)
    }

    fun rightClick() {
        host.sendMouseButton(MwbProtocol.WM_RBUTTONDOWN)
        host.sendMouseButton(MwbProtocol.WM_RBUTTONUP)
    }

    fun middleClick() {
        host.sendMouseButton(MwbProtocol.WM_MBUTTONDOWN)
        host.sendMouseButton(MwbProtocol.WM_MBUTTONUP)
    }

    /** 滚动 notches 格（正=上/左，负=下/右）。 */
    fun wheel(notches: Int, horizontal: Boolean = false) {
        if (notches != 0) host.sendWheel(notches, horizontal)
    }

    /** 发送一串文本（支持中文/emoji，按 UTF-16 码元注入）。 */
    fun sendText(text: String) {
        flushMoves()
        host.sendText(text)
    }

    /** 快捷键（可选扩展键：方向键/Home/End/Delete 需 EXTENDED）。 */
    fun tapKey(vk: Int, extended: Boolean = false) {
        val ext = if (extended) MwbProtocol.LLKHF_EXTENDED else 0
        host.sendKey(vk, ext)
        host.sendKey(vk, ext or MwbProtocol.LLKHF_UP)
    }

    /** Ctrl 组合键：剪切 Ctrl+X / 复制 Ctrl+C / 粘贴 Ctrl+V / 全选 Ctrl+A。 */
    fun ctrlPlus(vk: Int) {
        host.sendKey(MwbProtocol.VK_CONTROL, 0)
        host.sendKey(vk, 0)
        host.sendKey(vk, MwbProtocol.LLKHF_UP)
        host.sendKey(MwbProtocol.VK_CONTROL, MwbProtocol.LLKHF_UP)
    }

    /** Shift+Enter：聊天/输入框内换行（不提交消息）。 */
    fun shiftEnter() {
        host.sendKey(MwbProtocol.VK_SHIFT, 0)
        host.sendKey(MwbProtocol.VK_RETURN, 0)
        host.sendKey(MwbProtocol.VK_RETURN, MwbProtocol.LLKHF_UP)
        host.sendKey(MwbProtocol.VK_SHIFT, MwbProtocol.LLKHF_UP)
    }

    companion object {
        private const val MOVE_FLUSH_INTERVAL_MS = 8L
    }
}
