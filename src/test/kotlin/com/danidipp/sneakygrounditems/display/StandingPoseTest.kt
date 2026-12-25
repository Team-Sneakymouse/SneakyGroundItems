package com.danidipp.sneakygrounditems.display

import com.danidipp.sneakygrounditems.lock.LockService
import com.danidipp.sneakygrounditems.lock.NoPlots
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import com.danidipp.sneakygrounditems.testutil.FakePersistentDataContainer
import com.danidipp.sneakygrounditems.testutil.fakeItemDisplay
import com.danidipp.sneakygrounditems.testutil.testPlugin
import org.bukkit.Location
import org.bukkit.block.BlockFace
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import org.bukkit.persistence.PersistentDataType
import org.bukkit.util.Transformation
import org.joml.Vector3f
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class StandingPoseTest {
    private val persistence = PersistenceService(testPlugin())
    private val service = PlacementService(persistence, LockService(persistence, NoPlots))
    private val pose = StandingPose(height = 1.12f, depth = 0.4f)

    private fun stack(stand: String?): ItemStack {
        val data = FakePersistentDataContainer()
        if (stand != null) data.set(StandingPose.KEY, PersistentDataType.STRING, stand)
        val meta = mock(ItemMeta::class.java)
        doReturn(data).`when`(meta).persistentDataContainer
        val stack = mock(ItemStack::class.java)
        doReturn(meta).`when`(stack).itemMeta
        doReturn(1).`when`(stack).amount
        doReturn(1).`when`(stack).maxStackSize
        return stack
    }

    private fun placed(stand: String?, face: BlockFace, yaw: Float = 0f): Transformation =
        service.buildPlacement(yaw, Location(null, 0.0, 0.0, 0.0), face, stack(stand)).transformation

    /** Where a point of the front-out view lands: x and y from its middle, z out of its back. */
    private fun Transformation.at(x: Float, y: Float, z: Float): Vector3f =
        leftRotation.transform(Vector3f(x, y, z).mul(scale)).add(translation)

    @Test
    fun readsHeightAndDepth() {
        fun read(value: String?) = StandingPose.of(stack(value))
        assertEquals(pose, read(" 1.12  0.4 "))
        assertEquals(StandingPose(1.12f, 0f), read("1.12"))
        for (bad in listOf(null, "", "true", "0", "-1", "NaN", "1 x", "1 1 1")) assertNull(read(bad), "$bad")
    }

    @Test
    fun standsExactlyOnTheFloorFacingWhoPutItDown() {
        for (yaw in listOf(0f, 90f, -37f, 180f)) {
            val t = placed("1.12 0.4", BlockFace.UP, yaw)
            for (x in listOf(-0.3f, 0.3f)) for (z in listOf(0f, 0.4f)) {
                assertEquals(0f, t.at(x, -0.56f, z).y, 1e-5f, "its base is on the floor")
                assertEquals(1.12f * t.scale.y, t.at(x, 0.56f, z).y, 1e-5f)
            }
            val middle = t.at(0f, 0f, 0.2f)
            assertEquals(0f, middle.x, 1e-5f)
            assertEquals(0f, middle.z, 1e-5f)
            val front = t.leftRotation.transform(Vector3f(0f, 0f, 1f))
            val look = Location(null, 0.0, 0.0, 0.0, yaw, 0f).direction
            assertEquals(-1.0, front.x * look.x + front.z * look.z, 1e-5)
        }
    }

    @Test
    fun aStandingItemSaysHowHighItsTopIs() {
        val t = placed("1.12 0.4", BlockFace.UP)
        assertEquals(1.12f * t.scale.y, assertNotNull(t.standingTop), 1e-5f)
        assertNull(t.lyingDown().standingTop)
        assertNull(placed(null, BlockFace.UP).standingTop)
        assertNull(placed("1.12 0.4", BlockFace.NORTH).standingTop)
    }

    @Test
    fun itemsWithoutTheSettingAndWallsAndCeilingsAreAsBefore() {
        for (face in listOf(BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST)) {
            val plain = placed(null, face, 25f)
            assertEquals(Vector3f(), plain.translation)
            val out = plain.leftRotation.transform(Vector3f(0f, 0f, 1f))
            assertTrue(out.equals(Vector3f(face.modX.toFloat(), face.modY.toFloat(), face.modZ.toFloat()), 1e-5f), "$face")
            assertSame(plain, plain.posedAs(null))
            if (face != BlockFace.UP) assertSame(plain, plain.posedAs(pose))
        }
    }

    @Test
    fun keepsStandingAtAnotherSizeAndLiesDownForItsCoin() {
        val flat = placed(null, BlockFace.UP, 25f)
        val standing = flat.posedAs(pose)
        assertSame(standing, standing.posedAs(pose))

        val bigger = service.rescaleTransformation(standing, 1.5f).posedAs(pose)
        assertEquals(0f, bigger.at(0f, -0.56f, 0f).y, 1e-5f)

        val coin = bigger.posedAs(null)
        assertEquals(Vector3f(), coin.translation)
        assertTrue(coin.leftRotation.equals(flat.leftRotation, 1e-5f))
        assertTrue(coin.posedAs(pose).translation.equals(bigger.translation, 1e-5f))
        assertTrue(service.deriveFace(fakeItemDisplay(standing)) == BlockFace.UP)
    }
}
