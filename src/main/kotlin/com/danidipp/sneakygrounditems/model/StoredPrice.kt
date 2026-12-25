package com.danidipp.sneakygrounditems.model

/** A price as a ground item stores it in its PDC. [com.danidipp.sneakygrounditems.commerce.GroundItemMoney.price] turns it into money. */
internal sealed interface StoredPrice {
    /** How many of what the price is counted in. */
    val count: Long

    /**
     * A count of one coin (`ground_item_currency` and `ground_item_price`), as the seller set it: `penny`, `silver` or
     * `gold`, or, written before the economy, `diamond` or `mythril`, which the economy does not know. How every price
     * is written, before the economy and since.
     */
    data class Coins(val unit: String, override val count: Long) : StoredPrice

    /**
     * A count of gold of the buyer's [account], set with the Banker Price Gun. Written in the same two keys, with the
     * account's type id (`sneakyhorses:winnings`) as `ground_item_currency`: a jar that predates it reads a coin it
     * does not know, so the sale can't be bought or collected there, never for plain coin.
     */
    data class Winnings(val account: WinningsAccount, override val count: Long) : StoredPrice
}
