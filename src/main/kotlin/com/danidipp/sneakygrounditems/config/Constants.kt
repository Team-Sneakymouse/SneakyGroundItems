package com.danidipp.sneakygrounditems.config

object Constants {
    /** The farthest anyone places or picks up a ground item, however long their block reach. */
    const val MAX_REACH = 8.0
    const val CHECK_RAYCAST_DISTANCE = 8.0
    const val POP_RAYCAST_DISTANCE = 8.0
    const val PRICE_GUN_RANGE = 12.0
    const val SURFACE_EPSILON = 0.02
    const val SURFACE_RANDOM_OFFSET = 0.01
    const val ACTION_COOLDOWN_MS = 500L
    const val PICKUP_LEFT_CLICK_GUARD_MS = 150L
    const val DEFAULT_MIN_SCALE = 0.5f
    const val DEFAULT_MAX_SCALE = 2.0f
    const val MERGE_SEARCH_RADIUS = 0.25
    const val MIN_SELECTION_RADIUS = 0.25
    const val STACK_SELECTION_RADIUS = 1.0
    /** Half of the biggest ground items: a full stack of SneakyWishes' Granpa's Treasures packs (scale 5.1613, 5 blocks tall). */
    const val MAX_SELECTION_RADIUS = 2.6
    const val PLOT_SALE_ITEM_LIMIT = 250
    /** The most a Price Gun may price a sale at, as a count of the unit the price is set in: 10,000,000 gold, silver or pennies. */
    const val MAX_SELL_PRICE = 10_000_000
    const val MIGRATION_MIN_BLOCK = 4000
    const val MIGRATION_MAX_BLOCK = 6000
    const val MIGRATION_BATCH_SIZE = 8
    const val MIGRATION_PROGRESS_INTERVAL = 256
}
