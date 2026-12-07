package com.danidipp.sneakygrounditems.pricegun

import com.danidipp.sneakygrounditems.config.Constants
import com.danidipp.sneakygrounditems.commerce.Currency
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PriceGunModeTest {
    @Test
    fun `stored mode ids round-trip`() {
        for (mode in PriceGunMode.entries) assertEquals(mode, PriceGunMode.fromId(mode.id))
        assertNull(PriceGunMode.fromId("diamond"))
    }

    @Test
    fun `currency modes resolve from a sale currency`() {
        assertEquals(PriceGunMode.SILVER, PriceGunMode.forCurrency(Currency.SILVER))
        assertNull(PriceGunMode.forCurrency(Currency.DIAMOND))
    }

    @Test
    fun `a gun without settings starts on gold at the default price`() {
        val settings = PriceGunSettings()
        assertEquals(PriceGunMode.GOLD, settings.mode)
        for (currency in listOf(Currency.GOLD, Currency.SILVER, Currency.PENNY)) {
            assertEquals(PriceGunSettings.DEFAULT_PRICE, settings.price(currency))
        }
    }

    @Test
    fun `prices are set per currency and clamped`() {
        val settings = PriceGunSettings()
            .withPrice(Currency.SILVER, 250)
            .withPrice(Currency.PENNY, 0)
            .withPrice(Currency.GOLD, Long.MAX_VALUE)
        assertEquals(250, settings.price(Currency.SILVER))
        assertEquals(PriceGunSettings.MIN_PRICE, settings.price(Currency.PENNY))
        assertEquals(Constants.MAX_SELL_PRICE, settings.price(Currency.GOLD))
    }

    @Test
    fun `stored basis ids round-trip and a gun starts per stack`() {
        for (basis in PriceBasis.entries) assertEquals(basis, PriceBasis.fromId(basis.id))
        assertNull(PriceBasis.fromId("dozen"))
        assertEquals(PriceBasis.STACK, PriceGunSettings().basis)
    }

    @Test
    fun `a per stack price is the sale total and a per item price is multiplied by the stack`() {
        val stack = PriceGunSettings().withPrice(Currency.GOLD, 5)
        assertEquals(5L, stack.saleTotal(Currency.GOLD, 16))
        val each = stack.withBasis(PriceBasis.EACH)
        assertEquals(80L, each.saleTotal(Currency.GOLD, 16))
        assertEquals(5L, each.saleTotal(Currency.GOLD, 1))
        assertEquals("5 Gold", stack.priceText(Currency.GOLD))
        assertEquals("5 Gold each", each.priceText(Currency.GOLD))
    }

    @Test
    fun `a per item total can exceed the sell limit so the shot can refuse it`() {
        val settings = PriceGunSettings(basis = PriceBasis.EACH).withPrice(Currency.GOLD, 900_000)
        assertEquals(14_400_000L, settings.saleTotal(Currency.GOLD, 16))
    }

    @Test
    fun `copying a sale keeps per item when the total divides evenly`() {
        val copied = PriceGunSettings(basis = PriceBasis.EACH).copySale(Currency.GOLD, total = 80, amount = 16)
        assertEquals(PriceBasis.EACH, copied.basis)
        assertEquals(5, copied.price(Currency.GOLD))
    }

    @Test
    fun `copying a sale that doesn't divide evenly switches to per stack`() {
        val copied = PriceGunSettings(basis = PriceBasis.EACH).copySale(Currency.GOLD, total = 81, amount = 16)
        assertEquals(PriceBasis.STACK, copied.basis)
        assertEquals(81, copied.price(Currency.GOLD))
    }

    @Test
    fun `copying a sale into a per stack gun takes the total`() {
        val copied = PriceGunSettings().copySale(Currency.SILVER, total = 80, amount = 16)
        assertEquals(PriceBasis.STACK, copied.basis)
        assertEquals(80, copied.price(Currency.SILVER))
    }
}
