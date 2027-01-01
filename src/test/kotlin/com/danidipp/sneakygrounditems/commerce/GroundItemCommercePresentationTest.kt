package com.danidipp.sneakygrounditems.commerce

import com.danidipp.sneakygrounditems.display.GroundItemDisplayService
import com.danidipp.sneakygrounditems.display.PlacementService
import com.danidipp.sneakygrounditems.integration.coreprotect.GroundItemAuditService
import com.danidipp.sneakygrounditems.integration.magicspells.GroundItemMetadataService
import com.danidipp.sneakygrounditems.interaction.*
import com.danidipp.sneakygrounditems.lock.LockService
import com.danidipp.sneakygrounditems.migration.RetiredPriceLog
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.model.WinningsAccount
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import com.danidipp.sneakygrounditems.runtime.GroundItemRuntimeStateService
import com.danidipp.sneakygrounditems.testutil.FakePersistentDataContainer
import com.danidipp.sneakygrounditems.testutil.snapshot
import com.danidipp.sneakygrounditems.testutil.testPlugin
import com.sneakyeconomy.api.Account
import com.sneakyeconomy.api.AccountType
import com.sneakyeconomy.api.Charge
import com.sneakyeconomy.api.Counter
import com.sneakyeconomy.api.ShortfallText
import com.sneakyeconomy.api.Posted
import java.util.Optional
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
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
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.*
import java.util.UUID
import java.util.logging.Logger
import kotlin.test.*

/** Buying and collecting through the economy (an in-memory stand-in), with real PDC and no label module running. */
class GroundItemCommercePresentationTest {
    private val buyAccount = Account.world(GroundItemMoney.BUY)
    private val collectAccount = Account.world(GroundItemMoney.COLLECT)

    @Test fun aPurchaseChargesCashThenTheWornWalletIntoTheBuyAccountNeverTheBankAndThenHandsOverTheItem() {
        val f = Fixture()
        f.economy.cash[f.buyer] = 20_000
        f.economy.set(f.buyerWallet, 10_000)
        f.economy.set(Account.bank(f.buyer), 1_000_000)

        f.buy()

        assertEquals(25_000, f.economy.get(buyAccount))
        assertEquals(0, f.economy.cash[f.buyer])
        assertEquals(5_000, f.economy.get(f.buyerWallet))
        assertEquals(1_000_000, f.economy.get(Account.bank(f.buyer)))
        val charge = f.economy.charges.single()
        assertTrue(charge.first().isEmpty() && charge.coins() && charge.wallet(), "cash and the wallet pay, nothing named first")
        assertEquals(buyAccount, charge.to())
        assertEquals(GroundItemMoney.BUY, charge.reason())
        assertEquals(Charge.Purchase("Player shop", "Bread x3"), charge.purchase().orElseThrow())
        assertEquals(GroundItemState.PAYMENT, f.persistence.getGroundItemState(f.display))
        assertEquals(StoredPrice.Coins("gold", 10), f.persistence.getStoredPrice(f.display))
        assertEquals("bread", f.persistence.getSaleMagicItemId(f.display))
        assertEquals(3, f.persistence.getSaleItemAmount(f.display))
        assertSame(f.payment, f.stack)
        assertEquals(listOf(CoinModels.GOLD), f.paymentModels)
        verify(f.inventory, times(1)).giveCollectedItem(f.player, f.original)
        verify(f.display, never()).remove()
        assertFalse(f.runtime.isResolutionPending(f.id))
    }

    @Test fun aSaleSetInPenniesChargesItsPenniesCashFirstAndIsShownAndCollectedInPennies() {
        val f = Fixture()
        f.persistence.setPrice(f.display, "penny", 100)
        f.economy.cash[f.buyer] = 40
        f.economy.set(f.buyerWallet, 1_000)
        f.economy.set(Account.bank(f.buyer), 1_000_000)

        f.buy()

        assertEquals(100, f.economy.get(buyAccount))
        assertEquals(0, f.economy.cash[f.buyer])
        assertEquals(940, f.economy.get(f.buyerWallet))
        assertEquals(1_000_000, f.economy.get(Account.bank(f.buyer)))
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

        assertEquals(100, f.economy.get(f.collectorWallet))
        verify(f.collector).sendMessage(
            Component.text("You gained ", NamedTextColor.YELLOW).append(Component.text("100 Penny", NamedTextColor.GOLD))
                .append(Component.text(" into your wallet", NamedTextColor.YELLOW)),
        )
        verify(f.display).remove()
    }

    @Test fun aSaleSetInSilverChargesItsCountTimesTheValueOfSilverCashFirst() {
        val f = Fixture()
        f.persistence.setPrice(f.display, "silver", 3)
        f.economy.cash[f.buyer] = 100
        f.economy.set(f.buyerWallet, 1_000)
        f.economy.set(Account.bank(f.buyer), 1_000_000)

        f.buy()

        assertEquals(150, f.economy.get(buyAccount))
        assertEquals(0, f.economy.cash[f.buyer])
        assertEquals(950, f.economy.get(f.buyerWallet))
        assertEquals(1_000_000, f.economy.get(Account.bank(f.buyer)))
        assertEquals(StoredPrice.Coins("silver", 3), f.persistence.getStoredPrice(f.display))
        assertEquals(listOf(CoinModels.SILVER), f.paymentModels)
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
        val shortfall = Counter.Shortfall(
            FakeEconomy.COIN.amount(25_000), FakeEconomy.COIN.amount(24_900),
            Optional.of(FakeEconomy.COIN.zero()), Optional.of(FakeEconomy.COIN.amount(100)),
            Optional.of(FakeEconomy.COIN.amount(1_000_000)),
        )
        val lines = ShortfallText.lines(shortfall)
        assertEquals(3, lines.size)
        for (line in lines) verify(f.player).sendMessage(line.color(NamedTextColor.RED))
    }

    @Test fun aChargeTheEconomyRefusesHandsOverNothingAndIsToldToTheBuyer() {
        val f = Fixture()
        f.economy.set(f.buyerWallet, 30_000)
        f.economy.refuseWith = Posted.Full(buyAccount, FakeEconomy.COIN.amount(1))

        f.buy()

        assertStillForSale(f)
        assertEquals(30_000, f.economy.get(f.buyerWallet))
        verify(f.player).sendMessage(Component.text(GroundItemMoney.refusal(f.economy.refuseWith!!), NamedTextColor.RED))
    }

    @Test fun aPlayerWithoutACharacterIsNeverCharged() {
        val f = Fixture()
        f.economy.wearing.clear()

        f.buy()

        assertTrue(f.economy.charges.isEmpty())
        assertStillForSale(f)
    }

    @Test fun whatDoesNotFitTheBuyersInventoryDropsAtTheirFeetAndThePurchaseStands() {
        val f = Fixture()
        f.economy.set(f.buyerWallet, 30_000)
        val extra = mock(ItemStack::class.java)
        doReturn(listOf(extra)).`when`(f.inventory).giveCollectedItem(f.player, f.original)

        f.buy()

        verify(f.world).dropItemNaturally(f.playerLocation, extra)
        assertEquals(25_000, f.economy.get(buyAccount))
        assertEquals(5_000, f.economy.get(f.buyerWallet))
        assertTrue(f.economy.refunded.isEmpty())
        assertEquals(GroundItemState.PAYMENT, f.persistence.getGroundItemState(f.display))
    }

    @Test fun aPriceOrItemChangedWhileTheMenuIsOpenChargesNothingAndShowsTheSaleAsItIsNow() {
        val changes = listOf<(Fixture) -> Unit>(
            { it.persistence.setStoredPrice(it.display, StoredPrice.Coins("gold", 11)) },
            { it.persistence.setStoredPrice(it.display, StoredPrice.Coins("silver", 10)) },
            { it.stack = it.carried },
        )
        for (change in changes) {
            val f = Fixture()
            f.economy.set(f.buyerWallet, 1_000_000)
            val menu = f.menu()
            change(f)
            val service = spy(f.commerce)
            doNothing().`when`(service).openPurchaseMenu(f.player, f.display)

            f.buy(menu, service)

            assertTrue(f.economy.charges.isEmpty())
            assertEquals(1_000_000, f.economy.get(f.buyerWallet))
            assertEquals(GroundItemState.SALE, f.persistence.getGroundItemState(f.display))
            verify(service).openPurchaseMenu(f.player, f.display)
            verifyNoInteractions(f.inventory)
            assertFalse(f.runtime.isResolutionPending(f.id))
        }
    }

    @Test fun aRestockNeverTakesTheHatTheCollectorWears() {
        val f = Fixture()
        f.soldOutSign()
        f.collectorCarriesTheItem()
        doReturn(null).`when`(f.collectorInventory).getItem(0)
        doReturn(f.carried).`when`(f.collectorInventory).getItem(39)
        doReturn(arrayOfNulls<ItemStack>(41).also { it[39] = f.carried }).`when`(f.collectorInventory).contents

        f.commerce.handleSoldOutSign(f.collector, f.display)

        f.assertNotRestocked()
    }

    @Test fun aRestockNeverTakesAMenuButton() {
        val f = Fixture()
        f.soldOutSign()
        f.collectorCarriesTheItem()
        doReturn(true).`when`(f.metadata).isMenuItem(f.carried)

        f.commerce.handleSoldOutSign(f.collector, f.display)

        f.assertNotRestocked()
    }

    @Test fun aRestockTakesTheItemFromTheOffHand() {
        val f = Fixture()
        f.soldOutSign()
        f.collectorCarriesTheItem()
        doReturn(null).`when`(f.collectorInventory).getItem(0)
        doReturn(f.carried).`when`(f.collectorInventory).getItem(40)

        f.commerce.handleSoldOutSign(f.collector, f.display)

        assertEquals(GroundItemState.SALE, f.persistence.getGroundItemState(f.listing))
        verify(f.collectorInventory).setItem(40, null)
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

    @Test fun collectingPaysExactlyTheRecordedPriceFromTheCollectAccountIntoTheCollectorsWalletAndThenRemovesTheDisplay() {
        val f = Fixture()
        f.economy.set(f.buyerWallet, 30_000)
        f.buy()
        f.persistence.setSaleMagicItemId(f.display, null) // nothing to put back up for sale
        f.persistence.setPrice(f.display, "silver", 7) // the price on the display is what is paid out

        f.commerce.redeemPaymentDisplay(f.collector, f.display)

        assertEquals(350, f.economy.get(f.collectorWallet))
        assertEquals(-350, f.economy.get(collectAccount))
        assertEquals(GroundItemMoney.COLLECT, f.economy.journal.last().reason())
        verify(f.display).remove()
    }

    @Test fun aPaymentDisplayFromBeforeTheEconomyIsCollectedLikeANewOne() {
        val f = Fixture()
        f.persistence.setGroundItemState(f.display, GroundItemState.PAYMENT)
        f.persistence.setStoredPrice(f.display, StoredPrice.Coins("silver", 30))

        f.commerce.redeemPaymentDisplay(f.collector, f.display)

        assertEquals(1_500, f.economy.get(f.collectorWallet))
        assertEquals(1, f.economy.journal.size)
        verify(f.display).remove()
    }

    @Test fun aSecondCollectionOfTheSameDisplayPaysNothing() {
        val f = Fixture()
        f.persistence.setGroundItemState(f.display, GroundItemState.PAYMENT)

        f.commerce.redeemPaymentDisplay(f.collector, f.display)
        f.commerce.redeemPaymentDisplay(f.collector, f.display)

        assertEquals(25_000, f.economy.get(f.collectorWallet))
        assertEquals(1, f.economy.journal.size)
    }

    @Test fun aRefusedCollectionKeepsTheDisplayAndALaterOnePaysOnce() {
        val f = Fixture()
        f.economy.set(f.buyerWallet, 30_000)
        f.buy()
        f.persistence.setSaleMagicItemId(f.display, null)
        f.economy.refuseWith = Posted.Away(f.collectorWallet)

        f.commerce.redeemPaymentDisplay(f.collector, f.display)

        assertEquals(0, f.economy.get(f.collectorWallet))
        verify(f.display, never()).remove()
        assertEquals(GroundItemState.PAYMENT, f.persistence.getGroundItemState(f.display))
        assertEquals(StoredPrice.Coins("gold", 10), f.persistence.getStoredPrice(f.display))
        verify(f.collector).sendMessage(GroundItemMoney.refusal(Posted.Away(f.collectorWallet)))
        assertFalse(f.runtime.isResolutionPending(f.id))

        f.economy.refuseWith = null
        f.commerce.redeemPaymentDisplay(f.collector, f.display)

        assertEquals(25_000, f.economy.get(f.collectorWallet))
        verify(f.display).remove()
    }

    @Test fun aCollectorWithoutACharacterIsToldAndTheDisplayStays() {
        val f = Fixture()
        f.persistence.setGroundItemState(f.display, GroundItemState.PAYMENT)
        f.economy.wearing.remove(f.collectorId)

        f.commerce.redeemPaymentDisplay(f.collector, f.display)

        assertTrue(f.economy.journal.isEmpty())
        verify(f.display, never()).remove()
        verify(f.collector).sendMessage("You have to play a character to collect this")
    }

    @Test fun anOldSaleDisplayThatIsNotBoughtKeepsItsPriceAsItWas() {
        val f = Fixture()
        val before = f.display.persistentDataContainer.snapshot()
        f.economy.set(f.buyerWallet, 100)

        f.buy()

        assertEquals(before, f.display.persistentDataContainer.snapshot())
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

    @Test fun aRestockedSaleCollectedWithNothingToRestockLeavesASoldOutSign() {
        val f = Fixture()
        f.economy.set(f.buyerWallet, 30_000)
        f.persistence.setRestocked(f.display, true)
        f.buy()
        f.collectorCarries()

        f.commerce.redeemPaymentDisplay(f.collector, f.display)

        assertEquals(25_000, f.economy.get(f.collectorWallet), "the money is paid as always")
        assertFalse(f.removed)
        assertEquals(GroundItemState.SOLD_OUT, f.persistence.getGroundItemState(f.display))
        assertEquals(GroundItemCommerceService.SOLD_OUT_SIGN_MODEL, f.paymentModels.last())
        assertEquals("bread", f.persistence.getSaleMagicItemId(f.display))
        assertEquals(3, f.persistence.getSaleItemAmount(f.display))
        assertEquals(StoredPrice.Coins("gold", 10), f.persistence.getStoredPrice(f.display))

        f.commerce.redeemPaymentDisplay(f.collector, f.display)
        assertEquals(1, f.economy.journal.count { it.reason() == GroundItemMoney.COLLECT }, "a sign is never paid out")
    }

    @Test fun aOneTimeSaleCollectedWithNothingToRestockIsJustDone() {
        val f = Fixture()
        f.economy.set(f.buyerWallet, 30_000)
        f.buy()
        f.collectorCarries()

        f.commerce.redeemPaymentDisplay(f.collector, f.display)

        assertTrue(f.removed)
        assertFalse(GroundItemCommerceService.SOLD_OUT_SIGN_MODEL in f.paymentModels)
    }

    @Test fun shiftClickingASoldOutSignWithAnEmptyHandTakesItDown() {
        val f = Fixture()
        f.soldOutSign()
        f.collectorCarries(sneaking = true)

        f.commerce.handleSoldOutSign(f.collector, f.display)

        assertTrue(f.removed)
    }

    @Test fun clickingASoldOutSignWithoutTheItemKeepsIt() {
        val f = Fixture()
        f.soldOutSign()
        f.collectorCarries(sneaking = true, emptyHand = false)

        f.commerce.handleSoldOutSign(f.collector, f.display)

        assertFalse(f.removed)
        assertEquals(GroundItemState.SOLD_OUT, f.persistence.getGroundItemState(f.display))
        assertFalse(f.runtime.isResolutionPending(f.id))
    }

    @Test fun clickingASoldOutSignWithTheItemCarriedAndAnEmptyHandWithoutSneakingRelistsItForItsOldPrice() {
        val f = Fixture()
        f.soldOutSign()
        f.collectorCarriesTheItem()

        f.commerce.handleSoldOutSign(f.collector, f.display)

        assertTrue(f.removed, "the sign goes")
        assertFalse(f.listingRemoved)
        assertEquals(GroundItemState.SALE, f.persistence.getGroundItemState(f.listing))
        assertEquals(StoredPrice.Coins("gold", 10), f.persistence.getStoredPrice(f.listing))
        assertTrue(f.persistence.isRestocked(f.listing))
        verify(f.collectorInventory).setItem(0, null)
        assertFalse(f.runtime.isResolutionPending(f.id))
    }

    @Test fun aRestockedSaleCollectedWithTheItemCarriedGoesBackUpAndLeavesNoSign() {
        val f = Fixture()
        f.economy.set(f.buyerWallet, 30_000)
        f.persistence.setRestocked(f.display, true)
        f.buy()
        f.collectorCarriesTheItem()

        f.commerce.redeemPaymentDisplay(f.collector, f.display)

        assertEquals(25_000, f.economy.get(f.collectorWallet))
        assertTrue(f.removed)
        assertFalse(GroundItemCommerceService.SOLD_OUT_SIGN_MODEL in f.paymentModels)
        assertEquals(GroundItemState.SALE, f.persistence.getGroundItemState(f.listing))
        assertEquals(StoredPrice.Coins("gold", 10), f.persistence.getStoredPrice(f.listing))
        assertTrue(f.persistence.isRestocked(f.listing))
    }

    @Test fun aPaymentWhoseSignCannotBeMadeIsRemovedAndPaysOnlyOnce() {
        for (failure in listOf<Throwable>(IllegalStateException("no look"), LinkageError("no look"))) {
            val f = Fixture()
            f.economy.set(f.buyerWallet, 30_000)
            f.persistence.setRestocked(f.display, true)
            f.buy()
            f.collectorCarries()
            f.signLookFails = failure

            if (failure is RuntimeException) {
                f.commerce.redeemPaymentDisplay(f.collector, f.display)
            } else {
                assertFailsWith<LinkageError> { f.commerce.redeemPaymentDisplay(f.collector, f.display) }
            }

            assertTrue(f.removed, "a paid display that did not become a sign goes ($failure)")
            assertFalse(f.runtime.isResolutionPending(f.id))
            f.commerce.redeemPaymentDisplay(f.collector, f.display)
            assertEquals(1, f.economy.journal.count { it.reason() == GroundItemMoney.COLLECT }, "paid once ($failure)")
        }
    }

    @Test fun aSignLeftBecauseThePlotIsFullSaysSoNotOutOfStock() {
        val f = Fixture()
        f.economy.set(f.buyerWallet, 30_000)
        f.persistence.setRestocked(f.display, true)
        f.buy()
        f.collectorCarriesTheItem()
        f.plotIsFull()

        f.commerce.redeemPaymentDisplay(f.collector, f.display)

        assertEquals(GroundItemState.SOLD_OUT, f.persistence.getGroundItemState(f.display))
        verify(f.collectorInventory, never()).setItem(0, null)
        val told = ArgumentCaptor.forClass(Component::class.java)
        verify(f.collector, atLeastOnce()).sendMessage(told.capture())
        val notice = PlainTextComponentSerializer.plainText().serialize(told.allValues.last())
        assertTrue("limit for sale items" in notice, notice)
        assertFalse("out of stock" in notice, notice)
    }

    @Test fun aWinningsSaleTakesOnlyTheBuyersWinningsAndBecomesAGoldPaymentCollectedIntoTheWallet() {
        val f = Fixture()
        val winnings = f.winningsSale()
        f.economy.set(winnings, 30_000)
        f.economy.cash[f.buyer] = 50_000
        f.economy.set(f.buyerWallet, 50_000)
        f.economy.set(Account.bank(f.buyer), 1_000_000)

        f.buy()

        assertEquals(25_000, f.economy.get(buyAccount))
        assertEquals(5_000, f.economy.get(winnings))
        assertEquals(50_000, f.economy.cash[f.buyer])
        assertEquals(50_000, f.economy.get(f.buyerWallet))
        assertEquals(1_000_000, f.economy.get(Account.bank(f.buyer)))
        val charge = f.economy.charges.single()
        assertEquals(listOf<Charge.Source>(Charge.Source.Own(WinningsAccount.PONY.typeId)), charge.first())
        assertFalse(charge.coins(), "cash never pays a winnings price")
        assertFalse(charge.wallet(), "the wallet never pays a winnings price")
        assertEquals(buyAccount, charge.to())
        assertEquals(GroundItemState.PAYMENT, f.persistence.getGroundItemState(f.display))
        assertEquals(StoredPrice.Winnings(WinningsAccount.PONY, 10), f.persistence.getStoredPrice(f.display))
        assertEquals(listOf(CoinModels.GOLD), f.paymentModels)
        verify(f.player).sendMessage(
            Component.text("You bought ", NamedTextColor.YELLOW)
                .append(Component.text("Bread"))
                .append(Component.text(" for ", NamedTextColor.YELLOW))
                .append(Component.text("10 Princess Dollars", NamedTextColor.GOLD)),
        )

        f.persistence.setSaleMagicItemId(f.display, null)
        f.commerce.redeemPaymentDisplay(f.collector, f.display)

        assertEquals(25_000, f.economy.get(f.collectorWallet))
        assertEquals(-25_000, f.economy.get(collectAccount))
        verify(f.collector).sendMessage(
            Component.text("You gained ", NamedTextColor.YELLOW).append(Component.text("10 Gold", NamedTextColor.GOLD))
                .append(Component.text(" into your wallet", NamedTextColor.YELLOW)),
        )
        verify(f.display).remove()
    }

    @Test fun aBuyerWhoseWinningsFallShortIsToldSoAndNothingElsePays() {
        val f = Fixture()
        val winnings = f.winningsSale()
        f.economy.set(winnings, 1_000)
        f.economy.set(f.buyerWallet, 1_000_000)

        f.buy()

        assertStillForSale(f)
        assertEquals(1_000, f.economy.get(winnings))
        assertEquals(1_000_000, f.economy.get(f.buyerWallet))
        verify(f.player).sendMessage(Component.text(WinningsAccount.PONY.notEnough, NamedTextColor.RED))
        val shortfall = Counter.Shortfall(
            FakeEconomy.COIN.amount(25_000), FakeEconomy.COIN.amount(24_000), Optional.empty(), Optional.empty(), Optional.empty(),
        )
        verify(f.player).sendMessage(ShortfallText.lines(shortfall).single().color(NamedTextColor.RED))
    }

    @Test fun aSaleInWinningsThatNoPluginHereRegistersCannotBeBought() {
        val f = Fixture()
        f.winningsSale(WinningsAccount.CASINO, registered = false)
        f.economy.set(f.buyerWallet, 1_000_000)

        f.buy()

        assertStillForSale(f)
        assertEquals(1_000_000, f.economy.get(f.buyerWallet))
        verify(f.player).sendMessage(Component.text("Space Vegas Dollars can't be spent on this server", NamedTextColor.RED))
    }

    @Test fun aCoinPriceDoesNotRepriceAWinningsSale() {
        val f = Fixture()
        f.winningsSale()
        doReturn(true).`when`(f.locks).isPlotMember(f.player, Location(f.world, 0.0, 0.0, 0.0))

        val result = f.commerce.sellGroundItem(f.player, f.display, StoredPrice.Coins("gold", 10))

        assertFalse(result.success)
        assertEquals(Component.text("That item is priced in Princess Dollars; only a Banker Price Gun reprices it"), result.message)
        assertEquals(StoredPrice.Winnings(WinningsAccount.PONY, 10), f.persistence.getStoredPrice(f.display))
    }

    @Test fun aRestockedWinningsSaleGoesBackUpInWinnings() {
        val f = Fixture()
        val winnings = f.winningsSale()
        f.economy.set(winnings, 30_000)
        f.persistence.setRestocked(f.display, true)
        f.buy()
        f.collectorCarriesTheItem()

        f.commerce.redeemPaymentDisplay(f.collector, f.display)

        assertEquals(25_000, f.economy.get(f.collectorWallet))
        assertEquals(GroundItemState.SALE, f.persistence.getGroundItemState(f.listing))
        assertEquals(StoredPrice.Winnings(WinningsAccount.PONY, 10), f.persistence.getStoredPrice(f.listing))
        assertTrue(f.persistence.isRestocked(f.listing))
    }

    @Test fun aNoteIsNotSoldForWinningsOnlyForCoin() {
        val f = Fixture()
        f.persistence.setGroundItemState(f.display, GroundItemState.NORMAL)
        doReturn("item-princessDollar10k").`when`(f.metadata).getMagicItemId(f.original)
        doReturn(true).`when`(f.locks).isPlotMember(f.player, Location(f.world, 0.0, 0.0, 0.0))
        doReturn(LockService.LockMode.NONE).`when`(f.locks).getLockMode(f.display)

        for (account in WinningsAccount.entries) {
            val result = f.commerce.sellGroundItem(f.player, f.display, StoredPrice.Winnings(account, 10_000))
            assertFalse(result.success)
            assertEquals(Component.text("Notes cannot be sold for ${account.currencyName}"), result.message)
            assertEquals(GroundItemState.NORMAL, f.persistence.getGroundItemState(f.display))
        }

        assertTrue(f.commerce.sellGroundItem(f.player, f.display, StoredPrice.Coins("gold", 10)).success)
    }

    @Test fun aNoteAlreadyUpForWinningsCannotBeBought() {
        val f = Fixture()
        val winnings = f.winningsSale()
        f.economy.set(winnings, 30_000)
        doReturn("item-princessDollar10k").`when`(f.metadata).getMagicItemId(f.original)

        f.buy()

        assertStillForSale(f)
        assertEquals(30_000, f.economy.get(winnings))
        verify(f.player).sendMessage(Component.text("Notes cannot be bought with Princess Dollars", NamedTextColor.RED))
    }

    private fun assertStillForSale(f: Fixture) {
        assertEquals(GroundItemState.SALE, f.persistence.getGroundItemState(f.display))
        assertSame(f.original, f.stack)
        assertEquals(0, f.economy.get(buyAccount))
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
        val playerLocation = Location(world, 5.0, 0.0, 5.0)
        val original = mock(ItemStack::class.java)
        val payment = mock(ItemStack::class.java)
        var stack = original
        val persistence = PersistenceService(testPlugin())
        val runtime = GroundItemRuntimeStateService()
        val economy = FakeEconomy()
        val money = GroundItemMoney(economy, economy, FakeEconomy.COIN, FakeEconomy.NOTE_IDS)
        val inventory = mock(GroundItemInventoryService::class.java)
        val locks = mock(LockService::class.java)
        val paymentModels = mutableListOf<NamespacedKey>()
        var removed = false
        /** Thrown when the display is given the SOLD OUT sign's look. */
        var signLookFails: Throwable? = null
        val placement = mock(PlacementService::class.java)
        val metadata = mock(GroundItemMetadataService::class.java)
        val transform = Transformation(Vector3f(), Quaternionf(), Vector3f(0.5f), Quaternionf())
        val carried = mock(ItemStack::class.java)
        val collectorInventory = mock(org.bukkit.inventory.PlayerInventory::class.java)
        /** The display a listing put back up spawns as. */
        val listing = mock(ItemDisplay::class.java)
        var listingRemoved = false
        val commerce: GroundItemCommerceService

        /**
         * The collector carries 3 bread, the sold item, in their inventory, stands without sneaking and has an empty
         * main hand; a listing put back up spawns as [listing], tagged as the real spawn tags it.
         */
        fun collectorCarriesTheItem() {
            doReturn(carried).`when`(collectorInventory).getItem(0)
            val hand = mock(ItemStack::class.java)
            doReturn(true).`when`(hand).isEmpty
            doReturn(hand).`when`(collectorInventory).itemInMainHand
            doReturn(collectorInventory).`when`(collector).inventory
            doReturn(false).`when`(collector).isSneaking
            doReturn(playerLocation).`when`(collector).location
            doReturn("Collector").`when`(collector).name
            doReturn(carried).`when`(carried).clone()
            doReturn(3).`when`(carried).amount
            doReturn("bread").`when`(metadata).getMagicItemId(carried)
            doReturn(0.5f).`when`(placement).scaleForStack(carried)
            doReturn(0.5f).`when`(placement).minimumScaleForStack(carried)
            doReturn(FakePersistentDataContainer()).`when`(listing).persistentDataContainer
            doReturn(UUID(0, 51)).`when`(listing).uniqueId
            doAnswer { listingRemoved = true; null }.`when`(listing).remove()
            doReturn(transform).`when`(listing).transformation
            doReturn(carried).`when`(listing).itemStack
            doAnswer {
                persistence.tagDisplay(listing)
                persistence.setFace(listing, BlockFace.UP)
                listing
            }.`when`(placement).spawnDisplayEntity(
                PlacementService.Placement(Location(world, 0.0, 0.0, 0.0), transform, BlockFace.UP),
                carried,
                "Collector",
            )
        }

        /** The plot the display stands on already has as many sale items as it may. */
        fun plotIsFull() {
            val sale = mock(ItemDisplay::class.java)
            doReturn(FakePersistentDataContainer()).`when`(sale).persistentDataContainer
            doReturn(Location(world, 0.0, 0.0, 0.0)).`when`(sale).location
            doReturn(world).`when`(sale).world
            persistence.tagDisplay(sale)
            persistence.setGroundItemState(sale, GroundItemState.SALE)
            val sales = List(com.danidipp.sneakygrounditems.config.Constants.PLOT_SALE_ITEM_LIMIT) { sale }
            doReturn(sales).`when`(world).getEntitiesByClass(ItemDisplay::class.java)
            doReturn(world).`when`(display).world
            doReturn("plot").`when`(locks).plotIdAt(Location(world, 0.0, 0.0, 0.0))
        }

        /** The collector carries nothing of the sold item; [emptyHand] says whether their main hand is empty. */
        fun collectorCarries(sneaking: Boolean = false, emptyHand: Boolean = true) {
            val playerInventory = mock(org.bukkit.inventory.PlayerInventory::class.java)
            val hand = mock(ItemStack::class.java)
            doReturn(emptyHand).`when`(hand).isEmpty
            doReturn(hand).`when`(playerInventory).itemInMainHand
            doReturn(playerInventory).`when`(collector).inventory
            doReturn(sneaking).`when`(collector).isSneaking
            doReturn(playerLocation).`when`(collector).location
        }

        /**
         * The display is for sale for 10 gold of the buyer's [account], whose type a plugin here registered when
         * [registered]; answers the buyer's account of it.
         */
        fun winningsSale(account: WinningsAccount = WinningsAccount.PONY, registered: Boolean = true): Account {
            if (registered) economy.register(AccountType.of(account.typeId, AccountType.Owner.CHARACTER))
            persistence.setStoredPrice(display, StoredPrice.Winnings(account, 10))
            return Account.of(account.typeId, UUID.fromString(buyerWallet.key()))
        }

        fun assertNotRestocked() {
            assertFalse(removed, "the sign stays")
            assertFalse(persistence.isGroundItemDisplay(listing), "nothing was put up")
            verify(collectorInventory, never()).setItem(anyInt(), any())
        }

        fun soldOutSign() {
            persistence.setGroundItemState(display, GroundItemState.SOLD_OUT)
            persistence.setSaleMagicItemId(display, "bread")
            persistence.setSaleItemAmount(display, 3)
        }

        /** The purchase menu as it opens now. */
        fun menu() = PurchaseMenuHolder(id, persistence.getStoredPrice(display) ?: StoredPrice.Coins("gold", 10), stack)

        fun buy(menu: PurchaseMenuHolder = menu(), service: GroundItemCommerceService = commerce) {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<org.bukkit.entity.Entity> { Bukkit.getEntity(id) }.thenReturn(display)
                service.handlePurchaseConfirmation(player, menu)
            }
        }

        init {
            economy.online(buyer, UUID.fromString(buyerWallet.key()))
            economy.online(collectorId, UUID.fromString(collectorWallet.key()))
            doReturn(buyer).`when`(player).uniqueId
            doReturn(world).`when`(player).world
            doReturn(playerLocation).`when`(player).location
            doReturn(collectorId).`when`(collector).uniqueId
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
            doReturn(Component.text("Bread")).`when`(original).effectiveName()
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
                RetiredPriceLog(Logger.getLogger("test"), persistence, money), metadata,
                runtime, inventory,
                mock(GroundItemEffectsService::class.java), mock(GroundItemAuditService::class.java),
                { model ->
                    if (model == GroundItemCommerceService.SOLD_OUT_SIGN_MODEL) signLookFails?.let { throw it }
                    paymentModels += model
                    payment
                },
            )
        }

    }
}
