package com.danidipp.sneakygrounditems.display

import com.danidipp.sneakygrounditems.commerce.CoinModels
import com.danidipp.sneakygrounditems.commerce.GroundItemCommerceService
import com.danidipp.sneakygrounditems.commerce.GroundItemTheftService
import com.danidipp.sneakygrounditems.integration.magicspells.GroundItemMetadataService
import com.danidipp.sneakygrounditems.lock.LockService
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import org.bukkit.Bukkit
import org.bukkit.Chunk
import org.bukkit.NamespacedKey
import org.bukkit.block.BlockFace
import org.bukkit.entity.Entity
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.TextDisplay

/** Owns real item changes. Derived labels never participate in these operations. */
internal class GroundItemDisplayService(
    private val persistence: PersistenceService,
    private val lockService: LockService,
    private val placementService: PlacementService,
    private val metadataService: GroundItemMetadataService,
    private val displayLook: DisplayLook = PaperDisplayLook,
) {
    fun processLoadedChunks() {
        for (world in Bukkit.getWorlds()) {
            for (chunk in world.loadedChunks) processChunk(chunk)
        }
    }

    fun processChunk(chunk: Chunk) = processEntities(chunk.entities.asList())

    fun processEntities(entities: List<Entity>) {
        val now = System.currentTimeMillis()
        for (entity in entities) {
            when {
                entity is TextDisplay && persistence.isGroundItemText(entity) -> persistence.removeTextDisplay(entity)
                entity is ItemDisplay && persistence.isGroundItemDisplay(entity) -> {
                    // Old companion references are migration data, never live ownership.
                    persistence.setPartnerUuid(entity, null)
                    if (metadataService.isExpired(entity.itemStack, now)) {
                        persistence.removeDisplay(entity)
                        continue
                    }
                    // Items placed before 2026-11-20 saved view range 0.15; every ground item now uses the default.
                    if (entity.viewRange != DEFAULT_VIEW_RANGE) entity.viewRange = DEFAULT_VIEW_RANGE
                    lockService.clearExpiredTemporaryLock(entity)
                    lockService.clearInvalidPlotLock(entity)
                    when (persistence.getGroundItemState(entity)) {
                        GroundItemState.NORMAL -> normalizeDisplay(entity)
                        GroundItemState.SALE -> prepareSaleDisplay(entity)
                        GroundItemState.PAYMENT, GroundItemState.STOLEN, GroundItemState.SOLD_OUT -> {
                            refreshCommerceLook(entity)
                            ensureDisplayFace(entity)
                        }
                    }
                }
            }
        }
    }

    fun normalizeDisplay(display: ItemDisplay) {
        persistence.clearCommerceData(display)
        fit(display, placementService.scaleForStack(display.itemStack))
    }

    fun prepareSaleDisplay(display: ItemDisplay) {
        ensureDisplayFace(display)
        fit(display, placementService.minimumScaleForStack(display.itemStack))
    }

    /** The size, and standing or lying as the item does now (it may have been put down before it could stand). */
    private fun fit(display: ItemDisplay, scale: Float) {
        val before = display.transformation
        val sized = if (placementService.displayScale(display) == scale) before
            else placementService.rescaleTransformation(before, scale)
        val posed = sized.posedFor(display.itemStack)
        if (posed !== before) display.transformation = posed
    }

    /**
     * Payment and stolen displays saved before the item_model migration still carry a rabbit foot with
     * legacy custom model data, which the pack no longer maps. Their stack is display-only, so swap it.
     */
    private fun refreshCommerceLook(display: ItemDisplay) {
        val model = expectedCommerceModel(display) ?: return
        if (displayLook.modelOf(display.itemStack)?.asString() == model.asString()) return
        display.setItemStack(displayLook.stackWithModel(model))
    }

    private fun expectedCommerceModel(display: ItemDisplay): NamespacedKey? = when (persistence.getGroundItemState(display)) {
        GroundItemState.PAYMENT -> persistence.getStoredPrice(display)?.let(CoinModels::forPrice)
        GroundItemState.STOLEN -> GroundItemTheftService.STOLEN_ITEM_NOTICE_MODEL
        GroundItemState.SOLD_OUT -> GroundItemCommerceService.SOLD_OUT_SIGN_MODEL
        else -> null
    }

    fun ensureDisplayFace(display: ItemDisplay): BlockFace {
        persistence.getFace(display)?.let { return it }
        return placementService.deriveFace(display).also { persistence.setFace(display, it) }
    }

    fun removeDisplay(display: ItemDisplay) {
        // Remove a still-loaded legacy companion until all chunks have migrated.
        persistence.getPartnerUuid(display)?.let(persistence::resolveTextDisplay)
            ?.takeIf { persistence.isGroundItemText(it) && persistence.getPartnerUuid(it) == display.uniqueId }
            ?.let(persistence::removeTextDisplay)
        persistence.removeDisplay(display)
    }

    private companion object {
        /** Minecraft's own default for displays. */
        const val DEFAULT_VIEW_RANGE = 1.0f
    }
}
