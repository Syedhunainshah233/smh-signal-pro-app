package com.smhsignalpro.app.data

import com.smhsignalpro.app.engine.Plan
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class StoreTest {
    @Test
    fun settingsRoundTrip() {
        val s = Settings(iv = "1h", topN = 80, minAcc = 75, plan = Plan.TREND_RIDER, autoScan = false, alerts = true, liveStreams = false, capital = 2500.5, riskPct = 2.0, autoPaper = true, mode = com.smhsignalpro.app.engine.SignalMode.CLASSIC, sound = false)
        assertEquals(s, Settings.fromJson(s.toJson()))
    }

    @Test
    fun drawingsPerCoin() {
        val st = Store(MemoryKeyValue())
        assertEquals("[]", st.loadDrawings("BTCUSDT"))
        st.saveDrawings("BTCUSDT", "[{\"type\":\"hline\"}]")
        assertEquals("[{\"type\":\"hline\"}]", st.loadDrawings("BTCUSDT"))
        assertEquals("[]", st.loadDrawings("ETHUSDT"))
        st.saveDrawings("BTCUSDT", "[]")
        assertEquals("[]", st.loadDrawings("BTCUSDT"))
    }

    @Test
    fun badSettingsFallBackToDefaults() {
        assertEquals(Settings(), Settings.fromJson(null))
        assertEquals(Settings(), Settings.fromJson(""))
        assertEquals(Settings(), Settings.fromJson("not json"))
        val odd = Settings.fromJson("""{"iv":"3m","topN":7,"minAcc":61,"plan":"zzz"}""")
        assertEquals(Settings(), odd)
    }

    @Test
    fun histRoundTripAndStatus() {
        val h = Hist(1L, "BTCUSDT", "UP", 72, 64, 100.0, 104.0, 97.0, 99L, "15m", "bal", "EXP WIN", 101.0, 98L)
        assertEquals(h, Hist.fromJson(JSONObject(h.toJson().toString())))
        assertEquals(true, h.isWin)
        assertEquals(false, h.isOpen)
        assertEquals(false, h.copy(status = "LOSS").isWin)
        assertEquals(true, h.copy(status = "OPEN", exitP = null, exitT = null).isOpen)
    }
}
