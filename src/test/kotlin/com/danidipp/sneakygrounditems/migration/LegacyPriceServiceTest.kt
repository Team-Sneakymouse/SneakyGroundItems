package com.danidipp.sneakygrounditems.migration

import com.danidipp.sneakygrounditems.commerce.FakeEconomy
import com.danidipp.sneakygrounditems.commerce.GroundItemMoney
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import com.danidipp.sneakygrounditems.testutil.FakePersistentDataContainer
import com.danidipp.sneakygrounditems.testutil.snapshot
import com.danidipp.sneakygrounditems.testutil.testPlugin
import com.sneakyeconomy.api.Account
import com.sneakyeconomy.api.Posted
import org.bukkit.Location
import org.bukkit.entity.ItemDisplay
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import java.util.UUID
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LegacyPriceServiceTest {
    private val persistence = PersistenceService(testPlugin())
    private val economy = FakeEconomy()
    private val money = GroundItemMoney(economy, economy, FakeEconomy.COIN).also { it.register().join() }
    private val warnings = mutableListOf<String>()
    private val logger = Logger.getAnonymousLogger().apply {
        useParentHandlers = false
        addHandler(object : Handler() {
            override fun publish(record: LogRecord) { warnings += record.message }
            override fun flush() {}
            override fun close() {}
        })
    }
    private val service = LegacyPriceService(logger, persistence, money)

    /** A new instance on the same books is what a restart is: it remembers nothing of the last server run. */
    private fun restarted() = LegacyPriceService(logger, persistence, money)

    @Test fun anOldPaymentDisplayMovesItsMoneyOnceInARunAndAfterARestartAndKeepsItsOldKeys() {
        val display = display(UUID(0, 1), GroundItemState.PAYMENT, StoredPrice.Coins("gold", 4))
        val before = display.persistentDataContainer.snapshot()

        service.seen(listOf(display))
        assertEquals(before, display.persistentDataContainer.snapshot())
        service.seen(listOf(display))
        service.seen(display)
        assertEquals(before, display.persistentDataContainer.snapshot())
        assertEquals(1, economy.sentLater.size, "a display answered in this run is not sent again")
        assertFalse(service.isMoving(display))

        val next = restarted()
        assertTrue(next.isMoving(display), "a new run has not heard the answer yet")
        next.seen(display)

        assertEquals(before, display.persistentDataContainer.snapshot())
        assertEquals(2, economy.sentLater.size)
        assertFalse(next.isMoving(display))
        assertEquals(10_000, economy.get(money.account(display.uniqueId)))
        assertEquals(-10_000, economy.get(Account.world(GroundItemMoney.MIGRATION)))
        assertEquals(1, economy.journal.size)
        assertEquals("${GroundItemMoney.MIGRATION}:${display.uniqueId}", economy.journal.single().key().orElseThrow())
    }

    @Test fun aCrashBeforeTheTransferReachedTheBooksMovesItOnceOnTheNextSighting() {
        val display = display(UUID(0, 2), GroundItemState.PAYMENT, StoredPrice.Coins("penny", 30))
        val before = display.persistentDataContainer.snapshot()
        economy.holdLater = true
        service.seen(display)
        service.seen(display)
        assertTrue(service.isMoving(display))
        assertEquals(1, economy.sentLater.size, "a display whose transfer is on its way is not sent again")
        economy.crash()
        economy.holdLater = false

        val next = restarted()
        next.seen(display)

        assertEquals(30, economy.get(money.account(display.uniqueId)))
        assertEquals(1, economy.journal.size)
        assertFalse(next.isMoving(display))
        assertEquals(before, display.persistentDataContainer.snapshot())
    }

    @Test fun aRefusalMovesNothingAndTheNextSightingMovesIt() {
        val display = display(UUID(0, 6), GroundItemState.PAYMENT, StoredPrice.Coins("silver", 3))
        val before = display.persistentDataContainer.snapshot()
        economy.refuseWith = Posted.Away(money.account(display.uniqueId))

        service.seen(display)

        assertEquals(0, economy.get(money.account(display.uniqueId)))
        assertTrue(service.isMoving(display))
        assertEquals(1, warnings.size)

        economy.refuseWith = null
        service.seen(display)

        assertEquals(150, economy.get(money.account(display.uniqueId)))
        assertEquals(1, economy.journal.size)
        assertFalse(service.isMoving(display))
        assertEquals(before, display.persistentDataContainer.snapshot())
    }

    @Test fun salesAndNewPaymentsMoveNothingAndAreNotWritten() {
        val sale = display(UUID(0, 3), GroundItemState.SALE, StoredPrice.Coins("gold", 4))
        val payment = display(UUID(0, 4), GroundItemState.PAYMENT, StoredPrice.Coins("gold", 4))
        persistence.setPaidIntoEconomy(payment, true)
        val testBuildPayment = display(UUID(0, 8), GroundItemState.PAYMENT, StoredPrice.Base(500))
        val displays = listOf(sale, payment, testBuildPayment)
        val before = displays.map { it.persistentDataContainer.snapshot() }

        service.seen(displays)

        assertEquals(0, economy.sentLater.size, "a payment its buyer paid into the economy has the same price keys as an old one but nothing to move in")
        assertEquals(before, displays.map { it.persistentDataContainer.snapshot() })
        for (display in displays) assertFalse(service.isMoving(display))
    }

    @Test fun anItemPricedInDiamondStaysAsItIsAndIsLoggedOnce() {
        val payment = display(UUID(0, 5), GroundItemState.PAYMENT, StoredPrice.Coins("diamond", 2))
        val sale = display(UUID(0, 7), GroundItemState.SALE, StoredPrice.Coins("mythril", 1))
        val before = listOf(payment, sale).map { it.persistentDataContainer.snapshot() }

        service.seen(listOf(payment, sale))
        service.seen(payment)
        service.seen(sale)

        assertEquals(0, economy.sentLater.size)
        assertEquals(before, listOf(payment, sale).map { it.persistentDataContainer.snapshot() })
        assertEquals(2, warnings.size)
    }

    private fun display(id: UUID, state: GroundItemState, price: StoredPrice): ItemDisplay {
        val display = mock(ItemDisplay::class.java)
        doReturn(FakePersistentDataContainer()).`when`(display).persistentDataContainer
        doReturn(id).`when`(display).uniqueId
        doReturn(true).`when`(display).isValid
        doReturn(Location(null, 1.0, 2.0, 3.0)).`when`(display).location
        persistence.tagDisplay(display)
        persistence.setGroundItemState(display, state)
        persistence.setStoredPrice(display, price)
        return display
    }
}
