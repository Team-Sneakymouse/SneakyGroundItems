package com.danidipp.sneakygrounditems.commerce

import net.kyori.adventure.key.Key
import org.bukkit.NamespacedKey

/** The coin a payment display shows (`item_model`), by the economy's unit id. */
internal object CoinModels {
    val PENNY = NamespacedKey("lom", "items/copper_coin")
    val SILVER = NamespacedKey("lom", "items/silver_coin")
    val GOLD = NamespacedKey("lom", "items/gold_coin")
    private val byUnit = mapOf("penny" to PENNY, "silver" to SILVER, "gold" to GOLD)

    /** The coin of a unit. Diamond and mythril, and anything else, keep the gold coin they always showed. */
    fun forUnit(unitId: String): NamespacedKey = byUnit[unitId] ?: GOLD

    fun isCoin(model: Key?): Boolean = model != null && byUnit.values.any { it.asString() == model.asString() }
}
