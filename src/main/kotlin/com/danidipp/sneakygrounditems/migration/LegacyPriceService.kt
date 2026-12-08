package com.danidipp.sneakygrounditems.migration

import com.danidipp.sneakygrounditems.commerce.GroundItemMoney
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import org.bukkit.entity.Entity
import org.bukkit.entity.ItemDisplay
import java.util.UUID
import java.util.logging.Logger

/**
 * Ground items priced before the economy, as they are seen (chunk load, click).
 *
 * - A payment display priced in penny, silver or gold holds money that is in no account. Its amount moves into its
 *   account once, by a transfer keyed with the display's UUID from `world/sneakygrounditems:migration`; when the economy
 *   has it, the display's price is rewritten as a base amount, which marks it as moved. Seeing it again before then
 *   sends the same transfer again, which moves nothing.
 * - A sale, payment or stolen item priced in diamond or mythril stays as it is. The economy does not know those units,
 *   so it cannot be bought or collected; it is logged once per server run.
 */
internal class LegacyPriceService(
    private val logger: Logger,
    private val persistence: PersistenceService,
    private val money: GroundItemMoney,
) {
    private val moving = mutableSetOf<UUID>()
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
        val stored = persistence.getStoredPrice(display) as? StoredPrice.Legacy ?: return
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
        if (state != GroundItemState.PAYMENT || !money.ready) return
        if (!amount.isPositive) {
            persistence.setStoredPrice(display, StoredPrice.Base(0))
            return
        }
        val uuid = display.uniqueId
        if (!moving.add(uuid)) return
        val sent = try {
            money.moveIn(uuid, amount)
        } catch (thrown: RuntimeException) {
            moving.remove(uuid)
            logger.warning("Could not move the ${stored.count} ${stored.unit} of payment display $uuid into the economy ($thrown)")
            return
        }
        sent.whenComplete { posted, error ->
            moving.remove(uuid)
            if (posted != null && posted.ok()) {
                // A display whose chunk unloaded meanwhile is marked when it is seen again: the transfer then repeats.
                if (display.isValid && persistence.getStoredPrice(display) == stored) {
                    persistence.setStoredPrice(display, StoredPrice.Base(amount.amount()))
                }
            } else {
                logger.warning("Could not move the ${stored.count} ${stored.unit} of payment display $uuid into the economy (${error ?: posted}); it is tried again when the display is seen again.")
            }
        }
    }

    /** Whether the display's money is still on its way into its account (or has not set out yet). */
    fun isMoving(display: ItemDisplay): Boolean =
        display.uniqueId in moving || persistence.getStoredPrice(display) is StoredPrice.Legacy
}
