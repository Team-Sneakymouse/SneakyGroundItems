package com.danidipp.sneakygrounditems.pricegun

import com.danidipp.sneakygrounditems.commerce.PriceFormat
import com.danidipp.sneakygrounditems.commerce.GroundItemCommerceService
import com.danidipp.sneakygrounditems.commerce.GroundItemMoney
import com.danidipp.sneakygrounditems.config.Constants
import com.danidipp.sneakygrounditems.interaction.GroundItemLookupService
import com.danidipp.sneakygrounditems.lock.LockService
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import com.sneakyitems.api.HeldSlot
import com.sneakyitems.api.ItemWatch
import com.sneakyitems.api.SneakyItemsAPI
import com.sneakyitems.api.WatchMembership
import com.sneakyutils.triggers.PlayerTimerOptions
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.util.UUID

/**
 * The Price Gun (`item-pricegun`): right-click fires the selected mode at the ground item you look at, up to
 * [Constants.PRICE_GUN_RANGE] blocks away; Shift+F on an item for sale copies its price into the gun; F opens
 * [PriceGunMenu]. While held, the action bar shows the mode and price. Settings live on each gun ([PriceGunSettings]).
 */
internal class PriceGunService(
    private val plugin: Plugin,
    private val persistence: PersistenceService,
    private val lookupService: GroundItemLookupService,
    private val commerceService: GroundItemCommerceService,
    private val lockService: LockService,
    private val money: GroundItemMoney,
    val menu: PriceGunMenu = PriceGunMenu(money.coin),
) : AutoCloseable {
    private val lastShotAt = HashMap<UUID, Long>()
    /** Until when the action bar shows a shot's result instead of the held-gun status. */
    private val feedbackUntil = HashMap<UUID, Long>()
    private var watch: ItemWatch? = null

    fun start() {
        watch = SneakyItemsAPI.whileHolding(
            plugin, ITEM_ID, HeldSlot.MAIN_HAND, STATUS_INTERVAL_TICKS, ::showStatus,
            PlayerTimerOptions.builder().label("sneakygrounditems:pricegun-status").build(),
            object : WatchMembership {
                override fun entered(player: Player) = showStatus(player)

                override fun left(player: Player) {
                    feedbackUntil.remove(player.uniqueId)
                    lastShotAt.remove(player.uniqueId)
                }
            },
        )
    }

    override fun close() {
        watch?.close()
        watch = null
        lastShotAt.clear()
        feedbackUntil.clear()
    }

    /** Fires the gun in the player's main hand. */
    fun fire(player: Player) {
        if (!offCooldown(player)) return
        val gunSlot = player.inventory.heldItemSlot
        PriceGunSettings.unstack(player, gunSlot)
        val gun = PriceGunSettings.gunAt(player, gunSlot) ?: return
        val settings = PriceGunSettings.of(gun)
        val mode = settings.mode
        val display = lookupService.findLookedAtGroundItem(player, Constants.PRICE_GUN_RANGE)
        if (display == null) {
            PriceGunEffects.shot(plugin, player, mode, PriceGunEffects.missPoint(player), PriceGunEffects.Impact.FIZZLE)
            return
        }

        val unit = mode.unit?.let { money.coin.unit(it).orElse(null) }
        val (impact, message) = when {
            mode.unit != null && unit == null ->
                PriceGunEffects.Impact.FIZZLE to Component.text("The economy has no ${mode.label} coin", NamedTextColor.RED)

            unit == null -> {
                val forSale = persistence.getGroundItemState(display) == GroundItemState.SALE
                val result = when {
                    forSale && mode != PriceGunMode.LOCK ->
                        commerceService.takeOffSale(player, display, showoff = mode == PriceGunMode.SHOWOFF)
                    mode == PriceGunMode.UNLOCK -> lockService.unlock(player, display)
                    else -> lockService.lock(player, display, showoff = mode == PriceGunMode.SHOWOFF)
                }
                val impact = when (result.outcome) {
                    LockService.Outcome.CHANGED -> PriceGunEffects.Impact.HIT
                    LockService.Outcome.UNCHANGED -> PriceGunEffects.Impact.UNCHANGED
                    LockService.Outcome.DENIED -> PriceGunEffects.Impact.FIZZLE
                }
                impact to result.message
            }

            else -> {
                val amount = display.itemStack.amount
                // The limit is a count of the unit the price is set in, as when a price was a count of one currency.
                if (settings.saleCount(unit.id(), amount) > Constants.MAX_SELL_PRICE) {
                    PriceGunEffects.Impact.FIZZLE to Component.text(
                        "$amount × ${settings.priceText(mode).removeSuffix(" each")} is over the " +
                            "${PriceFormat.format(Constants.MAX_SELL_PRICE)} limit",
                        NamedTextColor.RED,
                    )
                } else {
                    val result = commerceService.sellGroundItem(player, display, StoredPrice.Coins(unit.id(), settings.saleCount(unit.id(), amount)))
                    (if (result.success) PriceGunEffects.Impact.HIT else PriceGunEffects.Impact.FIZZLE) to result.message
                }
            }
        }
        PriceGunEffects.shot(plugin, player, mode, display.location, impact)
        if (message != null) feedback(player, message)
    }

    fun openMenu(player: Player) {
        PriceGunSettings.unstack(player, player.inventory.heldItemSlot)
        menu.open(player, player.inventory.heldItemSlot)
    }

    /** Copies the price and currency of the sale item the player aims at into the gun in their main hand. */
    fun copyPrice(player: Player) {
        if (!offCooldown(player)) return
        val gunSlot = player.inventory.heldItemSlot
        PriceGunSettings.unstack(player, gunSlot)
        val gun = PriceGunSettings.gunAt(player, gunSlot) ?: return
        val display = lookupService.findLookedAtGroundItem(player, Constants.PRICE_GUN_RANGE)
            ?.takeIf { persistence.getGroundItemState(it) == GroundItemState.SALE }
        if (display == null || !sample(player, gunSlot, display)) {
            val mode = PriceGunSettings.of(gun).mode
            PriceGunEffects.shot(plugin, player, mode, display?.location ?: PriceGunEffects.missPoint(player), PriceGunEffects.Impact.FIZZLE)
            val winnings = display?.let(persistence::getStoredPrice) as? StoredPrice.Winnings
            feedback(
                player,
                if (winnings == null) Component.text("Aim at an item for sale to copy its price", NamedTextColor.GRAY)
                else Component.text("That item is priced in ${PriceFormat.name(winnings)}; only a Banker Price Gun copies it", NamedTextColor.GRAY),
            )
        }
    }

    private fun offCooldown(player: Player): Boolean {
        val now = System.currentTimeMillis()
        if (now - (lastShotAt[player.uniqueId] ?: 0L) < SHOT_COOLDOWN_MS) return false
        lastShotAt[player.uniqueId] = now
        return true
    }

    /**
     * Copies a sale item's price into the gun: the coin it was set in and its count. False when the item's price can't
     * be read or is in a coin the gun has no mode for.
     */
    private fun sample(player: Player, gunSlot: Int, display: ItemDisplay): Boolean {
        val price = persistence.getStoredPrice(display) as? StoredPrice.Coins ?: return false
        val mode = PriceGunMode.forUnit(price.unit) ?: return false
        val amount = display.itemStack.amount
        val stored = PriceGunSettings.update(player, gunSlot) { it.withMode(mode).copySale(price.unit, price.count, amount) }
            ?: return false
        PriceGunEffects.sample(plugin, player, mode, display.location)
        feedback(
            player,
            Component.text("Copied price: ", NamedTextColor.GRAY)
                .append(Component.text(stored.priceText(mode), NamedTextColor.YELLOW)),
        )
        return true
    }

    private fun feedback(player: Player, message: Component) {
        feedbackUntil[player.uniqueId] = System.currentTimeMillis() + FEEDBACK_HOLD_MS
        player.sendActionBar(message)
    }

    private fun showStatus(player: Player) {
        val until = feedbackUntil[player.uniqueId]
        if (until != null) {
            if (System.currentTimeMillis() < until) return
            feedbackUntil.remove(player.uniqueId)
        }
        player.sendActionBar(status(player))
    }

    private fun status(player: Player): Component {
        val settings = PriceGunSettings.of(player.inventory.itemInMainHand)
        val mode = settings.mode
        val label = Component.text("Price Gun: ", NamedTextColor.GRAY).append(Component.text(mode.label, mode.color))
        if (mode.unit == null) return label
        return label
            .append(Component.text(" · ", NamedTextColor.DARK_GRAY))
            .append(Component.text(settings.priceText(mode), NamedTextColor.YELLOW))
    }

    companion object {
        const val ITEM_ID = "item-pricegun"
        private const val SHOT_COOLDOWN_MS = 200L
        private const val FEEDBACK_HOLD_MS = 2_500L
        private const val STATUS_INTERVAL_TICKS = 20
    }
}
