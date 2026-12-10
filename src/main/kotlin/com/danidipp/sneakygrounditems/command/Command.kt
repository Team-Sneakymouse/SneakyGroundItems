package com.danidipp.sneakygrounditems.command

import com.danidipp.sneakygrounditems.commerce.GroundItemTheftService
import com.danidipp.sneakygrounditems.config.Constants
import com.danidipp.sneakygrounditems.interaction.GroundItemInteractionService
import com.danidipp.sneakygrounditems.interaction.GroundItemLookupService
import com.danidipp.sneakygrounditems.lock.LockService
import com.danidipp.sneakygrounditems.migration.GroundItemMigrationService
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.persistence.PersistenceService
import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.DoubleArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.ArgumentBuilder
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.SuggestionProvider
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import com.mojang.brigadier.tree.LiteralCommandNode
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.Player

internal class Command(
    private val persistence: PersistenceService,
    private val lookupService: GroundItemLookupService,
    private val interactionService: GroundItemInteractionService,
    private val theftService: GroundItemTheftService,
    private val migrationService: GroundItemMigrationService,
    private val lockService: LockService,
) {
    private val offlinePlayerSuggestions = SuggestionProvider<CommandSourceStack> { _, builder ->
        if (builder.remaining.isEmpty()) {
            builder.buildFuture()
        } else {
            suggest(Bukkit.getOfflinePlayers().mapNotNull { it.name }.sorted(), builder)
        }
    }

    fun build(): LiteralCommandNode<CommandSourceStack> =
        Commands.literal("grounditem")
            .requires { source ->
                source.sender.hasAnyPermission(
                    POP_PERMISSION,
                    STEAL_PERMISSION,
                    ADMIN_PERMISSION,
                    MODERATOR_PERMISSION,
                )
            }
            .executes { fail(it, "Missing subcommand. Usage: /grounditem <pop|steal|migrate|check> ...") }
            .then(buildPopCommand())
            .then(buildStealCommand())
            .then(buildMigrateCommand())
            .then(buildCheckCommand())
            .build()

    private fun buildPopCommand(): LiteralArgumentBuilder<CommandSourceStack> =
        Commands.literal("pop")
            .requires { it.sender.hasPermission(POP_PERMISSION) }
            .then(buildPopRaycastCommand())
            .then(buildPopCoordinatesCommand())

    private fun buildMigrateCommand(): LiteralArgumentBuilder<CommandSourceStack> =
        Commands.literal("migrate")
            .requires { it.sender.hasPermission(ADMIN_PERMISSION) }
            .executes { migrate(it, dryRun = false) }
            .then(
                Commands.literal("dry")
                    .executes { migrate(it, dryRun = true) }
            )

    private fun buildStealCommand(): LiteralArgumentBuilder<CommandSourceStack> =
        Commands.literal("steal")
            .requires { it.sender.hasPermission(STEAL_PERMISSION) }
            .executes(::steal)

    private fun buildCheckCommand(): LiteralArgumentBuilder<CommandSourceStack> =
        Commands.literal("check")
            .requires { it.sender.hasPermission(MODERATOR_PERMISSION) }
            .executes { checkRaycast(it) }
            .then(
                Commands.literal("plot")
                    .executes { checkPlot(it) }
            )
            .then(buildCheckRangeCommand())
            .then(
                Commands.argument("playerName", StringArgumentType.word())
                    .suggests(offlinePlayerSuggestions)
                    .executes { checkPlayer(it, StringArgumentType.getString(it, "playerName")) }
            )

    private fun buildCheckRangeCommand(): LiteralArgumentBuilder<CommandSourceStack> =
        Commands.literal("range")
            .executes { checkRange(it, DEFAULT_CHECK_RANGE) }
            .then(
                Commands.argument("range", DoubleArgumentType.doubleArg(0.0))
                    .executes { checkRange(it, DoubleArgumentType.getDouble(it, "range")) }
            )

    private fun buildPopRaycastCommand(): LiteralArgumentBuilder<CommandSourceStack> =
        Commands.literal("raycast")
            .executes { popRaycast(it, DEFAULT_POP_RADIUS) }
            .then(
                Commands.argument("radius", DoubleArgumentType.doubleArg(0.0))
                    .executes { popRaycast(it, DoubleArgumentType.getDouble(it, "radius")) }
            )

    private fun buildPopCoordinatesCommand(): ArgumentBuilder<CommandSourceStack, *> =
        Commands.argument("x", DoubleArgumentType.doubleArg())
            .then(
                Commands.argument("y", DoubleArgumentType.doubleArg())
                    .then(
                        Commands.argument("z", DoubleArgumentType.doubleArg())
                            .executes {
                                popCoordinates(
                                    it,
                                    DoubleArgumentType.getDouble(it, "x"),
                                    DoubleArgumentType.getDouble(it, "y"),
                                    DoubleArgumentType.getDouble(it, "z"),
                                    DEFAULT_POP_RADIUS,
                                )
                            }
                            .then(
                                Commands.argument("radius", DoubleArgumentType.doubleArg(0.0))
                                    .executes {
                                        popCoordinates(
                                            it,
                                            DoubleArgumentType.getDouble(it, "x"),
                                            DoubleArgumentType.getDouble(it, "y"),
                                            DoubleArgumentType.getDouble(it, "z"),
                                            DoubleArgumentType.getDouble(it, "radius"),
                                        )
                                    }
                            )
                    )
            )

    private fun steal(context: CommandContext<CommandSourceStack>): Int {
        val player = context.source.sender as? Player ?: return fail(context, "Only players can run /grounditem steal")
        val result = theftService.stealGroundItem(player)
        if (result.message != null) player.sendMessage(result.message)
        return if (result.success) Command.SINGLE_SUCCESS else 0
    }

    private fun migrate(context: CommandContext<CommandSourceStack>, dryRun: Boolean): Int {
        val player = context.source.sender as? Player ?: return fail(context, "Only players can run /grounditem migrate")
        return if (migrationService.startMigration(player, dryRun)) Command.SINGLE_SUCCESS else 0
    }

    private fun checkRaycast(context: CommandContext<CommandSourceStack>): Int {
        val player = context.source.sender as? Player ?: return fail(context, "Only players can run /grounditem check")
        val display = lookupService.findLookedAtGroundItem(player, Constants.CHECK_RAYCAST_DISTANCE)
            ?: return fail(context, "You are not looking at a ground item")

        val stack = display.itemStack
        val creatorName = persistence.getCreatorName(display) ?: UNKNOWN_CREATOR
        context.source.sender.sendMessage(
            Component.text("${stack.amount}x ")
                .append(stack.displayName())
                .append(Component.text(" was placed by $creatorName${statusSuffix(display)}")),
        )
        return Command.SINGLE_SUCCESS
    }

    private fun checkRange(context: CommandContext<CommandSourceStack>, range: Double): Int {
        val player = context.source.sender as? Player ?: return fail(context, "Only players can run /grounditem check range")
        val rangeSquared = range * range
        val center = player.location
        val world = player.world
        val counts = countGroundItems {
            it.world == world && it.location.distanceSquared(center) <= rangeSquared
        }

        context.source.sender.sendMessage(
            "Range contains ${counts.total} ground items " +
                "(${counts.saleSlots} sale slots: ${counts.activeSales} active, ${counts.stolen} stolen; ${counts.locked} locked)",
        )
        return Command.SINGLE_SUCCESS
    }

    private fun checkPlot(context: CommandContext<CommandSourceStack>): Int {
        val player = context.source.sender as? Player ?: return fail(context, "Only players can run /grounditem check plot")
        val plotId = lockService.plotIdAt(player.location)
            ?: return fail(context, "You are not standing in a plot")
        val world = player.world
        val counts = countGroundItems {
            it.world == world && lockService.plotIdAt(it.location) == plotId
        }

        context.source.sender.sendMessage(
            "$plotId contains ${counts.total} ground items " +
                "(${counts.saleSlots} sale slots: ${counts.activeSales} active, ${counts.stolen} stolen; ${counts.locked} locked)",
        )
        return Command.SINGLE_SUCCESS
    }

    private fun checkPlayer(context: CommandContext<CommandSourceStack>, playerName: String): Int {
        val resolvedName = resolveOfflinePlayerName(playerName)
        val counts = countGroundItems {
            persistence.getCreatorName(it)?.equals(resolvedName, ignoreCase = true) == true
        }

        context.source.sender.sendMessage(
            "$resolvedName placed ${counts.total} grounditems " +
                "(${counts.saleSlots} sale slots: ${counts.activeSales} active, ${counts.stolen} stolen; ${counts.locked} locked)",
        )
        return Command.SINGLE_SUCCESS
    }

    private fun popRaycast(context: CommandContext<CommandSourceStack>, radius: Double): Int {
        val player = context.source.sender as? Player ?: return 0
        val center = lookupService.findPopLocation(player) ?: return Command.SINGLE_SUCCESS
        interactionService.popGroundItems(center, radius)
        return Command.SINGLE_SUCCESS
    }

    private fun popCoordinates(
        context: CommandContext<CommandSourceStack>,
        x: Double,
        y: Double,
        z: Double,
        radius: Double,
    ): Int {
        val player = context.source.sender as? Player ?: return 0
        val center = player.location.clone().apply {
            this.x = x
            this.y = y
            this.z = z
        }
        interactionService.popGroundItems(center, radius)
        return Command.SINGLE_SUCCESS
    }

    private fun countGroundItems(predicate: (ItemDisplay) -> Boolean): GroundItemAuditCounts {
        return loadedGroundItemDisplays()
            .filter(predicate)
            .fold(GroundItemAuditCounts()) { counts, display ->
                val state = persistence.getGroundItemState(display)
                val activeSale = state == GroundItemState.SALE
                val stolen = state == GroundItemState.STOLEN
                val locked = isLocked(display)
                GroundItemAuditCounts(
                    total = counts.total + 1,
                    activeSales = counts.activeSales + if (activeSale) 1 else 0,
                    stolen = counts.stolen + if (stolen) 1 else 0,
                    locked = counts.locked + if (locked) 1 else 0,
                )
            }
    }

    private fun loadedGroundItemDisplays(): Sequence<ItemDisplay> {
        return Bukkit.getWorlds().asSequence()
            .flatMap { world -> world.loadedChunks.asSequence() }
            .flatMap { chunk -> chunk.entities.asSequence() }
            .filterIsInstance<ItemDisplay>()
            .filter(persistence::isGroundItemDisplay)
    }

    private fun isSellable(display: ItemDisplay): Boolean {
        return persistence.getGroundItemState(display) == GroundItemState.SALE
    }

    private fun isLocked(display: ItemDisplay): Boolean {
        val state = persistence.getGroundItemState(display)
        return state == GroundItemState.PAYMENT || state == GroundItemState.SOLD_OUT ||
            lockService.getLockMode(display) != LockService.LockMode.NONE
    }

    private fun statusSuffix(display: ItemDisplay): String {
        val suffixes = buildList {
            if (isSellable(display)) add("(sellable)")
            if (persistence.getGroundItemState(display) == GroundItemState.STOLEN) add("(stolen)")
            if (persistence.getGroundItemState(display) == GroundItemState.SOLD_OUT) add("(sold out)")
            if (isLocked(display)) add("(locked)")
        }
        return if (suffixes.isEmpty()) "" else " ${suffixes.joinToString(" ")}"
    }

    private fun resolveOfflinePlayerName(playerName: String): String {
        return Bukkit.getOfflinePlayers()
            .firstOrNull { it.name?.equals(playerName, ignoreCase = true) == true }
            ?.name
            ?: playerName
    }

    private fun fail(context: CommandContext<CommandSourceStack>, message: String): Int {
        context.source.sender.sendMessage(message)
        return 0
    }

    private fun suggest(values: Iterable<String>, builder: SuggestionsBuilder) = builder.apply {
        for (value in values) {
            if (value.lowercase().startsWith(remainingLowerCase)) {
                suggest(value)
            }
        }
    }.buildFuture()

    private fun CommandSender.hasAnyPermission(vararg permissions: String): Boolean = permissions.any(::hasPermission)

    companion object {
        const val DEFAULT_POP_RADIUS = 2.5
        const val DEFAULT_CHECK_RANGE = 5.0
        const val POP_PERMISSION = "sneakygrounditems.command.pop"
        const val STEAL_PERMISSION = "sneakygrounditems.command.steal"
        const val ADMIN_PERMISSION = "sneakygrounditems.command.admin"
        const val MODERATOR_PERMISSION = "sneakygrounditems.command.moderator"
        const val UNKNOWN_CREATOR = "unknown"
    }

    private data class GroundItemAuditCounts(
        val total: Int = 0,
        val activeSales: Int = 0,
        val stolen: Int = 0,
        val locked: Int = 0,
    ) {
        val saleSlots: Int
            get() = activeSales + stolen
    }
}
