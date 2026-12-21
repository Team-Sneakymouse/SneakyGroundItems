package com.danidipp.sneakygrounditems.interaction

import com.danidipp.sneakygrounditems.SneakyGroundItems
import com.danidipp.sneakygrounditems.commerce.GroundItemCommerceService
import com.danidipp.sneakygrounditems.commerce.GroundItemTheftService
import com.danidipp.sneakygrounditems.display.GroundItemDisplayService
import com.danidipp.sneakygrounditems.display.PlacementService
import com.danidipp.sneakygrounditems.integration.coreprotect.GroundItemAuditService
import com.danidipp.sneakygrounditems.integration.magicspells.GroundItemMetadataService
import com.danidipp.sneakygrounditems.lock.LockService
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import com.danidipp.sneakygrounditems.runtime.GroundItemRuntimeStateService
import com.danidipp.sneakygrounditems.testutil.testPlugin
import org.bukkit.FluidCollisionMode
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.block.BlockFace
import org.bukkit.entity.Item
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.PlayerInventory
import org.bukkit.util.RayTraceResult
import org.bukkit.util.Transformation
import org.joml.Quaternionf
import org.joml.Vector3f
import org.mockito.Mockito.*
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A drop becomes a ground item only once no other plugin has cancelled it. */
class GroundItemDropTest {
    @Test
    fun placingWaitsForMonitor() {
        val priorities = GroundItemInteractionListener::class.java.declaredMethods
            .filter { it.parameterTypes.contentEquals(arrayOf(PlayerDropItemEvent::class.java)) }
            .associate { it.name to it.getAnnotation(EventHandler::class.java).priority }

        assertEquals(mapOf("onPlayerDropItemEarly" to EventPriority.NORMAL, "onPlayerDropItem" to EventPriority.MONITOR), priorities)
    }

    @Test
    fun aDropNobodyCancelsBecomesAGroundItem() {
        val f = Fixture()

        f.drop()

        f.assertPlaced()
    }

    @Test
    fun aDropCancelledLaterPlacesAndMergesNothing() {
        for (merges in listOf(false, true)) {
            val f = Fixture()
            if (merges) f.mergesNearby()

            f.drop { it.isCancelled = true }

            f.assertUntouched()
        }
    }

    @Test
    fun anItemAnotherPluginTookPlacesNothing() {
        val f = Fixture()

        f.drop { doReturn(true).`when`(f.item).isDead }

        f.assertUntouched()
    }

    @Test
    fun aPermissionTakenAwayOnlyForTheFirstPrioritiesStillStopsIt() {
        val f = Fixture()
        doReturn(false).`when`(f.player).hasPermission("sneakygrounditems.use")

        f.drop { doReturn(true).`when`(f.player).hasPermission("sneakygrounditems.use") }

        f.assertUntouched()
    }

    @Test
    fun aSecondDropWithinTheCooldownIsCancelledBeforeLaterListenersSeeIt() {
        val f = Fixture()
        f.runtime.markGroundItemCreated(f.player.uniqueId)

        f.drop { assertTrue(it.isCancelled) }

        f.assertUntouched()
    }

    @Test
    fun aDropOntoANearbyStackMergesEvenWithinTheCooldown() {
        val f = Fixture()
        f.runtime.markGroundItemCreated(f.player.uniqueId)
        f.mergesNearby()

        f.drop { assertFalse(it.isCancelled) }

        verify(f.placement).mergeIntoNearbyDisplay(f.at, f.stack)
        verify(f.item).remove()
    }

    private class Fixture {
        val world = mock(World::class.java)
        val eye = Location(world, 0.5, 65.6, 0.5, 0f, 90f)
        val at = Location(world, 0.5, 64.0, 0.5)
        val stack = mock(ItemStack::class.java)
        val item = mock(Item::class.java)
        val player = mock(Player::class.java)
        val placement = mock(PlacementService::class.java)
        val runtime = GroundItemRuntimeStateService()
        val event = PlayerDropItemEvent(player, item)
        private val spot = PlacementService.Placement(at, Transformation(Vector3f(), Quaternionf(), Vector3f(1f), Quaternionf()), BlockFace.UP)
        private val service = GroundItemInteractionService(
            plugin = mock(SneakyGroundItems::class.java),
            persistence = PersistenceService(testPlugin()),
            lockService = mock(LockService::class.java),
            placementService = placement,
            displayService = mock(GroundItemDisplayService::class.java),
            commerceService = mock(GroundItemCommerceService::class.java),
            theftService = mock(GroundItemTheftService::class.java),
            metadataService = mock(GroundItemMetadataService::class.java),
            lookupService = mock(GroundItemLookupService::class.java),
            runtimeState = runtime,
            effectsService = mock(GroundItemEffectsService::class.java),
            inventoryService = mock(GroundItemInventoryService::class.java),
            auditService = mock(GroundItemAuditService::class.java),
        )
        private val listener = GroundItemInteractionListener(service)

        init {
            doReturn(UUID(1, 1)).`when`(player).uniqueId
            doReturn("Dropper").`when`(player).name
            doReturn(world).`when`(player).world
            doReturn(eye).`when`(player).eyeLocation
            doReturn(eye).`when`(player).location
            doReturn(mock(PlayerInventory::class.java)).`when`(player).inventory
            doReturn(true).`when`(player).hasPermission("sneakygrounditems.use")
            doReturn(stack).`when`(item).itemStack
            doReturn(stack).`when`(stack).clone()
            doReturn(RayTraceResult(at.toVector(), BlockFace.UP)).`when`(world)
                .rayTraceBlocks(eye, eye.direction, REACH, FluidCollisionMode.NEVER, true)
            doReturn(spot).`when`(placement).buildPlacement(0f, at, BlockFace.UP, stack)
            doReturn(true).`when`(placement).spawnDisplay(spot, stack, "Dropper")
        }

        fun mergesNearby() {
            val target = mock(ItemDisplay::class.java)
            doReturn(at).`when`(target).location
            doReturn(true).`when`(placement).canMergeIntoNearbyDisplay(at, stack)
            doReturn(PlacementService.MergeResult(target, 1, 0)).`when`(placement).mergeIntoNearbyDisplay(at, stack)
        }

        /** The event as the server runs it, with [between] standing for the other plugins' HIGH and HIGHEST listeners. */
        fun drop(between: (PlayerDropItemEvent) -> Unit = {}) {
            // the reach attribute needs a running server
            mockStatic(Class.forName("com.danidipp.sneakygrounditems.interaction.GroundItemReachKt")).use { reach ->
                reach.`when`<Double> { player.groundItemReach() }.thenReturn(REACH)
                listener.onPlayerDropItemEarly(event)
                between(event)
                listener.onPlayerDropItem(event)
            }
        }

        fun assertPlaced() {
            verify(placement).spawnDisplay(spot, stack, "Dropper")
            verify(item).remove()
            assertFalse(event.isCancelled)
        }

        fun assertUntouched() {
            verify(placement, never()).spawnDisplay(spot, stack, "Dropper")
            verify(placement, never()).mergeIntoNearbyDisplay(at, stack)
            verify(item, never()).remove()
        }
    }

    private companion object {
        const val REACH = 4.5
    }
}
