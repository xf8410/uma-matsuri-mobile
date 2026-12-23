package com.xf8410.matsuri
import org.junit.Assert.assertEquals
import org.junit.Test
/** 照着点显示：剥估值尾数、训练五钮位置对应、认不出不猜。 */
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
}
