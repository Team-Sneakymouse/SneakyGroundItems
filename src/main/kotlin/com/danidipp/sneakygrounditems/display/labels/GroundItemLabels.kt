package com.danidipp.sneakygrounditems.display.labels

import com.danidipp.sneakygrounditems.commerce.GroundItemMoney
import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.display.ModelHeights
import com.danidipp.sneakygrounditems.display.PlacementService
import com.danidipp.sneakygrounditems.display.standingTop
import io.papermc.paper.datacomponent.DataComponentTypes
import com.danidipp.sneakygrounditems.integration.Probe
import com.danidipp.sneakygrounditems.display.labels.packet.PaperLabelPackets
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import org.bukkit.Bukkit
import org.bukkit.World
import org.bukkit.block.BlockFace
import org.bukkit.craftbukkit.entity.CraftItemDisplay
import org.bukkit.entity.ItemDisplay
import org.bukkit.plugin.Plugin
import java.util.UUID

/**
 * Observes real items; no commerce caller has to coordinate presentation.
 * [probe] (SneakyDiagnostics, optional) times the scan; null in tests. Section and count names are in the README.
 */
internal class GroundItemLabels(
    private val environment: LabelEnvironment,
    private val packets: LabelPackets,
    private val probe: Probe? = null,
) : AutoCloseable {
    private data class ViewerSession(
        val world: UUID,
        val connection: LabelPackets.Connection,
        var generation: Long = connection.generation,
        val visible: MutableMap<UUID, LabelSource> = mutableMapOf(),
    )

    private val sessions = mutableMapOf<UUID, ViewerSession>()
    private var task: AutoCloseable? = null
    private var tick = 0L
    private var closed = false
    private var nextWarning = 0L

    fun start() {
        check(!closed) { "A closed label module cannot be restarted" }
        if (task == null) task = environment.schedule(::observe)
    }

    private fun observe() {
        if (closed) return
        val token = probe?.start() ?: 0L
        try {
            scan(token)
        } finally {
            if (token != 0L) probe?.end("tick.labels", token)
        }
    }

    private fun scan(token: Long) {
        val timed = token != 0L
        val viewersStarted = if (timed) probe!!.start() else 0L
        val viewers = environment.viewers()
        if (timed) probe!!.end("labels.list-viewers", viewersStarted)
        val online = viewers.mapTo(mutableSetOf()) { it.id }
        for (id in sessions.keys.toList()) {
            if (id !in online) {
                try { sessions.remove(id)?.connection?.close() } catch (error: Exception) { warn(error) }
            }
        }
        var creationsLeft = MAX_CREATIONS_PER_TICK
        for (viewer in viewers) {
            try {
                var session = sessions[viewer.id]
                if (session != null && (session.world != viewer.world || !session.connection.isOpen)) {
                    session.connection.close()
                    sessions.remove(viewer.id)
                    session = null
                }
                if (session == null) {
                    session = ViewerSession(viewer.world, packets.open(viewer.id))
                    sessions[viewer.id] = session
                }
                val reset = session.generation != session.connection.generation
                if (reset) {
                    session.visible.clear()
                    session.generation = session.connection.generation
                }
                if (!reset && Math.floorMod(viewer.id.hashCode(), REFRESH_TICKS) != (tick % REFRESH_TICKS).toInt()) continue

                if (timed) probe!!.count("labels.viewers-refreshed")
                val nearbyStarted = if (timed) probe!!.start() else 0L
                val desired = try {
                    environment.nearby(viewer).asSequence()
                        .filter { it.world == viewer.world }
                        .filter { it.distanceSquared <= if (it.id in session.visible) LEAVE_RADIUS * LEAVE_RADIUS else ENTER_RADIUS * ENTER_RADIUS }
                        .associateBy { it.id }
                } finally {
                    if (timed) probe!!.end("labels.nearby", nearbyStarted)
                }
                if (timed) probe!!.count("labels.desired", desired.size.toLong())
                val updateStarted = if (timed) probe!!.start() else 0L
                try {
                    for (id in session.visible.keys.toList()) {
                        if (id !in desired) {
                            session.connection.hide(id)
                            session.visible.remove(id)
                            if (timed) probe!!.count("labels.hidden")
                        }
                    }
                    for ((id, source) in desired) {
                        val previous = session.visible[id]
                        if (previous?.samePresentation(source) == true) continue
                        if (previous == null) {
                            if (creationsLeft <= 0) {
                                if (timed) probe!!.count("labels.creations-deferred")
                                continue
                            }
                            creationsLeft--
                        }
                        try {
                            session.connection.show(source)
                            session.visible[id] = source
                            if (timed) probe!!.count(if (previous == null) "labels.created" else "labels.changed")
                        } catch (error: Exception) { warn(error) }
                    }
                } finally {
                    if (timed) probe!!.end("labels.update", updateStarted)
                }
            } catch (error: Exception) {
                warn(error)
            }
        }
        if (timed) sampleLevels(viewers.size)
        tick++
    }

    /** The plugin's single sampleDue site (this task runs every tick). */
    private fun sampleLevels(viewers: Int) {
        val p = probe ?: return
        if (!p.sampleDue()) return
        p.level("labels.viewers", viewers.toLong())
        p.level("labels.sessions", sessions.size.toLong())
        p.level("labels.visible", sessions.values.sumOf { it.visible.size }.toLong())
    }

    private fun warn(error: Exception) {
        if (tick < nextWarning) return
        nextWarning = tick + 1200
        environment.warning("Could not update a ground-item label; presentation will retry independently of commerce", error)
    }

    override fun close() {
        if (closed) return
        closed = true
        task?.close()
        task = null
        for (session in sessions.values) {
            try { session.connection.close() } catch (error: Exception) { warn(error) }
        }
        sessions.clear()
    }

    companion object {
        const val ENTER_RADIUS = 16.0
        const val LEAVE_RADIUS = 20.0
        const val REFRESH_TICKS = 10
        private const val MAX_CREATIONS_PER_TICK = 64

        /** [money] reads a stored price as its coin and count; an item priced in a unit the economy does not know has no label. */
        fun create(plugin: Plugin, persistence: PersistenceService, placement: PlacementService, money: GroundItemMoney, heights: ModelHeights, probe: Probe? = null) =
            GroundItemLabels(BukkitLabelEnvironment(plugin, persistence, placement, money, heights, probe), PaperLabelPackets(plugin), probe)
    }
}

/** All live Bukkit reads happen here, on the server thread. */
private class BukkitLabelEnvironment(
    private val plugin: Plugin,
    private val persistence: PersistenceService,
    private val placement: PlacementService,
    private val money: GroundItemMoney,
    private val heights: ModelHeights,
    private val probe: Probe?,
) : LabelEnvironment {
    /** What a label is built from. The stack counts by instance: setting an item's stack always stores a new one. */
    private data class LabelInputs(
        val stack: SameInstance,
        val state: GroundItemState,
        val showoff: Boolean,
        val price: StoredPrice?,
        val face: BlockFace?,
        val scale: Float,
        val standingTop: Float?,
        val heightsVersion: Long,
    )

    private val chunks = ChunkLabelCache<ItemDisplay>(GroundItemLabels.REFRESH_TICKS.toLong())
    private val labels = LabelMemo(maxIdleTicks = 3L * GroundItemLabels.REFRESH_TICKS)
    private var tick = 0L
    private var nextMalformedWarning = Long.MIN_VALUE

    override fun schedule(tick: () -> Unit): AutoCloseable {
        val task = Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            this.tick++
            if (this.tick % GroundItemLabels.REFRESH_TICKS == 0L) {
                chunks.prune(this.tick)
                labels.prune(this.tick)
            }
            tick()
        }, 1L, 1L)
        return AutoCloseable {
            task.cancel()
            chunks.clear()
            labels.clear()
        }
    }

    override fun viewers() = Bukkit.getOnlinePlayers().map { LabelViewer(it.uniqueId, it.world.uid) }

    override fun nearby(viewer: LabelViewer): List<LabelSource> {
        val player = Bukkit.getPlayer(viewer.id) ?: return emptyList()
        val world = player.world
        if (world.uid != viewer.world) return emptyList()
        val center = player.location
        val radius = GroundItemLabels.LEAVE_RADIUS
        val radiusSquared = radius * radius
        val sources = mutableListOf<LabelSource>()
        // Coarse check per chunk (horizontal only), then the exact distance per cached item.
        val inRange = ChunkLabelCache.chunksInRange(center.x, center.z, radius)
        probe?.count("labels.chunks-checked", inRange.size.toLong())
        for ((chunkX, chunkZ) in inRange) {
            for (item in chunks.get(world.uid, chunkX, chunkZ, tick) { readChunk(world, chunkX, chunkZ) }) {
                val dx = item.x - center.x
                val dy = item.y - center.y
                val dz = item.z - center.z
                val distance = dx * dx + dy * dy + dz * dz
                if (distance > radiusSquared) continue
                val display = item.handle
                if (!display.isValid || !player.canSee(display)) continue
                val label = item.label ?: continue
                sources += LabelSource(
                    item.id, world.uid, item.entityId, item.x, item.y, item.z, distance, label,
                    display.isTrackedBy(player),
                    display.passengers.filter { player.canSee(it) && it.isTrackedBy(player) }.map { it.entityId },
                )
            }
        }
        probe?.count("labels.candidates", sources.size.toLong())
        return sources
    }

    /**
     * Reads one chunk's labelled ground items: the only place that reads their ground-item PDC. Labels are built
     * later, only for items some viewer is within range of.
     * Only already-loaded chunks and entities are read; null leaves the chunk uncached so a later refresh retries.
     */
    private fun readChunk(world: World, chunkX: Int, chunkZ: Int): List<ChunkLabelItem<ItemDisplay>>? {
        if (!world.isChunkLoaded(chunkX, chunkZ) || !world.getChunkAt(chunkX, chunkZ).isEntitiesLoaded) {
            probe?.count("labels.chunks-unloaded")
            return null
        }
        val chunk = world.getChunkAt(chunkX, chunkZ)
        val readStarted = probe?.start() ?: 0L
        try {
            val entities = chunk.entities
            probe?.count("labels.chunks-read")
            probe?.count("labels.entities-read", entities.size.toLong())
            val items = ArrayList<ChunkLabelItem<ItemDisplay>>()
            for (entity in entities) {
                val item = entity as? ItemDisplay ?: continue
                if (!item.isValid || !persistence.isGroundItemDisplay(item)) continue
                val state = persistence.getGroundItemState(item)
                val showoff = state == GroundItemState.NORMAL && persistence.isShowoff(item)
                if (state == GroundItemState.NORMAL && !showoff) continue
                val position = item.location
                items += ChunkLabelItem(item, item.uniqueId, item.entityId, position.x, position.y, position.z) {
                    label(item, state, showoff)
                }
            }
            return items
        } finally {
            if (readStarted != 0L) probe?.end("labels.chunk-read", readStarted)
        }
    }

    /**
     * The item's label, rebuilt only when its inputs changed since it was last built. The live NMS stack is read
     * without the copy [ItemDisplay.getItemStack] makes; only its identity is kept.
     */
    private fun label(item: ItemDisplay, state: GroundItemState, showoff: Boolean): GroundItemLabel? {
        val price = persistence.getStoredPrice(item)
        val face = persistence.getFace(item)
        val inputs = LabelInputs(
            SameInstance((item as CraftItemDisplay).handle.itemStack), state, showoff, price, face,
            placement.displayScale(item), item.transformation.standingTop, heights.version,
        )
        var built = false
        val label = labels.get(item.uniqueId, inputs, tick) {
            built = true
            // Priced in diamond or mythril: no label, and RetiredPriceLog has logged it.
            if (state != GroundItemState.STOLEN && money.isRetired(price)) null
            else derive(item, state, showoff, price, face)
        }
        if (!built) probe?.count("labels.reused")
        return label
    }

    /** Builds the item's display name (CraftItemFactory.displayName) and derives the label; null when malformed. */
    private fun derive(
        item: ItemDisplay,
        state: GroundItemState,
        showoff: Boolean,
        price: StoredPrice?,
        face: BlockFace?,
    ): GroundItemLabel? {
        val deriveStarted = probe?.start() ?: 0L
        val label = try {
            val stack = item.itemStack
            val side = face ?: placement.deriveFace(item)
            GroundItemLabel.derive(state, stack.displayName(), stack.amount, price, side, showoff)?.let { derived ->
                val reach = stack.getData(DataComponentTypes.ITEM_MODEL)?.asString()?.let(heights::reach)
                val along = if (side == BlockFace.UP || side == BlockFace.DOWN) reach?.out else reach?.up
                // a standing item says itself how high it is; its scale is already in that
                val top = item.transformation.standingTop
                derived.copy(
                    lift = if (top != null) GroundItemLabel.liftFor(top, 1f)
                        else GroundItemLabel.liftFor(along, placement.displayScale(item)),
                )
            }
        } finally {
            if (deriveStarted != 0L) probe?.end("labels.derive", deriveStarted)
        }
        if (label == null) {
            val now = System.nanoTime()
            if (now >= nextMalformedWarning) {
                nextMalformedWarning = now + 60_000_000_000L
                plugin.logger.warning("Ground item ${item.uniqueId} has incomplete label data; its stored state was preserved")
            }
        }
        return label
    }

    override fun warning(message: String, cause: Exception) {
        plugin.logger.log(java.util.logging.Level.WARNING, message, cause)
    }
}
