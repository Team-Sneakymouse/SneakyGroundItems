package com.danidipp.sneakygrounditems.display

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.joml.Matrix3f
import org.joml.Vector3f
import java.nio.file.Files
import java.nio.file.Path
import java.util.logging.Logger
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isDirectory
import kotlin.io.path.name
import kotlin.io.path.reader

/**
 * How far each CraftEngine item's model reaches out of a ground item, read from CraftEngine's resource folders on the
 * server (`plugins/CraftEngine/resources/<module>/configuration` item ids and `blueprint/` .bbmodel files). Items
 * whose model is a plain pack file, not a blueprint, are not known here; their labels keep the default lift.
 *
 * Measured in blocks at entity scale 1, in the item display's own frame as ground items render it (FIXED transform,
 * then the display entity's half turn about Y): [Reach.out] along +Z, which [PlacementService] turns towards the face
 * the item lies on, and [Reach.up] along +Y, which stays world up on walls.
 *
 * [refresh] walks the folders and re-reads only files whose modification time changed; run it off the server thread.
 * Reads ([reach], [version]) are safe from any thread.
 */
internal class ModelHeights(private val resources: Path, private val logger: Logger) {
    data class Reach(val out: Float, val up: Float)

    private data class Cached<T>(val modified: Long, val value: T)

    @Volatile private var reaches: Map<String, Reach> = emptyMap()
    @Volatile var version: Long = 0
        private set

    private val blueprintCache = HashMap<Path, Cached<Reach?>>()
    private val configCache = HashMap<Path, Cached<Map<String, String>>>()

    /** The reach of the item model [model] (`namespace:id`), or null when no blueprint for it is known. */
    fun reach(model: String): Reach? = reaches[model]

    @Synchronized
    fun refresh() {
        if (!resources.isDirectory()) return
        val blueprints = HashMap<String, Path>()
        val configs = ArrayList<Path>()
        Files.walk(resources).use { paths ->
            for (path in paths) {
                val text = path.invariantSeparatorsPathString
                when {
                    path.extension == "bbmodel" -> {
                        val rel = text.substringAfter("/blueprint/", "")
                        if (rel.isNotEmpty()) blueprints.putIfAbsent(rel.removeSuffix(".bbmodel").lowercase(), path)
                    }
                    (path.extension == "yml" || path.extension == "yaml") && "/configuration/" in text -> configs.add(path)
                }
            }
        }

        val itemBlueprints = HashMap<String, String>()
        for (config in configs) {
            itemBlueprints.putAll(cached(configCache, config, ::readItemBlueprints) ?: continue)
        }
        val next = HashMap<String, Reach>()
        for ((item, blueprint) in itemBlueprints) {
            val file = blueprints[blueprint.lowercase().removeSuffix(".bbmodel")] ?: continue
            next[item] = cached(blueprintCache, file, ::readReach) ?: continue
        }
        blueprintCache.keys.retainAll(blueprints.values.toSet())
        configCache.keys.retainAll(configs.toSet())
        if (next != reaches) {
            reaches = next
            version++
        }
    }

    private fun <T> cached(cache: HashMap<Path, Cached<T>>, path: Path, read: (Path) -> T): T? {
        val modified = try { Files.getLastModifiedTime(path).toMillis() } catch (_: Exception) { return null }
        cache[path]?.takeIf { it.modified == modified }?.let { return it.value }
        val value = try { read(path) } catch (failed: Exception) {
            logger.fine("Skipping ${path.name} for ground-item label heights: $failed")
            return null
        }
        cache[path] = Cached(modified, value)
        return value
    }

    companion object {
        /** `items:` ids in a CraftEngine config mapped to the first `blueprint:` found under each item's model. */
        fun readItemBlueprints(path: Path): Map<String, String> {
            val yaml = path.reader().use { YamlConfiguration.loadConfiguration(it) }
            val items = yaml.getConfigurationSection("items") ?: return emptyMap()
            val out = HashMap<String, String>()
            for (id in items.getKeys(false)) {
                val item = items.getConfigurationSection(id) ?: continue
                findBlueprint(item.get("model"))?.let { out[id] = it }
            }
            return out
        }

        private fun findBlueprint(node: Any?): String? = when (node) {
            is ConfigurationSection -> (node.get("blueprint") as? String)
                ?: node.getKeys(false).firstNotNullOfOrNull { findBlueprint(node.get(it)) }
            is Map<*, *> -> (node["blueprint"] as? String) ?: node.values.firstNotNullOfOrNull(::findBlueprint)
            is List<*> -> node.firstNotNullOfOrNull(::findBlueprint)
            else -> null
        }

        fun readReach(path: Path): Reach? = path.reader().use { reader ->
            val json = JsonReader(reader)
            val cubes = ArrayList<Cube>()
            var fixed = Fixed()
            json.beginObject()
            while (json.hasNext()) {
                when (json.nextName()) {
                    "elements" -> {
                        json.beginArray()
                        while (json.hasNext()) readCube(json)?.let(cubes::add)
                        json.endArray()
                    }
                    "display" -> fixed = readFixed(json)
                    else -> json.skipValue()
                }
            }
            reach(cubes, fixed)
        }

        internal data class Cube(val from: Vector3f, val to: Vector3f, val origin: Vector3f, val rotation: Vector3f)

        internal data class Fixed(
            val rotation: Vector3f = Vector3f(),
            val translation: Vector3f = Vector3f(),
            val scale: Vector3f = Vector3f(1f),
        )

        /** The reach of [cubes] (model units, 0..16 per block) shown with [fixed] the way an item display draws them. */
        internal fun reach(cubes: List<Cube>, fixed: Fixed): Reach? {
            if (cubes.isEmpty()) return null
            val itemRotation = Matrix3f().rotationXYZ(rad(fixed.rotation.x), rad(fixed.rotation.y), rad(fixed.rotation.z))
            val translation = Vector3f(fixed.translation).div(16f).apply {
                x = x.coerceIn(-5f, 5f); y = y.coerceIn(-5f, 5f); z = z.coerceIn(-5f, 5f)
            }
            var out = Float.NEGATIVE_INFINITY
            var up = Float.NEGATIVE_INFINITY
            for (cube in cubes) {
                val cubeRotation = Matrix3f().rotationZYX(rad(cube.rotation.z), rad(cube.rotation.y), rad(cube.rotation.x))
                for (corner in 0 until 8) {
                    val p = Vector3f(
                        if (corner and 1 == 0) cube.from.x else cube.to.x,
                        if (corner and 2 == 0) cube.from.y else cube.to.y,
                        if (corner and 4 == 0) cube.from.z else cube.to.z,
                    )
                    p.sub(cube.origin).mul(cubeRotation).add(cube.origin)
                    p.sub(8f, 8f, 8f).div(16f).mul(fixed.scale).mul(itemRotation).add(translation)
                    // the display entity draws its item turned half a turn about Y: z -> -z
                    out = maxOf(out, -p.z)
                    up = maxOf(up, p.y)
                }
            }
            return Reach(out, up)
        }

        private fun rad(degrees: Float) = Math.toRadians(degrees.toDouble()).toFloat()

        private fun readCube(json: JsonReader): Cube? {
            var type = "cube"
            var from: Vector3f? = null
            var to: Vector3f? = null
            var origin = Vector3f(8f)
            var rotation = Vector3f()
            var visible = true
            json.beginObject()
            while (json.hasNext()) {
                when (json.nextName()) {
                    "type" -> type = json.nextString()
                    "from" -> from = readVector(json)
                    "to" -> to = readVector(json)
                    "origin" -> origin = readVector(json)
                    "rotation" -> rotation = readVector(json)
                    "visibility" -> visible = if (json.peek() == JsonToken.BOOLEAN) json.nextBoolean() else { json.skipValue(); true }
                    else -> json.skipValue()
                }
            }
            json.endObject()
            if (type != "cube" || !visible) return null
            return Cube(from ?: return null, to ?: return null, origin, rotation)
        }

        private fun readFixed(json: JsonReader): Fixed {
            var fixed = Fixed()
            json.beginObject()
            while (json.hasNext()) {
                if (json.nextName() != "fixed") { json.skipValue(); continue }
                var rotation = Vector3f()
                var translation = Vector3f()
                var scale = Vector3f(1f)
                json.beginObject()
                while (json.hasNext()) {
                    when (json.nextName()) {
                        "rotation" -> rotation = readVector(json)
                        "translation" -> translation = readVector(json)
                        "scale" -> scale = readVector(json)
                        else -> json.skipValue()
                    }
                }
                json.endObject()
                fixed = Fixed(rotation, translation, scale)
            }
            json.endObject()
            return fixed
        }

        private fun readVector(json: JsonReader): Vector3f {
            val values = FloatArray(3)
            var i = 0
            json.beginArray()
            while (json.hasNext()) {
                val value = json.nextDouble().toFloat()
                if (i < 3) values[i] = value
                i++
            }
            json.endArray()
            return Vector3f(values[0], values[1], values[2])
        }
    }
}
