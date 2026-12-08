package com.danidipp.sneakygrounditems.commerce

import com.danidipp.sneakygrounditems.display.GroundItemDisplayService
import com.danidipp.sneakygrounditems.display.PlacementService
import com.danidipp.sneakygrounditems.integration.coreprotect.GroundItemAuditService
import com.danidipp.sneakygrounditems.integration.magicspells.GroundItemMetadataService
import com.danidipp.sneakygrounditems.interaction.*
import com.danidipp.sneakygrounditems.lock.LockService
import com.danidipp.sneakygrounditems.migration.LegacyPriceService
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import com.danidipp.sneakygrounditems.runtime.GroundItemRuntimeStateService
import com.danidipp.sneakygrounditems.testutil.FakePersistentDataContainer
import com.danidipp.sneakygrounditems.testutil.snapshot
import com.danidipp.sneakygrounditems.testutil.testPlugin
import com.sneakyeconomy.api.Account
import com.sneakyeconomy.api.Posted
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.NamespacedKey
import org.bukkit.World
import org.bukkit.block.BlockFace
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.util.Transformation
import org.joml.Quaternionf
import org.joml.Vector3f
import org.mockito.Mockito.*
import java.util.UUID
import java.util.logging.Logger
import kotlin.test.*

/** Buying and collecting through the economy (an in-memory stand-in), with real PDC and no label module running. */
class GroundItemCommercePresentationTest {
    @Test fun aPurchasePaysCashThenTheWornWalletIntoTheDisplaysAccountNeverTheBankAndThenHandsOverTheItem() {
        val f = Fixture()
        f.economy.cash[f.buyer] = 20_000
        f.economy.set(f.buyerWallet, 10_000)
        f.economy.set(Account.bank(f.buyer), 1_000_000)

        f.buy()

        assertEquals(25_000, f.economy.get(f.money.account(f.id)))
        assertEquals(0, f.economy.cash[f.buyer])
        assertEquals(5_000, f.economy.get(f.buyerWallet))
        assertEquals(1_000_000, f.economy.get(Account.bank(f.buyer)))
        val charge = f.economy.charges.single()
        assertTrue(charge.first().isEmpty() && charge.coins() && charge.wallet(), "cash and the wallet pay, nothing named first")
        assertEquals(f.money.account(f.id), charge.to())
        assertEquals(GroundItemState.PAYMENT, f.persistence.getGroundItemState(f.display))
        assertEquals(StoredPrice.Coins("gold", 10), f.persistence.getStoredPrice(f.display))
        assertTrue(f.persistence.isPaidIntoEconomy(f.display))
        assertEquals("bread", f.persistence.getSaleMagicItemId(f.display))
        assertEquals(3, f.persistence.getSaleItemAmount(f.display))
        assertSame(f.payment, f.stack)
        assertEquals(listOf(CoinModels.GOLD), f.paymentModels)
        verify(f.inventory, times(1)).giveCollectedItem(f.player, f.original)
        verify(f.display, never()).remove()
        assertFalse(f.runtime.isResolutionPending(f.id))
    }

    @Test fun aSaleSetInPenniesChargesItsPenniesAndIsShownAndCollectedInPennies() {
        val f = Fixture()
        f.persistence.setPrice(f.display, "penny", 100)
        f.economy.set(f.buyerWallet, 1_000)

        f.buy()

        assertEquals(100, f.economy.get(f.money.account(f.id)))
        assertEquals(900, f.economy.get(f.buyerWallet))
        assertEquals(StoredPrice.Coins("penny", 100), f.persistence.getStoredPrice(f.display))
        assertEquals(listOf(CoinModels.PENNY), f.paymentModels)
        verify(f.player).sendMessage(
            Component.text("You bought ", NamedTextColor.YELLOW)
                .append(Component.text("Bread"))
                .append(Component.text(" for ", NamedTextColor.YELLOW))
                .append(Component.text("100 Penny", NamedTextColor.GOLD)),
        )

        f.persistence.setSaleMagicItemId(f.display, null)
        f.commerce.redeemPaymentDisplay(f.collector, f.display)

        assertTrue(f.economy.sentLater.isEmpty(), "the buyer's payment is in the account; nothing is moved in as if from before the economy")
        assertEquals(100, f.economy.get(f.collectorWallet))
        verify(f.collector).sendMessage(
            Component.text("You gained ", NamedTextColor.YELLOW).append(Component.text("100 Penny", NamedTextColor.GOLD)),
        )
        verify(f.display).remove()
    }

    @Test fun aSalePriceStopsAtTenMillionOfTheCoinItIsSetIn() {
        val f = Fixture()
        for (unit in listOf("penny", "silver", "gold")) {
            val result = f.commerce.sellGroundItem(f.player, f.display, StoredPrice.Coins(unit, 10_000_001))
            assertFalse(result.success)
            assertEquals(Component.text("Sell price cannot exceed 10m"), result.message)
        }
        assertEquals(StoredPrice.Coins("gold", 10), f.persistence.getStoredPrice(f.display))
    }

    @Test fun aBuyerWhoCannotPayGetsNothingAndTheBankIsNotTouched() {
        val f = Fixture()
        f.economy.set(f.buyerWallet, 100)
        f.economy.set(Account.bank(f.buyer), 1_000_000)

        f.buy()

        assertStillForSale(f)
        assertEquals(100, f.economy.get(f.buyerWallet))
        assertEquals(1_000_000, f.economy.get(Account.bank(f.buyer)))
        verify(f.player).sendMessage(Component.text("You need 9 Gold, 48 Silver more to buy this", net.kyori.adventure.text.format.NamedTextColor.RED))
    }

    @Test fun aChargeTheEconomyRefusesHandsOverNothingAndIsToldToTheBuyer() {
        val f = Fixture()
        f.economy.set(f.buyerWallet, 30_000)
        f.economy.refuseWith = Posted.Full(f.money.account(f.id), FakeEconomy.COIN.amount(1))

        f.buy()

        assertStillForSale(f)
        assertEquals(30_000, f.economy.get(f.buyerWallet))
        verify(f.player).sendMessage(Component.text(GroundItemMoney.refusal(f.economy.refuseWith!!), net.kyori.adventure.text.format.NamedTextColor.RED))
    }

    @Test fun aPlayerWithoutACharacterIsNeverCharged() {
        val f = Fixture()
        f.economy.wearing.clear()

        f.buy()

        assertTrue(f.economy.charges.isEmpty())
        assertStillForSale(f)
    }

    @Test fun anItemThatCannotBeHandedOverIsRefundedAndStaysForSale() {
        val f = Fixture()
        f.economy.set(f.buyerWallet, 30_000)
        doThrow(IllegalStateException("inventory broke")).`when`(f.inventory).giveCollectedItem(f.player, f.original)

        f.buy()

        assertEquals(1, f.economy.refunded.size)
        assertEquals(30_000, f.economy.get(f.buyerWallet))
        assertEquals(0, f.economy.get(f.money.account(f.id)))
        assertEquals(GroundItemState.SALE, f.persistence.getGroundItemState(f.display))
        assertSame(f.original, f.stack)
    }

    @Test fun aPlotMemberPicksUpForFree() {
        val f = Fixture()
        doReturn(true).`when`(f.locks).isPlotMember(f.player, Location(f.world, 0.0, 0.0, 0.0))

        f.buy()

        assertTrue(f.economy.charges.isEmpty())
        verify(f.display).remove()
        verify(f.inventory).giveCollectedItem(f.player, f.original)
    }

    @Test fun aSecondClickOnASoldItemFindsItSold() {
        val f = Fixture()
        f.economy.set(f.buyerWallet, 60_000)

        f.buy()
        f.buy()

        assertEquals(1, f.economy.charges.size)
        assertEquals(35_000, f.economy.get(f.buyerWallet))
        verify(f.inventory, times(1)).giveCollectedItem(f.player, f.original)
    }

    @Test fun collectingPaysAllOfTheAccountIntoTheCollectorsWornCharacterAndThenRemovesTheDisplay() {
        val f = Fixture()
        f.economy.set(f.buyerWallet, 30_000)
        f.buy()
        f.economy.set(f.money.account(f.id), 25_100) // 100 more than the price: the account is what is paid out
        f.persistence.setSaleMagicItemId(f.display, null) // nothing to put back up for sale

        f.commerce.redeemPaymentDisplay(f.collector, f.display)

        assertEquals(25_100, f.economy.get(f.collectorWallet))
        assertEquals(0, f.economy.get(f.money.account(f.id)))
        verify(f.display).remove()
    }

    @Test fun aRefusedCollectionKeepsTheDisplayAndItsMoney() {
        val f = Fixture()
        f.economy.set(f.buyerWallet, 30_000)
        f.buy()
        f.persistence.setSaleMagicItemId(f.display, null)
        f.economy.refuseWith = Posted.Away(f.collectorWallet)

        f.commerce.redeemPaymentDisplay(f.collector, f.display)

        assertEquals(25_000, f.economy.get(f.money.account(f.id)))
        assertEquals(0, f.economy.get(f.collectorWallet))
        verify(f.display, never()).remove()
        verify(f.collector).sendMessage(GroundItemMoney.refusal(Posted.Away(f.collectorWallet)))
    }

    @Test fun aPaymentDisplayFromBeforeTheEconomyCannotBeCollectedWhileItsMoneyIsOnItsWayAndPaysItOutAfterwards() {
        val f = Fixture()
        f.persistence.setGroundItemState(f.display, GroundItemState.PAYMENT)
        f.persistence.setStoredPrice(f.display, StoredPrice.Coins("silver", 30))
        val before = f.display.persistentDataContainer.snapshot()
        f.economy.holdLater = true

        f.commerce.redeemPaymentDisplay(f.collector, f.display)
        f.commerce.redeemPaymentDisplay(f.collector, f.display)

        assertEquals(1, f.economy.sentLater.size)
        assertEquals(0, f.economy.get(f.money.account(f.id)))
        assertEquals(0, f.economy.get(f.collectorWallet))
        verify(f.collector, times(2)).sendMessage("This payment is still being counted; try again in a moment")
        verify(f.display, never()).remove()

        f.economy.release()
        assertEquals(1_500, f.economy.get(f.money.account(f.id)))
        assertEquals(before, f.display.persistentDataContainer.snapshot(), "the move-in does not rewrite the display")

        f.commerce.redeemPaymentDisplay(f.collector, f.display)
        assertEquals(1_500, f.economy.get(f.collectorWallet))
        assertEquals(0, f.economy.get(f.money.account(f.id)))
        verify(f.display).remove()
    }

    @Test fun anOldSaleDisplayThatIsNotBoughtKeepsItsOldPriceAsItWas() {
        val f = Fixture()
        f.persistence.setStoredPrice(f.display, StoredPrice.Coins("gold", 10))
        val before = f.display.persistentDataContainer.snapshot()
        f.economy.set(f.buyerWallet, 100)

        f.buy()

        assertTrue(f.economy.sentLater.isEmpty())
        assertEquals(before, f.display.persistentDataContainer.snapshot())
        verify(f.player).sendMessage(Component.text("You need 9 Gold, 48 Silver more to buy this", net.kyori.adventure.text.format.NamedTextColor.RED))
    }

    @Test fun anOldSaleDisplayThatIsBoughtBecomesAPaymentDisplayItsBuyerPaidInto() {
        val f = Fixture()
        f.persistence.setStoredPrice(f.display, StoredPrice.Coins("gold", 10))
        f.economy.set(f.buyerWallet, 30_000)

        f.buy()

        assertEquals(25_000, f.economy.get(f.money.account(f.id)))
        assertEquals(StoredPrice.Coins("gold", 10), f.persistence.getStoredPrice(f.display))
        assertTrue(f.persistence.isPaidIntoEconomy(f.display))
        assertFalse(f.display.persistentDataContainer.keys.any { it.key == "ground_item_amount" })
        assertTrue(f.economy.sentLater.isEmpty())
    }

    @Test fun aSaleFromATestBuildIsBoughtAndKeptInTheLargestCoinItIsAWholeNumberOf() {
        val f = Fixture()
        f.persistence.setStoredPrice(f.display, StoredPrice.Base(25_000))
        f.economy.set(f.buyerWallet, 30_000)

        f.buy()

        assertEquals(25_000, f.economy.get(f.money.account(f.id)))
        assertEquals(StoredPrice.Coins("gold", 10), f.persistence.getStoredPrice(f.display))
        assertTrue(f.persistence.isPaidIntoEconomy(f.display))
    }

    @Test fun aSaleInDiamondStaysInTheWorldAndCannotBeBought() {
        val f = Fixture()
        f.economy.set(f.buyerWallet, 1_000_000)
        f.persistence.setStoredPrice(f.display, StoredPrice.Coins("diamond", 5))

        f.buy()

        assertTrue(f.economy.charges.isEmpty())
        assertEquals(GroundItemState.SALE, f.persistence.getGroundItemState(f.display))
        assertEquals(StoredPrice.Coins("diamond", 5), f.persistence.getStoredPrice(f.display))
    }

    private fun assertStillForSale(f: Fixture) {
        assertEquals(GroundItemState.SALE, f.persistence.getGroundItemState(f.display))
        assertSame(f.original, f.stack)
        assertEquals(0, f.economy.get(f.money.account(f.id)))
        assertTrue(f.paymentModels.isEmpty())
        verifyNoInteractions(f.inventory)
        assertFalse(f.runtime.isResolutionPending(f.id))
    }

    private class Fixture {
        val id = UUID(0, 50)
        val buyer = UUID(1, 1)
        val collectorId = UUID(1, 2)
        val buyerWallet = Account.wallet(UUID(2, 1))
        val collectorWallet = Account.wallet(UUID(2, 2))
        val player = mock(Player::class.java)
        val collector = mock(Player::class.java)
        val display = mock(ItemDisplay::class.java)
        val world = mock(World::class.java)
        val original = mock(ItemStack::class.java)
        val payment = mock(ItemStack::class.java)
        var stack = original
        val persistence = PersistenceService(testPlugin())
        val runtime = GroundItemRuntimeStateService()
        val economy = FakeEconomy()
        val money = GroundItemMoney(economy, economy, FakeEconomy.COIN)
        val inventory = mock(GroundItemInventoryService::class.java)
        val locks = mock(LockService::class.java)
        val paymentModels = mutableListOf<NamespacedKey>()
        var removed = false
        val commerce: GroundItemCommerceService

        fun buy() {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<org.bukkit.entity.Entity> { Bukkit.getEntity(id) }.thenReturn(display)
                commerce.handlePurchaseConfirmation(player, id)
            }
        }

        init {
            money.register().join()
            economy.online(buyer, UUID.fromString(buyerWallet.key()))
            economy.online(collectorId, UUID.fromString(collectorWallet.key()))
            doReturn(buyer).`when`(player).uniqueId
            doReturn(collectorId).`when`(collector).uniqueId
            val placement = mock(PlacementService::class.java)
            val metadata = mock(GroundItemMetadataService::class.java)
            val transform = Transformation(Vector3f(), Quaternionf(), Vector3f(0.5f), Quaternionf())
            doReturn(FakePersistentDataContainer()).`when`(display).persistentDataContainer
            doReturn(id).`when`(display).uniqueId
            doAnswer { !removed }.`when`(display).isValid
            doAnswer { removed = true; null }.`when`(display).remove()
            doReturn(Location(world, 0.0, 0.0, 0.0)).`when`(display).location
            doReturn(transform).`when`(display).transformation
            doAnswer { stack }.`when`(display).itemStack
            doAnswer { stack = it.getArgument(0); null }.`when`(display).setItemStack(any(ItemStack::class.java))
            doReturn(original).`when`(original).clone()
            doReturn(3).`when`(original).amount
            doReturn(Component.text("Bread")).`when`(original).displayName()
            doReturn("bread").`when`(metadata).getMagicItemId(original)
            doReturn(0.5f).`when`(placement).displayScale(display)
            doReturn(0.5f).`when`(placement).scaleForStack(original)
            doReturn(0.5f).`when`(placement).minimumScaleForStack(original)
            doReturn(transform).`when`(placement).rescaleTransformation(transform, 0.5f)
            doReturn(emptyList<ItemStack>()).`when`(inventory).giveCollectedItem(player, original)
            doReturn(true).`when`(locks).isPlotMember(collector, Location(world, 0.0, 0.0, 0.0))
            persistence.tagDisplay(display)
            persistence.setGroundItemState(display, GroundItemState.SALE)
            persistence.setPrice(display, "gold", 10)
            persistence.setFace(display, BlockFace.UP)
            val displayService = GroundItemDisplayService(persistence, locks, placement, metadata)
            commerce = GroundItemCommerceService(
                testPlugin(), persistence, locks, placement, displayService, money,
                LegacyPriceService(Logger.getLogger("test"), persistence, money), metadata,
                runtime, inventory,
                mock(GroundItemEffectsService::class.java), mock(GroundItemAuditService::class.java),
                { paymentModels += it; payment },
            )
        }

    }
}
