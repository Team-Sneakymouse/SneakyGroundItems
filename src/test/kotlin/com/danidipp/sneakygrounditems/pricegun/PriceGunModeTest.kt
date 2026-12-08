package com.danidipp.sneakygrounditems.pricegun

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PriceGunModeTest {
    private val units = listOf("gold", "silver", "penny")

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
        for (unit in units) assertEquals(PriceGunSettings.DEFAULT_PRICE, settings.price(unit))
    }

    @Test
    fun `the sell limit is ten million of the unit the price is set in`() {
        val settings = PriceGunSettings()
            .withPrice("gold", 10_000_001)
            .withPrice("silver", 500_000_000)
            .withPrice("penny", Long.MAX_VALUE)
        for (unit in units) assertEquals(10_000_000, settings.price(unit))
    }

    @Test
    fun `prices are set per unit and clamped`() {
        val settings = PriceGunSettings()
            .withPrice("silver", 250)
            .withPrice("penny", 0)
            .withPrice("gold", Long.MAX_VALUE)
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
    fun `a per stack price is the sale count and a per item price is multiplied by the stack`() {
        val stack = PriceGunSettings().withPrice("gold", 5)
        assertEquals(5L, stack.saleCount("gold", 16))
        val each = stack.withBasis(PriceBasis.EACH)
        assertEquals(80L, each.saleCount("gold", 16))
        assertEquals(5L, each.saleCount("gold", 1))
        assertEquals("5 Gold", stack.priceText(PriceGunMode.GOLD))
        assertEquals("5 Gold each", each.priceText(PriceGunMode.GOLD))
    }

    @Test
    fun `a per item total can exceed the sell limit so the shot can refuse it`() {
        val settings = PriceGunSettings(basis = PriceBasis.EACH).withPrice("penny", 900_000)
        assertEquals(14_400_000L, settings.saleCount("penny", 16))
    }

    @Test
    fun `copying a sale keeps the coin and the count it was set in`() {
        val pennies = PriceGunSettings().copySale("penny", total = 100, amount = 1)
        assertEquals(PriceBasis.STACK, pennies.basis)
        assertEquals(100, pennies.price("penny"))
        assertEquals(PriceGunSettings.DEFAULT_PRICE, pennies.price("silver"), "100 pennies are not turned into 2 silver")
        assertEquals(2_500, PriceGunSettings().copySale("silver", total = 2_500, amount = 1).price("silver"))
    }

    @Test
    fun `copying a sale keeps per item when the total divides evenly`() {
        val copied = PriceGunSettings(basis = PriceBasis.EACH).copySale("gold", total = 80, amount = 16)
        assertEquals(PriceBasis.EACH, copied.basis)
        assertEquals(5, copied.price("gold"))
    }

    @Test
    fun `copying a sale that doesn't divide evenly switches to per stack`() {
        val copied = PriceGunSettings(basis = PriceBasis.EACH).copySale("gold", total = 81, amount = 16)
        assertEquals(PriceBasis.STACK, copied.basis)
        assertEquals(81, copied.price("gold"))
    }

    @Test
    fun `copying a sale into a per stack gun takes the total`() {
        val copied = PriceGunSettings().copySale("silver", total = 80, amount = 16)
        assertEquals(PriceBasis.STACK, copied.basis)
        assertEquals(80, copied.price("silver"))
    }
}
