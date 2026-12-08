package com.danidipp.sneakygrounditems.pricegun

import com.danidipp.sneakygrounditems.commerce.FakeEconomy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PriceGunModeTest {
    private val gold = FakeEconomy.COIN.unit("gold").orElseThrow()
    private val silver = FakeEconomy.COIN.unit("silver").orElseThrow()
    private val penny = FakeEconomy.COIN.unit("penny").orElseThrow()
    private val units = listOf(gold, silver, penny)

    @Test
    fun `stored mode ids round-trip`() {
        for (mode in PriceGunMode.entries) assertEquals(mode, PriceGunMode.fromId(mode.id))
        assertNull(PriceGunMode.fromId("diamond"))
    }

    @Test
    fun `price modes are the economy's coin units`() {
        assertEquals(PriceGunMode.SILVER, PriceGunMode.forUnit("silver"))
        assertEquals(listOf("gold", "silver", "penny"), PriceGunMode.entries.mapNotNull { it.unit })
    }

    @Test
    fun `a gun without settings starts on gold at the default price`() {
        val settings = PriceGunSettings()
        assertEquals(PriceGunMode.GOLD, settings.mode)
        for (unit in units) assertEquals(PriceGunSettings.DEFAULT_PRICE, settings.price(unit.id()))
    }

    @Test
    fun `the sell limit is ten million of the unit the price is set in`() {
        val settings = PriceGunSettings()
            .withPrice(gold, 10_000_001)
            .withPrice(silver, 500_000_000)
            .withPrice(penny, Long.MAX_VALUE)
        for (unit in units) assertEquals(10_000_000, settings.price(unit.id()))
    }

    @Test
    fun `prices are set per unit and clamped`() {
        val settings = PriceGunSettings()
            .withPrice(silver, 250)
            .withPrice(penny, 0)
            .withPrice(gold, Long.MAX_VALUE)
        assertEquals(250, settings.price("silver"))
        assertEquals(PriceGunSettings.MIN_PRICE, settings.price("penny"))
        assertEquals(10_000_000, settings.price("gold"))
    }

    @Test
    fun `stored basis ids round-trip and a gun starts per stack`() {
        for (basis in PriceBasis.entries) assertEquals(basis, PriceBasis.fromId(basis.id))
        assertNull(PriceBasis.fromId("dozen"))
        assertEquals(PriceBasis.STACK, PriceGunSettings().basis)
    }

    @Test
    fun `a shot sells for base units, per stack or multiplied by the stack`() {
        val stack = PriceGunSettings().withPrice(gold, 5)
        assertEquals(12_500L, stack.saleTotal(gold, 16))
        val each = stack.withBasis(PriceBasis.EACH)
        assertEquals(200_000L, each.saleTotal(gold, 16))
        assertEquals(12_500L, each.saleTotal(gold, 1))
        assertEquals(150L, PriceGunSettings().withPrice(silver, 3).saleTotal(silver, 16))
        assertEquals("5 Gold", stack.priceText(PriceGunMode.GOLD))
        assertEquals("5 Gold each", each.priceText(PriceGunMode.GOLD))
    }

    @Test
    fun `a per item total can exceed the sell limit so the shot can refuse it`() {
        val settings = PriceGunSettings(basis = PriceBasis.EACH).withPrice(gold, 900_000)
        assertEquals(14_400_000L, settings.saleCount("gold", 16))
        assertEquals(36_000_000_000L, settings.saleTotal(gold, 16))
    }

    @Test
    fun `copying a sale picks the largest unit it is a whole number of`() {
        val inGold = PriceGunSettings().copySale(units, total = 5_000, amount = 1)!!
        assertEquals(PriceGunMode.GOLD, inGold.mode)
        assertEquals(2, inGold.price("gold"))
        val inSilver = PriceGunSettings().copySale(units, total = 3_750, amount = 1)!!
        assertEquals(PriceGunMode.SILVER, inSilver.mode)
        assertEquals(75, inSilver.price("silver"))
        val inPennies = PriceGunSettings().copySale(units, total = 2_651, amount = 1)!!
        assertEquals(PriceGunMode.PENNY, inPennies.mode)
        assertEquals(2_651, inPennies.price("penny"))
    }

    @Test
    fun `copying a sale keeps per item when the total divides evenly`() {
        val copied = PriceGunSettings(basis = PriceBasis.EACH).copySale(units, total = 200_000, amount = 16)!!
        assertEquals(PriceBasis.EACH, copied.basis)
        assertEquals(5, copied.price("gold"))
    }

    @Test
    fun `copying a sale that doesn't divide evenly switches to per stack`() {
        val copied = PriceGunSettings(basis = PriceBasis.EACH).copySale(units, total = 202_500, amount = 16)!!
        assertEquals(PriceBasis.STACK, copied.basis)
        assertEquals(81, copied.price("gold"))
    }

    @Test
    fun `copying a sale into a per stack gun takes the total`() {
        val copied = PriceGunSettings().copySale(units, total = 4_000, amount = 16)!!
        assertEquals(PriceBasis.STACK, copied.basis)
        assertEquals(PriceGunMode.SILVER, copied.mode)
        assertEquals(80, copied.price("silver"))
    }
}
