package com.xf8410.matsuri
import android.app.*
import android.content.*
import android.graphics.PixelFormat
import android.os.*
import android.view.*
import android.widget.TextView
/** 前台服务保活 + 轮询约定目录（500ms）；新帧 -> 真引擎 -> 广播三行决策。
 *  计算在后台线程，UI 永不阻塞；OPPO 省电须用户手动放行自启动与电池优化。 */
class FrameWatchService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var busy = false
    private val tick = object : Runnable {
        override fun run() {
            if (!busy) FrameStore.latest()?.let { json ->
                busy = true
                Thread {
                    Engine.ensure(this@FrameWatchService)
                    val out = NativeBridge.handleFrame(json)
                    sendBroadcast(Intent(ACTION_DECISION).putExtra("json", out))
                    busy = false
                }.start()
            }
            handler.postDelayed(this, 500)
        }
    }
    override fun onCreate() { super.onCreate()
        val ch = NotificationChannel("watch", "帧监听", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        startForeground(1, Notification.Builder(this, "watch")
            .setContentTitle("Matsuri 监听中").setSmallIcon(android.R.drawable.ic_dialog_info).build())
        Thread { Engine.ensure(this) }.start()
        handler.post(tick)
    }
    override fun onDestroy() { handler.removeCallbacks(tick); super.onDestroy() }
    override fun onBind(i: Intent?) = null
    companion object { const val ACTION_DECISION = "com.xf8410.matsuri.DECISION" }
}
/** 游戏内悬浮小窗：推荐/第二候选分差/状态行三行；等待新帧明示。
 *  TODO: 拖动、长按收起小圆点、点进详情。 */
class OverlayService : Service() {
    private lateinit var wm: WindowManager; private lateinit var tv: TextView
    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            tv.text = DecisionText.render(i.getStringExtra("json") ?: "")
        }
    }
    override fun onCreate() { super.onCreate()
        wm = getSystemService(WindowManager::class.java)
        tv = TextView(this).apply { text = "等待新帧"; textSize = 16f; setPadding(24, 16, 24, 16) }
        val p = WindowManager.LayoutParams(640, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        wm.addView(tv, p)
        registerReceiver(rx, IntentFilter(FrameWatchService.ACTION_DECISION), RECEIVER_NOT_EXPORTED)
    }
    override fun onDestroy() { unregisterReceiver(rx); wm.removeView(tv); super.onDestroy() }
    override fun onBind(i: Intent?) = null
}
