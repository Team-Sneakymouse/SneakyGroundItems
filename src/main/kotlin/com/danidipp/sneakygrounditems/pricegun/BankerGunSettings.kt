package com.danidipp.sneakygrounditems.pricegun

import com.danidipp.sneakygrounditems.commerce.PriceFormat
import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.model.WinningsAccount
import com.sneakyitems.api.SneakyItemsAPI
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

/**
 * A Banker Price Gun's winnings [account], its [price] (a count of gold of that account) and whether that price is for
 * the whole stack or each item ([basis]). Stored on the gun itself like the Price Gun's settings, so handing a gun to
 * someone hands over its settings. A gun without them sells for 5 Princess Dollars per stack.
 */
internal data class BankerGunSettings(
    val account: WinningsAccount = WinningsAccount.PONY,
    val price: Int = PriceGunSettings.DEFAULT_PRICE,
    val basis: PriceBasis = PriceBasis.STACK,
) {
    /** What a shot sells a stack of [amount] for: the price, times [amount] when it is per item. */
    fun salePrice(amount: Int): StoredPrice.Winnings {
        val stack = price.toLong()
        return StoredPrice.Winnings(account, if (basis == PriceBasis.EACH) stack * amount.coerceAtLeast(1) else stack)
    }

    /** `5 Princess Dollars`, or `5 Princess Dollars each` when it is per item. */
    fun priceText(): String =
        "${PriceFormat.format(price)} ${account.currencyName}" + if (basis == PriceBasis.EACH) " each" else ""

    /**
     * Takes the account and price of a winnings sale of [amount] items. A per-item gun takes the price of one item when
     * the total divides evenly; otherwise it takes the total and switches to per stack, so a shot reproduces it exactly.
     */
    fun copySale(sale: StoredPrice.Winnings, amount: Int): BankerGunSettings {
        val count = amount.coerceAtLeast(1)
        val copied = copy(account = sale.account)
        return if (basis == PriceBasis.EACH && sale.count % count == 0L) copied.copy(price = PriceGunSettings.clampPrice(sale.count / count))
        else copied.copy(price = PriceGunSettings.clampPrice(sale.count), basis = PriceBasis.STACK)
    }

    /** The settings block of the gun's lore. */
    fun loreLines(): List<Component> = listOf(
        Component.text("Price: ", NamedTextColor.GRAY).append(Component.text(priceText(), NamedTextColor.YELLOW)),
        Component.text("Paid from: ", NamedTextColor.GRAY).append(Component.text(account.description, NamedTextColor.LIGHT_PURPLE)),
    ).map { it.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE) }

    /** Writes these settings onto [gun]; returns false when the stack can't hold data. */
    fun writeTo(gun: ItemStack): Boolean = gun.editPersistentDataContainer { pdc ->
        pdc.set(ACCOUNT_KEY, PersistentDataType.STRING, account.id)
        pdc.set(PRICE_KEY, PersistentDataType.INTEGER, price)
        pdc.set(PriceGunSettings.BASIS_KEY, PersistentDataType.STRING, basis.id)
    }

    companion object {
        val ACCOUNT_KEY = NamespacedKey("sneakygrounditems", "pricegun_banker_account")
        val PRICE_KEY = NamespacedKey("sneakygrounditems", "pricegun_banker_price")

        fun of(gun: ItemStack): BankerGunSettings {
            val pdc = gun.persistentDataContainer
            return BankerGunSettings(
                account = pdc.get(ACCOUNT_KEY, PersistentDataType.STRING)?.let(WinningsAccount::fromId) ?: WinningsAccount.PONY,
                price = pdc.get(PRICE_KEY, PersistentDataType.INTEGER)?.let { PriceGunSettings.clampPrice(it.toLong()) }
                    ?: PriceGunSettings.DEFAULT_PRICE,
                basis = pdc.get(PriceGunSettings.BASIS_KEY, PersistentDataType.STRING)?.let(PriceBasis::fromId) ?: PriceBasis.STACK,
            )
        }

        /** The Banker Price Gun in [slot] of the player's inventory, or null when that slot holds something else now. */
        fun gunAt(player: Player, slot: Int): ItemStack? =
            player.inventory.getItem(slot)?.takeIf { SneakyItemsAPI.isItem(it, BankerGunService.ITEM_ID) }

        /** Applies [change] to the settings of the gun in [slot]; null when the gun is no longer there. */
        fun update(player: Player, slot: Int, change: (BankerGunSettings) -> BankerGunSettings): BankerGunSettings? {
            val gun = gunAt(player, slot)?.clone() ?: return null
            val settings = change(of(gun))
            settings.writeTo(gun)
            SneakyItemsAPI.getItemStack(BankerGunService.ITEM_ID)?.lore()?.let { gun.lore(PriceGunLore.build(it, settings.loreLines())) }
            player.inventory.setItem(slot, gun)
            return settings
        }
    }
}
