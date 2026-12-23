package com.xf8410.matsuri
import android.content.Context
import java.io.File
import java.security.MessageDigest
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
/** 双目录文件桥（与赛道存储目录统一）：
 *  优先 `Android/media/jp.co.cygames.umamusume/hachimi/matsuri/`
 *  （游戏进程可写区），其次 `Download/uma_so/matsuri/`。
 *  生产者原子改名写 `frame-t{turn}-{seq}.json`；App 只读最新一帧。
 *  优先口径：最新 mtime 为准，1.5s 窗口内视为同一批、hachimi 先行，
 *  避免优先目录里的旧帧挡住 Download 的新帧。同内容 SHA-256 去重
 *  （双目录镜像/重写不重复喂引擎，会话不双推进）；半截/坏 JSON 不标记
 *  已见、下一轮重试，且不让坏文件挡住次新好帧；最新帧已处理时不回退
 *  处理更旧帧。target 34 分区存储下直读两目录需全部文件访问权限。 */
data class FrameMeta(
    val path: String, val name: String, val lastModified: Long,
    val length: Long, val priority: Int, val sourceLabel: String,
)
data class Frame(val json: String, val sourceLabel: String, val fileName: String)
/** 候选帧文件名：frame*/ *turn* / latest.json；隐藏文件与 .tmp 半截文件排除。 */
object FrameNames {
    fun isCandidate(name: String): Boolean {
        val n = name.lowercase()
        if (n.startsWith(".") || !n.endsWith(".json")) return false
        return n.contains("frame") || n.contains("turn") || n == "latest.json"
    }
}
/** 纯逻辑排序（CI 单测覆盖）：窗口内优先目录先行，窗口外最新者先行。 */
object FramePick {
    const val PRIORITY_WINDOW_MS = 1500L
    fun order(metas: List<FrameMeta>): List<FrameMeta> {
        if (metas.isEmpty()) return emptyList()
        val newest = metas.maxOf { it.lastModified }
        val front = metas.filter { it.lastModified >= newest - PRIORITY_WINDOW_MS }
            .sortedWith(compareBy<FrameMeta> { it.priority }
                .thenByDescending { it.lastModified }.thenBy { it.name })
        val rest = metas.filter { it.lastModified < newest - PRIORITY_WINDOW_MS }
            .sortedWith(compareByDescending<FrameMeta> { it.lastModified }
                .thenBy { it.priority }.thenBy { it.name })
        return front + rest
    }
}
/** 已处理内容摘要集（有界，防双目录镜像与 A/B 目录来回翻转重复喂帧）。 */
class SeenDigests(private val cap: Int = 128) {
    private val seen = LinkedHashSet<String>()
    @Synchronized fun offer(digest: String): Boolean {
        if (!seen.add(digest)) return false
        while (seen.size > cap) seen.remove(seen.first())
        return true
    }
    @Synchronized fun mark(digest: String) { offer(digest) }
}
object FrameStore {
    // 优先序：hachimi（赛道存储统一目录）= 0，Download = 1。
    private val dirs = listOf(
        Triple(File("/sdcard/Android/media/jp.co.cygames.umamusume/hachimi/matsuri"), 0, "hachimi/matsuri"),
        Triple(File("/sdcard/Download/uma_so/matsuri"), 1, "Download/uma_so/matsuri"),
    )
    val dirLabels: String = dirs.joinToString(" + ") { it.third }
    private val seen = SeenDigests()
    private fun scan(): List<FrameMeta> = dirs.flatMap { (dir, pri, label) ->
        runCatching {
            dir.listFiles { x -> x.isFile && FrameNames.isCandidate(x.name) }
                ?.map { FrameMeta(it.absolutePath, it.name, it.lastModified(), it.length(), pri, label) }
                ?: emptyList()
        }.getOrDefault(emptyList())
    }
    private fun readStable(meta: FrameMeta): String? {
        val f = File(meta.path)
        val text = runCatching { f.readText() }.getOrNull() ?: return null
        // 读期间文件被改写（非原子写）则本轮放弃，下一轮重读，不喂半截帧。
        if (f.length() != meta.length || f.lastModified() != meta.lastModified) return null
        if (runCatching { JSONObject(text) }.isFailure) return null
        return text
    }
    private fun digest(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    /** 最新未处理帧；无新帧返回 null。坏/半截文件跳过看次新，重复内容不回退旧帧。 */
    @Synchronized fun latest(): Frame? {
        for (meta in FramePick.order(scan())) {
            val text = readStable(meta) ?: continue
            if (!seen.offer(digest(text))) return null
            return Frame(text, meta.sourceLabel, meta.name)
        }
        return null
    }
    /** 重置会话后把当前最新帧标为已见基线，只等更新的帧，不把旧帧喂进新会话。 */
    @Synchronized fun markLatestSeen() {
        for (meta in FramePick.order(scan())) {
            val text = readStable(meta) ?: continue
            seen.mark(digest(text)); return
        }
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
