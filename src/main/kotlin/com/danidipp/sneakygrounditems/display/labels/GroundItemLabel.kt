package com.danidipp.sneakygrounditems.display.labels

import com.danidipp.sneakygrounditems.commerce.PriceFormat
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.model.StoredPrice
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.block.BlockFace

/**
 * An immutable projection, with no live entity or persistence ownership. [lift] is how far (blocks) the text sits from
 * the item: out from the face it lies on, or up for items on a wall.
 */
internal data class GroundItemLabel(val text: Component, val face: BlockFace, val lift: Float = DEFAULT_LIFT) {
    companion object {
        const val DEFAULT_LIFT = 0.25f

        /** Clearance between a model's top and its label. */
        private const val CLEARANCE = 0.12f

        /** The lift for a model reaching [reach] blocks (at scale 1) shown at [scale]; never below the default. */
        fun liftFor(reach: Float?, scale: Float): Float =
            if (reach == null || !reach.isFinite()) DEFAULT_LIFT else maxOf(DEFAULT_LIFT, reach * scale + CLEARANCE)

        /** [price] is the coin (or winnings account) and count the seller set. */
        fun derive(
            state: GroundItemState,
            name: Component,
            amount: Int,
            price: StoredPrice?,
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
            if (state == GroundItemState.PAYMENT) return GroundItemLabel(Component.text(PriceFormat.payment(price)), face)

            var cost = Component.text("${PriceFormat.format(price.count)} ", NamedTextColor.GOLD)
                .append(Component.text(PriceFormat.name(price), NamedTextColor.GOLD))
            if (amount > 1) {
                val each = PriceFormat.formatEach(price.count, amount)
                cost = cost.append(Component.text(" (", NamedTextColor.YELLOW))
                    .append(Component.text(each, NamedTextColor.GOLD))
                    .append(Component.text(" each)", NamedTextColor.YELLOW))
            }
            return GroundItemLabel(Component.text("${amount}x ").append(name).append(Component.text(" - ", NamedTextColor.GRAY)).append(cost), face)
        }
    }
}
