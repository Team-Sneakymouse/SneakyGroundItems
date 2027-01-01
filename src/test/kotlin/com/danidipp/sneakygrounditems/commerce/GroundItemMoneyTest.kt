package com.danidipp.sneakygrounditems.commerce

import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.model.WinningsAccount
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GroundItemMoneyTest {
    private val economy = FakeEconomy()
    private val money = GroundItemMoney(economy, economy, FakeEconomy.COIN, FakeEconomy.NOTE_IDS)

    @Test fun aPriceSetInACoinChargesItsCountTimesTheEconomysValueOfThatCoin() {
        assertEquals(100L, money.price(StoredPrice.Coins("penny", 100))?.amount())
        assertEquals(150L, money.price(StoredPrice.Coins("silver", 3))?.amount())
        assertEquals(25_000L, money.price(StoredPrice.Coins("gold", 10))?.amount())
        assertEquals(25_000_000_000L, money.price(StoredPrice.Coins("gold", 10_000_000))?.amount())
    }

    @Test fun aWinningsPriceIsItsCountInGold() {
        assertEquals(25_000L, money.price(StoredPrice.Winnings(WinningsAccount.PONY, 10))?.amount())
        assertEquals(2_500L, money.price(StoredPrice.Winnings(WinningsAccount.CASINO, 1))?.amount())
        assertFalse(money.isRetired(StoredPrice.Winnings(WinningsAccount.PONY, 1)))
    }

    @Test fun diamondAndMythrilAreNotMoneyOfTheEconomy() {
        assertNull(money.price(StoredPrice.Coins("diamond", 5)))
        assertTrue(money.isRetired(StoredPrice.Coins("mythril", 1)))
        assertFalse(money.isRetired(StoredPrice.Coins("gold", 1)))
    }
}
