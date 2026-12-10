package com.danidipp.sneakygrounditems.display.labels

import com.danidipp.sneakygrounditems.commerce.PriceFormat
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.model.StoredPrice
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.block.BlockFace

/** An immutable projection, with no live entity or persistence ownership. */
internal data class GroundItemLabel(val text: Component, val face: BlockFace) {
    companion object {
        /** [price] is the coin and count the seller set. */
        fun derive(
            state: GroundItemState,
            name: Component,
            amount: Int,
            price: StoredPrice.Coins?,
            face: BlockFace,
            showoff: Boolean = false,
        ): GroundItemLabel? {
            if (state == GroundItemState.NORMAL) {
                if (!showoff || amount <= 0) return null
                val text = if (amount > 1) Component.text("${amount}x ").append(name) else name
                return GroundItemLabel(text, face)
            }
            // The sign says it.
            if (state == GroundItemState.SOLD_OUT) return null
            if (state == GroundItemState.STOLEN) {
                return GroundItemLabel(Component.text("Stolen Item", NamedTextColor.DARK_RED), face)
            }
            if (price == null || price.count < 0 || amount <= 0) return null
            if (state == GroundItemState.PAYMENT) return GroundItemLabel(Component.text(PriceFormat.coins(price.unit, price.count)), face)

            var cost = Component.text("${PriceFormat.format(price.count)} ", NamedTextColor.GOLD)
                .append(Component.text(PriceFormat.unitName(price.unit), NamedTextColor.GOLD))
            if (amount > 1) {
                val each = PriceFormat.formatEach(price.count, amount)
                cost = cost.append(Component.text(" (", NamedTextColor.YELLOW))
                    .append(Component.text(each, NamedTextColor.GOLD))
                    .append(Component.text(" each)", NamedTextColor.YELLOW))
            }
            return GroundItemLabel(Component.text("${amount}x ").append(name).append(Component.newline()).append(cost), face)
        }
    }
}
