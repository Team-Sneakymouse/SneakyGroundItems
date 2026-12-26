package com.danidipp.sneakygrounditems.bootstrap

import com.danidipp.sneakygrounditems.SneakyGroundItems
import com.danidipp.sneakygrounditems.command.Command
import com.danidipp.sneakygrounditems.display.ModelHeights
import com.danidipp.sneakygrounditems.display.labels.GroundItemLabels
import com.danidipp.sneakygrounditems.interaction.GroundItemChunkListener
import com.danidipp.sneakygrounditems.interaction.GroundItemInteractionListener
import com.danidipp.sneakygrounditems.interaction.GroundItemInventoryListener
import com.danidipp.sneakygrounditems.pricegun.BankerGunService
import com.danidipp.sneakygrounditems.pricegun.PriceGunListener
import com.danidipp.sneakygrounditems.pricegun.PriceGunService
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import org.bukkit.Bukkit

internal class GroundItemPluginBootstrap(
    private val plugin: SneakyGroundItems,
) {
    fun enable(): AutoCloseable {
        val context = GroundItemPluginContext.create(plugin)

        context.displayService.processLoadedChunks()
        // Items priced in diamond or mythril are logged as they are seen.
        for (world in Bukkit.getWorlds()) {
            for (chunk in world.loadedChunks) context.retiredPrices.seen(chunk.entities.asList())
        }

        plugin.lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS) { event ->
            event.registrar().register(
                Command(
                    persistence = context.persistence,
                    lookupService = context.lookupService,
                    interactionService = context.interactionService,
                    theftService = context.theftService,
                    migrationService = context.migrationService,
                    lockService = context.lockService,
                ).build(),
                "Manage placed ground items",
            )
        }

        Bukkit.getPluginManager().registerEvents(GroundItemInteractionListener(context.interactionService), plugin)
        Bukkit.getPluginManager().registerEvents(GroundItemInventoryListener(context.commerceService), plugin)
        Bukkit.getPluginManager().registerEvents(GroundItemChunkListener(context.displayService, context.retiredPrices), plugin)
        // Model heights come from CraftEngine's resource folders; re-read (changed files only) every few minutes
        // so items from a newly activated pack get their label lifted without a restart.
        val heights = ModelHeights(plugin.dataFolder.toPath().resolveSibling("CraftEngine").resolve("resources"), plugin.logger)
        val heightsTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, Runnable {
            try {
                heights.refresh()
            } catch (failed: Exception) {
                plugin.logger.warning("Could not read model heights for ground-item labels: $failed")
            }
        }, 20L, HEIGHTS_REFRESH_TICKS)
        val labels = GroundItemLabels.create(plugin, context.persistence, context.placementService, context.money, heights, plugin.probe)
        labels.start()

        val priceGun = PriceGunService(
            plugin = plugin,
            persistence = context.persistence,
            lookupService = context.lookupService,
            commerceService = context.commerceService,
            lockService = context.lockService,
            money = context.money,
        )
        val bankerGun = BankerGunService(
            plugin = plugin,
            persistence = context.persistence,
            lookupService = context.lookupService,
            commerceService = context.commerceService,
        )
        Bukkit.getPluginManager().registerEvents(PriceGunListener(plugin, priceGun, bankerGun), plugin)
        priceGun.start()
        bankerGun.start()

        return AutoCloseable {
            bankerGun.close()
            priceGun.close()
            labels.close()
            heightsTask.cancel()
        }
    }

    private companion object {
        const val HEIGHTS_REFRESH_TICKS = 5L * 60 * 20
    }
}
