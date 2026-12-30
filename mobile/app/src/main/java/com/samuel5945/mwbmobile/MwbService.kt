package com.samuel5945.mwbmobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder

/**
 * 连接保活前台服务：矩阵连接期间常驻通知，防止系统在选视频/锁屏/切后台时
 * 冻结进程或掐断网络（荣耀等厂商电池管理对后台应用尤其激进）。
 */
class MwbService : Service() {

    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "连接保持", NotificationManager.IMPORTANCE_LOW),
            )
        }
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
            val mode = if (android.os.Build.VERSION.SDK_INT >= 29) {
                android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                android.net.wifi.WifiManager.WIFI_MODE_FULL
            }
            wifiLock = wm.createWifiLock(mode, "mwbmobile:low_latency").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification: Notification =
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("无界鼠标·手机端")
                .setContentText("已连接电脑，触控板/键盘保持可用")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setOngoing(true)
                .build()
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            // dataSync 在 Android 15+ 有约 6 小时超时；矩阵保活是持续跨设备输入场景，
            // 使用 specialUse 避免服务到点被系统停止后手机节点悄悄失效。
            startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        running = true
        // 节点模式下服务被系统拉起/重启（含 START_STICKY 空 intent）时自动回连矩阵。
        PhoneNodeHub.init(this)
        PhoneNodeHub.ensureNodeConnected(this)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        running = false
        try {
            wifiLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
        wifiLock = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "mwb_keepalive"
        private const val NOTIFICATION_ID = 1

        var running: Boolean = false
            private set

        fun start(context: Context) {
            context.startForegroundService(Intent(context, MwbService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MwbService::class.java))
        }
    }
}
