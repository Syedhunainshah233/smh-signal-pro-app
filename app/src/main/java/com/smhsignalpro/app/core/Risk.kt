package com.smhsignalpro.app.core

/**
 * Simple risk flags from exchange data. They cannot prove a coin is safe or detect a
 * rug pull (that needs on-chain data such as holder concentration and locked
 * liquidity), but they catch the cases where signals are least reliable:
 * a new listing (little history), thin trading, or a big pump/dump in 24 h.
 * Any flag blocks signals for that coin; the card shows a warning.
 */
object Risk {
    const val MIN_VOLUME_USD = 2_000_000.0
    const val MAX_MOVE_PCT = 25.0

    enum class Flag(val label: String, val why: String) {
        NEW("New coin", "new listing, too little history"),
        THIN("Low volume", "low trading volume"),
        PUMP("Pumped", "big 24h pump"),
        DUMP("Dumped", "big 24h dump"),
    }

    /** [listedShort]: Binance returned less history than requested, so the coin was listed recently. */
    fun flags(listedShort: Boolean, quoteVolume: Double?, changePct: Double?): List<Flag> {
        val out = ArrayList<Flag>(2)
        if (listedShort) out.add(Flag.NEW)
        if (quoteVolume != null && quoteVolume < MIN_VOLUME_USD) out.add(Flag.THIN)
        if (changePct != null && changePct >= MAX_MOVE_PCT) out.add(Flag.PUMP)
        if (changePct != null && changePct <= -MAX_MOVE_PCT) out.add(Flag.DUMP)
        return out
    }
}
