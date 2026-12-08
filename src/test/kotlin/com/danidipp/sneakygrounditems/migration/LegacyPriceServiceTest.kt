package com.danidipp.sneakygrounditems.migration

import com.danidipp.sneakygrounditems.commerce.FakeEconomy
import com.danidipp.sneakygrounditems.commerce.GroundItemMoney
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import com.danidipp.sneakygrounditems.testutil.FakePersistentDataContainer
import com.danidipp.sneakygrounditems.testutil.testPlugin
import com.sneakyeconomy.api.Account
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

    @Test fun anOldPaymentDisplayMovesItsMoneyInOnceHoweverOftenItIsSeen() {
        val display = display(UUID(0, 1), GroundItemState.PAYMENT, StoredPrice.Legacy("gold", 4))

        service.seen(listOf(display))
        service.seen(listOf(display))
        service.seen(display)

        assertEquals(10_000, economy.get(money.account(display.uniqueId)))
        assertEquals(-10_000, economy.get(Account.world(GroundItemMoney.MIGRATION)))
        assertEquals(1, economy.journal.size)
        assertEquals("${GroundItemMoney.MIGRATION}:${display.uniqueId}", economy.journal.single().key().orElseThrow())
        assertEquals(StoredPrice.Base(10_000), persistence.getStoredPrice(display))
    }

    @Test fun aDisplayWhoseMarkWasLostIsMarkedAgainWithoutMovingMoneyTwice() {
        val display = display(UUID(0, 2), GroundItemState.PAYMENT, StoredPrice.Legacy("penny", 30))
        service.seen(display)
        persistence.setStoredPrice(display, StoredPrice.Legacy("penny", 30)) // the chunk was saved before the mark

        service.seen(display)

        assertEquals(30, economy.get(money.account(display.uniqueId)))
        assertEquals(1, economy.journal.size)
        assertEquals(StoredPrice.Base(30), persistence.getStoredPrice(display))
    }

    @Test fun salesAndNewPaymentsMoveNothing() {
        service.seen(listOf(
            display(UUID(0, 3), GroundItemState.SALE, StoredPrice.Legacy("gold", 4)),
            display(UUID(0, 4), GroundItemState.PAYMENT, StoredPrice.Base(500)),
        ))

        assertEquals(0, economy.journal.size)
    }

    @Test fun anItemPricedInDiamondStaysAsItIsAndIsLoggedOnce() {
        val display = display(UUID(0, 5), GroundItemState.PAYMENT, StoredPrice.Legacy("diamond", 2))

        service.seen(listOf(display))
        service.seen(display)

        assertEquals(0, economy.journal.size)
        assertEquals(StoredPrice.Legacy("diamond", 2), persistence.getStoredPrice(display))
        assertEquals(1, warnings.size)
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
