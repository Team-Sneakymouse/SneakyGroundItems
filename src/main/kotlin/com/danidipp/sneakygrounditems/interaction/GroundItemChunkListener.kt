package com.danidipp.sneakygrounditems.interaction

import com.danidipp.sneakygrounditems.display.GroundItemDisplayService
import com.danidipp.sneakygrounditems.migration.RetiredPriceLog
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.world.EntitiesLoadEvent

internal class GroundItemChunkListener(
    private val displayService: GroundItemDisplayService,
    private val retiredPrices: RetiredPriceLog,
) : Listener {
    @EventHandler
    fun onEntitiesLoad(event: EntitiesLoadEvent) {
        displayService.processEntities(event.entities)
        retiredPrices.seen(event.entities)
    }
}
