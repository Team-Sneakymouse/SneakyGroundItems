package com.danidipp.sneakygrounditems.display.labels

import com.danidipp.sneakygrounditems.commerce.PriceFormat
import com.danidipp.sneakygrounditems.commerce.Currency
import com.danidipp.sneakygrounditems.model.GroundItemState
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.block.BlockFace

/** An immutable projection, with no live entity or persistence ownership. */
internal data class GroundItemLabel(val text: Component, val face: BlockFace) {
    companion object {
        fun derive(
            state: GroundItemState,
            name: Component,
            amount: Int,
            currency: Currency?,
            price: Int?,
            face: BlockFace,
            showoff: Boolean = false,
        ): GroundItemLabel? {
            if (state == GroundItemState.NORMAL) {
                if (!showoff || amount <= 0) return null
                val text = if (amount > 1) Component.text("${amount}x ").append(name) else name
                return GroundItemLabel(text, face)
            }
            if (state == GroundItemState.STOLEN) {
                return GroundItemLabel(Component.text("Stolen Item", NamedTextColor.DARK_RED), face)
            }
            if (currency == null || price == null || price < 0 || amount <= 0) return null
            if (state == GroundItemState.PAYMENT) return GroundItemLabel(Component.text("${PriceFormat.format(price)} $currency"), face)

            var cost = Component.text("${PriceFormat.format(price)} ", NamedTextColor.GOLD)
                .append(Component.text(currency.toString(), NamedTextColor.GOLD))
            if (amount > 1) {
                val each = PriceFormat.formatEach(price, amount)
                cost = cost.append(Component.text(" (", NamedTextColor.YELLOW))
                    .append(Component.text(each, NamedTextColor.GOLD))
                    .append(Component.text(" each)", NamedTextColor.YELLOW))
            }
            return GroundItemLabel(Component.text("${amount}x ").append(name).append(Component.newline()).append(cost), face)
        }
    }
}
