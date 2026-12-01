package com.smhsignalpro.app.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** Number formatting that matches the browser engine's labels (JS toFixed / toPrecision / toLocaleString). */
object Fmt {
    private val US = DecimalFormatSymbols(Locale.US)

    /** JS Number.prototype.toFixed(d) for finite values: rounds half up on the exact value. */
    fun fixed(x: Double, d: Int): String {
        if (x.isNaN()) return "NaN"
        if (x.isInfinite()) return if (x > 0) "Infinity" else "-Infinity"
        if (Math.abs(x) >= 1e21) return jsToString(x)
        val neg = x < 0
        val s = BigDecimal(Math.abs(x)).setScale(d, RoundingMode.HALF_UP).toPlainString()
        return if (neg) "-$s" else s
    }

    /** JS Number#toString for large magnitudes, e.g. 1e+21. */
    private fun jsToString(x: Double): String {
        val bd = BigDecimal(java.lang.Double.toString(Math.abs(x))).stripTrailingZeros()
        val digits = bd.unscaledValue().toString()
        val e = bd.precision() - bd.scale() - 1
        val mant = if (digits.length > 1) digits[0] + "." + digits.substring(1) else digits
        return (if (x < 0) "-" else "") + mant + "e" + (if (e >= 0) "+" else "-") + Math.abs(e)
    }

    /** JS Number.prototype.toPrecision(p) for finite values. */
    fun precision(x: Double, p: Int): String {
        if (!x.isFinite()) return fixed(x, 0)
        if (x == 0.0) return if (p > 1) "0." + "0".repeat(p - 1) else "0"
        val neg = x < 0
        val bd = BigDecimal(Math.abs(x)).round(MathContext(p, RoundingMode.HALF_UP))
        val e = bd.precision() - bd.scale() - 1
        val body = if (e < -6 || e >= p) {
            val digits = bd.unscaledValue().toString().padEnd(p, '0').take(p)
            val mant = if (p > 1) digits[0] + "." + digits.substring(1) else digits
            mant + "e" + (if (e >= 0) "+" else "-") + Math.abs(e)
        } else {
            bd.setScale(p - 1 - e, RoundingMode.HALF_UP).toPlainString()
        }
        return if (neg) "-$body" else body
    }

    fun sgn(x: Double): String = (if (x > 0) "+" else if (x < 0) "−" else "") + fixed(Math.abs(x), 2)

    fun pct(x: Double, d: Int = 2): String = (if (x > 0) "+" else if (x < 0) "−" else "") + fixed(Math.abs(x), d) + "%"

    /** Price: thousands separators from 1000, 3 decimals from 1, otherwise 4 significant digits. */
    fun price(p: Double): String {
        if (!p.isFinite()) return "–"
        return when {
            // Intl.NumberFormat rounds the shortest decimal form of the double, half away from zero.
            p >= 1000 -> DecimalFormat("#,##0.##", US).apply { roundingMode = RoundingMode.HALF_UP }.format(BigDecimal(java.lang.Double.toString(p)))
            p >= 1 -> fixed(p, 3)
            else -> precision(p, 4)
        }
    }

    fun money(u: Double): String = when {
        u >= 1e9 -> "$" + fixed(u / 1e9, 2) + "B"
        u >= 1e6 -> "$" + fixed(u / 1e6, 2) + "M"
        else -> "$" + Rules.jsRound(u / 1e3) + "K"
    }
}
