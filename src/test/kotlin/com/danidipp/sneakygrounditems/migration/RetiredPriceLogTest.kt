package com.danidipp.sneakygrounditems.migration

import com.danidipp.sneakygrounditems.commerce.FakeEconomy
import com.danidipp.sneakygrounditems.commerce.GroundItemMoney
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import com.danidipp.sneakygrounditems.testutil.FakePersistentDataContainer
import com.danidipp.sneakygrounditems.testutil.snapshot
import com.danidipp.sneakygrounditems.testutil.testPlugin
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

class RetiredPriceLogTest {
    private val persistence = PersistenceService(testPlugin())
    private val economy = FakeEconomy()
    private val money = GroundItemMoney(economy, economy, FakeEconomy.COIN, FakeEconomy.NOTE_IDS)
    private val warnings = mutableListOf<String>()
    private val logger = Logger.getAnonymousLogger().apply {
        useParentHandlers = false
        addHandler(object : Handler() {
            override fun publish(record: LogRecord) { warnings += record.message }
            override fun flush() {}
            override fun close() {}
        })
    }
    private val log = RetiredPriceLog(logger, persistence, money)

    @Test fun anItemPricedInDiamondStaysAsItIsAndIsLoggedOnce() {
        val payment = display(UUID(0, 5), GroundItemState.PAYMENT, StoredPrice.Coins("diamond", 2))
        val sale = display(UUID(0, 7), GroundItemState.SALE, StoredPrice.Coins("mythril", 1))
        val gold = display(UUID(0, 8), GroundItemState.PAYMENT, StoredPrice.Coins("gold", 1))
        val sign = display(UUID(0, 9), GroundItemState.SOLD_OUT, StoredPrice.Coins("diamond", 2)) // holds no money
        val displays = listOf(payment, sale, gold, sign)
        val before = displays.map { it.persistentDataContainer.snapshot() }

        log.seen(displays)
        log.seen(payment)
        log.seen(sale)

        assertEquals(before, displays.map { it.persistentDataContainer.snapshot() })
        assertEquals(2, warnings.size)
        assertEquals(0, economy.journal.size)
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
