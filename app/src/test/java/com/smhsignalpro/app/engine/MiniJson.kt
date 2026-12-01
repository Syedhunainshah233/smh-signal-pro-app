package com.smhsignalpro.app.engine

/**
 * Minimal JSON reader for the mirror fixtures. Numbers keep their exact text so
 * they convert to the same double the JavaScript engine wrote.
 */
class J(val v: Any?) {
    val isNull: Boolean get() = v == null
    fun obj(): Map<String, J> = (v as Map<*, *>).entries.associate { (k, x) -> k as String to J(x) }
    fun arr(): List<J> = (v as List<*>).map { J(it) }
    operator fun get(k: String): J = J((v as Map<*, *>)[k])
    operator fun get(i: Int): J = J((v as List<*>)[i])
    fun has(k: String): Boolean = (v as Map<*, *>).containsKey(k)
    val size: Int get() = when (v) { is Map<*, *> -> v.size; is List<*> -> v.size; else -> 0 }
    val keys: List<String> get() = (v as Map<*, *>).keys.map { it as String }
    fun str(): String = when (v) { is Num -> v.raw; else -> v.toString() }
    fun bool(): Boolean = v as Boolean
    fun dbl(): Double = when (v) {
        is Num -> v.raw.toDouble()
        "Infinity" -> Double.POSITIVE_INFINITY
        "-Infinity" -> Double.NEGATIVE_INFINITY
        "NaN" -> Double.NaN
        is String -> v.toDouble()
        else -> error("not a number: $v")
    }
    fun dblOrNull(): Double? = if (v == null) null else dbl()
    fun int(): Int = dbl().toInt()
    fun lng(): Long = (v as Num).raw.toBigDecimal().toLong()
    override fun toString(): String = str()

    class Num(val raw: String)

    companion object {
        fun parse(s: String): J = J(Parser(s).run { val x = value(); ws(); x })
    }

    private class Parser(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            ws()
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> { i += 4; true }
                'f' -> { i += 5; false }
                'n' -> { i += 4; null }
                else -> if (c == '-' || c.isDigit()) num() else error("bad json at $i: $c")
            }
        }
        fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++; ws()
            if (s[i] == '}') { i++; return m }
            while (true) {
                ws(); val k = str(); ws(); i++ // ':'
                m[k] = value(); ws()
                if (s[i] == ',') { i++; continue }
                i++; return m
            }
        }
        fun arr(): List<Any?> {
            val a = ArrayList<Any?>()
            i++; ws()
            if (s[i] == ']') { i++; return a }
            while (true) {
                a.add(value()); ws()
                if (s[i] == ',') { i++; continue }
                i++; return a
            }
        }
        fun str(): String {
            val b = StringBuilder()
            i++
            while (true) {
                val c = s[i++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> {
                        when (val e = s[i++]) {
                            'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r'); 'b' -> b.append('\b'); 'f' -> b.append('\u000C')
                            'u' -> { b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                            else -> b.append(e)
                        }
                    }
                    else -> b.append(c)
                }
            }
        }
        fun num(): Num {
            val st = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            return Num(s.substring(st, i))
        }
    }
}
