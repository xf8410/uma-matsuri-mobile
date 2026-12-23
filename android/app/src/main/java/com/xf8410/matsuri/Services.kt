package com.xf8410.matsuri
import android.app.*
import android.content.*
import android.graphics.PixelFormat
import android.os.*
import android.view.*
import android.widget.TextView
/** 前台服务保活 + 轮询约定目录（500ms）；新帧 -> NativeBridge -> 广播给悬浮窗/主界面。
 *  OPPO 省电须用户手动放行自启动与电池优化（截图一步步引导）。 */
class FrameWatchService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            FrameStore.latest()?.let { json ->
                Thread { val out = NativeBridge.handleFrame(json)
                    sendBroadcast(Intent(ACTION_DECISION).putExtra("json", out)) }.start()
            }
            handler.postDelayed(this, 500)
        }
    }
    override fun onCreate() { super.onCreate()
        val ch = NotificationChannel("watch", "帧监听", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        startForeground(1, Notification.Builder(this, "watch")
            .setContentTitle("Matsuri 监听中").setSmallIcon(android.R.drawable.ic_dialog_info).build())
        handler.post(tick)
    }
    override fun onDestroy() { handler.removeCallbacks(tick); super.onDestroy() }
    override fun onBind(i: Intent?) = null
    companion object { const val ACTION_DECISION = "com.xf8410.matsuri.DECISION" }
}
/** 游戏内悬浮小窗：推荐/第二候选分差/状态行；等待新帧灰色明示。
 *  TODO: 决策 JSON 三行排版、拖动、长按收起小圆点、点进详情。 */
class OverlayService : Service() {
    private lateinit var wm: WindowManager; private lateinit var tv: TextView
    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { tv.text = i.getStringExtra("json") ?: "等待新帧" }
    }
    override fun onCreate() { super.onCreate()
        wm = getSystemService(WindowManager::class.java)
        tv = TextView(this).apply { text = "等待新帧"; textSize = 16f; setPadding(24, 16, 24, 16) }
        val p = WindowManager.LayoutParams(600, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        wm.addView(tv, p)
        registerReceiver(rx, IntentFilter(FrameWatchService.ACTION_DECISION), RECEIVER_NOT_EXPORTED)
    }
    override fun onDestroy() { unregisterReceiver(rx); wm.removeView(tv); super.onDestroy() }
    override fun onBind(i: Intent?) = null
}
