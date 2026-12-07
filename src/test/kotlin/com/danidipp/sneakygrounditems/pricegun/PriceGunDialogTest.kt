package com.danidipp.sneakygrounditems.pricegun

import com.danidipp.sneakygrounditems.config.Constants
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PriceGunDialogTest {
    @Test
    fun `parses plain and separated numbers`() {
        assertEquals(250, PriceGunDialog.parsePrice("250"))
        assertEquals(1_250_000, PriceGunDialog.parsePrice(" 1,250,000 "))
        assertEquals(1_250_000, PriceGunDialog.parsePrice("1.250.000"))
        assertEquals(1500, PriceGunDialog.parsePrice("1 500"))
        assertEquals(1500, PriceGunDialog.parsePrice("1'500"))
        assertEquals(1500, PriceGunDialog.parsePrice("1_500"))
        assertEquals(1500, PriceGunDialog.parsePrice("1.500"))
        assertEquals(0, PriceGunDialog.parsePrice("000"))
    }

    @Test
    fun `parses short suffixes and words in any case`() {
        assertEquals(1_200, PriceGunDialog.parsePrice("1.2k"))
        assertEquals(1_200, PriceGunDialog.parsePrice("1,2K"))
        assertEquals(900_000, PriceGunDialog.parsePrice("900k"))
        assertEquals(1_300_000, PriceGunDialog.parsePrice("1.3m"))
        assertEquals(1_300_000, PriceGunDialog.parsePrice("1.3 mil"))
        assertEquals(2_000_000, PriceGunDialog.parsePrice("2 Million"))
        assertEquals(5_000, PriceGunDialog.parsePrice("5 thousand"))
        assertEquals(1_250_000, PriceGunDialog.parsePrice("1.25m"))
        assertEquals(1_250_000, PriceGunDialog.parsePrice("1.250m"))
        assertEquals(1_000_500, PriceGunDialog.parsePrice("1,000.5k"))
        assertEquals(500, PriceGunDialog.parsePrice("500g"))
        assertEquals(1_234_500, PriceGunDialog.parsePrice("1,234.5k"))
        assertEquals(500, PriceGunDialog.parsePrice(".5k"))
    }

    @Test
    fun `accepts whole decimals and a trailing currency name`() {
        assertEquals(12, PriceGunDialog.parsePrice("12.00"))
        assertEquals(1_234, PriceGunDialog.parsePrice("1,234.0"))
        assertEquals(500, PriceGunDialog.parsePrice("500 gold"))
        assertEquals(1_500, PriceGunDialog.parsePrice("1.5k Silver"))
        assertEquals(20, PriceGunDialog.parsePrice("20 pennies"))
        assertEquals(5, PriceGunDialog.parsePrice("5 mythril"))
        assertEquals(2_000_000, PriceGunDialog.parsePrice("2m mythril"))
    }

    @Test
    fun `caps at the sell limit`() {
        assertEquals(Constants.MAX_SELL_PRICE, PriceGunDialog.parsePrice("9999999999999"))
        assertEquals(Constants.MAX_SELL_PRICE, PriceGunDialog.parsePrice("3b"))
        assertEquals(Constants.MAX_SELL_PRICE, PriceGunDialog.parsePrice("999999999999999999999999k"))
    }

    @Test
    fun `rejects non numbers and fractions of a coin`() {
        assertNull(PriceGunDialog.parsePrice(""))
        assertNull(PriceGunDialog.parsePrice("k"))
        assertNull(PriceGunDialog.parsePrice("-5"))
        assertNull(PriceGunDialog.parsePrice("12x"))
        assertNull(PriceGunDialog.parsePrice("1.5"))
        assertNull(PriceGunDialog.parsePrice("12.50"))
        assertNull(PriceGunDialog.parsePrice("1.2345k"))
        assertNull(PriceGunDialog.parsePrice("1.2.3k"))
    }
}
