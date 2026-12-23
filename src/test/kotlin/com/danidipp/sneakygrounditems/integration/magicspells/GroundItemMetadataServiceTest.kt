package com.danidipp.sneakygrounditems.integration.magicspells

import com.danidipp.sneakygrounditems.testutil.FakePersistentDataHolder
import com.danidipp.sneakygrounditems.testutil.testPlugin
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import org.bukkit.persistence.PersistentDataType
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GroundItemMetadataServiceTest {
    private val service = GroundItemMetadataService()
    private val placeableKey = NamespacedKey("magicspells", "magicspellpermanentdata_grounditem_placeable")

    @Test
    fun missingPlaceableTagAllowsPlacementByDefault() {
        assertFalse(service.isExplicitlyUnplaceable(FakePersistentDataHolder()))
    }

    @Test
    fun falsePlaceableTagDisablesPlacementCaseInsensitively() {
        assertTrue(service.isExplicitlyUnplaceable(holderWithPlaceableValue("false")))
        assertTrue(service.isExplicitlyUnplaceable(holderWithPlaceableValue("False")))
        assertTrue(service.isExplicitlyUnplaceable(holderWithPlaceableValue(" FALSE ")))
    }

    @Test
    fun nonFalsePlaceableTagAllowsPlacement() {
        assertFalse(service.isExplicitlyUnplaceable(holderWithPlaceableValue("true")))
        assertFalse(service.isExplicitlyUnplaceable(holderWithPlaceableValue("anything-else")))
    }

    @Test
    fun aStackMarkedBySneakyInventoryUtilsIsAMenuItem() {
        val holder = FakePersistentDataHolder()
        val meta = mock(ItemMeta::class.java)
        doReturn(holder.persistentDataContainer).`when`(meta).persistentDataContainer
        val stack = mock(ItemStack::class.java)
        doReturn(meta).`when`(stack).itemMeta
        assertFalse(service.isMenuItem(stack))

        // as SneakyInventoryUtils builds it: NamespacedKey(plugin, "guiItem")
        holder.persistentDataContainer.set(NamespacedKey(testPlugin("SneakyInventoryUtils"), "guiItem"), PersistentDataType.BOOLEAN, true)
        assertTrue(service.isMenuItem(stack))
    }

    @Test
    fun aDragonCoinItemIsToldByItsMarker() {
        assertFalse(service.isDragonCoinItem(FakePersistentDataHolder()))
        val marked = FakePersistentDataHolder().apply {
            persistentDataContainer.set(NamespacedKey("magicspells", "magicspellpermanentdata_dragon_coin_item"), PersistentDataType.STRING, "true")
        }
        assertTrue(service.isDragonCoinItem(marked))
        val present = FakePersistentDataHolder().apply {
            persistentDataContainer.set(NamespacedKey("sneakywrappingpaper", "dragon_gift"), PersistentDataType.STRING, "some-id")
        }
        assertTrue(service.isDragonCoinItem(present))
    }

    private fun holderWithPlaceableValue(value: String): FakePersistentDataHolder {
        return FakePersistentDataHolder().apply {
            persistentDataContainer.set(placeableKey, PersistentDataType.STRING, value)
        }
    }
}
