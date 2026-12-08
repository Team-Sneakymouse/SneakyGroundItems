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

    @Test fun pricesWrittenBeforeTheEconomyConvertToBaseUnitsByTheEconomysUnitValues() {
        assertEquals(7L, money.price(StoredPrice.Legacy("penny", 7))?.amount())
        assertEquals(150L, money.price(StoredPrice.Legacy("silver", 3))?.amount())
        assertEquals(25_000_000_000L, money.price(StoredPrice.Legacy("gold", 10_000_000))?.amount())
        assertEquals(42L, money.price(StoredPrice.Base(42))?.amount())
    }

    @Test fun diamondAndMythrilAreNotMoneyOfTheEconomy() {
        assertNull(money.price(StoredPrice.Legacy("diamond", 5)))
        assertTrue(money.isRetired(StoredPrice.Legacy("mythril", 1)))
        assertFalse(money.isRetired(StoredPrice.Legacy("gold", 1)))
        assertFalse(money.isRetired(StoredPrice.Base(1)))
    }

    @Test fun theAccountsOfPaymentDisplaysAreThePluginsOwn() {
        assertFalse(money.ready)
        money.register().join()
        assertTrue(money.ready)
        assertEquals(AccountType.Owner.PLUGIN, economy.types.getValue(GroundItemMoney.TYPE).owner())
    }
}
