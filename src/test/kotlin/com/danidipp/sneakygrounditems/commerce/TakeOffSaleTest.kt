package com.danidipp.sneakygrounditems.commerce

import com.danidipp.sneakygrounditems.display.GroundItemDisplayService
import com.danidipp.sneakygrounditems.display.PlacementService
import com.danidipp.sneakygrounditems.integration.coreprotect.GroundItemAuditService
import com.danidipp.sneakygrounditems.integration.magicspells.GroundItemMetadataService
import com.danidipp.sneakygrounditems.interaction.GroundItemEffectsService
import com.danidipp.sneakygrounditems.interaction.GroundItemInventoryService
import com.danidipp.sneakygrounditems.lock.LockService
import com.danidipp.sneakygrounditems.lock.PlotLookup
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
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.Location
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

/** The Price Gun's Unlock and Showoff on a sale item, with real PDC and the real lock rules. */
class TakeOffSaleTest {
    @Test fun unlockLeavesANormalUnlockedItemWithNothingOfTheSale() {
        val f = Fixture()
        val normal = f.beforeSale
        f.everythingASaleCanCarry()

        val result = f.take(f.member, showoff = false)

        assertEquals(LockService.Outcome.CHANGED, result.outcome)
        assertEquals(Component.text("Bread").append(Component.text(" is no longer for sale")), result.message)
        assertEquals(normal, f.display.persistentDataContainer.snapshot(), "exactly the data it had before it was for sale")
        assertEquals(GroundItemState.NORMAL, f.persistence.getGroundItemState(f.display))
        assertEquals(LockService.LockMode.NONE, f.locks.getLockMode(f.display))
        verify(f.display).transformation = f.fullSize
        verify(f.display, never()).remove()
        assertFalse(f.runtime.isResolutionPending(f.id))
    }

    @Test fun showoffLeavesAShowoffLockedItemWithNothingOfTheSale() {
        val f = Fixture()
        f.everythingASaleCanCarry()

        val result = f.take(f.member, showoff = true)

        assertEquals(LockService.Outcome.CHANGED, result.outcome)
        assertEquals(Component.text("Bread").append(Component.text(" is no longer for sale and is now on show")), result.message)
        assertEquals(GroundItemState.NORMAL, f.persistence.getGroundItemState(f.display))
        assertEquals(LockService.LockMode.PLOT, f.locks.getLockMode(f.display))
        assertTrue(f.locks.isShowoff(f.display))
        assertNull(f.persistence.getStoredPrice(f.display))
        assertFalse(f.persistence.isRestocked(f.display))

        f.locks.unlock(f.member, f.display)
        assertEquals(f.beforeSale, f.display.persistentDataContainer.snapshot(), "nothing of the sale comes back after the lock")
    }

    @Test fun whoeverIsNotAMemberOfThePlotChangesNothingNotEvenStaff() {
        for (showoff in listOf(false, true)) {
            val f = Fixture()
            doReturn(true).`when`(f.stranger).hasPermission(anyString())
            val before = f.display.persistentDataContainer.snapshot()

            val result = f.take(f.stranger, showoff)

            assertEquals(LockService.Outcome.DENIED, result.outcome)
            assertEquals(Component.text("You must be a plot member where the ground item is placed"), result.message)
            assertEquals(before, f.display.persistentDataContainer.snapshot())
            assertFalse(f.runtime.isResolutionPending(f.id))
        }
    }

    @Test fun paymentsStolenItemsAndSoldOutSignsAreNeverTouched() {
        for (state in listOf(GroundItemState.PAYMENT, GroundItemState.STOLEN, GroundItemState.SOLD_OUT)) for (showoff in listOf(false, true)) {
            val f = Fixture()
            f.everythingASaleCanCarry()
            f.persistence.setGroundItemState(f.display, state)
            val before = f.display.persistentDataContainer.snapshot()

            assertEquals(LockService.Outcome.DENIED, f.take(f.member, showoff).outcome)
            // what the gun calls for these states
            if (showoff) f.locks.lock(f.member, f.display, showoff = true) else f.locks.unlock(f.member, f.display)

            assertEquals(before, f.display.persistentDataContainer.snapshot(), "$state")
        }
    }

    @Test fun aMemberTakesAWinningsSaleOffSale() {
        val f = Fixture()
        f.persistence.setStoredPrice(f.display, StoredPrice.Winnings(WinningsAccount.PONY, 10))

        assertEquals(LockService.Outcome.CHANGED, f.take(f.member, showoff = false).outcome)

        assertNull(f.persistence.getStoredPrice(f.display))
    }

    @Test fun aBuyerWithTheMenuOpenPaysNothingOnceItIsOffSale() {
        val f = Fixture()
        f.take(f.member, showoff = false)

        f.buy()

        assertTrue(f.economy.charges.isEmpty())
        verify(f.stranger).sendMessage("This item is no longer for sale")
        verifyNoInteractions(f.inventory)
    }

    @Test fun anItemBeingBoughtIsNotTakenOffSale() {
        val f = Fixture()
        val before = f.display.persistentDataContainer.snapshot()
        assertTrue(f.runtime.tryBeginDisplayResolution(f.id))

        assertEquals(LockService.Outcome.DENIED, f.take(f.member, showoff = true).outcome)

        assertEquals(before, f.display.persistentDataContainer.snapshot())
        assertTrue(f.runtime.isResolutionPending(f.id), "the purchase keeps its guard")
    }

    @Test fun onceBoughtTheMoneyStays() {
        val f = Fixture()
        f.economy.set(f.buyerWallet, 60_000)
        f.buy()

        assertEquals(LockService.Outcome.DENIED, f.take(f.member, showoff = false).outcome)

        assertEquals(GroundItemState.PAYMENT, f.persistence.getGroundItemState(f.display))
        assertEquals(StoredPrice.Coins("gold", 10), f.persistence.getStoredPrice(f.display))
        assertEquals(1, f.economy.charges.size)
    }

    @Test fun plainLockStillLeavesASaleAlone() {
        val f = Fixture()
        val before = f.display.persistentDataContainer.snapshot()

        val result = f.locks.lock(f.member, f.display)

        assertEquals(LockService.Outcome.UNCHANGED, result.outcome)
        assertEquals(before, f.display.persistentDataContainer.snapshot())
    }

    private class Fixture {
        val id = UUID(0, 50)
        val buyerWallet = Account.wallet(UUID(2, 1))
        val member = mock(Player::class.java)
        val stranger = mock(Player::class.java)
        val world = mock(World::class.java)
        val display = mock(ItemDisplay::class.java)
        val stack = mock(ItemStack::class.java)
        val persistence = PersistenceService(testPlugin())
        val runtime = GroundItemRuntimeStateService()
        val economy = FakeEconomy()
        val money = GroundItemMoney(economy, economy, FakeEconomy.COIN, FakeEconomy.NOTE_IDS)
        val inventory = mock(GroundItemInventoryService::class.java)
        val placement = mock(PlacementService::class.java)
        val fullSize = Transformation(Vector3f(), Quaternionf(), Vector3f(2f), Quaternionf())
        val locks = LockService(persistence, object : PlotLookup {
            override val isReady = true
            override fun plotIdAt(location: Location) = "plot"
            override fun isMember(player: Player, plotId: String) = player === member
        })
        val beforeSale: Map<*, *>
        private val commerce: GroundItemCommerceService

        fun take(player: Player, showoff: Boolean) = commerce.takeOffSale(player, display, showoff)

        fun everythingASaleCanCarry() {
            persistence.setRestocked(display, true)
            persistence.setSaleMagicItemId(display, "bread")
            persistence.setSaleItemAmount(display, 3)
        }

        fun buy() {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<org.bukkit.entity.Entity> { Bukkit.getEntity(id) }.thenReturn(display)
                commerce.handlePurchaseConfirmation(stranger, PurchaseMenuHolder(id, StoredPrice.Coins("gold", 10), stack))
            }
        }

        init {
            val small = Transformation(Vector3f(), Quaternionf(), Vector3f(0.5f), Quaternionf())
            val metadata = mock(GroundItemMetadataService::class.java)
            economy.online(UUID(1, 1), UUID.fromString(buyerWallet.key()))
            doReturn(UUID(1, 1)).`when`(stranger).uniqueId
            doReturn(world).`when`(stranger).world
            doReturn(Location(world, 5.0, 0.0, 5.0)).`when`(stranger).location
            doReturn(FakePersistentDataContainer()).`when`(display).persistentDataContainer
            doReturn(id).`when`(display).uniqueId
            doReturn(true).`when`(display).isValid
            doReturn(Location(world, 0.0, 0.0, 0.0)).`when`(display).location
            doReturn(small).`when`(display).transformation
            doReturn(stack).`when`(display).itemStack
            doReturn(stack).`when`(stack).clone()
            doReturn(3).`when`(stack).amount
            doReturn(Component.text("Bread")).`when`(stack).displayName()
            doReturn(Component.text("Bread")).`when`(stack).effectiveName()
            doReturn("bread").`when`(metadata).getMagicItemId(stack)
            doReturn(0.5f).`when`(placement).displayScale(display)
            doReturn(2f).`when`(placement).scaleForStack(stack)
            doReturn(small).`when`(placement).rescaleTransformation(small, 0.5f)
            doReturn(fullSize).`when`(placement).rescaleTransformation(small, 2f)
            doReturn(emptyList<ItemStack>()).`when`(inventory).giveCollectedItem(stranger, stack)
            persistence.tagDisplay(display)
            persistence.setFace(display, BlockFace.UP)
            persistence.setCreatorName(display, "Seller")
            beforeSale = display.persistentDataContainer.snapshot()
            persistence.setGroundItemState(display, GroundItemState.SALE)
            persistence.setPrice(display, "gold", 10)
            commerce = GroundItemCommerceService(
                testPlugin(), persistence, locks, placement, GroundItemDisplayService(persistence, locks, placement, metadata), money,
                RetiredPriceLog(Logger.getLogger("test"), persistence, money), metadata, runtime, inventory,
                mock(GroundItemEffectsService::class.java), mock(GroundItemAuditService::class.java),
                { mock(ItemStack::class.java) },
            )
        }
    }
}
