package com.danidipp.sneakygrounditems.display

import com.danidipp.sneakygrounditems.lock.LockService
import com.danidipp.sneakygrounditems.lock.NoPlots
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import com.danidipp.sneakygrounditems.testutil.fakeItemDisplay
import com.danidipp.sneakygrounditems.testutil.testPlugin
import org.bukkit.block.BlockFace
import org.bukkit.util.Transformation
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlacementServiceTest {
    private val persistence = PersistenceService(testPlugin())
    private val service = PlacementService(persistence, LockService(persistence, NoPlots))

    @Test
    fun rescaleTransformationPreservesOrientationAndUpdatesScale() {
        val original = Transformation(
            Vector3f(1f, 2f, 3f),
            Quaternionf().rotateY(0.5f),
            Vector3f(0.5f, 0.5f, 0.5f),
            Quaternionf().rotateX(0.25f),
        )

        val rescaled = service.rescaleTransformation(original, 1.75f)

        assertEquals(Vector3f(1f, 2f, 3f), rescaled.translation)
        assertEquals(Quaternionf(original.leftRotation), rescaled.leftRotation)
        assertEquals(Quaternionf(original.rightRotation), rescaled.rightRotation)
        assertEquals(Vector3f(1.75f, 1.75f, 1.75f), rescaled.scale)
    }

    @Test
    fun deriveFaceMatchesDisplayRotation() {
        val southDisplay = fakeItemDisplay(
            Transformation(
                Vector3f(),
                Quaternionf(),
                Vector3f(1f, 1f, 1f),
                Quaternionf(),
            ),
        )
        val northDisplay = fakeItemDisplay(
            Transformation(
                Vector3f(),
                Quaternionf().rotateY(PI.toFloat()),
                Vector3f(1f, 1f, 1f),
                Quaternionf(),
            ),
        )

        assertTrue(service.deriveFace(southDisplay).modZ > 0)
        assertTrue(service.deriveFace(northDisplay).modZ < 0)
    }

    @Test
    fun surfaceForFaceClassifiesBlockFace() {
        assertEquals(PlacementSurface.GROUND, service.surfaceForFace(BlockFace.UP))
        assertEquals(PlacementSurface.CEILING, service.surfaceForFace(BlockFace.DOWN))
        assertEquals(PlacementSurface.WALL, service.surfaceForFace(BlockFace.EAST))
    }

    @Test
    fun unstackableItemsUseMinimumScale() {
        assertEquals(0.5f, service.scaleForStackAmount(amount = 1, maxStackSize = 1, minScale = 0.5f, maxScale = 2.0f))
    }

    @Test
    fun stackableItemsInterpolateFromMinimumToMaximumScale() {
        assertEquals(0.5f, service.scaleForStackAmount(amount = 1, maxStackSize = 64, minScale = 0.5f, maxScale = 2.0f))
        assertEquals(2.0f, service.scaleForStackAmount(amount = 64, maxStackSize = 64, minScale = 0.5f, maxScale = 2.0f))
    }

    @Test
    fun selectionRadiusFollowsTheScaleUpToAFiveBlockItem() {
        fun radius(scale: Float) = service.selectionRadius(scale, scale)

        assertEquals(0.275, radius(0.55f), 1e-6)
        assertEquals(1.0, radius(2.0f), 1e-6)
        assertEquals(2.58065, radius(5.1613f), 1e-6)
        assertEquals(0.25, radius(0.1f), 1e-6)
        assertEquals(2.6, radius(50f), 1e-6)
    }

    @Test
    fun aBigStackForSaleIsSelectedNearTheSmallItemShown() {
        assertEquals(1.0, service.selectionRadius(shownScale = 0.55f, stackScale = 5.0394f), 1e-6)
    }
}
