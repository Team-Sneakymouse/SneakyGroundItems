package com.danidipp.sneakygrounditems.commerce

import kotlin.test.Test
import kotlin.test.assertEquals

class PriceFormatTest {
    @Test fun roundAmountsUseShortSuffixes() {
        assertEquals("1m", PriceFormat.format(1_000_000))
        assertEquals("1.3m", PriceFormat.format(1_300_000))
        assertEquals("900k", PriceFormat.format(900_000))
        assertEquals("1.5k", PriceFormat.format(1_500))
        assertEquals("25k", PriceFormat.format(25_000))
        assertEquals("1b", PriceFormat.format(1_000_000_000L))
    }

    @Test fun amountsWithoutAnExactShortFormUseThousandsSeparators() {
        assertEquals("1,250,000", PriceFormat.format(1_250_000))
        assertEquals("1,234", PriceFormat.format(1_234))
        assertEquals("999,999,999", PriceFormat.format(999_999_999))
    }

    @Test fun smallAmountsStayPlain() {
        assertEquals("0", PriceFormat.format(0))
        assertEquals("999", PriceFormat.format(999))
    }

    private val coin = FakeEconomy.COIN

    @Test fun moneyShowsEachUnitItHasLargestFirst() {
        assertEquals("1 Gold, 3 Silver, 1 Penny", PriceFormat.money(coin.amount(2_651)))
        assertEquals("10m Gold", PriceFormat.money(coin.amount(25_000_000_000)))
        assertEquals("2 Pennies", PriceFormat.money(coin.amount(2)))
        assertEquals("0 Pennies", PriceFormat.money(coin.zero()))
    }

    @Test fun eachPriceUsesTheLargestUnitItReachesAndRoundsToOneDecimal() {
        assertEquals("3.3 Gold", PriceFormat.each(coin.of(10, "gold"), 3))
        assertEquals("500k Gold", PriceFormat.each(coin.of(1_000_000, "gold"), 2))
        assertEquals("1,234.5 Gold", PriceFormat.each(coin.of(2_469, "gold"), 2))
        assertEquals("1 Silver", PriceFormat.each(coin.amount(100), 2))
        assertEquals("37.5 Pennies", PriceFormat.each(coin.amount(75), 2))
        assertEquals("0.3 Pennies", PriceFormat.each(coin.amount(1), 3))
    }
}
