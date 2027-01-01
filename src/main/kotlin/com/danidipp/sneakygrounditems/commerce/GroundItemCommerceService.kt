package com.danidipp.sneakygrounditems.commerce

import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.ItemLore
import io.papermc.paper.datacomponent.item.TooltipDisplay
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import com.danidipp.sneakygrounditems.command.Command
import com.danidipp.sneakygrounditems.config.Constants
import com.danidipp.sneakygrounditems.display.GroundItemDisplayService
import com.danidipp.sneakygrounditems.display.PaperDisplayLook
import com.danidipp.sneakygrounditems.display.PlacementService
import com.danidipp.sneakygrounditems.display.lyingDown
import com.danidipp.sneakygrounditems.display.posedFor
import com.danidipp.sneakygrounditems.integration.coreprotect.GroundItemAuditService
import com.danidipp.sneakygrounditems.integration.magicspells.GroundItemMetadataService
import com.danidipp.sneakygrounditems.interaction.GroundItemEffectsService
import com.danidipp.sneakygrounditems.interaction.GroundItemInventoryService
import com.danidipp.sneakygrounditems.lock.LockService
import com.danidipp.sneakygrounditems.migration.RetiredPriceLog
import com.danidipp.sneakygrounditems.model.GroundItemCommandResult
import com.danidipp.sneakygrounditems.model.GroundItemPolicy
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import com.danidipp.sneakygrounditems.runtime.GroundItemRuntimeStateService
import com.sneakyeconomy.api.ShortfallText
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

internal class GroundItemCommerceService(
    private val plugin: Plugin,
    private val persistence: PersistenceService,
    private val lockService: LockService,
    private val placementService: PlacementService,
    private val displayService: GroundItemDisplayService,
    private val money: GroundItemMoney,
    private val retiredPrices: RetiredPriceLog,
    private val metadataService: GroundItemMetadataService,
    private val runtimeState: GroundItemRuntimeStateService,
    private val inventoryService: GroundItemInventoryService,
    private val effectsService: GroundItemEffectsService,
    private val auditService: GroundItemAuditService,
    private val paymentItem: (NamespacedKey) -> ItemStack = PaperDisplayLook::stackWithModel,
) {
    /** Lists or re-prices [display] for [price], a count of one coin (or of a winnings account's gold) as the seller set it. */
    fun sellGroundItem(player: Player, display: ItemDisplay, price: StoredPrice): GroundItemCommandResult {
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
        // for admins too: the buyer would lose it as soon as its owner calls it back
        if (metadataService.isDragonCoinItem(display.itemStack)) {
            return GroundItemCommandResult(false, Component.text("Dragon Coin items cannot be sold"))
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
        if (!money.maySell(metadataService.getMagicItemId(display.itemStack), price)) {
            return GroundItemCommandResult(false, Component.text("Notes cannot be sold for ${PriceFormat.name(price)}"))
        }
        if (!lockService.isPlotMember(player, display.location)) {
            return GroundItemCommandResult(false, Component.text("You must be a plot member where the ground item is placed"))
        }
        val current = if (state == GroundItemState.SALE) persistence.getStoredPrice(display) else null
        if (!GroundItemPolicy.canReprice(current, price)) {
            return GroundItemCommandResult(
                false,
                Component.text("That item is priced in ${current?.let(PriceFormat::name)}; only a Banker Price Gun reprices it"),
            )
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
            " price updated to ${PriceFormat.price(price)}"
        } else {
            " is now for sale for ${PriceFormat.price(price)}"
        }
        val message = display.itemStack.displayName().append(Component.text(messageSuffix, NamedTextColor.YELLOW))
        return GroundItemCommandResult(true, message)
    }

    /**
     * The Price Gun's Unlock and Showoff on a sale item: it stops being for sale and becomes a normal ground item again,
     * unlocked, or showoff-locked when [showoff]. Whoever may reprice a coin sale, or take any sale item back for free,
     * may do it: the members of its plot. That includes a sale in winnings, since no coin price takes its place. It runs
     * under the purchase's resolution guard, so an item is either sold or taken off sale, never both.
     */
    fun takeOffSale(player: Player, display: ItemDisplay, showoff: Boolean): LockService.Result {
        val displayUuid = display.uniqueId
        if (!runtimeState.tryBeginDisplayResolution(displayUuid)) {
            return LockService.Result(LockService.Outcome.DENIED, Component.text("That ground item is already being changed"))
        }
        try {
            if (!display.isValid || persistence.getGroundItemState(display) != GroundItemState.SALE) {
                return LockService.Result(LockService.Outcome.DENIED, Component.text("This item is no longer for sale"))
            }
            if (!lockService.isPlotMember(player, display.location)) {
                return LockService.Result(
                    LockService.Outcome.DENIED,
                    Component.text("You must be a plot member where the ground item is placed"),
                )
            }

            lockService.unlockTarget(display)
            if (showoff) lockService.lockTarget(player, display, showoff = true)
            displayService.normalizeDisplay(display) // clears everything of the sale and shows the stack at its full size

            val suffix = if (showoff) " is no longer for sale and is now on show" else " is no longer for sale"
            return LockService.Result(LockService.Outcome.CHANGED, display.itemStack.displayName().append(Component.text(suffix)))
        } finally {
            runtimeState.finishDisplayResolution(displayUuid)
        }
    }

    /** Records [price] on the display as the seller set it: the coin (or winnings account) and the count. */
    fun markGroundItemForSale(display: ItemDisplay, price: StoredPrice) {
        persistence.setGroundItemState(display, GroundItemState.SALE)
        persistence.setStoredPrice(display, price)
        displayService.prepareSaleDisplay(display)
    }

    fun openPurchaseMenu(player: Player, display: ItemDisplay) {
        val price = salePrice(player, display) ?: return

        val holder = PurchaseMenuHolder(display.uniqueId, price.stored, display.itemStack.clone())
        val inventory = Bukkit.createInventory(holder, PurchaseMenuSpec.size, PurchaseMenuSpec.title)
        holder.bind(inventory)

        inventory.setItem(PurchaseMenuSpec.purchaseSlot, createPurchaseButton(display.itemStack, price))
        inventory.setItem(PurchaseMenuSpec.previewSlot, display.itemStack.clone())
        inventory.setItem(PurchaseMenuSpec.noSlot, createNoButton())
        inventory.setItem(PurchaseMenuSpec.backgroundSlot, createBackground())
        player.openInventory(inventory)
    }

    /**
     * A purchase. The buyer pays the price into the world account [GroundItemMoney.BUY]; only then does the display
     * become a payment display holding the price, and the item goes to the buyer (what does not fit drops at their
     * feet). Everything happens on the server thread in this one call, so a second click on the same item, in the same
     * tick or later, finds it sold. When the price or the item is no longer what the [menu] shows, nothing is charged
     * and the menu opens again as the sale is now.
     */
    fun handlePurchaseConfirmation(player: Player, menu: PurchaseMenuHolder) {
        val displayUuid = menu.displayUuid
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

            if (price.stored != menu.shownPrice || display.itemStack != menu.shownStack) {
                openPurchaseMenu(player, display)
                return
            }

            // listed before notes could no longer be sold for winnings
            if (!money.maySell(metadataService.getMagicItemId(display.itemStack), price.stored)) {
                refuse(player, "Notes cannot be bought with ${PriceFormat.name(price.stored)}")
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

            val winnings = (price.stored as? StoredPrice.Winnings)?.account
            val paid = try {
                money.buy(player.uniqueId, price.money, winnings, itemName(display))
            } catch (unregistered: IllegalArgumentException) {
                // No plugin here registered the winnings account type (SneakyCasino does not run on every server).
                if (winnings == null) throw unregistered
                refuse(player, "${winnings.currencyName} can't be spent on this server")
                return
            }
            if (!paid.paid()) {
                val refused = paid.refused()
                if (refused.isPresent) {
                    refuse(player, GroundItemMoney.refusal(refused.get()))
                } else {
                    val shortfall = money.shortfall(player.uniqueId, price.money, winnings)
                        .map { ShortfallText.lines(it) }
                        .orElseGet { listOf(Component.text("You need ${PriceFormat.money(paid.missing())} more to buy this")) }
                    val lines = if (winnings == null) shortfall else listOf(Component.text(winnings.notEnough)) + shortfall
                    refuse(player, lines.map { it.color(NamedTextColor.RED) })
                }
                return
            }

            player.closeInventory()
            completeSalePickup(player, display, price, payment = true)
            effectsService.playUiSound(player, "lom:buy")
        } finally {
            runtimeState.finishDisplayResolution(displayUuid)
        }
    }

    /** What is for sale in words, for whoever pays: "Top Hat", or "Top Hat x2" for a stack. */
    private fun itemName(display: ItemDisplay): String {
        val stack = display.itemStack
        val name = PlainTextComponentSerializer.plainText().serialize(stack.effectiveName())
        return if (stack.amount > 1) "$name x${stack.amount}" else name
    }

    /**
     * A plot member collects a payment display: its recorded price is paid from the world account
     * [GroundItemMoney.COLLECT] into the wallet of the character they wear, and only then does the display go. Paying
     * and removing happen in this one call on the server thread, under the display's resolution guard, so a second
     * click, in the same tick or later, finds the display gone. If the economy does not pay, the display stays.
     */
    fun redeemPaymentDisplay(player: Player, display: ItemDisplay) {
        val displayUuid = display.uniqueId
        if (!display.isValid) return
        if (!runtimeState.tryBeginDisplayResolution(displayUuid)) return

        try {
            val isPayment = persistence.getGroundItemState(display) == GroundItemState.PAYMENT
            val stored = persistence.getStoredPrice(display)
            if (isPayment && money.isRetired(stored)) {
                retiredPrices.seen(display)
                player.sendMessage("This payment is in a coin the economy does not know and cannot be collected")
                return
            }
            val amount = money.price(stored)
            if (!isPayment || stored == null || amount == null) {
                player.sendMessage("This payment item is invalid")
                return
            }
            if (!money.running()) {
                notCollected(player, display, "The economy is unavailable right now; try again in a moment", "the economy is not running")
                return
            }
            if (!money.wearsCharacter(player.uniqueId)) {
                notCollected(player, display, "You have to play a character to collect this", "they wear no character")
                return
            }

            if (amount.isPositive) {
                val posted = try {
                    money.collect(player.uniqueId, amount)
                } catch (failed: IllegalStateException) {
                    notCollected(player, display, "The economy is unavailable right now; try again in a moment", failed.toString())
                    return
                }
                if (!posted.ok()) {
                    effectsService.playUiSound(player, "lom:failwrong")
                    notCollected(player, display, GroundItemMoney.refusal(posted), posted.toString())
                    return
                }
            }

            var plotFull: Component? = null
            var restocked: Boolean? = null // stays null when putting the item back up threw
            val soldOut: Boolean
            try {
                plotFull = plotSaleItemLimitFailure(display)
                restocked = plotFull == null && restoreSoldItemForSale(player, display, stored)
            } finally {
                soldOut = leaveSoldOutSignOrRemove(display, restocked)
            }
            effectsService.playUiSound(player, "lom:buy")
            player.sendMessage(buildRedeemPaymentMessage(display, stored))
            if (soldOut) player.sendMessage(soldOutNotice(plotFull))
        } finally {
            runtimeState.finishDisplayResolution(displayUuid)
        }
    }

    /**
     * The end of a paid collection: this display must never be collected a second time. A sale that had been restocked
     * before and did not go back up this time leaves a SOLD OUT sign in its place; otherwise, and whenever turning it
     * into a sign fails or anything throws, the display goes. [restocked] is null when putting the item back up threw;
     * no sign then. True when the display is now a sign.
     */
    private fun leaveSoldOutSignOrRemove(display: ItemDisplay, restocked: Boolean?): Boolean {
        var soldOut = false
        try {
            soldOut = restocked != null &&
                GroundItemPolicy.leavesSoldOutSign(restocked, persistence.isRestocked(display)) &&
                convertPaymentToSoldOut(display)
        } finally {
            if (!soldOut) displayService.removeDisplay(display)
        }
        return soldOut
    }

    /**
     * Turns a collected payment display into a SOLD OUT sign. It keeps the sold item's id, amount, price and face, so
     * the sign can put the same listing back up later. The state changes first, so from then on the display can no
     * longer be collected. False when that failed; the caller then removes the display.
     */
    private fun convertPaymentToSoldOut(display: ItemDisplay): Boolean {
        if (!display.isValid) return false
        if (persistence.getSaleMagicItemId(display) == null || persistence.getSaleItemAmount(display) == null) return false
        return try {
            persistence.setGroundItemState(display, GroundItemState.SOLD_OUT)
            display.setItemStack(paymentItem(SOLD_OUT_SIGN_MODEL))
            display.transformation = placementService.rescaleTransformation(display.transformation, SOLD_OUT_SIGN_SCALE).lyingDown()
            displayService.ensureDisplayFace(display)
            true
        } catch (failed: RuntimeException) {
            plugin.logger.warning("Could not leave a SOLD OUT sign for ${display.uniqueId} at ${display.location}: $failed")
            false
        }
    }

    /** Why a SOLD OUT sign now stands where the payment was, and what the owner can do with it. */
    private fun soldOutNotice(plotFull: Component?): Component {
        if (plotFull == null) {
            return Component.text("You're out of stock, so a SOLD OUT sign holds its spot. Click it with the item in your inventory to put it back up, or shift-click it with an empty hand to take it down.", NamedTextColor.GRAY)
        }
        return Component.text("", NamedTextColor.GRAY)
            .append(plotFull)
            .append(Component.text(", so the item could not go back up and a SOLD OUT sign holds its spot. Once the plot has room, click it with the item in your inventory to put it back up, or shift-click it with an empty hand to take it down."))
    }

    /**
     * A plot member clicks a SOLD OUT sign. Shift with an empty hand takes it down; otherwise the listing goes back up
     * for its old price when they carry the item (inventory or Bag of Holding) and the plot has room.
     */
    fun handleSoldOutSign(player: Player, display: ItemDisplay) {
        val displayUuid = display.uniqueId
        if (!display.isValid) return
        if (!runtimeState.tryBeginDisplayResolution(displayUuid)) return

        try {
            if (persistence.getGroundItemState(display) != GroundItemState.SOLD_OUT) return

            if (player.isSneaking && player.inventory.itemInMainHand.isEmpty) {
                displayService.removeDisplay(display)
                effectsService.playUiSound(player, "lom:sfx.clothingunequip")
                player.sendMessage(Component.text("You took down the SOLD OUT sign", NamedTextColor.YELLOW))
                return
            }

            val price = persistence.getStoredPrice(display)
            val magicItemId = persistence.getSaleMagicItemId(display)
            val amount = persistence.getSaleItemAmount(display)
            if (price != null && money.isRetired(price)) {
                displayService.removeDisplay(display)
                player.sendMessage("This SOLD OUT sign is priced in ${PriceFormat.name(price)}, a coin the economy does not know, so it cannot go back up and was taken down")
                return
            }
            if (price == null || magicItemId == null || amount == null) {
                displayService.removeDisplay(display)
                player.sendMessage("This SOLD OUT sign had nothing left to restock, so it was taken down")
                return
            }

            plotSaleItemLimitFailure(display)?.let {
                refuse(player, it)
                return
            }

            if (!restoreSoldItemForSale(player, display, price)) {
                val itemName = SneakyItemsAPI.getItemStack(magicItemId)?.displayName() ?: Component.text(magicItemId)
                refuse(
                    player,
                    Component.text("You need ${amount}x ", NamedTextColor.RED)
                        .append(itemName)
                        .append(Component.text(" to restock this", NamedTextColor.RED)),
                )
                return
            }

            displayService.removeDisplay(display)
            effectsService.playNearbySound(player.location, "lom:sfx.pricegun")
            player.sendMessage(
                Component.text("Restocked for ", NamedTextColor.YELLOW)
                    .append(Component.text(PriceFormat.price(price), NamedTextColor.GOLD)),
            )
        } finally {
            runtimeState.finishDisplayResolution(displayUuid)
        }
    }

    /** A collection the economy did not pay: the display stays, the collector is told why, and it is logged. */
    private fun notCollected(player: Player, display: ItemDisplay, message: String, why: String) {
        player.sendMessage(message)
        plugin.logger.warning("${player.name} could not collect payment display ${display.uniqueId} at ${display.location}: $why; it stays")
    }

    /** The price of a sale item; null after telling the player why it cannot be bought. */
    private fun salePrice(player: Player, display: ItemDisplay): SalePrice? {
        val stored = persistence.getStoredPrice(display)
        if (persistence.getGroundItemState(display) == GroundItemState.SALE && money.isRetired(stored)) {
            retiredPrices.seen(display)
            player.sendMessage("This item is priced in a coin the economy does not know and cannot be bought")
            return null
        }
        val amount = money.price(stored)
        if (persistence.getGroundItemState(display) != GroundItemState.SALE || stored == null || amount == null) {
            player.sendMessage("This item is no longer for sale")
            displayService.normalizeDisplay(display)
            return null
        }
        return SalePrice(stored, amount)
    }

    private fun refuse(player: Player, message: String) = refuse(player, Component.text(message, NamedTextColor.RED))

    private fun refuse(player: Player, message: Component) = refuse(player, listOf(message))

    private fun refuse(player: Player, lines: List<Component>) {
        effectsService.playUiSound(player, "lom:failwrong")
        lines.forEach { player.sendMessage(it) }
    }

    /**
     * Puts the item [paymentDisplay] (a payment display or a SOLD OUT sign) stands for back up for sale in its place,
     * from the player's inventory and Bag of Holding, and marks the new listing as restocked. False when they do not
     * carry enough of it or it could not be placed; nothing is taken from them then.
     */
    private fun restoreSoldItemForSale(player: Player, paymentDisplay: ItemDisplay, price: StoredPrice): Boolean {
        val soldMagicItemId = persistence.getSaleMagicItemId(paymentDisplay) ?: return false
        val soldAmount = persistence.getSaleItemAmount(paymentDisplay) ?: return false
        val replacementPlan = buildReplacementPlan(player, soldMagicItemId, soldAmount) ?: return false
        val replacementStack = replacementPlan.stack
        val face = persistence.getFace(paymentDisplay) ?: placementService.deriveFace(paymentDisplay)
        val placement = PlacementService.Placement(
            location = paymentDisplay.location.clone(),
            transformation = placementService.rescaleTransformation(
                paymentDisplay.transformation,
                placementService.scaleForStack(replacementStack),
            ).posedFor(replacementStack),
            face = face,
        )

        val replacementDisplay = placementService.spawnDisplayEntity(placement, replacementStack, player.name) ?: return false
        // Listed before anything is taken from the player, so the stock never lies there as a normal ground item.
        var listed = false
        try {
            markGroundItemForSale(replacementDisplay, price)
            persistence.setRestocked(replacementDisplay, true)
            listed = true
        } finally {
            if (!listed) persistence.removeDisplay(replacementDisplay)
        }
        if (!consumeReplacementSources(player, soldMagicItemId, replacementPlan)) {
            persistence.removeDisplay(replacementDisplay)
            return false
        }
        return true
    }

    private fun buildReplacementPlan(player: Player, magicItemId: String, amount: Int): ReplacementPlan? {
        var inventoryAmount = 0
        var template: ItemStack? = null

        for (stack in STOCK_SLOTS.mapNotNull(player.inventory::getItem)) {
            if (!isStock(stack, magicItemId)) continue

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
        // The world's own entity list, one pass, instead of asking every loaded chunk for its entities.
        val saleItemCount = world.getEntitiesByClass(ItemDisplay::class.java).asSequence()
            .filter(persistence::isGroundItemDisplay)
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
        return STOCK_SLOTS
            .mapNotNull(player.inventory::getItem)
            .filter { isStock(it, magicItemId) }
            .sumOf { it.amount }
    }

    /** Whether [stack] can go up for sale as [magicItemId]: undamaged, and not a menu button of SneakyInventoryUtils. */
    private fun isStock(stack: ItemStack, magicItemId: String): Boolean =
        metadataService.getMagicItemId(stack) == magicItemId && hasFullDurability(stack) && !metadataService.isMenuItem(stack)

    private fun hasFullDurability(stack: ItemStack): Boolean {
        val damageable = stack.itemMeta as? Damageable ?: return true
        return !damageable.hasDamage() || damageable.damage == 0
    }

    private fun consumeMagicItems(player: Player, magicItemId: String, amount: Int) {
        var remaining = amount
        val inventory = player.inventory

        for (slot in STOCK_SLOTS) {
            if (remaining <= 0) return

            val stack = inventory.getItem(slot) ?: continue
            if (!isStock(stack, magicItemId)) continue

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
     * Hands a sale item to the player, as before the economy. [payment] says whether they paid: a plot member picks up
     * for free and the display goes; a buyer's display first becomes a payment display holding the price. Then the item
     * goes into the player's inventory and what does not fit drops at their feet.
     */
    private fun completeSalePickup(player: Player, display: ItemDisplay, price: SalePrice, payment: Boolean) {
        val stack = display.itemStack.clone()
        val pickupLocation = display.location.clone()

        if (payment) {
            convertDisplayToPayment(display, price.stored)
        } else {
            displayService.removeDisplay(display)
        }

        for (item in inventoryService.giveCollectedItem(player, stack)) {
            player.world.dropItemNaturally(player.location, item)
        }

        auditService.logPickup(player, pickupLocation, stack)

        if (payment) {
            player.sendMessage(
                Component.text("You bought ", NamedTextColor.YELLOW)
                    .append(stack.displayName())
                    .append(Component.text(" for ", NamedTextColor.YELLOW))
                    .append(Component.text(PriceFormat.price(price.stored), NamedTextColor.GOLD)),
            )
        }
    }

    /**
     * Turns a sold display into a payment display: the look of its coin, and the price as the seller set it. A winnings
     * price stays as it is: its payment is that many gold, and keeping it puts a restock back up in winnings.
     */
    private fun convertDisplayToPayment(display: ItemDisplay, price: StoredPrice) {
        val originalStack = display.itemStack.clone()

        display.setItemStack(paymentItem(CoinModels.forPrice(price)))
        display.transformation = placementService.rescaleTransformation(display.transformation, PAYMENT_ITEM_SCALE).lyingDown()
        persistence.setGroundItemState(display, GroundItemState.PAYMENT)
        persistence.setStoredPrice(display, price)
        persistence.setSaleMagicItemId(display, metadataService.getMagicItemId(originalStack))
        persistence.setSaleItemAmount(display, originalStack.amount)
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
                buildPriceLabel(price.stored, stack.amount),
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

    private fun buildPriceLabel(total: StoredPrice, quantity: Int): Component {
        val priceLabel = Component.text()
            .append(Component.text("${PriceFormat.format(total.count)} ", NamedTextColor.YELLOW))
            .append(Component.text(PriceFormat.name(total), NamedTextColor.GOLD))

        if (quantity <= 1) {
            return priceLabel.build()
        }

        return priceLabel
            .append(Component.text(" (", NamedTextColor.YELLOW))
            .append(Component.text(PriceFormat.formatEach(total.count, quantity), NamedTextColor.GOLD))
            .append(Component.text(" each)", NamedTextColor.YELLOW))
            .build()
    }

    /** "You gained 100 Penny into your wallet ...": the price as the seller set it, in gold for a winnings price. */
    private fun buildRedeemPaymentMessage(display: ItemDisplay, price: StoredPrice): Component {
        val soldMagicItemId = persistence.getSaleMagicItemId(display)
        val soldAmount = persistence.getSaleItemAmount(display)
        val gained = PriceFormat.payment(price)
        val message = Component.text("You gained ", NamedTextColor.YELLOW)
            .append(Component.text(gained, NamedTextColor.GOLD))
            .append(Component.text(" into your wallet", NamedTextColor.YELLOW))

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

    /** A sale's price as the seller set it ([stored]) and as money by the economy's unit values now ([money]). */
    private data class SalePrice(val stored: StoredPrice, val money: Money)

    private data class ReplacementPlan(
        val stack: ItemStack,
        val inventoryAmountToConsume: Int,
        val bagAmountToWithdraw: Int,
        val bagApi: BagOfHoldingApi?,
    )

    companion object {
        /** Where a restock takes its stock from: the hotbar and storage, then the off hand. Never what the player wears. */
        private val STOCK_SLOTS = (0..35) + 40
        private const val PAYMENT_ITEM_SCALE = 0.5f
        private const val SOLD_OUT_SIGN_SCALE = 0.5f
        val SOLD_OUT_SIGN_MODEL = NamespacedKey("lom", "sold_out_sign")
        private val INVISIBLE_ITEM_MODEL = NamespacedKey("lom", "invisible")
        private val CONFIRM_PURCHASE_BACKGROUND_MODEL = NamespacedKey("lom", "gui/confirmpurchase")
    }
}
