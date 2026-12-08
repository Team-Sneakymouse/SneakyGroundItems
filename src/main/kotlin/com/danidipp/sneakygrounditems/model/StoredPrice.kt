package com.danidipp.sneakygrounditems.model

/** A price as a ground item stores it in its PDC. [com.danidipp.sneakygrounditems.commerce.GroundItemMoney.price] turns it into money. */
internal sealed interface StoredPrice {
    /** Base units of the economy's coin currency (`ground_item_amount`): how every price is written now. */
    data class Base(val amount: Long) : StoredPrice

    /**
     * A count of one unit (`ground_item_currency` and `ground_item_price`), as prices were written before the economy:
     * `penny`, `silver` or `gold`, or `diamond` or `mythril`, which the economy does not know.
     */
    data class Legacy(val unit: String, val count: Long) : StoredPrice
}
