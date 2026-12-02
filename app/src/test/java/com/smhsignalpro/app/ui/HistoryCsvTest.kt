package com.smhsignalpro.app.ui

import com.smhsignalpro.app.data.Hist
import com.smhsignalpro.app.ui.screens.HistoryCsv
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.TimeZone

class HistoryCsvTest {
    @Test
    fun csv() {
        val tz = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val csv = HistoryCsv.build(listOf(Hist(0L, "ETHUSDT", "DOWN", 66, 50, 2000.0, 1900.0, 2050.0, 1L, "1h", "bal")))
            assertEquals(
                "time,coin,timeframe,call,accuracy,conviction,entry,target,stop,status,exit\n" +
                    "1970-01-01 00:00,ETHUSDT,1h,BEARISH,66,50,2000.0,1900.0,2050.0,OPEN,\n",
                csv,
            )
        } finally {
            TimeZone.setDefault(tz)
        }
    }
}
