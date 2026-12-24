package com.xf8410.matsuri
import org.junit.Assert.*
import org.junit.Test
/** 自动拉起纯逻辑单测：status 解析与状态行渲染（网络真机验）。 */
class AutoStartTest {
    @Test fun parseActiveWithWrittenTotal() {
        val s = SoClient.parseStatus("""{"active":true,"written":42,"last_error":null}""")!!
        assertTrue(s.active); assertEquals(42L, s.written); assertEquals("", s.lastError)
    }
    @Test fun parseWrittenPrimaryPlusDownload() {
        val s = SoClient.parseStatus(
            """{"active":true,"written_primary":10,"written_download":5}""")!!
        assertEquals(15L, s.written)
    }
    @Test fun parseInactiveKeepsLastError() {
        val s = SoClient.parseStatus(
            """{"active":false,"written":0,"last_error":"builder not registered"}""")!!
        assertFalse(s.active); assertEquals("builder not registered", s.lastError)
    }
    @Test fun parseMalformedReturnsNull() {
        assertNull(SoClient.parseStatus("not json"))
        assertNull(SoClient.parseStatus(""))
    }
    @Test fun statusLinesExplicit() {
        val active = SoClient.statusLine(SoClient.Probe.Active(7))
        assertTrue(active.contains("active")); assertTrue(active.contains("written=7"))
        val waiting = SoClient.statusLine(SoClient.Probe.Waiting("连接被拒"))
        assertTrue(waiting.contains("等待游戏/so")); assertTrue(waiting.contains("连接被拒"))
    }
    @Test fun closeNeverTurnsFrameSwitchOff() {
        // 关闭路径哨兵：SoClient 不得有任何关帧开关的端点常量，
        // 关闭文案必须明示帧开关保持开启、帧继续保存。
        val fields = SoClient::class.java.declaredFields.map { it.name }
        assertTrue(fields.none { it.contains("OFF") })
        assertTrue(SoClient.CLOSE_KEEPS_FRAME_ON.contains("不关 so 帧开关"))
        assertTrue(SoClient.CLOSE_KEEPS_FRAME_ON.contains("帧继续保存"))
    }
    @Test fun endpointsAndGamePackage() {
        assertEquals("jp.co.cygames.umamusume", SoClient.GAME_PACKAGE)
        assertEquals("http://127.0.0.1:18765/matsuri-on", SoClient.URL_ON)
        assertEquals("http://127.0.0.1:18765/matsuri/status", SoClient.URL_STATUS)
    }
}
