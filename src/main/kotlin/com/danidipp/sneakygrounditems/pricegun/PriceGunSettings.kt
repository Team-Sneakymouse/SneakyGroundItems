package com.danidipp.sneakygrounditems.pricegun

import com.danidipp.sneakygrounditems.config.Constants
import com.danidipp.sneakygrounditems.commerce.PriceFormat
import com.sneakyeconomy.api.money.Unit as CoinUnit
import com.sneakyitems.api.SneakyItemsAPI
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

/**
 * A Price Gun's mode, a price for each unit it types prices in (a count of gold, silver or pennies), and whether that
 * price is for the whole stack or each item ([basis]). A unit is only how a price is typed: a shot sells for the price
 * in base units of the economy's coin. Stored on the gun itself (per-copy PDC, kept by SneakyItems rebuilds), so handing
 * a gun to someone hands over its settings. A gun without them uses the defaults.
 */
internal data class PriceGunSettings(
    val mode: PriceGunMode = PriceGunMode.GOLD,
    /** By unit id. */
    val prices: Map<String, Int> = emptyMap(),
    val basis: PriceBasis = PriceBasis.STACK,
) {
    fun price(unitId: String): Int = prices[unitId] ?: DEFAULT_PRICE

    /** What a shot charges for a stack of [amount], in base units: the price, times [amount] when it is per item. */
    fun saleTotal(unit: CoinUnit, amount: Int): Long {
        val stack = price(unit.id()).toLong() * unit.value()
        return if (basis == PriceBasis.EACH) stack * amount.coerceAtLeast(1) else stack
    }

    /** The price as the gun shows it: `5 Gold`, or `5 Gold each` when it is per item. Empty for a lock mode. */
    fun priceText(mode: PriceGunMode): String {
        val unit = mode.unit ?: return ""
        return "${PriceFormat.format(price(unit))} ${mode.label}" + if (basis == PriceBasis.EACH) " each" else ""
    }

    fun withMode(mode: PriceGunMode) = copy(mode = mode)

    fun withBasis(basis: PriceBasis) = copy(basis = basis)

    /**
     * Takes the price of a sale of [amount] items for [total] base units, in the largest of [units] (the gun's units,
     * largest first) that it is a whole number of, and selects that unit's mode. A per-item gun takes the price of one
     * item when the total divides evenly; otherwise it takes the total and switches to per stack, so a shot reproduces
     * it exactly. Null when no unit fits.
     */
    fun copySale(units: List<CoinUnit>, total: Long, amount: Int): PriceGunSettings? {
        val count = amount.coerceAtLeast(1)
        val each = basis == PriceBasis.EACH && total % count == 0L
        val price = if (each) total / count else total
        val unit = units.firstOrNull { price % it.value() == 0L && price / it.value() in MIN_PRICE..maxCount(it) } ?: return null
        val mode = PriceGunMode.forUnit(unit.id()) ?: return null
        val copied = withMode(mode).withPrice(unit, price / unit.value())
        return if (each) copied else copied.withBasis(PriceBasis.STACK)
    }

    fun withPrice(unit: CoinUnit, count: Long) = copy(prices = prices + (unit.id() to clampPrice(unit, count)))

    /** Writes these settings onto [gun]; returns false when the stack can't hold data. */
    fun writeTo(gun: ItemStack): Boolean = gun.editPersistentDataContainer { pdc ->
        pdc.set(MODE_KEY, PersistentDataType.STRING, mode.id)
        pdc.set(BASIS_KEY, PersistentDataType.STRING, basis.id)
        for ((unit, price) in prices) pdc.set(priceKey(unit), PersistentDataType.INTEGER, price)
    }

    companion object {
        const val DEFAULT_PRICE = 5
        const val MIN_PRICE = 1
        val MODE_KEY = NamespacedKey("sneakygrounditems", "pricegun_mode")
        val BASIS_KEY = NamespacedKey("sneakygrounditems", "pricegun_basis")

        fun priceKey(unitId: String) = NamespacedKey("sneakygrounditems", "pricegun_price_$unitId")

        /** The most of [unit] a gun can price a stack at: the sell limit, and what the gun's whole-number field holds. */
        fun maxCount(unit: CoinUnit): Int = (Constants.MAX_SELL_PRICE / unit.value()).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

        fun of(gun: ItemStack): PriceGunSettings {
            val pdc = gun.persistentDataContainer
            val mode = pdc.get(MODE_KEY, PersistentDataType.STRING)?.let(PriceGunMode::fromId) ?: PriceGunMode.GOLD
            val prices = PriceGunMode.entries.mapNotNull { it.unit }.mapNotNull { unit ->
                pdc.get(priceKey(unit), PersistentDataType.INTEGER)?.let { unit to it.coerceAtLeast(MIN_PRICE) }
            }.toMap()
            val basis = pdc.get(BASIS_KEY, PersistentDataType.STRING)?.let(PriceBasis::fromId) ?: PriceBasis.STACK
            return PriceGunSettings(mode, prices, basis)
        }

        /** The Price Gun in [slot] of the player's inventory, or null when that slot holds something else now. */
        fun gunAt(player: Player, slot: Int): ItemStack? =
            player.inventory.getItem(slot)?.takeIf { SneakyItemsAPI.isItem(it, PriceGunService.ITEM_ID) }

        /** Applies [change] to the settings of the gun in [slot]; null when the gun is no longer there. */
        fun update(player: Player, slot: Int, change: (PriceGunSettings) -> PriceGunSettings): PriceGunSettings? {
            val gun = gunAt(player, slot)?.clone() ?: return null
            val settings = change(of(gun))
            settings.writeTo(gun)
            refreshLore(gun, settings)
            player.inventory.setItem(slot, gun)
            return settings
        }

        /**
         * Splits an over-stacked gun in [slot] into single guns. Old single-mode guns stacked to 99; converted stacks
         * keep their amount although the Price Gun stacks to 1. Extras go to free slots or drop at the player's feet.
         */
        fun unstack(player: Player, slot: Int) {
            val gun = gunAt(player, slot) ?: return
            if (gun.amount <= 1) return
            val extra = gun.clone().apply { amount = 1 }
            val count = gun.amount - 1
            player.inventory.setItem(slot, gun.clone().apply { amount = 1 })
            repeat(count) {
                player.inventory.addItem(extra.clone()).values.forEach { player.world.dropItem(player.location, it) }
            }
        }

        /** Rewrites [gun]'s lore from the current definition and [settings]; leaves it alone if the definition is gone. */
        private fun refreshLore(gun: ItemStack, settings: PriceGunSettings) {
            val definitionLore = SneakyItemsAPI.getItemStack(PriceGunService.ITEM_ID)?.lore() ?: return
            gun.lore(PriceGunLore.build(definitionLore, settings))
        }

        /** Sale prices start at 1 of a unit and stop at the sell limit. */
        fun clampPrice(unit: CoinUnit, count: Long): Int = count.coerceIn(MIN_PRICE.toLong(), maxCount(unit).toLong()).toInt()
    }
}
