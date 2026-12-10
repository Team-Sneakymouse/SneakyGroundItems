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
 * Logs, once per server run, each sale, payment or stolen item priced in diamond or mythril as it is seen (chunk load).
 * The economy does not know those units, so such an item cannot be bought or collected; it stays as it is.
 * SOLD OUT signs are left out: they hold no money.
 */
internal class RetiredPriceLog(
    private val logger: Logger,
    private val persistence: PersistenceService,
    private val money: GroundItemMoney,
) {
    private val logged = mutableSetOf<UUID>()

    fun seen(entities: Collection<Entity>) {
        for (entity in entities) {
            if (entity is ItemDisplay && persistence.isGroundItemDisplay(entity)) seen(entity)
        }
    }

    fun seen(display: ItemDisplay) {
        val state = persistence.getGroundItemState(display)
        // A SOLD OUT sign holds no money and is never bought or collected; clicking one in such a coin takes it down.
        if (state == GroundItemState.NORMAL || state == GroundItemState.SOLD_OUT) return
        val stored = persistence.getStoredPrice(display) as? StoredPrice.Coins ?: return
        if (!money.isRetired(stored) || !logged.add(display.uniqueId)) return
        logger.warning(
            "Ground item ${display.uniqueId} (${state.id}) at ${display.location} is priced in ${stored.count} ${stored.unit}, " +
                "which the economy does not know. It stays where it is and cannot be bought or collected.",
        )
    }
}
