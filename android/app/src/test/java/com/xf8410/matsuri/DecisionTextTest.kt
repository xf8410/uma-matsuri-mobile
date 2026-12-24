package com.xf8410.matsuri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
/** 普通悬浮窗显示：剥估值尾数、训练五钮位置、运气三笔账渲染/缺失/null/手写档。 */
class DecisionTextTest {
    @Test fun stripScoreTail() {
        assertEquals("流镝稽古", DecisionText.actionName("流镝稽古 572.2"))
        assertEquals("休息", DecisionText.actionName("休息"))
    }
    @Test fun trainingPositions() {
        assertEquals("点训练页从左第1个按钮（速）", DecisionText.positionHint("速度训练 100"))
        assertEquals("点训练页从左第5个按钮（智）", DecisionText.positionHint("智力训练"))
        assertEquals("点训练页从左第2个按钮（耐）", DecisionText.positionHint("耐力训练"))
        assertEquals("点训练页从左第3个按钮（力）", DecisionText.positionHint("力量训练"))
        assertEquals("点「休息」按钮", DecisionText.positionHint("休息"))
        assertEquals("点同名稽古/排练按钮", DecisionText.positionHint("流镝稽古 572.2"))
        assertEquals("在游戏里点同名按钮", DecisionText.positionHint("未知动作"))
    }
    @Test fun defaultTierIsSearch512() {
        assertEquals(512, Engine.DEFAULT_SEARCH_N)
        assertEquals(512, Engine.searchN)
    }
    @Test fun renderLuckFull() {
        val json = """{"type":"decision","turn":40,"action_index":0,
            "candidate_descriptions":["智力训练","休息"],
            "candidate_scores":[100.0,-50.0],
            "scenario_extra":{"score_source":"search","expected_score":85629,
            "pure_luck_total":320,"pure_luck_delta":80,"skill_gain_total":520,
            "regret_total":120,"luck_z":0.5,"p90_prob":0.123,"quit_status":"warn"}}"""
        val out = DecisionText.render(json)
        assertFalse(out.contains("★"))
        assertTrue(out.contains("推荐：智力训练（T40）"))
        assertTrue(out.contains("第二：休息（差 150，不用点）"))
        assertTrue(out.contains("期望终局分 85629｜运气 +320（本步 +80）｜操作 +520｜偏离 -120｜冲高分概率 12.3%｜预警 warn"))
    }
    @Test fun renderLuckNullDelta() {
        val json = """{"type":"decision","turn":2,"action_index":0,
            "candidate_descriptions":["速度训练"],"candidate_scores":[10.0],
            "scenario_extra":{"score_source":"search","expected_score":84000,
            "pure_luck_total":0,"pure_luck_delta":null,"skill_gain_total":0,
            "regret_total":0,"p90_prob":0.1,"quit_status":"ok"}}"""
        val out = DecisionText.render(json)
        assertTrue(out.contains("运气 0（本步暂无）｜操作 0｜偏离 0｜冲高分概率 10.0%"))
        assertFalse(out.contains("预警"))
    }
    @Test fun renderLuckMissing() {
        val json = """{"type":"decision","turn":40,"action_index":0,
            "candidate_descriptions":["休息"],"candidate_scores":[1.0],
            "scenario_extra":{"score_source":"search","expected_score":85000}}"""
        val out = DecisionText.render(json)
        assertTrue(out.contains("期望终局分 85000｜运气分暂无（首帧/未推进）"))
    }
    @Test fun renderHandTierNoLuck() {
        val json = """{"type":"decision","turn":40,"action_index":0,
            "candidate_descriptions":["休息"],"candidate_scores":[1.0],
            "scenario_extra":{"score_source":"hand"}}"""
        val out = DecisionText.render(json)
        assertTrue(out.contains("手写档：无搜索分、无运气分（切搜索档才有）"))
        assertFalse(out.contains("期望终局分"))
    }
}
