package com.xf8410.matsuri
import android.app.Activity
import android.content.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.*
/** 主界面：真引擎初始化 + 档位选择 + 决策三行显示（四页 Compose 化待后）。
 *  档位 search_n：0 手写 / 512 快速 / 1024 均衡 / 2048 全力，真机实测后定版。 */
class MainActivity : Activity() {
    private lateinit var status: TextView
    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val src = i.getStringExtra("source") ?: ""
            val file = i.getStringExtra("file") ?: ""
            status.text = DecisionText.render(i.getStringExtra("json") ?: "") +
                if (src.isNotEmpty()) "\n来源：$src/$file" else ""
        }
    }
    override fun onCreate(b: Bundle?) { super.onCreate(b)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        status = TextView(this).apply { textSize = 18f; text = "引擎初始化中…" }
        root.addView(status)
        val tiers = listOf(0 to "手写档(0)", 512 to "快速(512·默认)", 1024 to "均衡(1024)", 2048 to "全力(2048)")
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((n, label) in tiers) row.addView(Button(this).apply {
            text = label; setOnClickListener {
                status.text = "切换到${Engine.tierLabel(n)}，初始化中…"
                Thread { val s = Engine.init(this@MainActivity, n)
                    runOnUiThread { status.text = s } }.start()
            } })
        root.addView(row)
        root.addView(Button(this).apply { text = "开悬浮窗权限"; setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } })
        root.addView(Button(this).apply { text = "开全部文件访问（读 hachimi + Download 双帧目录）"; setOnClickListener {
            if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager())
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:$packageName")))
            else Toast.makeText(this@MainActivity, "已授权或系统版本不需要", Toast.LENGTH_SHORT).show() } })
        root.addView(Button(this).apply { text = "启动监听+悬浮窗"; setOnClickListener {
            startForegroundService(Intent(this@MainActivity, FrameWatchService::class.java))
            if (Settings.canDrawOverlays(this@MainActivity)) {
                startService(Intent(this@MainActivity, OverlayService::class.java))
                status.text = "监听中（当前档：${Engine.tierLabel(Engine.searchN)}）：hachimi/matsuri（优先）+ Download/uma_so/matsuri，等待新帧"
            } else {
                Toast.makeText(this@MainActivity, "监听已启动；悬浮窗未授权，点上方按钮开权限", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } } })
        root.addView(Button(this).apply { text = "重置会话（新一局）"; setOnClickListener {
            Thread { NativeBridge.nativeReset(); FrameStore.markLatestSeen()
                runOnUiThread { status.text = "会话已重置，等待新帧（旧帧不重喂）" } }.start() } })
        setContentView(root)
        registerReceiver(rx, IntentFilter(FrameWatchService.ACTION_DECISION), RECEIVER_NOT_EXPORTED)
        Thread { val s = Engine.ensure(this); runOnUiThread { status.text = s } }.start()
    }
    override fun onDestroy() { unregisterReceiver(rx); super.onDestroy() }
}
