package com.danidipp.sneakygrounditems.pricegun

import com.danidipp.sneakygrounditems.commerce.GroundItemCommerceService
import com.danidipp.sneakygrounditems.commerce.PriceFormat
import com.danidipp.sneakygrounditems.config.Constants
import com.danidipp.sneakygrounditems.interaction.GroundItemLookupService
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
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.util.UUID

/**
 * The Banker Price Gun (`item-pricegun-banker`): a banker sells for winnings (SneakyEconomy statement 101). Right-click
 * puts the ground item you look at up for sale at the gun's price in gold of a winnings account, under the same plot
 * rules as the Price Gun; Shift+F on a winnings sale copies its account and price; F opens [BankerGunDialog]. While
 * held, the action bar shows the price. Settings live on each gun ([BankerGunSettings]). It only sells: no lock modes.
 */
internal class BankerGunService(
    private val plugin: Plugin,
    private val persistence: PersistenceService,
    private val lookupService: GroundItemLookupService,
    private val commerceService: GroundItemCommerceService,
) : AutoCloseable {
    private val lastShotAt = HashMap<UUID, Long>()
    /** Until when the action bar shows a shot's result instead of the held-gun status. */
    private val feedbackUntil = HashMap<UUID, Long>()
    private var watch: ItemWatch? = null

    fun start() {
        watch = SneakyItemsAPI.whileHolding(
            plugin, ITEM_ID, HeldSlot.MAIN_HAND, STATUS_INTERVAL_TICKS, ::showStatus,
            PlayerTimerOptions.builder().label("sneakygrounditems:pricegun-banker-status").build(),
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

    /** Fires the gun in the player's main hand: sells the aimed-at ground item for the gun's winnings price. */
    fun fire(player: Player) {
        if (!offCooldown(player)) return
        val gun = BankerGunSettings.gunAt(player, player.inventory.heldItemSlot) ?: return
        val settings = BankerGunSettings.of(gun)
        val display = lookupService.findLookedAtGroundItem(player, Constants.PRICE_GUN_RANGE)
        if (display == null) {
            PriceGunEffects.shot(plugin, player, LOOK, PriceGunEffects.missPoint(player), PriceGunEffects.Impact.FIZZLE)
            return
        }
        val amount = display.itemStack.amount
        val price = settings.salePrice(amount)
        val (impact, message) = if (price.count > Constants.MAX_SELL_PRICE) {
            PriceGunEffects.Impact.FIZZLE to Component.text(
                "$amount × ${settings.priceText().removeSuffix(" each")} is over the ${PriceFormat.format(Constants.MAX_SELL_PRICE)} limit",
                NamedTextColor.RED,
            )
        } else {
            val result = commerceService.sellGroundItem(player, display, price)
            (if (result.success) PriceGunEffects.Impact.HIT else PriceGunEffects.Impact.FIZZLE) to result.message
        }
        PriceGunEffects.shot(plugin, player, LOOK, display.location, impact)
        if (message != null) feedback(player, message)
    }

    fun openMenu(player: Player) {
        BankerGunDialog.show(player, player.inventory.heldItemSlot) { who, settings ->
            feedback(who, Component.text("Banker Price Gun: ", NamedTextColor.GRAY).append(Component.text(settings.priceText(), NamedTextColor.YELLOW)))
        }
    }

    /** Copies the account and price of the winnings sale the player aims at into the gun in their main hand. */
    fun copyPrice(player: Player) {
        if (!offCooldown(player)) return
        val gunSlot = player.inventory.heldItemSlot
        BankerGunSettings.gunAt(player, gunSlot) ?: return
        val display = lookupService.findLookedAtGroundItem(player, Constants.PRICE_GUN_RANGE)
            ?.takeIf { persistence.getGroundItemState(it) == GroundItemState.SALE }
        val sale = display?.let(persistence::getStoredPrice) as? StoredPrice.Winnings
        val stored = sale?.let { price -> BankerGunSettings.update(player, gunSlot) { it.copySale(price, display.itemStack.amount) } }
        if (display == null || stored == null) {
            PriceGunEffects.shot(plugin, player, LOOK, display?.location ?: PriceGunEffects.missPoint(player), PriceGunEffects.Impact.FIZZLE)
            feedback(player, Component.text("Aim at an item for sale in winnings to copy its price", NamedTextColor.GRAY))
            return
        }
        PriceGunEffects.sample(plugin, player, LOOK, display.location)
        feedback(player, Component.text("Copied price: ", NamedTextColor.GRAY).append(Component.text(stored.priceText(), NamedTextColor.YELLOW)))
    }

    private fun offCooldown(player: Player): Boolean {
        val now = System.currentTimeMillis()
        if (now - (lastShotAt[player.uniqueId] ?: 0L) < SHOT_COOLDOWN_MS) return false
        lastShotAt[player.uniqueId] = now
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
        val settings = BankerGunSettings.of(player.inventory.itemInMainHand)
        player.sendActionBar(
            Component.text("Banker Price Gun", NamedTextColor.LIGHT_PURPLE)
                .append(Component.text(" · ", NamedTextColor.DARK_GRAY))
                .append(Component.text(settings.priceText(), NamedTextColor.YELLOW)),
        )
    }

    companion object {
        const val ITEM_ID = "item-pricegun-banker"
        /** Beams, sounds and the coin burst of the Price Gun's Gold mode: a winnings sale pays out in gold. */
        private val LOOK = PriceGunMode.GOLD
        private const val SHOT_COOLDOWN_MS = 200L
        private const val FEEDBACK_HOLD_MS = 2_500L
        private const val STATUS_INTERVAL_TICKS = 20
    }
}
