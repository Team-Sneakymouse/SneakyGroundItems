package com.danidipp.sneakygrounditems.commerce

import com.danidipp.sneakygrounditems.model.StoredPrice
import com.sneakyutils.util.DisplayOnlyInventoryHolder
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import java.util.UUID

/** Display-only purchase confirm GUI; SneakyItems skips scanning its icon slots. */
internal class PurchaseMenuHolder(
    val displayUuid: UUID,
    /** What the menu shows the buyer: the price and the item with its amount. */
    val shownPrice: StoredPrice,
    val shownStack: ItemStack,
) : DisplayOnlyInventoryHolder {
    private lateinit var inventory: Inventory

    fun bind(inventory: Inventory) {
        this.inventory = inventory
    }

    override fun getInventory(): Inventory = inventory
}
