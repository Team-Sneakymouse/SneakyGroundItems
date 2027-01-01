package com.danidipp.sneakygrounditems.bootstrap

import com.danidipp.sneakygrounditems.SneakyGroundItems
import com.danidipp.sneakygrounditems.commerce.GroundItemMoney
import com.danidipp.sneakygrounditems.commerce.GroundItemCommerceService
import com.danidipp.sneakygrounditems.commerce.GroundItemTheftService
import com.danidipp.sneakygrounditems.display.GroundItemDisplayService
import com.danidipp.sneakygrounditems.display.PlacementService
import com.danidipp.sneakygrounditems.integration.coreprotect.GroundItemAuditService
import com.danidipp.sneakygrounditems.integration.magicspells.GroundItemMetadataService
import com.danidipp.sneakygrounditems.integration.sneakyplots.SneakyPlotsLookup
import com.danidipp.sneakygrounditems.interaction.GroundItemEffectsService
import com.danidipp.sneakygrounditems.interaction.GroundItemInteractionService
import com.danidipp.sneakygrounditems.interaction.GroundItemInventoryService
import com.danidipp.sneakygrounditems.interaction.GroundItemLookupService
import com.danidipp.sneakygrounditems.lock.LockService
import com.danidipp.sneakygrounditems.migration.GroundItemMigrationService
import com.danidipp.sneakygrounditems.migration.RetiredPriceLog
import com.danidipp.sneakygrounditems.model.WinningsAccount
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import com.danidipp.sneakygrounditems.runtime.GroundItemRuntimeStateService
import com.sneakyeconomy.api.SneakyEconomy

internal data class GroundItemPluginContext(
    val persistence: PersistenceService,
    val lockService: LockService,
    val runtimeState: GroundItemRuntimeStateService,
    val metadataService: GroundItemMetadataService,
    val auditService: GroundItemAuditService,
    val inventoryService: GroundItemInventoryService,
    val effectsService: GroundItemEffectsService,
    val placementService: PlacementService,
    val lookupService: GroundItemLookupService,
    val displayService: GroundItemDisplayService,
    val migrationService: GroundItemMigrationService,
    val money: GroundItemMoney,
    val retiredPrices: RetiredPriceLog,
    val commerceService: GroundItemCommerceService,
    val theftService: GroundItemTheftService,
    val interactionService: GroundItemInteractionService,
) {
    companion object {
        /** The economy's coin currency, whose units are penny, silver and gold. */
        private const val COIN = "coin"

        fun create(plugin: SneakyGroundItems): GroundItemPluginContext {
            val persistence = PersistenceService(plugin)
            val lockService = LockService(persistence, SneakyPlotsLookup.createOrNone())
            val runtimeState = GroundItemRuntimeStateService()
            val metadataService = GroundItemMetadataService()
            val auditService = GroundItemAuditService()
            val inventoryService = GroundItemInventoryService()
            val effectsService = GroundItemEffectsService(runtimeState)
            val placementService = PlacementService(persistence, lockService)
            val lookupService = GroundItemLookupService(persistence, lockService, placementService, runtimeState)
            val displayService = GroundItemDisplayService(persistence, lockService, placementService, metadataService)
            val migrationService = GroundItemMigrationService(plugin, persistence)
            val coin = SneakyEconomy.currencies().currency(COIN).orElseThrow { IllegalStateException("the economy has no currency $COIN") }
            val economyNotes = SneakyEconomy.notes()
            val notes = WinningsAccount.entries.associateWith { account ->
                economyNotes.notes(economyNotes.kinds().first { it.id() == account.noteKind }).map { it.itemId() }.toSet()
            }
            val money = GroundItemMoney(SneakyEconomy.books(), SneakyEconomy.counter(), coin, notes)
            val retiredPrices = RetiredPriceLog(plugin.logger, persistence, money)
            val commerceService = GroundItemCommerceService(
                plugin = plugin,
                persistence = persistence,
                lockService = lockService,
                placementService = placementService,
                displayService = displayService,
                money = money,
                retiredPrices = retiredPrices,
                metadataService = metadataService,
                runtimeState = runtimeState,
                inventoryService = inventoryService,
                effectsService = effectsService,
                auditService = auditService,
            )
            val theftService = GroundItemTheftService(
                plugin = plugin,
                persistence = persistence,
                placementService = placementService,
                displayService = displayService,
                metadataService = metadataService,
                lookupService = lookupService,
                runtimeState = runtimeState,
            )
            val interactionService = GroundItemInteractionService(
                plugin = plugin,
                persistence = persistence,
                lockService = lockService,
                placementService = placementService,
                displayService = displayService,
                commerceService = commerceService,
                theftService = theftService,
                metadataService = metadataService,
                lookupService = lookupService,
                runtimeState = runtimeState,
                effectsService = effectsService,
                inventoryService = inventoryService,
                auditService = auditService,
            )

            return GroundItemPluginContext(
                persistence = persistence,
                lockService = lockService,
                runtimeState = runtimeState,
                metadataService = metadataService,
                auditService = auditService,
                inventoryService = inventoryService,
                effectsService = effectsService,
                placementService = placementService,
                lookupService = lookupService,
                displayService = displayService,
                migrationService = migrationService,
                money = money,
                retiredPrices = retiredPrices,
                commerceService = commerceService,
                theftService = theftService,
                interactionService = interactionService,
            )
        }
    }
}
