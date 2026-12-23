package com.xf8410.matsuri
import android.app.*
import android.content.*
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.*
import android.provider.Settings
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
import android.util.TypedValue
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
    private var started = false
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
        return START_STICKY
    }
    override fun onDestroy() { handler.removeCallbacks(tick); started = false; super.onDestroy() }
    override fun onBind(i: Intent?) = null
    companion object { const val ACTION_DECISION = "com.xf8410.matsuri.DECISION" }
}
/** 游戏内悬浮小窗：推荐/第二候选分差/状态行 + 帧来源；等待新帧明示双目录。
 *  无悬浮窗权限时不 addView（防崩），主界面引导授权。
 *  TODO: 拖动、长按收起小圆点、点进详情。 */
class OverlayService : Service() {
    private var wm: WindowManager? = null; private var tv: TextView? = null
    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val src = i.getStringExtra("source") ?: ""
            val file = i.getStringExtra("file") ?: ""
            val body = DecisionText.render(i.getStringExtra("json") ?: "") +
                if (src.isNotEmpty()) "\n来源：$src/$file" else ""
            tv?.text = bigFirstLine(body)
        }
        /** 首行大字加粗黄色（★点这个★ 动作名），其余小字：
         *  用户不用读懂分数，照首选在游戏里自己点。 */
        private fun bigFirstLine(body: String): CharSequence {
            val end = body.indexOf('\n').let { if (it < 0) body.length else it }
            val sp = SpannableString(body)
            val px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 28f,
                resources.displayMetrics).toInt()
            sp.setSpan(AbsoluteSizeSpan(px), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sp.setSpan(StyleSpan(Typeface.BOLD), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sp.setSpan(ForegroundColorSpan(Color.YELLOW), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return sp
        }
    }
    override fun onCreate() { super.onCreate()
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        wm = getSystemService(WindowManager::class.java)
        tv = TextView(this).apply {
            text = "等待新帧\n监听 hachimi/matsuri（优先）\n+ Download/uma_so/matsuri"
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
        registerReceiver(rx, IntentFilter(FrameWatchService.ACTION_DECISION), RECEIVER_NOT_EXPORTED)
    }
    override fun onDestroy() {
        runCatching { unregisterReceiver(rx) }
        tv?.let { runCatching { wm?.removeView(it) } }
        super.onDestroy()
    }
    override fun onBind(i: Intent?) = null
}
