package com.danidipp.sneakygrounditems.interaction

import com.danidipp.sneakygrounditems.config.Constants
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Player

private const val VANILLA_BLOCK_REACH = 4.5

/** How far this player places and picks up ground items: their own block reach, which differs per race. */
internal fun Player.groundItemReach(): Double =
    cappedReach(getAttribute(Attribute.BLOCK_INTERACTION_RANGE)?.value)

internal fun cappedReach(blockReach: Double?): Double =
    (blockReach ?: VANILLA_BLOCK_REACH).coerceAtMost(Constants.MAX_REACH)
