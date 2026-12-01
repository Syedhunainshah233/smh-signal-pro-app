package com.smhsignalpro.app.data

import com.smhsignalpro.app.engine.J
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Parse.cpi must return exactly what fetch_cpi() in the original server.py returned (tools/mirror/cpi_gen.py). */
class CpiMirrorTest {
    private val cases = J.parse(javaClass.getResource("/cpi_mirror.json")!!.readText()).arr()

    private fun eq(label: String, expected: J, actual: Double?) {
        if (expected.isNull) assertNull(label, actual) else assertEquals(label, expected.dbl(), actual!!, 0.0)
    }

    @Test
    fun matchesServerPy() {
        assertTrue(cases.size >= 40)
        var ok = 0
        var errors = 0
        cases.forEachIndexed { i, c ->
            val body = c["body"].str()
            if (c.has("error")) {
                try { Parse.cpi(body); fail("case $i should fail like server.py") } catch (_: IllegalStateException) { errors++ }
                return@forEachIndexed
            }
            val e = c["expected"]
            val got = Parse.cpi(body)
            val l = e["latest"]
            assertEquals("case $i date", l["date"].str(), got.date)
            eq("case $i index", l["index"], got.index)
            eq("case $i yoy", l["yoy"], got.yoy)
            eq("case $i mom", l["mom"], got.mom)
            eq("case $i prev", e["prev_yoy"], got.prevYoy)
            val h = e["history"].arr()
            assertEquals("case $i history size", h.size, got.history.size)
            h.forEachIndexed { k, p ->
                assertEquals("case $i hist $k date", p["date"].str(), got.history[k].date)
                eq("case $i hist $k yoy", p["yoy"], got.history[k].yoy)
            }
            ok++
        }
        assertTrue("needs success and error cases", ok > 30 && errors >= 3)
        println("CPI MIRROR OK $ok cases identical, $errors error cases identical")
    }

    @Test
    fun pythonRounding() {
        assertEquals(2.67, Parse.round(2.675, 2), 0.0) // 2.675 is 2.67499999… in binary, like Python
        assertEquals(0.12, Parse.round(0.125, 2), 0.0) // exact half rounds to even
        assertEquals(-1.0, Parse.round(-0.9999, 3), 0.0)
    }
}
