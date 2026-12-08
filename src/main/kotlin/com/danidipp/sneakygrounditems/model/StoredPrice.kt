package com.danidipp.sneakygrounditems.model

/** A price as a ground item stores it in its PDC. [com.danidipp.sneakygrounditems.commerce.GroundItemMoney.price] turns it into money. */
internal sealed interface StoredPrice {
    /**
     * A count of one coin (`ground_item_currency` and `ground_item_price`), as the seller set it: `penny`, `silver` or
     * `gold`, or, written before the economy, `diamond` or `mythril`, which the economy does not know. How every price
     * is written, before the economy and since.
     */
    data class Coins(val unit: String, val count: Long) : StoredPrice

    /** Base units of the economy's coin (`ground_item_amount` alone), written only by test builds of the economy branch. Read, never written for a new price. */
    data class Base(val amount: Long) : StoredPrice
}
