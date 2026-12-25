package com.danidipp.sneakygrounditems.display

import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType
import org.bukkit.util.Transformation
import org.joml.Quaternionf
import org.joml.Vector3f

/**
 * An item whose `fixed` view shows its front (it faces out of an item frame) lies on its back on a floor, like
 * everything facing out. With `grounditem_stand` on it, it stands up there instead, its front to whoever put it down.
 *
 * The value is how high its `fixed` view is, and optionally how deep, in blocks at ground scale 1: `"1.12 0.4"`. The
 * view is centred with its back on the frame, so lifted by half the height it stands exactly on the floor, and moved
 * back by half the depth it stands on the spot it was put.
 */
internal data class StandingPose(val height: Float, val depth: Float) {
    companion object {
        val KEY = NamespacedKey("magicspells", "magicspellpermanentdata_grounditem_stand")

        fun of(stack: ItemStack): StandingPose? = stack.itemMeta?.persistentDataContainer?.let(::of)

        fun of(data: PersistentDataContainer): StandingPose? {
            val raw = data.get(KEY, PersistentDataType.STRING) ?: return null
            val sizes = raw.trim().split(WHITESPACE).map { it.toFloatOrNull()?.takeIf(Float::isFinite) ?: return null }
            if (sizes.size > 2 || sizes[0] <= 0f) return null
            return StandingPose(sizes[0], sizes.getOrElse(1) { 0f }.coerceAtLeast(0f))
        }

        private val WHITESPACE = Regex("\\s+")
    }
}

/** Ground items only have a translation while they stand. */
private val Transformation.stands: Boolean get() = translation.y > 0f

/** How high above its spot a standing item's top is; null for one that lies, hangs or sits on a wall. */
internal val Transformation.standingTop: Float? get() = if (stands) translation.y * 2f else null

/** Standing items laid on their back again, on the same spot; anything else as it is. */
internal fun Transformation.lyingDown(): Transformation {
    if (!stands) return this
    return Transformation(
        Vector3f(),
        Quaternionf(leftRotation).rotateX((-Math.PI / 2.0).toFloat()),
        Vector3f(scale),
        Quaternionf(rightRotation),
    )
}

/** This placement for an item with [pose] (null: one that does not stand), at the scale it has. Walls and ceilings stay. */
internal fun Transformation.posedAs(pose: StandingPose?): Transformation {
    if (pose == null) return lyingDown()
    val upright = when {
        stands -> Quaternionf(leftRotation)
        leftRotation.transform(Vector3f(0f, 0f, 1f)).y > 0.99f -> Quaternionf(leftRotation).rotateX((Math.PI / 2.0).toFloat())
        else -> return this
    }
    val offset = upright.transform(Vector3f(0f, pose.height * scale.y / 2f, -pose.depth * scale.z / 2f))
    if (stands && offset.equals(translation, 1.0e-4f)) return this
    return Transformation(offset, upright, Vector3f(scale), Quaternionf(rightRotation))
}

internal fun Transformation.posedFor(stack: ItemStack): Transformation = posedAs(StandingPose.of(stack))
