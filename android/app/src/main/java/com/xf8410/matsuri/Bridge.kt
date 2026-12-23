package com.xf8410.matsuri
import android.content.Context
import java.io.File
import org.json.JSONObject
/** Rust 真决策库 JNI 桥：init/handleFrame/reset/lastError，游戏逻辑全在
 *  Rust（matsuri-ai OnlineSession::handle_frame）。未初始化/帧错误回
 *  error JSON 明示，不拿假推荐冒充。 */
object NativeBridge {
    val loaded: Boolean = runCatching { System.loadLibrary("matsuri_mobile") }.isSuccess
    external fun nativeInit(dataDir: String, searchN: Int): Boolean
    external fun nativeHandleFrame(frameJson: String): String
    external fun nativeReset()
    external fun nativeLastError(): String
    fun handleFrame(json: String): String =
        if (loaded) nativeHandleFrame(json)
        else "{\"type\":\"error\",\"message\":\"决策库未装（.so 缺失）\"}"
    fun lastError(): String = if (loaded) nativeLastError() else "决策库未装（.so 缺失）"
}
/** 引擎 data 随包 assets/data（CI 从引擎仓 data/ 拷入，约 7.9MB），
 *  首启解到 App 私有目录 filesDir/data；assets/data-version.txt 变了重解。 */
object EngineData {
    fun ensure(ctx: Context): File {
        val dir = File(ctx.filesDir, "data")
        val version = runCatching {
            ctx.assets.open("data-version.txt").bufferedReader().readText().trim()
        }.getOrDefault("unknown")
        val marker = File(dir, ".version")
        if (marker.exists() && marker.readText().trim() == version) return dir
        dir.deleteRecursively(); dir.mkdirs()
        val names = ctx.assets.list("data") ?: emptyArray()
        for (name in names) {
            ctx.assets.open("data/$name").use { input ->
                File(dir, name).outputStream().use { input.copyTo(it) }
            }
        }
        marker.writeText(version)
        return dir
    }
}
/** 引擎初始化状态：档位 search_n（0 手写/512 快速/1024 均衡/2048 全力，
 *  真机实测后定版；桌面默认 8192 不照搬）。换档 = 重新 init。 */
object Engine {
    @Volatile var searchN: Int = 0
    @Volatile var ready: Boolean = false
    @Volatile var status: String = "决策库未初始化"
    @Synchronized fun init(ctx: Context, n: Int): String {
        searchN = n
        if (!NativeBridge.loaded) { ready = false; status = "决策库未装（.so 缺失）"; return status }
        val dir = runCatching { EngineData.ensure(ctx) }
            .getOrElse { ready = false; status = "data 解压失败: ${it.message}"; return status }
        ready = NativeBridge.nativeInit(dir.absolutePath, n)
        status = if (ready) "真引擎就绪（search_n=$n），等待新帧"
                 else "引擎初始化失败: ${NativeBridge.lastError()}"
        return status
    }
    @Synchronized fun ensure(ctx: Context): String =
        if (ready) status else init(ctx, searchN)
}
/** 约定目录文件桥：so 插件写 Download/uma_so/matsuri/frame-*.json（原子改名），
 *  App 只读最新一帧；同内容去重（G7 幂等）；过期帧不冒充新回合。
 *  target 34 分区存储下直读 Download 需全部文件访问权限，真机验后定。 */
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
/** 决策 JSON -> 三行人话：推荐 / 第二候选分差 / 状态行。
 *  口径：turn 0 基；期望终局分 t_n 八万级是判据，属性分不混报；
 *  手写档无搜索分明示。 */
object DecisionText {
    fun render(json: String): String = runCatching {
        val o = JSONObject(json)
        when (o.optString("type")) {
            "decision" -> {
                val turn = o.optInt("turn", -1)
                val idx = o.optInt("action_index", -1)
                val desc = o.optJSONArray("candidate_descriptions")
                val scores = o.optJSONArray("candidate_scores")
                val best = desc?.optString(idx) ?: "动作#$idx"
                val extra = o.optJSONObject("scenario_extra")
                val source = extra?.optString("score_source") ?: ""
                val sb = StringBuilder("T$turn 推荐：$best")
                if (scores != null && idx >= 0 && !scores.isNull(idx)) {
                    var second = Double.NEGATIVE_INFINITY; var secondDesc = ""
                    for (i in 0 until scores.length()) {
                        if (i == idx || scores.isNull(i)) continue
                        val s = scores.optDouble(i)
                        if (s > second) { second = s; secondDesc = desc?.optString(i) ?: "" }
                    }
                    if (second != Double.NEGATIVE_INFINITY) {
                        val diff = scores.optDouble(idx) - second
                        sb.append("\n第二：$secondDesc（差 ${"%.0f".format(diff)}）")
                    }
                }
                val expected = extra?.optLong("expected_score", -1L) ?: -1L
                sb.append(when {
                    source == "search" && expected > 0 -> "\n期望终局分 $expected（搜索档）"
                    source == "hand" -> "\n手写档（无搜索分）"
                    else -> ""
                })
                val quit = extra?.optString("quit_status") ?: ""
                if (quit == "warn" || quit == "quit") sb.append(" 运气预警:$quit")
                sb.toString()
            }
            "info" -> "T${o.optInt("turn", -1)} 本帧不决策：${o.optString("reason", o.optString("message", ""))}"
            "error" -> "决策失败：${o.optString("message", json)}"
            else -> json
        }
    }.getOrDefault(json)
}
