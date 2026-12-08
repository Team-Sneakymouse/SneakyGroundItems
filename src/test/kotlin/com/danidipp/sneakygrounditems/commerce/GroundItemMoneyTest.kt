package com.danidipp.sneakygrounditems.commerce

import com.danidipp.sneakygrounditems.model.StoredPrice
import com.sneakyeconomy.api.AccountType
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
        assertEquals(42L, money.price(StoredPrice.Base(42))?.amount())
    }

    @Test fun aPriceKeepsTheCoinItWasSetIn() {
        assertEquals(StoredPrice.Coins("penny", 100), money.coins(StoredPrice.Coins("penny", 100)))
        assertEquals(StoredPrice.Coins("silver", 50), money.coins(StoredPrice.Coins("silver", 50)))
    }

    @Test fun aBaseAmountFromATestBuildReadsInTheLargestCoinItIsAWholeNumberOf() {
        assertEquals(StoredPrice.Coins("gold", 10), money.coins(StoredPrice.Base(25_000)))
        assertEquals(StoredPrice.Coins("silver", 75), money.coins(StoredPrice.Base(3_750)))
        assertEquals(StoredPrice.Coins("penny", 2_651), money.coins(StoredPrice.Base(2_651)))
    }

    @Test fun diamondAndMythrilAreNotMoneyOfTheEconomy() {
        assertNull(money.price(StoredPrice.Coins("diamond", 5)))
        assertTrue(money.isRetired(StoredPrice.Coins("mythril", 1)))
        assertFalse(money.isRetired(StoredPrice.Coins("gold", 1)))
        assertFalse(money.isRetired(StoredPrice.Base(1)))
    }

    @Test fun theAccountsOfPaymentDisplaysAreThePluginsOwn() {
        assertFalse(money.ready)
        money.register().join()
        assertTrue(money.ready)
        assertEquals(AccountType.Owner.PLUGIN, economy.types.getValue(GroundItemMoney.TYPE).owner())
    }
}
