package com.danidipp.sneakygrounditems.model

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GroundItemPolicyTest {
    @Test
    fun sellAcceptsOnlyNormalAndSaleItems() {
        assertTrue(GroundItemPolicy.canSell(GroundItemState.NORMAL))
        assertTrue(GroundItemPolicy.canSell(GroundItemState.SALE))
        assertFalse(GroundItemPolicy.canSell(GroundItemState.PAYMENT))
        assertFalse(GroundItemPolicy.canSell(GroundItemState.STOLEN))
        assertFalse(GroundItemPolicy.canSell(GroundItemState.SOLD_OUT))
    }

    @Test
    fun aCoinPriceNeverReplacesAWinningsPrice() {
        val winnings = StoredPrice.Winnings(WinningsAccount.PONY, 10)
        assertFalse(GroundItemPolicy.canReprice(winnings, StoredPrice.Coins("gold", 10)))
        assertTrue(GroundItemPolicy.canReprice(winnings, StoredPrice.Winnings(WinningsAccount.CASINO, 5)))
        assertTrue(GroundItemPolicy.canReprice(StoredPrice.Coins("gold", 10), winnings))
        assertTrue(GroundItemPolicy.canReprice(StoredPrice.Coins("gold", 10), StoredPrice.Coins("penny", 1)))
        assertTrue(GroundItemPolicy.canReprice(null, StoredPrice.Coins("gold", 1)))
    }

    @Test
    fun stealRequiresARecreatableFungibleSale() {
        val eligible = GroundItemPolicy.StealEligibility(
            state = GroundItemState.SALE,
            hasMagicItemId = true,
            magicItemResolves = true,
            hasExpiry = false,
            hasFullDurability = true,
        )

        assertTrue(GroundItemPolicy.canSteal(eligible))
        assertFalse(GroundItemPolicy.canSteal(eligible.copy(state = GroundItemState.NORMAL)))
        assertFalse(GroundItemPolicy.canSteal(eligible.copy(hasMagicItemId = false)))
        assertFalse(GroundItemPolicy.canSteal(eligible.copy(magicItemResolves = false)))
        assertFalse(GroundItemPolicy.canSteal(eligible.copy(hasExpiry = true)))
        assertFalse(GroundItemPolicy.canSteal(eligible.copy(isDragonCoinItem = true)))
        assertFalse(GroundItemPolicy.canSteal(eligible.copy(hasFullDurability = false)))
    }

    @Test
    fun saleAndStolenItemsOccupySaleSlots() {
        assertTrue(GroundItemPolicy.occupiesSaleSlot(GroundItemState.SALE))
        assertTrue(GroundItemPolicy.occupiesSaleSlot(GroundItemState.STOLEN))
        assertFalse(GroundItemPolicy.occupiesSaleSlot(GroundItemState.NORMAL))
        assertFalse(GroundItemPolicy.occupiesSaleSlot(GroundItemState.PAYMENT))
        assertFalse(GroundItemPolicy.occupiesSaleSlot(GroundItemState.SOLD_OUT))
    }

    @Test
    fun onlyARestockedSaleThatCouldNotGoBackUpLeavesASoldOutSign() {
        assertTrue(GroundItemPolicy.leavesSoldOutSign(restockedNow = false, wasRestocked = true))
        assertFalse(GroundItemPolicy.leavesSoldOutSign(restockedNow = true, wasRestocked = true))
        assertFalse(GroundItemPolicy.leavesSoldOutSign(restockedNow = false, wasRestocked = false))
        assertFalse(GroundItemPolicy.leavesSoldOutSign(restockedNow = true, wasRestocked = false))
    }
}
