package com.danidipp.sneakygrounditems.commerce

import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.ItemLore
import io.papermc.paper.datacomponent.item.TooltipDisplay
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import com.danidipp.sneakygrounditems.command.Command
import com.danidipp.sneakygrounditems.config.Constants
import com.danidipp.sneakygrounditems.display.GroundItemDisplayService
import com.danidipp.sneakygrounditems.display.PaperDisplayLook
import com.danidipp.sneakygrounditems.display.PlacementService
import com.danidipp.sneakygrounditems.integration.coreprotect.GroundItemAuditService
import com.danidipp.sneakygrounditems.integration.magicspells.GroundItemMetadataService
import com.danidipp.sneakygrounditems.interaction.GroundItemEffectsService
import com.danidipp.sneakygrounditems.interaction.GroundItemInventoryService
import com.danidipp.sneakygrounditems.lock.LockService
import com.danidipp.sneakygrounditems.migration.LegacyPriceService
import com.danidipp.sneakygrounditems.model.GroundItemCommandResult
import com.danidipp.sneakygrounditems.model.GroundItemPolicy
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import com.danidipp.sneakygrounditems.runtime.GroundItemRuntimeStateService
import com.sneakyeconomy.api.Entry
import com.sneakyeconomy.api.money.Money
import com.sneakyitems.api.SneakyItemsAPI
import com.sneakybagofholding.api.BagOfHoldingApi
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.Damageable
import org.bukkit.plugin.Plugin
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.logging.Level

internal class GroundItemCommerceService(
    private val plugin: Plugin,
    private val persistence: PersistenceService,
    private val lockService: LockService,
    private val placementService: PlacementService,
    private val displayService: GroundItemDisplayService,
    private val money: GroundItemMoney,
    private val legacyPrices: LegacyPriceService,
    private val metadataService: GroundItemMetadataService,
    private val runtimeState: GroundItemRuntimeStateService,
    private val inventoryService: GroundItemInventoryService,
    private val effectsService: GroundItemEffectsService,
    private val auditService: GroundItemAuditService,
    private val paymentItem: (NamespacedKey) -> ItemStack = PaperDisplayLook::stackWithModel,
) {
    /** Lists or re-prices [display] for [price], a count of one coin as the seller set it. */
    fun sellGroundItem(player: Player, display: ItemDisplay, price: StoredPrice.Coins): GroundItemCommandResult {
        if (price.count > Constants.MAX_SELL_PRICE) {
            return GroundItemCommandResult(false, Component.text("Sell price cannot exceed ${PriceFormat.format(Constants.MAX_SELL_PRICE)}"))
        }

        if (metadataService.isExpired(display.itemStack)) {
            displayService.removeDisplay(display)
            return GroundItemCommandResult(false, Component.text("That ground item has expired"))
        }

        val state = persistence.getGroundItemState(display)
        if (!GroundItemPolicy.canSell(state)) {
            return GroundItemCommandResult(false, Component.text("Only normal and sale ground items can be sold"))
        }
        if (state == GroundItemState.NORMAL && metadataService.hasExpiry(display.itemStack)) {
            return GroundItemCommandResult(false, Component.text("Ground items with an expiry cannot be sold"))
        }
        if (state == GroundItemState.NORMAL && lockService.getLockMode(display) != LockService.LockMode.NONE) {
            return GroundItemCommandResult(false, Component.text("That ground item is locked"))
        }
        if (state == GroundItemState.NORMAL && metadataService.isSoulbound(display.itemStack)) {
            return GroundItemCommandResult(false, Component.text("Soulbound ground items cannot be sold"))
        }
        if (state == GroundItemState.NORMAL && !player.hasPermission(Command.ADMIN_PERMISSION) && metadataService.isExplicitlyUnsellable(display.itemStack)) {
            return GroundItemCommandResult(false, Component.text("That item cannot be sold"))
        }
        if (!lockService.isPlotMember(player, display.location)) {
            return GroundItemCommandResult(false, Component.text("You must be a plot member where the ground item is placed"))
        }
        if (state != GroundItemState.SALE) {
            val limitFailure = plotSaleItemLimitFailure(display)
            if (limitFailure != null) {
                return GroundItemCommandResult(false, limitFailure)
            }
        }

        markGroundItemForSale(display, price)

        effectsService.playNearbySound(player.location, "lom:sfx.pricegun")

        val messageSuffix = if (state == GroundItemState.SALE) {
            " price updated to ${PriceFormat.coins(price.unit, price.count)}"
        } else {
            " is now for sale for ${PriceFormat.coins(price.unit, price.count)}"
        }
        val message = display.itemStack.displayName().append(Component.text(messageSuffix, NamedTextColor.YELLOW))
        return GroundItemCommandResult(true, message)
    }

    /** Records [price] on the display as the seller set it: the coin and the count, as before the economy. */
    fun markGroundItemForSale(display: ItemDisplay, price: StoredPrice.Coins) {
        persistence.setGroundItemState(display, GroundItemState.SALE)
        persistence.setStoredPrice(display, price)
        persistence.setPaidIntoEconomy(display, false)
        displayService.prepareSaleDisplay(display)
    }

    fun openPurchaseMenu(player: Player, display: ItemDisplay) {
        val price = salePrice(player, display) ?: return

        val holder = PurchaseMenuHolder(display.uniqueId)
        val inventory = Bukkit.createInventory(holder, PurchaseMenuSpec.size, PurchaseMenuSpec.title)
        holder.bind(inventory)

        inventory.setItem(PurchaseMenuSpec.purchaseSlot, createPurchaseButton(display.itemStack, price))
        inventory.setItem(PurchaseMenuSpec.previewSlot, display.itemStack.clone())
        inventory.setItem(PurchaseMenuSpec.noSlot, createNoButton())
        inventory.setItem(PurchaseMenuSpec.backgroundSlot, createBackground())
        player.openInventory(inventory)
    }

    /**
     * A purchase. The item is handed over only once the economy has taken the price into the display's account; if
     * handing it over fails, the price is refunded. Everything up to the hand-over happens on the server thread in
     * this one call, so a second click on the same item, in the same tick or later, finds it sold.
     */
    fun handlePurchaseConfirmation(player: Player, displayUuid: UUID) {
        val display = persistence.resolveDisplay(displayUuid)
        if (display == null || !display.isValid || !persistence.isGroundItemDisplay(display) || persistence.getGroundItemState(display) != GroundItemState.SALE) {
            player.closeInventory()
            player.sendMessage("This item is no longer for sale")
            return
        }

        if (!runtimeState.tryBeginDisplayResolution(displayUuid)) {
            player.closeInventory()
            player.sendMessage("This item is already being purchased")
            return
        }

        try {
            val price = salePrice(player, display) ?: run {
                player.closeInventory()
                return
            }

            if (lockService.isPlotMember(player, display.location)) {
                player.closeInventory()
                effectsService.playUiSound(player, "lom:buy")
                completeSalePickup(player, display, price, payment = false)
                return
            }

            if (!money.running()) {
                refuse(player, "The economy is unavailable right now; try again in a moment")
                return
            }
            if (!money.wearsCharacter(player.uniqueId)) {
                refuse(player, "You have to play a character to buy this")
                return
            }

            val paid = money.buy(player.uniqueId, price.money, displayUuid)
            if (!paid.paid()) {
                val refused = paid.refused()
                refuse(
                    player,
                    if (refused.isPresent) GroundItemMoney.refusal(refused.get())
                    else "You need ${PriceFormat.money(paid.missing())} more to buy this",
                )
                return
            }

            player.closeInventory()
            completeSalePickup(player, display, price, payment = true, paidWith = paid.entry().orElse(null))
        } finally {
            runtimeState.finishDisplayResolution(displayUuid)
        }
    }

    /**
     * A plot member collects a payment display: all of its account goes into the wallet of the character they wear, and
     * only then does the display go. A display whose money from before the economy is still moving in waits for it.
     */
    fun redeemPaymentDisplay(player: Player, display: ItemDisplay) {
        val displayUuid = display.uniqueId
        if (!display.isValid) return
        if (!runtimeState.tryBeginDisplayResolution(displayUuid)) return

        try {
            if (persistence.getGroundItemState(display) != GroundItemState.PAYMENT) return
            val stored = persistence.getStoredPrice(display)
            if (money.isRetired(stored)) {
                legacyPrices.seen(display)
                player.sendMessage("This payment is in a coin the economy does not know and cannot be collected")
                return
            }
            val salePrice = money.coins(stored)
            val amount = money.price(stored)
            if (salePrice == null || amount == null) {
                player.sendMessage("This payment item is invalid")
                return
            }
            if (!money.running()) {
                player.sendMessage("The economy is unavailable right now; try again in a moment")
                return
            }
            if (legacyPrices.isMoving(display)) {
                legacyPrices.seen(display)
                player.sendMessage("This payment is still being counted; try again in a moment")
                return
            }
            if (!money.wearsCharacter(player.uniqueId)) {
                player.sendMessage("You have to play a character to collect this")
                return
            }

            val held = try {
                money.held(displayUuid)
            } catch (notHere: IllegalStateException) {
                player.sendMessage("The economy is unavailable right now; try again in a moment")
                return
            }
            if (held.isPositive) {
                val posted = money.collect(player.uniqueId, displayUuid, held)
                if (!posted.ok()) {
                    effectsService.playUiSound(player, "lom:failwrong")
                    player.sendMessage(GroundItemMoney.refusal(posted))
                    return
                }
            }

            if (plotSaleItemLimitFailure(display) == null) {
                restoreSoldItemForSale(player, display, salePrice)
            }
            displayService.removeDisplay(display)
            effectsService.playUiSound(player, "lom:buy")
            player.sendMessage(buildRedeemPaymentMessage(display, SalePrice(salePrice, amount), held))
        } finally {
            runtimeState.finishDisplayResolution(displayUuid)
        }
    }

    /** The price of a sale item; null after telling the player why it cannot be bought. */
    private fun salePrice(player: Player, display: ItemDisplay): SalePrice? {
        val stored = persistence.getStoredPrice(display)
        if (persistence.getGroundItemState(display) == GroundItemState.SALE && money.isRetired(stored)) {
            legacyPrices.seen(display)
            player.sendMessage("This item is priced in a coin the economy does not know and cannot be bought")
            return null
        }
        val coins = money.coins(stored)
        val amount = money.price(stored)
        if (persistence.getGroundItemState(display) != GroundItemState.SALE || coins == null || amount == null) {
            player.sendMessage("This item is no longer for sale")
            displayService.normalizeDisplay(display)
            return null
        }
        return SalePrice(coins, amount)
    }

    private fun refuse(player: Player, message: String) {
        effectsService.playUiSound(player, "lom:failwrong")
        player.sendMessage(Component.text(message, NamedTextColor.RED))
    }

    private fun restoreSoldItemForSale(player: Player, paymentDisplay: ItemDisplay, price: StoredPrice.Coins) {
        val soldMagicItemId = persistence.getSaleMagicItemId(paymentDisplay) ?: return
        val soldAmount = persistence.getSaleItemAmount(paymentDisplay) ?: return
        val replacementPlan = buildReplacementPlan(player, soldMagicItemId, soldAmount) ?: return
        val replacementStack = replacementPlan.stack
        val face = persistence.getFace(paymentDisplay) ?: placementService.deriveFace(paymentDisplay)
        val placement = PlacementService.Placement(
            location = paymentDisplay.location.clone(),
            transformation = placementService.rescaleTransformation(
                paymentDisplay.transformation,
                placementService.scaleForStack(replacementStack),
            ),
            face = face,
        )

        val replacementDisplay = placementService.spawnDisplayEntity(placement, replacementStack, player.name) ?: return
        if (!consumeReplacementSources(player, soldMagicItemId, replacementPlan)) {
            persistence.removeDisplay(replacementDisplay)
            return
        }

        Bukkit.getScheduler().runTaskLater(plugin, Runnable {
            val resolvedDisplay = persistence.resolveDisplay(replacementDisplay.uniqueId) ?: return@Runnable
            if (!persistence.isGroundItemDisplay(resolvedDisplay)) return@Runnable
            if (persistence.getGroundItemState(resolvedDisplay) != GroundItemState.NORMAL) return@Runnable

            markGroundItemForSale(resolvedDisplay, price)
        }, 1L)
    }

    private fun buildReplacementPlan(player: Player, magicItemId: String, amount: Int): ReplacementPlan? {
        var inventoryAmount = 0
        var template: ItemStack? = null

        for (stack in player.inventory.contents.filterNotNull()) {
            if (metadataService.getMagicItemId(stack) != magicItemId) continue
            if (!hasFullDurability(stack)) continue

            if (template == null) {
                template = stack.clone()
            }
            inventoryAmount += stack.amount
        }

        val inventoryAmountToConsume = inventoryAmount.coerceAtMost(amount)
        val bagAmountToWithdraw = amount - inventoryAmountToConsume
        val api = if (bagAmountToWithdraw > 0) {
            runCatching { BagOfHoldingApi.get() }.getOrNull() ?: return null
        } else {
            null
        }

        if (api != null) {
            val storedAmount = runCatching { api.getStoredAmount(player, magicItemId) }.getOrDefault(0)
            if (storedAmount < bagAmountToWithdraw) {
                return null
            }
        }

        val replacementStack = template
            ?.clone()
            ?: createMagicItemStack(magicItemId)
            ?: return null

        return ReplacementPlan(
            stack = replacementStack.apply { this.amount = amount },
            inventoryAmountToConsume = inventoryAmountToConsume,
            bagAmountToWithdraw = bagAmountToWithdraw,
            bagApi = api,
        )
    }

    private fun consumeReplacementSources(player: Player, magicItemId: String, replacementPlan: ReplacementPlan): Boolean {
        if (replacementPlan.inventoryAmountToConsume > 0 &&
            countInventoryMagicItems(player, magicItemId) < replacementPlan.inventoryAmountToConsume
        ) {
            return false
        }

        if (replacementPlan.bagAmountToWithdraw > 0) {
            val api = replacementPlan.bagApi ?: return false
            runCatching {
                api.withdrawAsItemStack(player, magicItemId, replacementPlan.bagAmountToWithdraw).itemStackOrNull()
            }.getOrNull() ?: return false
        }

        if (replacementPlan.inventoryAmountToConsume > 0) {
            consumeMagicItems(player, magicItemId, replacementPlan.inventoryAmountToConsume)
        }

        return true
    }

    private fun plotSaleItemLimitFailure(display: ItemDisplay): Component? {
        val plotId = lockService.plotIdAt(display.location) ?: return null
        val world = display.world
        val saleItemCount = world.loadedChunks.asSequence()
            .flatMap { chunk -> chunk.entities.asSequence() }
            .filterIsInstance<ItemDisplay>()
            .filter(persistence::isGroundItemDisplay)
            .filter { it.world == world }
            .filter { GroundItemPolicy.occupiesSaleSlot(persistence.getGroundItemState(it)) }
            .filter { lockService.plotIdAt(it.location) == plotId }
            .count()

        return when {
            saleItemCount == Constants.PLOT_SALE_ITEM_LIMIT -> {
                Component.text("This plot is at the limit for sale items (${Constants.PLOT_SALE_ITEM_LIMIT})")
            }

            saleItemCount > Constants.PLOT_SALE_ITEM_LIMIT -> {
                Component.text("This plot is over the limit for sale items ($saleItemCount/${Constants.PLOT_SALE_ITEM_LIMIT})")
            }

            else -> null
        }
    }

    private fun createMagicItemStack(magicItemId: String): ItemStack? {
        return SneakyItemsAPI.getItemStack(magicItemId)?.clone()
    }

    private fun countInventoryMagicItems(player: Player, magicItemId: String): Int {
        return player.inventory.contents
            .filterNotNull()
            .filter { metadataService.getMagicItemId(it) == magicItemId }
            .filter(::hasFullDurability)
            .sumOf { it.amount }
    }

    private fun hasFullDurability(stack: ItemStack): Boolean {
        val damageable = stack.itemMeta as? Damageable ?: return true
        return !damageable.hasDamage() || damageable.damage == 0
    }

    private fun consumeMagicItems(player: Player, magicItemId: String, amount: Int) {
        var remaining = amount
        val inventory = player.inventory

        for (slot in inventory.contents.indices) {
            if (remaining <= 0) return

            val stack = inventory.getItem(slot) ?: continue
            if (metadataService.getMagicItemId(stack) != magicItemId) continue
            if (!hasFullDurability(stack)) continue

            val consumed = minOf(stack.amount, remaining)
            remaining -= consumed

            if (stack.amount == consumed) {
                inventory.setItem(slot, null)
            } else {
                stack.amount -= consumed
                inventory.setItem(slot, stack)
            }
        }
    }

    /**
     * Hands a sale item to the player. [payment] says whether they paid: a plot member picks up for free and the display
     * goes; a buyer's display becomes a payment display whose account already holds the price ([paidWith] is the
     * charge's entry, absent for a price of zero). If nothing of the item could be put into the inventory, the charge
     * is refunded and the item stays for sale. Once the buyer holds any of it the sale stands, whatever fails after.
     */
    private fun completeSalePickup(player: Player, display: ItemDisplay, price: SalePrice, payment: Boolean, paidWith: Entry? = null) {
        val stack = display.itemStack.clone()
        val pickupLocation = display.location.clone()

        if (!payment) {
            displayService.removeDisplay(display)
            giveOrDrop(player, stack)
            auditService.logPickup(player, pickupLocation, stack)
            return
        }

        val leftovers = try {
            inventoryService.giveCollectedItem(player, stack)
        } catch (failed: RuntimeException) {
            plugin.logger.log(Level.WARNING, "Could not hand ground item ${display.uniqueId} to ${player.name}; refunding the purchase", failed)
            refund(player, paidWith)
            return
        }
        // The buyer holds the item from here on and the price is in the display's account: no refund, and the item
        // must not stay for sale.
        try {
            for (item in leftovers) player.world.dropItemNaturally(player.location, item)
        } catch (failed: RuntimeException) {
            plugin.logger.log(Level.SEVERE, "Could not drop what ${player.name} could not carry of ground item ${display.uniqueId}; those items are lost", failed)
        }
        try {
            markSold(display, stack, price.coins)
        } catch (failed: RuntimeException) {
            plugin.logger.log(Level.SEVERE, "Could not mark sold ground item ${display.uniqueId} as a payment display; removing it, its money stays in ${money.account(display.uniqueId)}", failed)
            displayService.removeDisplay(display)
        }
        try {
            if (display.isValid) showAsPayment(display, price.coins)
        } catch (failed: RuntimeException) {
            plugin.logger.log(Level.WARNING, "Sold ground item ${display.uniqueId} is a payment display but still looks like the item", failed)
        }

        auditService.logPickup(player, pickupLocation, stack)
        effectsService.playUiSound(player, "lom:buy")
        player.sendMessage(
            Component.text("You bought ", NamedTextColor.YELLOW)
                .append(stack.displayName())
                .append(Component.text(" for ", NamedTextColor.YELLOW))
                .append(Component.text(PriceFormat.coins(price.coins.unit, price.coins.count), NamedTextColor.GOLD)),
        )
    }

    private fun giveOrDrop(player: Player, stack: ItemStack) {
        for (item in inventoryService.giveCollectedItem(player, stack)) {
            player.world.dropItemNaturally(player.location, item)
        }
    }

    /** Gives a purchase back; the buyer hears how it went if they are still online when the economy answers. */
    private fun refund(player: Player, payment: Entry?) {
        player.sendMessage(Component.text("The item could not be handed over; your money is being returned", NamedTextColor.RED))
        if (payment == null) return
        val buyer = player.uniqueId
        val answer = try {
            money.refund(payment)
        } catch (failed: RuntimeException) {
            CompletableFuture.failedFuture(failed)
        }
        answer.whenComplete { posted, error ->
            val online = Bukkit.getPlayer(buyer)
            if (posted != null && posted.ok()) {
                online?.sendMessage(Component.text("Your money was returned", NamedTextColor.YELLOW))
            } else {
                plugin.logger.warning("Could not refund ground-item purchase ${payment.id()} of $buyer: ${error ?: posted}")
                val why = posted?.let(GroundItemMoney::refusal) ?: "an error"
                online?.sendMessage(Component.text("Your money could not be returned ($why); tell an admin", NamedTextColor.RED))
            }
        }
    }

    /**
     * Records on the display that it was sold: from here on it is a payment display, whatever it looks like. It keeps
     * the price as the seller set it, and says that its buyer paid into its account, so its money is never moved in as
     * if it were from before the economy.
     */
    private fun markSold(display: ItemDisplay, originalStack: ItemStack, price: StoredPrice.Coins) {
        // the mark first: a payment display must never exist without it, or its price would be moved in a second time
        persistence.setPaidIntoEconomy(display, true)
        persistence.setGroundItemState(display, GroundItemState.PAYMENT)
        persistence.setStoredPrice(display, price)
        persistence.setSaleMagicItemId(display, metadataService.getMagicItemId(originalStack))
        persistence.setSaleItemAmount(display, originalStack.amount)
    }

    /** Gives a payment display the look of the coin its price was set in. */
    private fun showAsPayment(display: ItemDisplay, price: StoredPrice.Coins) {
        display.setItemStack(paymentItem(CoinModels.forUnit(price.unit)))
        display.transformation = placementService.rescaleTransformation(display.transformation, PAYMENT_ITEM_SCALE)
        displayService.ensureDisplayFace(display)
    }

    private fun createPurchaseButton(stack: ItemStack, price: SalePrice): ItemStack {
        return rabbitFootWithMeta(
            itemModel = INVISIBLE_ITEM_MODEL,
            name = Component.text("Purchase", NamedTextColor.GREEN),
            lore = listOf(
                Component.text()
                    .append(Component.text("${stack.amount}x ", NamedTextColor.YELLOW))
                    .append(stack.displayName())
                    .build(),
                buildPriceLabel(price.coins, stack.amount),
            ),
        )
    }

    private fun createNoButton(): ItemStack {
        return rabbitFootWithMeta(
            itemModel = INVISIBLE_ITEM_MODEL,
            name = Component.text("No", NamedTextColor.RED),
            lore = listOf(Component.text("Cancel", NamedTextColor.GRAY)),
        )
    }

    private fun createBackground(): ItemStack {
        return ItemStack(Material.JIGSAW).apply {
            setData(DataComponentTypes.ITEM_MODEL, CONFIRM_PURCHASE_BACKGROUND_MODEL)
            setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay().hideTooltip(true))
        }
    }

    private fun rabbitFootWithMeta(
        itemModel: NamespacedKey,
        name: Component,
        lore: List<Component>,
    ): ItemStack = ItemStack(Material.RABBIT_FOOT).apply {
        setData(DataComponentTypes.ITEM_MODEL, itemModel)
        setData(DataComponentTypes.ITEM_NAME, name)
        setData(DataComponentTypes.LORE, ItemLore.lore(lore.map { it.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE) }))
    }

    private fun buildPriceLabel(total: StoredPrice.Coins, quantity: Int): Component {
        val priceLabel = Component.text()
            .append(Component.text("${PriceFormat.format(total.count)} ", NamedTextColor.YELLOW))
            .append(Component.text(PriceFormat.unitName(total.unit), NamedTextColor.GOLD))

        if (quantity <= 1) {
            return priceLabel.build()
        }

        return priceLabel
            .append(Component.text(" (", NamedTextColor.YELLOW))
            .append(Component.text(PriceFormat.formatEach(total.count, quantity), NamedTextColor.GOLD))
            .append(Component.text(" each)", NamedTextColor.YELLOW))
            .build()
    }

    /** "You gained 100 Penny ...": the price as it was set, unless the account paid out something else. */
    private fun buildRedeemPaymentMessage(display: ItemDisplay, price: SalePrice, collected: Money): Component {
        val soldMagicItemId = persistence.getSaleMagicItemId(display)
        val soldAmount = persistence.getSaleItemAmount(display)
        val gained = if (collected == price.money) PriceFormat.coins(price.coins.unit, price.coins.count) else PriceFormat.money(collected)
        val message = Component.text("You gained ", NamedTextColor.YELLOW)
            .append(Component.text(gained, NamedTextColor.GOLD))

        if (soldMagicItemId == null || soldAmount == null) {
            return message
        }

        val soldStack = SneakyItemsAPI.getItemStack(soldMagicItemId)
        if (soldStack == null) {
            return message
                .append(Component.text(" from selling ", NamedTextColor.YELLOW))
                .append(Component.text("an unknown item (ID: $soldMagicItemId)", NamedTextColor.RED))
        }

        return message
            .append(Component.text(" from selling ", NamedTextColor.YELLOW))
            .append(Component.text("${soldAmount}x ", NamedTextColor.GOLD))
            .append(soldStack.displayName())
    }

    /** A sale's price as the seller set it ([coins]) and as money by the economy's unit values now ([money]). */
    private data class SalePrice(val coins: StoredPrice.Coins, val money: Money)

    private data class ReplacementPlan(
        val stack: ItemStack,
        val inventoryAmountToConsume: Int,
        val bagAmountToWithdraw: Int,
        val bagApi: BagOfHoldingApi?,
    )

    companion object {
        private const val PAYMENT_ITEM_SCALE = 0.5f
        private val INVISIBLE_ITEM_MODEL = NamespacedKey("lom", "invisible")
        private val CONFIRM_PURCHASE_BACKGROUND_MODEL = NamespacedKey("lom", "gui/confirmpurchase")
    }
}
