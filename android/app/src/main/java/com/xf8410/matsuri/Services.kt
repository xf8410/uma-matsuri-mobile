package com.xf8410.matsuri
import android.app.*
import android.content.*
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.TextView
/** 前台服务保活 + 双目录轮询（500ms）：hachimi/matsuri 优先 +
 *  Download/uma_so/matsuri（见 FrameStore 优先/去重口径）；
 *  新帧 -> 真引擎 -> 广播决策+来源。计算在后台线程，UI 永不阻塞；
 *  忙时不取帧（帧不被消费），算完下一轮直接取最新帧不叠旧帧。
 *  OPPO 省电须用户手动放行自启动与电池优化。 */
class FrameWatchService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var busy = false
    @Volatile private var soLoop = false
    private var started = false
    /** 自动开育成帧：未 active 每 3s 探测（status 通才调 on），
     *  active 后每 15s 只查 status 更新 written；状态行广播主界面+悬浮窗。 */
    private fun startSoLoop() {
        if (soLoop) return; soLoop = true
        Thread {
            while (soLoop) {
                val probe = SoClient.probeOnce()
                sendBroadcast(Intent(ACTION_SO_STATUS)
                    .putExtra("line", SoClient.statusLine(probe)))
                try { Thread.sleep(if (probe is SoClient.Probe.Active) 15000 else 3000) }
                catch (e: InterruptedException) { break }
            }
        }.start()
    }
    private val tick = object : Runnable {
        override fun run() {
            if (!busy) FrameStore.latest()?.let { frame ->
                busy = true
                Thread {
                    try {
                        Engine.ensure(this@FrameWatchService)
                        val out = NativeBridge.handleFrame(frame.json)
                        sendBroadcast(Intent(ACTION_DECISION)
                            .putExtra("json", out)
                            .putExtra("source", frame.sourceLabel)
                            .putExtra("file", frame.fileName))
                    } finally { busy = false }
                }.start()
            }
            handler.postDelayed(this, 500)
        }
    }
    override fun onCreate() { super.onCreate()
        val ch = NotificationChannel("watch", "帧监听", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        startForeground(1, Notification.Builder(this, "watch")
            .setContentTitle("Matsuri 监听中")
            .setContentText("hachimi/matsuri（优先）+ Download/uma_so/matsuri")
            .setSmallIcon(android.R.drawable.ic_dialog_info).build())
        Thread { Engine.ensure(this) }.start()
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!started) { started = true; handler.post(tick) }
        startSoLoop()
        return START_STICKY
    }
    override fun onDestroy() { handler.removeCallbacks(tick); started = false; soLoop = false; super.onDestroy() }
    override fun onBind(i: Intent?) = null
    companion object {
        const val ACTION_DECISION = "com.xf8410.matsuri.DECISION"
        const val ACTION_SO_STATUS = "com.xf8410.matsuri.SO_STATUS"
    }
}
/** 游戏内悬浮小窗（普通版样式）：推荐/第二候选分差/期望+运气行 + 帧来源；等待新帧明示双目录。
 *  无悬浮窗权限时不 addView（防崩），主界面引导授权。
 *  TODO: 拖动、长按收起小圆点、点进详情。 */
class OverlayService : Service() {
    private var wm: WindowManager? = null; private var tv: TextView? = null
    private var soLine = "等待游戏/so…自动开育成帧中"
    private var body = "等待新帧\n监听 hachimi/matsuri（优先）\n+ Download/uma_so/matsuri"
    private fun refresh() { tv?.text = body + "\n" + soLine }
    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == FrameWatchService.ACTION_SO_STATUS) {
                soLine = i.getStringExtra("line") ?: soLine; refresh(); return
            }
            val src = i.getStringExtra("source") ?: ""
            val file = i.getStringExtra("file") ?: ""
            body = DecisionText.render(i.getStringExtra("json") ?: "") +
                if (src.isNotEmpty()) "\n来源：$src/$file" else ""
            refresh()
        }
    }
    override fun onCreate() { super.onCreate()
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        wm = getSystemService(WindowManager::class.java)
        tv = TextView(this).apply {
            text = body + "\n" + soLine
            textSize = 16f; setPadding(24, 16, 24, 16)
            setTextColor(Color.WHITE); setBackgroundColor(Color.argb(180, 0, 0, 0))
            maxWidth = 720
        }
        val p = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        wm?.addView(tv, p)
        registerReceiver(rx, IntentFilter().apply {
            addAction(FrameWatchService.ACTION_DECISION)
            addAction(FrameWatchService.ACTION_SO_STATUS)
        }, RECEIVER_NOT_EXPORTED)
    }
    override fun onDestroy() {
        runCatching { unregisterReceiver(rx) }
        tv?.let { runCatching { wm?.removeView(it) } }
        super.onDestroy()
    }
    override fun onBind(i: Intent?) = null
}
