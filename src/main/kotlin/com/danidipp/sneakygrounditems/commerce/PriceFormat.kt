package com.danidipp.sneakygrounditems.commerce

import com.danidipp.sneakygrounditems.model.StoredPrice
import com.sneakyeconomy.api.money.Money
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/**
 * Prices as people read them: `900k`, `1m`, `1.3m` when that short form is exact, otherwise the full number with
 * thousands separators (`1,250,000`, `1,234`). A price reads in the coin it was set in (`100 Penny`); an amount of money
 * that is no price (what is missing, what is short) is shown in its currency's units: `2 Gold, 3 Silver`.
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

    /** `1.5m Gold, 3 Silver, 1 Penny`: each unit of the currency, largest first, that the amount has. `0 Pennies` for zero. */
    fun money(amount: Money): String {
        val currency = amount.currency()
        if (amount.isZero) return "0 ${currency.base().plural()}"
        var rest = Math.abs(amount.amount())
        val parts = currency.units().mapNotNull { unit ->
            val count = rest / unit.value()
            rest %= unit.value()
            if (count > 0) "${format(count)} ${unit.name(count)}" else null
        }
        return (if (amount.isNegative) "-" else "") + parts.joinToString(", ")
    }

    /** A price as the seller set it: `100 Penny`, `1.5m Gold`. */
    fun coins(unit: String, count: Long): String = "${format(count)} ${unitName(unit)}"

    /** How a price names its coin: `Penny`, `Silver`, `Gold` (and `Diamond`, `Mythril` from before the economy). */
    fun unitName(unit: String): String = unit.replaceFirstChar { it.uppercase() }

    /** What a price is counted in: its coin (`Penny`), or a winnings account's notes (`Princess Dollars`). */
    fun name(price: StoredPrice): String = when (price) {
        is StoredPrice.Coins -> unitName(price.unit)
        is StoredPrice.Winnings -> price.account.currencyName
    }

    /** A price as the seller set it: `100 Penny`, `10k Princess Dollars`. */
    fun price(price: StoredPrice): String = "${format(price.count)} ${name(price)}"

    /** What the payment item of a sale at [price] holds: the sale's own coin and count, and gold for a winnings price. */
    fun payment(price: StoredPrice): String = when (price) {
        is StoredPrice.Coins -> coins(price.unit, price.count)
        is StoredPrice.Winnings -> coins("gold", price.count)
    }

    /** The price of one item in a stack, as a count of the coin the total is in, rounded to one decimal place. */
    fun formatEach(totalCount: Long, quantity: Int): String {
        val each = BigDecimal.valueOf(totalCount)
            .divide(BigDecimal.valueOf(quantity.coerceAtLeast(1).toLong()), 1, RoundingMode.HALF_UP)
        if (each.signum() == 0 || each.stripTrailingZeros().scale() <= 0) return format(each.toLong())
        return String.format(Locale.US, "%,.1f", each)
    }

    private fun grouped(price: Long): String = String.format(Locale.US, "%,d", price)
}
