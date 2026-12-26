package com.danidipp.sneakygrounditems.display

import com.danidipp.sneakygrounditems.display.labels.GroundItemLabel
import org.joml.Vector3f
import java.nio.file.Files
import java.util.logging.Logger
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ModelHeightsTest {
    private fun cube(fromY: Float, toY: Float, fromZ: Float = 7.5f, toZ: Float = 8.5f) =
        ModelHeights.Companion.Cube(Vector3f(0f, fromY, fromZ), Vector3f(16f, toY, toZ), Vector3f(8f), Vector3f())

    @Test fun aModelStandingOnItsBaseByTheTeamRuleReachesItsHeightOutOfTheFace() {
        // display.fixed [-90, 180, 0], lift -8: a 16-unit-tall model stands one block out of the surface
        val reach = ModelHeights.reach(listOf(cube(0f, 16f)), ModelHeights.Companion.Fixed(Vector3f(-90f, 180f, 0f), Vector3f(0f, 0f, -8f)))
        assertNotNull(reach)
        assertEquals(1.0f, reach.out, 1e-4f)
    }

    @Test fun aFlatSpriteBarelyReachesOut() {
        val reach = ModelHeights.reach(listOf(cube(0f, 16f)), ModelHeights.Companion.Fixed(Vector3f(0f, 180f, 0f)))
        assertNotNull(reach)
        assertEquals(1f / 32f, reach.out, 1e-4f)
        assertEquals(0.5f, reach.up, 1e-4f)
    }

    @Test fun theFixedScaleShrinksTheReach() {
        val reach = ModelHeights.reach(
            listOf(cube(0f, 16f)),
            ModelHeights.Companion.Fixed(Vector3f(-90f, 180f, 0f), Vector3f(0f, 0f, -4f), Vector3f(0.5f)),
        )
        assertNotNull(reach)
        assertEquals(0.5f, reach.out, 1e-4f)
    }

    @Test fun theLabelSitsAboveATallModelAndNeverLowerThanBefore() {
        assertEquals(GroundItemLabel.DEFAULT_LIFT, GroundItemLabel.liftFor(null, 1f))
        assertEquals(GroundItemLabel.DEFAULT_LIFT, GroundItemLabel.liftFor(0.03f, 1f))
        assertEquals(1.0f * 0.8f + 0.12f, GroundItemLabel.liftFor(1.0f, 0.8f), 1e-4f)
    }

    @Test fun itemsAreMatchedToTheirBlueprintsFromCraftEngineFolders() {
        val root = Files.createTempDirectory("ce")
        val module = root.resolve("dev")
        module.resolve("configuration/food").createDirectories()
        module.resolve("blueprint/cakes").createDirectories()
        module.resolve("configuration/food/cake.yml").writeText(
            """
            items:
              lom:tall_cake:
                material: paper
                model:
                  type: minecraft:select
                  cases:
                    - when: x
                      model:
                        type: model
                        path: lom:item/food/tall_cake
                        blueprint: cakes/tall_cake
              lom:flat_thing:
                material: paper
                model:
                  type: model
                  path: lom:item/flat
            """.trimIndent(),
        )
        module.resolve("blueprint/cakes/tall_cake.bbmodel").writeText(
            """
            {"meta": {"model_format": "java_block"}, "textures": [{"source": "data:image/png;base64,AAAA"}],
             "elements": [{"type": "cube", "from": [0, 0, 7.5], "to": [16, 16, 8.5], "origin": [8, 8, 8], "rotation": [0, 0, 0]}],
             "display": {"gui": {"rotation": [30, 45, 0]}, "fixed": {"rotation": [-90, 180, 0], "translation": [0, 0, -8], "scale": [1, 1, 1]}}}
            """.trimIndent(),
        )

        val heights = ModelHeights(root, Logger.getLogger("test"))
        heights.refresh()

        assertEquals(1.0f, assertNotNull(heights.reach("lom:tall_cake")).out, 1e-4f)
        assertNull(heights.reach("lom:flat_thing"))
        assertEquals(1, heights.version)
        heights.refresh()
        assertEquals(1, heights.version, "nothing changed, nothing to rebuild")
    }
}
