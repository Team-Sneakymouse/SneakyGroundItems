package com.danidipp.sneakygrounditems.commerce

import com.danidipp.sneakygrounditems.model.WinningsAccount
import com.sneakyeconomy.api.Account
import com.sneakyeconomy.api.AccountType
import com.sneakyeconomy.api.Books
import com.sneakyeconomy.api.BooksListener
import com.sneakyeconomy.api.Charge
import com.sneakyeconomy.api.Counter
import com.sneakyeconomy.api.Entry
import com.sneakyeconomy.api.Posted
import com.sneakyeconomy.api.Transfer
import com.sneakyeconomy.api.money.Currency
import com.sneakyeconomy.api.money.Money
import com.sneakyeconomy.api.money.Scope
import java.time.Instant
import java.util.Optional
import java.util.UUID
import java.util.concurrent.CompletableFuture
import com.sneakyeconomy.api.money.Unit as CoinUnit

/**
 * A small in-memory stand-in for the economy's [Books] and [Counter], with the rules ground items rely on: a transfer
 * happens whole or not at all; an account other than the world and cash accounts stops at zero; a key moves money
 * once; a charge takes the accounts it names, then carried cash, then the worn character's wallet, and the bank only
 * when named; a refund gives each part back (cash as wallet money); paying goes to the worn character's wallet.
 * [refuseWith] makes every transfer refused with that answer. Everything completes at once, except what [holdLater]
 * keeps on its way. Not the economy: only what
 * these tests need, and the rest throws.
 */
internal class FakeEconomy : Books, Counter {
    companion object {
        val COIN: Currency = Currency.of(
            "coin", "Coin", Scope.CHARACTER,
            CoinUnit("gold", 2500, "Gold", "Gold", "g"),
            CoinUnit("silver", 50, "Silver", "Silver", "s"),
            CoinUnit("penny", 1, "Penny", "Pennies", "p"),
        )
        val NOTES = mapOf(
            WinningsAccount.PONY to setOf("item-princessDollar10k"),
            WinningsAccount.CASINO to setOf("item-casinoDollar10k"),
        )
    }

    val types = mutableMapOf<String, AccountType>()
    private val balances = HashMap<Account, Long>()
    private val keyed = HashMap<String, Entry>()
    val journal = mutableListOf<Entry>()
    val charges = mutableListOf<Charge>()
    val refunded = mutableListOf<Entry>()
    /** player -> the character they wear (absent: none) */
    val wearing = mutableMapOf<UUID, UUID>()
    /** player -> carried coins, in base units */
    val cash = mutableMapOf<UUID, Long>()
    /** When set, every transfer is refused with this. */
    var refuseWith: Posted? = null
    /** Every transfer sent through postLater, answered or not. */
    val sentLater = mutableListOf<Transfer>()
    /** When set, postLater keeps its transfers on their way until [release] or [crash]. */
    var holdLater = false
    private val onTheWay = mutableListOf<Pair<Transfer, CompletableFuture<Posted>>>()

    fun online(player: UUID, character: UUID) {
        wearing[player] = character
    }

    fun get(account: Account): Long = balances[account] ?: 0
    fun set(account: Account, amount: Long) { balances[account] = amount }

    // ---- Books

    override fun register(type: AccountType): CompletableFuture<Void> {
        types[type.id()] = type
        return CompletableFuture.completedFuture(null)
    }

    override fun type(typeId: String): Optional<AccountType> = Optional.ofNullable(types[typeId])
    override fun here(account: Account): Boolean = true
    override fun balance(account: Account, currency: Currency): Money = currency.amount(get(account))
    override fun available(account: Account, currency: Currency): Money = balance(account, currency)
    override fun running(): Boolean = refuseWith !is Posted.Stopped

    override fun post(transfer: Transfer): Posted = postAll(listOf(transfer))

    override fun postAll(transfers: List<Transfer>): Posted {
        for (t in transfers) require(t.key().isEmpty) { "a transfer with a key goes through postLater" }
        return apply(transfers)
    }

    override fun postLater(transfer: Transfer): CompletableFuture<Posted> {
        sentLater += transfer
        if (holdLater) return CompletableFuture<Posted>().also { onTheWay += transfer to it }
        return CompletableFuture.completedFuture(answerLater(transfer))
    }

    /** The transfers held by [holdLater] reach the books now and are answered. */
    fun release() {
        val arriving = onTheWay.toList()
        onTheWay.clear()
        for ((transfer, answer) in arriving) answer.complete(answerLater(transfer))
    }

    /** The server dies with the transfers held by [holdLater] on their way: they never reach the books or get answered. */
    fun crash() = onTheWay.clear()

    private fun answerLater(transfer: Transfer): Posted {
        transfer.key().orElse(null)?.let { key -> keyed[key]?.let { return Posted.Repeat(it) } }
        return apply(listOf(transfer))
    }

    private fun apply(transfers: List<Transfer>): Posted {
        refuseWith?.let { return it }
        val delta = LinkedHashMap<Account, Long>()
        for (t in transfers) for (leg in t.legs()) {
            delta.merge(leg.from(), -leg.amount().amount(), Long::plus)
            delta.merge(leg.to(), leg.amount().amount(), Long::plus)
        }
        for ((account, change) in delta) {
            val after = get(account) + change
            if (!account.isFree && after < 0) return Posted.Short(account, COIN.amount(-after))
        }
        delta.forEach { (account, change) -> balances.merge(account, change, Long::plus) }
        var last: Posted? = null
        for (t in transfers) {
            val entry = Entry(UUID.randomUUID(), Instant.EPOCH, t.reason(), t.by(), t.key(), t.legs())
            journal += entry
            t.key().ifPresent { keyed[it] = entry }
            last = Posted.Done(entry)
        }
        return last!!
    }

    // ---- Counter

    private fun worn(player: UUID): UUID = wearing[player] ?: throw IllegalStateException("$player wears no character")

    override fun home(player: UUID, currency: Currency): Optional<Account> = Optional.of(Account.wallet(worn(player)))

    override fun homeLater(player: UUID, currency: Currency): CompletableFuture<Optional<Account>> =
        CompletableFuture.completedFuture(Optional.ofNullable(wearing[player]?.let(Account::wallet)))

    override fun own(player: UUID, typeId: String): Account {
        val character = worn(player)
        require(typeId in types) { "no plugin registered the account type $typeId" }
        return Account.of(typeId, character)
    }

    override fun funds(player: UUID, currency: Currency): Money =
        currency.amount((cash[player] ?: 0) + get(Account.wallet(worn(player))))

    override fun charge(charge: Charge): Counter.Paid = charge(charge, listOf())

    override fun charge(charge: Charge, then: List<Transfer>): Counter.Paid {
        charges += charge
        val player = charge.player()
        val character = worn(player)
        val zero = COIN.zero()
        var need = charge.price().amount()
        val parts = mutableListOf<Counter.Part>()
        for (source in charge.first()) {
            val account = when (source) {
                is Charge.Source.Own -> own(player, source.typeId())
                is Charge.Source.Of -> source.account()
                else -> error("unknown source $source")
            }
            val take = minOf(need, get(account))
            if (take > 0) parts += Counter.Part(account, COIN.amount(take))
            need -= take
        }
        val fromCash = if (charge.coins()) minOf(need, cash[player] ?: 0) else 0
        need -= fromCash
        val wallet = Account.wallet(character)
        val fromWallet = if (charge.wallet()) minOf(need, get(wallet)) else 0
        need -= fromWallet
        if (need > 0) {
            return Counter.Paid(charge.price(), zero, COIN.amount(need), listOf(), mapOf(), mapOf(), zero, Optional.empty(), Optional.empty())
        }
        if (fromCash > 0) parts += Counter.Part(Account.CASH, COIN.amount(fromCash))
        if (fromWallet > 0) parts += Counter.Part(wallet, COIN.amount(fromWallet))
        if (parts.isEmpty()) {
            return Counter.Paid(charge.price(), zero, zero, listOf(), mapOf(), mapOf(), zero, Optional.empty(), Optional.empty())
        }
        var payment = Transfer.of(charge.reason(), parts[0].from(), charge.to(), parts[0].amount())
        for (part in parts.drop(1)) payment = payment.and(part.from(), charge.to(), part.amount())
        val before = journal.size
        val posted = postAll(listOf(payment.by(player)) + then)
        if (!posted.ok()) {
            return Counter.Paid(charge.price(), zero, zero, listOf(), mapOf(), mapOf(), zero, Optional.of(posted), Optional.empty())
        }
        cash.merge(player, -fromCash, Long::plus)
        return Counter.Paid(charge.price(), charge.price(), zero, parts, mapOf(), mapOf(), zero, Optional.empty(), Optional.of(journal[before]))
    }

    override fun refund(entry: Entry, reason: String): CompletableFuture<Posted> {
        refunded += entry
        val payer = entry.by().orElseThrow()
        var back: Transfer? = null
        for (leg in entry.legs()) {
            val to = if (leg.from() == Account.CASH) Account.wallet(worn(payer)) else leg.from()
            back = back?.and(leg.to(), to, leg.amount()) ?: Transfer.of(reason, leg.to(), to, leg.amount())
        }
        return CompletableFuture.completedFuture(apply(listOf(back!!)))
    }

    override fun pay(player: UUID, amount: Money, from: Account, reason: String): Posted =
        post(Transfer.of(reason, from, home(player, amount.currency()).orElseThrow(), amount).by(player))

    override fun quote(charge: Charge): Counter.Quote = TODO()

    override fun shortfall(charge: Charge): Optional<Counter.Shortfall> {
        val player = charge.player()
        val carried = cash[player] ?: 0
        val inWallet = get(Account.wallet(worn(player)))
        val named = charge.first().sumOf { source ->
            when (source) {
                is Charge.Source.Own -> get(own(player, source.typeId()))
                is Charge.Source.Of -> get(source.account())
                else -> error("unknown source $source")
            }
        }
        val have = named + (if (charge.coins()) carried else 0) + (if (charge.wallet()) inWallet else 0)
        val missing = charge.price().amount() - have
        if (missing <= 0) return Optional.empty()
        return Optional.of(
            Counter.Shortfall(
                charge.price(), COIN.amount(missing),
                if (charge.coins()) Optional.of(COIN.amount(carried)) else Optional.empty(),
                if (charge.wallet()) Optional.of(COIN.amount(inWallet)) else Optional.empty(),
                if (charge.coins() || charge.wallet()) Optional.of(COIN.amount(get(Account.bank(player)))) else Optional.empty(),
            ),
        )
    }
    override fun payCoins(player: UUID, amount: Money, from: Account, reason: String): Posted = TODO()
    override fun issue(amount: Money, from: Account, reason: String): Counter.Issued = TODO()
    override fun issue(items: Map<String, Int>, from: Account, reason: String): Counter.Issued = TODO()
    override fun retire(items: Map<String, Int>, to: Account, reason: String): Posted = TODO()
    override fun issue(by: UUID, amount: Money, from: Account, reason: String): Counter.Issued = TODO()
    override fun issue(by: UUID, items: Map<String, Int>, from: Account, reason: String): Counter.Issued = TODO()
    override fun retire(by: UUID, items: Map<String, Int>, to: Account, reason: String): Posted = TODO()
    override fun takeCash(player: UUID, items: Map<String, Int>, to: Account, reason: String): Counter.Paid = TODO()

    override fun balanceLater(account: Account, currency: Currency): CompletableFuture<Money> = TODO()
    override fun reverse(entry: Entry, reason: String): CompletableFuture<Posted> = TODO()
    override fun limit(account: Account, atMost: Money) = TODO()
    override fun holding(typeId: String, keyPrefix: String): List<Account> = TODO()
    override fun statement(account: Account, limit: Int): CompletableFuture<List<Entry>> = TODO()
    override fun moved(from: Account, reason: String, currency: Currency, since: Instant): CompletableFuture<Money> = TODO()
    override fun movedBy(player: UUID, reason: String, currency: Currency, since: Instant): CompletableFuture<Money> = TODO()
    override fun entry(id: UUID): CompletableFuture<Optional<Entry>> = TODO()
    override fun ranking(typeId: String, currency: Currency, order: Books.Order, limit: Int): CompletableFuture<List<Books.Held>> = TODO()
    override fun ranking(typeId: String, name: String, currency: Currency, order: Books.Order, limit: Int): CompletableFuture<List<Books.Held>> = TODO()
    override fun supply(currency: Currency): CompletableFuture<Money> = TODO()
    override fun sources(currency: Currency, since: Instant): CompletableFuture<Map<String, Money>> = TODO()
    override fun listen(listener: BooksListener) = TODO()
}
