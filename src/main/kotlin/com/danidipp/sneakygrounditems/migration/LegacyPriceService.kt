package com.danidipp.sneakygrounditems.migration

import com.danidipp.sneakygrounditems.commerce.GroundItemMoney
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import com.sneakyeconomy.api.Posted
import org.bukkit.entity.Entity
import org.bukkit.entity.ItemDisplay
import java.util.UUID
import java.util.logging.Logger

/**
 * Ground items priced before the economy, as they are seen (chunk load, click). Nothing here writes to a display, so
 * the old plugin finds every display from before the cutover as it left it. A price is a coin and a count before the
 * economy and since; only a payment display without [PersistenceService.isPaidIntoEconomy] has money to move in.
 *
 * - A payment display priced in penny, silver or gold holds money that is in no account. Its amount moves into its
 *   account by a transfer keyed with the display's UUID from `world/sneakygrounditems:migration`, sent on every sighting
 *   while the display keeps its old price: the economy answers `Done` once and `Repeat` after that, in this server run
 *   or any later one. Whether it moved is that answer, remembered for this server run only; the display keeps its old
 *   keys until a plot member collects it.
 * - A sale, payment or stolen item priced in diamond or mythril stays as it is. The economy does not know those units,
 *   so it cannot be bought or collected; it is logged once per server run.
 */
internal class LegacyPriceService(
    private val logger: Logger,
    private val persistence: PersistenceService,
    private val money: GroundItemMoney,
) {
    /** Displays whose transfer was sent and not answered yet. */
    private val moving = mutableSetOf<UUID>()
    /** Displays whose money the economy holds: answered `Done` or `Repeat` in this server run (or nothing to move). */
    private val answered = mutableSetOf<UUID>()
    private val logged = mutableSetOf<UUID>()

    fun seen(entities: Collection<Entity>) {
        if (!money.ready) return
        for (entity in entities) {
            if (entity is ItemDisplay && persistence.isGroundItemDisplay(entity)) seen(entity)
        }
    }

    fun seen(display: ItemDisplay) {
        val state = persistence.getGroundItemState(display)
        if (state == GroundItemState.NORMAL) return
        val stored = persistence.getStoredPrice(display) as? StoredPrice.Coins ?: return
        val amount = money.price(stored)
        if (amount == null) {
            if (logged.add(display.uniqueId)) {
                logger.warning(
                    "Ground item ${display.uniqueId} (${state.id}) at ${display.location} is priced in ${stored.count} ${stored.unit}, " +
                        "which the economy does not know. It stays where it is and cannot be bought or collected.",
                )
            }
            return
        }
        if (state != GroundItemState.PAYMENT || !isFromBeforeTheEconomy(display) || !money.ready) return
        val uuid = display.uniqueId
        if (uuid in answered || uuid in moving) return
        if (!amount.isPositive) {
            answered += uuid
            return
        }
        moving += uuid
        val sent = try {
            money.moveIn(uuid, amount)
        } catch (thrown: RuntimeException) {
            moving -= uuid
            logger.warning("Could not move the ${stored.count} ${stored.unit} of payment display $uuid into the economy ($thrown)")
            return
        }
        sent.whenComplete { posted, error ->
            moving -= uuid
            if (posted is Posted.Done || posted is Posted.Repeat) {
                answered += uuid
            } else {
                logger.warning("Could not move the ${stored.count} ${stored.unit} of payment display $uuid into the economy (${error ?: posted}); it is tried again when the display is seen again.")
            }
        }
    }

    /**
     * Whether the display is a payment from before the economy whose money the economy has not confirmed in this server
     * run: on its way, refused, or not sent yet. Collecting waits for it.
     */
    fun isMoving(display: ItemDisplay): Boolean =
        persistence.getGroundItemState(display) == GroundItemState.PAYMENT &&
            persistence.getStoredPrice(display) is StoredPrice.Coins &&
            isFromBeforeTheEconomy(display) &&
            display.uniqueId !in answered

    /**
     * A payment display priced in coins is from before the economy unless its buyer paid into its account, which a
     * purchase since the economy writes on it ([PersistenceService.isPaidIntoEconomy]). Its price keys alone look the
     * same either way, as do a sale's, which holds no money.
     */
    private fun isFromBeforeTheEconomy(display: ItemDisplay): Boolean = !persistence.isPaidIntoEconomy(display)
}
