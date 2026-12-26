package com.danidipp.sneakygrounditems.commerce

import com.danidipp.sneakygrounditems.SneakyGroundItems
import com.danidipp.sneakygrounditems.display.GroundItemDisplayService
import com.danidipp.sneakygrounditems.display.PlacementService
import com.danidipp.sneakygrounditems.integration.magicspells.GroundItemMetadataService
import com.danidipp.sneakygrounditems.integration.magicspells.MagicSpellsCommands
import com.danidipp.sneakygrounditems.interaction.GroundItemLookupService
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.model.SaleSnapshot
import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import com.danidipp.sneakygrounditems.runtime.GroundItemRuntimeStateService
import com.danidipp.sneakygrounditems.testutil.FakePersistentDataContainer
import com.danidipp.sneakygrounditems.testutil.testPlugin
import com.sneakyitems.api.SneakyItemsAPI
import com.sneakyutils.signals.ChronicleEvent
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.OfflinePlayer
import org.bukkit.World
import org.bukkit.command.ConsoleCommandSender
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.Player
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin
import org.bukkit.plugin.PluginManager
import org.bukkit.plugin.RegisteredListener
import org.bukkit.util.Transformation
import org.joml.Quaternionf
import org.joml.Vector3f
import org.mockito.Mockito.*
import java.util.UUID
import kotlin.test.*

class GroundItemTheftPresentationTest {
    @Test fun restorationCommitsSaleDataWithoutAnyPresentation() {
        val f = Fixture()
        val restored = mock(ItemStack::class.java)
        doReturn(restored).`when`(restored).clone()
        val console = mock(ConsoleCommandSender::class.java)
        mockStatic(SneakyItemsAPI::class.java).use { items ->
            items.`when`<ItemStack> { SneakyItemsAPI.getItemStack("bread") }.thenReturn(restored)
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<ConsoleCommandSender> { Bukkit.getConsoleSender() }.thenReturn(console)
                bukkit.`when`<Boolean> { Bukkit.dispatchCommand(console, MagicSpellsCommands.shopliftingNotice("Dani")) }.thenReturn(true)
                f.theft.restoreStolenGroundItem(f.player, f.display)
            }
        }
        assertEquals(GroundItemState.SALE, f.persistence.getGroundItemState(f.display))
        // A sale stolen before the economy comes back with its price as it was written; reading converts it.
        assertEquals(StoredPrice.Coins("gold", 10), f.persistence.getStoredPrice(f.display))
        assertNull(f.persistence.getSaleSnapshot(f.display))
        verify(f.display, times(1)).setItemStack(restored)
        verify(restored).amount = 3
        assertFalse(f.runtime.isResolutionPending(f.id))
    }

    @Test fun incompleteRestorationDataStillRejectsRestoration() {
        val f = Fixture()
        f.persistence.setSaleSnapshot(f.display, null)
        f.theft.restoreStolenGroundItem(f.player, f.display)
        assertEquals(GroundItemState.STOLEN, f.persistence.getGroundItemState(f.display))
        verify(f.display, never()).setItemStack(any(ItemStack::class.java))
        verify(f.player).sendMessage("This stolen item has incomplete data")
        assertFalse(f.runtime.isResolutionPending(f.id))
    }

    /** sneakygrounditems.item_stolen as the recorder receives it. */
    @Test fun aTheftReportNamesItemAmountAndOwnerAndWhereItStood() {
        val f = Fixture()
        val shop = mock(World::class.java)
        doReturn(UUID(0, 5)).`when`(shop).uid
        doReturn(Location(shop, 1.0, 2.0, 3.0)).`when`(f.display).location
        doReturn(UUID(0, 61)).`when`(f.player).uniqueId
        val seller = mock(OfflinePlayer::class.java)
        doReturn(UUID(0, 7)).`when`(seller).uniqueId
        val stolen = f.persistence.getSaleSnapshot(f.display)!!

        val heard = mutableListOf<Any>()
        val recorder = mock(Plugin::class.java)
        ChronicleEvent.getHandlerList().register(RegisteredListener(object : Listener {}, { _, _ -> }, EventPriority.MONITOR, recorder, false))
        val events = mock(PluginManager::class.java) { call -> if (call.method.name == "callEvent") heard.add(call.getArgument(0)); null }
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<PluginManager> { Bukkit.getPluginManager() }.thenReturn(events)
                bukkit.`when`<Boolean> { Bukkit.isPrimaryThread() }.thenReturn(true)
                bukkit.`when`<World> { Bukkit.getWorld(UUID(0, 5)) }.thenReturn(shop)
                bukkit.`when`<OfflinePlayer> { Bukkit.getOfflinePlayerIfCached("Seller") }.thenReturn(seller)
                f.persistence.setCreatorName(f.display, "Seller")
                f.theft.reportStolen(f.player, f.display, stolen)
                f.persistence.setCreatorName(f.display, "Renamed Since")
                f.theft.reportStolen(f.player, f.display, stolen)
            }
        } finally {
            ChronicleEvent.getHandlerList().unregister(recorder)
        }

        val (known, unknown) = heard.map { it as ChronicleEvent }
        assertEquals("sneakygrounditems.item_stolen", known.type)
        assertEquals(UUID(0, 61), known.actor?.account)
        assertEquals(listOf(UUID(0, 7)), known.targets.map { it.account })
        assertEquals(listOf("item:bread"), known.things.map { it.toString() })
        assertEquals(mapOf<String, Any>("amount" to 3L), known.details)
        assertEquals(ChronicleEvent.Place(UUID(0, 5), 1.0, 2.0, 3.0), known.place)
        assertTrue(unknown.targets.isEmpty())
    }

    private class Fixture {
        val id = UUID(0, 60)
        val display = mock(ItemDisplay::class.java)
        val player = mock(Player::class.java)
        val persistence = PersistenceService(testPlugin())
        val runtime = GroundItemRuntimeStateService()
        val theft: GroundItemTheftService
        init {
            doReturn(FakePersistentDataContainer()).`when`(display).persistentDataContainer
            doReturn(id).`when`(display).uniqueId
            doReturn(Transformation(Vector3f(), Quaternionf(), Vector3f(0.5f), Quaternionf())).`when`(display).transformation
            doReturn("Dani").`when`(player).name
            persistence.setGroundItemState(display, GroundItemState.STOLEN)
            persistence.setSaleSnapshot(display, SaleSnapshot("bread", 3, StoredPrice.Coins("gold", 10), Vector3f(0.8f)))
            theft = GroundItemTheftService(
                mock(SneakyGroundItems::class.java), persistence, mock(PlacementService::class.java),
                mock(GroundItemDisplayService::class.java), mock(GroundItemMetadataService::class.java),
                mock(GroundItemLookupService::class.java), runtime,
            )
        }
    }
}
