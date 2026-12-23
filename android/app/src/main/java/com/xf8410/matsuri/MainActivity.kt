package com.xf8410.matsuri
import android.app.Activity
import android.content.*
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.*
/** 主界面骨架（底部四页待 Compose 化）：决策大卡片/局面/复盘/设置。
 *  第一版先手写档（search_n=0）+ 回放导入 + 同机帧，搜索档后加。 */
class MainActivity : Activity() {
    private lateinit var status: TextView
    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { status.text = i.getStringExtra("json") }
    }
    override fun onCreate(b: Bundle?) { super.onCreate(b)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        status = TextView(this).apply { textSize = 18f
            text = if (NativeBridge.loaded) "决策库已装，等待新帧" else "决策库未装（等 CI 出 .so），先验帧桥" }
        root.addView(status)
        root.addView(Button(this).apply { text = "开悬浮窗权限"; setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } })
        root.addView(Button(this).apply { text = "启动监听+悬浮窗"; setOnClickListener {
            startForegroundService(Intent(this@MainActivity, FrameWatchService::class.java))
            startService(Intent(this@MainActivity, OverlayService::class.java)) } })
        // TODO: 搜索档位（手写0/快速512-1024/均衡2048/全力4096-8192，真机实测后定版）
        // TODO: 回放帧导入（文件选择器喂 NativeBridge，逐帧与桌面对比）
        setContentView(root)
        registerReceiver(rx, IntentFilter(FrameWatchService.ACTION_DECISION), RECEIVER_NOT_EXPORTED)
    }
    override fun onDestroy() { unregisterReceiver(rx); super.onDestroy() }
}
