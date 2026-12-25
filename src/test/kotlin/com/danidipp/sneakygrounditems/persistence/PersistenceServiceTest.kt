package com.danidipp.sneakygrounditems.persistence

import com.danidipp.sneakygrounditems.lock.LockService
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.model.SaleSnapshot
import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.model.WinningsAccount
import com.danidipp.sneakygrounditems.testutil.FakePersistentDataHolder
import com.danidipp.sneakygrounditems.testutil.fakeItemDisplay
import com.danidipp.sneakygrounditems.testutil.snapshot
import com.danidipp.sneakygrounditems.testutil.testPlugin
import org.bukkit.NamespacedKey
import org.bukkit.block.BlockFace
import org.bukkit.persistence.PersistentDataType
import org.bukkit.util.Transformation
import org.joml.Quaternionf
import org.joml.Vector3f
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class PersistenceServiceTest {
    private val persistence = PersistenceService(testPlugin())

    @Test
    fun commerceDataRoundTripsThroughHolder() {
        val holder = FakePersistentDataHolder()
        val partnerUuid = UUID.randomUUID()

        persistence.setGroundItemState(holder, GroundItemState.SALE)
        persistence.setPrice(holder, "penny", 100)
        persistence.setSaleMagicItemId(holder, "copper_ring")
        persistence.setSaleItemAmount(holder, 3)
        persistence.setPartnerUuid(holder, partnerUuid)
        persistence.setFace(holder, BlockFace.WEST)

        assertEquals(GroundItemState.SALE, persistence.getGroundItemState(holder))
        assertEquals(StoredPrice.Coins("penny", 100), persistence.getStoredPrice(holder))
        assertEquals("copper_ring", persistence.getSaleMagicItemId(holder))
        assertEquals(3, persistence.getSaleItemAmount(holder))
        assertEquals(partnerUuid, persistence.getPartnerUuid(holder))
        assertEquals(BlockFace.WEST, persistence.getFace(holder))
    }

    @Test
    fun aPriceIsWrittenAsTheCoinsIdAndTheCountAsBeforeTheEconomy() {
        val holder = FakePersistentDataHolder()
        val data = holder.persistentDataContainer

        persistence.setPrice(holder, "penny", 100)

        assertEquals("penny", data.get(NamespacedKey("sneakygrounditemstest", "ground_item_currency"), PersistentDataType.STRING))
        assertEquals("100", data.get(NamespacedKey("sneakygrounditemstest", "ground_item_price"), PersistentDataType.STRING))
        assertEquals(2, data.keys.size)
    }

    @Test
    fun aPriceWrittenBeforeTheEconomyIsReadAsItsUnitAndCountWithoutWriting() {
        val holder = FakePersistentDataHolder()
        val data = holder.persistentDataContainer
        data.set(NamespacedKey("sneakygrounditemstest", "ground_item_currency"), PersistentDataType.STRING, "silver")
        data.set(NamespacedKey("sneakygrounditemstest", "ground_item_price"), PersistentDataType.STRING, "42")

        val before = data.snapshot()
        assertEquals(StoredPrice.Coins("silver", 42), persistence.getStoredPrice(holder))
        assertEquals(before, data.snapshot(), "reading an old price does not write")
    }

    @Test
    fun aWinningsPriceIsWrittenWithItsAccountTypeAsTheCurrencySoAnOlderJarReadsAnUnknownCoin() {
        val holder = FakePersistentDataHolder()
        val data = holder.persistentDataContainer

        persistence.setStoredPrice(holder, StoredPrice.Winnings(WinningsAccount.CASINO, 10_000))

        assertEquals("sneakycasino:winnings", data.get(NamespacedKey("sneakygrounditemstest", "ground_item_currency"), PersistentDataType.STRING))
        assertEquals("10000", data.get(NamespacedKey("sneakygrounditemstest", "ground_item_price"), PersistentDataType.STRING))
        assertEquals(2, data.keys.size)
        assertEquals(StoredPrice.Winnings(WinningsAccount.CASINO, 10_000), persistence.getStoredPrice(holder))
        persistence.setPrice(holder, "sneakyhorses:winnings", 5)
        assertEquals(StoredPrice.Winnings(WinningsAccount.PONY, 5), persistence.getStoredPrice(holder))
    }

    @Test
    fun clearCommerceDataResetsOptionalMetadata() {
        val holder = FakePersistentDataHolder()
        persistence.setGroundItemState(holder, GroundItemState.PAYMENT)
        persistence.setStoredPrice(holder, StoredPrice.Coins("diamond", 99))
        persistence.setSaleMagicItemId(holder, "copper_ring")
        persistence.setSaleItemAmount(holder, 3)
        persistence.setPartnerUuid(holder, UUID.randomUUID())

        persistence.clearCommerceData(holder)

        assertEquals(GroundItemState.NORMAL, persistence.getGroundItemState(holder))
        assertNull(persistence.getStoredPrice(holder))
        assertNull(persistence.getSaleMagicItemId(holder))
        assertNull(persistence.getSaleItemAmount(holder))
        assertNull(persistence.getPartnerUuid(holder))
    }

    @Test
    fun creatorNameRoundTripsThroughHolder() {
        val holder = FakePersistentDataHolder()

        persistence.setCreatorName(holder, "DaniDipp")

        assertEquals("DaniDipp", persistence.getCreatorName(holder))
    }

    @Test
    fun creatorNameCanBeCleared() {
        val holder = FakePersistentDataHolder()
        persistence.setCreatorName(holder, "DaniDipp")

        persistence.setCreatorName(holder, null)

        assertNull(persistence.getCreatorName(holder))
    }

    @Test
    fun stolenSaleSnapshotRoundTripsThroughHolder() {
        val holder = FakePersistentDataHolder()
        val snapshot = SaleSnapshot(
            magicItemId = "copper_ring",
            itemAmount = 3,
            price = StoredPrice.Coins("silver", 42),
            originalScale = Vector3f(0.75f, 0.75f, 0.75f),
        )

        persistence.setSaleSnapshot(holder, snapshot)

        assertEquals(snapshot, persistence.getSaleSnapshot(holder))
    }

    @Test
    fun incompleteStolenSaleSnapshotIsPreservedButNotResolved() {
        val holder = FakePersistentDataHolder()
        persistence.setGroundItemState(holder, GroundItemState.STOLEN)
        persistence.setSaleMagicItemId(holder, "copper_ring")

        assertNull(persistence.getSaleSnapshot(holder))
        assertEquals(GroundItemState.STOLEN, persistence.getGroundItemState(holder))
        assertEquals("copper_ring", persistence.getSaleMagicItemId(holder))
    }

    @Test
    fun plotLockRoundTripsAsDistinctLockMode() {
        val display = fakeItemDisplay(
            Transformation(
                Vector3f(),
                Quaternionf(),
                Vector3f(1f, 1f, 1f),
                Quaternionf(),
            ),
        )

        persistence.setPlotLock(display)

        assertEquals(LockService.LockMode.PLOT, persistence.getLockMode(display))
        assertNull(persistence.getTemporaryLockDate(display))
    }
}
