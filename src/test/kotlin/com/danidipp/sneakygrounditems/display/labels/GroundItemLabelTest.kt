package com.danidipp.sneakygrounditems.display.labels

import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.model.WinningsAccount
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.block.BlockFace
import kotlin.test.*

class GroundItemLabelTest {
    @Test fun stolenNoticeDoesNotRequireSaleRestorationData() {
        val label = GroundItemLabel.derive(GroundItemState.STOLEN, Component.empty(), 1, null, BlockFace.DOWN)
        assertEquals(GroundItemLabel(Component.text("Stolen Item", NamedTextColor.DARK_RED), BlockFace.DOWN), label)
    }

    @Test fun normalAndMalformedSaleDataDoNotProduceLabels() {
        assertNull(GroundItemLabel.derive(GroundItemState.NORMAL, Component.empty(), 1, null, BlockFace.UP))
        assertNull(GroundItemLabel.derive(GroundItemState.SALE, Component.empty(), 1, null, BlockFace.UP))
        assertNull(GroundItemLabel.derive(GroundItemState.PAYMENT, Component.empty(), 1, StoredPrice.Coins("gold", -1), BlockFace.UP))
    }

    @Test fun showoffShowsNameOnNormalItems() {
        val single = GroundItemLabel.derive(GroundItemState.NORMAL, Component.text("Crown"), 1, null, BlockFace.UP, showoff = true)
        assertEquals(GroundItemLabel(Component.text("Crown"), BlockFace.UP), single)
        val stack = GroundItemLabel.derive(GroundItemState.NORMAL, Component.text("Bread"), 3, null, BlockFace.UP, showoff = true)
        assertEquals(Component.text("3x ").append(Component.text("Bread")), stack?.text)
    }

    @Test fun saleKeepsQuantityNameAndRoundedEachPriceInTheCoinItWasSetIn() {
        val label = GroundItemLabel.derive(GroundItemState.SALE, Component.text("Bread"), 3, StoredPrice.Coins("penny", 100), BlockFace.NORTH)!!
        val cost = Component.text("100 ", NamedTextColor.GOLD)
            .append(Component.text("Penny", NamedTextColor.GOLD))
            .append(Component.text(" (", NamedTextColor.YELLOW))
            .append(Component.text("33.3", NamedTextColor.GOLD))
            .append(Component.text(" each)", NamedTextColor.YELLOW))
        assertEquals(Component.text("3x ").append(Component.text("Bread")).append(Component.text(" - ", NamedTextColor.GRAY)).append(cost), label.text)
        assertEquals(BlockFace.NORTH, label.face)
    }

    @Test fun aWinningsSaleShowsItsNotesAndItsPaymentShowsGold() {
        val price = StoredPrice.Winnings(WinningsAccount.PONY, 10_000)
        val sale = GroundItemLabel.derive(GroundItemState.SALE, Component.text("Note"), 1, price, BlockFace.UP)!!
        val cost = Component.text("10k ", NamedTextColor.GOLD).append(Component.text("Princess Dollars", NamedTextColor.GOLD))
        assertEquals(Component.text("1x ").append(Component.text("Note")).append(Component.text(" - ", NamedTextColor.GRAY)).append(cost), sale.text)
        val payment = GroundItemLabel.derive(GroundItemState.PAYMENT, Component.empty(), 1, price, BlockFace.UP)
        assertEquals(Component.text("10k Gold"), payment?.text)
    }

    @Test fun paymentShowsThePriceInTheCoinItWasSetIn() {
        val label = GroundItemLabel.derive(GroundItemState.PAYMENT, Component.empty(), 1, StoredPrice.Coins("penny", 100), BlockFace.UP)
        assertEquals(Component.text("100 Penny"), label?.text)
    }
}
