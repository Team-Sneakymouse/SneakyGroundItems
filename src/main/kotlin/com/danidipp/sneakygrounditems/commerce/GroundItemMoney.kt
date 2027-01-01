package com.danidipp.sneakygrounditems.commerce

import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.model.WinningsAccount
import com.sneakyeconomy.api.Account
import com.sneakyeconomy.api.Books
import com.sneakyeconomy.api.Charge
import com.sneakyeconomy.api.Counter
import com.sneakyeconomy.api.Posted
import com.sneakyeconomy.api.money.Currency
import com.sneakyeconomy.api.money.Money
import java.util.Optional
import java.util.UUID

/**
 * Where ground-item sales touch SneakyEconomy: the buyer's money leaves them into the world account [BUY], and the
 * collector's money reaches them from the world account [COLLECT]. Between the two the money is only the price on the
 * payment display, as before the economy. Plain Kotlin over [Books] and [Counter]; server thread.
 */
internal class GroundItemMoney(
    private val books: Books,
    private val counter: Counter,
    /** The economy's coin currency: penny, silver and gold are its units. */
    val coin: Currency,
    /** The item ids of the notes that are cash of each winnings account. */
    private val notes: Map<WinningsAccount, Set<String>>,
) {
    /** Whether the item [itemId] is a note of [winnings]. */
    fun isNoteOf(winnings: WinningsAccount, itemId: String?): Boolean = itemId in notes.getValue(winnings)

    /** Whether the economy takes transfers now. */
    fun running(): Boolean = books.running()

    /** Whether the player wears a character. The economy does nothing for a player who wears none. */
    fun wearsCharacter(player: UUID): Boolean = try {
        counter.home(player, coin).isPresent
    } catch (wearsNone: IllegalStateException) {
        false
    }

    /**
     * A stored price as money, by the economy's unit values now: the count times its unit's value, gold for a winnings
     * price. Null when there is none, or when it is in a unit the economy does not know.
     */
    fun price(stored: StoredPrice?): Money? = when (stored) {
        null -> null
        is StoredPrice.Coins -> units(stored.unit, stored.count)
        is StoredPrice.Winnings -> units(GOLD, stored.count)
    }

    private fun units(unit: String, count: Long): Money? =
        coin.unit(unit).map { coin.amount(Math.multiplyExact(count, it.value())) }.orElse(null)

    /** Whether [stored] was written in a unit the economy does not know (diamond, mythril). */
    fun isRetired(stored: StoredPrice?): Boolean = stored is StoredPrice.Coins && coin.unit(stored.unit).isEmpty

    /**
     * The buyer pays [price] into the world account [BUY]: carried cash first, then the worn character's wallet, never
     * the bank. A price in [winnings] takes the worn character's account of that type only (the economy has the notes
     * of it they carry pay first), never cash, wallet or bank; when a note of that account is for sale ([itemId]), the
     * notes they carry don't pay either, so a note never buys its own kind. Throws [IllegalArgumentException] when no
     * plugin here registered that account type. [item] is what is bought, in words, for a payer of the economy that
     * pays in the buyer's place and lists it (statement 102).
     */
    fun buy(buyer: UUID, price: Money, winnings: WinningsAccount?, item: String, itemId: String?): Counter.Paid =
        counter.charge(buyCharge(buyer, price, winnings, itemId).purchase(MERCHANT, item))

    /** What the buyer lacks for [price], asked with the charge [buy] makes, without its words. */
    fun shortfall(buyer: UUID, price: Money, winnings: WinningsAccount?, itemId: String?): Optional<Counter.Shortfall> =
        counter.shortfall(buyCharge(buyer, price, winnings, itemId))

    private fun buyCharge(buyer: UUID, price: Money, winnings: WinningsAccount?, itemId: String?): Charge {
        val charge = Charge.of(buyer, price, Account.world(BUY), BUY)
        if (winnings == null) return charge
        val fromWinnings = charge.first(winnings.typeId).withoutCoins().withoutWallet()
        return if (isNoteOf(winnings, itemId)) fromWinnings.withoutSpecialNotes() else fromWinnings
    }

    /** Pays [amount] from the world account [COLLECT] into the wallet of the character the collector wears. */
    fun collect(collector: UUID, amount: Money): Posted = counter.pay(collector, amount, Account.world(COLLECT), COLLECT)

    companion object {
        const val BUY = "sneakygrounditems:buy"
        const val COLLECT = "sneakygrounditems:collect"
        private const val GOLD = "gold"

        /** Who sells, as a payer's list names every sale on the ground. */
        private const val MERCHANT = "Player shop"

        /** What a player is told when the economy refused something. */
        fun refusal(posted: Posted): String = when (posted) {
            is Posted.Short -> "There is not enough money for that (${PriceFormat.money(posted.missing())} short)"
            is Posted.Full -> "That account cannot hold that much money"
            is Posted.Away -> "That account is not available on this server right now"
            is Posted.Gone -> "That payment was lost in a server crash; tell an admin"
            is Posted.Stopped -> "The economy is unavailable right now; try again in a moment"
            is Posted.Done, is Posted.Repeat -> "Done"
        }
    }
}
