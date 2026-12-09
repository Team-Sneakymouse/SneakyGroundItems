package com.danidipp.sneakygrounditems.commerce

import com.danidipp.sneakygrounditems.model.StoredPrice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GroundItemMoneyTest {
    private val economy = FakeEconomy()
    private val money = GroundItemMoney(economy, economy, FakeEconomy.COIN)

    @Test fun aPriceSetInACoinChargesItsCountTimesTheEconomysValueOfThatCoin() {
        assertEquals(100L, money.price(StoredPrice.Coins("penny", 100))?.amount())
        assertEquals(150L, money.price(StoredPrice.Coins("silver", 3))?.amount())
        assertEquals(25_000L, money.price(StoredPrice.Coins("gold", 10))?.amount())
        assertEquals(25_000_000_000L, money.price(StoredPrice.Coins("gold", 10_000_000))?.amount())
    }

    @Test fun diamondAndMythrilAreNotMoneyOfTheEconomy() {
        assertNull(money.price(StoredPrice.Coins("diamond", 5)))
        assertTrue(money.isRetired(StoredPrice.Coins("mythril", 1)))
        assertFalse(money.isRetired(StoredPrice.Coins("gold", 1)))
    }
}
