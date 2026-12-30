package com.samuel5945.mwbmobile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/**
 * 悬浮在安卓最上层的自绘橘猫指针（与 PC 版 cat Arrow 同一母版图、同一热点比例 9/256, 8/256）。
 * 窗口完全不可触摸（FLAG_NOT_TOUCHABLE），不抢焦点、不拦截任何屏幕触控。
 */
class PhoneNodeOverlay(private val context: Context) {

    companion object {
        private const val HOT_RATIO_X = 9f / 256f
        private const val HOT_RATIO_Y = 8f / 256f
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var view: CatCursorView? = null
    private var wm: WindowManager? = null
    private var params: WindowManager.LayoutParams? = null

    @Volatile private var targetX = 0f
    @Volatile private var targetY = 0f
    private var movePosted = false
    private var visible = false
    private var pressed = false

    private val applyMoveRunnable = Runnable {
        movePosted = false
        val w = wm ?: return@Runnable
        val p = params ?: return@Runnable
        val v = view ?: return@Runnable
        if (!visible || v.parent == null) return@Runnable
        p.x = (targetX - v.hotXInView).toInt()
        p.y = (targetY - v.hotYInView).toInt()
        try {
            w.updateViewLayout(v, p)
        } catch (_: Exception) {
        }
    }

    fun show(x: Float, y: Float) = mainHandler.post {
        targetX = x; targetY = y
        if (!Settings.canDrawOverlays(context)) return@post
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm = windowManager
        if (view == null) {
            val v = CatCursorView(context)
            val p = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.RGBA_8888,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
            }
            view = v
            params = p
            try {
                windowManager.addView(v, p)
            } catch (e: Exception) {
                android.util.Log.e("PhoneNodeOverlay", "addView failed", e)
                view = null
                params = null
                return@post
            }
        }
        visible = true
        view?.visibility = View.VISIBLE
        applyPositionNow()
    }

    fun updatePosition(x: Float, y: Float) {
        targetX = x
        targetY = y
        if (movePosted) return
        movePosted = true
        mainHandler.post(applyMoveRunnable)
    }

    private fun applyPositionNow() {
        val w = wm ?: return
        val p = params ?: return
        val v = view ?: return
        if (v.parent == null) return
        p.x = (targetX - v.hotXInView).toInt()
        p.y = (targetY - v.hotYInView).toInt()
        try {
            w.updateViewLayout(v, p)
        } catch (_: Exception) {
        }
    }

    fun setPressed(b: Boolean) = mainHandler.post {
        pressed = b
        view?.setPressedState(b)
    }

    fun pulseClick() = mainHandler.post {
        view?.pulse()
    }

    fun hide() = mainHandler.post {
        visible = false
        val v = view
        val w = wm
        if (v != null && v.parent != null) {
            try { w?.removeView(v) } catch (_: Exception) {}
        }
        view = null
        params = null
        pressed = false
    }

    private class CatCursorView(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private val bmpSize = 30f * density
        private val bmpHotX = HOT_RATIO_X * bmpSize
        private val bmpHotY = HOT_RATIO_Y * bmpSize
        private val margin = 2f * density

        val hotXInView = bmpHotX + margin
        val hotYInView = bmpHotY + margin
        private val viewW = (hotXInView + bmpSize - bmpHotX + margin).toInt() + 1
        private val viewH = (hotYInView + bmpSize - bmpHotY + margin).toInt() + 1

        private val bmp: Bitmap = BitmapFactory.decodeResource(resources, R.drawable.cat_cursor_arrow)
        private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * density
            color = Color.argb(220, 255, 152, 40)
        }
        private val haloFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(52, 255, 152, 40)
        }
        private val dst = RectF()
        private var pressedNow = false
        private var rippleStartAt = 0L

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(viewW, viewH)
        }

        fun setPressedState(b: Boolean) {
            pressedNow = b
            invalidate()
        }

        fun pulse() {
            rippleStartAt = System.currentTimeMillis()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val now = System.currentTimeMillis()
            if (pressedNow) {
                canvas.drawCircle(hotXInView, hotYInView, 12f * density, haloFill)
                canvas.drawCircle(hotXInView, hotYInView, 12f * density, haloPaint)
            }
            if (rippleStartAt > 0L) {
                val dt = (now - rippleStartAt) / 360f
                if (dt < 1f) {
                    val r = (6f + 20f * dt) * density
                    val alpha = (200 * (1f - dt)).toInt().coerceIn(0, 255)
                    haloPaint.color = Color.argb(alpha, 255, 167, 38)
                    canvas.drawCircle(hotXInView, hotYInView, r, haloPaint)
                    postInvalidateOnAnimation()
                } else {
                    rippleStartAt = 0L
                    haloPaint.color = Color.argb(220, 255, 152, 40)
                }
            }
            dst.set(
                hotXInView - bmpHotX,
                hotYInView - bmpHotY,
                hotXInView - bmpHotX + bmpSize,
                hotYInView - bmpHotY + bmpSize,
            )
            canvas.drawBitmap(bmp, null, dst, bmpPaint)
        }
    }
}
