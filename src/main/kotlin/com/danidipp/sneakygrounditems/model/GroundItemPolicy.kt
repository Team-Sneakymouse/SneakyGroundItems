package com.danidipp.sneakygrounditems.model

internal object GroundItemPolicy {
    fun canSell(state: GroundItemState): Boolean {
        return state == GroundItemState.NORMAL || state == GroundItemState.SALE
    }

    /**
     * Whether a sale priced at [current] may be repriced to [new]. A coin price (the normal Price Gun) never replaces a
     * winnings price: only a Banker Price Gun reprices a banker's sale, so it never quietly becomes a coin sale.
     */
    fun canReprice(current: StoredPrice?, new: StoredPrice): Boolean {
        return !(current is StoredPrice.Winnings && new is StoredPrice.Coins)
    }

    fun canSteal(eligibility: StealEligibility): Boolean {
        return eligibility.state == GroundItemState.SALE &&
            eligibility.hasMagicItemId &&
            eligibility.magicItemResolves &&
            !eligibility.hasExpiry &&
            !eligibility.isDragonCoinItem &&
            eligibility.hasFullDurability
    }

    fun occupiesSaleSlot(state: GroundItemState): Boolean {
        return state == GroundItemState.SALE || state == GroundItemState.STOLEN
    }

    /**
     * Whether a collected payment display becomes a SOLD OUT sign rather than going: only when its item did not go back
     * up for sale this time ([restockedNow]) and the sale it came from had been restocked before ([wasRestocked]).
     */
    fun leavesSoldOutSign(restockedNow: Boolean, wasRestocked: Boolean): Boolean {
        return !restockedNow && wasRestocked
    }

    data class StealEligibility(
        val state: GroundItemState,
        val hasMagicItemId: Boolean,
        val magicItemResolves: Boolean,
        val hasExpiry: Boolean,
        val hasFullDurability: Boolean,
        val isDragonCoinItem: Boolean = false,
    )
}
