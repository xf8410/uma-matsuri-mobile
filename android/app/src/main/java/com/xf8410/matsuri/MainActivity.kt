package com.xf8410.matsuri
import android.app.Activity
import android.content.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.*
/** 主界面 v0.4.1：真引擎 + 档位 + 自动开育成帧 + 一键拉起游戏。
 *  点「启动游戏」只拉起日服 App 本体并自动开育成帧+监听，
 *  不自动进剧本、不点训练、不执行任何游戏动作，推荐照着手动点。
 *  档位 search_n：8192 电脑版同档（默认，8核）/ 4096 / 2048 / 1024 / 512 / 0 手写，可降档。 */
class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var soStatus: TextView
    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == FrameWatchService.ACTION_SO_STATUS) {
                soStatus.text = i.getStringExtra("line") ?: soStatus.text; return
            }
            val src = i.getStringExtra("source") ?: ""
            val file = i.getStringExtra("file") ?: ""
            status.text = Engine.perfLine() + "\n" + DecisionText.render(i.getStringExtra("json") ?: "") +
                if (src.isNotEmpty()) "\n来源：$src/$file" else ""
        }
    }
    /** 启动监听+悬浮窗；育成帧由 FrameWatchService 自动开启并重试。 */
    private fun startListening() {
        startForegroundService(Intent(this, FrameWatchService::class.java))
        if (Settings.canDrawOverlays(this)) {
            startService(Intent(this, OverlayService::class.java))
            status.text = "监听中（当前档：${Engine.tierLabel(Engine.searchN)}）：hachimi/matsuri（优先）+ Download/uma_so/matsuri，等待新帧"
        } else {
            Toast.makeText(this, "监听已启动；悬浮窗未授权，点上方按钮开权限", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
    }
    override fun onCreate(b: Bundle?) { super.onCreate(b)
        AppLog.init(this)
        AppLog.log("app", AppLog.version() + " 主界面打开 档位=${Engine.searchN}" +
            " 日志目录=Download/uma_so/matsuri/logs/（无权限回退内部目录）")
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        status = TextView(this).apply { textSize = 18f; text = "引擎初始化中…（v0.4.1）" }
        root.addView(status)
        soStatus = TextView(this).apply { textSize = 16f
            text = "育成帧：点「启动游戏」或「启动监听+悬浮窗」后自动开启，不用手动开浏览器" }
        root.addView(soStatus)
        val tiers = listOf(8192 to "8192·默认", 4096 to "4096", 2048 to "2048", 1024 to "1024", 512 to "512", 0 to "手写(0)")
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((n, label) in tiers) row.addView(Button(this).apply {
            text = label; setOnClickListener {
                status.text = "切换到${Engine.tierLabel(n)}，初始化中…"
                AppLog.log("tier", "切换档位 -> $n")
                Thread { val s = Engine.init(this@MainActivity, n); AppLog.log("engine", s)
                    runOnUiThread { status.text = s } }.start()
            } })
        root.addView(row)
        root.addView(Button(this).apply { text = "启动游戏（自动开育成帧+监听）"; setOnClickListener {
            val launch = packageManager.getLaunchIntentForPackage(SoClient.GAME_PACKAGE)
            if (launch == null) {
                soStatus.text = "没找到日服游戏 ${SoClient.GAME_PACKAGE}，请确认已安装日服（或被系统隐藏），育成帧未开启"
                Toast.makeText(this@MainActivity, "没找到日服游戏，请确认已安装", Toast.LENGTH_LONG).show()
            } else {
                startListening()
                soStatus.text = "已拉起游戏，等待 so 起来后自动开育成帧…"
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launch)
            } } })
        root.addView(Button(this).apply { text = "开悬浮窗权限"; setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } })
        root.addView(Button(this).apply { text = "开全部文件访问（读 hachimi + Download 双帧目录）"; setOnClickListener {
            if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager())
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:$packageName")))
            else Toast.makeText(this@MainActivity, "已授权或系统版本不需要", Toast.LENGTH_SHORT).show() } })
        root.addView(Button(this).apply { text = "启动监听+悬浮窗（自动开育成帧）"; setOnClickListener {
            startListening() } })
        root.addView(Button(this).apply {
            text = "停止监听+悬浮窗（不关 so 帧开关，帧继续保存）"
            setOnClickListener {
                AppLog.log("app", "主界面停止监听+悬浮窗：" +
                    SoClient.CLOSE_KEEPS_FRAME_ON)
                stopService(Intent(this@MainActivity, OverlayService::class.java))
                stopService(Intent(this@MainActivity, FrameWatchService::class.java))
                status.text = "已停止监听+悬浮窗；" + SoClient.CLOSE_KEEPS_FRAME_ON +
                    "。游戏重启后帧开关会复位，届时重新点启动监听自动再开"
            } })
        root.addView(Button(this).apply { text = "重置会话（新一局）"; setOnClickListener {
            Thread { NativeBridge.nativeReset(); FrameStore.markLatestSeen()
                runOnUiThread { status.text = "会话已重置，等待新帧（旧帧不重喂）" } }.start() } })
        setContentView(root)
        registerReceiver(rx, IntentFilter().apply {
            addAction(FrameWatchService.ACTION_DECISION)
            addAction(FrameWatchService.ACTION_SO_STATUS)
        }, RECEIVER_NOT_EXPORTED)
        Thread { val s = Engine.ensure(this); AppLog.log("engine", s)
            runOnUiThread { status.text = s + "\n日志：Download/uma_so/matsuri/logs/" } }.start()
    }
    override fun onDestroy() { unregisterReceiver(rx); super.onDestroy() }
}
