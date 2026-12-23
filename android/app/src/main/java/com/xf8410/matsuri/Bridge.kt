package com.xf8410.matsuri
import java.io.File
/** Rust 决策库 JNI 桥：三接口，游戏逻辑全在 Rust（matsuri-ai handle_frame）。
 *  .so 未就绪时明示「决策库未装」，不拿假推荐冒充。 */
object NativeBridge {
    val loaded: Boolean = runCatching { System.loadLibrary("matsuri_mobile") }.isSuccess
    external fun nativeInit(dataDir: String, searchN: Int): Boolean
    external fun nativeHandleFrame(frameJson: String): String
    external fun nativeReset()
    fun handleFrame(json: String): String =
        if (loaded) nativeHandleFrame(json) else "{\"error\":\"决策库未装（等 CI 出 .so）\"}"
}
/** 约定目录文件桥：so 插件写 Download/uma_so/matsuri/frame-t{turn}-{seq}.json（原子改名），
 *  App 只读最新一帧；同内容去重（G7 幂等）；过期帧标灰不冒充新回合。 */
object FrameStore {
    val dir = File("/sdcard/Download/uma_so/matsuri")
    private var lastDigest = 0L
    fun latest(): String? {
        val f = dir.listFiles { x -> x.name.startsWith("frame-") && x.extension == "json" }
            ?.maxByOrNull { it.lastModified() } ?: return null
        val text = runCatching { f.readText() }.getOrNull() ?: return null
        val d = text.hashCode().toLong()
        if (d == lastDigest) return null
        lastDigest = d; return text
    }
}
