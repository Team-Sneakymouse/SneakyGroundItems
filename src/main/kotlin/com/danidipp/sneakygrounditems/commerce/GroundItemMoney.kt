package com.danidipp.sneakygrounditems.commerce

import com.danidipp.sneakygrounditems.model.StoredPrice
import com.sneakyeconomy.api.Account
import com.sneakyeconomy.api.AccountType
import com.sneakyeconomy.api.Books
import com.sneakyeconomy.api.Charge
import com.sneakyeconomy.api.Counter
import com.sneakyeconomy.api.Entry
import com.sneakyeconomy.api.Posted
import com.sneakyeconomy.api.Transfer
import com.sneakyeconomy.api.money.Currency
import com.sneakyeconomy.api.money.Money
import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * The money of ground-item sales, in SneakyEconomy. A sale's money is the plugin's until a plot member collects it
 * (the economy's statement 15): one account of the type [TYPE] (`Owner.PLUGIN`) per payment display, keyed by the
 * display's UUID. Plain Kotlin over [Books] and [Counter]; server thread.
 */
internal class GroundItemMoney(
    private val books: Books,
    private val counter: Counter,
    /** The economy's coin currency: penny, silver and gold are its units. */
    val coin: Currency,
) {
    /** Whether the account type is registered and its accounts are in memory. */
    var ready = false
        private set

    /** Registers [TYPE]; the future completes on the server thread once its accounts are in memory. */
    fun register(): CompletableFuture<Void> =
        books.register(AccountType.of(TYPE, AccountType.Owner.PLUGIN)).thenRun { ready = true }

    fun account(display: UUID): Account = Account.of(TYPE, display.toString())

    /** Whether the economy takes transfers for ground items now. */
    fun running(): Boolean = ready && books.running()

    /** Whether the player wears a character. The economy does nothing for a player who wears none. */
    fun wearsCharacter(player: UUID): Boolean = try {
        counter.home(player, coin).isPresent
    } catch (wearsNone: IllegalStateException) {
        false
    }

    /**
     * A stored price as money, by the economy's unit values now: the count times its unit's value. Null when there is
     * none, or when it is in a unit the economy does not know.
     */
    fun price(stored: StoredPrice?): Money? = when (stored) {
        null -> null
        is StoredPrice.Base -> coin.amount(stored.amount)
        is StoredPrice.Coins -> coin.unit(stored.unit).map { coin.amount(Math.multiplyExact(stored.count, it.value())) }.orElse(null)
    }

    /**
     * A stored price as the coin and count players see. A base amount from a test build reads in the largest unit it is
     * a whole number of.
     */
    fun coins(stored: StoredPrice?): StoredPrice.Coins? = when (stored) {
        null -> null
        is StoredPrice.Coins -> stored
        is StoredPrice.Base -> {
            val unit = coin.units().firstOrNull { stored.amount % it.value() == 0L } ?: coin.base()
            StoredPrice.Coins(unit.id(), stored.amount / unit.value())
        }
    }

    /** Whether [stored] was written in a unit the economy does not know (diamond, mythril). */
    fun isRetired(stored: StoredPrice?): Boolean = stored is StoredPrice.Coins && coin.unit(stored.unit).isEmpty

    /** The buyer pays [price] into the display's account: carried cash first, then the worn character's wallet, never the bank. */
    fun buy(buyer: UUID, price: Money, display: UUID): Counter.Paid =
        counter.charge(Charge.of(buyer, price, account(display), BUY))

    /** Gives a purchase back when the item could not be handed over. */
    fun refund(payment: Entry): CompletableFuture<Posted> = counter.refund(payment, REFUND)

    /** What the display's account holds. */
    fun held(display: UUID): Money = books.balance(account(display), coin)

    /** Pays [amount] out of the display's account into the wallet of the character the collector wears. */
    fun collect(collector: UUID, display: UUID, amount: Money): Posted = counter.pay(collector, amount, account(display), COLLECT)

    /**
     * Moves the money of a payment display from before the economy into its account, once: the transfer's key is the
     * display's, so a second one answers [Posted.Repeat] and moves nothing.
     */
    fun moveIn(display: UUID, amount: Money): CompletableFuture<Posted> = books.postLater(
        Transfer.of(MIGRATION, Account.world(MIGRATION), account(display), amount).key("$MIGRATION:$display"),
    )

    companion object {
        const val TYPE = "sneakygrounditems:payment"
        const val BUY = "sneakygrounditems:buy"
        const val COLLECT = "sneakygrounditems:collect"
        const val REFUND = "sneakygrounditems:delivery-failed"
        const val MIGRATION = "sneakygrounditems:migration"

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
