package com.danidipp.sneakygrounditems.interaction

import com.danidipp.sneakygrounditems.display.GroundItemDisplayService
import com.danidipp.sneakygrounditems.migration.LegacyPriceService
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.world.EntitiesLoadEvent

internal class GroundItemChunkListener(
    private val displayService: GroundItemDisplayService,
    private val legacyPrices: LegacyPriceService,
) : Listener {
    @EventHandler
    fun onEntitiesLoad(event: EntitiesLoadEvent) {
        displayService.processEntities(event.entities)
        legacyPrices.seen(event.entities)
    }
}
