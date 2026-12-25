package com.danidipp.sneakygrounditems.commerce

import com.danidipp.sneakygrounditems.SneakyGroundItems
import com.danidipp.sneakygrounditems.display.GroundItemDisplayService
import com.danidipp.sneakygrounditems.display.PaperDisplayLook
import com.danidipp.sneakygrounditems.display.PlacementService
import com.danidipp.sneakygrounditems.display.lyingDown
import com.danidipp.sneakygrounditems.display.posedFor
import com.danidipp.sneakygrounditems.integration.magicspells.GroundItemMetadataService
import com.danidipp.sneakygrounditems.integration.magicspells.MagicSpellsCommands
import com.danidipp.sneakygrounditems.interaction.GroundItemLookupService
import com.danidipp.sneakygrounditems.model.GroundItemCommandResult
import com.danidipp.sneakygrounditems.model.GroundItemPolicy
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.model.SaleSnapshot
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import com.danidipp.sneakygrounditems.runtime.GroundItemRuntimeStateService
import com.sneakyitems.api.SneakyItemsAPI
import com.sneakyutils.signals.ChronicleEvent
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.util.Transformation
import org.joml.Quaternionf
import org.joml.Vector3f

internal class GroundItemTheftService(
    private val plugin: SneakyGroundItems,
    private val persistence: PersistenceService,
    private val placementService: PlacementService,
    private val displayService: GroundItemDisplayService,
    private val metadataService: GroundItemMetadataService,
    private val lookupService: GroundItemLookupService,
    private val runtimeState: GroundItemRuntimeStateService,
) {
    fun stealGroundItem(player: Player): GroundItemCommandResult {
        val stolenGoods = createMagicItemStack(STOLEN_GOODS_MAGIC_ITEM_ID)
            ?: return failure("The stolen-goods item is unavailable")
        stolenGoods.amount = 1

        val display = lookupService.findLookedAtGroundItem(player)
            ?: return failure(null)
        val stack = display.itemStack
        val magicItemId = metadataService.getMagicItemId(stack)
        val originalMagicItemResolves = magicItemId != null && createMagicItemStack(magicItemId) != null
        val eligibility = GroundItemPolicy.StealEligibility(
                state = persistence.getGroundItemState(display),
                hasMagicItemId = magicItemId != null,
                magicItemResolves = originalMagicItemResolves,
                hasExpiry = metadataService.hasExpiry(stack),
                isDragonCoinItem = metadataService.isDragonCoinItem(stack),
                hasFullDurability = metadataService.hasFullDurability(stack),
            )
        if (!GroundItemPolicy.canSteal(eligibility)) {
            return failure("That ground item cannot be stolen")
        }
        val resolvedMagicItemId = magicItemId ?: return failure("That ground item cannot be stolen")

        val price = persistence.getStoredPrice(display) ?: return failure("That sale item has incomplete data")
        val displayUuid = display.uniqueId
        if (!runtimeState.tryBeginDisplayResolution(displayUuid)) {
            return failure("That ground item is already being changed")
        }

        try {
            val snapshot = SaleSnapshot(
                magicItemId = resolvedMagicItemId,
                itemAmount = stack.amount,
                price = price,
                originalScale = Vector3f(display.transformation.scale),
            )
            convertToStolen(display, snapshot)
            reportStolen(player, display, snapshot)
            com.danidipp.sneakygrounditems.integration.CardMoves.stolen(player, persistence.getCreatorName(display))

            for (overflow in player.inventory.addItem(stolenGoods).values) {
                player.world.dropItemNaturally(player.location, overflow)
            }
            Bukkit.dispatchCommand(
                Bukkit.getConsoleSender(),
                MagicSpellsCommands.shopliftCost(player.name),
            )
            return GroundItemCommandResult(true, null)
        } finally {
            runtimeState.finishDisplayResolution(displayUuid)
        }
    }

    fun restoreStolenGroundItem(player: Player, display: ItemDisplay) {
        val displayUuid = display.uniqueId
        if (!runtimeState.tryBeginDisplayResolution(displayUuid)) return

        try {
            val snapshot = persistence.getSaleSnapshot(display)
            if (snapshot == null) {
                player.sendMessage("This stolen item has incomplete data")
                return
            }
            val restoredStack = createMagicItemStack(snapshot.magicItemId)
            if (restoredStack == null) {
                player.sendMessage("This stolen item cannot be restored")
                plugin.logger.warning(
                    "Could not restore stolen ground item $displayUuid: unknown MagicItem ${snapshot.magicItemId}",
                )
                return
            }
            restoredStack.amount = snapshot.itemAmount

            restoreSaleDisplay(display, restoredStack, snapshot)

            val command = MagicSpellsCommands.shopliftingNotice(player.name)
            if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command)) {
                plugin.logger.warning("Restored stolen ground item $displayUuid, but console command failed: /$command")
            }
        } finally {
            runtimeState.finishDisplayResolution(displayUuid)
        }
    }

    private fun convertToStolen(display: ItemDisplay, snapshot: SaleSnapshot) {
        display.setItemStack(PaperDisplayLook.stackWithModel(STOLEN_ITEM_NOTICE_MODEL))
        display.transformation = placementService.rescaleTransformation(display.transformation, STOLEN_ITEM_SCALE).lyingDown()
        persistence.setSaleSnapshot(display, snapshot)
        persistence.setGroundItemState(display, GroundItemState.STOLEN)
        displayService.ensureDisplayFace(display)
    }

    private fun restoreSaleDisplay(
        display: ItemDisplay,
        restoredStack: ItemStack,
        snapshot: SaleSnapshot,
    ) {
        display.setItemStack(restoredStack)
        display.transformation = copyTransformation(display.transformation).apply {
            scale.set(snapshot.originalScale)
        }.posedFor(restoredStack)
        persistence.setGroundItemState(display, GroundItemState.SALE)
        persistence.setSaleSnapshot(display, null)
        persistence.setStoredPrice(display, snapshot.price)
    }

    /**
     * The admins' record ([ITEM_STOLEN], README "The admins' record"). The display knows who put the item down only by
     * their Minecraft name then, so the owner is left out when the server no longer knows that name.
     */
    internal fun reportStolen(thief: Player, display: ItemDisplay, snapshot: SaleSnapshot) {
        if (!ChronicleEvent.hasListeners()) return
        val owner = persistence.getCreatorName(display)?.let {
            Bukkit.getPlayerExact(it)?.uniqueId ?: Bukkit.getOfflinePlayerIfCached(it)?.uniqueId
        }
        ChronicleEvent.of(ITEM_STOLEN).actor(thief).targetAccount(owner).thing("item", snapshot.magicItemId)
            .detail("amount", snapshot.itemAmount).at(display.location).fire()
    }

    private fun createMagicItemStack(magicItemId: String): ItemStack? {
        return SneakyItemsAPI.getItemStack(magicItemId)?.clone()
    }

    private fun copyTransformation(transformation: Transformation): Transformation {
        return Transformation(
            Vector3f(transformation.translation),
            Quaternionf(transformation.leftRotation),
            Vector3f(transformation.scale),
            Quaternionf(transformation.rightRotation),
        )
    }

    private fun failure(message: String?): GroundItemCommandResult {
        val component = if (message != null) Component.text(message) else null
        return GroundItemCommandResult(false, component)
    }

    internal companion object {
        /** Chronicle type id: a contract for its readers, never rename it. */
        const val ITEM_STOLEN = "sneakygrounditems.item_stolen"
        private const val STOLEN_GOODS_MAGIC_ITEM_ID = "item-stolengoods"
        private const val STOLEN_ITEM_SCALE = 0.5f
        val STOLEN_ITEM_NOTICE_MODEL = NamespacedKey("lom", "items/gponotice")
    }
}
