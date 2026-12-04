package com.danidipp.sneakygrounditems.commerce

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/**
 * Prices as people read them: `900k`, `1m`, `1.3m` when that short form is exact, otherwise the full number with
 * thousands separators (`1,250,000`, `1,234`).
 */
internal object PriceFormat {
    private val UNITS = listOf(1_000_000_000L to "b", 1_000_000L to "m", 1_000L to "k")

    fun format(price: Int): String = format(price.toLong())

    fun format(price: Long): String {
        val magnitude = Math.abs(price)
        val (unit, suffix) = UNITS.firstOrNull { magnitude >= it.first } ?: return grouped(price)
        val tenth = unit / 10
        if (magnitude % tenth != 0L) return grouped(price)
        val whole = price / unit
        val tenths = (magnitude % unit) / tenth
        return if (tenths == 0L) "$whole$suffix" else "$whole.$tenths$suffix"
    }

    /** The price of one item in a stack, rounded to one decimal place. */
    fun formatEach(totalPrice: Int, quantity: Int): String {
        val each = BigDecimal.valueOf(totalPrice.toLong())
            .divide(BigDecimal.valueOf(quantity.coerceAtLeast(1).toLong()), 1, RoundingMode.HALF_UP)
        if (each.signum() == 0 || each.stripTrailingZeros().scale() <= 0) return format(each.toLong())
        return String.format(Locale.US, "%,.1f", each)
    }

    private fun grouped(price: Long): String = String.format(Locale.US, "%,d", price)
}
