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
/** 引擎初始化状态：档位 search_n（用户 2026-12-24 定版默认 8192，
 *  与电脑版同档；可降档 4096/2048/1024/512/0 手写）。换档 = 重新 init。
 *  8192 每回合耗时/发热待真机实测，状态行明示实际耗时，不擅自降档。 */
object Engine {
    const val DEFAULT_SEARCH_N: Int = 8192
    /** 搜索线程：用户定 8 核运行，上限按设备核心数（Rust 侧同口径）。 */
    const val TARGET_THREADS: Int = 8
    fun actualThreads(): Int =
        minOf(TARGET_THREADS, Runtime.getRuntime().availableProcessors()).coerceAtLeast(1)
    @Volatile var searchN: Int = DEFAULT_SEARCH_N
    @Volatile var lastElapsedMs: Long = -1
    fun tierLabel(n: Int): String = when (n) {
        0 -> "手写档(0)"
        512 -> "搜索档512（快速）"
        1024 -> "搜索档1024（均衡）"
        2048 -> "搜索档2048（全力）"
        4096 -> "搜索档4096（高）"
        8192 -> "搜索档8192（电脑版同档，默认）"
        else -> "搜索档$n"
    }
    /** 状态行：档位 + 线程 + 上回合耗时，明示不藏。 */
    fun perfLine(): String {
        val t = if (lastElapsedMs >= 0) "本回合 ${"%.1f".format(lastElapsedMs / 1000.0)}s" else "本回合耗时暂无"
        return "${tierLabel(searchN)} · ${actualThreads()}核 · $t"
    }
    @Volatile var ready: Boolean = false
    @Volatile var status: String = "决策库未初始化"
    @Synchronized fun init(ctx: Context, n: Int): String {
        searchN = n
        if (!NativeBridge.loaded) { ready = false; status = "决策库未装（.so 缺失）"; return status }
        val dir = runCatching { EngineData.ensure(ctx) }
            .getOrElse { ready = false; status = "data 解压失败: ${it.message}"; return status }
        ready = NativeBridge.nativeInit(dir.absolutePath, n)
        status = if (ready) "真引擎就绪（当前档：${tierLabel(n)}），等待新帧"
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
/** 候选帧文件名：含 frame 或 turn 的 .json，或 latest.json；隐藏/半截文件排除。 */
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
/** 决策 JSON -> 普通悬浮窗人话：首选 / 点哪个位置 / 第二候选分差 /
 *  期望终局分 + 运气三笔账。只显示推荐、用户自己在游戏里点，不自动化。
 *  口径：turn 0 基；期望终局分八万级，运气/操作/偏离为官方评分口径，
 *  不与属性分混报；字段缺失/null 明示暂无，绝不拿 0 冒充；
 *  手写档无搜索分、无运气分明示。 */
object DecisionText {
    /** 候选描述尾部的估值数字（如「流镝稽古 572.2」）不是按钮名，剥掉。 */
    fun actionName(desc: String): String =
        desc.trim().replace(Regex("""\s+-?\d+(\.\d+)?$"""), "").ifBlank { desc.trim() }
    /** 游戏内位置对应：只对名字明确的动作给位置，认不出的不猜、
     *  让用户按同名按钮点。训练五钮左->右 速/耐/力/根/智（指令
     *  101速/105耐/102力/103根/106智，位置按属性不按 ID 序）。 */
    fun positionHint(desc: String): String {
        val d = actionName(desc)
        // 先全称后简称：「智力训练」含子串「力训练」，简称先查会误判第3个。
        val full = listOf(
            "速度" to ("速" to 1), "耐力" to ("耐" to 2), "力量" to ("力" to 3),
            "根性" to ("根" to 4), "智力" to ("智" to 5))
        for ((name, ap) in full)
            if (d.contains("${name}训练"))
                return "点训练页从左第${ap.second}个按钮（${ap.first}）"
        val axes = listOf("速" to 1, "耐" to 2, "力" to 3, "根" to 4, "智" to 5)
        for ((axis, pos) in axes)
            if (d.contains("${axis}训练"))
                return "点训练页从左第${pos}个按钮（${axis}）"
        return when {
            d.contains("休息") -> "点「休息」按钮"
            d.contains("外出") || d.contains("出门") -> "点「外出」按钮"
            d.contains("比赛") || d.contains("出赛") -> "点「比赛」按钮"
            d.contains("稽古") || d.contains("排练") -> "点同名稽古/排练按钮"
            d.contains("教诲") -> "按上面写的名字放教诲槽"
            else -> "在游戏里点同名按钮"
        }
    }
    private fun signed(v: Long): String = if (v > 0) "+$v" else "$v"
    private fun longField(extra: JSONObject?, name: String): Long? =
        if (extra != null && extra.has(name) && !extra.isNull(name)) extra.optLong(name) else null
    private fun doubleField(extra: JSONObject?, name: String): Double? =
        if (extra != null && extra.has(name) && !extra.isNull(name)) extra.optDouble(name) else null

    /** 期望 + 运气行：字段来自引擎 scenario_extra（LuckTracker 快照），
     *  本层只渲染不计算；缺失/null 明示暂无。 */
    fun luckLines(extra: JSONObject?, source: String): String {
        if (source == "hand") return "\n手写档：无搜索分、无运气分（切搜索档才有）"
        if (source != "search") return "\n运气分暂无（来源未知）"
        val sb = StringBuilder()
        val expected = longField(extra, "expected_score")
        sb.append(if (expected != null) "\n期望终局分 $expected" else "\n期望终局分暂无")
        val luckTotal = longField(extra, "pure_luck_total")
        if (luckTotal == null) {
            sb.append("｜运气分暂无（首帧/未推进）")
        } else {
            val delta = longField(extra, "pure_luck_delta")
            sb.append("｜运气 ${signed(luckTotal)}")
            sb.append(if (delta != null) "（本步 ${signed(delta)}）" else "（本步暂无）")
            val skill = longField(extra, "skill_gain_total")
            sb.append(if (skill != null) "｜操作 ${signed(skill)}" else "｜操作暂无")
            val regret = longField(extra, "regret_total")
            sb.append(when {
                regret == null -> "｜偏离暂无"
                regret == 0L -> "｜偏离 0"
                else -> "｜偏离 -${kotlin.math.abs(regret)}"
            })
        }
        val p90 = doubleField(extra, "p90_prob")
        if (p90 != null) sb.append("｜冲高分概率 ${"%.1f".format(p90 * 100)}%")
        val quit = extra?.optString("quit_status") ?: ""
        if (quit == "warn" || quit == "quit") sb.append("｜预警 $quit")
        return sb.toString()
    }

    /** 五个选择：电脑版 online 输出 candidate_descriptions/scores 同表
     *  （output.rs 候选打分表供小黑板显示），按分降序取前五，
     *  首选即 action_index 高亮标「首选」，其余标与首选分差；
     *  候选不足五显示实际数，无候选明示暂无，不编。 */
    fun topFive(o: JSONObject): String {
        val desc = o.optJSONArray("candidate_descriptions")
        val scores = o.optJSONArray("candidate_scores")
        val idx = o.optInt("action_index", -1)
        if (desc == null || scores == null || desc.length() == 0)
            return "五个选择暂无（本帧无候选表）"
        val rows = (0 until minOf(desc.length(), scores.length()))
            .filter { !scores.isNull(it) }
            .map { it to scores.optDouble(it) }
            .sortedByDescending { it.second }
            .take(5)
        if (rows.isEmpty()) return "五个选择暂无（候选无分数）"
        val bestScore = rows.first().second
        val sb = StringBuilder("五个选择（电脑版同口径）：")
        rows.forEachIndexed { rank, (i, s) ->
            val name = actionName(desc.optString(i))
            val tag = if (i == idx) "【首选】" else "差 ${"%.0f".format(bestScore - s)}"
            sb.append("\n${rank + 1}. $name $tag · ${positionHint(name)}")
        }
        if (rows.size < 5) sb.append("\n（本帧只有 ${rows.size} 个候选）")
        return sb.toString()
    }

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
                val sb = StringBuilder("推荐：${actionName(best)}（T$turn）\n${positionHint(best)}")
                if (scores != null && idx >= 0 && !scores.isNull(idx)) {
                    var second = Double.NEGATIVE_INFINITY; var secondDesc = ""
                    for (i in 0 until scores.length()) {
                        if (i == idx || scores.isNull(i)) continue
                        val s = scores.optDouble(i)
                        if (s > second) { second = s; secondDesc = desc?.optString(i) ?: "" }
                    }
                    if (second != Double.NEGATIVE_INFINITY) {
                        val diff = scores.optDouble(idx) - second
                        sb.append("\n第二：${actionName(secondDesc)}（差 ${"%.0f".format(diff)}，不用点）")
                    }
                }
                sb.append(luckLines(extra, source))
                sb.append("\n").append(topFive(o))
                sb.toString()
            }
            "info" -> "T${o.optInt("turn", -1)} 本帧不决策：${o.optString("reason", o.optString("message", ""))}"
            "error" -> "决策失败：${o.optString("message", json)}"
            else -> json
        }
    }.getOrDefault(json)
}

/** 面板数据（电脑版小黑板式）：只读帧 baseGame/festa 展示，不参与决策
 *  （training 预览 G13 只验算不进决策，本层仅显示游戏预览值，
 *  lower+upper 为表示值、≥1200 已折半，标注口径）。
 *  帧里没有的（因子/履历/道具）明示暂无，不编假数。 */
object PanelData {
    val AXES = listOf("速", "耐", "力", "根", "智")
    val AXIS_NAMES = listOf("速度", "耐力", "力量", "根性", "智力")
    /** 训练指令 ID 非顺序：101速/105耐/102力/103根/106智。 */
    val TRAIN_IDS = listOf("101", "105", "102", "103", "106")
    val MOTIVATION = listOf("暂无", "绝不调", "不调", "普通", "好调", "绝好调")

    data class Column(
        val axis: Int, val gain: Int, val skillPt: Int, val vital: Int,
        val failureRate: Int, val heads: Int, val detail: String,
    )

    fun header(frameJson: String?): String {
        if (frameJson.isNullOrBlank()) return "等待新帧…"
        return runCatching {
            val b = JSONObject(frameJson).optJSONObject("baseGame")
                ?: return "帧缺 baseGame，面板暂无"
            val turn = b.optInt("turn", -1)
            val five = b.optJSONArray("fiveStatus")
            val fiveText = if (five != null && five.length() >= 5)
                AXES.indices.joinToString(" ") { "${AXES[it]}${five.optInt(it)}" } else "五维暂无"
            val mot = b.optInt("motivation", 0)
            "T$turn 回合 · 体力 ${b.optInt("vital", -1)}/${b.optInt("maxVital", -1)}" +
                " · 干劲 ${MOTIVATION.getOrElse(mot) { "暂无" }}" +
                " · 技能点 ${b.optInt("skillPt", -1)}\n$fiveText"
        }.getOrDefault("帧解析失败，面板暂无")
    }

    /** 五列训练：主涨幅/技能点/体力/失败率/人头数；缺预览明示暂无。 */
    fun columns(frameJson: String?): List<Column> {
        val empty = AXES.indices.map {
            Column(it, 0, 0, 0, -1, -1, "${AXIS_NAMES[it]}训练：预览暂无")
        }
        if (frameJson.isNullOrBlank()) return empty
        return runCatching {
            val b = JSONObject(frameJson).optJSONObject("baseGame") ?: return empty
            val training = b.optJSONObject("training")
            val dist = b.optJSONArray("personDistribution")
            AXES.indices.map { axis ->
                val t = training?.optJSONObject(TRAIN_IDS[axis])
                val heads = dist?.optJSONArray(axis)?.let { row ->
                    (0 until row.length()).count { row.optInt(it, -1) != -1 }
                } ?: -1
                if (t == null) {
                    Column(axis, 0, 0, 0, -1, heads,
                        "${AXIS_NAMES[axis]}训练：预览暂无（合宿/事件帧）· 人头 ${if (heads >= 0) heads else "暂无"}")
                } else {
                    val lower = t.optJSONArray("lower"); val upper = t.optJSONArray("upper")
                    fun sum(i: Int) = (lower?.optInt(i, 0) ?: 0) + (upper?.optInt(i, 0) ?: 0)
                    val gains = (0..4).map { sum(it) }
                    val detail = "${AXIS_NAMES[axis]}训练（左起第${axis + 1}个）\n" +
                        AXES.indices.joinToString(" ") { "${AXES[it]}+${gains[it]}" } +
                        "\n技能点 +${sum(5)} · 体力 ${sum(6)} · 失败率 ${t.optInt("failureRate", -1)}%" +
                        " · 人头 ${if (heads >= 0) heads else "暂无"}" +
                        "\n（预览表示值，≥1200 已折半）"
                    Column(axis, gains[axis], sum(5), sum(6),
                        t.optInt("failureRate", -1), heads, detail)
                }
            }
        }.getOrDefault(empty)
    }
}
