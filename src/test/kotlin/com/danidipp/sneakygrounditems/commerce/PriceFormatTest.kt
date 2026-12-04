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

    @Test fun eachPriceRoundsToOneDecimalAndGroupsThousands() {
        assertEquals("3.3", PriceFormat.formatEach(10, 3))
        assertEquals("500k", PriceFormat.formatEach(1_000_000, 2))
        assertEquals("1,234.5", PriceFormat.formatEach(2_469, 2))
        assertEquals("0.3", PriceFormat.formatEach(1, 3))
    }
}
