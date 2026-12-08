package com.danidipp.sneakygrounditems.display.labels

import com.danidipp.sneakygrounditems.commerce.FakeEconomy
import com.danidipp.sneakygrounditems.model.GroundItemState
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.block.BlockFace
import kotlin.test.*

class GroundItemLabelTest {
    private val coin = FakeEconomy.COIN

    @Test fun stolenNoticeDoesNotRequireSaleRestorationData() {
        val label = GroundItemLabel.derive(GroundItemState.STOLEN, Component.empty(), 1, null, BlockFace.DOWN)
        assertEquals(GroundItemLabel(Component.text("Stolen Item", NamedTextColor.DARK_RED), BlockFace.DOWN), label)
    }

    @Test fun normalAndMalformedSaleDataDoNotProduceLabels() {
        assertNull(GroundItemLabel.derive(GroundItemState.NORMAL, Component.empty(), 1, null, BlockFace.UP))
        assertNull(GroundItemLabel.derive(GroundItemState.SALE, Component.empty(), 1, null, BlockFace.UP))
        assertNull(GroundItemLabel.derive(GroundItemState.PAYMENT, Component.empty(), 1, coin.amount(-1), BlockFace.UP))
    }

    @Test fun showoffShowsNameOnNormalItems() {
        val single = GroundItemLabel.derive(GroundItemState.NORMAL, Component.text("Crown"), 1, null, BlockFace.UP, showoff = true)
        assertEquals(GroundItemLabel(Component.text("Crown"), BlockFace.UP), single)
        val stack = GroundItemLabel.derive(GroundItemState.NORMAL, Component.text("Bread"), 3, null, BlockFace.UP, showoff = true)
        assertEquals(Component.text("3x ").append(Component.text("Bread")), stack?.text)
    }

    @Test fun saleShowsTheAmountInUnitsAndARoundedEachPrice() {
        val label = GroundItemLabel.derive(GroundItemState.SALE, Component.text("Bread"), 3, coin.of(10, "gold"), BlockFace.NORTH)!!
        val cost = Component.text("10 Gold", NamedTextColor.GOLD)
            .append(Component.text(" (", NamedTextColor.YELLOW))
            .append(Component.text("3.3 Gold", NamedTextColor.GOLD))
            .append(Component.text(" each)", NamedTextColor.YELLOW))
        assertEquals(Component.text("3x ").append(Component.text("Bread")).append(Component.newline()).append(cost), label.text)
        assertEquals(BlockFace.NORTH, label.face)
    }

    @Test fun paymentShowsWhatItHolds() {
        val label = GroundItemLabel.derive(GroundItemState.PAYMENT, Component.empty(), 1, coin.amount(2_651), BlockFace.UP)
        assertEquals(Component.text("1 Gold, 3 Silver, 1 Penny"), label?.text)
    }
}
